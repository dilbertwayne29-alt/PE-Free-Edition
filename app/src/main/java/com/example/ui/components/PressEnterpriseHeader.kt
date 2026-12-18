package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EditionDate
import com.example.ui.theme.PlayfairFontFamily
import com.example.ui.theme.PlusJakartaFontFamily

object EditorialBarDimensions {
    val TopContentHeight = 52.dp
    val TopDividerThickness = 1.dp
    val TopAccentThickness = 2.dp
    val BottomDividerThickness = 1.dp
    val BottomContentHeight = 56.dp
}

@Composable
fun PressEnterpriseHeader(
    currentDate: EditionDate,
    isViewingPaper: Boolean,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onExitReadingMode: () -> Unit,
    onOpenDatePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeInk = MaterialTheme.colorScheme.onSurface
    val disabledInk = activeInk.copy(alpha = 0.28f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("pe_desk_header"),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorialBarDimensions.TopContentHeight)
            ) {
                // Bottom-aligned symmetrical controls row
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    // Left: In reading mode -> "Back" exits reading mode; in browse mode -> "Prev" walks previous day
                    val leftEnabled = if (isViewingPaper) true else canGoPrev
                    val leftTint = if (leftEnabled) activeInk else disabledInk
                    val leftLabel = if (isViewingPaper) "Back" else "Prev"
                    val leftDescription = if (isViewingPaper) "Exit Reading Mode" else "Previous Day"
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 64.dp)
                            .clickable(enabled = leftEnabled) {
                                if (isViewingPaper) onExitReadingMode() else onPrevDay()
                            }
                            .padding(start = 6.dp, end = 8.dp, bottom = 6.dp)
                            .testTag(if (isViewingPaper) "nav_exit_reading_btn" else "nav_prev_day_btn"),
                        contentAlignment = Alignment.BottomStart
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = leftDescription,
                                tint = leftTint,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = leftLabel,
                                style = TextStyle(
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = leftTint,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    // Center: Edition Date below "PRESS ENTERPRISE"
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onOpenDatePicker() }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                            .testTag("nav_open_date_picker_btn"),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = "Pick Date",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = currentDate.formatShortDisplay(),
                                style = TextStyle(
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Right: Next Day (dimmed & untappable while reading an edition or on the most current edition)
                    val rightEnabled = !isViewingPaper && canGoNext
                    val nextTint = if (rightEnabled) activeInk else disabledInk
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 64.dp)
                            .clickable(enabled = rightEnabled) { onNextDay() }
                            .padding(start = 8.dp, end = 6.dp, bottom = 6.dp)
                            .testTag("nav_next_day_btn"),
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Next",
                                style = TextStyle(
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = nextTint,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next Day",
                                tint = nextTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Topmost & centered masthead flush under status bar
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 17.5.sp, fontWeight = FontWeight.Bold)) {
                            append("P")
                        }
                        withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold)) {
                            append("RESS ")
                        }
                        withStyle(SpanStyle(fontSize = 17.5.sp, fontWeight = FontWeight.Bold)) {
                            append("E")
                        }
                        withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold)) {
                            append("NTERPRISE")
                        }
                    },
                    style = TextStyle(
                        fontFamily = PlayfairFontFamily,
                        color = activeInk,
                        letterSpacing = 0.2.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 24.dp)
                )
            }

            // Bottom divider + red/burgundy rule
            HorizontalDivider(
                thickness = EditorialBarDimensions.TopDividerThickness,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorialBarDimensions.TopAccentThickness)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
    }
}
