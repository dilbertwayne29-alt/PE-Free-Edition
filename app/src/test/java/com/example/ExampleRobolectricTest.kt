package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DashboardLog
import com.example.data.model.EditionDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun testAppNameString() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("PE Dash", appName)
    }

    @Test
    fun testEditionDateUrls() {
        val date = EditionDate(year = 2026, month = 11, day = 10)

        // Verify PDF URL matches AWS S3 specification
        val expectedPdfUrl = "https://s3.amazonaws.com/pages.pressenterpriseonline.com/content/2026/11/10/PE-CompleteEdition-20261110.pdf"
        assertEquals(expectedPdfUrl, date.toPdfUrl())

        // Verify Front Page image URL matches AWS S3 300W specification
        val expectedFrontPageUrl = "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2026/11/10/2026-11-10-0001-300W.jpg"
        assertEquals(expectedFrontPageUrl, date.toPageImageUrl(1))

        // Verify Page 15 image URL
        val expectedPage15Url = "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2026/11/10/2026-11-10-0015-300W.jpg"
        assertEquals(expectedPage15Url, date.toPageImageUrl(15))
    }

    @Test
    fun testDateWalkOperations() {
        val start = EditionDate(year = 2026, month = 11, day = 10)

        // Walk day
        val nextDay = start.plusDays(1)
        assertEquals(11, nextDay.day)
        assertEquals(11, nextDay.month)
        assertEquals(2026, nextDay.year)

        val prevDay = start.plusDays(-1)
        assertEquals(9, prevDay.day)

        // Month boundary walk
        val monthEnd = EditionDate(year = 2026, month = 10, day = 31)
        val nextAfterEnd = monthEnd.plusDays(1)
        assertEquals(1, nextAfterEnd.day)
        assertEquals(11, nextAfterEnd.month)

        // Walk month
        val nextMonth = start.plusMonths(1)
        assertEquals(12, nextMonth.month)

        // Walk year
        val nextYear = start.plusYears(1)
        assertEquals(2027, nextYear.year)
    }

    @Test
    fun testBookmarkletLogFormatting() {
        val date = EditionDate(year = 2026, month = 11, day = 10)
        assertEquals("11/10/26", date.formatBookmarklet())

        val log = DashboardLog.create(date, "Edition loaded (20 pages)", isSuccess = true)
        assertNotNull(log.timeFormatted)
        assertTrue(log.isSuccess)
        assertEquals(date, log.date)
    }
}
