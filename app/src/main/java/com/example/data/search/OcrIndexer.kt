package com.example.data.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.data.model.EditionDate
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.IdentityHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class IndexingPhase {
    EMBEDDED_TEXT,
    OCR_SCAN
}

data class OcrIndexStatus(
    val isIndexing: Boolean = false,
    val phase: IndexingPhase = IndexingPhase.EMBEDDED_TEXT,
    val currentDate: EditionDate? = null,
    val currentPage: Int = 0,
    val totalPagesInEdition: Int = 0,
    val indexedEditionCount: Int = 0,
    val totalDownloadedEditionCount: Int = 0,
    val embeddedPageCount: Int = 0,
    val ocrPageCount: Int = 0,
    val pendingOcrPageCount: Int = 0,
    val failedPageCount: Int = 0
)

/**
 * Hybrid offline indexer for downloaded Press Enterprise PDF editions.
 *
 * Strategy per page:
 * 1. Extract embedded digital text & rotation-normalized word boxes via PDFBox (temp-file-backed,
 *    zero API keys, zero OCR model download, ~50–100× faster than OCR).
 * 2. Score extracted text via [TextQualityEvaluator] to reject broken font CMaps, fake-bold
 *    garbage, and sparse running headers sitting over full-page scanned ads.
 * 3. Only when a page lacks usable embedded text:
 *    - If the optional Play Services ML Kit OCR module is installed, lazily initialize
 *      `PdfRenderer` + `TextRecognizer`, skip truly blank filler pages, render in memory-safe
 *      `RGB_565` (with lower-res OOM/error retry), apply conservative OCR artifact correction,
 *      and save with `source = OCR`.
 *    - If OCR is not installed yet, keep any partial header text searchable and tag the page
 *      `NEEDS_OCR` so installing OCR later upgrades ONLY those pages.
 * 4. Never silently mark failed pages complete: persist `FAILED` explicitly so UI stays honest
 *    and Rebuild / Retry can re-scan them cleanly.
 */
