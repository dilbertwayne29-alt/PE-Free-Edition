package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.EditionDate
import com.example.data.search.NormalizedPageText
import com.example.data.search.OcrSearchDatabase
import com.example.data.search.OcrWordBox
import com.example.data.storage.PdfEmbeddedTextInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchAndPdfInspectorTest {

    @Test
    fun testIncrementalPageIndexingResumeAndWordHighlights() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = OcrSearchDatabase(context)
        val dateKey = "20261215"
        val pdfSize = 1_234_567L

        db.clearEditionIndex(dateKey)

        // Save only page 1 incrementally — should be immediately searchable, NOT yet marked complete
        db.upsertPageIndex(
            dateKey = dateKey,
            pdfSize = pdfSize,
            totalPageCount = 3,
            pageNumber = 1,
            normalized = NormalizedPageText(
                displayText = "Bloomsburg council approves bridge repair",
                searchText = "bloomsburg council approves bridge repair"
            ),
            wordBoxes = listOf(
                OcrWordBox("blooms-", 0.10f, 0.20f, 0.20f, 0.22f),
                OcrWordBox("burg", 0.21f, 0.20f, 0.29f, 0.22f),
                OcrWordBox("council", 0.30f, 0.20f, 0.42f, 0.22f),
                OcrWordBox("bridge", 0.10f, 0.30f, 0.22f, 0.32f)
            )
        )

        assertFalse(db.isEditionIndexed(dateKey, pdfSize))
        assertEquals(setOf(1), db.getIndexedPagesForEdition(dateKey, pdfSize))

        val liveHits = db.search("council")
        assertTrue(liveHits.any { it.date.dateKey == dateKey && it.pageNumber == 1 })

        // Single-word highlight box matches exact word
        val councilBoxes = db.getHighlightRects(dateKey, 1, "council")
        assertEquals(1, councilBoxes.size)
        assertEquals(0.30f, councilBoxes.first().left, 0.001f)

        // Wrapped hyphenated word ("blooms-" + "burg") highlights both boxes
        val townBoxes = db.getHighlightRects(dateKey, 1, "Bloomsburg")
        assertEquals(2, townBoxes.size)
        assertEquals(0.10f, townBoxes[0].left, 0.001f)
        assertEquals(0.21f, townBoxes[1].left, 0.001f)

        // Marking edition complete with only 1 of 3 pages accounted for must stay incomplete
        db.markEditionIndexComplete(dateKey, pdfSize, 3)
        assertFalse(db.isEditionIndexed(dateKey, pdfSize))

        // Accounting for remaining pages allows completion to flip isEditionIndexed to true
        db.upsertPageIndex(
            dateKey = dateKey,
            pdfSize = pdfSize,
            totalPageCount = 3,
            pageNumber = 2,
            normalized = NormalizedPageText("", ""),
            wordBoxes = emptyList(),
            source = com.example.data.search.PageIndexSource.BLANK
        )
        db.upsertPageIndex(
            dateKey = dateKey,
            pdfSize = pdfSize,
            totalPageCount = 3,
            pageNumber = 3,
            normalized = NormalizedPageText("", ""),
            wordBoxes = emptyList(),
            source = com.example.data.search.PageIndexSource.BLANK
        )
        db.markEditionIndexComplete(dateKey, pdfSize, 3)
        assertTrue(db.isEditionIndexed(dateKey, pdfSize))
        assertTrue(db.getIndexedEditionDateKeys().contains(dateKey))

        // PDF size mismatch clears stale partial index so re-scan starts clean
        assertTrue(db.getIndexedPagesForEdition(dateKey, pdfSize + 10L).isEmpty())
        assertFalse(db.isEditionIndexed(dateKey, pdfSize + 10L))
    }

    @Test
    fun testPhraseHighlightPrefersAdjacentMatchesAndEscapesLikeWildcards() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = OcrSearchDatabase(context)
        val dateKey = "20261216"
        val pdfSize = 555_000L

        db.clearAllIndex()
        db.upsertPageIndex(
            dateKey = dateKey,
            pdfSize = pdfSize,
            totalPageCount = 1,
            pageNumber = 1,
            normalized = NormalizedPageText(
                displayText = "Council met earlier. Bloomsburg council voted day by day on 50% funding.",
                searchText = "council met earlier. bloomsburg council voted day by day on 50% funding."
            ),
            wordBoxes = listOf(
                OcrWordBox("council", 0.05f, 0.10f, 0.15f, 0.12f),
                OcrWordBox("met", 0.16f, 0.10f, 0.22f, 0.12f),
                OcrWordBox("earlier", 0.23f, 0.10f, 0.34f, 0.12f),
                OcrWordBox("blooms-", 0.10f, 0.20f, 0.20f, 0.22f),
                OcrWordBox("burg", 0.21f, 0.20f, 0.29f, 0.22f),
                OcrWordBox("council", 0.30f, 0.20f, 0.42f, 0.22f),
                OcrWordBox("voted", 0.43f, 0.20f, 0.50f, 0.22f),
                OcrWordBox("day", 0.10f, 0.30f, 0.15f, 0.32f),
                OcrWordBox("by", 0.16f, 0.30f, 0.20f, 0.32f),
                OcrWordBox("day", 0.21f, 0.30f, 0.26f, 0.32f)
            )
        )
        db.markEditionIndexComplete(dateKey, pdfSize, 1)
        assertEquals(1, db.getIndexedEditionCount())

        // Adjacent phrase skips the unrelated "council" at left=0.05 and matches "blooms-burg council"
        val phraseBoxes = db.getHighlightRects(dateKey, 1, "Bloomsburg council")
        assertEquals(3, phraseBoxes.size)
        assertEquals(0.10f, phraseBoxes[0].left, 0.001f)
        assertEquals(0.21f, phraseBoxes[1].left, 0.001f)
        assertEquals(0.30f, phraseBoxes[2].left, 0.001f)

        // Repeated-word phrase keeps both occurrences of "day"
        val repeatBoxes = db.getHighlightRects(dateKey, 1, "day by day")
        assertEquals(3, repeatBoxes.size)

        // Non-adjacent multi-word query falls back to highlighting individual terms
        val fallbackBoxes = db.getHighlightRects(dateKey, 1, "earlier voted")
        assertEquals(2, fallbackBoxes.size)

        // SQL LIKE wildcards are escaped literally
        assertTrue(db.search("%%%").isEmpty())
        assertTrue(db.search("50_").isEmpty())
        assertEquals(1, db.search("50%").size)

        // clearAllIndex resets everything cleanly
        db.clearAllIndex()
        assertEquals(0, db.getIndexedEditionCount())
        assertTrue(db.search("council").isEmpty())
    }

    @Test
    fun testPdfEmbeddedTextInspectorDetectsFlateTextAndImageOnlyPdfs() {
        val date = EditionDate(2026, 12, 18)

        // 1. FlateDecode compressed text stream with real BT/Tj/ET operators
        val rawContent = "BT /F1 12 Tf 72 720 Td (Bloomsburg Press Enterprise) Tj ET"
        val deflater = Deflater()
        deflater.setInput(rawContent.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val buf = ByteArray(512)
        val compressedOut = ByteArrayOutputStream()
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            compressedOut.write(buf, 0, n)
        }
        deflater.end()

        val pdfWithText = ByteArrayOutputStream().apply {
            write("%PDF-1.4\n1 0 obj << /Type /Font /BaseFont /Helvetica >> endobj\n".toByteArray(Charsets.ISO_8859_1))
            write("2 0 obj << /Filter /FlateDecode /Length ${compressedOut.size()} >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            write(compressedOut.toByteArray())
            write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val textResult = PdfEmbeddedTextInspector.inspectPdfBytes(date, pdfWithText)
        assertTrue(textResult.hasFonts)
        assertTrue(textResult.hasTextOperators)
        assertNotNull(textResult.sampleSnippet)
        assertTrue(textResult.sampleSnippet!!.contains("Bloomsburg"))

        // 2. Pure image-only PDF with no fonts or text drawing operators
        val imageOnlyPdf = """
            %PDF-1.4
            1 0 obj << /Type /XObject /Subtype /Image /Width 1200 /Height 2200 >>
            stream
            \u00FF\u00D8\u00FF\u00E0JFIF
            endstream
            endobj
            %%EOF
        """.trimIndent().toByteArray(Charsets.ISO_8859_1)

        val imageResult = PdfEmbeddedTextInspector.inspectPdfBytes(date, imageOnlyPdf)
        assertFalse(imageResult.hasFonts)
        assertFalse(imageResult.hasTextOperators)
    }
}
