package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DashboardLog
import com.example.data.model.EditionDate
import com.example.ui.components.computePageWindowStart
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
        assertEquals("PE Desk", appName)
    }

    @Test
    fun testNewspaperBannerFormat() {
        val date = EditionDate(year = 2021, month = 1, day = 20)
        assertEquals("WEDNESDAY, JANUARY 20, 2021", date.formatNewspaperBanner())
    }

    @Test
    fun testSlidingPageWindowLogic() {
        val total = 15
        // Pages 1..5 stay on window 1..10 while highlight moves 1 -> 5
        assertEquals(1, computePageWindowStart(1, total, 10))
        assertEquals(1, computePageWindowStart(3, total, 10))
        assertEquals(1, computePageWindowStart(5, total, 10))

        // Pages 6..10 slide window left while highlight stays anchored under slot 5
        assertEquals(2, computePageWindowStart(6, total, 10))
        assertEquals(3, computePageWindowStart(7, total, 10))
        assertEquals(6, computePageWindowStart(10, total, 10))

        // Pages 11..15 stay on window 6..15 while highlight moves toward 15
        assertEquals(6, computePageWindowStart(11, total, 10))
        assertEquals(6, computePageWindowStart(15, total, 10))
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

    @Test
    fun testDatePickerArchiveBoundsAndUtcRoundTrip() {
        val earliest = EditionDate(2012, 11, 20)
        val latest = EditionDate(2026, 12, 16)

        // Pre-archive dates in early November 2012 are rejected
        assertTrue(!com.example.ui.components.isEditionDateSelectable(EditionDate(2012, 11, 19), earliest, latest))
        assertTrue(!com.example.ui.components.isEditionDateSelectable(EditionDate(2011, 5, 1), earliest, latest))

        // Earliest, mid-range, and latest available dates are selectable
        assertTrue(com.example.ui.components.isEditionDateSelectable(earliest, earliest, latest))
        assertTrue(com.example.ui.components.isEditionDateSelectable(EditionDate(2021, 1, 20), earliest, latest))
        assertTrue(com.example.ui.components.isEditionDateSelectable(latest, earliest, latest))

        // Unreleased today (e.g. 1 AM) or future dates after latestAvailableDate are rejected
        assertTrue(!com.example.ui.components.isEditionDateSelectable(EditionDate(2026, 12, 17), earliest, latest))

        // UTC midnight round-trip matches DatePicker expectations
        val roundTrip = EditionDate.fromUtcMillis(latest.toUtcMillis())
        assertEquals(latest, roundTrip)
        assertEquals(earliest, EditionDate.fromDateKey("20121120"))

        // Month picker bounds: 2012 only allows Nov-Dec; latest year blocks future months
        assertTrue(!com.example.ui.components.isEditionMonthSelectable(2012, 10, earliest, latest))
        assertTrue(com.example.ui.components.isEditionMonthSelectable(2012, 11, earliest, latest))
        assertTrue(com.example.ui.components.isEditionMonthSelectable(2012, 12, earliest, latest))
        assertTrue(com.example.ui.components.isEditionMonthSelectable(2021, 6, earliest, latest))
        val midYearLatest = EditionDate(2026, 3, 15)
        assertTrue(com.example.ui.components.isEditionMonthSelectable(2026, 3, earliest, midYearLatest))
        assertTrue(!com.example.ui.components.isEditionMonthSelectable(2026, 4, earliest, midYearLatest))

        // Unavailable individual dates inside the archive (e.g. non-publishing holidays) are rejected
        val holiday = EditionDate(2025, 12, 25)
        assertTrue(
            !com.example.ui.components.isEditionDateSelectable(
                candidate = holiday,
                earliestAvailableDate = earliest,
                latestAvailableDate = latest,
                unavailableDateKeys = setOf(holiday.dateKey)
            )
        )
    }

    @Test
    fun testScrollablePageStripBehavior() {
        val total = 20

        // 1. Selected page scrolled completely out of view (on page 5, strip at 11..20 -> scrollIndex = 10f):
        // flipping 5 -> 6 pops cleanly back to anchored window (2..11 -> scrollIndex = 1f)
        assertEquals(
            1f,
            com.example.ui.components.computeNextPageStripScrollIndex(
                currentScrollIndex = 10f,
                oldPage = 5,
                newPage = 6,
                totalPages = total
            ),
            0.001f
        )

        // 2. Scrolled so current page is still in view before anchor (page 5 at slot 2 of 3..12 -> scroll = 2f):
        // flipping 5 -> 6 and 6 -> 7 keeps strip completely stationary; 7 -> 8 crosses anchor and scrolls underneath
        assertEquals(
            2f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 5, 6, total),
            0.001f
        )
        assertEquals(
            2f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 6, 7, total),
            0.001f
        )
        assertEquals(
            3f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 7, 8, total),
            0.001f
        )

        // 3. Scrolled so current page is in view past anchor (page 10 at slot 7 of 3..12 -> scroll = 2f):
        // flipping 10 -> 11 -> 12 stays stationary; 12 -> 13 goes off-screen and repositions cleanly
        assertEquals(
            2f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 10, 11, total),
            0.001f
        )
        assertEquals(
            2f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 11, 12, total),
            0.001f
        )
        assertEquals(
            8f,
            com.example.ui.components.computeNextPageStripScrollIndex(2f, 12, 13, total),
            0.001f
        )

        // 4. Tapping an already-visible page number directly never shifts the strip
        assertEquals(
            10f,
            com.example.ui.components.computeNextPageStripScrollIndex(10f, 5, 17, total),
            0.001f
        )
    }
}
