package com.example.data.search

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
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrIndexStatus(
    val isIndexing: Boolean = false,
    val currentDate: EditionDate? = null,
    val currentPage: Int = 0,
    val totalPagesInEdition: Int = 0,
    val indexedEditionCount: Int = 0,
    val totalDownloadedEditionCount: Int = 0
)

/**
 * Offline on-device OCR indexer for downloaded Press Enterprise PDF editions.
 * Uses Android's PdfRenderer + on-demand Google Play Services ML Kit Latin Text Recognition
 * (zero API keys, no bundled model bloat).
 *
 * Indexes incrementally **page-by-page**: each page's normalized text and word bounding boxes
 * are committed to SQLite FTS4 immediately after scanning so live search results appear right
 * away, on-page highlighting works cleanly, and interrupted scans resume from the next page.
 */
class OcrIndexer(
    private val database: OcrSearchDatabase
) {

    /**
     * Indexes a single PDF edition page-by-page using on-device ML Kit OCR.
     * Skips pages already persisted for the same PDF size so interrupted scans resume instantly.
     * Calls [onPageProgress] before scanning each page and [onPageIndexed] after committing it.
     */
    suspend fun indexEditionPdf(
        date: EditionDate,
        pdfFile: File,
        onPageProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> },
        onPageIndexed: (pageNumber: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() <= 50_000L) return@withContext false

        val pdfSize = pdfFile.length()
        val alreadyIndexedPages = database.getIndexedPagesForEdition(date.dateKey, pdfSize)

        // Seed the de-hyphenation corpus from any pages already saved for this edition
        val corpusWords = HashSet<String>()
        if (alreadyIndexedPages.isNotEmpty()) {
            val savedTexts = database.getSavedDisplayTextForEdition(date.dateKey)
            for (text in savedTexts) {
                WORD_TOKEN_REGEX.findAll(text).forEach { match ->
                    corpusWords.add(match.value.lowercase())
                }
            }
        }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) return@withContext false

            for (pageIndex in 0 until totalPages) {
                currentCoroutineContext().ensureActive()
                val pageNumber = pageIndex + 1

                if (alreadyIndexedPages.contains(pageNumber)) {
                    onPageProgress(pageNumber, totalPages)
                    continue
                }

                onPageProgress(pageNumber, totalPages)

                val pageBitmap = renderPageForOcr(renderer, pageIndex) ?: continue
                try {
                    val bmpW = pageBitmap.width.toFloat().coerceAtLeast(1f)
                    val bmpH = pageBitmap.height.toFloat().coerceAtLeast(1f)
                    val image = InputImage.fromBitmap(pageBitmap, 0)
                    val recognized: Text = recognizer.process(image).awaitResult()

                    val wordBoxes = ArrayList<OcrWordBox>()
                    val blocks = recognized.textBlocks.map { block ->
                        val rect = block.boundingBox
                        val ocrLines = block.lines.map { line ->
                            val lineRect = line.boundingBox
                            for (element in line.elements) {
                                val elRect = element.boundingBox ?: continue
                                val cleanWord = NewspaperTextNormalizer.cleanForSearch(element.text)
                                    .trim { !it.isLetterOrDigit() && it != '-' }
                                if (cleanWord.isNotEmpty()) {
                                    wordBoxes.add(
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
                        OcrBlock(
                            lines = ocrLines,
                            left = rect?.left ?: 0,
                            top = rect?.top ?: 0,
                            right = rect?.right ?: 0,
                            bottom = rect?.bottom ?: 0
                        )
                    }

                    // Grow edition-wide unhyphenated word corpus incrementally as each page completes
                    corpusWords.addAll(NewspaperTextNormalizer.buildCorpusWordSet(listOf(blocks)))

                    val normalized = NewspaperTextNormalizer.normalizePage(
                        blocks = blocks,
                        pageWidth = pageBitmap.width,
                        corpusWords = corpusWords
                    )

                    // Persist immediately so matches appear live and progress survives app closes
                    database.upsertPageIndex(
                        dateKey = date.dateKey,
                        pdfSize = pdfSize,
                        totalPageCount = totalPages,
                        pageNumber = pageNumber,
                        normalized = normalized,
                        wordBoxes = wordBoxes
                    )
                    onPageIndexed(pageNumber, totalPages)
                } finally {
                    pageBitmap.recycle()
                }
            }

            database.markEditionIndexComplete(
                dateKey = date.dateKey,
                pdfSize = pdfSize,
                totalPageCount = totalPages
            )
            true
        } finally {
            try {
                renderer?.close()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
            try {
                recognizer.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Renders a newspaper page at ~2200px max dimension (white backdrop) so dense narrow columns
     * and tiny line-end hyphens stay sharp for ML Kit without risking excessive memory use.
     */
    private fun renderPageForOcr(renderer: PdfRenderer, pageIndex: Int): Bitmap? {
        return try {
            renderer.openPage(pageIndex).use { page ->
                val maxDim = maxOf(page.width, page.height).toFloat().coerceAtLeast(1f)
                val scale = (OCR_TARGET_MAX_DIM_PX / maxDim).coerceIn(1.5f, 3.2f)
                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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
        private const val OCR_TARGET_MAX_DIM_PX = 2200f
        private val WORD_TOKEN_REGEX = Regex("""\b[A-Za-z]{4,}\b""")
    }
}
