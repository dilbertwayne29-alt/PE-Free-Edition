package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.search.EmbeddedPageExtraction
import com.example.data.search.EmbeddedTextQuality
import com.example.data.search.NewspaperTextNormalizer
import com.example.data.search.NormalizedPageText
import com.example.data.search.OcrSearchDatabase
import com.example.data.search.OcrWordBox
import com.example.data.search.PageIndexSource
import com.example.data.search.PdfBoxTextExtractor
import com.example.data.search.TextQualityEvaluator
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HybridSearchStrategyTest {

    @Test
    fun testEmbeddedTextQualityGate() {
        val richText = "Bloomsburg council approves bridge repair funding for Main Street project " +
            "during Tuesday evening meeting with unanimous support from local residents. Engineers " +
            "will begin surveying traffic flow and drainage systems early next spring while " +
            "keeping both lanes open for morning commuters and downtown businesses."
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(richText, hasLargeRasterImage = false) is EmbeddedTextQuality.Usable)
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(richText, hasLargeRasterImage = true) is EmbeddedTextQuality.Usable)

        val cidGarbled = "(cid:12)(cid:45)(cid:78)(cid:91)(cid:12)(cid:45)(cid:78)(cid:91)(cid:12)(cid:45)"
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(cidGarbled, hasLargeRasterImage = false) is EmbeddedTextQuality.Garbled)

        val controlGarbled = "abc\u0001\u0002\u0003\uFFFD\uFFFD\uE001def\u0004\u0005"
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(controlGarbled, hasLargeRasterImage = false) is EmbeddedTextQuality.Garbled)

        // Running header over a full-page scanned ad must fall back to OCR (< 32 words with image)
        val sparseHeader = "Press Enterprise Tuesday December 15 2026 Page Local Sports Weather News Briefs Classifieds Online"
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(sparseHeader, hasLargeRasterImage = true) is EmbeddedTextQuality.TooSparse)
        // Same short word count without a large image (>= 10 words, e.g., short announcement) is usable
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText(sparseHeader, hasLargeRasterImage = false) is EmbeddedTextQuality.Usable)

        // Blank page
        assertTrue(TextQualityEvaluator.evaluateEmbeddedText("   ", hasLargeRasterImage = false) is EmbeddedTextQuality.TooSparse)
    }

    @Test
    fun testOcrArtifactCorrectionAndFuzzyHelpers() {
        // Conservative OCR cleanup fixes clear digit-in-word glitches and gutter pipes
        val cleaned = TextQualityEvaluator.correctOcrArtifacts(
            "B1oomsburg | c0uncil 0f t0wn meets 0n 12/23/2026 for $150,000 budget ,"
        )
        assertTrue(cleaned.contains("Bloomsburg"))
        assertTrue(cleaned.contains("council"))
        assertTrue(cleaned.contains("of"))
        assertTrue(cleaned.contains("town"))
        assertTrue(cleaned.contains("12/23/2026"))
        assertTrue(cleaned.contains("$150,000"))
        assertFalse(cleaned.contains(" | "))
        assertTrue(cleaned.contains("budget,"))

        // Clean embedded text must NOT run OCR correction when applyOcrCorrection = false
        val sampleBlock = com.example.data.search.OcrBlock(
            lines = listOf(com.example.data.search.OcrLine("Model c1ty spec", 0, 0, 300, 20)),
            left = 0,
            top = 0,
            right = 300,
            bottom = 20
        )
        val normalizedEmbedded = NewspaperTextNormalizer.normalizePage(
            blocks = listOf(sampleBlock),
            pageWidth = 1000,
            applyOcrCorrection = false
        )
        assertTrue(normalizedEmbedded.displayText.contains("c1ty"))
        val normalizedOcr = NewspaperTextNormalizer.normalizePage(
            blocks = listOf(sampleBlock),
            pageWidth = 1000,
            applyOcrCorrection = true
        )
        assertTrue(normalizedOcr.displayText.contains("clty"))

        // OCR confusion skeletons
        assertEquals(
            TextQualityEvaluator.ocrSkeleton("modern"),
            TextQualityEvaluator.ocrSkeleton("modem")
        )
        assertEquals(
            TextQualityEvaluator.ocrSkeleton("Bloomsburg"),
            TextQualityEvaluator.ocrSkeleton("B1oomsburg")
        )

        // Bounded Damerau-Levenshtein distance <= 1
        assertTrue(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "bloomsburg"))
        assertTrue(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "blomosburg")) // transposition
        assertTrue(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "bloomsbur"))  // deletion
        assertTrue(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "bloomsburgs")) // insertion
        assertTrue(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "bloomsburk")) // substitution
        assertFalse(TextQualityEvaluator.isWithinEditDistance1("bloomsburg", "harrisburg"))
    }

    @Test
    fun testPdfBoxExtractorHandlesEmbeddedTextAndFakeBoldDeduplication() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PdfBoxTextExtractor.ensureInitialized(context)
        val pdfFile = File(context.cacheDir, "hybrid_test_edition.pdf")
        try {
            PDDocument().use { doc ->
                // Page 1: Rich embedded text + fake-bold duplicate headline offset by 0.25pt
                val page1 = PDPage(PDRectangle.LETTER)
                doc.addPage(page1)
                PDPageContentStream(doc, page1).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                    stream.newLineAtOffset(50f, 720f)
                    stream.showText("Bloomsburg Council Approves Bridge Plan")
                    stream.endText()

                    // Simulate fake-bold overstrike 0.25pt to the right
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                    stream.newLineAtOffset(50.25f, 720f)
                    stream.showText("Bloomsburg Council Approves Bridge Plan")
                    stream.endText()

                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 11f)
                    stream.newLineAtOffset(50f, 680f)
                    stream.showText("Residents attended the Tuesday evening meeting to discuss com-")
                    stream.endText()

                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 11f)
                    stream.newLineAtOffset(50f, 666f)
                    stream.showText("missioner proposals for local bridge repairs and safety.")
                    stream.endText()
                }

                // Page 2: Blank / image-only fallback page
                doc.addPage(PDPage(PDRectangle.LETTER))
                doc.save(pdfFile)
            }

            PdfBoxTextExtractor.openDocument(context, pdfFile).use { doc ->
                val result1 = PdfBoxTextExtractor.extractPage(doc, 1)
                assertTrue("Expected Embedded on page 1, got $result1", result1 is EmbeddedPageExtraction.Embedded)
                val embedded = result1 as EmbeddedPageExtraction.Embedded
                val combined = embedded.blocks.flatMap { it.lines }.joinToString(" ") { it.text }
                assertTrue(combined.contains("Bloomsburg"))
                assertTrue(combined.contains("Bridge"))
                assertTrue("Expected trailing hyphen kept glued to com-, got: $combined", combined.contains("com-"))
                // Fake-bold duplicate should not double letters into "BBlloo..."
                assertFalse(combined.contains("BBll"))
                val normalized = NewspaperTextNormalizer.normalizePage(
                    blocks = embedded.blocks,
                    pageWidth = embedded.pageWidthPx,
                    applyOcrCorrection = false
                )
                assertTrue(
                    "Expected rejoined word 'commissioner' in: ${normalized.displayText}",
                    normalized.displayText.contains("commissioner")
                )
                assertTrue(normalized.searchText.contains("commissioner"))
                assertTrue(embedded.wordBoxes.isNotEmpty())
                assertTrue(embedded.wordBoxes.all { it.leftNorm in 0f..1f && it.rightNorm in 0f..1f })

                val result2 = PdfBoxTextExtractor.extractPage(doc, 2)
                assertTrue("Expected NeedsOcr on blank page 2, got $result2", result2 is EmbeddedPageExtraction.NeedsOcr)
            }
        } finally {
            pdfFile.delete()
        }
    }

    @Test
    fun testDatabaseV3SourcesPhraseRankingAndFuzzyFallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = OcrSearchDatabase(context)
        val dateA = "20261220" // older date with exact phrase
        val dateB = "20261222" // newer date with scattered words
        val size = 500_000L

        db.clearAllIndex()

        // Edition A: Page 1 embedded (exact phrase), Page 2 needs OCR
        db.upsertPageIndex(
            dateKey = dateA,
            pdfSize = size,
            totalPageCount = 2,
            pageNumber = 1,
            normalized = NormalizedPageText(
                displayText = "Main Street bridge repair scheduled for spring",
                searchText = "main street bridge repair scheduled for spring"
            ),
            wordBoxes = listOf(
                OcrWordBox("Main", 0.10f, 0.10f, 0.18f, 0.12f),
                OcrWordBox("Street", 0.19f, 0.10f, 0.28f, 0.12f),
                OcrWordBox("bridge", 0.29f, 0.10f, 0.38f, 0.12f),
                OcrWordBox("repair", 0.39f, 0.10f, 0.48f, 0.12f)
            ),
            source = PageIndexSource.EMBEDDED
        )
        db.upsertPageIndex(
            dateKey = dateA,
            pdfSize = size,
            totalPageCount = 2,
            pageNumber = 2,
            normalized = NormalizedPageText(displayText = "", searchText = ""),
            wordBoxes = emptyList(),
            source = PageIndexSource.NEEDS_OCR
        )
        db.markEditionIndexComplete(dateA, size, 2)

        // Edition B: Page 1 OCR with scattered terms + OCR typo word "B1oomsburg", Page 2 failed
        db.upsertPageIndex(
            dateKey = dateB,
            pdfSize = size,
            totalPageCount = 2,
            pageNumber = 1,
            normalized = NormalizedPageText(
                displayText = "Bridge notes near B1oomsburg park. Another story mentions repair.",
                searchText = "bridge notes near b1oomsburg park another story mentions repair"
            ),
            wordBoxes = listOf(
                OcrWordBox("Bridge", 0.10f, 0.10f, 0.20f, 0.12f),
                OcrWordBox("B1oomsburg", 0.35f, 0.10f, 0.52f, 0.12f)
            ),
            source = PageIndexSource.OCR
        )
        db.upsertPageIndex(
            dateKey = dateB,
            pdfSize = size,
            totalPageCount = 2,
            pageNumber = 2,
            normalized = NormalizedPageText(displayText = "", searchText = ""),
            wordBoxes = emptyList(),
            source = PageIndexSource.FAILED
        )
        db.markEditionIndexComplete(dateB, size, 2)

        val stats = db.getSummaryStats(setOf(dateA, dateB))
        assertEquals(1, stats.embeddedPageCount)
        assertEquals(1, stats.ocrPageCount)
        assertEquals(1, stats.pendingOcrPageCount)
        assertEquals(1, stats.failedPageCount)
        // Edition A is complete for embedded-only pass, Edition B is NOT complete because page 2 failed
        assertEquals(1, stats.indexedEditionCount)

        // When OCR is available (requireOcrComplete = true), Edition A must be re-queued for page 2
        assertTrue(db.getIndexedEditionDateKeys(requireOcrComplete = false).contains(dateA))
        assertFalse(db.getIndexedEditionDateKeys(requireOcrComplete = true).contains(dateA))
        assertFalse(db.getIndexedEditionDateKeys(requireOcrComplete = false).contains(dateB))

        // Exact multi-word phrase ranks ahead of newer scattered edition
        val phraseResults = db.search("bridge repair")
        assertEquals(2, phraseResults.size)
        assertEquals(dateA, phraseResults[0].date.dateKey)
        assertEquals(PageIndexSource.EMBEDDED, phraseResults[0].source)
        assertFalse(phraseResults[0].isApproximateMatch)

        // Fuzzy fallback matches "B1oomsburg" when searching "Bloomsburg"
        val fuzzyResults = db.search("Bloomsburg")
        assertEquals(1, fuzzyResults.size)
        assertEquals(dateB, fuzzyResults[0].date.dateKey)
        assertTrue(fuzzyResults[0].isApproximateMatch)
        assertEquals(PageIndexSource.OCR, fuzzyResults[0].source)

        // Highlight rectangles also resolve fuzzy matches
        val fuzzyRects = db.getHighlightRects(dateB, 1, "Bloomsburg")
        assertEquals(1, fuzzyRects.size)
        assertEquals(0.35f, fuzzyRects.first().left, 0.001f)
    }
}
