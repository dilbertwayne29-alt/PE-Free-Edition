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
        return "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/$year/$monthPadded/$dayPadded/$year-$monthPadded-$dayPadded-$pageStr-300W.jpg"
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
        // Fallback start of the Press Enterprise digital archive (late November 2012)
        // refined dynamically against the archive and persisted locally.
        val DEFAULT_EARLIEST_EDITION = EditionDate(year = 2012, month = 11, day = 20)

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
         */
        fun latestCandidateDate(): EditionDate {
            val local = today()
            val eastern = easternToday()
            return if (eastern > local) eastern else local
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
            if (m !in 1..12 || d !in 1..31) return null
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
