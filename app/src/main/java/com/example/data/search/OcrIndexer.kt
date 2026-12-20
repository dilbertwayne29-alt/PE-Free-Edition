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
 * Uses Android's PdfRenderer + bundled Google ML Kit Latin Text Recognition (zero API keys,
 * zero network calls). Renders each page cleanly onto a white background, collects raw OCR blocks
 * across the entire edition first so self-corpus word checking can accurately rejoin wrapped
 * hyphenated newspaper words (including proper nouns and ALL-CAPS headlines), and persists the
 * normalized results into SQLite FTS4 in a single transaction.
 */
class OcrIndexer(
    private val database: OcrSearchDatabase
) {

    /**
     * Indexes a single PDF edition page-by-page using on-device ML Kit OCR.
     * Emits progress via [onPageProgress] (`currentPage`, `totalPages`).
     */
    suspend fun indexEditionPdf(
        date: EditionDate,
        pdfFile: File,
        onPageProgress: (currentPage: Int, totalPages: Int) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() <= 50_000L) return@withContext false

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) return@withContext false

            val rawPagesBlocks = ArrayList<Pair<Int, Pair<Int, List<OcrBlock>>>>(totalPages)

            for (pageIndex in 0 until totalPages) {
                currentCoroutineContext().ensureActive()
                val pageNumber = pageIndex + 1
                onPageProgress(pageNumber, totalPages)

                val pageBitmap = renderPageForOcr(renderer, pageIndex) ?: continue
                try {
                    val image = InputImage.fromBitmap(pageBitmap, 0)
                    val recognized: Text = recognizer.process(image).awaitResult()
                    val blocks = recognized.textBlocks.map { block ->
                        val rect = block.boundingBox
                        val ocrLines = block.lines.map { line ->
                            val lineRect = line.boundingBox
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
                    rawPagesBlocks.add(pageNumber to (pageBitmap.width to blocks))
                } finally {
                    pageBitmap.recycle()
                }
            }

            // Build edition-wide unhyphenated word corpus so ambiguous wraps like
            // "Blooms-\nburg" or "BLOOMS-\nBURG" resolve cleanly when seen intact elsewhere.
            val corpusWords = NewspaperTextNormalizer.buildCorpusWordSet(
                rawPagesBlocks.map { it.second.second }
            )

            val normalizedPages = rawPagesBlocks.map { (pageNumber, widthAndBlocks) ->
                val (pageWidth, blocks) = widthAndBlocks
                pageNumber to NewspaperTextNormalizer.normalizePage(
                    blocks = blocks,
                    pageWidth = pageWidth,
                    corpusWords = corpusWords
                )
            }

            database.replaceEditionIndex(
                dateKey = date.dateKey,
                pdfSize = pdfFile.length(),
                pages = normalizedPages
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
    }
}
