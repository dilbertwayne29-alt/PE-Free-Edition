package com.example.data.repository

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.example.PEDashApplication
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.prefs.AppPreferences
import com.example.data.prefs.UserSettings
import com.example.data.storage.PdfPageRenderCache
import com.example.data.storage.PdfStorageManager
import com.example.data.storage.StorageStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

data class MonthAvailabilityResult(
    val unavailableDateKeys: Set<String>,
    val availableDateKeys: Set<String>
)

data class CachedEditionResult(
    val pdfFile: File,
    val pageCount: Int
)

private data class HeadCheckOutcome(
    val exists: Boolean,
    val contentLength: Long,
    val definitive: Boolean
)

class NewspaperRepository(private val context: Context) {

    private val okHttpClient: OkHttpClient =
        (context.applicationContext as? PEDashApplication)?.okHttpClient ?: OkHttpClient()

    private val prefs = context.getSharedPreferences("pe_desk_archive_prefs", Context.MODE_PRIVATE)
    private val userPreferences = AppPreferences(context)
    private val pdfStorageManager = PdfStorageManager(context)

    private val pdfCacheDir = pdfStorageManager.localWorkingDir

    private val editionInfoCache = ConcurrentHashMap<String, EditionInfo>()
    private val monthUnavailableCache = ConcurrentHashMap<String, Set<String>>()

    fun loadUserSettings(): UserSettings = userPreferences.loadSettings()

    fun getStorageStats(): StorageStats = pdfStorageManager.computeStorageStats(userPreferences.loadSettings())

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun clearTemporaryCache(activeDownloadDateKeys: Set<String> = emptySet()): StorageStats = withContext(Dispatchers.IO) {
        PdfPageRenderCache.clear()
        val protectedNames = activeDownloadDateKeys.map { "PE-$it.tmp" }.toSet()
        pdfStorageManager.clearLocalWorkingCache(protectedFileNames = protectedNames)
        try {
            val imageLoader = Coil.imageLoader(context)
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        } catch (_: Exception) {
        }
        pdfStorageManager.computeStorageStats(userPreferences.loadSettings())
    }

    fun getCachedEditionInfo(date: EditionDate): EditionInfo? {
        return editionInfoCache[date.dateKey]
    }

    fun getSavedEarliestDate(): EditionDate {
        val savedKey = prefs.getString(PREF_EARLIEST_DATE_KEY, null)
        return savedKey?.let { EditionDate.fromDateKey(it) } ?: EditionDate.DEFAULT_EARLIEST_EDITION
    }

    /**
     * Checks S3 live for the newest released edition (starting from the latest plausible calendar date
     * across local & Eastern Time and stepping backward up to 7 days if today's paper has not yet dropped).
     */
    suspend fun discoverLatestAvailableEdition(): EditionDate = withContext(Dispatchers.IO) {
        val candidateStart = EditionDate.latestCandidateDate()
        for (offset in 0..7) {
            val date = candidateStart.plusDays(-offset)
            val info = checkEdition(date, forceRefresh = offset <= 1)
            if (info.isAvailable) {
                return@withContext date
            }
        }
        candidateStart.plusDays(-1)
    }

    /**
     * Lightweight single-check probe used by the dynamic release watcher (e.g. at 1-4 AM)
     * to detect as soon as a newer edition appears on S3 without hammering the server.
     */
    suspend fun checkForNewerEditionSince(currentLatest: EditionDate): EditionDate? = withContext(Dispatchers.IO) {
        val ceiling = EditionDate.latestCandidateDate()
        if (!ceiling.isAfter(currentLatest)) return@withContext null

        var probe = ceiling
        while (probe.isAfter(currentLatest)) {
            val info = checkEdition(probe, forceRefresh = true)
            if (info.isAvailable) {
                return@withContext probe
            }
            probe = probe.plusDays(-1)
        }
        null
    }

    private suspend fun checkDateHasEdition(date: EditionDate): Pair<Boolean, Boolean> {
        val front = checkUrlHead(date.toPageImageUrl(1))
        if (front.exists) return true to true
        if (!front.definitive) return false to false
        val pdf = checkUrlHead(date.toPdfUrl())
        return pdf.exists to pdf.definitive
    }

