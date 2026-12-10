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
) {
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
        cal.set(year, month - 1, day, 12, 0, 0)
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
        fun today(): EditionDate {
            val cal = Calendar.getInstance()
            return fromCalendar(cal)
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
    val pages: List<PageItem>,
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

enum class ViewMode {
    FAST_PREVIEW,  // High-efficiency fast front-page & thumbnail strip (300W images, ~80KB)
    HIGH_DEF_PDF   // Crisp native PdfRenderer high-definition page reader (rendered vector sharpness)
}
