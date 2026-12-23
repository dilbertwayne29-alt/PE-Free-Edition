package com.example.data.search

import kotlin.math.abs

sealed class EmbeddedTextQuality {
    /** Embedded text is clean, readable, and rich enough to skip OCR entirely. */
    data object Usable : EmbeddedTextQuality()

    /** Page has little/no text (or sparse header over a large scanned image); fall back to OCR. */
    data class TooSparse(val reason: String, val fallbackWordCount: Int) : EmbeddedTextQuality()

    /** Embedded text has broken font CMaps / CID codes / control noise; fall back to OCR. */
    data class Garbled(val reason: String) : EmbeddedTextQuality()
}

/**
 * Pure Kotlin helpers for:
 * 1. Scoring embedded PDF text quality (detecting broken ToUnicode CMaps, CID noise, and
 *    sparse headers sitting on top of full-page scanned ads/images).
 * 2. Context-safe newspaper OCR error correction (applied strictly to OCR text, never clean
 *    embedded PDF text).
 * 3. Fast OCR confusion-folding and bounded Levenshtein-1 fuzzy matching for search & highlights.
 */
object TextQualityEvaluator {

    private val CID_PATTERN = Regex("""\(cid:\d+\)""")
    private val ALPHA_WORD_REGEX = Regex("""[A-Za-z]{2,}""")
    private val ALNUM_WORD_REGEX = Regex("""[A-Za-z0-9]{2,}""")
    private val VOWEL_REGEX = Regex("""[AEIOUaeiouYy]""")
    private val GARBAGE_PIPE_RUN_REGEX = Regex("""(?:^|\s)[|_~`^]{1,}(?=\s|$)""")
    private val SPACE_BEFORE_PUNCT_REGEX = Regex("""\s+([,.;:!?])""")
    private val REPEATED_RULE_REGEX = Regex("""[|_]{2,}|-{4,}|={3,}""")
    private val ALPHA_DIGIT_ALPHA_REGEX = Regex("""\b([A-Za-z]+)([015])([A-Za-z]+)\b""")
    private val LEADING_ZERO_OF_REGEX = Regex("""\b0([fFnNrR])\b""")
    private val TRAILING_ZERO_TO_REGEX = Regex("""\b([tTdDsSnNgG])0\b""")
    private val WORD_INTERNAL_PIPE_REGEX = Regex("""([A-Za-z])\|([A-Za-z])""")

    private const val MIN_WORDS_NO_LARGE_IMAGE = 10
    private const val MIN_WORDS_WITH_LARGE_IMAGE = 32
    private const val MIN_ALPHA_CHARS = 36

    /**
     * Evaluates whether a PDF page's extracted embedded text is reliable enough to index directly
     * without running ML Kit OCR.
     */
    fun evaluateEmbeddedText(
        text: String,
        hasLargeRasterImage: Boolean
    ): EmbeddedTextQuality {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return EmbeddedTextQuality.TooSparse("no embedded text", 0)
        }

        // Reject broken font encodings containing frequent (cid:NNN) tokens
        val cidCount = CID_PATTERN.findAll(trimmed).count()
        val totalLen = trimmed.length.coerceAtLeast(1)
        if (cidCount >= 3 && cidCount * 8 >= totalLen / 4) {
            return EmbeddedTextQuality.Garbled("broken ToUnicode CMap ($cidCount cid tokens)")
        }

        var controlOrPuaCount = 0
        var alphaCount = 0
        var digitCount = 0
        var visibleCount = 0

        for (ch in trimmed) {
            if (ch.isWhitespace()) continue
            visibleCount++
            when {
                ch == '\uFFFD' ||
                    ch.code in 0x00..0x08 ||
                    ch.code in 0x0E..0x1F ||
                    ch.code in 0xE000..0xF8FF -> controlOrPuaCount++
                ch.isLetter() -> alphaCount++
                ch.isDigit() -> digitCount++
            }
        }

        if (visibleCount == 0) {
            return EmbeddedTextQuality.TooSparse("whitespace only", 0)
        }

