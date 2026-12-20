package com.example.data.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.data.model.EditionDate
import com.example.data.prefs.UserSettings
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class StorageStats(
    val savedEditionCount: Int,
    val tempCacheBytes: Long
)

/**
 * Manages downloaded PDF storage using Android Scoped Storage (zero storage permissions):
 * - Default: public "Downloads/PE Desk" via MediaStore.Downloads on API 29+
 *   (or app-specific external Downloads/PE Desk on API 24-28).
 * - Custom: any user-selected folder via Storage Access Framework (OpenDocumentTree).
 * Keeps a fast local working copy in cacheDir for PdfRenderer random-access rendering.
 */
class PdfStorageManager(private val context: Context) {

    val localWorkingDir: File = File(context.cacheDir, "pdf_editions").apply {
        if (!exists()) mkdirs()
    }

    private fun legacyDefaultDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(base, DEFAULT_SUBFOLDER).apply {
            if (!exists()) mkdirs()
        }
    }

    fun buildDefaultDownloadsInitialUri(): Uri {
        return Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2FPE%20Desk")
    }

    fun pdfFileName(date: EditionDate): String = "PE-${date.dateKey}.pdf"

    fun parseDateKeyFromFileName(name: String?): String? {
        if (name == null) return null
        if (!name.startsWith("PE-") || !name.endsWith(".pdf", ignoreCase = true)) return null
        val key = name.removePrefix("PE-").dropLast(4)
        return if (key.length == 8 && key.all { it.isDigit() }) key else null
    }

    fun getLocalWorkingPdf(date: EditionDate): File? {
        val file = File(localWorkingDir, pdfFileName(date))
        return if (file.exists() && file.length() > MIN_VALID_PDF_BYTES) file else null
    }

    /**
     * Returns a fast local readable File if cached, or restores it from the active download
     * directory (custom SAF folder or Downloads/PE Desk) if already saved there.
     */
    fun getOrRestorePdf(date: EditionDate, settings: UserSettings): File? {
        getLocalWorkingPdf(date)?.let { return it }

        val targetFile = File(localWorkingDir, pdfFileName(date))
        val restored = if (settings.isUsingCustomFolder) {
            restoreFromSafFolder(Uri.parse(settings.customDownloadTreeUri), date, targetFile)
        } else {
            restoreFromDefaultDownloads(date, targetFile)
        }
        return if (restored && targetFile.exists() && targetFile.length() > MIN_VALID_PDF_BYTES) {
            targetFile
        } else {
            if (targetFile.exists() && targetFile.length() <= MIN_VALID_PDF_BYTES) {
                targetFile.delete()
            }
            null
        }
    }

    /**
     * Saves a validated local PDF file into the user's configured download folder
     * (Downloads/PE Desk by default, or their chosen SAF directory).
     */
    fun savePdfToUserDirectory(
        sourcePdf: File,
        date: EditionDate,
        settings: UserSettings
    ): Boolean {
        if (!sourcePdf.exists() || sourcePdf.length() <= MIN_VALID_PDF_BYTES) return false
        return if (settings.isUsingCustomFolder) {
            val treeUri = Uri.parse(settings.customDownloadTreeUri)
            saveToSafFolder(sourcePdf, date, treeUri)
        } else {
            saveToDefaultDownloads(sourcePdf, date)
        }
    }

    /**
     * Lists all edition YYYYMMDD date keys currently saved either in the user's configured
     * download directory or in the local working cache.
     */
    fun getAllAvailableDateKeys(settings: UserSettings): Set<String> {
        val result = HashSet<String>()

        // Local working cache
        localWorkingDir.listFiles()?.forEach { file ->
            if (file.length() > MIN_VALID_PDF_BYTES) {
                parseDateKeyFromFileName(file.name)?.let { result.add(it) }
            }
        }

        // Configured user directory
        if (settings.isUsingCustomFolder) {
            result.addAll(listSafFolderDateKeys(Uri.parse(settings.customDownloadTreeUri)))
        } else {
            result.addAll(listDefaultDownloadsDateKeys())
        }

        return result
    }

    fun computeStorageStats(settings: UserSettings): StorageStats {
        val savedCount = getAllAvailableDateKeys(settings).size
        var cacheBytes = 0L
        cacheBytes += directorySizeBytes(localWorkingDir)
        cacheBytes += directorySizeBytes(File(context.cacheDir, "image_cache"))
        return StorageStats(
            savedEditionCount = savedCount,
            tempCacheBytes = cacheBytes
        )
    }

    fun clearLocalWorkingCache(protectedFileNames: Set<String> = emptySet()) {
        localWorkingDir.listFiles()?.forEach { file ->
            if (file.name in protectedFileNames) return@forEach
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.listFiles()?.forEach { child ->
            total += if (child.isDirectory) directorySizeBytes(child) else child.length()
        }
        return total
    }

    private fun saveToDefaultDownloads(sourcePdf: File, date: EditionDate): Boolean {
        val fileName = pdfFileName(date)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_SUBFOLDER"
                val previousUris = findAllMediaStorePdfUris(fileName)

                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, PDF_MIME_TYPE)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val insertedUri = resolver.insert(collection, values) ?: return false
                try {
                    val copiedBytes = resolver.openOutputStream(insertedUri)?.use { out ->
                        val bytes = FileInputStream(sourcePdf).use { input ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                        out.flush()
                        bytes
                    } ?: run {
                        try {
                            resolver.delete(insertedUri, null, null)
                        } catch (_: Exception) {
                        }
                        return false
                    }
                    if (copiedBytes <= MIN_VALID_PDF_BYTES) {
                        try {
                            resolver.delete(insertedUri, null, null)
                        } catch (_: Exception) {
                        }
                        return false
                    }

                    val readyValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, readyValues, null, null)

                    // Delete older duplicates only after the replacement has been completely written
                    previousUris.forEach { oldUri ->
                        if (oldUri != insertedUri) {
                            try {
                                resolver.delete(oldUri, null, null)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    true
                } catch (_: Exception) {
                    try {
                        resolver.delete(insertedUri, null, null)
                    } catch (_: Exception) {
                    }
                    false
                }
            } catch (_: Exception) {
                false
            }
        } else {
            try {
                val dest = File(legacyDefaultDir(), fileName)
                FileInputStream(sourcePdf).use { input ->
                    FileOutputStream(dest).use { out ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                        out.flush()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun restoreFromDefaultDownloads(date: EditionDate, targetFile: File): Boolean {
        val fileName = pdfFileName(date)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val uri = findMediaStorePdfUri(fileName) ?: return false
                copyUriToFile(uri, targetFile)
            } catch (_: Exception) {
                false
            }
        } else {
            try {
                val source = File(legacyDefaultDir(), fileName)
                if (!source.exists() || source.length() <= MIN_VALID_PDF_BYTES) return false
                FileInputStream(source).use { input ->
                    FileOutputStream(targetFile).use { out ->
                        input.copyTo(out, bufferSize = 32 * 1024)
                        out.flush()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun listDefaultDownloadsDateKeys(): Set<String> {
        val result = HashSet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val projection = arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE
                )
                val exactPath = "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_SUBFOLDER"
                val exactPathSlash = "$exactPath/"
                val selection = "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?) AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf(exactPath, exactPathSlash, "PE-%.pdf")
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    while (cursor.moveToNext()) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                        val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                        if (size > MIN_VALID_PDF_BYTES) {
                            parseDateKeyFromFileName(name)?.let { result.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        } else {
            legacyDefaultDir().listFiles()?.forEach { file ->
                if (file.length() > MIN_VALID_PDF_BYTES) {
                    parseDateKeyFromFileName(file.name)?.let { result.add(it) }
                }
            }
        }
        return result
    }

    private fun findAllMediaStorePdfUris(fileName: String): List<Uri> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val matches = ArrayList<Uri>()
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val exactPath = "${Environment.DIRECTORY_DOWNLOADS}/$DEFAULT_SUBFOLDER"
        val exactPathSlash = "$exactPath/"
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND (${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val selectionArgs = arrayOf(fileName, exactPath, exactPathSlash)
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
            while (idIdx >= 0 && cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                matches.add(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id))
            }
        }
        return matches
    }

    private fun findMediaStorePdfUri(fileName: String): Uri? {
        return findAllMediaStorePdfUris(fileName).firstOrNull()
    }

    private fun saveToSafFolder(sourcePdf: File, date: EditionDate, treeUri: Uri): Boolean {
        return try {
            val resolver = context.contentResolver
            val fileName = pdfFileName(date)
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)

            val existingUri = findSafChildUri(treeUri, fileName)
            val targetDocUri = existingUri
                ?: DocumentsContract.createDocument(resolver, parentDocUri, PDF_MIME_TYPE, fileName)
                ?: return false

            resolver.openOutputStream(targetDocUri, "wt")?.use { out ->
                FileInputStream(sourcePdf).use { input ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
                out.flush()
            } ?: return false
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun restoreFromSafFolder(treeUri: Uri, date: EditionDate, targetFile: File): Boolean {
        return try {
            val childUri = findSafChildUri(treeUri, pdfFileName(date)) ?: return false
            copyUriToFile(childUri, targetFile)
        } catch (_: Exception) {
            false
        }
    }

    private fun listSafFolderDateKeys(treeUri: Uri): Set<String> {
        val result = HashSet<String>()
        try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val hasSize = sizeIdx >= 0 && !cursor.isNull(sizeIdx)
                    val size = if (hasSize) cursor.getLong(sizeIdx) else -1L
                    if (size < 0L || size > MIN_VALID_PDF_BYTES) {
                        parseDateKeyFromFileName(name)?.let { result.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun findSafChildUri(treeUri: Uri, fileName: String): Uri? {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                if (name.equals(fileName, ignoreCase = true) && idIdx >= 0) {
                    val docId = cursor.getString(idIdx)
                    return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                }
            }
        }
        return null
    }

    private fun copyUriToFile(uri: Uri, targetFile: File): Boolean {
        val tempFile = File(localWorkingDir, "${targetFile.name}.restore")
        return try {
            val opened = context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                    out.flush()
                }
                true
            } ?: false
            if (!opened || tempFile.length() <= MIN_VALID_PDF_BYTES) {
                if (tempFile.exists()) tempFile.delete()
                return false
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile.exists() && targetFile.length() > MIN_VALID_PDF_BYTES
        } catch (_: Exception) {
            if (tempFile.exists()) tempFile.delete()
            false
        }
    }

    companion object {
        const val DEFAULT_SUBFOLDER = "PE Desk"
        private const val PDF_MIME_TYPE = "application/pdf"
        private const val MIN_VALID_PDF_BYTES = 50_000L
    }
}
