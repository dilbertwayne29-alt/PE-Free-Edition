package com.example.data.search

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

sealed class EmbeddedPageExtraction {
    data class Embedded(
        val blocks: List<OcrBlock>,
        val wordBoxes: List<OcrWordBox>,
        val pageWidthPx: Int
    ) : EmbeddedPageExtraction()

    data class NeedsOcr(
        val reason: String,
        val partialBlocks: List<OcrBlock> = emptyList(),
        val partialWordBoxes: List<OcrWordBox> = emptyList(),
        val pageWidthPx: Int = 1000
    ) : EmbeddedPageExtraction()
}

/**
 * Memory-safe, temp-file-backed PDFBox text & bounding-box extractor for Press Enterprise PDFs.
 *
 * Handles common newspaper PDF quirks:
 * - Rotation-normalized coordinates (`xDirAdj`/`yDirAdj`) aligned to Android PdfRenderer output
 * - Fake-bold doubled glyph deduplication (headlines rendered twice ~0.2pt apart)
 * - Column-aware block clustering (avoids `sortByPosition = true` scrambling 6-column pages)
 * - Quality gating for broken ToUnicode CMaps and sparse headers over full-page scanned ads
 */
object PdfBoxTextExtractor {

    private val initialized = AtomicBoolean(false)

    private data class Glyph(
        val text: String,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val top: Float,
        val bottom: Float,
        val spaceWidth: Float
    )

