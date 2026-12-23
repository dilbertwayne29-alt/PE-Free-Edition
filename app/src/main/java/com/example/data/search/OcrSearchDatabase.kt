package com.example.data.search

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.data.model.EditionDate

data class SearchResultItem(
    val date: EditionDate,
    val pageNumber: Int,
    val snippet: String,
    val highlightRanges: List<IntRange>,
    val matchCount: Int
)

/**
 * Page-normalized bounding box (0f..1f relative to rendered page width/height)
 * for highlighting OCR-matched words directly on top of the newspaper page.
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

/**
 * Lightweight zero-KSP SQLite + FTS4 database storing OCR-extracted text and normalized word
 * coordinates for all downloaded editions. Supports page-by-page incremental persistence so
 * search results appear live and interrupted scans resume cleanly.
 */
class OcrSearchDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_INDEXED_EDITIONS (
                $COL_DATE_KEY TEXT PRIMARY KEY,
                $COL_PAGE_COUNT INTEGER NOT NULL,
                $COL_PDF_SIZE INTEGER NOT NULL,
                $COL_INDEXED_AT INTEGER NOT NULL,
                $COL_IS_COMPLETE INTEGER NOT NULL DEFAULT 1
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
        // Non-destructive upgrade from v1 -> v2: keep existing indexed text while adding
        // incremental completion flag and normalized word bounding boxes.
        if (oldVersion < 2) {
            try {
                db.execSQL(
                    "ALTER TABLE $TABLE_INDEXED_EDITIONS ADD COLUMN $COL_IS_COMPLETE INTEGER NOT NULL DEFAULT 1"
                )
            } catch (_: Exception) {
                // Column may already exist if upgraded partially
            }
            createPageTables(db)
        }
    }

    /** Returns date keys whose full edition index has completed. */
    fun getIndexedEditionDateKeys(): Set<String> {
        val keys = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT $COL_DATE_KEY FROM $TABLE_INDEXED_EDITIONS WHERE $COL_IS_COMPLETE = 1",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                keys.add(cursor.getString(0))
            }
        }
        return keys
    }

    fun isEditionIndexed(dateKey: String, expectedPdfSize: Long? = null): Boolean {
        readableDatabase.rawQuery(
            "SELECT $COL_PDF_SIZE, $COL_IS_COMPLETE FROM $TABLE_INDEXED_EDITIONS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return false
            val isComplete = cursor.getInt(1) == 1
            if (!isComplete) return false
            if (expectedPdfSize != null && expectedPdfSize > 0L) {
                return cursor.getLong(0) == expectedPdfSize
            }
            return true
        }
    }

    /**
     * Returns page numbers already saved for [dateKey] if its recorded PDF size matches
     * [expectedPdfSize], allowing interrupted scans to resume cleanly from the next page.
     */
    fun getIndexedPagesForEdition(dateKey: String, expectedPdfSize: Long): Set<Int> {
        val storedSize = readableDatabase.rawQuery(
            "SELECT $COL_PDF_SIZE FROM $TABLE_INDEXED_EDITIONS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return emptySet()
            cursor.getLong(0)
        }
        if (storedSize != expectedPdfSize) {
            // PDF changed on disk; wipe stale rows so it re-indexes cleanly
            clearEditionIndex(dateKey)
            return emptySet()
        }

        val pages = HashSet<Int>()
        readableDatabase.rawQuery(
            "SELECT $COL_PAGE_NUMBER FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                pages.add(cursor.getInt(0))
            }
        }
        return pages
    }

    /** Loads existing plain text for [dateKey] to seed the de-hyphenation corpus when resuming. */
    fun getSavedDisplayTextForEdition(dateKey: String): List<String> {
        val texts = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT $COL_DISPLAY_TEXT FROM $TABLE_PAGE_TEXTS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                texts.add(cursor.getString(0))
            }
        }
        return texts
    }

    /**
     * Incrementally writes a single scanned page (text, FTS4 row, and normalized word boxes)
     * in one fast transaction so matches become searchable right away and progress persists.
     */
    fun upsertPageIndex(
        dateKey: String,
        pdfSize: Long,
        totalPageCount: Int,
        pageNumber: Int,
        normalized: NormalizedPageText,
        wordBoxes: List<OcrWordBox>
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
            }
            db.insert(TABLE_PAGE_TEXTS, null, pageValues)

            val ftsValues = ContentValues().apply {
                put(COL_DATE_KEY, dateKey)
                put(COL_PAGE_NUMBER, pageNumber)
                put(COL_DISPLAY_TEXT, normalized.displayText)
                put(COL_SEARCH_TEXT, normalized.searchText)
            }
            db.insert(TABLE_PAGE_FTS, null, ftsValues)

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

    fun markEditionIndexComplete(dateKey: String, pdfSize: Long, totalPageCount: Int) {
        val metaValues = ContentValues().apply {
            put(COL_DATE_KEY, dateKey)
            put(COL_PAGE_COUNT, totalPageCount)
            put(COL_PDF_SIZE, pdfSize)
            put(COL_INDEXED_AT, System.currentTimeMillis())
            put(COL_IS_COMPLETE, 1)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_INDEXED_EDITIONS,
            null,
            metaValues,
            SQLiteDatabase.CONFLICT_REPLACE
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
        pages: List<Pair<Int, NormalizedPageText>>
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
     * matching [rawQuery]. Handles exact matches, prefix matches, hyphenated compounds, and
     * words split across a line wrap (e.g. "blooms-" + "burg"). For multi-word queries,
     * prefers contiguous phrase matches when present and falls back to individual term matches.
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

        // Build logical word sequence, merging wrapped hyphenated pairs ("blooms-" + "burg")
        // while keeping both bounding boxes attached to the logical token.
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
            if (idx + 1 < words.size && box.word.endsWith("-")) {
                val nextBox = words[idx + 1]
                val nextCleaned = nextBox.word.filter { it.isLetterOrDigit() }
                if (nextCleaned.isNotEmpty()) {
                    val nextRect = NormalizedHighlightRect(
                        nextBox.leftNorm,
                        nextBox.topNorm,
                        nextBox.rightNorm,
                        nextBox.bottomNorm
                    )
                    tokens.add(LogicalWordToken(cleaned + nextCleaned, listOf(rect, nextRect)))
                    idx += 2
                    continue
                }
            }
            tokens.add(LogicalWordToken(cleaned, listOf(rect)))
            idx++
        }
        if (tokens.isEmpty()) return emptyList()

        // For multi-word queries, prefer contiguous adjacent phrase matches first.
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

        // Single-word query (or multi-word fallback when words appear non-adjacently on the page)
        val rects = ArrayList<NormalizedHighlightRect>()
        for (token in tokens) {
            if (terms.any { term -> tokenMatchesTerm(token.text, term, allowPrefix = true) }) {
                rects.addAll(token.rects)
            }
        }
        return rects
    }

    private fun extractNormalizedTerms(rawQuery: String): List<String> {
        return NewspaperTextNormalizer.cleanForSearch(rawQuery)
            .split(QUERY_TERM_SPLIT_REGEX)
            .map { token -> token.filter { it.isLetterOrDigit() } }
            .filter { it.length >= 2 || (it.length == 1 && it[0].isLetterOrDigit()) }
    }

    /**
     * Searches across all indexed downloaded editions (newest edition first, then page order).
     * Uses FTS4 MATCH first and falls back to substring LIKE for punctuation/short queries.
     */
    fun search(rawQuery: String, limit: Int = 150): List<SearchResultItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hasLiteralWildcard = trimmed.contains('%') || trimmed.contains('_')
        val ftsQuery = if (hasLiteralWildcard) null else NewspaperTextNormalizer.buildFtsMatchQuery(trimmed)
        val rows = LinkedHashMap<Pair<String, Int>, String>()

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
                        rows[key to page] = displayText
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
                SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_DISPLAY_TEXT
                FROM $TABLE_PAGE_TEXTS
                WHERE $COL_SEARCH_TEXT LIKE ? ESCAPE '\'
                ORDER BY $COL_DATE_KEY DESC, $COL_PAGE_NUMBER ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(likeArg, remaining.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0)
                    val page = cursor.getInt(1)
                    val pair = key to page
                    if (!rows.containsKey(pair)) {
                        rows[pair] = cursor.getString(2)
                    }
                }
            }
        }

        return rows.entries.mapNotNull { (pair, displayText) ->
            val date = EditionDate.fromDateKey(pair.first) ?: return@mapNotNull null
            val snippet = NewspaperTextNormalizer.extractSnippet(displayText, trimmed)
            SearchResultItem(
                date = date,
                pageNumber = pair.second,
                snippet = snippet.text,
                highlightRanges = snippet.highlightRanges,
                matchCount = snippet.matchCount.coerceAtLeast(1)
            )
        }
    }

    companion object {
        private const val DATABASE_NAME = "pe_desk_ocr_search.db"
        private const val DATABASE_VERSION = 2

        private const val TABLE_INDEXED_EDITIONS = "indexed_editions"
        private const val TABLE_PAGE_TEXTS = "page_texts"
        private const val TABLE_PAGE_FTS = "page_fts"
        private const val TABLE_PAGE_WORDS = "page_words"
        private const val IDX_PAGE_WORDS_LOOKUP = "idx_page_words_lookup"

        private const val COL_DATE_KEY = "date_key"
        private const val COL_PAGE_NUMBER = "page_number"
        private const val COL_DISPLAY_TEXT = "display_text"
        private const val COL_SEARCH_TEXT = "search_text"
        private const val COL_PAGE_COUNT = "page_count"
        private const val COL_PDF_SIZE = "pdf_size"
        private const val COL_INDEXED_AT = "indexed_at"
        private const val COL_IS_COMPLETE = "is_complete"

        private const val COL_WORD = "word"
        private const val COL_LEFT_NORM = "left_norm"
        private const val COL_TOP_NORM = "top_norm"
        private const val COL_RIGHT_NORM = "right_norm"
        private const val COL_BOTTOM_NORM = "bottom_norm"

        private val QUERY_TERM_SPLIT_REGEX = Regex("[\\s-]+")

        private fun escapeSqlLikePattern(raw: String): String {
            return raw
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
        }
    }
}
