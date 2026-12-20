package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.EditionDate
import com.example.data.search.NewspaperTextNormalizer
import com.example.data.search.OcrBlock
import com.example.data.search.OcrLine
import com.example.data.search.OcrSearchDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewspaperOcrSearchTest {

    private fun block(lines: List<String>, left: Int, top: Int, right: Int, lineHeight: Int = 20): OcrBlock {
        val ocrLines = lines.mapIndexed { idx, text ->
            val lineTop = top + idx * (lineHeight + 4)
            OcrLine(text = text, left = left, top = lineTop, right = right, bottom = lineTop + lineHeight)
        }
        return OcrBlock(
            lines = ocrLines,
            left = left,
            top = top,
            right = right,
            bottom = ocrLines.last().bottom
        )
    }

    @Test
    fun testMidWordHyphenWrapAndDashVariantsRejoinCleanly() {
        val col = block(
            lines = listOf(
                "The county com-",
                "missioner praised local",
                "volun\u00AD",
                "teers and fire\u2013",
                "fighters during the",
                "emergen\u2212",
                "cy response."
            ),
            left = 40,
            top = 100,
            right = 280
        )

        val result = NewspaperTextNormalizer.normalizePage(listOf(col), pageWidth = 1000)
        assertTrue(result.displayText.contains("commissioner"))
        assertTrue(result.displayText.contains("volunteers"))
        assertTrue(result.displayText.contains("firefighters"))
        assertTrue(result.displayText.contains("emergency"))
        assertFalse(result.displayText.contains("com- missioner"))
    }

    @Test
    fun testSelfCorpusResolvesProperNounAndAllCapsWraps() {
        val page1 = listOf(
            block(
                lines = listOf("Bloomsburg residents attended the meeting."),
                left = 40,
                top = 50,
                right = 900
            )
        )
        val page2 = listOf(
            block(
                lines = listOf(
                    "In Blooms-",
                    "burg news today,",
                    "BLOOMS-",
                    "BURG COUNCIL VOTED"
                ),
                left = 40,
                top = 100,
                right = 300
            )
        )

        val corpus = NewspaperTextNormalizer.buildCorpusWordSet(listOf(page1, page2))
        val normalized = NewspaperTextNormalizer.normalizePage(page2, pageWidth = 1000, corpusWords = corpus)
        assertTrue(normalized.displayText.contains("Bloomsburg news"))
        assertTrue(normalized.displayText.contains("BLOOMSBURG COUNCIL"))
        assertTrue(normalized.searchText.contains("bloomsburg"))
    }

    @Test
    fun testCompoundWordsPreservedInDisplayAndDualIndexed() {
        val col = block(
            lines = listOf(
                "The Mid-",
                "Atlantic ex-",
                "mayor backed a long-",
                "term plan for the 2026-",
                "27 fiscal year."
            ),
            left = 40,
            top = 100,
            right = 300
        )
        val result = NewspaperTextNormalizer.normalizePage(listOf(col), pageWidth = 1000)
        assertTrue(result.displayText.contains("Mid-Atlantic"))
        assertTrue(result.displayText.contains("ex-mayor"))
        assertTrue(result.displayText.contains("long-term"))
        assertTrue(result.displayText.contains("2026-27"))

        assertTrue(result.searchText.contains("midatlantic"))
        assertTrue(result.searchText.contains("longterm"))
        assertTrue(result.searchText.contains("long term"))
        assertTrue(result.searchText.contains("202627"))
    }

    @Test
    fun testChainedMultiLineHyphenatedWord() {
        val col = block(
            lines = listOf(
                "A twenty-",
                "five-year-",
                "old resident spoke."
            ),
            left = 40,
            top = 100,
            right = 240
        )
        val result = NewspaperTextNormalizer.normalizePage(listOf(col), pageWidth = 1000)
        assertTrue(result.displayText.contains("twenty-five-year-old resident"))
    }

    @Test
    fun testEmDashDoesNotGlueWordsTogether() {
        val col = block(
            lines = listOf(
                "The council\u2014",
                "after hours\u2014voted."
            ),
            left = 40,
            top = 100,
            right = 260
        )
        val result = NewspaperTextNormalizer.normalizePage(listOf(col), pageWidth = 1000)
        assertTrue(result.displayText.contains("council\u2014 after"))
    }

    @Test
    fun testMultiColumnOrderAndNoCrossColumnGlue() {
        val banner = block(listOf("BIG BANNER HEADLINE"), left = 40, top = 40, right = 940)
        val col1 = block(listOf("First column ends with trans-", "action finished."), left = 40, top = 140, right = 310)
        val col1Lower = block(listOf("Column one bottom"), left = 40, top = 260, right = 310)
        val col2 = block(listOf("Second column starts here."), left = 360, top = 140, right = 630)

        val result = NewspaperTextNormalizer.normalizePage(
            listOf(col2, col1Lower, banner, col1),
            pageWidth = 1000
        )
        val idxBanner = result.displayText.indexOf("BIG BANNER HEADLINE")
        val idxCol1 = result.displayText.indexOf("transaction finished")
        val idxCol1Lower = result.displayText.indexOf("Column one bottom")
        val idxCol2 = result.displayText.indexOf("Second column starts")

        assertTrue(idxBanner in 0 until idxCol1)
        assertTrue(idxCol1 < idxCol1Lower)
        assertTrue(idxCol1Lower < idxCol2)
    }

    @Test
    fun testLigaturesAndSmartQuotesNormalized() {
        val col = block(
            lines = listOf("The \uFB01re\uFB01ghter\u2019s \u201C\uFB02ashlight\u201D worked."),
            left = 40,
            top = 100,
            right = 400
        )
        val result = NewspaperTextNormalizer.normalizePage(listOf(col), pageWidth = 1000)
        assertEquals("The firefighter's \"flashlight\" worked.", result.displayText)
    }

    @Test
    fun testOcrSearchDatabaseFtsHyphenAndOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = OcrSearchDatabase(context)
        try {
            val olderDate = EditionDate(2026, 12, 10)
            val newerDate = EditionDate(2026, 12, 18)

            val olderPage = NewspaperTextNormalizer.normalizePage(
                listOf(block(listOf("County com-", "missioners approved a long-", "term bridge plan."), 40, 100, 320)),
                pageWidth = 1000
            )
            val newerPage = NewspaperTextNormalizer.normalizePage(
                listOf(block(listOf("The commissioner discussed the Press-", "Enterprise archive."), 40, 100, 320)),
                pageWidth = 1000
            )

            db.replaceEditionIndex(olderDate.dateKey, 100_000L, listOf(4 to olderPage))
            db.replaceEditionIndex(newerDate.dateKey, 120_000L, listOf(2 to newerPage))

            // Hyphen-wrapped word found across both editions, newest first
            val commissionerHits = db.search("commissioner")
            assertEquals(2, commissionerHits.size)
            assertEquals(newerDate, commissionerHits[0].date)
            assertEquals(2, commissionerHits[0].pageNumber)
            assertEquals(olderDate, commissionerHits[1].date)
            assertEquals(4, commissionerHits[1].pageNumber)
            assertTrue(commissionerHits[0].highlightRanges.isNotEmpty())

            // Compound hyphenated word matches with hyphen, space, and merged query
            assertEquals(1, db.search("long-term").size)
            assertEquals(1, db.search("long term").size)
            assertEquals(1, db.search("longterm").size)

            // Proper noun compound matches
            assertEquals(1, db.search("Press-Enterprise").size)
            assertEquals(1, db.search("press enterprise").size)

            // Stale removal keeps only valid downloaded editions
            db.removeEditionsNotIn(setOf(newerDate.dateKey))
            assertEquals(1, db.search("commissioner").size)
        } finally {
            db.close()
        }
    }
}
