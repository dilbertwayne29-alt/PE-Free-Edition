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

    @Test
    fun testLegacyUnsuffixedPreviewUrlsAndDarkDaySkipping() {
        assertEquals(EditionDate(2012, 10, 12), EditionDate.DEFAULT_EARLIEST_EDITION)

        // Oct 12..18, 2012 use unsuffixed page JPGs (300x550)
        assertEquals(
            "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2012/10/12/2012-10-12-0001.jpg",
            EditionDate(2012, 10, 12).toPageImageUrl(1)
        )
        assertEquals(
            "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2012/10/18/2012-10-18-0001.jpg",
            EditionDate(2012, 10, 18).toPageImageUrl(1)
        )

        // Oct 19, 2012 onward (including 2012-10-24) strictly use -300W.jpg
        assertEquals(
            "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2012/10/19/2012-10-19-0001-300W.jpg",
            EditionDate(2012, 10, 19).toPageImageUrl(1)
        )
        assertEquals(
            "https://s3.us-east-1.amazonaws.com/pages.pressenterpriseonline.com/content/2012/10/24/2012-10-24-0001-300W.jpg",
            EditionDate(2012, 10, 24).toPageImageUrl(1)
        )

        // Stepping across confirmed dark day (July 4, 2026) skips cleanly to July 3 / July 5
        val earliest = EditionDate.DEFAULT_EARLIEST_EDITION
        val latest = EditionDate(2026, 12, 18)
        assertEquals(
            EditionDate(2026, 7, 3),
            EditionDate.stepSkippingUnavailable(
                from = EditionDate(2026, 7, 5),
                delta = -1,
                earliest = earliest,
                latest = latest,
                unavailableDateKeys = EditionDate.CONFIRMED_DARK_DAY_KEYS
            )
        )
        assertEquals(
            EditionDate(2026, 7, 5),
            EditionDate.stepSkippingUnavailable(
                from = EditionDate(2026, 7, 3),
                delta = 1,
                earliest = earliest,
                latest = latest,
                unavailableDateKeys = EditionDate.CONFIRMED_DARK_DAY_KEYS
            )
        )
        assertEquals(
            null,
            EditionDate.stepSkippingUnavailable(
                from = earliest,
                delta = -1,
                earliest = earliest,
                latest = latest,
                unavailableDateKeys = EditionDate.CONFIRMED_DARK_DAY_KEYS
            )
        )
    }

    @Test
    fun testUserSettingsAndPdfFileNameParsing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.data.prefs.AppPreferences(context)

        val initial = prefs.loadSettings()
        assertEquals(com.example.data.prefs.AppThemeMode.LIGHT, initial.themeMode)
        assertEquals(
            com.example.data.prefs.UserSettings.DEFAULT_DOWNLOAD_FOLDER_LABEL,
            initial.downloadFolderDisplayName
        )
        assertTrue(initial.wifiOnlyDownloads)
        assertTrue(!initial.rememberLastPagePerEdition)

        val dark = prefs.setThemeMode(com.example.data.prefs.AppThemeMode.DARK)
        assertEquals(com.example.data.prefs.AppThemeMode.DARK, dark.themeMode)

        val wifiOff = prefs.setWifiOnlyDownloads(false)
        assertTrue(!wifiOff.wifiOnlyDownloads)
        assertTrue(!prefs.loadSettings().wifiOnlyDownloads)

        val rememberOn = prefs.setRememberLastPagePerEdition(true)
        assertTrue(rememberOn.rememberLastPagePerEdition)
        assertTrue(prefs.loadSettings().rememberLastPagePerEdition)

        assertEquals(1, prefs.getSavedPageForEdition("20261218"))
        prefs.savePageForEdition("20261218", 9)
        prefs.savePageForEdition("20261217", 4)
        assertEquals(9, prefs.getSavedPageForEdition("20261218"))
        assertEquals(4, prefs.getSavedPageForEdition("20261217"))
        prefs.savePageForEdition("20261218", 0)
        assertEquals(1, prefs.getSavedPageForEdition("20261218"))

        assertEquals(
            "Download / Newspapers",
            com.example.data.prefs.AppPreferences.formatDocumentIdForDisplay("primary:Download/Newspapers")
        )

        val storage = com.example.data.storage.PdfStorageManager(context)
        assertEquals("20261218", storage.parseDateKeyFromFileName("PE-20261218.pdf"))
        assertEquals(null, storage.parseDateKeyFromFileName("notes.pdf"))
        assertEquals(null, storage.parseDateKeyFromFileName("PE-202612.pdf"))
    }

    @Test
    fun testFloppyHotDogPhysicsMustardSquirtAndWipe() {
        val sim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 1080f,
            screenHeight = 2200f,
            density = 3f
        )

        // Starts near the top of the page, floppy (rigidity == 0), with rigid base (row 8) pointed up
        // and the squirting front tip (row 0) visibly drooped/curved below it.
        val tipCenterIdx = 2
        val baseRow7Idx = 7 * sim.meshCols + 2
        val baseCenterIdx = (sim.meshRows - 1) * sim.meshCols + 2
        assertEquals(0f, sim.rigidity, 0.001f)
        assertTrue(sim.posY[baseCenterIdx] < sim.posY[tipCenterIdx])
        assertTrue(sim.posY[baseCenterIdx] < 650f)
        assertTrue(kotlin.math.abs(sim.posX[tipCenterIdx] - sim.posX[baseCenterIdx]) > 140f)

        // Pushing the rigid base toward the top border allows the non-squirting base (row 8) slightly
        // off-screen while keeping the floppy squirting tip & main body inside the screen wall
        val grabTop = androidx.compose.ui.geometry.Offset(sim.posX[baseRow7Idx], sim.posY[baseRow7Idx])
        assertTrue(sim.hitTestHotDog(grabTop))
        assertEquals(0, sim.mustardGlobs.size)
        sim.beginDrag(grabTop)
        for (k in 1..10) {
            sim.updateDrag(androidx.compose.ui.geometry.Offset(grabTop.x, 40f), 500L + k * 16L)
            sim.step(0.016f)
        }
        sim.endDrag(700L)
        val tipYAtTop = sim.posY[tipCenterIdx]
        val baseEndYAtTop = sim.posY[baseCenterIdx]
        assertTrue(tipYAtTop > 0f)
        assertTrue(baseEndYAtTop < 0f)

        // When floppy and swept horizontally around the base, gravity makes the front two-thirds
        // droop substantially downward below the base pivot
        val droopSim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 2200f,
            screenHeight = 2200f,
            density = 3f
        )
        val pivotX = droopSim.posX[baseRow7Idx]
        val pivotY = droopSim.posY[baseRow7Idx]
        val midFrontIdx = 3 * droopSim.meshCols + 2
        val midStart = androidx.compose.ui.geometry.Offset(droopSim.posX[midFrontIdx], droopSim.posY[midFrontIdx])
        val arm = kotlin.math.hypot(midStart.x - pivotX, midStart.y - pivotY)
        droopSim.beginDrag(midStart)
        for (k in 1..20) {
            val angle = (kotlin.math.PI * 0.5) * (k.toDouble() / 20.0)
            val tx = pivotX + (kotlin.math.sin(angle) * arm).toFloat()
            val ty = pivotY + (kotlin.math.cos(angle) * arm).toFloat()
            droopSim.updateDrag(androidx.compose.ui.geometry.Offset(tx, ty), 1000L + k * 16L)
            droopSim.step(0.016f)
        }
        repeat(20) { droopSim.step(0.016f) }
        assertTrue(droopSim.posY[tipCenterIdx] > droopSim.posY[midFrontIdx] + 90f)
        droopSim.endDrag(1700L)

        // Pull down into open center space; initial movement builds rigidity gradually,
        // but must NOT squirt while still floppy
        val center = androidx.compose.ui.geometry.Offset(sim.posX[22], sim.posY[22])
        sim.beginDrag(center)
        sim.updateDrag(androidx.compose.ui.geometry.Offset(540f, 1100f), 1000L)
        sim.step(0.016f)
        sim.updateDrag(androidx.compose.ui.geometry.Offset(540f, 880f), 1100L)
        sim.step(0.016f)
        sim.updateDrag(androidx.compose.ui.geometry.Offset(540f, 1120f), 1200L)
        sim.step(0.016f)
        sim.endDrag(1300L)
        assertTrue(sim.rigidity > 0f && sim.rigidity < 0.99f)
        assertTrue(!sim.isSquirtPulsing)
        assertEquals(0, sim.mustardGlobs.size)

        // Held grip stays rigid while sustained up-and-down shaking builds full rigidity and triggers squirt
        val center2 = androidx.compose.ui.geometry.Offset(sim.posX[22], sim.posY[22])
        val row4SpanBefore = kotlin.math.hypot(sim.posX[24] - sim.posX[20], sim.posY[24] - sim.posY[20])
        sim.beginDrag(center2)
        sim.updateDrag(androidx.compose.ui.geometry.Offset(center2.x, center2.y - 260f), 3000L)
        sim.step(0.016f)
        val row4SpanDuringDrag = kotlin.math.hypot(sim.posX[24] - sim.posX[20], sim.posY[24] - sim.posY[20])
        assertEquals(row4SpanBefore, row4SpanDuringDrag, 0.5f)

        var shakeTime = 3080L
        var shakeStep = 0
        while (!sim.isSquirtPulsing && shakeStep < 40) {
            val offsetY = if (shakeStep % 2 == 0) 260f else -260f
            sim.updateDrag(androidx.compose.ui.geometry.Offset(center2.x, center2.y + offsetY), shakeTime)
            sim.step(0.016f)
            shakeTime += 80L
            shakeStep += 1
        }
        sim.endDrag(shakeTime + 40L)
        assertTrue(sim.rigidity >= 0.99f)
        assertTrue(sim.isSquirtPulsing)

        // Early in beat 1 (~0.036s, after 0.016s loop step + 0.02s): bulge starts ~1/3 up (row 5) inside steady bun
        sim.step(0.02f)
        val row5OuterIdx = 5 * sim.meshCols + 4
        val row5BulgeDelta = kotlin.math.hypot(
            sim.dogMeshVerts[row5OuterIdx * 2] - sim.meshVerts[row5OuterIdx * 2],
            sim.dogMeshVerts[row5OuterIdx * 2 + 1] - sim.meshVerts[row5OuterIdx * 2 + 1]
        )
        assertTrue(row5BulgeDelta > 2f)

        // Advance physics frames across all 3 traveling pulses (0.64s total)
        repeat(35) {
            sim.step(0.02f)
        }
        assertTrue(!sim.isSquirtPulsing)
        assertEquals(sim.meshVerts[4], sim.dogMeshVerts[4], 0.01f)
        assertEquals(sim.meshVerts[5], sim.dogMeshVerts[5], 0.01f)

        // Mesh vertices stay finite and spine does not fold back over itself
        for (i in 0 until sim.vertexCount) {
            assertTrue(!sim.posX[i].isNaN() && !sim.posY[i].isNaN())
        }
        for (r in 1 until sim.meshRows - 1) {
            val c = sim.meshCols / 2
            val iPrev = (r - 1) * sim.meshCols + c
            val iCurr = r * sim.meshCols + c
            val iNext = (r + 1) * sim.meshCols + c
            val v1x = sim.posX[iCurr] - sim.posX[iPrev]
            val v1y = sim.posY[iCurr] - sim.posY[iPrev]
            val v2x = sim.posX[iNext] - sim.posX[iCurr]
            val v2y = sim.posY[iNext] - sim.posY[iCurr]
            assertTrue((v1x * v2x + v1y * v2y) > 0f)
        }

        // Emitted 3 distinct weakening splat puddles (strong -> medium -> weak) with round droplets
        assertEquals(3, sim.mustardGlobs.size)
        assertTrue(sim.mustardGlobs[0].baseRadius > sim.mustardGlobs[1].baseRadius)
        assertTrue(sim.mustardGlobs[1].baseRadius > sim.mustardGlobs[2].baseRadius)
        assertTrue(sim.mustardGlobs.all { it.droplets.isNotEmpty() })
        // Downward-pointing squirt creates a stretched multi-point stain
        assertTrue(sim.mustardGlobs[0].spinePoints.size >= 3)

        // Swiping across each puddle wipes it away cleanly
        val snapshot = sim.mustardGlobs.toList()
        for (glob in snapshot) {
            repeat(4) {
                sim.wipeMustardAlong(
                    androidx.compose.ui.geometry.Offset(glob.x - 120f, glob.y),
                    androidx.compose.ui.geometry.Offset(glob.x + 120f, glob.y)
                )
            }
        }
        assertEquals(0, sim.mustardGlobs.size)

        // Repeated purely horizontal moves still eventually trigger a squirt after cooldown once rigid
        var t = 13000L
        repeat(8) { stepIdx ->
            val c = androidx.compose.ui.geometry.Offset(sim.posX[22], sim.posY[22])
            sim.beginDrag(c)
            val dx = if (stepIdx % 2 == 0) 420f else -420f
            sim.updateDrag(androidx.compose.ui.geometry.Offset(c.x + dx, c.y), t)
            sim.step(0.016f)
            sim.endDrag(t + 200L)
            t += 600L
        }
        repeat(12) { sim.step(0.02f) }
        assertTrue(sim.mustardGlobs.isNotEmpty())
    }

    @Test
    fun testHotDogBaseGripLocksOrientationWhileTipGripPivotsAroundBase() {
        // 1. Grabbing at the base locks base orientation rigidly while the tip flops laterally
        val baseSim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 1080f,
            screenHeight = 2200f,
            density = 3f
        )
        val centerCol = baseSim.meshCols / 2
        val baseRow6Idx = 6 * baseSim.meshCols + centerCol
        val baseRow7Idx = 7 * baseSim.meshCols + centerCol
        val baseRow8Idx = 8 * baseSim.meshCols + centerCol
        val tipIdx = centerCol

        val initBaseDx = baseSim.posX[baseRow6Idx] - baseSim.posX[baseRow8Idx]
        val initBaseDy = baseSim.posY[baseRow6Idx] - baseSim.posY[baseRow8Idx]
        val initBaseLen = kotlin.math.hypot(initBaseDx, initBaseDy)
        val initBaseUx = initBaseDx / initBaseLen
        val initBaseUy = initBaseDy / initBaseLen

        val baseGrab = androidx.compose.ui.geometry.Offset(baseSim.posX[baseRow7Idx], baseSim.posY[baseRow7Idx])
        baseSim.beginDrag(baseGrab)
        for (k in 1..15) {
            baseSim.updateDrag(
                androidx.compose.ui.geometry.Offset(baseGrab.x + k * 22f, baseGrab.y + 40f),
                1000L + k * 16L
            )
            baseSim.step(0.016f)
        }
        val afterBaseDx = baseSim.posX[baseRow6Idx] - baseSim.posX[baseRow8Idx]
        val afterBaseDy = baseSim.posY[baseRow6Idx] - baseSim.posY[baseRow8Idx]
        val afterBaseLen = kotlin.math.hypot(afterBaseDx, afterBaseDy)
        val baseOrientDot = (initBaseUx * (afterBaseDx / afterBaseLen)) + (initBaseUy * (afterBaseDy / afterBaseLen))
        // Base orientation stays strictly locked
        assertTrue(baseOrientDot > 0.995f)
        // Meanwhile the unheld tip trails/flops behind the moving base
        assertTrue(kotlin.math.abs(baseSim.posX[tipIdx] - baseSim.posX[baseRow7Idx]) > 45f)
        baseSim.endDrag(1400L)

        // 2. Grabbing at the spurting tip easily rotates orientation around the anchored base
        val tipSim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 2200f,
            screenHeight = 2200f,
            density = 3f
        )
        val pivotStartX = tipSim.posX[baseRow7Idx]
        val pivotStartY = tipSim.posY[baseRow7Idx]
        val tipStart = androidx.compose.ui.geometry.Offset(tipSim.posX[tipIdx], tipSim.posY[tipIdx])
        val armLen = kotlin.math.hypot(tipStart.x - pivotStartX, tipStart.y - pivotStartY)

        tipSim.beginDrag(tipStart)
        // Sweep the tip in a 90-degree arc from straight down -> pointing to the right around the base
        val steps = 30
        for (k in 1..steps) {
            val angle = (kotlin.math.PI * 0.5) * (k.toDouble() / steps.toDouble())
            val targetX = pivotStartX + (kotlin.math.sin(angle) * armLen).toFloat()
            val targetY = pivotStartY + (kotlin.math.cos(angle) * armLen).toFloat()
            tipSim.updateDrag(androidx.compose.ui.geometry.Offset(targetX, targetY), 2000L + k * 16L)
            tipSim.step(0.016f)
        }
        tipSim.endDrag(2600L)

        // Both overall spine and base rotated strongly rightward around the base pivot
        val finalSpineDx = tipSim.posX[tipIdx] - tipSim.posX[baseRow8Idx]
        val finalSpineDy = tipSim.posY[tipIdx] - tipSim.posY[baseRow8Idx]
        val finalSpineLen = kotlin.math.hypot(finalSpineDx, finalSpineDy)
        val finalSpineUx = finalSpineDx / finalSpineLen
        assertTrue(finalSpineUx > 0.72f)

        val finalBaseDx = tipSim.posX[baseRow6Idx] - tipSim.posX[baseRow8Idx]
        val finalBaseDy = tipSim.posY[baseRow6Idx] - tipSim.posY[baseRow8Idx]
        val finalBaseLen = kotlin.math.hypot(finalBaseDx, finalBaseDy)
        val finalBaseUx = finalBaseDx / finalBaseLen
        assertTrue(finalBaseUx > 0.60f)

        // Base pivot stayed close to its original spot compared to how far the tip swept
        val pivotDrift = kotlin.math.hypot(tipSim.posX[baseRow7Idx] - pivotStartX, tipSim.posY[baseRow7Idx] - pivotStartY)
        assertTrue(
            "pivotDrift=$pivotDrift armLen=$armLen start=($pivotStartX,$pivotStartY) end=(${tipSim.posX[baseRow7Idx]},${tipSim.posY[baseRow7Idx]}) tip=(${tipSim.posX[tipIdx]},${tipSim.posY[tipIdx]})",
            pivotDrift < armLen * 0.45f
        )
    }

    @Test
    fun testFloppyHotDogNeverWrapsAroundItselfDuringViolentShaking() {
        val sim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 2200f,
            screenHeight = 2200f,
            density = 3f
        )
        val centerCol = sim.meshCols / 2
        val baseRow6Idx = 6 * sim.meshCols + centerCol
        val baseRow8Idx = 8 * sim.meshCols + centerCol
        val tipRow0Idx = centerCol
        val tipRow1Idx = 1 * sim.meshCols + centerCol

        // Grab near the middle and violently whip left/right/up/down/circles right after spawning
        val grabStart = androidx.compose.ui.geometry.Offset(
            sim.posX[4 * sim.meshCols + centerCol],
            sim.posY[4 * sim.meshCols + centerCol]
        )
        sim.beginDrag(grabStart)
        var t = 1000L
        for (k in 1..60) {
            val angle = k * 0.55
            val tx = 1100f + (kotlin.math.sin(angle) * 420.0).toFloat()
            val ty = 1100f + (kotlin.math.cos(angle * 1.7) * 420.0).toFloat()
            sim.updateDrag(androidx.compose.ui.geometry.Offset(tx, ty), t)
            sim.step(0.016f)
            t += 16L

            // Check no joint ever bends into a kink/fold
            for (r in 1 until sim.meshRows - 1) {
                val iPrev = (r + 1) * sim.meshCols + centerCol
                val iCurr = r * sim.meshCols + centerCol
                val iNext = (r - 1) * sim.meshCols + centerCol
                val v1x = sim.posX[iCurr] - sim.posX[iPrev]
                val v1y = sim.posY[iCurr] - sim.posY[iPrev]
                val v2x = sim.posX[iNext] - sim.posX[iCurr]
                val v2y = sim.posY[iNext] - sim.posY[iCurr]
                val l1 = kotlin.math.hypot(v1x, v1y).coerceAtLeast(0.001f)
                val l2 = kotlin.math.hypot(v2x, v2y).coerceAtLeast(0.001f)
                val dot = (v1x * v2x + v1y * v2y) / (l1 * l2)
                assertTrue("Joint $r folded excessively (dot=$dot) on frame $k", dot > 0.78f)
            }

            // Check cumulative bend from base to tip stays well under 117 degrees (cannot wrap/coil)
            val bdx = sim.posX[baseRow6Idx] - sim.posX[baseRow8Idx]
            val bdy = sim.posY[baseRow6Idx] - sim.posY[baseRow8Idx]
            val bl = kotlin.math.hypot(bdx, bdy).coerceAtLeast(0.001f)
            val tdx = sim.posX[tipRow0Idx] - sim.posX[tipRow1Idx]
            val tdy = sim.posY[tipRow0Idx] - sim.posY[tipRow1Idx]
            val tl = kotlin.math.hypot(tdx, tdy).coerceAtLeast(0.001f)
            val totalDot = ((bdx / bl) * (tdx / tl)) + ((bdy / bl) * (tdy / tl))
            assertTrue("Spine wrapped too far (totalDot=$totalDot) on frame $k", totalDot > -0.45f)
        }
        sim.endDrag(t + 20L)
    }

    @Test
    fun testBaseStaysAnchoredUnderGravityAndRigidShaftCurlsUpWithFloppyHinge() {
        val sim = com.example.ui.easteregg.FloppyHotDogSimulation(
            screenWidth = 2200f,
            screenHeight = 2200f,
            density = 3f
        )
        val centerCol = sim.meshCols / 2
        val baseRow6 = 6 * sim.meshCols + centerCol
        val baseRow7 = 7 * sim.meshCols + centerCol
        val baseRow8 = 8 * sim.meshCols + centerCol
        val tipRow0 = centerCol
        val shaftRow4 = 4 * sim.meshCols + centerCol

        // 1. Gravity must never pull the base when resting (only the floppy front swings/hangs)
        val startBaseY6 = sim.posY[baseRow6]
        val startBaseY7 = sim.posY[baseRow7]
        val startBaseY8 = sim.posY[baseRow8]
        repeat(45) { sim.step(0.016f) }
        assertEquals(startBaseY6, sim.posY[baseRow6], 0.05f)
        assertEquals(startBaseY7, sim.posY[baseRow7], 0.05f)
        assertEquals(startBaseY8, sim.posY[baseRow8], 0.05f)

        // 2. Work up to full rigidity, sweep horizontally to the right around the base,
        // and confirm the upper shaft out of the bun holds a firm slight upward curl!
        var t = 1000L
        val grab = androidx.compose.ui.geometry.Offset(sim.posX[tipRow0], sim.posY[tipRow0])
        val pivotX = sim.posX[baseRow7]
        val pivotY = sim.posY[baseRow7]
        val arm = kotlin.math.hypot(grab.x - pivotX, grab.y - pivotY)
        sim.beginDrag(grab)
        var stepIdx = 0
        while (sim.rigidity < 0.99f && stepIdx < 60) {
            val dy = if (stepIdx % 2 == 0) 260f else -260f
            sim.updateDrag(androidx.compose.ui.geometry.Offset(grab.x, grab.y + dy), t)
            sim.step(0.016f)
            t += 60L
            stepIdx++
        }
        assertTrue(sim.rigidity >= 0.99f)

        // Sweep to horizontal pointing right
        for (k in 1..30) {
            val angle = (kotlin.math.PI * 0.5) * (k.toDouble() / 30.0)
            val tx = pivotX + (kotlin.math.sin(angle) * arm).toFloat()
            val ty = pivotY + (kotlin.math.cos(angle) * arm).toFloat()
            sim.updateDrag(androidx.compose.ui.geometry.Offset(tx, ty), t)
            sim.step(0.016f)
            t += 16L
        }
        sim.endDrag(t + 20L)
        repeat(25) { sim.step(0.016f) }

        // Tip out of the bun curls upward relative to the mid-shaft (smaller Y = higher on screen)
        assertTrue(
            "Expected upward curl on rigid shaft: tipY=${sim.posY[tipRow0]} shaft4Y=${sim.posY[shaftRow4]}",
            sim.posY[tipRow0] < sim.posY[shaftRow4] - 20f
        )
    }

    @Test
    fun testNewspaperViewModelInitializesWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val viewModel = com.example.ui.viewmodel.NewspaperViewModel(app)
        assertNotNull(viewModel.uiState.value)
        assertNotNull(viewModel.ocrIndexStatus.value)
        assertNotNull(viewModel.updateCheckState.value)
        val ocrState = viewModel.ocrModelState.value
        assertNotNull(ocrState)
        assertTrue(ocrState !is com.example.data.search.OcrModelState.Downloading)
        assertTrue(!viewModel.ocrIndexStatus.value.isIndexing)
    }
}