    private fun daysInCalendarMonth(year: Int, month: Int): Int {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    private fun previousYearMonth(year: Int, month: Int): Pair<Int, Int> {
        return if (month == 1) (year - 1) to 12 else year to (month - 1)
    }

    private fun nextYearMonth(year: Int, month: Int): Pair<Int, Int> {
        return if (month == 12) (year + 1) to 1 else year to (month + 1)
    }

    private suspend fun sampleMonthHasEdition(
        year: Int,
        month: Int,
        semaphore: Semaphore
    ): Pair<Boolean, Boolean> {
        val lastDay = daysInCalendarMonth(year, month)
        val sampleDays = listOf(1, 10, 20, lastDay).distinct()
        val outcomes = coroutineScope {
            sampleDays.map { day ->
                async {
                    semaphore.withPermit {
                        checkDateHasEdition(EditionDate(year, month, day))
                    }
                }
            }.awaitAll()
        }
        val hasHit = outcomes.any { it.first }
        val allDefinitive = outcomes.all { it.second }
        return hasHit to allDefinitive
    }

    private suspend fun scanAllDaysInMonth(
        year: Int,
        month: Int,
        semaphore: Semaphore
    ): Pair<List<EditionDate>, Boolean> {
        val lastDay = daysInCalendarMonth(year, month)
        val outcomes = coroutineScope {
            (1..lastDay).map { day ->
                async {
                    val date = EditionDate(year, month, day)
                    semaphore.withPermit {
                        val (exists, definitive) = checkDateHasEdition(date)
                        Triple(date, exists, definitive)
                    }
                }
            }.awaitAll()
        }
        val allDefinitive = outcomes.all { it.third }
        val existing = outcomes.filter { it.second }.map { it.first }.sorted()
        return existing to allDefinitive
    }

    /**
     * Dynamically discovers the exact first published date in the Press Enterprise S3 archive
     * (walking backward past November 2012 as far as editions actually exist, rather than stopping
     * at a hard-coded month boundary) and persists it in SharedPreferences.
     */
    suspend fun discoverEarliestAvailableEdition(): EditionDate = withContext(Dispatchers.IO) {
        val savedKey = prefs.getString(PREF_EARLIEST_DATE_KEY, null)
        val savedDate = savedKey?.let { EditionDate.fromDateKey(it) }
        if (savedDate != null) return@withContext savedDate

        try {
            val semaphore = Semaphore(permits = 8)
            var earliestHitMonth: Pair<Int, Int>? = null

            // Phase 1: Walk backward from Oct 2012 in 4-month batches until 2 consecutive empty months
            var cursorYear = 2012
            var cursorMonth = 10
            var consecutiveEmpty = 0
            while (cursorYear >= 2000) {
                val batch = ArrayList<Pair<Int, Int>>(4)
                var y = cursorYear
                var m = cursorMonth
                repeat(4) {
                    if (y >= 2000) {
                        batch.add(y to m)
                        val prev = previousYearMonth(y, m)
                        y = prev.first
                        m = prev.second
                    }
                }
                if (batch.isEmpty()) break

                val batchResults = coroutineScope {
                    batch.map { (by, bm) ->
                        async { Triple(by, bm, sampleMonthHasEdition(by, bm, semaphore)) }
                    }.awaitAll()
                }

                // Do not save an inaccurate earliest date if the device is offline/flaky
                if (batchResults.any { !it.third.second && !it.third.first }) {
                    return@withContext EditionDate.DEFAULT_EARLIEST_EDITION
                }

                var stopSearch = false
                for ((by, bm, outcome) in batchResults) {
                    if (outcome.first) {
                        earliestHitMonth = by to bm
                        consecutiveEmpty = 0
                    } else if (earliestHitMonth != null) {
                        consecutiveEmpty++
                        if (consecutiveEmpty >= 2) {
                            stopSearch = true
                            break
                        }
                    } else {
                        // Nov 2012 itself didn't hit; break out to forward fallback below
                        stopSearch = true
                        break
                    }
                }
                if (stopSearch) break

                cursorYear = y
                cursorMonth = m
            }

            // Fallback if Nov 2012 itself had no editions: walk forward to find the first month
            if (earliestHitMonth == null) {
                val today = EditionDate.today()
                var fy = 2012
                var fm = 12
                while (fy < today.year || (fy == today.year && fm <= today.month)) {
                    val (hasHit, definitive) = sampleMonthHasEdition(fy, fm, semaphore)
                    if (!definitive && !hasHit) {
                        return@withContext EditionDate.DEFAULT_EARLIEST_EDITION
                    }
                    if (hasHit) {
                        earliestHitMonth = fy to fm
                        break
                    }
                    val next = nextYearMonth(fy, fm)
                    fy = next.first
                    fm = next.second
                }
            }

            val startMonth = earliestHitMonth ?: return@withContext EditionDate.DEFAULT_EARLIEST_EDITION

            // Phase 2: Exhaustively scan every day of earliestHitMonth and keep stepping backward
            // one month at a time until an entire calendar month has zero editions.
            var (existingInMonth, allDefinitive) = scanAllDaysInMonth(startMonth.first, startMonth.second, semaphore)
            if (!allDefinitive && existingInMonth.isEmpty()) {
                return@withContext EditionDate.DEFAULT_EARLIEST_EDITION
            }
            var bestEarliest: EditionDate? = existingInMonth.firstOrNull()

            var prevMonth = previousYearMonth(startMonth.first, startMonth.second)
            while (prevMonth.first >= 2000) {
                val (prevExisting, prevDefinitive) = scanAllDaysInMonth(prevMonth.first, prevMonth.second, semaphore)
                if (!prevDefinitive && prevExisting.isEmpty()) {
                    return@withContext EditionDate.DEFAULT_EARLIEST_EDITION
                }
                if (prevExisting.isNotEmpty()) {
                    bestEarliest = prevExisting.first()
                    prevMonth = previousYearMonth(prevMonth.first, prevMonth.second)
                } else {
                    // Entire preceding calendar month confirmed empty -> true archive start found!
                    break
                }
            }

            if (bestEarliest != null) {
                monthUnavailableCache.clear()
                prefs.edit().putString(PREF_EARLIEST_DATE_KEY, bestEarliest.dateKey).apply()
                return@withContext bestEarliest
            }
        } catch (_: Exception) {
            // Keep default fallback when offline
        }

        EditionDate.DEFAULT_EARLIEST_EDITION
    }

    suspend fun checkEdition(
        date: EditionDate,
        forceRefresh: Boolean = false
    ): EditionInfo = withContext(Dispatchers.IO) {
        val frontPageUrl = date.toPageImageUrl(1)
        val cachedPdf = getCachedPdf(date)
        val existingInfo = if (forceRefresh) null else editionInfoCache[date.dateKey]

        if (cachedPdf != null) {
            if (existingInfo != null && existingInfo.isAvailable && existingInfo.pageCount > 0 && existingInfo.hasPdf) {
                return@withContext existingInfo
            }
            val info = EditionInfo(
                date = date,
                isAvailable = true,
                pageCount = readPdfPageCount(cachedPdf),
                pdfSize = cachedPdf.length(),
                frontPageUrl = frontPageUrl,
                hasPdf = true
            )
            editionInfoCache[date.dateKey] = info
            return@withContext info
        }

        if (existingInfo != null) {
            return@withContext existingInfo
        }

        coroutineScope {
            val pdfUrl = date.toPdfUrl()
            val frontDeferred = async { checkUrlHead(frontPageUrl) }
            val pdfDeferred = async { checkUrlHead(pdfUrl) }

            val frontResult = frontDeferred.await()
            val pdfResult = pdfDeferred.await()

            if (!frontResult.exists && !pdfResult.exists) {
                val errorInfo = EditionInfo(
                    date = date,
                    isAvailable = false,
                    pageCount = 0,
                    pdfSize = 0L,
                    frontPageUrl = frontPageUrl,
                    hasPdf = false,
                    errorMessage = "No edition found for ${date.formatShortDisplay()}."
                )
                // Never permanently negative-cache recent/today dates that may still be released shortly
                val safeHistoricalCutoff = EditionDate.today().plusDays(-2)
                if (frontResult.definitive && pdfResult.definitive && date.isBefore(safeHistoricalCutoff)) {
                    editionInfoCache[date.dateKey] = errorInfo
                }
                return@coroutineScope errorInfo
            }

            val pdfAvailable = pdfResult.exists || !pdfResult.definitive
            val availableInfo = EditionInfo(
                date = date,
                isAvailable = true,
                pageCount = 0,
                pdfSize = pdfResult.contentLength,
                frontPageUrl = frontPageUrl,
                hasPdf = pdfAvailable
            )

            // Front JPG typically lands ~20 min before the PDF on the evening before release;
            // avoid permanently caching hasPdf=false on recent/tonight editions so Download picks up the PDF once uploaded.
            val recentCutoff = EditionDate.today().plusDays(-2)
            if (pdfAvailable || date.isBefore(recentCutoff)) {
                editionInfoCache[date.dateKey] = availableInfo
            }
            availableInfo
        }
    }

    /**
     * Discovers the total page count for rare JPG-only editions (e.g. 2023-01-01 where the
     * stitched PDF was never uploaded) using a fast exponential + binary HEAD probe.
     */
    suspend fun discoverImagePageCount(date: EditionDate): Int = withContext(Dispatchers.IO) {
        val cached = editionInfoCache[date.dateKey]
        if (cached != null && !cached.hasPdf && cached.pageCount > 0) {
            return@withContext cached.pageCount
        }

        if (!checkUrlHead(date.toPageImageUrl(1)).exists) {
            return@withContext 1
        }

        var low = 1
        var high = 2
        while (high <= 128 && checkUrlHead(date.toPageImageUrl(high)).exists) {
            low = high
            high *= 2
        }

        var left = low + 1
        var right = high - 1
        var best = low
        while (left <= right) {
            val mid = (left + right) ushr 1
            if (checkUrlHead(date.toPageImageUrl(mid)).exists) {
                best = mid
                left = mid + 1
            } else {
                right = mid - 1
            }
        }

        editionInfoCache[date.dateKey]?.let { existing ->
            editionInfoCache[date.dateKey] = existing.copy(pageCount = best)
        }
        best
    }

    /**
     * Prefetches edition availability metadata and caches the front page JPG
     * into Coil's memory and disk cache with a bounded max decode size so rare
     * mislabeled 3600x6600 "300W" JPEGs never OOM-crash the device.
     */
    suspend fun prefetchEditionPreview(
        date: EditionDate,
        earliestAllowed: EditionDate,
        latestAllowed: EditionDate
    ) = withContext(Dispatchers.IO) {
        if (date.isBefore(earliestAllowed) || date.isAfter(latestAllowed)) return@withContext
        try {
            val info = checkEdition(date)
            if (info.isAvailable && getCachedPdf(date) == null) {
                val request = ImageRequest.Builder(context)
                    .data(info.frontPageUrl)
                    .size(PREVIEW_MAX_IMAGE_SIZE)
                    .precision(Precision.INEXACT)
                    .scale(Scale.FIT)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
                Coil.imageLoader(context).execute(request)
            }
        } catch (_: Exception) {
            // Best-effort background prefetch
        }
    }

    /**
     * Checks all in-range days of a single displayed calendar month against S3 (using polite bounded
     * concurrency) so holidays or missing publication days are dimmed & disabled in the date picker.
     * Results for completed historical months are persisted in SharedPreferences for instant reuse.
     */
    suspend fun checkMonthUnavailableDates(
        year: Int,
        month: Int,
        earliestAllowed: EditionDate,
        latestAllowed: EditionDate
    ): MonthAvailabilityResult = withContext(Dispatchers.IO) {
        val monthKey = "$year-${month.toString().padStart(2, '0')}"
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val lastDayOfMonth = EditionDate(year, month, daysInMonth)
        val safeHistoricalCutoff = EditionDate.today().plusDays(-2)
        val isHistoricalMonth = lastDayOfMonth.isBefore(safeHistoricalCutoff)

        // 0. Fast path: live archive audit confirmed zero missing days from Oct 12, 2012 through Dec 31, 2024
        if (year in 2012..2024 && (year > 2012 || month >= 10)) {
            return@withContext MonthAvailabilityResult(
                unavailableDateKeys = emptySet(),
                availableDateKeys = emptySet()
            )
        }

        // 1. Fast path: memory cache
        monthUnavailableCache[monthKey]?.let { cachedUnavailable ->
            return@withContext MonthAvailabilityResult(
                unavailableDateKeys = cachedUnavailable,
                availableDateKeys = emptySet()
            )
        }

        // 2. Fast path: persisted historical month cache
        if (isHistoricalMonth) {
            val prefKey = "$PREF_UNAVAILABLE_MONTH_PREFIX$monthKey"
            if (prefs.contains(prefKey)) {
                val saved = prefs.getStringSet(prefKey, emptySet())?.toSet() ?: emptySet()
                monthUnavailableCache[monthKey] = saved
                return@withContext MonthAvailabilityResult(
                    unavailableDateKeys = saved,
                    availableDateKeys = emptySet()
                )
            }
        }

        val datesToCheck = (1..daysInMonth)
            .map { day -> EditionDate(year, month, day) }
            .filter { date -> !date.isBefore(earliestAllowed) && !date.isAfter(latestAllowed) }

        if (datesToCheck.isEmpty()) {
            return@withContext MonthAvailabilityResult(emptySet(), emptySet())
        }

        val semaphore = Semaphore(permits = 6)
        val unavailable = HashSet<String>()
        val available = HashSet<String>()
        var allDefinitive = true

        val outcomes = coroutineScope {
            datesToCheck.map { date ->
                async {
                    currentCoroutineContext().ensureActive()
                    // Skip network if already downloaded locally
                    if (getCachedPdf(date) != null) {
                        return@async Triple(date, true, true)
                    }
                    // Reuse existing metadata cache when present
                    val existing = editionInfoCache[date.dateKey]
                    if (existing != null) {
                        return@async Triple(date, existing.isAvailable, true)
                    }

                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val front = checkUrlHead(date.toPageImageUrl(1))
                        if (front.exists) {
                            return@withPermit Triple(date, true, true)
                        }
                        if (front.definitive) {
                            // Double-check PDF URL only on the rare 403/404 days to stay 100% accurate
                            val pdf = checkUrlHead(date.toPdfUrl())
                            if (pdf.exists) {
                                return@withPermit Triple(date, true, true)
                            }
                            return@withPermit Triple(date, false, pdf.definitive)
                        }
                        Triple(date, true, false)
                    }
                }
            }.awaitAll()
        }

        for ((date, exists, definitive) in outcomes) {
            if (!definitive) {
                allDefinitive = false
                continue
            }
            if (!exists) {
                unavailable.add(date.dateKey)
                if (date.isBefore(safeHistoricalCutoff)) {
                    editionInfoCache.putIfAbsent(
                        date.dateKey,
                        EditionInfo(
                            date = date,
                            isAvailable = false,
                            pageCount = 0,
                            pdfSize = 0L,
                            frontPageUrl = date.toPageImageUrl(1),
                            errorMessage = "No edition found for ${date.formatShortDisplay()}."
                        )
                    )
                }
            } else {
                available.add(date.dateKey)
            }
        }

        if (allDefinitive && isHistoricalMonth) {
            monthUnavailableCache[monthKey] = unavailable
            prefs.edit()
                .putStringSet("$PREF_UNAVAILABLE_MONTH_PREFIX$monthKey", unavailable)
                .apply()
        }

        MonthAvailabilityResult(
            unavailableDateKeys = unavailable,
            availableDateKeys = available
        )
    }