        val badCharRatio = controlOrPuaCount.toFloat() / visibleCount.toFloat()
        if (badCharRatio > 0.06f && controlOrPuaCount >= 3) {
            return EmbeddedTextQuality.Garbled("unreadable glyph ratio ${(badCharRatio * 100).toInt()}%")
        }

        val words = ALPHA_WORD_REGEX.findAll(trimmed).map { it.value }.toList()
        val wordCount = words.size

        // Check that words actually look like real language (contain vowels / not symbol soup)
        val vowelWordCount = words.count { it.length >= 3 && VOWEL_REGEX.containsMatchIn(it) }
        val longWords = words.count { it.length >= 3 }
        if (longWords >= 8 && vowelWordCount.toFloat() / longWords.toFloat() < 0.45f) {
            return EmbeddedTextQuality.Garbled("embedded text failed readability check")
        }

        val alphaRatio = (alphaCount + digitCount).toFloat() / visibleCount.toFloat()
        if (visibleCount >= 24 && alphaRatio < 0.42f) {
            return EmbeddedTextQuality.Garbled("low alphanumeric ratio ${(alphaRatio * 100).toInt()}%")
        }

        // Sparse check: scanned full-page ads often carry only a digital running header/footer.
        val minRequiredWords = if (hasLargeRasterImage) MIN_WORDS_WITH_LARGE_IMAGE else MIN_WORDS_NO_LARGE_IMAGE
        if (wordCount < minRequiredWords || (alphaCount < MIN_ALPHA_CHARS && hasLargeRasterImage)) {
            return EmbeddedTextQuality.TooSparse(
                reason = if (hasLargeRasterImage) {
                    "sparse text ($wordCount words) over large page image"
                } else {
                    "only $wordCount readable words"
                },
                fallbackWordCount = wordCount
            )
        }

