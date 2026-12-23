package com.example.data.search

import kotlin.math.abs

/**
 * Pure Kotlin geometric representation of an OCR text block/line so reading-order
 * and newspaper de-hyphenation logic can be unit-tested on the JVM without Android dependencies.
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class OcrBlock(
    val lines: List<OcrLine>,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class NormalizedPageText(
    /** Clean, readable text with line-wrap hyphens rejoined for snippet display. */
    val displayText: String,
    /** Normalized searchable text including dual-indexed hyphenated/merged variants. */
    val searchText: String
)

data class TextSnippet(
    val text: String,
    val highlightRanges: List<IntRange>,
    val matchCount: Int
)

/**
 * Handles newspaper-specific OCR formatting quirks:
 * - Multi-column reading order (separates full-width banners/headlines from column bands)
 * - Mid-word line-wrap hyphens (including soft hyphens, en/em-dashes, minus signs, figure dashes)
 * - Real compound words (keeps display hyphen for Mid-Atlantic / ex-mayor / 2026-27 while
 *   indexing merged, split, and hyphenated forms so any search hits)
 * - Self-corpus cross-check (if "bloomsburg" appears unhyphenated anywhere else in the edition,
 *   "Blooms-\nburg" or "BLOOMS-\nBURG" is confidently rejoined as one word)
 * - ALL-CAPS headline wraps (e.g., "COMMIS-\nSIONERS")
 * - Typographic ligatures (fi, fl, ff, ffi, ffl, st), smart quotes, non-breaking/zero-width spaces
 * - Paragraph spacing preservation so snippets read naturally
 */
object NewspaperTextNormalizer {

    private val LIGATURE_MAP = mapOf(
        '\uFB00' to "ff",
        '\uFB01' to "fi",
        '\uFB02' to "fl",
        '\uFB03' to "ffi",
        '\uFB04' to "ffl",
        '\uFB05' to "st",
        '\uFB06' to "st",
        '\u00C6' to "AE",
        '\u00E6' to "ae",
        '\u0152' to "OE",
        '\u0153' to "oe"
    )

    private val ZERO_WIDTH_CHARS = charArrayOf('\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF')

    private val HYPHEN_CHARS = setOf(
        '-',      // ASCII hyphen-minus
        '\u00AD', // soft hyphen
        '\u2010', // Unicode hyphen
        '\u2011', // non-breaking hyphen
        '\u2012', // figure dash
        '\u2013', // en-dash (sometimes mis-read by OCR at line ends)
        '\u2212'  // minus sign
    )

    private val EM_DASH_CHARS = setOf('\u2014', '\u2015')

    /** Prefixes that commonly stay hyphenated in English compound words. */
    private val COMPOUND_PREFIXES = setOf(
        "ex", "co", "re", "pre", "non", "self", "anti", "semi", "sub", "pro",
        "mid", "multi", "cross", "all", "well", "high", "low", "long", "short",
        "full", "part", "half", "vice", "post", "over", "under", "first", "second",
        "third", "fourth", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "twenty", "thirty", "forty", "fifty", "sixty",
        "seventy", "eighty", "ninety", "year", "state", "county", "town", "city",
        "area", "north", "south", "east", "west", "upper", "lower", "old", "new",
        "e", "t", "u", "x"
    )

    /** Trailing hyphen word at line end: captures prefix word + dash char (no space before dash). */
    private val TRAILING_HYPHEN_REGEX = Regex(
        """^(.*?)([A-Za-z0-9]+(?:'[A-Za-z]+)?)([\-\u00AD\u2010\u2011\u2012\u2013\u2212])$"""
    )

    /** Leading word fragment at next line start (stops before hyphens so chained wraps stay joined). */
    private val LEADING_WORD_REGEX = Regex("""^([A-Za-z0-9]+(?:['’][A-Za-z0-9]+)*)(.*)$""")

