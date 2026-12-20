package com.example.data.storage

import com.example.data.model.EditionDate
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

enum class EmbeddedTextVerdict {
    NO_FILES,
    EMBEDDED_TEXT,
    IMAGE_ONLY,
    MIXED,
    FONTS_NO_READABLE_TEXT
}

data class EmbeddedTextEditionResult(
    val date: EditionDate,
    val hasFonts: Boolean,
    val hasTextOperators: Boolean,
    val sampleSnippet: String?
)

data class PdfEmbeddedTextReport(
    val verdict: EmbeddedTextVerdict,
    val summary: String,
    val details: String,
    val sampleSnippet: String? = null,
    val editionResults: List<EmbeddedTextEditionResult> = emptyList()
)

/**
 * Lightweight zero-dependency PDF inspector that checks whether downloaded edition PDFs contain
 * real embedded/selectable text streams (via PDF font dictionaries, `BT`/`ET` blocks, and
 * `Tj`/`TJ` operators) versus pure rasterized page images.
 */
object PdfEmbeddedTextInspector {

    private const val MAX_PDF_BYTES_TO_SCAN = 8 * 1024 * 1024
    private const val MAX_STREAMS_PER_PDF = 40
    private const val MAX_INFLATED_BYTES = 256 * 1024

    private val STREAM_START_BYTES = "stream".toByteArray(Charsets.ISO_8859_1)
    private val STREAM_END_BYTES = "endstream".toByteArray(Charsets.ISO_8859_1)
    private val FONT_PATTERN = Regex("""/Type\s*/Font\b|/BaseFont\s*/|/ToUnicode\b""")
    private val TEXT_OP_PATTERN = Regex("""\bBT\b[\s\S]{1,4000}?\b(Tj|TJ)\b""")
    private val LITERAL_STRING_PATTERN = Regex("""\(([A-Za-z0-9 ,.'":;\-/]{4,60})\)""")
    private val READABLE_WORDS_PATTERN = Regex("""[A-Za-z]{3,}""")

    fun inspectEditions(editions: List<Pair<EditionDate, File>>): PdfEmbeddedTextReport {
        val validEditions = editions
            .filter { it.second.exists() && it.second.length() > 1024L }
            .sortedByDescending { it.first.dateKey }
            .take(5)

        if (validEditions.isEmpty()) {
            return PdfEmbeddedTextReport(
                verdict = EmbeddedTextVerdict.NO_FILES,
                summary = "No downloaded editions to check",
                details = "Download at least one PDF edition first, then run this check again."
            )
        }

        val results = validEditions.map { (date, file) -> inspectSinglePdf(date, file) }
        val textCount = results.count { it.hasTextOperators }
        val fontOnlyCount = results.count { !it.hasTextOperators && it.hasFonts }
        val sample = results.firstNotNullOfOrNull { it.sampleSnippet }
        val dateLabels = results.joinToString(", ") { it.date.formatCompactDisplay() }

        return when {
            textCount == results.size -> PdfEmbeddedTextReport(
                verdict = EmbeddedTextVerdict.EMBEDDED_TEXT,
                summary = "Embedded text detected (${textCount}/${results.size})",
                details = "Checked $dateLabels. These PDFs contain text layers—switching to direct PDF text extraction would be much faster and more accurate than OCR.",
                sampleSnippet = sample,
                editionResults = results
            )

            textCount > 0 -> PdfEmbeddedTextReport(
                verdict = EmbeddedTextVerdict.MIXED,
                summary = "Mixed editions (${textCount}/${results.size} have text)",
                details = "Checked $dateLabels. Some editions contain embedded text while others are image-only, so a direct-text-with-OCR-fallback approach would work best.",
                sampleSnippet = sample,
                editionResults = results
            )

            fontOnlyCount > 0 -> PdfEmbeddedTextReport(
                verdict = EmbeddedTextVerdict.FONTS_NO_READABLE_TEXT,
                summary = "Fonts found, no readable text streams",
                details = "Checked $dateLabels. Font definitions appeared, but no plain text drawing streams were decoded in the sampled pages (often vector outlines or compressed object streams).",
                editionResults = results
            )

            else -> PdfEmbeddedTextReport(
                verdict = EmbeddedTextVerdict.IMAGE_ONLY,
                summary = "Image-only PDFs (0/${results.size} have text)",
                details = "Checked $dateLabels. No embedded font or text operators were found—OCR is required to make these editions searchable.",
                editionResults = results
            )
        }
    }

    internal fun inspectSinglePdf(date: EditionDate, file: File): EmbeddedTextEditionResult {
        return try {
            val length = minOf(file.length(), MAX_PDF_BYTES_TO_SCAN.toLong()).toInt()
            val bytes = ByteArray(length)
            file.inputStream().use { input ->
                var offset = 0
                while (offset < length) {
                    val read = input.read(bytes, offset, length - offset)
                    if (read <= 0) break
                    offset += read
                }
            }
            inspectPdfBytes(date, bytes)
        } catch (_: Exception) {
            EmbeddedTextEditionResult(
                date = date,
                hasFonts = false,
                hasTextOperators = false,
                sampleSnippet = null
            )
        }
    }