    private fun checkUrlHead(url: String): HeadCheckOutcome {
        return try {
            val request = Request.Builder()
                .url(url)
                .head()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val contentLength = response.header("Content-Length")?.toLongOrNull() ?: 0L
                    HeadCheckOutcome(exists = true, contentLength = contentLength, definitive = true)
                } else {
                    val isDefinitiveNotFound = response.code == 403 || response.code == 404
                    HeadCheckOutcome(exists = false, contentLength = 0L, definitive = isDefinitiveNotFound)
                }
            }
        } catch (e: Exception) {
            HeadCheckOutcome(exists = false, contentLength = 0L, definitive = false)
        }
    }

    fun getCachedPdf(date: EditionDate): File? {
        return pdfStorageManager.getLocalWorkingPdf(date)
    }

    suspend fun getOrRestoreSavedPdf(date: EditionDate): File? = withContext(Dispatchers.IO) {
        pdfStorageManager.getOrRestorePdf(date, userPreferences.loadSettings())
    }

    fun getAllCachedPdfDateKeys(): Set<String> {
        return pdfStorageManager.getAllAvailableDateKeys(userPreferences.loadSettings())
    }

    fun getDefaultDownloadsInitialUri(): Uri = pdfStorageManager.buildDefaultDownloadsInitialUri()

    fun readPdfPageCount(pdfFile: File): Int {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } catch (e: Exception) {
            1
        } finally {
            try {
                renderer?.close()
                pfd?.close()
            } catch (_: Exception) {}
        }
    }

    suspend fun downloadEditionPdf(
        date: EditionDate,
        onProgress: (Float) -> Unit
    ): CachedEditionResult = withContext(Dispatchers.IO) {
        val settings = userPreferences.loadSettings()
        val existingRestored = pdfStorageManager.getOrRestorePdf(date, settings)
        val targetFile = existingRestored ?: File(pdfCacheDir, "PE-${date.dateKey}.pdf")

        if (existingRestored == null && (!targetFile.exists() || targetFile.length() <= 50_000)) {
            val tempFile = File(pdfCacheDir, "PE-${date.dateKey}.tmp")
            val request = Request.Builder()
                .url(date.toPdfUrl())
                .get()
                .build()

            val call = okHttpClient.newCall(request)
            val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    call.cancel()
                }
            }

            try {
                call.execute().use { response ->
                    currentCoroutineContext().ensureActive()
                    if (!response.isSuccessful) {
                        throw Exception("Failed to download PDF: HTTP ${response.code}")
                    }

                    val body = response.body ?: throw Exception("Empty PDF response body")
                    val totalBytes = body.contentLength()
                    var bytesReadTotal = 0L

                    body.byteStream().use { input: InputStream ->
                        FileOutputStream(tempFile).use { output: FileOutputStream ->
                            val buffer = ByteArray(32 * 1024)
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                currentCoroutineContext().ensureActive()
                                output.write(buffer, 0, read)
                                bytesReadTotal += read
                                if (totalBytes > 0) {
                                    val progress = (bytesReadTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    onProgress(progress)
                                }
                            }
                            output.flush()
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!hasValidPdfHeader(tempFile)) {
                    throw Exception("Downloaded file is not a valid PDF")
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                if (!targetFile.exists() || targetFile.length() < 50_000L) {
                    throw Exception("Could not finalize cached PDF file")
                }
                // Persist a copy in the user's configured folder (Downloads/PE Desk or custom SAF folder)
                pdfStorageManager.savePdfToUserDirectory(targetFile, date, settings)
            } catch (t: Throwable) {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
                if (t is CancellationException) {
                    throw t
                }
                if (call.isCanceled()) {
                    throw CancellationException("Download canceled")
                }
                throw t
            } finally {
                completionHandle?.dispose()
            }
        }

        val pageCount = readPdfPageCount(targetFile)
        val updatedInfo = EditionInfo(
            date = date,
            isAvailable = true,
            pageCount = pageCount,
            pdfSize = targetFile.length(),
            frontPageUrl = date.toPageImageUrl(1),
            hasPdf = true
        )
        editionInfoCache[date.dateKey] = updatedInfo
        onProgress(1f)

        CachedEditionResult(
            pdfFile = targetFile,
            pageCount = pageCount
        )
    }

    private fun hasValidPdfHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 50_000L) return false
        return try {
            val header = ByteArray(4)
            file.inputStream().use { input ->
                if (input.read(header) < 4) return false
            }
            header[0] == '%'.code.toByte() &&
                header[1] == 'P'.code.toByte() &&
                header[2] == 'D'.code.toByte() &&
                header[3] == 'F'.code.toByte()
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        // Safe bounded decode size for S3 page previews:
        // keeps normal 300x550 JPEGs untouched (no upscaling) while safely subsampling
        // the 23 archive dates whose "-300W.jpg" is actually a 3600x6600 (~95 MB raw) JPEG.
        val PREVIEW_MAX_IMAGE_SIZE = Size(1200, 2200)

        private const val PREF_EARLIEST_DATE_KEY = "earliest_available_date_key_v2"
        private const val PREF_UNAVAILABLE_MONTH_PREFIX = "unavailable_month_v2_"
    }
}
