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
 * Lightweight zero-KSP SQLite + FTS4 database storing OCR-extracted text for all downloaded editions.
 * Uses Android's built-in SQLiteOpenHelper (no Room/KSP annotation processing required).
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
                $COL_INDEXED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_PAGE_FTS")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_PAGE_TEXTS")
        db.execSQL("DROP TABLE IF EXISTS $TABLE_INDEXED_EDITIONS")
        onCreate(db)
    }

    fun getIndexedEditionDateKeys(): Set<String> {
        val keys = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT $COL_DATE_KEY FROM $TABLE_INDEXED_EDITIONS",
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
            "SELECT $COL_PDF_SIZE FROM $TABLE_INDEXED_EDITIONS WHERE $COL_DATE_KEY = ?",
            arrayOf(dateKey)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return false
            if (expectedPdfSize != null && expectedPdfSize > 0L) {
                return cursor.getLong(0) == expectedPdfSize
            }
            return true
        }
    }

    fun replaceEditionIndex(
        dateKey: String,
        pdfSize: Long,
        pages: List<Pair<Int, NormalizedPageText>>
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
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
        val existing = getIndexedEditionDateKeys()
        val stale = existing - validDateKeys
        if (stale.isEmpty()) return

        val db = writableDatabase
        db.beginTransaction()
        try {
            for (dateKey in stale) {
                db.delete(TABLE_PAGE_FTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
                db.delete(TABLE_PAGE_TEXTS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
                db.delete(TABLE_INDEXED_EDITIONS, "$COL_DATE_KEY = ?", arrayOf(dateKey))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Searches across all indexed downloaded editions (newest edition first, then page order).
     * Uses FTS4 MATCH first and falls back to substring LIKE for punctuation/short queries.
     */
    fun search(rawQuery: String, limit: Int = 150): List<SearchResultItem> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return emptyList()

        val ftsQuery = NewspaperTextNormalizer.buildFtsMatchQuery(trimmed)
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

        if (rows.size < limit && trimmed.length >= 2) {
            val cleanedLike = NewspaperTextNormalizer.cleanForSearch(trimmed)
            val likeArg = "%${cleanedLike.replace("-", "%")}%"
            val remaining = (limit - rows.size).coerceAtLeast(1)
            readableDatabase.rawQuery(
                """
                SELECT $COL_DATE_KEY, $COL_PAGE_NUMBER, $COL_DISPLAY_TEXT
                FROM $TABLE_PAGE_TEXTS
                WHERE $COL_SEARCH_TEXT LIKE ?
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
        private const val DATABASE_VERSION = 1

        private const val TABLE_INDEXED_EDITIONS = "indexed_editions"
        private const val TABLE_PAGE_TEXTS = "page_texts"
        private const val TABLE_PAGE_FTS = "page_fts"

        private const val COL_DATE_KEY = "date_key"
        private const val COL_PAGE_NUMBER = "page_number"
        private const val COL_DISPLAY_TEXT = "display_text"
        private const val COL_SEARCH_TEXT = "search_text"
        private const val COL_PAGE_COUNT = "page_count"
        private const val COL_PDF_SIZE = "pdf_size"
        private const val COL_INDEXED_AT = "indexed_at"
    }
}
