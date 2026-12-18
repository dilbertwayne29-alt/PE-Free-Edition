package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.repository.NewspaperRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

sealed interface EditionUiState {
    data class Loading(val date: EditionDate) : EditionUiState
    data class Success(
        val edition: EditionInfo,
        val cachedPdfFile: File?,
        val prevCachedPdfFile: File? = null,
        val nextCachedPdfFile: File? = null
    ) : EditionUiState
    data class Error(
        val date: EditionDate,
        val message: String
    ) : EditionUiState
}

class NewspaperViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = NewspaperRepository(application)

    private val _earliestAvailableDate = MutableStateFlow(repository.getSavedEarliestDate())
    val earliestAvailableDate: StateFlow<EditionDate> = _earliestAvailableDate.asStateFlow()

    // Starts conservatively at yesterday until live discovery confirms whether today's paper is released,
    // guaranteeing no edge case at 1:00 AM where an unreleased edition can be navigated into.
    private val _latestAvailableDate = MutableStateFlow(EditionDate.today().plusDays(-1))
    val latestAvailableDate: StateFlow<EditionDate> = _latestAvailableDate.asStateFlow()

    private val _currentDate = MutableStateFlow(EditionDate.today().plusDays(-1))
    val currentDate: StateFlow<EditionDate> = _currentDate.asStateFlow()

    private val _uiState = MutableStateFlow<EditionUiState>(EditionUiState.Loading(EditionDate.today()))
    val uiState: StateFlow<EditionUiState> = _uiState.asStateFlow()

    // False = Browse / Front Page Mode (stays on page 1, flick left/right walks dates).
    // True  = Reading / Full Paper Mode (entered via bottom bar button, flick turns pages).
    private val _isViewingPaper = MutableStateFlow(false)
    val isViewingPaper: StateFlow<Boolean> = _isViewingPaper.asStateFlow()

    private val _currentPage = MutableStateFlow(1)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    // Tracks active download progress per edition dateKey (supports multiple parallel/queued downloads)
    private val _downloadProgressByDate = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgressByDate: StateFlow<Map<String, Float>> = _downloadProgressByDate.asStateFlow()

    // Set of YYYYMMDD keys for editions whose PDFs are downloaded & cached locally
    private val _cachedEditionDateKeys = MutableStateFlow(repository.getAllCachedPdfDateKeys())
    val cachedEditionDateKeys: StateFlow<Set<String>> = _cachedEditionDateKeys.asStateFlow()

    // Set of YYYYMMDD keys confirmed to have no published edition (e.g. holidays / archive gaps)
    private val _unavailableDateKeys = MutableStateFlow<Set<String>>(emptySet())
    val unavailableDateKeys: StateFlow<Set<String>> = _unavailableDateKeys.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var monthAvailabilityJob: Job? = null
    private var releaseWatcherJob: Job? = null
    private var isForeground: Boolean = true
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val downloadSemaphore = Semaphore(permits = 2)

    init {
        initializeArchiveAndLatestEdition()
    }

    private fun initializeArchiveAndLatestEdition() {
        // Discover exact archive start date in late Nov 2012 quietly in background
        viewModelScope.launch(Dispatchers.IO) {
            val discoveredEarliest = repository.discoverEarliestAvailableEdition()
            _earliestAvailableDate.value = discoveredEarliest
        }

        // Discover the actual newest released edition before landing the user on a date
        // so at 1:00 AM before press release, the app lands cleanly on yesterday's paper
        // and already knows no newer edition exists yet.
        viewModelScope.launch {
            val latest = repository.discoverLatestAvailableEdition()
            _latestAvailableDate.value = latest
            loadEdition(latest)
            if (isForeground) {
                startReleaseWatcher()
            }
        }
    }

    /**
     * Called from MainActivity lifecycle so dynamic release polling pauses completely when backgrounded
     * and checks immediately whenever the user returns to the app.
     */
    fun setAppInForeground(inForeground: Boolean) {
        isForeground = inForeground
        if (inForeground) {
            startReleaseWatcher()
        } else {
            releaseWatcherJob?.cancel()
            releaseWatcherJob = null
        }
    }

    /**
     * Gentle non-blocking check triggered when opening the date picker or resuming the app.
     */
    fun refreshLatestAvailability() {
        viewModelScope.launch(Dispatchers.IO) {
            val newer = repository.checkForNewerEditionSince(_latestAvailableDate.value)
            if (newer != null) {
                handleNewerEditionReleased(newer)
            }
        }
    }

    /**
     * Checks availability for all in-range days of a calendar month displayed in the date picker
     * so holidays or missing publication days are automatically dimmed and unclickable.
     */
    fun checkMonthAvailability(year: Int, month: Int) {
        monthAvailabilityJob?.cancel()
        monthAvailabilityJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = repository.checkMonthUnavailableDates(
                    year = year,
                    month = month,
                    earliestAllowed = _earliestAvailableDate.value,
                    latestAllowed = _latestAvailableDate.value
                )
                if (result.unavailableDateKeys.isNotEmpty() || result.availableDateKeys.isNotEmpty()) {
                    _unavailableDateKeys.update { current ->
                        (current - result.availableDateKeys) + result.unavailableDateKeys
                    }
                }
            } catch (_: CancellationException) {
                // User flipped to another month before probe completed
            } catch (_: Exception) {
                // Never falsely dim dates on transient network errors
            }
        }
    }

    /**
     * Adaptive, low-overhead watcher that dynamically opens up the new day's edition as soon as
     * Press Enterprise publishes it (typically 1:00-4:00 AM Eastern), without draining battery
     * or polling unnecessarily once today's paper is already out.
     */
    private fun startReleaseWatcher() {
        releaseWatcherJob?.cancel()
        releaseWatcherJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && isForeground) {
                val ceiling = EditionDate.latestCandidateDate()
                val currentLatest = _latestAvailableDate.value

                if (ceiling.isAfter(currentLatest)) {
                    val newer = repository.checkForNewerEditionSince(currentLatest)
                    if (newer != null) {
                        handleNewerEditionReleased(newer)
                        continue
                    }

                    // Adaptive interval: check every 90s during overnight release hours (midnight-7 AM ET),
                    // otherwise back off gently to every 10 minutes.
                    val easternHour = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))
                        .get(Calendar.HOUR_OF_DAY)
                    val waitMs = if (easternHour in 0..7) 90_000L else 600_000L
                    delay(waitMs)
                } else {
                    // Today's edition is already released; zero network calls—just re-check clock every 5 min
                    delay(300_000L)
                }
            }
        }
    }

    private suspend fun handleNewerEditionReleased(newLatest: EditionDate) {
        if (newLatest.isAfter(_latestAvailableDate.value)) {
            _latestAvailableDate.value = newLatest
            // Immediately prefetch the newly released front page so swiping forward is instant
            repository.prefetchEditionPreview(
                date = newLatest,
                earliestAllowed = _earliestAvailableDate.value,
                latestAllowed = newLatest
            )
        }
    }

    fun setDate(newDate: EditionDate) {
        val earliest = _earliestAvailableDate.value
        val latest = _latestAvailableDate.value
        if (newDate.isBefore(earliest) || newDate.isAfter(latest)) return
        if (_currentDate.value == newDate) return
        _isViewingPaper.value = false
        _currentDate.value = newDate
        _currentPage.value = 1
        loadEdition(newDate)
    }

    fun walkDay(delta: Int) {
        val target = _currentDate.value.plusDays(delta)
        val earliest = _earliestAvailableDate.value
        val latest = _latestAvailableDate.value
        if (target.isBefore(earliest) || target.isAfter(latest)) return
        setDate(target)
    }

    fun goToLatestAvailable() {
        val latest = _latestAvailableDate.value
        if (_currentDate.value != latest) {
            setDate(latest)
        } else if (_uiState.value is EditionUiState.Error) {
            loadEdition(latest)
        }
    }

    fun selectPage(page: Int) {
        val maxPage = (uiState.value as? EditionUiState.Success)?.edition?.pageCount?.coerceAtLeast(1) ?: 1
        _currentPage.value = page.coerceIn(1, maxPage)
    }

    fun nextPage() {
        selectPage(_currentPage.value + 1)
    }

    fun prevPage() {
        selectPage(_currentPage.value - 1)
    }

    fun exitPaperView() {
        _isViewingPaper.value = false
        _currentPage.value = 1
    }

    fun loadEdition(date: EditionDate) {
        loadJob?.cancel()
        _currentDate.value = date
        _isViewingPaper.value = false
        _currentPage.value = 1

        // Fast-path: if metadata was already prefetched (or cached locally), show immediately without spinner
        val cachedPdf = repository.getCachedPdf(date)
        val prevCachedPdf = repository.getCachedPdf(date.plusDays(-1))
        val nextCachedPdf = repository.getCachedPdf(date.plusDays(1))
        val cachedInfo = repository.getCachedEditionInfo(date)
        if (cachedInfo != null && (cachedPdf == null || cachedInfo.pageCount > 0)) {
            _uiState.value = if (cachedInfo.isAvailable) {
                EditionUiState.Success(
                    edition = cachedInfo,
                    cachedPdfFile = cachedPdf,
                    prevCachedPdfFile = prevCachedPdf,
                    nextCachedPdfFile = nextCachedPdf
                )
            } else {
                EditionUiState.Error(
                    date = date,
                    message = cachedInfo.errorMessage ?: "No paper edition found for ${date.formatShortDisplay()}."
                )
            }
            scheduleAdjacentPrefetch(date)
            return
        }

        // Optimistically keep the reader carousel mounted immediately so slow connections never
        // interrupt edition scrolling or hide the incoming sheet while metadata resolves.
        val optimisticInfo = EditionInfo(
            date = date,
            isAvailable = true,
            pageCount = cachedInfo?.pageCount ?: 0,
            pdfSize = cachedPdf?.length() ?: 0L,
            frontPageUrl = date.toPageImageUrl(1)
        )
        _uiState.value = EditionUiState.Success(
            edition = optimisticInfo,
            cachedPdfFile = cachedPdf,
            prevCachedPdfFile = prevCachedPdf,
            nextCachedPdfFile = nextCachedPdf
        )
        scheduleAdjacentPrefetch(date)

        loadJob = viewModelScope.launch {
            try {
                val info = repository.checkEdition(date)
                val latestCachedPdf = repository.getCachedPdf(date)
                val latestPrevCachedPdf = repository.getCachedPdf(date.plusDays(-1))
                val latestNextCachedPdf = repository.getCachedPdf(date.plusDays(1))

                if (_currentDate.value == date) {
                    if (info.isAvailable) {
                        _unavailableDateKeys.update { it - date.dateKey }
                        _uiState.value = EditionUiState.Success(
                            edition = info,
                            cachedPdfFile = latestCachedPdf,
                            prevCachedPdfFile = latestPrevCachedPdf,
                            nextCachedPdfFile = latestNextCachedPdf
                        )
                    } else {
                        _unavailableDateKeys.update { it + date.dateKey }
                        _uiState.value = EditionUiState.Error(
                            date = date,
                            message = info.errorMessage ?: "No paper edition found for ${date.formatShortDisplay()}."
                        )
                    }
                }
            } catch (e: Exception) {
                if (_currentDate.value == date && cachedPdf == null) {
                    _uiState.value = EditionUiState.Error(
                        date = date,
                        message = e.localizedMessage ?: "Failed to load edition"
                    )
                }
            }
        }
    }

    /**
     * Triggered by tapping the bottom bar button:
     * - If the current edition is actively downloading -> cancels its download and shows a toast.
     * - If already cached -> immediately enters full-paper reading mode.
     * - Otherwise -> starts/queues an independent download for this edition without blocking other dates.
     */
    fun onReadOrDownloadButtonClicked() {
        val currentState = _uiState.value
        if (currentState !is EditionUiState.Success) return

        val date = currentState.edition.date
        val key = date.dateKey

        if (activeDownloadJobs.containsKey(key) || _downloadProgressByDate.value.containsKey(key)) {
            cancelDownload(date)
            return
        }

        val cachedPdf = currentState.cachedPdfFile
        if (cachedPdf != null && cachedPdf.exists()) {
            if (currentState.edition.pageCount > 0) {
                _currentPage.value = 1
                _isViewingPaper.value = true
            } else {
                viewModelScope.launch(Dispatchers.IO) {
                    val count = repository.readPdfPageCount(cachedPdf)
                    if (_currentDate.value == date) {
                        val latest = _uiState.value as? EditionUiState.Success
                        if (latest != null && latest.edition.date == date) {
                            _uiState.value = latest.copy(
                                edition = latest.edition.copy(pageCount = count)
                            )
                        }
                        _currentPage.value = 1
                        _isViewingPaper.value = true
                    }
                }
            }
            return
        }

        startEditionDownload(date)
    }

    private fun startEditionDownload(date: EditionDate) {
        val key = date.dateKey
        if (activeDownloadJobs.containsKey(key)) return

        _downloadProgressByDate.update { it + (key to 0.01f) }

        val job = viewModelScope.launch {
            try {
                val result = downloadSemaphore.withPermit {
                    repository.downloadEditionPdf(date) { progress ->
                        _downloadProgressByDate.update { map ->
                            if (map.containsKey(key)) map + (key to progress) else map
                        }
                    }
                }

                activeDownloadJobs.remove(key)
                _downloadProgressByDate.update { it - key }
                _cachedEditionDateKeys.update { it + key }

                if (_currentDate.value == date) {
                    val latestState = _uiState.value
                    val updatedInfo = if (latestState is EditionUiState.Success && latestState.edition.date == date) {
                        latestState.edition.copy(
                            pageCount = result.pageCount,
                            pdfSize = result.pdfFile.length()
                        )
                    } else {
                        EditionInfo(
                            date = date,
                            isAvailable = true,
                            pageCount = result.pageCount,
                            pdfSize = result.pdfFile.length(),
                            frontPageUrl = date.toPageImageUrl(1)
                        )
                    }
                    _currentPage.value = 1
                    _uiState.value = EditionUiState.Success(
                        edition = updatedInfo,
                        cachedPdfFile = result.pdfFile,
                        prevCachedPdfFile = repository.getCachedPdf(date.plusDays(-1)),
                        nextCachedPdfFile = repository.getCachedPdf(date.plusDays(1))
                    )
                    _isViewingPaper.value = true
                } else {
                    val currentSuccess = _uiState.value as? EditionUiState.Success
                    if (currentSuccess != null) {
                        val activeDate = currentSuccess.edition.date
                        if (date == activeDate.plusDays(-1)) {
                            _uiState.value = currentSuccess.copy(prevCachedPdfFile = result.pdfFile)
                        } else if (date == activeDate.plusDays(1)) {
                            _uiState.value = currentSuccess.copy(nextCachedPdfFile = result.pdfFile)
                        }
                    }
                    _toastMessage.tryEmit("${date.formatCompactDisplay()} edition finished downloading")
                }
            } catch (_: CancellationException) {
                activeDownloadJobs.remove(key)
                _downloadProgressByDate.update { it - key }
            } catch (e: Exception) {
                activeDownloadJobs.remove(key)
                _downloadProgressByDate.update { it - key }
                _toastMessage.tryEmit(
                    "Failed to download ${date.formatCompactDisplay()}: ${e.localizedMessage ?: "Network error"}"
                )
            }
        }
        activeDownloadJobs[key] = job
    }

    fun cancelDownload(date: EditionDate) {
        val key = date.dateKey
        val job = activeDownloadJobs.remove(key)
        _downloadProgressByDate.update { it - key }
        job?.cancel()
        _toastMessage.tryEmit("Download canceled (${date.formatCompactDisplay()})")
    }

    /**
     * Automatically caches low-res front-page previews radiating outward (-1, +1, -2, +2, ... ±5 days)
     * within the known available archive bounds so stepping forward or backward feels instant.
     */
    private fun scheduleAdjacentPrefetch(centerDate: EditionDate) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val earliest = _earliestAvailableDate.value
            val latest = _latestAvailableDate.value
            for (distance in 1..5) {
                val prevDate = centerDate.plusDays(-distance)
                val nextDate = centerDate.plusDays(distance)
                coroutineScope {
                    if (!prevDate.isBefore(earliest)) {
                        launch {
                            repository.prefetchEditionPreview(prevDate, earliest, latest)
                        }
                    }
                    if (!nextDate.isAfter(latest)) {
                        launch {
                            repository.prefetchEditionPreview(nextDate, earliest, latest)
                        }
                    }
                }
            }
        }
    }
}
