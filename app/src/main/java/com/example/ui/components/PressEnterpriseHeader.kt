package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.delay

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
    isSearchOpen: Boolean = false,
    searchQuery: String = "",
    onOpenSearch: () -> Unit = {},
    onCloseSearch: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onExitReadingMode: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpenSettings: () -> Unit,
    hasUpdateAvailable: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = LocalIsDarkTheme.current
    val activeInk = MaterialTheme.colorScheme.onSurface
    val disabledInk = activeInk.copy(alpha = 0.28f)
    val calendarIconTint = if (isDarkTheme) NewsprintCream else MaterialTheme.colorScheme.primary
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            delay(80L)
            try {
                searchFocusRequester.requestFocus()
                keyboardController?.show()
            } catch (_: Exception) {
            }
        } else {
            keyboardController?.hide()
        }
    }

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
            // Compact 52.dp bar: masthead flush at top center, Search + Settings at upper right,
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
                        .padding(top = 1.dp, start = 48.dp, end = 58.dp)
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

                    // Right: Next Day anchored cleanly at bottom-right (Search + Settings float above via overlay)
                    val rightEnabled = !isViewingPaper && canGoNext
                    val nextTint = if (rightEnabled) activeInk else disabledInk
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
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

                // Upper-right action pair: Magnifying glass Search + Settings gear (keeps Date dead-center)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .height(28.dp)
                        .padding(end = 6.dp, top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenSearch() }
                            .testTag("nav_search_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search downloaded editions",
                            tint = activeInk.copy(alpha = 0.92f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenSettings() }
                            .testTag("nav_settings_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = if (hasUpdateAvailable) "Settings (update available)" else "Settings",
                            tint = activeInk.copy(alpha = 0.92f),
                            modifier = Modifier.size(18.dp)
                        )
                        if (hasUpdateAvailable) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 3.dp, end = 3.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                    .testTag("nav_settings_update_badge")
                            )
                        }
                    }
                }

                // Expanding search bubble that scrolls out horizontally from the magnifying glass
                androidx.compose.animation.AnimatedVisibility(
                    visible = isSearchOpen,
                    enter = expandHorizontally(
                        expandFrom = Alignment.End,
                        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                    ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                    exit = shrinkHorizontally(
                        shrinkTowards = Alignment.End,
                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                    ) + fadeOut(animationSpec = tween(durationMillis = 140)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val bubbleShape = RoundedCornerShape(22.dp)
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(bubbleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                    shape = bubbleShape
                                )
                                .padding(start = 12.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = calendarIconTint,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search downloaded papers...",
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 13.5.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(calendarIconTint),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { keyboardController?.hide() }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(searchFocusRequester)
                                        .testTag("header_search_input")
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier.testTag("header_search_clear_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear search",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                        }

                        TextButton(
                            onClick = {
                                keyboardController?.hide()
                                onCloseSearch()
                            },
                            modifier = Modifier.testTag("header_search_cancel_btn")
                        ) {
                            Text(
                                text = "Cancel",
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                color = calendarIconTint
                            )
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
