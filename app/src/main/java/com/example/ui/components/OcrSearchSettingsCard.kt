package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.search.IndexingPhase
import com.example.data.search.OcrIndexStatus
import com.example.data.search.OcrModelState
import com.example.data.storage.EmbeddedTextVerdict
import com.example.data.storage.PdfEmbeddedTextReport
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.StarGreen

@Composable
internal fun OcrModelSettingsCardContent(
    ocrModelState: OcrModelState,
    ocrIndexStatus: OcrIndexStatus,
    isCheckingEmbeddedText: Boolean,
    embeddedTextReport: PdfEmbeddedTextReport?,
    accentColor: Color,
    onDownloadOcrModel: () -> Unit,
    onRebuildSearchIndex: () -> Unit,
    onCheckEmbeddedText: () -> Unit
) {
    val buttonBorderColor = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Hybrid search & optional OCR",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Embedded PDF text is extracted automatically with zero downloads. Installing the optional OCR model upgrades only scanned or mixed pages.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        when (ocrModelState) {
            OcrModelState.Checking -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    CircularProgressIndicator(
                        color = accentColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Checking availability…",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OcrModelState.NotInstalled -> {
                Button(
                    onClick = onDownloadOcrModel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.25.dp, buttonBorderColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_download_ocr_btn")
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
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val progress = ocrModelState.progress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                    val pct = ocrModelState.progress?.let { " (${(it * 100).toInt()}%)" }.orEmpty()
                    Text(
                        text = "Downloading via Google Play Services…$pct",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OcrModelState.Installed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_ocr_installed_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = StarGreen,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Installed · Ready for offline scanning & indexing",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            is OcrModelState.Failed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    onClick = onDownloadOcrModel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.25.dp, buttonBorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_retry_ocr_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Retry OCR Download",
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp
                    )
                }
            }

            is OcrModelState.Unavailable -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = ocrModelState.message,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (
            ocrModelState is OcrModelState.Installed ||
            ocrIndexStatus.totalDownloadedEditionCount > 0 ||
            ocrIndexStatus.indexedEditionCount > 0 ||
            ocrIndexStatus.failedPageCount > 0 ||
            ocrIndexStatus.isIndexing
        ) {
            HorizontalDivider(
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ocrIndexStatus.isIndexing) {
                    val totalPages = ocrIndexStatus.totalPagesInEdition.coerceAtLeast(1)
                    val pageProgress = (ocrIndexStatus.currentPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
                    val dateLabel = ocrIndexStatus.currentDate?.formatCompactDisplay().orEmpty()
                    val phaseVerb = when (ocrIndexStatus.phase) {
                        IndexingPhase.EMBEDDED_TEXT -> "Extracting text from"
                        IndexingPhase.OCR_SCAN -> "Scanning with OCR:"
                    }
                    Text(
                        text = if (dateLabel.isNotEmpty()) {
                            "$phaseVerb $dateLabel · Page ${ocrIndexStatus.currentPage} of $totalPages (${ocrIndexStatus.indexedEditionCount}/${ocrIndexStatus.totalDownloadedEditionCount} editions)"
                        } else {
                            "Indexing downloaded editions…"
                        },
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        progress = { pageProgress },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                } else {
                    val total = ocrIndexStatus.totalDownloadedEditionCount
                    val indexed = ocrIndexStatus.indexedEditionCount
                    Text(
                        text = if (total > 0) {
                            "$indexed of $total downloaded editions indexed"
                        } else {
                            "No downloaded editions yet"
                        },
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val breakdownParts = buildList {
                        if (ocrIndexStatus.embeddedPageCount > 0) add("${ocrIndexStatus.embeddedPageCount} text")
                        if (ocrIndexStatus.ocrPageCount > 0) add("${ocrIndexStatus.ocrPageCount} OCR")
                        if (ocrIndexStatus.pendingOcrPageCount > 0) add("${ocrIndexStatus.pendingOcrPageCount} need OCR")
                        if (ocrIndexStatus.failedPageCount > 0) add("${ocrIndexStatus.failedPageCount} failed")
                    }
                    if (breakdownParts.isNotEmpty()) {
                        Text(
                            text = breakdownParts.joinToString(" · "),
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 11.5.sp,
                            color = if (ocrIndexStatus.failedPageCount > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            },
                            modifier = Modifier.testTag("settings_index_breakdown_text")
                        )
                    }
                }

                OutlinedButton(
                    onClick = onRebuildSearchIndex,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.25.dp, buttonBorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_rebuild_ocr_index_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (ocrIndexStatus.failedPageCount > 0) {
                            "Retry & Rebuild Search Index"
                        } else {
                            "Rebuild Search Index"
                        },
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.75.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        )

        OutlinedButton(
            onClick = onCheckEmbeddedText,
            enabled = !isCheckingEmbeddedText,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.25.dp, buttonBorderColor),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("settings_check_embedded_text_btn")
        ) {
            if (isCheckingEmbeddedText) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Inspecting PDFs…",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    text = "Test PDFs for Embedded Text",
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
        }

        if (embeddedTextReport != null) {
            val isPositive = embeddedTextReport.verdict == EmbeddedTextVerdict.EMBEDDED_TEXT ||
                embeddedTextReport.verdict == EmbeddedTextVerdict.MIXED
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("settings_embedded_text_report"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = embeddedTextReport.summary,
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    color = if (isPositive) StarGreen else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = embeddedTextReport.details,
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!embeddedTextReport.sampleSnippet.isNullOrBlank()) {
                    Text(
                        text = "Sample: \"${embeddedTextReport.sampleSnippet}\"",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