        return EmbeddedTextQuality.Usable
    }

    /**
     * Conservative, context-safe cleanup for ML Kit OCR output on dense newsprint.
     * Never mutates standalone numbers, dates, prices, or clean embedded PDF text.
     */
    fun correctOcrArtifacts(rawLine: String): String {
        if (rawLine.isEmpty()) return ""
        var text = rawLine

        // Strip gutter rules and vertical column borders read as "|", "||", "___", "==="
        text = text.replace(REPEATED_RULE_REGEX, " ")
        text = text.replace(GARBAGE_PIPE_RUN_REGEX, " ")

        // Replace vertical pipe trapped inside alphabetic words (e.g. "B|oomsburg" -> "Bloom...")
        text = text.replace(WORD_INTERNAL_PIPE_REGEX) { match ->
            "${match.groupValues[1]}l${match.groupValues[2]}"
        }

        // Fix unambiguous digit-for-letter substitutions strictly flanked by letters
        // (e.g., "c1ty" -> "city", "B1oomsburg" -> "Bloomsburg", "c0uncil" -> "council")
        text = text.replace(ALPHA_DIGIT_ALPHA_REGEX) { match ->
            val before = match.groupValues[1]
            val digit = match.groupValues[2][0]
            val after = match.groupValues[3]
            val replacement = when (digit) {
                '0' -> if (before.all { it.isUpperCase() } && after.all { it.isUpperCase() }) 'O' else 'o'
                '1' -> if (before.all { it.isUpperCase() } && after.all { it.isUpperCase() }) 'I' else 'l'
                '5' -> if (before.all { it.isUpperCase() } && after.all { it.isUpperCase() }) 'S' else 's'
                else -> digit
            }
            // Only replace '1' -> 'i' when common vowels suggest it? Leave conservative: only when
            // both flanking parts are letters AND the token isn't a known code like "R1a" (single char + digit + single char).
            if (before.length + after.length < 3) match.value else "$before$replacement$after"
        }

        // Common tiny 2-letter OCR flips: "0f" -> "of", "t0" -> "to", "d0" -> "do", "n0" -> "no"
        text = text.replace(LEADING_ZERO_OF_REGEX) { match ->
            val next = match.groupValues[1]
            val oChar = if (next[0].isUpperCase()) 'O' else 'o'
            "$oChar$next"
        }
        text = text.replace(TRAILING_ZERO_TO_REGEX) { match ->
            val prev = match.groupValues[1]
            val oChar = if (prev[0].isUpperCase()) 'O' else 'o'
            "$prev$oChar"
        }

        // Clean stray spaces inserted before punctuation by column justification
        text = text.replace(SPACE_BEFORE_PUNCT_REGEX, "$1")
        return text
    }

    /**
     * Folds common newspaper OCR confusions so words like "modem" / "modern", "B1oomsburg" /
     * "Bloomsburg", or "counci1" / "council" map to the same canonical skeleton.
     */
    fun ocrSkeleton(rawWord: String): String {
        if (rawWord.isEmpty()) return ""
        val lower = rawWord.lowercase().filter { it.isLetterOrDigit() }
        if (lower.isEmpty()) return ""
        return lower
            .replace("rn", "m")
            .replace("vv", "w")
            .replace("cl", "d")
            .replace('0', 'o')
            .replace('1', 'i')
            .replace('l', 'i')
            .replace('5', 's')
            .replace('8', 'b')
    }

    /**
     * Fast bounded Damerau-Levenshtein distance <= 1 check (handles 1 substitution, insertion,
     * deletion, or adjacent character transposition like "blomosburg" <-> "bloomsburg").
     */
    fun isWithinEditDistance1(a: String, b: String): Boolean {
        if (a == b) return true
        val lenA = a.length
        val lenB = b.length
        val diff = lenA - lenB
        if (abs(diff) > 1) return false

        if (lenA == lenB) {
            var mismatchIdx = -1
            var mismatches = 0
            for (i in 0 until lenA) {
                if (a[i] != b[i]) {
                    mismatches++
                    if (mismatches == 1) {
                        mismatchIdx = i
                    } else if (mismatches == 2) {
                        // Allow single adjacent transposition (e.g. "form" <-> "from")
                        return i == mismatchIdx + 1 &&
                            a[mismatchIdx] == b[i] &&
                            a[i] == b[mismatchIdx]
                    } else {
                        return false
                    }
                }
            }
            return mismatches == 1
        }

        val shorter = if (lenA < lenB) a else b
        val longer = if (lenA < lenB) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                if (skipped) return false
                skipped = true
                j++
            }
        }
        return true
    }

    /**
     * Returns true if [candidateWord] is an approximate OCR-typo or single-edit match for
     * [queryTerm]. Requires query length >= 4 to avoid noisy false positives on tiny words.
     */
    fun isApproximateWordMatch(candidateWord: String, queryTerm: String): Boolean {
        if (queryTerm.length < 4 || candidateWord.length < 3) return false
        val c = candidateWord.lowercase().filter { it.isLetterOrDigit() }
        val q = queryTerm.lowercase().filter { it.isLetterOrDigit() }
        if (c.isEmpty() || q.length < 4) return false
        if (c == q) return true
        if (ocrSkeleton(c) == ocrSkeleton(q)) return true
        return isWithinEditDistance1(c, q)
    }

    /** Checks whether [displayText] contains an approximate word match for every term in [terms]. */
    fun textContainsApproximateMatch(displayText: String, terms: List<String>): Boolean {
        if (terms.isEmpty() || displayText.isBlank()) return false
        val tokens = ALNUM_WORD_REGEX.findAll(displayText)
            .map { it.value.lowercase() }
            .toHashSet()
        if (tokens.isEmpty()) return false

        return terms.all { term ->
            if (term.length < 4) {
                tokens.any { it == term || it.startsWith(term) }
            } else {
                val termSkel = ocrSkeleton(term)
                tokens.any { token ->
                    token == term ||
                        (token.length >= 3 && (ocrSkeleton(token) == termSkel || isWithinEditDistance1(token, term)))
                }
            }
        }
    }
}
