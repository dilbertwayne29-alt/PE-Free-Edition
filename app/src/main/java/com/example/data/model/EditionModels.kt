package com.example.data.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class EditionDate(
    val year: Int,
    val month: Int, // 1 - 12
    val day: Int    // 1 - 31
) : Comparable<EditionDate> {
    override fun compareTo(other: EditionDate): Int {
        if (year != other.year) return year.compareTo(other.year)
        if (month != other.month) return month.compareTo(other.month)
        return day.compareTo(other.day)
    }

    fun isAfter(other: EditionDate): Boolean = this > other

    fun isBefore(other: EditionDate): Boolean = this < other

    fun coerceIn(min: EditionDate, max: EditionDate): EditionDate {
        return when {
            this < min -> min
            this > max -> max
            else -> this
        }
    }

    val monthPadded: String
        get() = month.toString().padStart(2, '0')

    val dayPadded: String
        get() = day.toString().padStart(2, '0')

    val year2Digit: String
        get() = (year % 100).toString().padStart(2, '0')

    val dateKey: String
        get() = "$year$monthPadded$dayPadded"

    val isoString: String
        get() = "$year-$monthPadded-$dayPadded"

    fun toPdfUrl(): String {
        return "https://s3.amazonaws.com/pages.pressenterpriseonline.com/content/$year/$monthPadded/$dayPadded/PE-CompleteEdition-$year$monthPadded$dayPadded.pdf"
    }

    fun toPageImageUrl(page: Int): String {
        val pageStr = page.toString().padStart(4, '0')
        val usesUnsuffixedLegacyName = !this.isBefore(DEFAULT_EARLIEST_EDITION) &&
            !this.isAfter(LEGACY_UNSUFFIXED_PREVIEW_END)
        val suffix = if (usesUnsuffixedLegacyName) "" else "-300W"
        return "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/$year/$monthPadded/$dayPadded/$year-$monthPadded-$dayPadded-$pageStr$suffix.jpg"
    }

    fun formatNewspaperBanner(): String {
        val cal = toCalendar()
        val sdf = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US)
        return sdf.format(cal.time).uppercase(Locale.US)
    }

    fun formatDisplay(): String {
        val cal = toCalendar()
        val sdf = SimpleDateFormat("EEEE, MMM d, yyyy", Locale.US)
        return sdf.format(cal.time)
    }

    fun formatShortDisplay(): String {
        val cal = toCalendar()
        val sdf = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US)
        return sdf.format(cal.time)
    }

    fun formatCompactDisplay(): String {
        val cal = toCalendar()
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.US)
        return sdf.format(cal.time)
    }

    fun formatBookmarklet(): String {
        return "$monthPadded/$dayPadded/$year2Digit"
    }

    fun toCalendar(): Calendar {
        val cal = Calendar.getInstance()
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, month - 1)
        cal.set(Calendar.DAY_OF_MONTH, day)
        cal.set(Calendar.HOUR_OF_DAY, 12)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal
    }

    fun toUtcMillis(): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(year, month - 1, day, 0, 0, 0)
        return cal.timeInMillis
    }

    fun plusDays(days: Int): EditionDate {
        val cal = toCalendar()
        cal.add(Calendar.DAY_OF_MONTH, days)
        return fromCalendar(cal)
    }

    fun plusMonths(months: Int): EditionDate {
        val cal = toCalendar()
        cal.add(Calendar.MONTH, months)
        return fromCalendar(cal)
    }

    fun plusYears(years: Int): EditionDate {
        val cal = toCalendar()
        cal.add(Calendar.YEAR, years)
        return fromCalendar(cal)
    }

    companion object {
        // Confirmed first edition in the Press Enterprise S3 archive (Oct 12, 2012)
        val DEFAULT_EARLIEST_EDITION = EditionDate(year = 2012, month = 10, day = 12)

        // First 7 days of the S3 archive store page images without the "-300W" suffix
        val LEGACY_UNSUFFIXED_PREVIEW_END = EditionDate(year = 2012, month = 10, day = 18)

        // All confirmed non-publishing dark days discovered in the live archive audit (zero before 2025)
        val CONFIRMED_DARK_DAY_KEYS: Set<String> = setOf(
            "20250101", // New Year's Day 2025
            "20250420", // Easter 2025
            "20250704", // Independence Day 2025
            "20251225", // Christmas 2025
            "20260101", // New Year's Day 2026
            "20260126", // Non-publishing Monday gap
            "20260405", // Easter 2026
            "20260525", // Memorial Day 2026
            "20260704", // Independence Day 2026
            "20260907"  // Labor Day 2026
        )

        fun today(): EditionDate {
            val cal = Calendar.getInstance()
            return fromCalendar(cal)
        }

        fun easternToday(): EditionDate {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))
            return fromCalendar(cal)
        }

        /**
         * Highest plausible edition date right now across local & Press Enterprise Eastern Time.
         * Editions typically drop the evening before starting ~21:00 ET, so from 21:00 ET onward
         * we include tomorrow's Eastern date as the top release candidate.
         */
        fun latestCandidateDate(): EditionDate {
            val local = today()
            val easternCal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))
            val easternBase = fromCalendar(easternCal)
            val easternCandidate = if (easternCal.get(Calendar.HOUR_OF_DAY) >= 21) {
                easternBase.plusDays(1)
            } else {
                easternBase
            }
            return if (easternCandidate > local) easternCandidate else local
        }

        /**
         * Steps forward (+1) or backward (-1) from [from], skipping any known unavailable dark days
         * while staying strictly inside [[earliest], [latest]]. Returns null if no valid edition exists
         * in that direction.
         */
        fun stepSkippingUnavailable(
            from: EditionDate,
            delta: Int,
            earliest: EditionDate,
            latest: EditionDate,
            unavailableDateKeys: Set<String>
        ): EditionDate? {
            if (delta == 0) return from
            val step = if (delta > 0) 1 else -1
            var candidate = from.plusDays(step)
            var hops = 0
            while (!candidate.isBefore(earliest) && !candidate.isAfter(latest) && hops < 14) {
                if (candidate.dateKey !in unavailableDateKeys) {
                    return candidate
                }
                candidate = candidate.plusDays(step)
                hops++
            }
            return null
        }

        fun fromCalendar(cal: Calendar): EditionDate {
            return EditionDate(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH)
            )
        }

        fun fromUtcMillis(utcMillis: Long): EditionDate {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = utcMillis
            return EditionDate(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH)
            )
        }

        fun fromDateKey(dateKey: String): EditionDate? {
            if (dateKey.length != 8) return null
            val y = dateKey.substring(0, 4).toIntOrNull() ?: return null
            val m = dateKey.substring(4, 6).toIntOrNull() ?: return null
            val d = dateKey.substring(6, 8).toIntOrNull() ?: return null
            if (y < 1 || m !in 1..12 || d < 1) return null
            val cal = Calendar.getInstance().apply {
                isLenient = false
                set(Calendar.YEAR, y)
                set(Calendar.MONTH, m - 1)
                set(Calendar.DAY_OF_MONTH, 1)
            }
            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            if (d > maxDay) return null
            return EditionDate(y, m, d)
        }
    }
}

data class PageItem(
    val pageNumber: Int,
    val imageUrl: String
)

data class EditionInfo(
    val date: EditionDate,
    val isAvailable: Boolean,
    val pageCount: Int,
    val pdfSize: Long,
    val frontPageUrl: String,
    val hasPdf: Boolean = true,
    val errorMessage: String? = null
)

data class DashboardLog(
    val id: String = System.currentTimeMillis().toString() + "_" + (100..999).random(),
    val timeFormatted: String,
    val date: EditionDate,
    val message: String,
    val isSuccess: Boolean = true
) {
    companion object {
        fun create(date: EditionDate, message: String, isSuccess: Boolean = true): DashboardLog {
            val sdf = SimpleDateFormat("h:mm:ss a", Locale.US)
            return DashboardLog(
                timeFormatted = sdf.format(Date()),
                date = date,
                message = message,
                isSuccess = isSuccess
            )
        }
    }
}
