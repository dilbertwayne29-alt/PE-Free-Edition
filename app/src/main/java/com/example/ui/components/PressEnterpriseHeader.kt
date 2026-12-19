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
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EditionDate
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.NewsprintCream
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
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = LocalIsDarkTheme.current
    val activeInk = MaterialTheme.colorScheme.onSurface
    val disabledInk = activeInk.copy(alpha = 0.28f)
    val calendarIconTint = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary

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
            // Compact 52.dp bar: masthead flush at top center, Settings gear at upper right,
            // and Prev/Back | Date | Next cleanly anchored along the bottom row.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorialBarDimensions.TopContentHeight)
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 21.5.sp, fontWeight = FontWeight.Bold)) {
                            append("P")
                        }
                        withStyle(SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)) {
                            append("RESS ")
                        }
                        withStyle(SpanStyle(fontSize = 21.5.sp, fontWeight = FontWeight.Bold)) {
                            append("E")
                        }
                        withStyle(SpanStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)) {
                            append("NTERPRISE")
                        }
                    },
                    style = TextStyle(
                        fontFamily = PlayfairFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSynthesis = FontSynthesis.All,
                        color = MaterialTheme.colorScheme.tertiary,
                        letterSpacing = 0.25.sp,
                        lineHeight = 22.sp,
                        textAlign = TextAlign.Center,
                        textGeometricTransform = TextGeometricTransform(scaleX = 0.92f),
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 1.dp, start = 36.dp, end = 36.dp)
                )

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
                            .widthIn(min = 68.dp)
                            .clickable(enabled = leftEnabled) {
                                if (isViewingPaper) onExitReadingMode() else onPrevDay()
                            }
                            .padding(start = 6.dp, end = 10.dp, bottom = 5.dp)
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
                            Spacer(modifier = Modifier.width(1.dp))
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

                    // Center: Edition Date
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onOpenDatePicker() }
                            .padding(start = 4.dp, end = 4.dp, bottom = 5.dp)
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
                                tint = calendarIconTint,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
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

                    // Right: Upper-right Settings gear cleanly separated above Next Day
                    val rightEnabled = !isViewingPaper && canGoNext
                    val nextTint = if (rightEnabled) activeInk else disabledInk
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(min = 68.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(min = 52.dp)
                                .clickable { onOpenSettings() }
                                .padding(start = 12.dp, end = 10.dp, top = 3.dp)
                                .testTag("nav_settings_btn"),
                            contentAlignment = Alignment.TopEnd
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Settings",
                                tint = activeInk.copy(alpha = 0.92f),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(min = 68.dp)
                                .clickable(enabled = rightEnabled) { onNextDay() }
                                .padding(start = 10.dp, end = 6.dp, bottom = 5.dp)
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
                                Spacer(modifier = Modifier.width(1.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next Day",
                                    tint = nextTint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom divider + editorial burgundy rule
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
