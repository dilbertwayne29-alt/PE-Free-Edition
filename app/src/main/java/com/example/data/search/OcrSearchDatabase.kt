package com.example.data.search

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.data.model.EditionDate

enum class PageIndexSource(val storageValue: String) {
    EMBEDDED("embedded"),
    OCR("ocr"),
    NEEDS_OCR("needs_ocr"),
    FAILED("failed"),
    BLANK("blank");

    companion object {
        fun fromStorage(raw: String?): PageIndexSource {
            return entries.firstOrNull { it.storageValue == raw } ?: OCR
        }
    }
}

data class SearchResultItem(
    val date: EditionDate,
    val pageNumber: Int,
    val snippet: String,
    val highlightRanges: List<IntRange>,
    val matchCount: Int,
    val isApproximateMatch: Boolean = false,
    val source: PageIndexSource = PageIndexSource.OCR
)

/**
 * Page-normalized bounding box (0f..1f relative to rendered page width/height)
 * for highlighting matched words directly on top of the newspaper page.
 */
data class NormalizedHighlightRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrWordBox(
    val word: String,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float
)

data class IndexSummaryStats(
    val indexedEditionCount: Int = 0,
    val embeddedPageCount: Int = 0,
    val ocrPageCount: Int = 0,
    val pendingOcrPageCount: Int = 0,
    val failedPageCount: Int = 0
)

data class EditionResumeState(
    val completedPages: Set<Int> = emptySet(),
    val pendingOcrPages: Set<Int> = emptySet(),
    val failedPages: Set<Int> = emptySet()
)

/**
 * Lightweight zero-KSP SQLite + FTS4 database storing hybrid embedded-PDF and ML Kit OCR text
 * along with normalized word coordinates.
 *
 * Schema v3 tracks per-page extraction source (`embedded`, `ocr`, `needs_ocr`, `failed`, `blank`)
 * so:
 * - Embedded PDF text works immediately with zero model download.
 * - Installing the optional OCR model resumes ONLY `needs_ocr` pages.
 * - Failed pages are never silently marked complete.
 * - Searches rank exact phrases cleanly and fall back to OCR-confusion / edit-distance-1 matching.
 */
class OcrSearchDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            // WAL allows live UI searches while background indexing commits pages
            db.enableWriteAheadLogging()
        } catch (_: Exception) {
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_INDEXED_EDITIONS (
                $COL_DATE_KEY TEXT PRIMARY KEY,
                $COL_PAGE_COUNT INTEGER NOT NULL,
                $COL_PDF_SIZE INTEGER NOT NULL,
                $COL_INDEXED_AT INTEGER NOT NULL,
                $COL_IS_COMPLETE INTEGER NOT NULL DEFAULT 1,
                $COL_EMBEDDED_PAGES INTEGER NOT NULL DEFAULT 0,
                $COL_OCR_PAGES INTEGER NOT NULL DEFAULT 0,
                $COL_PENDING_OCR_PAGES INTEGER NOT NULL DEFAULT 0,
                $COL_FAILED_PAGES INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        createPageTables(db)
    }

    private fun createPageTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PAGE_TEXTS (
                $COL_DATE_KEY TEXT NOT NULL,
                $COL_PAGE_NUMBER INTEGER NOT NULL,
                $COL_DISPLAY_TEXT TEXT NOT NULL,
                $COL_SEARCH_TEXT TEXT NOT NULL,
                $COL_SOURCE TEXT NOT NULL DEFAULT 'ocr',
                PRIMARY KEY ($COL_DATE_KEY, $COL_PAGE_NUMBER)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS $TABLE_PAGE_FTS USING fts4(
                $COL_DATE_KEY,
                $COL_PAGE_NUMBER,
                $COL_DISPLAY_TEXT,
                $COL_SEARCH_TEXT,
                tokenize=unicode61
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PAGE_WORDS (
                $COL_DATE_KEY TEXT NOT NULL,
                $COL_PAGE_NUMBER INTEGER NOT NULL,
                $COL_WORD TEXT NOT NULL,
                $COL_LEFT_NORM REAL NOT NULL,
                $COL_TOP_NORM REAL NOT NULL,
                $COL_RIGHT_NORM REAL NOT NULL,
                $COL_BOTTOM_NORM REAL NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS $IDX_PAGE_WORDS_LOOKUP
            ON $TABLE_PAGE_WORDS ($COL_DATE_KEY, $COL_PAGE_NUMBER)
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            safeAlterTable(db, "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_IS_COMPLETE INTEGER NOT NULL DEFAULT 1")
            createPageTables(db)
        }
        if (oldVersion < 3) {
            safeAlterTable(db, "ALTER TABLE $TABLE_PAGE_TEXTS ADD COLUMN $COL_SOURCE TEXT NOT NULL DEFAULT 'ocr'")
            safeAlterTable(db, "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_EMBEDDED_PAGES INTEGER NOT NULL DEFAULT 0")
            safeAlterTable(db, "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_OCR_PAGES INTEGER NOT NULL DEFAULT 0")
            safeAlterTable(db, "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_PENDING_OCR_PAGES INTEGER NOT NULL DEFAULT 0")
            safeAlterTable(db, "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_FAILED_PAGES INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun safeAlterTable(db: SQLiteDatabase, sql: String) {
        try {
            db.execSQL(sql)
        } catch (_: Exception) {
            // Column already exists from partial upgrade
        }
    }

    /**
     * Returns date keys whose indexing pass has finished.
     * When [requireOcrComplete] is true, editions that still have `needs_ocr` pages are excluded
     * so installing the OCR model automatically upgrades only those scanned pages.
     */
    fun getIndexedEditionDateKeys(requireOcrComplete: Boolean = false): Set<String> {
        val keys = HashSet<String>()
        val sql = if (requireOcrComplete) {
            "SELECT $COL_DATE_KEY FROM $TABLE_INDEXED_EDITIONS WHERE $COL_IS_COMPLETE = 1 AND $COL_PENDING_OCR_PAGES = 0 AND $COL_FAILED_PAGES = 0"
        } else {
            "SELECT $COL_DATE_KEY FROM $TABLE_INDEXED_EDITIONS WHERE $COL_IS_COMPLETE = 1"
        }
        readableDatabase.rawQuery(sql, null).use { cursor ->
            while (cursor.moveToNext()) {
                keys.add(cursor.getString(0))
            }
        }
        return keys
    }

    fun isEditionIndexed(
        dateKey: String,
        expectedPdfSize: Long? = null,
        requireOcrComplete: Boolean = false
    ): Boolean {
        readableDatabase.rawQuery(
            "SELECT $COL_PDF_SIZE, $COL_IS_COMPLETE, $COL_PENDING_OCR_PAGES, $COL_FAILED_PAGES FROM $TABLE_INDEXED_EDITIONS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return false
            val isComplete = cursor.getInt(1) == 1
            if (!isComplete) return false
            if (requireOcrComplete && (cursor.getInt(2) > 0 || cursor.getInt(3) > 0)) {
                return false
            }
            if (expectedPdfSize != null && expectedPdfSize > 0L) {
                return cursor.getLong(0) == expectedPdfSize
            }
            return true
        }
    }

    /**
     * Returns per-page completion status for [dateKey] when [expectedPdfSize] matches.
     * Clears stale data automatically if the PDF file size changed on disk.
     */
    fun getEditionResumeState(dateKey: String, expectedPdfSize: Long): EditionResumeState {
        val storedSize = readableDatabase.rawQuery(
            "SELECT $COL_PDF_SIZE FROM $TABLE_INDEXED_EDITIONS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return EditionResumeState()
            cursor.getLong(0)
        }
        if (storedSize != expectedPdfSize) {
            clearEditionIndex(dateKey)
            return EditionResumeState()
        }

        val completed = HashSet<Int>()
        val pendingOcr = HashSet<Int>()
        val failed = HashSet<Int>()
        readableDatabase.rawQuery(
            "SELECT $COL_PAGE_NUMBER, $COL_SOURCE FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val pageNum = cursor.getInt(0)
                when (PageIndexSource.fromStorage(cursor.getString(1))) {
                    PageIndexSource.EMBEDDED,
                    PageIndexSource.OCR,
                    PageIndexSource.BLANK -> completed.add(pageNum)
                    PageIndexSource.NEEDS_OCR -> pendingOcr.add(pageNum)
                    PageIndexSource.FAILED -> failed.add(pageNum)
                }
            }
        }
        return EditionResumeState(
            completedPages = completed,
            pendingOcrPages = pendingOcr,
            failedPages = failed
        )
    }

    /** Convenience wrapper returning all finalized page numbers already saved for [dateKey]. */
    fun getIndexedPagesForEdition(dateKey: String, expectedPdfSize: Long): Set<Int> {
        return getEditionResumeState(dateKey, expectedPdfSize).completedPages
    }

    /** Loads existing plain text for [dateKey] to seed the de-hyphenation corpus when resuming. */
    fun getSavedDisplayTextForEdition(dateKey: String): List<String> {
        val texts = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT $COL_DISPLAY_TEXT FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY = ? AND $COL_SOURCE IN ('embedded', 'ocr')",
            arrayOf(dateKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                texts.add(cursor.getString(0))
            }
        }
        return texts
    }

    /**
     * Incrementally writes a single page (text, source, FTS4 row if searchable, and normalized
     * word bounding boxes) in one fast transaction.
     */
    fun upsertPageIndex(
        dateKey: String,
        pdfSize: Long,
        totalPageCount: Int,
        pageNumber: Int,
        normalized: NormalizedPageText,
        wordBoxes: List<OcrWordBox>,
        source: PageIndexSource = PageIndexSource.OCR
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val pageArg = pageNumber.toString()
            db.delete(
                TABLE_PAGE_TEXTS,
                "$COL_DATE_KEY = ? AND $COL_PAGE_NUMBER = ?",
                arrayOf(dateKey, pageArg)
            )
            db.delete(
                TABLE_PAGE_FTS,
                "$COL_DATE_KEY = ? AND $COL_PAGE_NUMBER = ?",
                arrayOf(dateKey, pageArg)
            )
            db.delete(
                TABLE_PAGE_WORDS,
                "$COL_DATE_KEY = ? AND $COL_PAGE_NUMBER = ?",
                arrayOf(dateKey, pageArg)
            )

            val pageValues = ContentValues().apply {
                put(COL_DATE_KEY, dateKey)
                put(COL_PAGE_NUMBER, pageNumber)
                put(COL_DISPLAY_TEXT, normalized.displayText)
                put(COL_SEARCH_TEXT, normalized.searchText)
                put(COL_SOURCE, source.storageValue)
            }
            db.insert(TABLE_PAGE_TEXTS, null, pageValues)

            // Index any non-empty extracted text (including sparse header text on needs_ocr pages
            // so users never lose searchable headers before installing optional OCR).
            if (normalized.searchText.isNotBlank() && source != PageIndexSource.FAILED && source != PageIndexSource.BLANK) {
                val ftsValues = ContentValues().apply {
                    put(COL_DATE_KEY, dateKey)
                    put(COL_PAGE_NUMBER, pageNumber)
                    put(COL_DISPLAY_TEXT, normalized.displayText)
                    put(COL_SEARCH_TEXT, normalized.searchText)
                }
                db.insert(TABLE_PAGE_FTS, null, ftsValues)
            }

            if (wordBoxes.isNotEmpty() && source != PageIndexSource.FAILED && source != PageIndexSource.BLANK) {
                val wordValues = ContentValues()
                for (box in wordBoxes) {
                    wordValues.clear()
                    wordValues.put(COL_DATE_KEY, dateKey)
                    wordValues.put(COL_PAGE_NUMBER, pageNumber)
                    wordValues.put(COL_WORD, box.word)
                    wordValues.put(COL_LEFT_NORM, box.leftNorm)
                    wordValues.put(COL_TOP_NORM, box.topNorm)
                    wordValues.put(COL_RIGHT_NORM, box.rightNorm)
                    wordValues.put(COL_BOTTOM_NORM, box.bottomNorm)
                    db.insert(TABLE_PAGE_WORDS, null, wordValues)
                }
            }

            val metaValues = ContentValues().apply {
                put(COL_DATE_KEY, dateKey)
                put(COL_PAGE_COUNT, totalPageCount)
                put(COL_PDF_SIZE, pdfSize)
                put(COL_INDEXED_AT, System.currentTimeMillis())
                put(COL_IS_COMPLETE, 0)
            }
            db.insertWithOnConflict(
                TABLE_INDEXED_EDITIONS,
                null,
                metaValues,
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Finalizes edition metadata using exact per-source page counts read back from `page_texts`.
     * Editions with failed pages stay marked incomplete (`is_complete = 0`) rather than silently
     * pretending every page succeeded.
     */
    fun markEditionIndexComplete(dateKey: String, pdfSize: Long, totalPageCount: Int) {
        var embeddedCount = 0
        var ocrCount = 0
        var pendingOcrCount = 0
        var failedCount = 0
        var accountedCount = 0

        readableDatabase.rawQuery(
            "SELECT $COL_SOURCE, COUNT(*) FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY = ? GROUP BY $COL_SOURCE",
            arrayOf(dateKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val count = cursor.getInt(1)
                accountedCount += count
                when (PageIndexSource.fromStorage(cursor.getString(0))) {
                    PageIndexSource.EMBEDDED -> embeddedCount += count
                    PageIndexSource.OCR -> ocrCount += count
                    PageIndexSource.NEEDS_OCR -> pendingOcrCount += count
                    PageIndexSource.FAILED -> failedCount += count
                    PageIndexSource.BLANK -> Unit
                }
            }
        }

        val isComplete = failedCount == 0 && accountedCount >= totalPageCount
        val metaValues = ContentValues().apply {
            put(COL_DATE_KEY, dateKey)
            put(COL_PAGE_COUNT, totalPageCount)
            put(COL_PDF_SIZE, pdfSize)
            put(COL_INDEXED_AT, System.currentTimeMillis())
            put(COL_IS_COMPLETE, if (isComplete) 1 else 0)
            put(COL_EMBEDDED_PAGES, embeddedCount)
            put(COL_OCR_PAGES, ocrCount)
            put(COL_PENDING_OCR_PAGES, pendingOcrCount)
            put(COL_FAILED_PAGES, failedCount)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_INDEXED_EDITIONS,
            null,
            metaValues,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Computes live aggregate stats across currently downloaded editions (or all indexed editions). */
    fun getSummaryStats(downloadedDateKeys: Set<String>? = null): IndexSummaryStats {
        var indexedEditions = 0
        var embeddedPages = 0
        var ocrPages = 0
        var pendingOcrPages = 0
        var failedPages = 0

        readableDatabase.rawQuery(
            """
            SELECT $COL_DATE_KEY, $COL_IS_COMPLETE, $COL_EMBEDDED_PAGES, $COL_OCR_PAGES, $COL_PENDING_OCR_PAGES, $COL_FAILED_PAGES
            FROM $TABLE_INDEXED_EDITIONS
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val dateKey = cursor.getString(0)
                if (downloadedDateKeys != null && !downloadedDateKeys.contains(dateKey)) continue
                if (cursor.getInt(1) == 1) indexedEditions++
                embeddedPages += cursor.getInt(2)
                ocrPages += cursor.getInt(3)
                pendingOcrPages += cursor.getInt(4)
                failedPages += cursor.getInt(5)
            }
        }
        return IndexSummaryStats(
            indexedEditionCount = indexedEditions,
            embeddedPageCount = embeddedPages,
            ocrPageCount = ocrPages,
            pendingOcrPageCount = pendingOcrPages,
            failedPageCount = failedPages
        )
    }

    fun getIndexedEditionCount(): Int {
        return readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_INDEXED_EDITIONS WHERE $COL_IS_COMPLETE = 1",
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    fun clearAllIndex() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_PAGE_WORDS, null, null)
            db.delete(TABLE_PAGE_FTS, null, null)
            db.delete(TABLE_PAGE_TEXTS, null, null)
            db.delete(TABLE_INDEXED_EDITIONS, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearEditionIndex(dateKey: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_PAGE_WORDS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.delete(TABLE_PAGE_FTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.delete(TABLE_PAGE_TEXTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.delete(TABLE_INDEXED_EDITIONS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Replaces an entire edition atomically (kept for unit tests & full re-index helpers). */
    fun replaceEditionIndex(
        dateKey: String,
        pdfSize: Long,
        pages: List<Pair<Int, NormalizedPageText>>,
        source: PageIndexSource = PageIndexSource.OCR
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_PAGE_WORDS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.delete(TABLE_PAGE_TEXTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            db.delete(TABLE_PAGE_FTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))

            for ((pageNumber, normalized) in pages) {
                val pageValues = ContentValues().apply {
                    put(COL_DATE_KEY, dateKey)
                    put(COL_PAGE_NUMBER, pageNumber)
                    put(COL_DISPLAY_TEXT, normalized.displayText)
                    put(COL_SEARCH_TEXT, normalized.searchText)
                    put(COL_SOURCE, source.storageValue)
                }
                db.insert(TABLE_PAGE_TEXTS, null, pageValues)

                val ftsValues = ContentValues().apply {
                    put(COL_DATE_KEY, dateKey)
                    put(COL_PAGE_NUMBER, pageNumber)
                    put(COL_DISPLAY_TEXT, normalized.displayText)
                    put(COL_SEARCH_TEXT, normalized.searchText)
                }
                db.insert(TABLE_PAGE_FTS, null, ftsValues)
            }

            val metaValues = ContentValues().apply {
                put(COL_DATE_KEY, dateKey)
                put(COL_PAGE_COUNT, pages.size)
                put(COL_PDF_SIZE, pdfSize)
                put(COL_INDEXED_AT, System.currentTimeMillis())
                put(COL_IS_COMPLETE, 1)
                put(COL_EMBEDDED_PAGES, if (source == PageIndexSource.EMBEDDED) pages.size else 0)
                put(COL_OCR_PAGES, if (source == PageIndexSource.OCR) pages.size else 0)
                put(COL_PENDING_OCR_PAGES, if (source == PageIndexSource.NEEDS_OCR) pages.size else 0)
                put(COL_FAILED_PAGES, if (source == PageIndexSource.FAILED) pages.size else 0)
            }
            db.insertWithOnConflict(
                TABLE_INDEXED_EDITIONS,
                null,
                metaValues,
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun removeEditionsNotIn(validDateKeys: Set<String>) {
        val existing = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT $COL_DATE_KEY FROM $TABLE_INDEXED_EDITIONS",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                existing.add(cursor.getString(0))
            }
        }
        val stale = existing - validDateKeys
        if (stale.isEmpty()) return

        val db = writableDatabase
        db.beginTransaction()
        try {
            for (dateKey in stale) {
                db.delete(TABLE_PAGE_WORDS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
                db.delete(TABLE_PAGE_FTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
                db.delete(TABLE_PAGE_TEXTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
                db.delete(TABLE_INDEXED_EDITIONS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private data class LogicalWordToken(
        val text: String,
        val rects: List<NormalizedHighlightRect>
    )

    private fun tokenMatchesTerm(tokenText: String, term: String, allowPrefix: Boolean): Boolean {
        return tokenText == term || (allowPrefix && term.length >= 3 && tokenText.startsWith(term))
    }

    /**
     * Returns normalized (0f..1f) highlight rectangles for words on [dateKey] / [pageNumber]
     * matching [rawQuery]. Prefers contiguous multi-word phrase matches, falls back to exact/prefix
     * individual terms, and finally falls back to OCR-confusion / edit-distance-1 word matches so
     * approximate search hits still highlight directly on the newspaper page.
     */
    fun getHighlightRects(
        dateKey: String,
        pageNumber: Int,
        rawQuery: String
    ): List<NormalizedHighlightRect> {
        val terms = extractNormalizedTerms(rawQuery)
        if (terms.isEmpty()) return emptyList()

        val words = ArrayList<OcrWordBox>()
        readableDatabase.rawQuery(
            """
            SELECT $COL_WORD, $COL_LEFT_NORM, $COL_TOP_NORM, $COL_RIGHT_NORM, $COL_BOTTOM_NORM
            FROM $TABLE_PAGE_WORDS
            WHERE $COL_DATE_KEY = ? AND $COL_PAGE_NUMBER = ?
            """.trimIndent(),
            arrayOf(dateKey, pageNumber.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                words.add(
                    OcrWordBox(
                        word = cursor.getString(0),
                        leftNorm = cursor.getFloat(1),
                        topNorm = cursor.getFloat(2),
                        rightNorm = cursor.getFloat(3),
                        bottomNorm = cursor.getFloat(4)
                    )
                )
            }
        }
        if (words.isEmpty()) return emptyList()

        val tokens = ArrayList<LogicalWordToken>(words.size)
        var idx = 0
        while (idx < words.size) {
            val box = words[idx]
            val cleaned = box.word.filter { it.isLetterOrDigit() }
            if (cleaned.isEmpty()) {
                idx++
                continue
            }
            val rect = NormalizedHighlightRect(box.leftNorm, box.topNorm, box.rightNorm, box.bottomNorm)
            val combinedText = StringBuilder(cleaned)
            val combinedRects = ArrayList<NormalizedHighlightRect>(2).apply { add(rect) }
            var currentWord = box.word
            var nextIdx = idx + 1

            // Join 2, 3, or more chained hyphen-wrapped word boxes (e.g. "inter-", "na-", "tional")
            while (nextIdx < words.size && currentWord.endsWithLineWrapHyphen()) {
                val nextBox = words[nextIdx]
                val nextCleaned = nextBox.word.filter { it.isLetterOrDigit() }
                if (nextCleaned.isEmpty()) break
                combinedText.append(nextCleaned)
                combinedRects.add(
                    NormalizedHighlightRect(
                        nextBox.leftNorm,
                        nextBox.topNorm,
                        nextBox.rightNorm,
                        nextBox.bottomNorm
                    )
                )
                currentWord = nextBox.word
                nextIdx++
            }
            tokens.add(LogicalWordToken(combinedText.toString(), combinedRects))
            idx = nextIdx
        }
        if (tokens.isEmpty()) return emptyList()

        // 1. Prefer contiguous adjacent phrase matches for multi-word queries
        if (terms.size >= 2) {
            val phraseRects = ArrayList<NormalizedHighlightRect>()
            var i = 0
            while (i <= tokens.size - terms.size) {
                var allMatched = true
                for (j in terms.indices) {
                    val isLastTerm = j == terms.lastIndex
                    if (!tokenMatchesTerm(tokens[i + j].text, terms[j], allowPrefix = isLastTerm)) {
                        allMatched = false
                        break
                    }
                }
                if (allMatched) {
                    for (j in terms.indices) {
                        phraseRects.addAll(tokens[i + j].rects)
                    }
                    i += terms.size
                } else {
                    i++
                }
            }
            if (phraseRects.isNotEmpty()) {
                return phraseRects
            }
        }

        // 2. Exact / prefix word matches
        val exactRects = ArrayList<NormalizedHighlightRect>()
        for (token in tokens) {
            if (terms.any { term -> tokenMatchesTerm(token.text, term, allowPrefix = true) }) {
                exactRects.addAll(token.rects)
            }
        }
        if (exactRects.isNotEmpty()) {
            return exactRects
        }

        // 3. Fuzzy / OCR-confusion fallback (for typos or minor OCR misreads)
        if (terms.any { it.length >= 4 }) {
            val fuzzyRects = ArrayList<NormalizedHighlightRect>()
            for (token in tokens) {
                if (terms.any { term ->
                        if (term.length < 4) tokenMatchesTerm(token.text, term, allowPrefix = true)
                        else TextQualityEvaluator.isApproximateWordMatch(token.text, term)
                    }
                ) {
                    fuzzyRects.addAll(token.rects)
                }
            }
            return fuzzyRects
        }

        return emptyList()
    }

    private fun String.endsWithLineWrapHyphen(): Boolean {
        val last = lastOrNull() ?: return false
        return last == '-' ||
            last == '\u00AD' ||
            last == '\u2010' ||
            last == '\u2011' ||
            last == '\u2012' ||
            last == '\u2013' ||
            last == '\u2212'
    }

    private fun extractNormalizedTerms(rawQuery: String): List<String> {
        return NewspaperTextNormalizer.cleanForSearch(rawQuery)
            .split(QUERY_TERM_SPLIT_REGEX)
            .map { token -> token.filter { it.isLetterOrDigit() } }
            .filter { it.length >= 2 || (it.length == 1 && it[0].isLetterOrDigit()) }
    }

    /**
     * Searches across all indexed downloaded editions:
     * 1. Fast SQLite FTS4 MATCH (prefix-enabled, hyphen-insensitive).
     * 2. Escaped substring LIKE fallback for punctuation, literal wildcards, or misses.
     * 3. Lightweight OCR-confusion & Damerau-Levenshtein-1 fallback when exact search finds nothing.
     *
     * Ranks exact multi-word phrase matches first, then newest edition date, then match count.
     */
    fun search(rawQuery: String, limit: Int = 150): List<SearchResultItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hasLiteralWildcard = trimmed.contains('%') || trimmed.contains('_')
        val ftsQuery = if (hasLiteralWildcard) null else NewspaperTextNormalizer.buildFtsMatchQuery(trimmed)
        val rows = LinkedHashMap<Pair<String, Int>, Pair<String, PageIndexSource>>()
        val sourceLookup = HashMap<Pair<String, Int>, PageIndexSource>()

        if (ftsQuery != null) {
            try {
                readableDatabase.rawQuery(
                    """
                    SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_DISPLAY_TEXT
                    FROM $TABLE_PAGE_FTS
                    WHERE $COL_SEARCH_TEXT MATCH ?
                    ORDER BY $COL_DATE_KEY DESC, CAST($COL_PAGE_NUMBER AS INTEGER) ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(ftsQuery, limit.toString())
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0)
                        val page = cursor.getInt(1)
                        val displayText = cursor.getString(2)
                        rows[key to page] = displayText to PageIndexSource.OCR
                    }
                }
            } catch (_: Exception) {
                // Fall back to LIKE query below if FTS syntax is rejected
            }
        }

        val hasSpecialPunctuation = trimmed.any { !it.isLetterOrDigit() && !it.isWhitespace() && it != '-' && it != '\'' }
        val shouldRunLikeFallback = rows.size < limit &&
            trimmed.length >= 2 &&
            (ftsQuery == null || rows.isEmpty() || hasSpecialPunctuation)

        if (shouldRunLikeFallback) {
            val cleanedLike = NewspaperTextNormalizer.cleanForSearch(trimmed)
            val escapedLike = escapeSqlLikePattern(cleanedLike)
            val likeArg = "%$escapedLike%"
            val remaining = (limit - rows.size).coerceAtLeast(1)
            readableDatabase.rawQuery(
                """
                SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_DISPLAY_TEXT, $COL_SOURCE
                FROM $TABLE_PAGE_TEXTS
                WHERE $COL_SEARCH_TEXT LIKE ? ESCAPE '\' AND $COL_SOURCE NOT IN ('failed', 'blank')
                ORDER BY $COL_DATE_KEY DESC, $COL_PAGE_NUMBER ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(likeArg, remaining.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0)
                    val page = cursor.getInt(1)
                    val pair = key to page
                    val source = PageIndexSource.fromStorage(cursor.getString(3))
                    sourceLookup[pair] = source
                    if (!rows.containsKey(pair)) {
                        rows[pair] = cursor.getString(2) to source
                    }
                }
            }
        }

        // Hydrate real page sources for FTS matches (fast PK lookup only for returned dates)
        if (rows.isNotEmpty() && sourceLookup.size < rows.size) {
            val distinctDates = rows.keys.map { it.first }.distinct()
            val placeholders = distinctDates.joinToString(",") { "?" }
            readableDatabase.rawQuery(
                "SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_SOURCE FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY IN ($placeholders)",
                distinctDates.toTypedArray()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val pair = cursor.getString(0) to cursor.getInt(1)
                    if (rows.containsKey(pair)) {
                        sourceLookup[pair] = PageIndexSource.fromStorage(cursor.getString(2))
                    }
                }
            }
        }

        // Exact matches found — rank and return
        if (rows.isNotEmpty()) {
            val normalizedPhrase = NewspaperTextNormalizer.cleanForSearch(trimmed)
            val isMultiWord = normalizedPhrase.contains(' ')
            data class ScoredResult(val item: SearchResultItem, val hasExactPhrase: Boolean)

            return rows.entries.mapNotNull { (pair, value) ->
                val date = EditionDate.fromDateKey(pair.first) ?: return@mapNotNull null
                val displayText = value.first
                val source = sourceLookup[pair] ?: value.second
                val snippet = NewspaperTextNormalizer.extractSnippet(displayText, trimmed)
                val hasExactPhrase = isMultiWord &&
                    NewspaperTextNormalizer.cleanForSearch(displayText).contains(normalizedPhrase)
                ScoredResult(
                    item = SearchResultItem(
                        date = date,
                        pageNumber = pair.second,
                        snippet = snippet.text,
                        highlightRanges = snippet.highlightRanges,
                        matchCount = snippet.matchCount.coerceAtLeast(1),
                        isApproximateMatch = false,
                        source = source
                    ),
                    hasExactPhrase = hasExactPhrase
                )
            }
                .sortedWith(
                    compareByDescending<ScoredResult> { it.hasExactPhrase }
                        .thenByDescending { it.item.date.dateKey }
                        .thenByDescending { it.item.matchCount }
                        .thenBy { it.item.pageNumber }
                )
                .map { it.item }
        }

        // 3. Fuzzy / OCR-confusion fallback when exact search returns 0 results
        if (!hasLiteralWildcard && !hasSpecialPunctuation) {
            val terms = extractNormalizedTerms(trimmed)
            if (terms.any { it.length >= 4 }) {
                val fuzzyResults = ArrayList<SearchResultItem>()
                readableDatabase.rawQuery(
                    """
                    SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_DISPLAY_TEXT, $COL_SOURCE
                    FROM $TABLE_PAGE_TEXTS
                    WHERE $COL_SOURCE NOT IN ('failed', 'blank') AND length($COL_DISPLAY_TEXT) > 0
                    ORDER BY $COL_DATE_KEY DESC, $COL_PAGE_NUMBER ASC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(MAX_FUZZY_SCAN_PAGES.toString())
                ).use { cursor ->
                    while (cursor.moveToNext() && fuzzyResults.size < limit) {
                        val dateKey = cursor.getString(0)
                        val pageNum = cursor.getInt(1)
                        val displayText = cursor.getString(2)
                        val source = PageIndexSource.fromStorage(cursor.getString(3))
                        if (TextQualityEvaluator.textContainsApproximateMatch(displayText, terms)) {
                            val date = EditionDate.fromDateKey(dateKey) ?: continue
                            val snippet = extractApproximateSnippet(displayText, terms)
                            fuzzyResults.add(
                                SearchResultItem(
                                    date = date,
                                    pageNumber = pageNum,
                                    snippet = snippet.text,
                                    highlightRanges = snippet.highlightRanges,
                                    matchCount = snippet.matchCount.coerceAtLeast(1),
                                    isApproximateMatch = true,
                                    source = source
                                )
                            )
                        }
                    }
                }
                return fuzzyResults
            }
        }

        return emptyList()
    }

    private fun extractApproximateSnippet(
        displayText: String,
        terms: List<String>,
        maxChars: Int = 156
    ): TextSnippet {
        val cleaned = displayText.replace(FUZZY_WHITESPACE_REGEX, " ").trim()
        if (cleaned.isEmpty()) return TextSnippet("", emptyList(), 0)

        val matchRanges = ArrayList<IntRange>()
        for (match in FUZZY_WORD_REGEX.findAll(cleaned)) {
            val token = match.value
            val matched = terms.any { term ->
                if (term.length < 4) token.equals(term, ignoreCase = true)
                else TextQualityEvaluator.isApproximateWordMatch(token, term)
            }
            if (matched) {
                matchRanges.add(match.range)
            }
        }

        if (matchRanges.isEmpty()) {
            val end = minOf(maxChars, cleaned.length)
            return TextSnippet(
                text = if (end < cleaned.length) cleaned.substring(0, end).trimEnd() + "…" else cleaned,
                highlightRanges = emptyList(),
                matchCount = 0
            )
        }

        val firstMatch = matchRanges.first()
        val leadContext = (maxChars * 0.34f).toInt()
        var start = (firstMatch.first - leadContext).coerceAtLeast(0)
        var end = (start + maxChars).coerceAtMost(cleaned.length)
        if (start > 0) {
            val nextSpace = cleaned.indexOf(' ', start)
            if (nextSpace in start until firstMatch.first) start = nextSpace + 1
        }
        if (end < cleaned.length) {
            val prevSpace = cleaned.lastIndexOf(' ', end)
            if (prevSpace > firstMatch.last && prevSpace > start) end = prevSpace
        }

        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < cleaned.length) "…" else ""
        val shift = prefix.length - start
        val clipped = matchRanges.mapNotNull { r ->
            val cs = maxOf(r.first, start)
            val ce = minOf(r.last, end - 1)
            if (cs <= ce) (cs + shift)..(ce + shift) else null
        }

        return TextSnippet(
            text = "$prefix${cleaned.substring(start, end)}$suffix",
            highlightRanges = clipped,
            matchCount = matchRanges.size
        )
    }

    companion object {
        private const val DATABASE_NAME = "pe_desk_ocr_search.db"
        private const val DATABASE_VERSION = 3
        private const val MAX_FUZZY_SCAN_PAGES = 400

        private const val TABLE_INDEXED_EDITIONS = "indexed_editions"
        private const val TABLE_PAGE_TEXTS = "page_texts"
        private const val TABLE_PAGE_FTS = "page_fts"
        private const val TABLE_PAGE_WORDS = "page_words"
        private const val IDX_PAGE_WORDS_LOOKUP = "idx_page_words_lookup"

        private const val COL_DATE_KEY = "date_key"
        private const val COL_PAGE_NUMBER = "page_number"
        private const val COL_DISPLAY_TEXT = "display_text"
        private const val COL_SEARCH_TEXT = "search_text"
        private const val COL_SOURCE = "source"
        private const val COL_PAGE_COUNT = "page_count"
        private const val COL_PDF_SIZE = "pdf_size"
        private const val COL_INDEXED_AT = "indexed_at"
        private const val COL_IS_COMPLETE = "is_complete"
        private const val COL_EMBEDDED_PAGES = "embedded_page_count"
        private const val COL_OCR_PAGES = "ocr_page_count"
        private const val COL_PENDING_OCR_PAGES = "pending_ocr_page_count"
        private const val COL_FAILED_PAGES = "failed_page_count"

        private const val COL_WORD = "word"
        private const val COL_LEFT_NORM = "left_norm"
        private const val COL_TOP_NORM = "top_norm"
        private const val COL_RIGHT_NORM = "right_norm"
        private const val COL_BOTTOM_NORM = "bottom_norm"

        private val QUERY_TERM_SPLIT_REGEX = Regex("[\\s-]+")
        private val FUZZY_WHITESPACE_REGEX = Regex("\\s+")
        private val FUZZY_WORD_REGEX = Regex("[A-Za-z0-9']+")

        private fun escapeSqlLikePattern(raw: String): String {
            return raw
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
        }
    }
}
