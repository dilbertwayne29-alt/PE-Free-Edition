package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.PEDashApplication
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.model.PageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

class NewspaperRepository(private val context: Context) {

    private val okHttpClient: OkHttpClient =
        (context.applicationContext as? PEDashApplication)?.okHttpClient ?: OkHttpClient()

    private val pdfCacheDir = File(context.cacheDir, "pdf_editions").apply {
        if (!exists()) mkdirs()
    }

    suspend fun checkEdition(date: EditionDate): EditionInfo = withContext(Dispatchers.IO) {
        val frontPageUrl = date.toPageImageUrl(1)
        val pdfUrl = date.toPdfUrl()

        // 1. Check if front page image exists
        val frontPageExists = checkUrlExists(frontPageUrl)

        if (!frontPageExists) {
            // Also test PDF existence in case front page naming was different
            val (pdfExists, pdfSize) = checkPdfExists(pdfUrl)
            if (!pdfExists) {
                return@withContext EditionInfo(
                    date = date,
                    isAvailable = false,
                    pageCount = 0,
                    pdfSize = 0L,
                    pages = emptyList(),
                    errorMessage = "No edition found for ${date.formatShortDisplay()}."
                )
            } else {
                return@withContext EditionInfo(
                    date = date,
                    isAvailable = true,
                    pageCount = 1,
                    pdfSize = pdfSize,
                    pages = listOf(PageItem(1, frontPageUrl))
                )
            }
        }

        // 2. Discover total pages by checking lightweight thumbnail headers in parallel
        val totalPages = detectTotalPages(date)
        val pages = (1..totalPages).map { pageNum ->
            PageItem(
                pageNumber = pageNum,
                imageUrl = date.toPageImageUrl(pageNum)
            )
        }

        // 3. Check PDF size via HEAD request (does not download the PDF)
        val (_, pdfSize) = checkPdfExists(pdfUrl)

        EditionInfo(
            date = date,
            isAvailable = true,
            pageCount = totalPages,
            pdfSize = pdfSize,
            pages = pages
        )
    }

    private suspend fun detectTotalPages(date: EditionDate): Int = coroutineScope {
        var maxConfirmed = 1
        val batch1 = (2..20).map { p ->
            async(Dispatchers.IO) {
                val exists = checkUrlExists(date.toPageImageUrl(p))
                p to exists
            }
        }.awaitAll()

        val highestInBatch1 = batch1.filter { it.second }.maxOfOrNull { it.first } ?: 1
        maxConfirmed = highestInBatch1

        if (maxConfirmed >= 20) {
            val batch2 = (21..40).map { p ->
                async(Dispatchers.IO) {
                    val exists = checkUrlExists(date.toPageImageUrl(p))
                    p to exists
                }
            }.awaitAll()
            val highestInBatch2 = batch2.filter { it.second }.maxOfOrNull { it.first } ?: maxConfirmed
            maxConfirmed = highestInBatch2
        }

        maxConfirmed
    }

    private fun checkUrlExists(url: String): Boolean {
        return try {
            val request = Request.Builder()
                .url(url)
                .head()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun checkPdfExists(url: String): Pair<Boolean, Long> {
        return try {
            val request = Request.Builder()
                .url(url)
                .head()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val contentLength = response.header("Content-Length")?.toLongOrNull() ?: 0L
                    Pair(true, contentLength)
                } else {
                    Pair(false, 0L)
                }
            }
        } catch (e: Exception) {
            Pair(false, 0L)
        }
    }

    fun getCachedPdf(date: EditionDate): File? {
        val targetFile = File(pdfCacheDir, "PE-${date.dateKey}.pdf")
        return if (targetFile.exists() && targetFile.length() > 50_000) targetFile else null
    }

    suspend fun downloadPdf(
        date: EditionDate,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val targetFile = File(pdfCacheDir, "PE-${date.dateKey}.pdf")
        if (targetFile.exists() && targetFile.length() > 50_000) {
            withContext(Dispatchers.Main) {
                onProgress(1f)
            }
            return@withContext targetFile
        }

        val tempFile = File(pdfCacheDir, "PE-${date.dateKey}.tmp")
        val request = Request.Builder()
            .url(date.toPdfUrl())
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw Exception("Failed to download PDF: HTTP ${response.code}")
            }

            val body = response.body ?: throw Exception("Empty PDF response body")
            val totalBytes = body.contentLength()
            var bytesReadTotal = 0L

            body.byteStream().use { input: InputStream ->
                FileOutputStream(tempFile).use { output: FileOutputStream ->
                    val buffer = ByteArray(32 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        bytesReadTotal += read
                        if (totalBytes > 0) {
                            val progress = (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            withContext(Dispatchers.Main) {
                                onProgress(progress)
                            }
                        }
                    }
                    output.flush()
                }
            }
        }

        if (tempFile.renameTo(targetFile)) {
            withContext(Dispatchers.Main) {
                onProgress(1f)
            }
            targetFile
        } else {
            tempFile
        }
    }

    suspend fun copyPdfToUri(sourceFile: File, destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
                output.flush()
                true
            } ?: false
        } catch (e: Exception) {
            false
        }
    }
}