    /** Exposed internally so unit tests can verify both embedded-text and image-only PDFs cleanly. */
    internal fun inspectPdfBytes(date: EditionDate, bytes: ByteArray): EmbeddedTextEditionResult {
        val rawLatin = String(bytes, Charsets.ISO_8859_1)
        val hasFonts = FONT_PATTERN.containsMatchIn(rawLatin)
        var hasTextOperators = TEXT_OP_PATTERN.containsMatchIn(rawLatin)
        var sampleSnippet: String? = if (hasTextOperators) extractSampleSnippet(rawLatin) else null

        if (!hasTextOperators || sampleSnippet == null) {
            var searchFrom = 0
            var streamsChecked = 0
            while (streamsChecked < MAX_STREAMS_PER_PDF) {
                val streamKeywordIdx = indexOfBytes(bytes, STREAM_START_BYTES, searchFrom)
                if (streamKeywordIdx < 0) break

                // Verify it's a standalone "stream" keyword (not "endstream")
                if (streamKeywordIdx >= 3 &&
                    bytes[streamKeywordIdx - 3] == 'e'.code.toByte() &&
                    bytes[streamKeywordIdx - 2] == 'n'.code.toByte() &&
                    bytes[streamKeywordIdx - 1] == 'd'.code.toByte()
                ) {
                    searchFrom = streamKeywordIdx + STREAM_START_BYTES.size
                    continue
                }

                var dataStart = streamKeywordIdx + STREAM_START_BYTES.size
                if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
                if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) {
                    dataStart++
                } else {
                    searchFrom = dataStart
                    continue
                }

                val dataEnd = indexOfBytes(bytes, STREAM_END_BYTES, dataStart)
                if (dataEnd < 0) break

                searchFrom = dataEnd + STREAM_END_BYTES.size
                val headerStart = (streamKeywordIdx - 220).coerceAtLeast(0)
                val headerSlice = String(bytes, headerStart, streamKeywordIdx - headerStart, Charsets.ISO_8859_1)

                // Skip obvious raster image XObject streams so we inspect text/content streams fast
                if (headerSlice.contains("/Subtype /Image") || headerSlice.contains("/Subtype/Image")) {
                    continue
                }

                streamsChecked++
                val isFlate = headerSlice.contains("/FlateDecode")
                val decodedText = if (isFlate) {
                    inflateSlice(bytes, dataStart, dataEnd)
                } else {
                    val safeLen = (dataEnd - dataStart).coerceAtMost(MAX_INFLATED_BYTES)
                    if (safeLen > 0) String(bytes, dataStart, safeLen, Charsets.ISO_8859_1) else null
                } ?: continue

                if (TEXT_OP_PATTERN.containsMatchIn(decodedText)) {
                    hasTextOperators = true
                    if (sampleSnippet == null) {
                        sampleSnippet = extractSampleSnippet(decodedText)
                    }
                    if (sampleSnippet != null) break
                }
            }
        }

        return EmbeddedTextEditionResult(
            date = date,
            hasFonts = hasFonts,
            hasTextOperators = hasTextOperators,
            sampleSnippet = sampleSnippet
        )
    }

    private fun inflateSlice(source: ByteArray, start: Int, end: Int): String? {
        var actualEnd = end
        while (actualEnd > start && (source[actualEnd - 1] == '\n'.code.toByte() || source[actualEnd - 1] == '\r'.code.toByte())) {
            actualEnd--
        }
        val compressedLen = actualEnd - start
        if (compressedLen <= 2) return null

        val inflater = Inflater()
        return try {
            inflater.setInput(source, start, compressedLen)
            val buffer = ByteArray(4096)
            val out = ByteArrayOutputStream()
            while (!inflater.finished() && out.size() < MAX_INFLATED_BYTES) {
                val count = inflater.inflate(buffer)
                if (count <= 0) break
                out.write(buffer, 0, count)
            }
            if (out.size() == 0) null else out.toString(Charsets.ISO_8859_1.name())
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun extractSampleSnippet(content: String): String? {
        val candidateWords = LITERAL_STRING_PATTERN.findAll(content)
            .map { it.groupValues[1].trim() }
            .filter { READABLE_WORDS_PATTERN.containsMatchIn(it) }
            .take(6)
            .toList()
        if (candidateWords.isEmpty()) return null
        val joined = candidateWords.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        return joined.take(72).takeIf { it.length >= 4 }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int): Int {
        if (needle.isEmpty()) return fromIndex
        val max = haystack.size - needle.size
        var i = fromIndex.coerceAtLeast(0)
        while (i <= max) {
            if (haystack[i] == needle[0]) {
                var matched = true
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return i
            }
            i++
        }
        return -1
    }
}