    /** Intra-line hyphenated tokens (e.g. "well-known", "Bloomsburg-area", "twenty-five"). */
    private val INTRA_LINE_HYPHEN_REGEX = Regex("""\b([A-Za-z]+(?:-[A-Za-z]+)+)\b""")

    /** Simple word extractor for self-corpus dictionary. */
    private val WORD_TOKEN_REGEX = Regex("""\b[A-Za-z]{4,}\b""")

    /** Compiled shared whitespace and dash normalization regexes. */
    private val HORIZONTAL_SPACES_REGEX = Regex("[ \\t]+")
    private val PARAGRAPH_GAP_REGEX = Regex(" ?\\n\\n ?")
    private val UNICODE_DASHES_REGEX = Regex("[\\u00AD\\u2010\\u2011\\u2012\\u2013\\u2014\\u2015\\u2212]")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /** Cleans Unicode ligatures, smart quotes, non-breaking spaces, and zero-width characters. */
    fun cleanUnicodeArtifacts(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val ligature = LIGATURE_MAP[ch]
            if (ligature != null) {
                sb.append(ligature)
                continue
            }
            if (ch in ZERO_WIDTH_CHARS) continue
            when (ch) {
                '\u00A0', '\u2002', '\u2003', '\u2007', '\u2009', '\u202F' -> sb.append(' ')
                '\u2018', '\u2019', '\u02BC' -> sb.append('\'')
                '\u201C', '\u201D', '\u201E' -> sb.append('"')
                '\u2026' -> sb.append("...")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Collects lowercase unhyphenated words across an edition's raw blocks so ambiguous
     * line-wrap hyphens (e.g. "Blooms-\nburg", "Long-\nterm") can be checked against
     * how the word normally appears unhyphenated elsewhere in the paper.
     */
    fun buildCorpusWordSet(allPagesBlocks: List<List<OcrBlock>>): Set<String> {
        val words = HashSet<String>()
        for (pageBlocks in allPagesBlocks) {
            for (block in pageBlocks) {
                for (line in block.lines) {
                    val cleaned = cleanUnicodeArtifacts(line.text)
                    WORD_TOKEN_REGEX.findAll(cleaned).forEach { match ->
                        words.add(match.value.lowercase())
                    }
                }
            }
        }
        return words
    }

    /**
     * Orders OCR blocks into authentic newspaper reading order:
     * 1. Full-width spanning blocks (banner headlines, section headers, wide decks) divide
     *    the page into vertical bands so headlines always precede the columns beneath them.
     * 2. Within each band, column blocks are clustered left-to-right by horizontal center/overlap
     *    and sorted top-to-bottom within each column.
     */
    fun orderBlocksInNewspaperReadingOrder(
        blocks: List<OcrBlock>,
        pageWidth: Int
    ): List<OcrBlock> {
        if (blocks.size <= 1) return blocks

        val validWidth = pageWidth.coerceAtLeast(blocks.maxOfOrNull { it.right } ?: 1)
        val spanningThreshold = (validWidth * 0.54f).toInt()

        val sortedByTop = blocks
            .filter { it.lines.isNotEmpty() }
            .sortedWith(compareBy({ it.top }, { it.left }))

        val spanningBlocks = sortedByTop.filter { (it.right - it.left) >= spanningThreshold }
        val columnBlocks = sortedByTop.filter { (it.right - it.left) < spanningThreshold }

        if (spanningBlocks.isEmpty()) {
            return sortColumnBand(columnBlocks, validWidth)
        }

        val ordered = ArrayList<OcrBlock>(sortedByTop.size)
        var currentBandTop = Int.MIN_VALUE

        for (span in spanningBlocks) {
            val aboveBand = columnBlocks.filter { block ->
                val centerY = (block.top + block.bottom) / 2
                centerY >= currentBandTop && centerY < span.top
            }
            if (aboveBand.isNotEmpty()) {
                ordered.addAll(sortColumnBand(aboveBand, validWidth))
            }
            ordered.add(span)
            currentBandTop = span.top
        }

        val belowLast = columnBlocks.filter { block ->
            val centerY = (block.top + block.bottom) / 2
            centerY >= currentBandTop
        }
        if (belowLast.isNotEmpty()) {
            ordered.addAll(sortColumnBand(belowLast, validWidth))
        }

        // Safety check: include any block not yet emitted (e.g. overlapping edges)
        if (ordered.size < sortedByTop.size) {
            val seen = ordered.toSet()
            ordered.addAll(sortedByTop.filterNot { it in seen })
        }

        return ordered
    }

    private fun sortColumnBand(blocks: List<OcrBlock>, pageWidth: Int): List<OcrBlock> {
        if (blocks.size <= 1) return blocks

        // Estimate column buckets by clustering blocks whose horizontal ranges overlap meaningfully
        // or whose left edges sit close together.
        data class ColumnCluster(
            var left: Int,
            var right: Int,
            val items: MutableList<OcrBlock> = mutableListOf()
        )

        val clusters = mutableListOf<ColumnCluster>()
        val proximityMargin = (pageWidth * 0.03f).toInt().coerceAtLeast(8)

        for (block in blocks.sortedBy { it.left }) {
            val blockWidth = (block.right - block.left).coerceAtLeast(1)
            val bestCluster = clusters.firstOrNull { cluster ->
                val overlap = minOf(block.right, cluster.right) - maxOf(block.left, cluster.left)
                val minWidth = minOf(blockWidth, (cluster.right - cluster.left).coerceAtLeast(1))
                val hasStrongOverlap = overlap >= (minWidth * 0.35f)
                val nearLeftEdge = abs(block.left - cluster.left) <= proximityMargin
                hasStrongOverlap || nearLeftEdge
            }

            if (bestCluster != null) {
                bestCluster.items.add(block)
                bestCluster.left = minOf(bestCluster.left, block.left)
                bestCluster.right = maxOf(bestCluster.right, block.right)
            } else {
                clusters.add(ColumnCluster(block.left, block.right, mutableListOf(block)))
            }
        }

        clusters.sortBy { it.left }
        val result = ArrayList<OcrBlock>(blocks.size)
        for (cluster in clusters) {
            result.addAll(cluster.items.sortedWith(compareBy({ it.top }, { it.left })))
        }
        return result
    }

    /**
     * Normalizes a full newspaper page of OCR blocks into clean display text and dual-indexed
     * searchable text (preserving column separation while rejoining mid-word hyphenated wraps).
     */
    fun normalizePage(
        blocks: List<OcrBlock>,
        pageWidth: Int,
        corpusWords: Set<String> = emptySet(),
        applyOcrCorrection: Boolean = false
    ): NormalizedPageText {
        val orderedBlocks = orderBlocksInNewspaperReadingOrder(blocks, pageWidth)
        val displayParts = mutableListOf<String>()
        val searchAliases = linkedSetOf<String>()

        for (block in orderedBlocks) {
            val normalizedBlock = normalizeBlock(
                block = block,
                corpusWords = corpusWords,
                searchAliases = searchAliases,
                applyOcrCorrection = applyOcrCorrection
            )
            if (normalizedBlock.isNotBlank()) {
                displayParts.add(normalizedBlock)
            }
        }

        // Join genuine mid-word hyphenated wraps that cross column or block boundaries
        // (e.g. bottom of Column 1 ending in "com-" and top of Column 2 starting with "missioner").
        val mergedParts = joinHyphenatedBlocks(displayParts, corpusWords, searchAliases)
        val displayText = mergedParts.joinToString("\n\n").trim()

        // Also dual-index intra-line hyphenated words (e.g. "well-known", "Press-Enterprise")
        INTRA_LINE_HYPHEN_REGEX.findAll(displayText).forEach { match ->
            val token = match.value
            val merged = token.replace("-", "")
            val spaced = token.replace("-", " ")
            if (merged.length >= 4) {
                searchAliases.add(merged.lowercase())
            }
            searchAliases.add(spaced.lowercase())
        }

        val baseSearch = buildString {
            append(cleanForSearch(displayText))
            if (searchAliases.isNotEmpty()) {
                append('\n')
                append(searchAliases.joinToString(" "))
            }
        }.trim()

        return NormalizedPageText(
            displayText = displayText,
            searchText = baseSearch
        )
    }

    /**
     * Rejoins genuine mid-word hyphenated wraps when a word splits across column or block
     * boundaries (for example, bottom of Column 1 ending in "com-" and top of Column 2 starting
     * with "missioner"). Avoids falsely merging across unrelated headlines or captions.
     */
    private fun joinHyphenatedBlocks(
        parts: List<String>,
        corpusWords: Set<String>,
        searchAliases: MutableSet<String>
    ): List<String> {
        if (parts.size <= 1) return parts
        val merged = ArrayList<String>(parts.size)
        var current = parts[0]

        for (nextIdx in 1 until parts.size) {
            val next = parts[nextIdx]
            val lastChar = current.lastOrNull()
            val hasTrailingHyphen = lastChar != null &&
                lastChar in HYPHEN_CHARS &&
                current.length >= 2 &&
                !current[current.length - 2].isWhitespace()

            if (!hasTrailingHyphen) {
                merged.add(current)
                current = next
                continue
            }

            // Extract only the final segment after any newline so regex never backtracks over whole blocks
            val tailBreak = current.lastIndexOf('\n')
            val currentBeforeTail = if (tailBreak >= 0) current.substring(0, tailBreak + 1) else ""
            val currentTail = if (tailBreak >= 0) current.substring(tailBreak + 1) else current

            val headBreak = next.indexOf('\n')
            val nextHead = if (headBreak >= 0) next.substring(0, headBreak) else next
            val nextAfterHead = if (headBreak >= 0) next.substring(headBreak) else ""

            val trailingMatch = TRAILING_HYPHEN_REGEX.matchEntire(currentTail)
            val leadingMatch = LEADING_WORD_REGEX.matchEntire(nextHead)

            if (trailingMatch == null || leadingMatch == null) {
                merged.add(current)
                current = next
                continue
            }

            val beforePrefix = trailingMatch.groupValues[1]
            val prefixWord = trailingMatch.groupValues[2]
            val dashChar = trailingMatch.groupValues[3][0]
            val nextWord = leadingMatch.groupValues[1]
            val afterNextWord = leadingMatch.groupValues[2]

            val mergedLower = (prefixWord + nextWord).lowercase()
            val nextStartsLower = nextWord.firstOrNull()?.isLowerCase() == true
            val isAllCapsWrap = prefixWord.length >= 2 && nextWord.length >= 2 &&
                prefixWord.all { it.isUpperCase() } && nextWord.all { it.isUpperCase() }
            val isSafeCrossBlockJoin = dashChar == '\u00AD' ||
                nextStartsLower ||
                isAllCapsWrap ||
                corpusWords.contains(mergedLower)

            if (!isSafeCrossBlockJoin) {
                merged.add(current)
                current = next
                continue
            }

            val resolution = resolveHyphenatedWrap(
                prefixWord = prefixWord,
                nextWord = nextWord,
                dashChar = dashChar,
                corpusWords = corpusWords
            )
            resolution.aliases.forEach { alias ->
                if (alias.isNotBlank()) {
                    searchAliases.add(alias.lowercase())
                }
            }
            current = buildString {
                append(currentBeforeTail)
                append(beforePrefix)
                append(resolution.displayJoined)
                append(afterNextWord)
                append(nextAfterHead)
            }
        }
        merged.add(current)
        return merged
    }

    private fun normalizeBlock(
        block: OcrBlock,
        corpusWords: Set<String>,
        searchAliases: MutableSet<String>,
        applyOcrCorrection: Boolean = false
    ): String {
        val sortedLines = block.lines
            .mapNotNull { line ->
                val baseCleaned = cleanUnicodeArtifacts(line.text)
                val corrected = if (applyOcrCorrection) {
                    TextQualityEvaluator.correctOcrArtifacts(baseCleaned)
                } else {
                    baseCleaned
                }
                val cleaned = corrected
                    .replace(HORIZONTAL_SPACES_REGEX, " ")
                    .trim()
                if (cleaned.isEmpty()) null else line.copy(text = cleaned)
            }
            .sortedWith(compareBy({ it.top }, { it.left }))

        if (sortedLines.isEmpty()) return ""

        val avgLineHeight = sortedLines
            .map { (it.bottom - it.top).coerceAtLeast(1) }
            .average()
            .coerceAtLeast(1.0)

        val sb = StringBuilder()
        var i = 0
        while (i < sortedLines.size) {
            val currentLine = sortedLines[i]
            val currentText = currentLine.text

            if (i == sortedLines.lastIndex) {
                sb.append(currentText)
                break
            }

            val nextLine = sortedLines[i + 1]
            val nextText = nextLine.text
            val verticalGap = (nextLine.top - currentLine.bottom).coerceAtLeast(0)
            val isParagraphBreak = verticalGap > avgLineHeight * 1.15 &&
                currentText.lastOrNull()?.let { it in ".!?\"')" } == true

            // Check for trailing em-dash (punctuation break, NOT a mid-word wrap)
            val lastChar = currentText.lastOrNull()
            if (lastChar != null && lastChar in EM_DASH_CHARS) {
                sb.append(currentText)
                sb.append(if (isParagraphBreak) "\n\n" else " ")
                i++
                continue
            }

            // Check for line-wrap hyphenation (only when directly attached to a word, no space before dash)
            val isTrailingHyphen = lastChar != null && lastChar in HYPHEN_CHARS &&
                currentText.length >= 2 && !currentText[currentText.length - 2].isWhitespace()

            if (isTrailingHyphen && !isParagraphBreak) {
                val trailingMatch = TRAILING_HYPHEN_REGEX.matchEntire(currentText)
                val leadingMatch = LEADING_WORD_REGEX.matchEntire(nextText)

                if (trailingMatch != null && leadingMatch != null) {
                    val beforePrefix = trailingMatch.groupValues[1]
                    val prefixWord = trailingMatch.groupValues[2]
                    val dashChar = trailingMatch.groupValues[3][0]
                    val nextWord = leadingMatch.groupValues[1]
                    val afterNextWord = leadingMatch.groupValues[2]

                    val resolution = resolveHyphenatedWrap(
                        prefixWord = prefixWord,
                        nextWord = nextWord,
                        dashChar = dashChar,
                        corpusWords = corpusWords
                    )

                    sb.append(beforePrefix)
                    sb.append(resolution.displayJoined)

                    // Record all useful search aliases so queries match regardless of hyphenation
                    resolution.aliases.forEach { alias ->
                        if (alias.isNotBlank()) {
                            searchAliases.add(alias.lowercase())
                        }
                    }

                    // Advance past nextLine's leading word by mutating our loop cursor via remaining text
                    val remaining = afterNextWord.trimStart()
                    if (remaining.isEmpty()) {
                        if (i + 2 < sortedLines.size) {
                            sb.append(' ')
                        }
                        i += 2
                        continue
                    } else {
                        // Recursively consume the remainder so chained wraps (e.g. "twenty-\nfive-year-\nold") work cleanly
                        val tailResult = consumeRemainingTail(
                            prefix = remaining,
                            nextLineMeta = nextLine,
                            remainingLines = sortedLines.subList(i + 2, sortedLines.size),
                            avgLineHeight = avgLineHeight,
                            corpusWords = corpusWords,
                            searchAliases = searchAliases,
                            applyOcrCorrection = applyOcrCorrection
                        )
                        if (remaining.first() !in HYPHEN_CHARS) {
                            sb.append(' ')
                        }
                        sb.append(tailResult)
                        break
                    }
                }
            }

            sb.append(currentText)
            sb.append(if (isParagraphBreak) "\n\n" else " ")
            i++
        }

        return sb.toString()
            .replace(HORIZONTAL_SPACES_REGEX, " ")
            .replace(PARAGRAPH_GAP_REGEX, "\n\n")
            .trim()
    }

    private fun consumeRemainingTail(
        prefix: String,
        nextLineMeta: OcrLine,
        remainingLines: List<OcrLine>,
        avgLineHeight: Double,
        corpusWords: Set<String>,
        searchAliases: MutableSet<String>,
        applyOcrCorrection: Boolean = false
    ): String {
        val tailList = ArrayList<OcrLine>(remainingLines.size + 1)
        tailList.add(nextLineMeta.copy(text = prefix))
        tailList.addAll(remainingLines)
        return normalizeBlock(
            block = OcrBlock(
                lines = tailList,
                left = nextLineMeta.left,
                top = nextLineMeta.top,
                right = nextLineMeta.right,
                bottom = remainingLines.lastOrNull()?.bottom ?: nextLineMeta.bottom
            ),
            corpusWords = corpusWords,
            searchAliases = searchAliases,
            applyOcrCorrection = applyOcrCorrection
        )
    }

    private data class HyphenResolution(
        val displayJoined: String,
        val aliases: List<String>
    )

    private fun resolveHyphenatedWrap(
        prefixWord: String,
        nextWord: String,
        dashChar: Char,
        corpusWords: Set<String>
    ): HyphenResolution {
        val merged = "$prefixWord$nextWord"
        val hyphenated = "$prefixWord-$nextWord"
        val spaced = "$prefixWord $nextWord"
        val mergedLower = merged.lowercase()

        val hasDigits = prefixWord.any { it.isDigit() } || nextWord.any { it.isDigit() }
        if (hasDigits) {
            // Ranges like 2026-27 or "12-year" keep their hyphen in display
            return HyphenResolution(
                displayJoined = hyphenated,
                aliases = listOf(merged, spaced, hyphenated)
            )
        }

        // 1. Soft hyphen is unambiguously a print line-wrap marker
        if (dashChar == '\u00AD') {
            return HyphenResolution(
                displayJoined = merged,
                aliases = listOf(merged)
            )
        }

        // 2. Self-corpus proof: if the merged word appears unhyphenated elsewhere in the paper,
        //    rejoin it cleanly even for capitalized names like "Blooms-burg" or "BLOOMS-BURG"
        if (corpusWords.contains(mergedLower)) {
            return HyphenResolution(
                displayJoined = merged,
                aliases = listOf(merged, hyphenated, spaced)
            )
        }

        val prefixLower = prefixWord.lowercase()
        val isAllCapsWrap = prefixWord.length >= 2 &&
            nextWord.length >= 2 &&
            prefixWord.all { it.isUpperCase() } &&
            nextWord.all { it.isUpperCase() }

        val isKnownCompoundPrefix = prefixLower in COMPOUND_PREFIXES
        val nextStartsCapital = nextWord.firstOrNull()?.isUpperCase() == true

        // 3. Proper-noun compound (e.g. "Mid-Atlantic", "Press-Enterprise", "Bloomsburg-Berwick")
        if (nextStartsCapital && !isAllCapsWrap) {
            return HyphenResolution(
                displayJoined = hyphenated,
                aliases = listOf(hyphenated, spaced, merged)
            )
        }

        // 4. ALL-CAPS headline word wrap (e.g. "COMMIS-\nSIONERS", "BLOOMS-\nBURG")
        if (isAllCapsWrap) {
            val display = if (isKnownCompoundPrefix) hyphenated else merged
            return HyphenResolution(
                displayJoined = display,
                aliases = listOf(merged, hyphenated, spaced)
            )
        }

        // 5. Common compound prefix before lowercase word (e.g. "long-term", "ex-mayor", "twenty-five")
        if (isKnownCompoundPrefix) {
            return HyphenResolution(
                displayJoined = hyphenated,
                aliases = listOf(hyphenated, merged, spaced)
            )
        }

        // 6. Standard newspaper mid-word wrap (e.g. "com-\nmissioner", "res-\nidents", "inves-\ntigation")
        return HyphenResolution(
            displayJoined = merged,
            aliases = listOf(merged, hyphenated, spaced)
        )
    }

    /** Lowercases and strips extraneous punctuation for clean FTS indexing. */
    fun cleanForSearch(text: String): String {
        return cleanUnicodeArtifacts(text)
            .lowercase()
            .replace(UNICODE_DASHES_REGEX, "-")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    /**
     * Converts a user's raw search input into a safe SQLite FTS4 MATCH query.
     * Supports:
     * - Prefix matching on the last token ("commiss" -> "commiss*")
     * - Hyphen-insensitive queries ("long-term" -> matches "longterm", "long", "term")
     * - Safe escaping of special FTS characters
     */
    fun buildFtsMatchQuery(rawQuery: String): String? {
        val cleaned = cleanUnicodeArtifacts(rawQuery)
            .lowercase()
            .replace(UNICODE_DASHES_REGEX, "-")
            .trim()
        if (cleaned.isEmpty()) return null

        val rawTokens = cleaned
            .split(WHITESPACE_REGEX)
            .map { it.trim { ch -> !ch.isLetterOrDigit() && ch != '-' && ch != '\'' } }
            .filter { it.isNotEmpty() }

        if (rawTokens.isEmpty()) return null

        val clauses = rawTokens.mapIndexed { index, token ->
            val isLast = index == rawTokens.lastIndex
            val sanitizedParts = token
                .split('-')
                .map { part -> part.filter { it.isLetterOrDigit() } }
                .filter { it.isNotEmpty() }

            if (sanitizedParts.isEmpty()) {
                return@mapIndexed null
            }

            if (sanitizedParts.size > 1) {
                // Hyphenated query like "long-term": match either merged ("longterm") OR both parts
                val merged = sanitizedParts.joinToString("")
                val partsExpr = sanitizedParts.joinToString(" ") { part ->
                    if (isLast && part == sanitizedParts.last() && part.length >= 2) "$part*" else part
                }
                val mergedExpr = if (isLast && merged.length >= 2) "$merged*" else merged
                "($mergedExpr OR ($partsExpr))"
            } else {
                val word = sanitizedParts.first()
                if (isLast && word.length >= 2) "$word*" else word
            }
        }.filterNotNull()

        return if (clauses.isEmpty()) null else clauses.joinToString(" ")
    }

    /**
     * Extracts a readable context snippet centered around the best match in displayText,
     * with exact highlight ranges for every matching term (including hyphen-wrapped words).
     */
    fun extractSnippet(
        displayText: String,
        rawQuery: String,
        maxChars: Int = 156
    ): TextSnippet {
        if (displayText.isBlank()) {
            return TextSnippet("", emptyList(), 0)
        }

        val cleanedDisplay = displayText.replace(WHITESPACE_REGEX, " ").trim()
        val queryTerms = extractSearchTerms(rawQuery)
        if (queryTerms.isEmpty()) {
            val end = minOf(maxChars, cleanedDisplay.length)
            return TextSnippet(cleanedDisplay.substring(0, end), emptyList(), 0)
        }

        val allMatches = mutableListOf<IntRange>()
        for (term in queryTerms) {
            val pattern = buildFlexibleMatchRegex(term)
            pattern.findAll(cleanedDisplay).forEach { match ->
                allMatches.add(match.range)
            }
        }

        allMatches.sortBy { it.first }
        if (allMatches.isEmpty()) {
            val end = minOf(maxChars, cleanedDisplay.length)
            val truncated = if (end < cleanedDisplay.length) {
                cleanedDisplay.substring(0, end).trimEnd() + "…"
            } else {
                cleanedDisplay
            }
            return TextSnippet(truncated, emptyList(), 0)
        }

        val firstMatch = allMatches.first()
        val leadContext = (maxChars * 0.34f).toInt()
        var start = (firstMatch.first - leadContext).coerceAtLeast(0)
        var end = (start + maxChars).coerceAtMost(cleanedDisplay.length)

        // Snap start forward to a clean word boundary when truncated on the left
        if (start > 0) {
            val nextSpace = cleanedDisplay.indexOf(' ', start)
            if (nextSpace in start until firstMatch.first) {
                start = nextSpace + 1
            }
        }
        // Snap end backward to a clean word boundary when truncated on the right
        if (end < cleanedDisplay.length) {
            val prevSpace = cleanedDisplay.lastIndexOf(' ', end)
            if (prevSpace > firstMatch.last && prevSpace > start) {
                end = prevSpace
            }
        }

        val prefixEllipsis = if (start > 0) "…" else ""
        val suffixEllipsis = if (end < cleanedDisplay.length) "…" else ""
        val rawSlice = cleanedDisplay.substring(start, end)
        val snippetText = "$prefixEllipsis$rawSlice$suffixEllipsis"
        val offsetShift = prefixEllipsis.length - start

        val highlightRanges = allMatches
            .mapNotNull { range ->
                val clippedStart = maxOf(range.first, start)
                val clippedEnd = minOf(range.last, end - 1)
                if (clippedStart <= clippedEnd) {
                    (clippedStart + offsetShift)..(clippedEnd + offsetShift)
                } else {
                    null
                }
            }
            .let { mergeOverlappingRanges(it) }

        return TextSnippet(
            text = snippetText,
            highlightRanges = highlightRanges,
            matchCount = allMatches.size
        )
    }

    private fun extractSearchTerms(rawQuery: String): List<String> {
        val cleaned = cleanUnicodeArtifacts(rawQuery)
            .lowercase()
            .replace(UNICODE_DASHES_REGEX, "-")
            .trim()
        return cleaned
            .split(WHITESPACE_REGEX)
            .map { it.trim { ch -> !ch.isLetterOrDigit() && ch != '-' } }
            .filter { it.length >= 2 || (it.length == 1 && it[0].isLetterOrDigit()) }
            .distinct()
    }

    /**
     * Allows a query like "commissioner" to match "commissioner" or "commis-sioner",
     * and "long-term" to match "long-term", "long term", or "longterm".
     */
    private fun buildFlexibleMatchRegex(term: String): Regex {
        val sb = StringBuilder()
        for (i in term.indices) {
            val ch = term[i]
            if (ch == '-') {
                sb.append("[-\\s]?")
            } else {
                sb.append(Regex.escape(ch.toString()))
                if (i < term.lastIndex && ch.isLetterOrDigit() && term[i + 1].isLetterOrDigit()) {
                    // Allow optional soft/line-wrap hyphen between adjacent letters
                    sb.append("-?")
                }
            }
        }
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    private fun mergeOverlappingRanges(ranges: List<IntRange>): List<IntRange> {
        if (ranges.size <= 1) return ranges
        val sorted = ranges.sortedBy { it.first }
        val merged = mutableListOf(sorted.first())
        for (i in 1 until sorted.size) {
            val prev = merged.last()
            val cur = sorted[i]
            if (cur.first <= prev.last + 1) {
                merged[merged.lastIndex] = prev.first..maxOf(prev.last, cur.last)
            } else {
                merged.add(cur)
            }
        }
        return merged
    }
}
