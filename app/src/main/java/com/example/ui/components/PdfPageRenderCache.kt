package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Thread-safe two-tier in-memory cache for rendered PDF pages:
 * - Standard tier (~1800px max dim, LRU-bounded to ~36 MB): keeps current, previous, and next
 *   pages/editions pre-rendered so adjacent carousel slides appear immediately with zero flash.
 * - High-definition tier (~3200px max dim, single active slot): upgrades the active page in the
 *   background so deep pinch-zooming remains razor-sharp without risking OOM.
 */
object PdfPageRenderCache {

    private val renderMutex = Mutex()
    private val hdLock = Any()
    private val clearEpoch = AtomicInteger(0)

    private val standardCache = object : LruCache<String, Bitmap>(36 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }

    private var hdKey: String? = null
    private var hdBitmap: Bitmap? = null

    private fun buildKey(pdfFile: File, pageNumber: Int): String {
        return "${pdfFile.absolutePath}#${pdfFile.lastModified()}#p$pageNumber"
    }

    fun getBestCachedBitmap(
        pdfFile: File?,
        pageNumber: Int,
        preferHd: Boolean = false
    ): Bitmap? {
        if (pdfFile == null || pageNumber < 1) return null
        val key = buildKey(pdfFile, pageNumber)
        if (preferHd) {
            val cachedHd = synchronized(hdLock) {
                if (hdKey == key) hdBitmap else null
            }
            if (cachedHd != null) return cachedHd
        }
        return standardCache.get(key)
    }

    fun getHdCachedBitmap(pdfFile: File?, pageNumber: Int): Bitmap? {
        if (pdfFile == null || pageNumber < 1) return null
        val key = buildKey(pdfFile, pageNumber)
        return synchronized(hdLock) {
            if (hdKey == key) hdBitmap else null
        }
    }

    fun clear() {
        clearEpoch.incrementAndGet()
        standardCache.evictAll()
        synchronized(hdLock) {
            hdKey = null
            hdBitmap = null
        }
    }

    suspend fun getOrRenderStandard(pdfFile: File, pageNumber: Int): Bitmap? {
        if (!pdfFile.exists() || pageNumber < 1) return null
        val key = buildKey(pdfFile, pageNumber)
        standardCache.get(key)?.let { return it }

        val epoch = clearEpoch.get()
        val rendered = renderPdfPage(
            pdfFile = pdfFile,
            pageNumber = pageNumber,
            targetMaxDim = 1800f,
            minMultiplier = 1.2f,
            maxMultiplier = 2.6f
        )
        if (rendered != null && clearEpoch.get() == epoch) {
            standardCache.put(key, rendered)
        }
        return rendered
    }

    suspend fun getOrRenderHd(pdfFile: File, pageNumber: Int): Bitmap? {
        if (!pdfFile.exists() || pageNumber < 1) return null
        val key = buildKey(pdfFile, pageNumber)
        synchronized(hdLock) {
            if (hdKey == key) {
                hdBitmap?.let { return it }
            }
        }

        val epoch = clearEpoch.get()
        val rendered = renderPdfPage(
            pdfFile = pdfFile,
            pageNumber = pageNumber,
            targetMaxDim = 3200f,
            minMultiplier = 2.0f,
            maxMultiplier = 4.0f
        )
        if (rendered != null && clearEpoch.get() == epoch) {
            synchronized(hdLock) {
                if (clearEpoch.get() == epoch) {
                    hdKey = key
                    hdBitmap = rendered
                }
            }
        }
        return rendered
    }

    private suspend fun renderPdfPage(
        pdfFile: File,
        pageNumber: Int,
        targetMaxDim: Float,
        minMultiplier: Float,
        maxMultiplier: Float
    ): Bitmap? = withContext(Dispatchers.IO) {
        renderMutex.withLock {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                if (renderer.pageCount <= 0) return@withLock null
                val pageIndex = (pageNumber - 1).coerceIn(0, renderer.pageCount - 1)
                renderer.openPage(pageIndex).use { page ->
                    val maxDim = maxOf(page.width, page.height).toFloat().coerceAtLeast(1f)
                    val densityMultiplier = (targetMaxDim / maxDim).coerceIn(minMultiplier, maxMultiplier)
                    val bmpW = (page.width * densityMultiplier).toInt().coerceAtLeast(1)
                    val bmpH = (page.height * densityMultiplier).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            } finally {
                try {
                    renderer?.close()
                    pfd?.close()
                } catch (_: Exception) {
                }
            }
        }
    }
}