    private data class RawWord(
        val text: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    private data class RawLine(
        val words: MutableList<RawWord>,
        var left: Float,
        var top: Float,
        var right: Float,
        var bottom: Float,
        var baselineY: Float,
        var avgHeight: Float
    )

    fun ensureInitialized(context: Context) {
        if (initialized.get()) return
        synchronized(this) {
            if (!initialized.get()) {
                PDFBoxResourceLoader.init(context.applicationContext)
                initialized.set(true)
            }
        }
    }

    /**
     * Opens [pdfFile] backed by temporary cache files (minimizing Java heap pressure on
     * 20–40 MB newspaper broadsheets) and returns a disposable [PDDocument].
     */
    fun openDocument(context: Context?, pdfFile: File): PDDocument {
        if (context != null) {
            ensureInitialized(context)
        }
        val memSetting = if (context != null) {
            val tmpDir = File(context.cacheDir, "pdfbox_tmp").apply { mkdirs() }
            MemoryUsageSetting.setupTempFileOnly().setTempDir(tmpDir)
        } else {
            MemoryUsageSetting.setupTempFileOnly()
        }
        return PDDocument.load(pdfFile, memSetting)
    }

    fun cleanupTempFiles(context: Context) {
        try {
            val tmpDir = File(context.cacheDir, "pdfbox_tmp")
            val cutoff = System.currentTimeMillis() - 60_000L
            tmpDir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Extracts text blocks and rotation-normalized word boxes for 1-based [pageNumber]. */
    fun extractPage(doc: PDDocument, pageNumber: Int): EmbeddedPageExtraction {
        return try {
            val page = doc.getPage(pageNumber - 1)
            val hasLargeImage = detectLargeRasterImage(page)
            val collector = PositionCollectorStripper()
            collector.startPage = pageNumber
            collector.endPage = pageNumber
            collector.sortByPosition = false
            collector.getText(doc)

            val pageW = collector.detectedPageWidth.takeIf { it > 1f }
                ?: page.cropBox?.width?.takeIf { it > 1f }
                ?: page.mediaBox?.width?.takeIf { it > 1f }
                ?: 612f
            val pageH = collector.detectedPageHeight.takeIf { it > 1f }
                ?: page.cropBox?.height?.takeIf { it > 1f }
                ?: page.mediaBox?.height?.takeIf { it > 1f }
                ?: 792f

            val dedupedGlyphs = deduplicateFakeBoldGlyphs(collector.glyphs)
            if (dedupedGlyphs.isEmpty()) {
                return EmbeddedPageExtraction.NeedsOcr(
                    reason = "no embedded glyphs",
                    pageWidthPx = pageW.toInt().coerceAtLeast(1)
                )
            }

            val rawWords = buildWordsFromGlyphs(dedupedGlyphs)
            val rawLines = groupWordsIntoLines(rawWords, pageW)
            val blockPairs = groupLinesIntoColumnBlocks(rawLines, pageW)
            val blocks = blockPairs.map { it.first }
            val linesByBlock = IdentityBlockMap(blockPairs)
            val orderedBlocks = NewspaperTextNormalizer.orderBlocksInNewspaperReadingOrder(
                blocks = blocks,
                pageWidth = pageW.toInt().coerceAtLeast(1)
            )
            val wordBoxes = emitOrderedWordBoxes(orderedBlocks, linesByBlock, pageW, pageH)
            val rawJoinedText = orderedBlocks.joinToString(" ") { block ->
                block.lines.joinToString(" ") { it.text }
            }

            when (val quality = TextQualityEvaluator.evaluateEmbeddedText(rawJoinedText, hasLargeImage)) {
                EmbeddedTextQuality.Usable -> EmbeddedPageExtraction.Embedded(
                    blocks = orderedBlocks,
                    wordBoxes = wordBoxes,
                    pageWidthPx = pageW.toInt().coerceAtLeast(1)
                )

                is EmbeddedTextQuality.TooSparse -> EmbeddedPageExtraction.NeedsOcr(
                    reason = quality.reason,
                    partialBlocks = if (quality.fallbackWordCount > 0) orderedBlocks else emptyList(),
                    partialWordBoxes = if (quality.fallbackWordCount > 0) wordBoxes else emptyList(),
                    pageWidthPx = pageW.toInt().coerceAtLeast(1)
                )

                is EmbeddedTextQuality.Garbled -> EmbeddedPageExtraction.NeedsOcr(
                    reason = quality.reason,
                    pageWidthPx = pageW.toInt().coerceAtLeast(1)
                )
            }
        } catch (oom: OutOfMemoryError) {
            EmbeddedPageExtraction.NeedsOcr("pdfbox out of memory")
        } catch (e: Exception) {
            EmbeddedPageExtraction.NeedsOcr("pdfbox extraction error: ${e.javaClass.simpleName}")
        }
    }

    private fun detectLargeRasterImage(page: PDPage): Boolean {
        return try {
            val resources = page.resources ?: return false
            val names = resources.xObjectNames ?: return false
            for (name in names) {
                if (resources.isImageXObject(name)) {
                    val img = resources.getXObject(name) as? PDImageXObject ?: continue
                    if (img.width >= 600 && img.height >= 600) {
                        return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Newspapers frequently fake bold weight by drawing the exact same headline glyphs twice
     * offset by 0.1–0.7 pt. Remove duplicate overlapping identical characters so "BLOOMSBURG"
     * never becomes "BBLLOOOOMMSSBBUURRGG".
     */
    private fun deduplicateFakeBoldGlyphs(glyphs: List<Glyph>): List<Glyph> {
        if (glyphs.size <= 1) return glyphs
        val result = ArrayList<Glyph>(glyphs.size)
        val seenByBucket = HashMap<Long, MutableList<Glyph>>(glyphs.size)

        for (glyph in glyphs) {
            val bx = (glyph.x * 1f).toInt()
            val by = (glyph.y * 1f).toInt()
            var isDuplicate = false
            for (dx in -1..1) {
                for (dy in -1..1) {
                    val key = ((bx + dx).toLong() shl 32) or ((by + dy).toLong() and 0xFFFFFFFFL)
                    val bucket = seenByBucket[key] ?: continue
                    for (existing in bucket) {
                        if (existing.text == glyph.text &&
                            abs(existing.x - glyph.x) <= 0.85f &&
                            abs(existing.y - glyph.y) <= 0.85f
                        ) {
                            isDuplicate = true
                            break
                        }
                    }
                    if (isDuplicate) break
                }
                if (isDuplicate) break
            }
            if (!isDuplicate) {
                result.add(glyph)
                val key = (bx.toLong() shl 32) or (by.toLong() and 0xFFFFFFFFL)
                seenByBucket.getOrPut(key) { ArrayList(2) }.add(glyph)
            }
        }
        return result
    }

    /**
     * Groups glyphs along matching baselines into words without crossing wide newspaper column
     * gutters.
     */
    private fun buildWordsFromGlyphs(glyphs: List<Glyph>): List<RawWord> {
        if (glyphs.isEmpty()) return emptyList()
        val sortedByLine = glyphs.sortedWith(compareBy({ it.y }, { it.x }))

        // First bucket glyphs into horizontal baseline bands
        val bands = ArrayList<MutableList<Glyph>>()
        for (glyph in sortedByLine) {
            val band = bands.lastOrNull()
            if (band != null) {
                val refY = band.first().y
                val tol = maxOf(band.first().height, glyph.height) * 0.45f
                if (abs(glyph.y - refY) <= tol) {
                    band.add(glyph)
                    continue
                }
            }
            bands.add(mutableListOf(glyph))
        }

        val words = ArrayList<RawWord>()
        for (band in bands) {
            band.sortBy { it.x }
            val currentText = StringBuilder()
            var wordLeft = 0f
            var wordRight = 0f
            var wordTop = 0f
            var wordBottom = 0f
            var prevGlyph: Glyph? = null

            fun flushWord() {
                val cleaned = currentText.toString().trim()
                if (cleaned.isNotEmpty() && wordRight > wordLeft) {
                    words.add(RawWord(cleaned, wordLeft, wordTop, wordRight, wordBottom))
                }
                currentText.setLength(0)
                prevGlyph = null
            }

            for (g in band) {
                val unicode = g.text
                if (unicode.isEmpty() || unicode.all { it.isWhitespace() }) {
                    flushWord()
                    continue
                }
                val prev = prevGlyph
                if (prev == null) {
                    currentText.append(unicode)
                    wordLeft = g.x
                    wordRight = g.x + g.width
                    wordTop = g.top
                    wordBottom = g.bottom
                    prevGlyph = g
                } else {
                    val gap = g.x - (prev.x + prev.width)
                    val spaceRef = maxOf(prev.spaceWidth, g.spaceWidth).takeIf { it > 0.5f }
                        ?: (maxOf(prev.height, g.height) * 0.45f)
                    val isPunctGlyph = prev.text.length == 1 && !prev.text[0].isLetterOrDigit() ||
                        unicode.length == 1 && !unicode[0].isLetterOrDigit()
                    val heightJump = !isPunctGlyph &&
                        abs(g.height - prev.height) > maxOf(prev.height, g.height) * 0.55f
                    if (gap > spaceRef * 0.42f || gap < -maxOf(prev.height, g.height) * 0.8f || heightJump) {
                        flushWord()
                        currentText.append(unicode)
                        wordLeft = g.x
                        wordRight = g.x + g.width
                        wordTop = g.top
                        wordBottom = g.bottom
                    } else {
                        currentText.append(unicode)
                        wordRight = maxOf(wordRight, g.x + g.width)
                        wordTop = minOf(wordTop, g.top)
                        wordBottom = maxOf(wordBottom, g.bottom)
                    }
                    prevGlyph = g
                }
            }
            flushWord()
        }
        return words
    }

    /**
     * Groups horizontally neighboring words on the same baseline into lines, breaking strictly
     * across column gutters so neighboring newspaper columns never merge onto one line.
     */
    private fun groupWordsIntoLines(words: List<RawWord>, pageWidth: Float): List<RawLine> {
        if (words.isEmpty()) return emptyList()
        val sorted = words.sortedWith(compareBy({ it.bottom }, { it.left }))
        val lines = ArrayList<RawLine>()

        for (word in sorted) {
            val wordH = (word.bottom - word.top).coerceAtLeast(1f)
            val wordBaseline = word.bottom - wordH * 0.18f

            // Find an existing line whose baseline matches AND whose right edge sits nearby
            var bestLine: RawLine? = null
            var bestGap = Float.MAX_VALUE
            val maxGutterGap = maxOf(wordH * 1.45f, pageWidth * 0.018f)

            for (i in lines.indices.reversed()) {
                val candidate = lines[i]
                if (wordBaseline - candidate.baselineY > maxOf(wordH, candidate.avgHeight) * 1.6f) {
                    break
                }
                val sameBaseline = abs(wordBaseline - candidate.baselineY) <= maxOf(wordH, candidate.avgHeight) * 0.55f
                if (!sameBaseline) continue
                val gap = word.left - candidate.right
                if (gap >= -wordH * 0.4f && gap <= maxGutterGap && gap < bestGap) {
                    bestGap = gap
                    bestLine = candidate
                }
            }

            if (bestLine != null) {
                val prevCount = bestLine.words.size
                bestLine.words.add(word)
                bestLine.left = minOf(bestLine.left, word.left)
                bestLine.right = maxOf(bestLine.right, word.right)
                bestLine.top = minOf(bestLine.top, word.top)
                bestLine.bottom = maxOf(bestLine.bottom, word.bottom)
                bestLine.avgHeight = (bestLine.avgHeight * prevCount + wordH) / (prevCount + 1)
            } else {
                lines.add(
                    RawLine(
                        words = mutableListOf(word),
                        left = word.left,
                        top = word.top,
                        right = word.right,
                        bottom = word.bottom,
                        baselineY = wordBaseline,
                        avgHeight = wordH
                    )
                )
            }
        }

        // Keep words inside each line strictly ordered left-to-right
        for (line in lines) {
            line.words.sortBy { it.left }
        }
        return lines
    }

    /**
     * Groups vertically stacked lines with aligned column margins into [OcrBlock]s paired with
     * their underlying [RawLine]s so [OcrWordBox]es emit in exact column reading order.
     */
    private fun groupLinesIntoColumnBlocks(
        lines: List<RawLine>,
        pageWidth: Float
    ): List<Pair<OcrBlock, List<RawLine>>> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        data class MutableBlock(
            val lines: MutableList<RawLine>,
            var left: Float,
            var top: Float,
            var right: Float,
            var bottom: Float,
            var avgLineHeight: Float
        )

        val blocks = ArrayList<MutableBlock>()
        val marginTol = maxOf(pageWidth * 0.025f, 12f)

        for (line in sorted) {
            val lineW = (line.right - line.left).coerceAtLeast(1f)
            val lineText = line.words.joinToString(" ") { it.text }
            if (lineText.isBlank()) continue

            val match = blocks.lastOrNull { block ->
                val vGap = line.top - block.bottom
                val maxVGap = maxOf(block.avgLineHeight, line.avgHeight) * 1.35f
                if (vGap < -line.avgHeight * 0.45f || vGap > maxVGap) return@lastOrNull false

                val blockW = (block.right - block.left).coerceAtLeast(1f)
                val overlap = minOf(line.right, block.right) - maxOf(line.left, block.left)
                val minW = minOf(lineW, blockW)
                val strongOverlap = overlap >= minW * 0.45f
                val alignedLeft = abs(line.left - block.left) <= marginTol
                val similarFont = abs(line.avgHeight - block.avgLineHeight) <= maxOf(line.avgHeight, block.avgLineHeight) * 0.45f
                (strongOverlap || alignedLeft) && similarFont
            }

            if (match != null) {
                val prevCount = match.lines.size
                match.lines.add(line)
                match.left = minOf(match.left, line.left)
                match.right = maxOf(match.right, line.right)
                match.top = minOf(match.top, line.top)
                match.bottom = maxOf(match.bottom, line.bottom)
                match.avgLineHeight = (match.avgLineHeight * prevCount + line.avgHeight) / (prevCount + 1)
            } else {
                blocks.add(
                    MutableBlock(
                        lines = mutableListOf(line),
                        left = line.left,
                        top = line.top,
                        right = line.right,
                        bottom = line.bottom,
                        avgLineHeight = line.avgHeight
                    )
                )
            }
        }

        return blocks.map { block ->
            val ocrBlock = OcrBlock(
                lines = block.lines.map { line ->
                    OcrLine(
                        text = line.words.joinToString(" ") { it.text },
                        left = line.left.toInt(),
                        top = line.top.toInt(),
                        right = line.right.toInt(),
                        bottom = line.bottom.toInt()
                    )
                },
                left = block.left.toInt(),
                top = block.top.toInt(),
                right = block.right.toInt(),
                bottom = block.bottom.toInt()
            )
            ocrBlock to block.lines
        }
    }

    private class IdentityBlockMap(pairs: List<Pair<OcrBlock, List<RawLine>>>) {
        private val map = java.util.IdentityHashMap<OcrBlock, List<RawLine>>(pairs.size)
        init {
            for ((block, lines) in pairs) {
                map[block] = lines
            }
        }
        fun linesFor(block: OcrBlock): List<RawLine> = map[block].orEmpty()
    }

    /**
     * Emits normalized (0f..1f) [OcrWordBox] entries strictly following [orderedBlocks] column
     * reading order so multi-word phrase highlighting across wrapped lines stays exact.
     */
    private fun emitOrderedWordBoxes(
        orderedBlocks: List<OcrBlock>,
        linesByBlock: IdentityBlockMap,
        pageWidth: Float,
        pageHeight: Float
    ): List<OcrWordBox> {
        val safeW = pageWidth.coerceAtLeast(1f)
        val safeH = pageHeight.coerceAtLeast(1f)
        val result = ArrayList<OcrWordBox>()

        for (block in orderedBlocks) {
            val blockLines = linesByBlock.linesFor(block).sortedWith(compareBy({ it.top }, { it.left }))
            for (line in blockLines) {
                for (word in line.words) {
                    val withoutEmDashes = word.text.replace('\u2014', ' ').replace('\u2015', ' ')
                    val cleanWord = NewspaperTextNormalizer.cleanForSearch(withoutEmDashes)
                        .trim { !it.isLetterOrDigit() && it != '-' }
                    if (cleanWord.isEmpty()) continue
                    result.add(
                        OcrWordBox(
                            word = cleanWord,
                            leftNorm = (word.left / safeW).coerceIn(0f, 1f),
                            topNorm = (word.top / safeH).coerceIn(0f, 1f),
                            rightNorm = (word.right / safeW).coerceIn(0f, 1f),
                            bottomNorm = (word.bottom / safeH).coerceIn(0f, 1f)
                        )
                    )
                }
            }
        }
        return result
    }

    private class PositionCollectorStripper : PDFTextStripper() {
        val glyphs = ArrayList<Glyph>(2048)
        var detectedPageWidth = 0f
        var detectedPageHeight = 0f

        override fun processTextPosition(text: TextPosition) {
            val unicode = text.unicode ?: return
            if (unicode.isEmpty()) return

            val pageW = text.pageWidth
            val pageH = text.pageHeight
            if (pageW > 1f) detectedPageWidth = pageW
            if (pageH > 1f) detectedPageHeight = pageH
            val safeH = if (pageH > 1f) pageH else 792f

            val x = text.xDirAdj
            val y = text.yDirAdj
            val w = text.widthDirAdj.coerceAtLeast(0f)
            val rawH = text.heightDir
            val h = if (rawH > 0.5f && rawH < safeH * 0.25f) {
                rawH
            } else {
                text.fontSizeInPt.coerceIn(4f, 96f)
            }

            val top = (y - h).coerceIn(0f, safeH)
            val bottom = (y + h * 0.22f).coerceIn(top + 0.5f, safeH)
            val spaceW = text.widthOfSpace.takeIf { it > 0.5f && it < h * 2.5f } ?: (h * 0.35f)

            glyphs.add(
                Glyph(
                    text = unicode,
                    x = x,
                    y = y,
                    width = w,
                    height = h,
                    top = top,
                    bottom = bottom,
                    spaceWidth = spaceW
                )
            )
        }
    }
}
