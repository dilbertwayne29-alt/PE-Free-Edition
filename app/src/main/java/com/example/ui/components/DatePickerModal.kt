package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.EditionDate
import com.example.ui.theme.PlayfairFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val CachedGreenInk = Color(0xFF14532D)
private val CachedGreenFill = Color(0xFF86EFAC)

private enum class DatePickerViewMode {
    DayGrid,
    YearGrid,
    MonthGrid
}

fun isEditionDateSelectable(
    candidate: EditionDate,
    earliestAvailableDate: EditionDate,
    latestAvailableDate: EditionDate,
    unavailableDateKeys: Set<String> = emptySet()
): Boolean {
    return !candidate.isBefore(earliestAvailableDate) &&
        !candidate.isAfter(latestAvailableDate) &&
        !unavailableDateKeys.contains(candidate.dateKey)
}

fun isEditionMonthSelectable(
    year: Int,
    month: Int,
    earliestAvailableDate: EditionDate,
    latestAvailableDate: EditionDate
): Boolean {
    if (month !in 1..12) return false
    val afterOrAtEarliest = (year > earliestAvailableDate.year) ||
        (year == earliestAvailableDate.year && month >= earliestAvailableDate.month)
    val beforeOrAtLatest = (year < latestAvailableDate.year) ||
        (year == latestAvailableDate.year && month <= latestAvailableDate.month)
    return afterOrAtEarliest && beforeOrAtLatest
}

