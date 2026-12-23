package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EditionDate
import com.example.data.search.IndexingPhase
import com.example.data.search.OcrIndexStatus
import com.example.data.search.OcrModelState
import com.example.data.search.PageIndexSource
import com.example.data.search.SearchResultItem
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.NewsprintCream
import com.example.ui.theme.PlayfairFontFamily
import com.example.ui.theme.PlusJakartaFontFamily

@Composable
fun SearchResultsPanel(
    query: String,
    results: List<SearchResultItem>,
    isSearching: Boolean,
    indexStatus: OcrIndexStatus,
    ocrModelState: OcrModelState = OcrModelState.Installed,
    downloadedEditionCount: Int,
    onDownloadOcrModel: () -> Unit = {},
    onResultClick: (date: EditionDate, pageNumber: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = LocalIsDarkTheme.current
    val accentColor = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary
    val highlightBg = if (isDarkTheme) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    }
    val highlightInk = if (isDarkTheme) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }

    val distinctEditionCount = remember(results) {
        results.map { it.date.dateKey }.toSet().size
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding()
            .testTag("ocr_search_results_panel")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Live background OCR indexing status banner
            AnimatedVisibility(
                visible = indexStatus.isIndexing,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("ocr_indexing_banner")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        val dateLabel = indexStatus.currentDate?.formatCompactDisplay() ?: "edition"
                        val totalPages = indexStatus.totalPagesInEdition.coerceAtLeast(1)
                        val progress = (indexStatus.currentPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
                        val safeTotalEditions = indexStatus.totalDownloadedEditionCount.coerceAtLeast(1)
                        val currentEditionNumber = (indexStatus.indexedEditionCount + 1).coerceAtMost(safeTotalEditions)
                        val actionLabel = when (indexStatus.phase) {
                            IndexingPhase.EMBEDDED_TEXT -> "Extracting text from $dateLabel ($currentEditionNumber/$safeTotalEditions)"
                            IndexingPhase.OCR_SCAN -> "Scanning $dateLabel with OCR ($currentEditionNumber/$safeTotalEditions)"
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = actionLabel,
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Page ${indexStatus.currentPage}/$totalPages",
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            val hasIndexedText = indexStatus.embeddedPageCount > 0 || indexStatus.ocrPageCount > 0
            val showInlinePendingOcrBanner = ocrModelState !is OcrModelState.Installed &&
                indexStatus.pendingOcrPageCount > 0 &&
                (hasIndexedText || results.isNotEmpty())
            AnimatedVisibility(
                visible = showInlinePendingOcrBanner,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                PendingOcrInlineBanner(
                    pendingPages = indexStatus.pendingOcrPageCount,
                    ocrModelState = ocrModelState,
                    accentColor = accentColor,
                    onDownloadOcrModel = onDownloadOcrModel
                )
            }

            val needsFullScreenOcrPrompt = ocrModelState !is OcrModelState.Installed &&
                results.isEmpty() &&
                !indexStatus.isIndexing &&
                !hasIndexedText &&
                indexStatus.pendingOcrPageCount > 0

            when {
                needsFullScreenOcrPrompt -> {
                    OcrModelActionState(
                        ocrModelState = ocrModelState,
                        accentColor = accentColor,
                        onDownloadOcrModel = onDownloadOcrModel
                    )
                }

                downloadedEditionCount == 0 && !indexStatus.isIndexing -> {
                    SearchEmptyState(
                        icon = Icons.Outlined.Download,
                        title = "No downloaded editions yet",
                        subtitle = "Download one or more editions first to search headlines, stories, and names offline.",
                        tint = accentColor
                    )
                }

                query.trim().isEmpty() -> {
                    val indexedCount = indexStatus.indexedEditionCount
                    val statusLine = when {
                        indexStatus.isIndexing ->
                            "Indexing downloaded papers in the background — results will appear as pages finish."
                        indexedCount == 1 ->
                            "Ready to search 1 indexed edition. Embedded PDF text works immediately, with optional OCR fallback for scanned pages."
                        indexedCount > 1 ->
                            "Ready to search $indexedCount indexed editions. Embedded PDF text works immediately, with optional OCR fallback for scanned pages."
                        else ->
                            "Type a word, name, or phrase to search across all downloaded editions offline."
                    }
                    SearchEmptyState(
                        icon = Icons.Outlined.Search,
                        title = "Search downloaded editions",
                        subtitle = statusLine,
                        tint = accentColor
                    )
                }

                isSearching -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                results.isEmpty() -> {
                    val subtitle = when {
                        indexStatus.isIndexing ->
                            "No matches in finished pages yet. More downloaded editions are still being indexed."
                        indexStatus.pendingOcrPageCount > 0 && ocrModelState !is OcrModelState.Installed ->
                            "Try another spelling, or download optional OCR to search ${indexStatus.pendingOcrPageCount} scanned ${if (indexStatus.pendingOcrPageCount == 1) "page" else "pages"}."
                        indexStatus.failedPageCount > 0 ->
                            "Try a shorter word, name, or different spelling. ${indexStatus.failedPageCount} ${if (indexStatus.failedPageCount == 1) "page" else "pages"} failed to index."
                        else ->
                            "Try a shorter word, name, or different spelling."
                    }
                    SearchEmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = "No matches for \"${query.trim()}\"",
                        subtitle = subtitle,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("ocr_search_results_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "results_summary") {
                            val pageWord = if (results.size == 1) "page" else "pages"
                            val editionWord = if (distinctEditionCount == 1) "edition" else "editions"
                            Text(
                                text = "${results.size} matching $pageWord across $distinctEditionCount $editionWord",
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
                            )
                        }

                        items(
                            items = results,
                            key = { "${it.date.dateKey}_p${it.pageNumber}" }
                        ) { item ->
                            SearchResultCard(
                                item = item,
                                highlightBg = highlightBg,
                                highlightInk = highlightInk,
                                onClick = { onResultClick(item.date, item.pageNumber) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    item: SearchResultItem,
    highlightBg: Color,
    highlightInk: Color,
    onClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(14.dp)
    val annotatedSnippet = remember(item.snippet, item.highlightRanges, highlightBg, highlightInk) {
        buildAnnotatedString {
            append(item.snippet)
            item.highlightRanges.forEach { range ->
                val safeStart = range.first.coerceIn(0, item.snippet.length)
                val safeEnd = (range.last + 1).coerceIn(safeStart, item.snippet.length)
                if (safeStart < safeEnd) {
                    addStyle(
                        style = SpanStyle(
                            background = highlightBg,
                            color = highlightInk,
                            fontWeight = FontWeight.Bold
                        ),
                        start = safeStart,
                        end = safeEnd
                    )
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = cardShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable(onClick = onClick)
            .testTag("ocr_search_result_${item.date.dateKey}_p${item.pageNumber}")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.date.formatShortDisplay(),
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.isApproximateMatch) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "Close match",
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Page ${item.pageNumber}",
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = annotatedSnippet,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                val matchLabel = when {
                    item.isApproximateMatch && item.matchCount == 1 -> "1 close match"
                    item.isApproximateMatch -> "${item.matchCount} close matches"
                    item.matchCount == 1 -> "1 match"
                    else -> "${item.matchCount} matches"
                }
                val sourceLabel = when (item.source) {
                    PageIndexSource.EMBEDDED -> " · Text"
                    PageIndexSource.OCR -> " · OCR"
                    PageIndexSource.NEEDS_OCR -> " · Partial text"
                    else -> ""
                }
                Text(
                    text = "$matchLabel$sourceLabel · Tap to open page ${item.pageNumber}",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        }
    }
}

@Composable
private fun PendingOcrInlineBanner(
    pendingPages: Int,
    ocrModelState: OcrModelState,
    accentColor: Color,
    onDownloadOcrModel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("search_pending_ocr_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                val pageWord = if (pendingPages == 1) "page" else "pages"
                val headline = when (ocrModelState) {
                    is OcrModelState.Downloading -> {
                        val pct = ocrModelState.progress?.let { " (${(it * 100).toInt()}%)" }.orEmpty()
                        "Downloading OCR model…$pct"
                    }
                    is OcrModelState.Failed -> "OCR download failed"
                    else -> "$pendingPages scanned $pageWord need optional OCR"
                }
                Text(
                    text = headline,
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Embedded PDF text is already searchable.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (ocrModelState is OcrModelState.NotInstalled || ocrModelState is OcrModelState.Failed) {
                TextButton(
                    onClick = onDownloadOcrModel,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("search_inline_download_ocr_btn")
                ) {
                    Text(
                        text = if (ocrModelState is OcrModelState.Failed) "Retry" else "Download",
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = accentColor
                    )
                }
            } else if (ocrModelState is OcrModelState.Downloading) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(end = 10.dp)
                        .size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    tint: Color
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint.copy(alpha = 0.85f),
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                fontFamily = PlayfairFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontFamily = PlusJakartaFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun OcrModelActionState(
    ocrModelState: OcrModelState,
    accentColor: Color,
    onDownloadOcrModel: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            when (ocrModelState) {
                OcrModelState.Checking -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Checking OCR availability…",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 13.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                OcrModelState.NotInstalled -> {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Optional offline OCR search",
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Download the text-recognition model once via Google Play Services to scan & index downloaded papers offline. Leaving it optional keeps the app download small.",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onDownloadOcrModel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("search_download_ocr_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Download OCR Model",
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                    }
                }

                is OcrModelState.Downloading -> {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        tint = accentColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val pctText = ocrModelState.progress?.let { " (${(it * 100).toInt()}%)" }.orEmpty()
                    Text(
                        text = "Downloading OCR model…$pctText",
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val progress = ocrModelState.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth(0.82f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth(0.82f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "You can close search or keep reading while Google Play Services finishes installing the model.",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                is OcrModelState.Failed -> {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "OCR download failed",
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onDownloadOcrModel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("search_retry_ocr_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Retry Download",
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp
                        )
                    }
                }

                is OcrModelState.Unavailable -> {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "OCR search unavailable",
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                OcrModelState.Installed -> Unit
            }
        }
    }
}