class OcrIndexer(
    private val context: Context,
    private val database: OcrSearchDatabase
) {

    private val appContext = context.applicationContext

    suspend fun indexEditionPdf(
        date: EditionDate,
        pdfFile: File,
        ocrModelAvailable: Boolean,
        retryFailedPages: Boolean = false,
        onPageProgress: (currentPage: Int, totalPages: Int, phase: IndexingPhase) -> Unit = { _, _, _ -> },
        onPageIndexed: (pageNumber: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() <= 50_000L) return@withContext false

        val pdfSize = pdfFile.length()
        val resumeState = database.getEditionResumeState(date.dateKey, pdfSize)

        // Seed the edition-wide de-hyphenation corpus from already-indexed pages
        val corpusWords = HashSet<String>()
        if (resumeState.completedPages.isNotEmpty()) {
            val savedTexts = database.getSavedDisplayTextForEdition(date.dateKey)
            for (text in savedTexts) {
                WORD_TOKEN_REGEX.findAll(text).forEach { match ->
                    corpusWords.add(match.value.lowercase())
                }
            }
        }

        var pdDoc: PDDocument? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var recognizer: TextRecognizer? = null
        var pageFailures = 0

        fun ensureOcrEngine(): Pair<PdfRenderer, TextRecognizer>? {
            if (renderer == null) {
                try {
                    val openedPfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    pfd = openedPfd
                    renderer = PdfRenderer(openedPfd)
                } catch (_: Exception) {
                    return null
                }
            }
            if (recognizer == null) {
                recognizer = try {
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                } catch (_: Exception) {
                    return null
                }
            }
            val r = renderer ?: return null
            val t = recognizer ?: return null
            return r to t
        }

        try {
            pdDoc = try {
                PdfBoxTextExtractor.openDocument(appContext, pdfFile)
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }

            val totalPages = pdDoc?.numberOfPages?.takeIf { it > 0 }
                ?: run {
                    // Fallback: read page count from PdfRenderer if PDFBox couldn't parse this file
                    try {
                        val tmpPfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                        pfd = tmpPfd
                        renderer = PdfRenderer(tmpPfd)
                        renderer?.pageCount ?: 0
                    } catch (_: Exception) {
                        0
                    }
                }

            if (totalPages <= 0) return@withContext false

            for (pageIndex in 0 until totalPages) {
                currentCoroutineContext().ensureActive()
                val pageNumber = pageIndex + 1

                if (resumeState.completedPages.contains(pageNumber)) {
                    onPageProgress(pageNumber, totalPages, IndexingPhase.EMBEDDED_TEXT)
                    continue
                }
                if (!ocrModelAvailable && resumeState.pendingOcrPages.contains(pageNumber)) {
                    onPageProgress(pageNumber, totalPages, IndexingPhase.EMBEDDED_TEXT)
                    continue
                }
                if (!retryFailedPages && resumeState.failedPages.contains(pageNumber)) {
                    pageFailures++
                    continue
                }

                // If this page was already flagged NEEDS_OCR on an earlier pass and OCR is now installed,
                // skip repeating PDFBox extraction and go straight to ML Kit OCR!
                val skipEmbeddedRetry = ocrModelAvailable && resumeState.pendingOcrPages.contains(pageNumber)
                val embeddedResult = if (!skipEmbeddedRetry && pdDoc != null) {
                    onPageProgress(pageNumber, totalPages, IndexingPhase.EMBEDDED_TEXT)
                    PdfBoxTextExtractor.extractPage(pdDoc, pageNumber)
                } else if (skipEmbeddedRetry) {
                    EmbeddedPageExtraction.NeedsOcr("previously flagged for OCR")
                } else {
                    EmbeddedPageExtraction.NeedsOcr("pdfbox unavailable")
                }

                when (embeddedResult) {
                    is EmbeddedPageExtraction.Embedded -> {
                        corpusWords.addAll(NewspaperTextNormalizer.buildCorpusWordSet(listOf(embeddedResult.blocks)))
                        val normalized = NewspaperTextNormalizer.normalizePage(
                            blocks = embeddedResult.blocks,
                            pageWidth = embeddedResult.pageWidthPx,
                            corpusWords = corpusWords,
                            applyOcrCorrection = false
                        )
                        database.upsertPageIndex(
                            dateKey = date.dateKey,
                            pdfSize = pdfSize,
                            totalPageCount = totalPages,
                            pageNumber = pageNumber,
                            normalized = normalized,
                            wordBoxes = embeddedResult.wordBoxes,
                            source = PageIndexSource.EMBEDDED
                        )
                        onPageIndexed(pageNumber, totalPages)
                    }

                    is EmbeddedPageExtraction.NeedsOcr -> {
                        if (!ocrModelAvailable) {
                            // Still persist any sparse header text so users can search it right away
                            val partialNormalized = if (embeddedResult.partialBlocks.isNotEmpty()) {
                                NewspaperTextNormalizer.normalizePage(
                                    blocks = embeddedResult.partialBlocks,
                                    pageWidth = embeddedResult.pageWidthPx,
                                    corpusWords = corpusWords,
                                    applyOcrCorrection = false
                                )
                            } else {
                                NormalizedPageText("", "")
                            }
                            database.upsertPageIndex(
                                dateKey = date.dateKey,
                                pdfSize = pdfSize,
                                totalPageCount = totalPages,
                                pageNumber = pageNumber,
                                normalized = partialNormalized,
                                wordBoxes = embeddedResult.partialWordBoxes,
                                source = PageIndexSource.NEEDS_OCR
                            )
                            if (partialNormalized.searchText.isNotBlank()) {
                                onPageIndexed(pageNumber, totalPages)
                            }
                            continue
                        }

                        onPageProgress(pageNumber, totalPages, IndexingPhase.OCR_SCAN)
                        val ocrEngine = ensureOcrEngine()
                        if (ocrEngine == null) {
                            pageFailures++
                            persistFallbackOrFailed(
                                dateKey = date.dateKey,
                                pdfSize = pdfSize,
                                totalPages = totalPages,
                                pageNumber = pageNumber,
                                partial = embeddedResult,
                                corpusWords = corpusWords
                            )
                            continue
                        }

                        val (activeRenderer, activeRecognizer) = ocrEngine
                        val outcome = runOcrOnPageWithRetry(
                            renderer = activeRenderer,
                            recognizer = activeRecognizer,
                            pageIndex = pageIndex,
                            corpusWords = corpusWords
                        )

                        when (outcome) {
                            is SinglePageOcrOutcome.Blank -> {
                                database.upsertPageIndex(
                                    dateKey = date.dateKey,
                                    pdfSize = pdfSize,
                                    totalPageCount = totalPages,
                                    pageNumber = pageNumber,
                                    normalized = NormalizedPageText("", ""),
                                    wordBoxes = emptyList(),
                                    source = PageIndexSource.BLANK
                                )
                            }

                            is SinglePageOcrOutcome.Success -> {
                                // Guard against rare OCR miss on a crisp embedded caption/header
                                val usePartial = outcome.normalized.displayText.length < 16 &&
                                    embeddedResult.partialBlocks.isNotEmpty()
                                if (usePartial) {
                                    val partialNormalized = NewspaperTextNormalizer.normalizePage(
                                        blocks = embeddedResult.partialBlocks,
                                        pageWidth = embeddedResult.pageWidthPx,
                                        corpusWords = corpusWords,
                                        applyOcrCorrection = false
                                    )
                                    database.upsertPageIndex(
                                        dateKey = date.dateKey,
                                        pdfSize = pdfSize,
                                        totalPageCount = totalPages,
                                        pageNumber = pageNumber,
                                        normalized = partialNormalized,
                                        wordBoxes = embeddedResult.partialWordBoxes,
                                        source = PageIndexSource.EMBEDDED
                                    )
                                } else {
                                    database.upsertPageIndex(
                                        dateKey = date.dateKey,
                                        pdfSize = pdfSize,
                                        totalPageCount = totalPages,
                                        pageNumber = pageNumber,
                                        normalized = outcome.normalized,
                                        wordBoxes = outcome.wordBoxes,
                                        source = PageIndexSource.OCR
                                    )
                                }
                                onPageIndexed(pageNumber, totalPages)
                            }

                            SinglePageOcrOutcome.Failed -> {
                                pageFailures++
                                persistFallbackOrFailed(
                                    dateKey = date.dateKey,
                                    pdfSize = pdfSize,
                                    totalPages = totalPages,
                                    pageNumber = pageNumber,
                                    partial = embeddedResult,
                                    corpusWords = corpusWords
                                )
                            }
                        }
                    }
                }
            }

            database.markEditionIndexComplete(
                dateKey = date.dateKey,
                pdfSize = pdfSize,
                totalPageCount = totalPages
            )
            pageFailures == 0
        } finally {
            try {
                pdDoc?.close()
            } catch (_: Exception) {
            }
            try {
                renderer?.close()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
            try {
                recognizer?.close()
            } catch (_: Exception) {
            }
            PdfBoxTextExtractor.cleanupTempFiles(appContext)
        }
    }

    private fun persistFallbackOrFailed(
        dateKey: String,
        pdfSize: Long,
        totalPages: Int,
        pageNumber: Int,
        partial: EmbeddedPageExtraction.NeedsOcr,
        corpusWords: Set<String>
    ) {
        val partialNormalized = if (partial.partialBlocks.isNotEmpty()) {
            NewspaperTextNormalizer.normalizePage(
                blocks = partial.partialBlocks,
                pageWidth = partial.pageWidthPx,
                corpusWords = corpusWords,
                applyOcrCorrection = false
            )
        } else {
            NormalizedPageText("", "")
        }
        database.upsertPageIndex(
            dateKey = dateKey,
            pdfSize = pdfSize,
            totalPageCount = totalPages,
            pageNumber = pageNumber,
            normalized = partialNormalized,
            wordBoxes = partial.partialWordBoxes,
            source = PageIndexSource.FAILED
        )
    }

    private sealed class SinglePageOcrOutcome {
        data object Blank : SinglePageOcrOutcome()
        data class Success(
            val normalized: NormalizedPageText,
            val wordBoxes: List<OcrWordBox>
        ) : SinglePageOcrOutcome()
        data object Failed : SinglePageOcrOutcome()
    }

    /**
     * Renders at [OCR_TARGET_MAX_DIM_PX] in memory-saving `RGB_565` and retries once at
     * [OCR_FALLBACK_MAX_DIM_PX] on `OutOfMemoryError` or transient ML Kit errors.
     */
    private suspend fun runOcrOnPageWithRetry(
        renderer: PdfRenderer,
        recognizer: TextRecognizer,
        pageIndex: Int,
        corpusWords: MutableSet<String>
    ): SinglePageOcrOutcome {
        val targetDims = floatArrayOf(OCR_TARGET_MAX_DIM_PX, OCR_FALLBACK_MAX_DIM_PX)
        for (maxDimPx in targetDims) {
            val pageBitmap = renderPageForOcr(renderer, pageIndex, maxDimPx) ?: continue
            try {
                if (isMostlyBlankPage(pageBitmap)) {
                    return SinglePageOcrOutcome.Blank
                }
                val recognized = recognizeBitmap(recognizer, pageBitmap)
                val (normalized, wordBoxes) = buildNormalizedOcrOutput(
                    recognized = recognized,
                    pageBitmap = pageBitmap,
                    corpusWords = corpusWords
                )
                return SinglePageOcrOutcome.Success(normalized, wordBoxes)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: OutOfMemoryError) {
                // Retry at lower resolution
            } catch (_: Exception) {
                // Retry once at lower resolution
            } finally {
                pageBitmap.recycle()
            }
        }
        return SinglePageOcrOutcome.Failed
    }

    private suspend fun recognizeBitmap(recognizer: TextRecognizer, bitmap: Bitmap): Text {
        val image = InputImage.fromBitmap(bitmap, 0)
        return recognizer.process(image).awaitResult()
    }

    private fun buildNormalizedOcrOutput(
        recognized: Text,
        pageBitmap: Bitmap,
        corpusWords: MutableSet<String>
    ): Pair<NormalizedPageText, List<OcrWordBox>> {
        val bmpW = pageBitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = pageBitmap.height.toFloat().coerceAtLeast(1f)
        val blockWordMap = IdentityHashMap<OcrBlock, List<OcrWordBox>>()

        val rawBlocks = recognized.textBlocks.map { block ->
            val rect = block.boundingBox
            val blockWords = ArrayList<OcrWordBox>()
            val ocrLines = block.lines.map { line ->
                val lineRect = line.boundingBox
                for (element in line.elements) {
                    val elRect = element.boundingBox ?: continue
                    val withoutEmDashes = TextQualityEvaluator.correctOcrArtifacts(element.text)
                        .replace('\u2014', ' ')
                        .replace('\u2015', ' ')
                    val cleanWord = NewspaperTextNormalizer.cleanForSearch(withoutEmDashes)
                        .trim { !it.isLetterOrDigit() && it != '-' }
                    if (cleanWord.isNotEmpty()) {
                        blockWords.add(
                            OcrWordBox(
                                word = cleanWord,
                                leftNorm = (elRect.left / bmpW).coerceIn(0f, 1f),
                                topNorm = (elRect.top / bmpH).coerceIn(0f, 1f),
                                rightNorm = (elRect.right / bmpW).coerceIn(0f, 1f),
                                bottomNorm = (elRect.bottom / bmpH).coerceIn(0f, 1f)
                            )
                        )
                    }
                }
                OcrLine(
                    text = line.text,
                    left = lineRect?.left ?: rect?.left ?: 0,
                    top = lineRect?.top ?: rect?.top ?: 0,
                    right = lineRect?.right ?: rect?.right ?: 0,
                    bottom = lineRect?.bottom ?: rect?.bottom ?: 0
                )
            }
            val ocrBlock = OcrBlock(
                lines = ocrLines,
                left = rect?.left ?: 0,
                top = rect?.top ?: 0,
                right = rect?.right ?: 0,
                bottom = rect?.bottom ?: 0
            )
            blockWordMap[ocrBlock] = blockWords
            ocrBlock
        }

        // Emit word boxes in exact newspaper column reading order so multi-word phrase
        // highlighting matches across wrapped lines and never interleaves adjacent columns.
        val orderedBlocks = NewspaperTextNormalizer.orderBlocksInNewspaperReadingOrder(
            blocks = rawBlocks,
            pageWidth = pageBitmap.width
        )
        val orderedWordBoxes = ArrayList<OcrWordBox>()
        for (block in orderedBlocks) {
            orderedWordBoxes.addAll(blockWordMap[block].orEmpty())
        }

        corpusWords.addAll(NewspaperTextNormalizer.buildCorpusWordSet(listOf(orderedBlocks)))

        val normalized = NewspaperTextNormalizer.normalizePage(
            blocks = orderedBlocks,
            pageWidth = pageBitmap.width,
            corpusWords = corpusWords,
            applyOcrCorrection = true
        )
        return normalized to orderedWordBoxes
    }

    /**
     * Renders a page onto a white backdrop in `RGB_565` (50% less RAM than `ARGB_8888`).
     */
    private fun renderPageForOcr(
        renderer: PdfRenderer,
        pageIndex: Int,
        targetMaxDimPx: Float
    ): Bitmap? {
        return try {
            renderer.openPage(pageIndex).use { page ->
                val maxDim = maxOf(page.width, page.height).toFloat().coerceAtLeast(1f)
                val scale = (targetMaxDimPx / maxDim).coerceIn(1.25f, 3.0f)
                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Fast 28×28 grid check to skip OCR on blank filler or solid-white pages in <1 ms. */
    private fun isMostlyBlankPage(bitmap: Bitmap): Boolean {
        val steps = 28
        val stepX = (bitmap.width / steps).coerceAtLeast(1)
        val stepY = (bitmap.height / steps).coerceAtLeast(1)
        var nonWhiteSamples = 0
        var totalSamples = 0
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                if (r < 238 || g < 238 || b < 238) {
                    nonWhiteSamples++
                }
                totalSamples++
                x += stepX
            }
            y += stepY
        }
        return totalSamples > 0 && nonWhiteSamples.toFloat() / totalSamples.toFloat() < 0.004f
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    companion object {
        private const val OCR_TARGET_MAX_DIM_PX = 1850f
        private const val OCR_FALLBACK_MAX_DIM_PX = 1350f
        private val WORD_TOKEN_REGEX = Regex("""\b[A-Za-z]{4,}\b""")
    }
}
