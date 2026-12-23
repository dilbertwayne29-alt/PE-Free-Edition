package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.PEDashApplication
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.prefs.AppPreferences
import com.example.data.prefs.AppThemeMode
import com.example.data.prefs.UserSettings
import com.example.data.repository.NewspaperRepository
import com.example.data.search.IndexingPhase
import com.example.data.search.NormalizedHighlightRect
import com.example.data.search.OcrIndexStatus
import com.example.data.search.OcrIndexer
import com.example.data.search.OcrModelManager
import com.example.data.search.OcrModelState
import com.example.data.search.OcrSearchDatabase
import com.example.data.search.SearchResultItem
import com.example.data.storage.PdfEmbeddedTextInspector
import com.example.data.storage.PdfEmbeddedTextReport
import com.example.data.storage.StorageStats
import com.example.data.update.ApkDownloadState
import com.example.data.update.GitHubReleaseInfo
import com.example.data.update.GitHubUpdateChecker
import com.example.data.update.UpdateCheckState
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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

data class ActivePageHighlight(
    val dateKey: String,
    val pageNumber: Int,
    val query: String,
    val rects: List<NormalizedHighlightRect>
)

class NewspaperViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = NewspaperRepository(application)
    private val userPreferences = AppPreferences(application)
    private val workScope =
        (application as? PEDashApplication)?.appScope ?: viewModelScope
    private val updateChecker = GitHubUpdateChecker(application)
    private val ocrDatabase = OcrSearchDatabase(application)
    private val ocrIndexer = OcrIndexer(application, ocrDatabase)
    private val ocrModelManager = OcrModelManager(application)
    val ocrModelState: StateFlow<OcrModelState> = ocrModelManager.state
    private val ocrIndexMutex = Mutex()
    private val ocrNeedsRescan = AtomicBoolean(false)
    private val ocrRetryFailed = AtomicBoolean(false)

    private val _updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateCheckState: StateFlow<UpdateCheckState> = _updateCheckState.asStateFlow()

    private val _apkDownloadState = MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)
    val apkDownloadState: StateFlow<ApkDownloadState> = _apkDownloadState.asStateFlow()

    private val _showUpdatePromptDialog = MutableStateFlow(false)
    val showUpdatePromptDialog: StateFlow<Boolean> = _showUpdatePromptDialog.asStateFlow()

    private val _installApkEvent = MutableSharedFlow<File>(extraBufferCapacity = 2)
    val installApkEvent: SharedFlow<File> = _installApkEvent.asSharedFlow()

    private var apkDownloadJob: Job? = null
    private var dismissedUpdatePromptKey: String? = null

    private val _isSearchOpen = MutableStateFlow(false)
    val isSearchOpen: StateFlow<Boolean> = _isSearchOpen.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<SearchResultItem>>(emptyList())
    val searchResults: StateFlow<List<SearchResultItem>> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _ocrIndexStatus = MutableStateFlow(OcrIndexStatus())
    val ocrIndexStatus: StateFlow<OcrIndexStatus> = _ocrIndexStatus.asStateFlow()

    private val _activePageHighlight = MutableStateFlow<ActivePageHighlight?>(null)
    val activePageHighlight: StateFlow<ActivePageHighlight?> = _activePageHighlight.asStateFlow()

    private val _isCheckingEmbeddedText = MutableStateFlow(false)
    val isCheckingEmbeddedText: StateFlow<Boolean> = _isCheckingEmbeddedText.asStateFlow()

    private val _embeddedTextReport = MutableStateFlow<PdfEmbeddedTextReport?>(null)
    val embeddedTextReport: StateFlow<PdfEmbeddedTextReport?> = _embeddedTextReport.asStateFlow()

    private val _userSettings = MutableStateFlow(userPreferences.loadSettings())
    val userSettings: StateFlow<UserSettings> = _userSettings.asStateFlow()

    private val _storageStats = MutableStateFlow(repository.getStorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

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

    // Set of YYYYMMDD keys confirmed to have no published edition (seeded with verified archive gaps)
    private val _unavailableDateKeys = MutableStateFlow(EditionDate.CONFIRMED_DARK_DAY_KEYS)
    val unavailableDateKeys: StateFlow<Set<String>> = _unavailableDateKeys.asStateFlow()

    private val _pendingCellularDownloadDates = MutableStateFlow<List<EditionDate>>(emptyList())
    val pendingCellularDownloadDates: StateFlow<List<EditionDate>> = _pendingCellularDownloadDates.asStateFlow()
    private var pendingCellularOpenWhenFinished: Boolean = true

    private val _isHotDogEasterEggEnabled = MutableStateFlow(false)
    val isHotDogEasterEggEnabled: StateFlow<Boolean> = _isHotDogEasterEggEnabled.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private var logoTapCount: Int = 0
    private var lastLogoTapMs: Long = 0L

    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var monthAvailabilityJob: Job? = null
    private var releaseWatcherJob: Job? = null
    private var searchJob: Job? = null
    private var ocrIndexJob: Job? = null
    private var isForeground: Boolean = true
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()
    private val downloadSemaphore = Semaphore(permits = 2)

    init {
        initializeArchiveAndLatestEdition()
        // Kick off fast embedded-text indexing immediately; when Play Services confirms OCR
        // availability, only pages marked needs_ocr will be upgraded with OCR.
        ensureDownloadedEditionsIndexed()
        ocrModelManager.checkAvailability {
            ensureDownloadedEditionsIndexed()
        }
        checkForGitHubUpdates(silent = true)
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

    fun setThemeMode(mode: AppThemeMode) {
        _userSettings.value = userPreferences.setThemeMode(mode)
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        _userSettings.value = userPreferences.setWifiOnlyDownloads(enabled)
        if (!enabled) {
            _pendingCellularDownloadDates.value = emptyList()
        }
    }

    fun setRememberLastPagePerEdition(enabled: Boolean) {
        _userSettings.value = userPreferences.setRememberLastPagePerEdition(enabled)
        if (enabled && _isViewingPaper.value) {
            userPreferences.savePageForEdition(_currentDate.value.dateKey, _currentPage.value)
        }
    }

    fun setGitHubRepo(rawRepo: String) {
        _userSettings.value = userPreferences.setGitHubRepo(rawRepo)
        if (_updateCheckState.value !is UpdateCheckState.Checking) {
            _updateCheckState.value = UpdateCheckState.Idle
        }
        if (_apkDownloadState.value !is ApkDownloadState.Downloading) {
            _apkDownloadState.value = ApkDownloadState.Idle
        }
        _showUpdatePromptDialog.value = false
    }

    fun checkForGitHubUpdates(
        repoInput: String = _userSettings.value.githubRepo.ifBlank { GitHubUpdateChecker.DEFAULT_GITHUB_REPO },
        silent: Boolean = false
    ) {
        val cleaned = repoInput.trim().ifEmpty { GitHubUpdateChecker.DEFAULT_GITHUB_REPO }
        val parsed = GitHubUpdateChecker.parseGitHubOwnerRepo(cleaned)
        if (parsed == null) {
            if (!silent) {
                _updateCheckState.value = UpdateCheckState.Error(
                    "Enter a valid GitHub repository (for example, owner/repo or https://github.com/owner/repo)."
                )
            }
            return
        }
        val normalizedSlug = "${parsed.first}/${parsed.second}"
        _userSettings.value = userPreferences.setGitHubRepo(normalizedSlug)
        if (!silent) {
            _updateCheckState.value = UpdateCheckState.Checking
        }
        viewModelScope.launch {
            val result = updateChecker.checkLatestRelease(normalizedSlug)
            if (silent && result is UpdateCheckState.Error) {
                return@launch
            }
            _updateCheckState.value = result
            if (result is UpdateCheckState.UpToDate && _apkDownloadState.value !is ApkDownloadState.Downloading) {
                _apkDownloadState.value = ApkDownloadState.Idle
                updateChecker.clearDownloadedApks()
                _showUpdatePromptDialog.value = false
            }
            if (silent && result is UpdateCheckState.UpdateAvailable) {
                val promptKey = "${result.release.ownerRepo}:${result.release.tagName}:${result.release.publishedAtMillis}"
                if (dismissedUpdatePromptKey != promptKey) {
                    _showUpdatePromptDialog.value = true
                }
            }
        }
    }

    fun dismissUpdatePromptDialog() {
        val current = _updateCheckState.value as? UpdateCheckState.UpdateAvailable
        if (current != null) {
            dismissedUpdatePromptKey =
                "${current.release.ownerRepo}:${current.release.tagName}:${current.release.publishedAtMillis}"
        }
        _showUpdatePromptDialog.value = false
    }

    fun downloadAndInstallUpdate(release: GitHubReleaseInfo) {
        if (apkDownloadJob?.isActive == true) return
        val existingReady = _apkDownloadState.value as? ApkDownloadState.ReadyToInstall
        if (existingReady != null && existingReady.apkFile.exists() && existingReady.release == release) {
            _installApkEvent.tryEmit(existingReady.apkFile)
            return
        }

        _apkDownloadState.value = ApkDownloadState.Downloading(
            progress = null,
            downloadedBytes = 0L,
            totalBytes = release.apkSizeBytes ?: -1L
        )

        apkDownloadJob = viewModelScope.launch {
            val result = updateChecker.downloadApk(release) { progressState ->
                _apkDownloadState.value = progressState
            }
            _apkDownloadState.value = result
            when (result) {
                is ApkDownloadState.ReadyToInstall -> {
                    _installApkEvent.tryEmit(result.apkFile)
                }
                is ApkDownloadState.Failed -> {
                    _toastMessage.tryEmit(result.message)
                }
                else -> Unit
            }
        }
    }

    fun cancelApkDownload() {
        apkDownloadJob?.cancel()
        apkDownloadJob = null
        _apkDownloadState.value = ApkDownloadState.Idle
    }

    fun installDownloadedApk(apkFile: File) {
        if (apkFile.exists()) {
            _installApkEvent.tryEmit(apkFile)
        } else {
            _apkDownloadState.value = ApkDownloadState.Failed("Downloaded update file is no longer available. Please download again.")
        }
    }

    fun confirmCellularDownloadOverride() {
        val dates = _pendingCellularDownloadDates.value
        val openWhenFinished = pendingCellularOpenWhenFinished
        _pendingCellularDownloadDates.value = emptyList()
        pendingCellularOpenWhenFinished = true
        if (dates.isEmpty()) return
        if (dates.size == 1 && openWhenFinished) {
            requestEditionDownload(dates.first(), bypassWifiOnlyCheck = true)
        } else {
            downloadMultipleEditions(dates, bypassWifiOnlyCheck = true)
        }
    }

    fun dismissCellularDownloadPrompt() {
        _pendingCellularDownloadDates.value = emptyList()
        pendingCellularOpenWhenFinished = true
    }

    /**
     * Stealth 7-tap Easter egg trigger on the Press Enterprise star logo in About.
     * Returns true if this tap just activated the floppy hot dog overlay.
     */
    fun onAboutLogoTapped(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastLogoTapMs > 2500L) {
            logoTapCount = 0
        }
        lastLogoTapMs = now
        logoTapCount += 1

        if (logoTapCount >= 7) {
            logoTapCount = 0
            val nextEnabled = !_isHotDogEasterEggEnabled.value
            _isHotDogEasterEggEnabled.value = nextEnabled
            if (nextEnabled) {
                _toastMessage.tryEmit("Ballpark mode unlocked! Good luck reading.")
            } else {
                _toastMessage.tryEmit("Hot dog put away.")
            }
            return nextEnabled
        }

        val remaining = 7 - logoTapCount
        if (remaining in 1..2) {
            val plural = if (remaining == 1) "tap" else "taps"
            _toastMessage.tryEmit("$remaining more $plural...")
        }
        return false
    }

    fun getDefaultDownloadsInitialUri(): Uri = repository.getDefaultDownloadsInitialUri()

    fun setCustomDownloadFolder(treeUri: Uri) {
        _userSettings.value = userPreferences.setCustomDownloadFolder(treeUri)
        viewModelScope.launch(Dispatchers.IO) {
            val keys = repository.getAllCachedPdfDateKeys()
            _cachedEditionDateKeys.value = keys
            _storageStats.value = repository.getStorageStats()
            ensureDownloadedEditionsIndexed()
            if (keys.isNotEmpty()) {
                val label = if (keys.size == 1) "edition" else "editions"
                _toastMessage.tryEmit("Found ${keys.size} saved $label in ${_userSettings.value.downloadFolderDisplayName}")
            }
        }
        _toastMessage.tryEmit("Download folder set to ${_userSettings.value.downloadFolderDisplayName}")
    }

    fun resetDownloadFolderToDefault() {
        _userSettings.value = userPreferences.resetDownloadFolderToDefault()
        viewModelScope.launch(Dispatchers.IO) {
            _cachedEditionDateKeys.value = repository.getAllCachedPdfDateKeys()
            _storageStats.value = repository.getStorageStats()
            ensureDownloadedEditionsIndexed()
        }
        _toastMessage.tryEmit("Download folder reset to ${UserSettings.DEFAULT_DOWNLOAD_FOLDER_LABEL}")
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            val keys = repository.getAllCachedPdfDateKeys()
            _cachedEditionDateKeys.value = keys
            _storageStats.value = repository.getStorageStats()
            if (!_ocrIndexStatus.value.isIndexing) {
                val stats = ocrDatabase.getSummaryStats(keys)
                _ocrIndexStatus.value = OcrIndexStatus(
                    isIndexing = false,
                    indexedEditionCount = stats.indexedEditionCount,
                    totalDownloadedEditionCount = keys.size,
                    embeddedPageCount = stats.embeddedPageCount,
                    ocrPageCount = stats.ocrPageCount,
                    pendingOcrPageCount = stats.pendingOcrPageCount,
                    failedPageCount = stats.failedPageCount
                )
            }
        }
    }

    fun openSearch() {
        _isSearchOpen.value = true
        // Embedded text extracts immediately with zero OCR download required.
        ensureDownloadedEditionsIndexed()
        if (ocrModelState.value !is OcrModelState.Installed && ocrModelState.value !is OcrModelState.Downloading) {
            ocrModelManager.checkAvailability {
                ensureDownloadedEditionsIndexed()
            }
        }
    }

    fun downloadOcrModel() {
        ocrModelManager.startDownload {
            _toastMessage.tryEmit("OCR model ready — scanning pages that need OCR")
            ensureDownloadedEditionsIndexed(retryFailedPages = true)
        }
    }

    fun closeSearch() {
        searchJob?.cancel()
        _isSearchOpen.value = false
        _searchQuery.value = ""
        _searchResults.value = emptyList()
        _isSearching.value = false
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _searchResults.value = emptyList()
            _isSearching.value = false
            return
        }
        _isSearching.value = true
        searchJob = viewModelScope.launch {
            delay(140L)
            val availableKeys = _cachedEditionDateKeys.value
            val results = withContext(Dispatchers.IO) {
                ocrDatabase.search(trimmed).filter { item ->
                    availableKeys.isEmpty() || availableKeys.contains(item.date.dateKey)
                }
            }
            if (_searchQuery.value.trim() == trimmed) {
                _searchResults.value = results
                _isSearching.value = false
            }
        }
    }

    fun clearActivePageHighlight() {
        _activePageHighlight.value = null
    }

    fun checkDownloadedPdfsForEmbeddedText() {
        if (_isCheckingEmbeddedText.value) return
        _isCheckingEmbeddedText.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val keys = repository.getAllCachedPdfDateKeys()
                    .sortedDescending()
                    .take(5)
                val files = keys.mapNotNull { key ->
                    val date = EditionDate.fromDateKey(key) ?: return@mapNotNull null
                    val file = repository.getOrRestoreSavedPdf(date) ?: return@mapNotNull null
                    date to file
                }
                _embeddedTextReport.value = PdfEmbeddedTextInspector.inspectEditions(files)
            } finally {
                _isCheckingEmbeddedText.value = false
            }
        }
    }

    /**
     * Clears the entire local search index (embedded text, OCR text, and word highlight boxes)
     * and triggers a clean re-index of all downloaded editions. Embedded text rebuilds immediately;
     * scanned pages are upgraded with OCR if the optional OCR model is installed.
     */
    fun rebuildSearchIndex() {
        val previousJob = ocrIndexJob
        ocrIndexJob = null
        previousJob?.cancel()
        ocrNeedsRescan.set(false)
        ocrRetryFailed.set(false)
        _searchResults.value = emptyList()
        _activePageHighlight.value = null

        workScope.launch(Dispatchers.IO) {
            ocrIndexMutex.withLock {
                ocrDatabase.clearAllIndex()
                val total = repository.getAllCachedPdfDateKeys().size
                _ocrIndexStatus.value = OcrIndexStatus(
                    isIndexing = false,
                    indexedEditionCount = 0,
                    totalDownloadedEditionCount = total
                )
            }
            _toastMessage.tryEmit("Rebuilding offline search index…")
            ensureDownloadedEditionsIndexed(retryFailedPages = true)
        }
    }

    /**
     * Opens a downloaded edition straight into full-paper reading mode on the matched page,
     * preserving the active search query's word highlight boxes on that page.
     */
    fun openEditionAtPage(date: EditionDate, page: Int) {
        val highlightQuery = _searchQuery.value.trim()
        closeSearch()
        loadJob?.cancel()
        _currentDate.value = date
        viewModelScope.launch {
            val cachedPdf = repository.getOrRestoreSavedPdf(date)
            if (cachedPdf == null || !cachedPdf.exists()) {
                _activePageHighlight.value = null
                _toastMessage.tryEmit("Could not open ${date.formatCompactDisplay()} offline copy")
                loadEdition(date)
                return@launch
            }
            val pageCount = withContext(Dispatchers.IO) {
                repository.readPdfPageCount(cachedPdf)
            }.coerceAtLeast(1)
            val targetPage = page.coerceIn(1, pageCount)
            val highlightRects = if (highlightQuery.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    ocrDatabase.getHighlightRects(date.dateKey, targetPage, highlightQuery)
                }
            } else {
                emptyList()
            }
            _activePageHighlight.value = if (highlightQuery.isNotEmpty() && highlightRects.isNotEmpty()) {
                ActivePageHighlight(
                    dateKey = date.dateKey,
                    pageNumber = targetPage,
                    query = highlightQuery,
                    rects = highlightRects
                )
            } else {
                null
            }
            val earliest = _earliestAvailableDate.value
            val latest = _latestAvailableDate.value
            val unavailable = _unavailableDateKeys.value
            val prevDate = EditionDate.stepSkippingUnavailable(date, -1, earliest, latest, unavailable)
            val nextDate = EditionDate.stepSkippingUnavailable(date, 1, earliest, latest, unavailable)
            val info = EditionInfo(
                date = date,
                isAvailable = true,
                pageCount = pageCount,
                pdfSize = cachedPdf.length(),
                frontPageUrl = date.toPageImageUrl(1),
                hasPdf = true
            )
            _currentDate.value = date
            _currentPage.value = targetPage
            _uiState.value = EditionUiState.Success(
                edition = info,
                cachedPdfFile = cachedPdf,
                prevCachedPdfFile = prevDate?.let { repository.getCachedPdf(it) },
                nextCachedPdfFile = nextDate?.let { repository.getCachedPdf(it) }
            )
            _isViewingPaper.value = true
            if (_userSettings.value.rememberLastPagePerEdition) {
                userPreferences.savePageForEdition(date.dateKey, targetPage)
            }
            scheduleAdjacentPrefetch(date)
        }
    }

    /**
     * Quietly indexes all downloaded PDF editions using the hybrid strategy:
     * embedded PDF text is extracted immediately via PDFBox (zero OCR download required),
     * and only pages lacking usable embedded text are passed to ML Kit OCR when installed.
     *
     * Runs one edition at a time on the app-level Dispatchers.IO scope so reading, scrolling,
     * opening/closing search, and navigating never interrupt indexing. Prioritizes the edition
     * the user is currently viewing, then newest editions first.
     */
    fun ensureDownloadedEditionsIndexed(retryFailedPages: Boolean = false) {
        if (retryFailedPages) {
            ocrRetryFailed.set(true)
        }
        ocrNeedsRescan.set(true)
        if (ocrIndexJob?.isActive == true) return
        ocrIndexJob = workScope.launch(Dispatchers.IO) {
            ocrIndexMutex.withLock {
                val failedThisRun = HashSet<String>()
                var latestStats = ocrDatabase.getSummaryStats()
                var lastTotalDownloaded = 0

                while (ocrNeedsRescan.getAndSet(false)) {
                    val shouldRetryFailed = ocrRetryFailed.getAndSet(false)
                    val ocrAvailable = ocrModelState.value is OcrModelState.Installed
                    val downloadedKeys = repository.getAllCachedPdfDateKeys()
                    _cachedEditionDateKeys.value = downloadedKeys
                    // Retain index rows across SAF folder switches or temporary permission loss
                    // so users don't lose previously indexed text; search results are filtered live.

                    val totalDownloaded = downloadedKeys.size
                    lastTotalDownloaded = totalDownloaded
                    if (totalDownloaded == 0) {
                        latestStats = ocrDatabase.getSummaryStats(emptySet())
                        break
                    }

                    val alreadyIndexed = ocrDatabase.getIndexedEditionDateKeys(
                        requireOcrComplete = ocrAvailable
                    )
                    val activeDateKey = _currentDate.value.dateKey
                    val pendingDates = downloadedKeys
                        .filterNot {
                            val skipForCompleted = alreadyIndexed.contains(it) &&
                                !(shouldRetryFailed && ocrDatabase.getSummaryStats(setOf(it)).failedPageCount > 0)
                            skipForCompleted || failedThisRun.contains(it)
                        }
                        .mapNotNull { EditionDate.fromDateKey(it) }
                        .sortedWith(
                            compareByDescending<EditionDate> { it.dateKey == activeDateKey }
                                .thenByDescending { it.dateKey }
                        )

                    latestStats = ocrDatabase.getSummaryStats(downloadedKeys)
                    if (pendingDates.isEmpty()) {
                        continue
                    }

                    for (date in pendingDates) {
                        val pdfFile = repository.getOrRestoreSavedPdf(date)
                        if (pdfFile == null || !pdfFile.exists()) {
                            failedThisRun.add(date.dateKey)
                            continue
                        }
                        val alreadyComplete = ocrDatabase.isEditionIndexed(
                            dateKey = date.dateKey,
                            expectedPdfSize = pdfFile.length(),
                            requireOcrComplete = ocrAvailable
                        )
                        if (alreadyComplete && !shouldRetryFailed) {
                            continue
                        }

                        // Refresh total count in case more downloads completed while indexing previous edition
                        val liveKeys = repository.getAllCachedPdfDateKeys()
                        _cachedEditionDateKeys.value = liveKeys
                        val liveTotal = liveKeys.size.coerceAtLeast(totalDownloaded)
                        lastTotalDownloaded = liveTotal
                        latestStats = ocrDatabase.getSummaryStats(liveKeys)

                        _ocrIndexStatus.value = OcrIndexStatus(
                            isIndexing = true,
                            phase = IndexingPhase.EMBEDDED_TEXT,
                            currentDate = date,
                            currentPage = 1,
                            totalPagesInEdition = repository.readPdfPageCount(pdfFile).coerceAtLeast(1),
                            indexedEditionCount = latestStats.indexedEditionCount,
                            totalDownloadedEditionCount = liveTotal,
                            embeddedPageCount = latestStats.embeddedPageCount,
                            ocrPageCount = latestStats.ocrPageCount,
                            pendingOcrPageCount = latestStats.pendingOcrPageCount,
                            failedPageCount = latestStats.failedPageCount
                        )

                        val succeeded = try {
                            ocrIndexer.indexEditionPdf(
                                date = date,
                                pdfFile = pdfFile,
                                ocrModelAvailable = ocrAvailable,
                                retryFailedPages = shouldRetryFailed,
                                onPageProgress = { page, total, phase ->
                                    _ocrIndexStatus.value = OcrIndexStatus(
                                        isIndexing = true,
                                        phase = phase,
                                        currentDate = date,
                                        currentPage = page,
                                        totalPagesInEdition = total,
                                        indexedEditionCount = latestStats.indexedEditionCount,
                                        totalDownloadedEditionCount = lastTotalDownloaded,
                                        embeddedPageCount = latestStats.embeddedPageCount,
                                        ocrPageCount = latestStats.ocrPageCount,
                                        pendingOcrPageCount = latestStats.pendingOcrPageCount,
                                        failedPageCount = latestStats.failedPageCount
                                    )
                                },
                                onPageIndexed = { _, _ ->
                                    refreshActiveSearchResults()
                                }
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            false
                        }

                        latestStats = ocrDatabase.getSummaryStats(repository.getAllCachedPdfDateKeys())
                        if (succeeded) {
                            refreshActiveSearchResults()
                        } else {
                            failedThisRun.add(date.dateKey)
                        }
                    }
                }

                val finalKeys = repository.getAllCachedPdfDateKeys()
                _cachedEditionDateKeys.value = finalKeys
                val finalTotal = finalKeys.size.coerceAtLeast(lastTotalDownloaded)
                val finalStats = ocrDatabase.getSummaryStats(finalKeys)
                _ocrIndexStatus.value = OcrIndexStatus(
                    isIndexing = false,
                    indexedEditionCount = finalStats.indexedEditionCount.coerceAtMost(finalTotal),
                    totalDownloadedEditionCount = finalTotal,
                    embeddedPageCount = finalStats.embeddedPageCount,
                    ocrPageCount = finalStats.ocrPageCount,
                    pendingOcrPageCount = finalStats.pendingOcrPageCount,
                    failedPageCount = finalStats.failedPageCount
                )
            }
        }
    }

    private fun refreshActiveSearchResults() {
        val activeQuery = _searchQuery.value.trim()
        if (activeQuery.isEmpty()) return
        val availableKeys = _cachedEditionDateKeys.value
        val updatedResults = ocrDatabase.search(activeQuery).filter { item ->
            availableKeys.isEmpty() || availableKeys.contains(item.date.dateKey)
        }
        if (_searchQuery.value.trim() == activeQuery) {
            _searchResults.value = updatedResults
        }
    }

    fun clearTemporaryCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val activeKeys = activeDownloadJobs.keys.toSet()
            val updatedStats = repository.clearTemporaryCache(activeDownloadDateKeys = activeKeys)
            _storageStats.value = updatedStats
            _cachedEditionDateKeys.value = repository.getAllCachedPdfDateKeys()
            val currentSuccess = _uiState.value as? EditionUiState.Success
            if (currentSuccess != null && !_isViewingPaper.value) {
                _uiState.value = currentSuccess.copy(
                    cachedPdfFile = repository.getCachedPdf(currentSuccess.edition.date),
                    prevCachedPdfFile = null,
                    nextCachedPdfFile = null
                )
            }
            _toastMessage.tryEmit("Temporary cache cleared")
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

                    // Adaptive interval: check every 90s during Press Enterprise's actual release window
                    // (21:00 ET evening before through 03:00 ET), otherwise back off gently to every 10 minutes.
                    val easternHour = Calendar.getInstance(TimeZone.getTimeZone("America/New_York"))
                        .get(Calendar.HOUR_OF_DAY)
                    val waitMs = if (easternHour >= 21 || easternHour <= 3) 90_000L else 600_000L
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
        _activePageHighlight.value = null
        _isViewingPaper.value = false
        _currentDate.value = newDate
        _currentPage.value = 1
        loadEdition(newDate)
    }

    fun walkDay(delta: Int) {
        val target = EditionDate.stepSkippingUnavailable(
            from = _currentDate.value,
            delta = delta,
            earliest = _earliestAvailableDate.value,
            latest = _latestAvailableDate.value,
            unavailableDateKeys = _unavailableDateKeys.value
        ) ?: return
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
        val clamped = page.coerceIn(1, maxPage)
        if (_activePageHighlight.value?.let {
                it.dateKey != _currentDate.value.dateKey || it.pageNumber != clamped
            } == true
        ) {
            _activePageHighlight.value = null
        }
        _currentPage.value = clamped
        if (_isViewingPaper.value && _userSettings.value.rememberLastPagePerEdition) {
            userPreferences.savePageForEdition(_currentDate.value.dateKey, clamped)
        }
    }

    fun nextPage() {
        selectPage(_currentPage.value + 1)
    }

    fun prevPage() {
        selectPage(_currentPage.value - 1)
    }

    fun exitPaperView() {
        if (_isViewingPaper.value && _userSettings.value.rememberLastPagePerEdition) {
            userPreferences.savePageForEdition(_currentDate.value.dateKey, _currentPage.value)
        }
        _activePageHighlight.value = null
        _isViewingPaper.value = false
        _currentPage.value = 1
    }

    private fun resolveInitialReadingPage(date: EditionDate, pageCount: Int): Int {
        val safeMax = pageCount.coerceAtLeast(1)
        if (!_userSettings.value.rememberLastPagePerEdition) return 1
        return userPreferences.getSavedPageForEdition(date.dateKey).coerceIn(1, safeMax)
    }

    private fun shouldPromptForNonWifiDownload(): Boolean {
        if (!_userSettings.value.wifiOnlyDownloads) return false
        val connectivityManager = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        val isWifiOrEthernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        return !isWifiOrEthernet
    }

    private fun requestEditionDownload(date: EditionDate, bypassWifiOnlyCheck: Boolean = false) {
        if (!bypassWifiOnlyCheck && shouldPromptForNonWifiDownload()) {
            pendingCellularOpenWhenFinished = true
            _pendingCellularDownloadDates.value = listOf(date)
            return
        }
        startEditionDownload(date, openWhenFinished = true)
    }

    fun downloadMultipleEditions(dates: Collection<EditionDate>, bypassWifiOnlyCheck: Boolean = false) {
        val cachedKeys = _cachedEditionDateKeys.value
        val unavailableKeys = _unavailableDateKeys.value
        val toDownload = dates
            .distinct()
            .filter { date ->
                val key = date.dateKey
                !cachedKeys.contains(key) &&
                    !unavailableKeys.contains(key) &&
                    !activeDownloadJobs.containsKey(key) &&
                    !_downloadProgressByDate.value.containsKey(key)
            }
            .sorted()

        if (toDownload.isEmpty()) {
            _toastMessage.tryEmit("Selected editions are already downloaded or queued")
            return
        }

        if (!bypassWifiOnlyCheck && shouldPromptForNonWifiDownload()) {
            pendingCellularOpenWhenFinished = false
            _pendingCellularDownloadDates.value = toDownload
            return
        }

        val totalCount = toDownload.size
        if (totalCount == 1) {
            _toastMessage.tryEmit("Downloading ${toDownload.first().formatCompactDisplay()} edition...")
            startEditionDownload(toDownload.first(), openWhenFinished = false)
            return
        }

        _toastMessage.tryEmit("Downloading $totalCount editions...")
        var completedCount = 0
        var successCount = 0
        val lock = Any()
        toDownload.forEach { date ->
            startEditionDownload(
                date = date,
                openWhenFinished = false,
                showCompletionToast = false,
                onFinished = { succeeded ->
                    val summaryMessage = synchronized(lock) {
                        completedCount += 1
                        if (succeeded) successCount += 1
                        if (completedCount == totalCount) {
                            if (successCount == totalCount) {
                                "Downloaded $totalCount editions"
                            } else {
                                "Downloaded $successCount of $totalCount editions"
                            }
                        } else {
                            null
                        }
                    }
                    if (summaryMessage != null) {
                        _toastMessage.tryEmit(summaryMessage)
                    }
                }
            )
        }
    }

    fun loadEdition(date: EditionDate) {
        loadJob?.cancel()
        _currentDate.value = date
        _isViewingPaper.value = false
        _currentPage.value = 1

        // Fast-path: if metadata was already prefetched (or cached locally), show immediately without spinner
        val earliest = _earliestAvailableDate.value
        val latest = _latestAvailableDate.value
        val unavailable = _unavailableDateKeys.value
        val prevDate = EditionDate.stepSkippingUnavailable(date, -1, earliest, latest, unavailable)
        val nextDate = EditionDate.stepSkippingUnavailable(date, 1, earliest, latest, unavailable)
        val cachedPdf = repository.getCachedPdf(date)
        val prevCachedPdf = prevDate?.let { repository.getCachedPdf(it) }
        val nextCachedPdf = nextDate?.let { repository.getCachedPdf(it) }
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
            frontPageUrl = date.toPageImageUrl(1),
            hasPdf = cachedInfo?.hasPdf ?: true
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
                val curUnavailable = _unavailableDateKeys.value
                val latestPrevDate = EditionDate.stepSkippingUnavailable(
                    date, -1, _earliestAvailableDate.value, _latestAvailableDate.value, curUnavailable
                )
                val latestNextDate = EditionDate.stepSkippingUnavailable(
                    date, 1, _earliestAvailableDate.value, _latestAvailableDate.value, curUnavailable
                )
                val latestPrevCachedPdf = latestPrevDate?.let { repository.getCachedPdf(it) }
                val latestNextCachedPdf = latestNextDate?.let { repository.getCachedPdf(it) }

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
            } catch (ce: CancellationException) {
                throw ce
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
                _currentPage.value = resolveInitialReadingPage(date, currentState.edition.pageCount)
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
                        _currentPage.value = resolveInitialReadingPage(date, count)
                        _isViewingPaper.value = true
                    }
                }
            }
            return
        }

        // If the edition is already saved in Downloads/PE Desk or custom SAF folder, restore offline
        if (_cachedEditionDateKeys.value.contains(key)) {
            viewModelScope.launch {
                val restored = repository.getOrRestoreSavedPdf(date)
                if (restored != null && restored.exists()) {
                    val count = repository.readPdfPageCount(restored)
                    if (_currentDate.value == date) {
                        val latest = _uiState.value as? EditionUiState.Success
                        if (latest != null && latest.edition.date == date) {
                            _uiState.value = latest.copy(
                                edition = latest.edition.copy(
                                    pageCount = count,
                                    pdfSize = restored.length(),
                                    hasPdf = true
                                ),
                                cachedPdfFile = restored
                            )
                        }
                        _currentPage.value = resolveInitialReadingPage(date, count)
                        _isViewingPaper.value = true
                    }
                    _storageStats.value = repository.getStorageStats()
                    return@launch
                }
                if (!currentState.edition.hasPdf) {
                    openImageOnlyOrRecheckPdf(date)
                } else {
                    requestEditionDownload(date)
                }
            }
            return
        }

        if (!currentState.edition.hasPdf) {
            openImageOnlyOrRecheckPdf(date)
            return
        }

        requestEditionDownload(date)
    }

    /**
     * Handles editions where S3 had page JPGs without the stitched PDF (e.g. Jan 1, 2023,
     * or tonight's paper during the ~20 min gap after front JPG upload before PDF upload).
     */
    private fun openImageOnlyOrRecheckPdf(date: EditionDate) {
        viewModelScope.launch {
            val isRecentReleaseWindow = !date.isBefore(EditionDate.today().plusDays(-1))
            if (isRecentReleaseWindow) {
                val refreshed = repository.checkEdition(date, forceRefresh = true)
                if (refreshed.hasPdf) {
                    val latest = _uiState.value as? EditionUiState.Success
                    if (latest != null && latest.edition.date == date) {
                        _uiState.value = latest.copy(edition = refreshed)
                    }
                    requestEditionDownload(date)
                    return@launch
                }
            }

            val pageCount = repository.discoverImagePageCount(date).coerceAtLeast(1)
            if (_currentDate.value == date) {
                val latest = _uiState.value as? EditionUiState.Success
                if (latest != null && latest.edition.date == date) {
                    _uiState.value = latest.copy(
                        edition = latest.edition.copy(pageCount = pageCount, hasPdf = false)
                    )
                }
                _currentPage.value = resolveInitialReadingPage(date, pageCount)
                _isViewingPaper.value = true
                if (isRecentReleaseWindow) {
                    _toastMessage.tryEmit("Full PDF still uploading — viewing page previews")
                }
            }
        }
    }

    private fun startEditionDownload(
        date: EditionDate,
        openWhenFinished: Boolean = true,
        showCompletionToast: Boolean = true,
        onFinished: ((succeeded: Boolean) -> Unit)? = null
    ) {
        val key = date.dateKey
        if (activeDownloadJobs.containsKey(key)) return

        _downloadProgressByDate.update { it + (key to 0.01f) }

        val job = workScope.launch(Dispatchers.IO) {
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
                _storageStats.value = repository.getStorageStats()
                ensureDownloadedEditionsIndexed()

                val earliest = _earliestAvailableDate.value
                val latest = _latestAvailableDate.value
                val unavailable = _unavailableDateKeys.value

                if (_currentDate.value == date) {
                    val latestState = _uiState.value
                    val updatedInfo = if (latestState is EditionUiState.Success && latestState.edition.date == date) {
                        latestState.edition.copy(
                            pageCount = result.pageCount,
                            pdfSize = result.pdfFile.length(),
                            hasPdf = true
                        )
                    } else {
                        EditionInfo(
                            date = date,
                            isAvailable = true,
                            pageCount = result.pageCount,
                            pdfSize = result.pdfFile.length(),
                            frontPageUrl = date.toPageImageUrl(1),
                            hasPdf = true
                        )
                    }
                    val prevDate = EditionDate.stepSkippingUnavailable(date, -1, earliest, latest, unavailable)
                    val nextDate = EditionDate.stepSkippingUnavailable(date, 1, earliest, latest, unavailable)
                    if (openWhenFinished) {
                        _currentPage.value = resolveInitialReadingPage(date, result.pageCount)
                    }
                    _uiState.value = EditionUiState.Success(
                        edition = updatedInfo,
                        cachedPdfFile = result.pdfFile,
                        prevCachedPdfFile = prevDate?.let { repository.getCachedPdf(it) },
                        nextCachedPdfFile = nextDate?.let { repository.getCachedPdf(it) }
                    )
                    if (openWhenFinished) {
                        _isViewingPaper.value = true
                    } else if (showCompletionToast) {
                        _toastMessage.tryEmit("${date.formatCompactDisplay()} edition finished downloading")
                    }
                } else {
                    val currentSuccess = _uiState.value as? EditionUiState.Success
                    if (currentSuccess != null) {
                        val activeDate = currentSuccess.edition.date
                        val prevDate = EditionDate.stepSkippingUnavailable(activeDate, -1, earliest, latest, unavailable)
                        val nextDate = EditionDate.stepSkippingUnavailable(activeDate, 1, earliest, latest, unavailable)
                        if (date == prevDate) {
                            _uiState.value = currentSuccess.copy(prevCachedPdfFile = result.pdfFile)
                        } else if (date == nextDate) {
                            _uiState.value = currentSuccess.copy(nextCachedPdfFile = result.pdfFile)
                        }
                    }
                    if (showCompletionToast) {
                        _toastMessage.tryEmit("${date.formatCompactDisplay()} edition finished downloading")
                    }
                }
                onFinished?.invoke(true)
            } catch (_: CancellationException) {
                activeDownloadJobs.remove(key)
                _downloadProgressByDate.update { it - key }
                onFinished?.invoke(false)
            } catch (e: Exception) {
                activeDownloadJobs.remove(key)
                _downloadProgressByDate.update { it - key }
                if (showCompletionToast) {
                    _toastMessage.tryEmit(
                        "Failed to download ${date.formatCompactDisplay()}: ${e.localizedMessage ?: "Network error"}"
                    )
                }
                onFinished?.invoke(false)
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
     * Automatically caches front-page previews radiating outward (-1, +1, -2, +2, ... ±5 editions),
     * skipping known non-publishing dark days so stepping forward or backward feels instant.
     */
    private fun scheduleAdjacentPrefetch(centerDate: EditionDate) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val earliest = _earliestAvailableDate.value
            val latest = _latestAvailableDate.value
            val unavailable = _unavailableDateKeys.value
            var prevCursor: EditionDate? = centerDate
            var nextCursor: EditionDate? = centerDate
            for (distance in 1..5) {
                prevCursor = prevCursor?.let {
                    EditionDate.stepSkippingUnavailable(it, -1, earliest, latest, unavailable)
                }
                nextCursor = nextCursor?.let {
                    EditionDate.stepSkippingUnavailable(it, 1, earliest, latest, unavailable)
                }
                val prevTarget = prevCursor
                val nextTarget = nextCursor
                if (prevTarget == null && nextTarget == null) break
                coroutineScope {
                    if (prevTarget != null) {
                        launch {
                            repository.prefetchEditionPreview(prevTarget, earliest, latest)
                        }
                    }
                    if (nextTarget != null) {
                        launch {
                            repository.prefetchEditionPreview(nextTarget, earliest, latest)
                        }
                    }
                }
            }
        }
    }
}
