package com.example.data.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared thread-safe date and byte formatting helpers to avoid repeated SimpleDateFormat
 * allocations across Compose recompositions and list scrolling.
 */
object FormatUtils {
    private val bannerFormat = threadLocalDateFormat("EEEE, MMMM d, yyyy")
    private val displayFormat = threadLocalDateFormat("EEEE, MMM d, yyyy")
    private val shortDisplayFormat = threadLocalDateFormat("EEE, MMM d, yyyy")
    private val compactDisplayFormat = threadLocalDateFormat("MMM d, yyyy")
    private val monthYearFormat = threadLocalDateFormat("MMMM yyyy")
    private val timestampFormat = threadLocalDateFormat("MMM d, yyyy 'at' h:mm a")
    private val logTimeFormat = threadLocalDateFormat("h:mm:ss a")

    private fun threadLocalDateFormat(pattern: String): ThreadLocal<SimpleDateFormat> {
        return object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat {
                return SimpleDateFormat(pattern, Locale.US)
            }
        }
    }

    fun formatBanner(date: Date): String = bannerFormat.get()!!.format(date).uppercase(Locale.US)
    fun formatDisplay(date: Date): String = displayFormat.get()!!.format(date)
    fun formatShortDisplay(date: Date): String = shortDisplayFormat.get()!!.format(date)
    fun formatCompactDisplay(date: Date): String = compactDisplayFormat.get()!!.format(date)
    fun formatMonthYear(date: Date): String = monthYearFormat.get()!!.format(date)
    fun formatTimestamp(millis: Long): String = timestampFormat.get()!!.format(Date(millis))
    fun formatLogTime(date: Date): String = logTimeFormat.get()!!.format(date)

    fun formatBytesReadable(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