@Composable
fun DatePickerModal(
    initialDate: EditionDate,
    earliestAvailableDate: EditionDate,
    latestAvailableDate: EditionDate,
    cachedDateKeys: Set<String>,
    downloadingDateKeys: Set<String> = emptySet(),
    unavailableDateKeys: Set<String> = emptySet(),
    onDisplayedMonthChanged: (year: Int, month: Int) -> Unit = { _, _ -> },
    onDateSelected: (EditionDate) -> Unit,
    onMultipleDatesDownload: (List<EditionDate>) -> Unit = {},
    onDismiss: () -> Unit
) {
    val clampedInitial = initialDate.coerceIn(earliestAvailableDate, latestAvailableDate)
    var selectedDate by remember { mutableStateOf(clampedInitial) }
    var isMultiSelectMode by remember { mutableStateOf(false) }
    var multiSelectedDates by remember { mutableStateOf<Set<EditionDate>>(emptySet()) }
    var displayedYear by remember { mutableIntStateOf(clampedInitial.year) }
    var displayedMonth by remember { mutableIntStateOf(clampedInitial.month) } // 1..12
    var viewMode by remember { mutableStateOf(DatePickerViewMode.DayGrid) }

    LaunchedEffect(displayedYear, displayedMonth, viewMode, earliestAvailableDate, latestAvailableDate) {
        if (viewMode == DatePickerViewMode.DayGrid) {
            onDisplayedMonthChanged(displayedYear, displayedMonth)
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onAccentColor = MaterialTheme.colorScheme.onPrimary
    val darkerOutlineColor = MaterialTheme.colorScheme.onPrimaryContainer
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    val canGoPrevMonth = (displayedYear > earliestAvailableDate.year) ||
        (displayedYear == earliestAvailableDate.year && displayedMonth > earliestAvailableDate.month)
    val canGoNextMonth = (displayedYear < latestAvailableDate.year) ||
        (displayedYear == latestAvailableDate.year && displayedMonth < latestAvailableDate.month)

    val monthTitle = remember(displayedYear, displayedMonth) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, displayedYear)
            set(Calendar.MONTH, displayedMonth - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edition_date_picker_dialog")
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header: label + "Today's Date" quick jump (or "Clear" in multi-select mode)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 10.dp, top = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isMultiSelectMode) "Select dates to download" else "Select edition date",
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = onSurfaceVariant
                    )
                    if (isMultiSelectMode) {
                        TextButton(
                            onClick = { multiSelectedDates = emptySet() },
                            enabled = multiSelectedDates.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = primaryColor,
                                disabledContentColor = primaryColor.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.testTag("date_picker_clear_selection_button")
                        ) {
                            Text(
                                text = "Clear",
                                fontFamily = PlusJakartaFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            )
                        }
                    } else {
                        TextButton(
                            onClick = {
                                onDateSelected(latestAvailableDate)
                                onDismiss()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("date_picker_today_button")
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Select",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    lineHeight = 13.sp,
                                    color = primaryColor
                                )
                                Text(
                                    text = "Today's Date",
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp,
                                    lineHeight = 14.sp,
                                    color = primaryColor
                                )
                            }
                        }
                    }
                }

                // Selected date headline (or selected count in multi-select mode)
                val headlineText = if (isMultiSelectMode) {
                    when (val count = multiSelectedDates.size) {
                        0 -> "Tap dates to download"
                        1 -> "1 date selected"
                        else -> "$count dates selected"
                    }
                } else {
                    selectedDate.formatDisplay()
                }
                Text(
                    text = headlineText,
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    color = onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)
                )

                // Dedicated toggle button for batch downloading multiple dates
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                        .height(48.dp)
                        .clickable {
                            isMultiSelectMode = !isMultiSelectMode
                            if (!isMultiSelectMode) {
                                multiSelectedDates = emptySet()
                            }
                        }
                        .testTag("date_picker_multi_select_toggle"),
                    contentAlignment = Alignment.Center
                ) {
                    val pillShape = RoundedCornerShape(18.dp)
                    val containerColor = if (isMultiSelectMode) {
                        primaryColor
                    } else {
                        Color.Transparent
                    }
                    val borderColor = if (isMultiSelectMode) {
                        darkerOutlineColor
                    } else {
                        primaryColor.copy(alpha = 0.6f)
                    }
                    val contentTint = if (isMultiSelectMode) {
                        onAccentColor
                    } else {
                        primaryColor
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(pillShape)
                            .background(containerColor)
                            .border(width = 1.dp, color = borderColor, shape = pillShape)
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isMultiSelectMode) Icons.Default.Close else Icons.Outlined.Download,
                            contentDescription = null,
                            tint = contentTint,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isMultiSelectMode) {
                                "Exit multi-select"
                            } else {
                                "Select multiple to download"
                            },
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = contentTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                // Month / Year selector row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val headerToggleLabel = when (viewMode) {
                        DatePickerViewMode.DayGrid -> monthTitle
                        DatePickerViewMode.YearGrid -> "Select year"
                        DatePickerViewMode.MonthGrid -> "$displayedYear · Select month"
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                viewMode = when (viewMode) {
                                    DatePickerViewMode.DayGrid -> DatePickerViewMode.YearGrid
                                    DatePickerViewMode.YearGrid -> DatePickerViewMode.DayGrid
                                    DatePickerViewMode.MonthGrid -> DatePickerViewMode.YearGrid
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                            .testTag("date_picker_year_toggle"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = headerToggleLabel,
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurface
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Choose Year or Month",
                            tint = onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (viewMode == DatePickerViewMode.DayGrid) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    if (canGoPrevMonth) {
                                        if (displayedMonth == 1) {
                                            displayedYear -= 1
                                            displayedMonth = 12
                                        } else {
                                            displayedMonth -= 1
                                        }
                                    }
                                },
                                enabled = canGoPrevMonth,
                                modifier = Modifier.testTag("date_picker_prev_month")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous Month",
                                    tint = if (canGoPrevMonth) onSurface else onSurface.copy(alpha = 0.25f)
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (canGoNextMonth) {
                                        if (displayedMonth == 12) {
                                            displayedYear += 1
                                            displayedMonth = 1
                                        } else {
                                            displayedMonth += 1
                                        }
                                    }
                                },
                                enabled = canGoNextMonth,
                                modifier = Modifier.testTag("date_picker_next_month")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next Month",
                                    tint = if (canGoNextMonth) onSurface else onSurface.copy(alpha = 0.25f)
                                )
                            }
                        }
                    }
                }

                when (viewMode) {
                    DatePickerViewMode.YearGrid -> {
                        val years = remember(earliestAvailableDate.year, latestAvailableDate.year) {
                            (latestAvailableDate.year downTo earliestAvailableDate.year).toList()
                        }
                        val gridState = rememberLazyGridState()
                        LaunchedEffect(viewMode) {
                            val idx = years.indexOf(displayedYear).coerceAtLeast(0)
                            gridState.scrollToItem(idx)
                        }

                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(288.dp)
                                .testTag("date_picker_year_grid")
                        ) {
                            items(years) { year ->
                                val isCurrentYear = year == displayedYear
                                Box(
                                    modifier = Modifier
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(
                                            if (isCurrentYear) primaryColor else Color.Transparent
                                        )
                                        .then(
                                            if (isCurrentYear) {
                                                Modifier.border(
                                                    1.5.dp,
                                                    darkerOutlineColor,
                                                    RoundedCornerShape(24.dp)
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable {
                                            displayedYear = year
                                            // Keep displayedMonth inside valid bounds for edge years
                                            if (year == earliestAvailableDate.year && displayedMonth < earliestAvailableDate.month) {
                                                displayedMonth = earliestAvailableDate.month
                                            } else if (year == latestAvailableDate.year && displayedMonth > latestAvailableDate.month) {
                                                displayedMonth = latestAvailableDate.month
                                            }
                                            viewMode = DatePickerViewMode.MonthGrid
                                        }
                                        .testTag("calendar_year_$year"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = year.toString(),
                                        fontFamily = PlusJakartaFontFamily,
                                        fontSize = 14.sp,
                                        fontWeight = if (isCurrentYear) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrentYear) onAccentColor else onSurface
                                    )
                                }
                            }
                        }
                    }

                    DatePickerViewMode.MonthGrid -> {
                        val monthNames = remember {
                            listOf(
                                "Jan", "Feb", "Mar",
                                "Apr", "May", "Jun",
                                "Jul", "Aug", "Sep",
                                "Oct", "Nov", "Dec"
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(288.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .testTag("date_picker_month_grid"),
                            verticalArrangement = Arrangement.SpaceEvenly
                        ) {
                            for (row in 0 until 4) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (col in 0 until 3) {
                                        val monthNumber = row * 3 + col + 1
                                        val isSelectable = isEditionMonthSelectable(
                                            year = displayedYear,
                                            month = monthNumber,
                                            earliestAvailableDate = earliestAvailableDate,
                                            latestAvailableDate = latestAvailableDate
                                        )
                                        val isCurrentMonth = monthNumber == displayedMonth && isSelectable

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .clip(RoundedCornerShape(24.dp))
                                                .background(
                                                    if (isCurrentMonth) primaryColor else Color.Transparent
                                                )
                                                .then(
                                                    if (isCurrentMonth) {
                                                        Modifier.border(
                                                            1.5.dp,
                                                            darkerOutlineColor,
                                                            RoundedCornerShape(24.dp)
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clickable(enabled = isSelectable) {
                                                    displayedMonth = monthNumber
                                                    viewMode = DatePickerViewMode.DayGrid
                                                }
                                                .testTag("calendar_month_$monthNumber"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = monthNames[monthNumber - 1],
                                                fontFamily = PlusJakartaFontFamily,
                                                fontSize = 14.sp,
                                                fontWeight = if (isCurrentMonth) FontWeight.Bold else FontWeight.Medium,
                                                color = when {
                                                    !isSelectable -> onSurface.copy(alpha = 0.25f)
                                                    isCurrentMonth -> onAccentColor
                                                    else -> onSurface
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DatePickerViewMode.DayGrid -> {
                        // Day-of-week header
                        val weekdayLabels = listOf("S", "M", "T", "W", "T", "F", "S")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            weekdayLabels.forEach { label ->
                                Text(
                                    text = label,
                                    fontFamily = PlusJakartaFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                    // Calendar month grid (6 rows max for consistent dialog height)
                    val firstDayCal = remember(displayedYear, displayedMonth) {
                        Calendar.getInstance().apply {
                            set(Calendar.YEAR, displayedYear)
                            set(Calendar.MONTH, displayedMonth - 1)
                            set(Calendar.DAY_OF_MONTH, 1)
                        }
                    }
                    val firstDayOfWeekOffset = firstDayCal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
                    val daysInMonth = firstDayCal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    val totalCells = ((firstDayOfWeekOffset + daysInMonth + 6) / 7) * 7
                    val rowCount = totalCells / 7

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .height(288.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        for (row in 0 until rowCount) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (col in 0 until 7) {
                                    val cellIndex = row * 7 + col
                                    val dayNumber = cellIndex - firstDayOfWeekOffset + 1
                                    if (dayNumber in 1..daysInMonth) {
                                        val cellDate = EditionDate(displayedYear, displayedMonth, dayNumber)
                                        val isSelectable = isEditionDateSelectable(
                                            candidate = cellDate,
                                            earliestAvailableDate = earliestAvailableDate,
                                            latestAvailableDate = latestAvailableDate,
                                            unavailableDateKeys = unavailableDateKeys
                                        )
                                        val isCached = cachedDateKeys.contains(cellDate.dateKey)
                                        val isDownloading = downloadingDateKeys.contains(cellDate.dateKey)
                                        val isSelected = if (isMultiSelectMode) {
                                            multiSelectedDates.contains(cellDate) && isSelectable && !isCached && !isDownloading
                                        } else {
                                            cellDate == selectedDate && isSelectable
                                        }
                                        val isCellClickable = if (isMultiSelectMode) {
                                            isSelectable && !isCached && !isDownloading
                                        } else {
                                            isSelectable
                                        }
                                        val isLatest = cellDate == latestAvailableDate

                                        CalendarDayCell(
                                            dayNumber = dayNumber,
                                            isSelectable = isSelectable,
                                            isClickable = isCellClickable,
                                            isSelected = isSelected,
                                            isCached = isCached,
                                            isDownloading = isMultiSelectMode && isDownloading,
                                            isLatest = isLatest,
                                            primaryColor = primaryColor,
                                            onAccentColor = onAccentColor,
                                            onSurface = onSurface,
                                            onClick = {
                                                if (isMultiSelectMode) {
                                                    multiSelectedDates = if (multiSelectedDates.contains(cellDate)) {
                                                        multiSelectedDates - cellDate
                                                    } else {
                                                        multiSelectedDates + cellDate
                                                    }
                                                } else {
                                                    selectedDate = cellDate
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
                }

                // Compact bottom bar: legend on the left, Cancel & Select on the right
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(CachedGreenFill)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Downloaded",
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = onSurfaceVariant,
                                maxLines = 1
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .border(1.5.dp, primaryColor, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (latestAvailableDate == EditionDate.today()) "Today" else "Latest",
                                fontFamily = PlusJakartaFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.textButtonColors(contentColor = primaryColor),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("date_picker_cancel_button")
                        ) {
                            Text("Cancel")
                        }
                        if (isMultiSelectMode) {
                            val selectedToDownload = multiSelectedDates.filter { date ->
                                isEditionDateSelectable(
                                    candidate = date,
                                    earliestAvailableDate = earliestAvailableDate,
                                    latestAvailableDate = latestAvailableDate,
                                    unavailableDateKeys = unavailableDateKeys
                                ) && !cachedDateKeys.contains(date.dateKey) &&
                                    !downloadingDateKeys.contains(date.dateKey)
                            }.sorted()
                            val canConfirmDownload = selectedToDownload.isNotEmpty()
                            Button(
                                onClick = {
                                    if (canConfirmDownload) {
                                        onMultipleDatesDownload(selectedToDownload)
                                        onDismiss()
                                    }
                                },
                                enabled = canConfirmDownload,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = primaryColor,
                                    contentColor = onAccentColor,
                                    disabledContainerColor = primaryColor.copy(alpha = 0.25f),
                                    disabledContentColor = onAccentColor.copy(alpha = 0.5f)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.testTag("date_picker_download_selected_button")
                            ) {
                                Text(
                                    text = if (canConfirmDownload) {
                                        "Download (${selectedToDownload.size})"
                                    } else {
                                        "Download"
                                    },
                                    fontFamily = PlusJakartaFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }
                        } else {
                            val canConfirmSelected = isEditionDateSelectable(
                                candidate = selectedDate,
                                earliestAvailableDate = earliestAvailableDate,
                                latestAvailableDate = latestAvailableDate,
                                unavailableDateKeys = unavailableDateKeys
                            )
                            TextButton(
                                onClick = {
                                    if (canConfirmSelected) {
                                        onDateSelected(selectedDate)
                                    }
                                    onDismiss()
                                },
                                enabled = canConfirmSelected,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = primaryColor,
                                    disabledContentColor = primaryColor.copy(alpha = 0.35f)
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("date_picker_confirm_button")
                            ) {
                                Text(
                                    text = "Select",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayCell(
    dayNumber: Int,
    isSelectable: Boolean,
    isClickable: Boolean,
    isSelected: Boolean,
    isCached: Boolean,
    isDownloading: Boolean,
    isLatest: Boolean,
    primaryColor: Color,
    onAccentColor: Color,
    onSurface: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .clickable(enabled = isClickable, onClick = onClick)
            .testTag("calendar_day_$dayNumber"),
        contentAlignment = Alignment.Center
    ) {
        val darkerOutlineColor = MaterialTheme.colorScheme.onPrimaryContainer
        val circleModifier = if (isSelected) {
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(primaryColor)
                .border(1.5.dp, darkerOutlineColor, CircleShape)
        } else {
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .then(
                    when {
                        isCached && isSelectable -> Modifier.background(CachedGreenFill)
                        isDownloading && isSelectable -> Modifier
                            .background(primaryColor.copy(alpha = 0.16f))
                            .border(1.dp, primaryColor.copy(alpha = 0.55f), CircleShape)
                        else -> Modifier
                    }
                )
                .then(
                    if (isLatest && isSelectable && !isDownloading) {
                        Modifier.border(1.5.dp, primaryColor, CircleShape)
                    } else {
                        Modifier
                    }
                )
        }

        val animatedAlpha by animateFloatAsState(
            targetValue = if (isSelectable) 1f else 0.25f,
            label = "calendar_day_availability_alpha"
        )

        val textColor = when {
            !isSelectable -> onSurface.copy(alpha = animatedAlpha)
            isSelected && isCached -> CachedGreenFill
            isSelected -> onAccentColor
            isCached -> CachedGreenInk
            isDownloading -> primaryColor
            isLatest -> primaryColor
            else -> onSurface.copy(alpha = animatedAlpha)
        }

        Box(
            modifier = circleModifier,
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = dayNumber.toString(),
                fontFamily = PlusJakartaFontFamily,
                fontSize = 13.sp,
                fontWeight = if (isSelected || isCached || isLatest || isDownloading) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
                textAlign = TextAlign.Center
            )
        }
    }
}
