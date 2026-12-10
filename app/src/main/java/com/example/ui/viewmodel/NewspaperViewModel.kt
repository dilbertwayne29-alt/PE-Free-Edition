package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.repository.NewspaperRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface EditionUiState {
    data class Loading(val date: EditionDate) : EditionUiState
    data class Success(
        val edition: EditionInfo,
        val cachedPdfFile: File?
    ) : EditionUiState
    data class Error(
        val date: EditionDate,
        val message: String
    ) : EditionUiState
}

class NewspaperViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = NewspaperRepository(application)

    private val _currentDate = MutableStateFlow(EditionDate.today())
    val currentDate: StateFlow<EditionDate> = _currentDate.asStateFlow()

    private val _uiState = MutableStateFlow<EditionUiState>(EditionUiState.Loading(EditionDate.today()))
    val uiState: StateFlow<EditionUiState> = _uiState.asStateFlow()

    private val _currentPage = MutableStateFlow(1)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    private val _pdfDownloadProgress = MutableStateFlow<Float?>(null)
    val pdfDownloadProgress: StateFlow<Float?> = _pdfDownloadProgress.asStateFlow()

    private val _isThumbnailStripVisible = MutableStateFlow(false)
    val isThumbnailStripVisible: StateFlow<Boolean> = _isThumbnailStripVisible.asStateFlow()

    private val _isImmersiveMode = MutableStateFlow(false)
    val isImmersiveMode: StateFlow<Boolean> = _isImmersiveMode.asStateFlow()

    private val _launchSaveDocument = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val launchSaveDocument: SharedFlow<String> = _launchSaveDocument.asSharedFlow()

    private val _snackbarMessage = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private var loadJob: Job? = null
    private var downloadJob: Job? = null

    init {
        loadEdition(EditionDate.today())
    }

    fun setDate(newDate: EditionDate) {
        if (_currentDate.value == newDate) return
        _currentDate.value = newDate
        _currentPage.value = 1
        loadEdition(newDate)
    }

    fun walkDay(delta: Int) {
        setDate(_currentDate.value.plusDays(delta))
    }

    fun goToToday() {
        setDate(EditionDate.today())
    }

    fun selectPage(page: Int) {
        val maxPage = (uiState.value as? EditionUiState.Success)?.edition?.pageCount ?: 1
        _currentPage.value = page.coerceIn(1, maxPage)
    }

    fun nextPage() {
        selectPage(_currentPage.value + 1)
    }

    fun prevPage() {
        selectPage(_currentPage.value - 1)
    }

    fun toggleThumbnailStrip() {
        _isThumbnailStripVisible.value = !_isThumbnailStripVisible.value
    }

    fun toggleImmersiveMode() {
        _isImmersiveMode.value = !_isImmersiveMode.value
    }

    fun setImmersiveMode(enabled: Boolean) {
        _isImmersiveMode.value = enabled
    }

    fun loadEdition(date: EditionDate) {
        loadJob?.cancel()
        downloadJob?.cancel()
        _currentDate.value = date
        _uiState.value = EditionUiState.Loading(date)
        _pdfDownloadProgress.value = null

        loadJob = viewModelScope.launch {
            try {
                // Only check if already cached; do NOT automatically download the full PDF
                val cachedPdf = repository.getCachedPdf(date)
                val info = repository.checkEdition(date)

                if (info.isAvailable) {
                    _uiState.value = EditionUiState.Success(info, cachedPdf)
                    if (_currentPage.value > info.pageCount) {
                        _currentPage.value = 1
                    }
                } else {
                    _uiState.value = EditionUiState.Error(
                        date = date,
                        message = info.errorMessage ?: "No paper edition found for ${date.formatShortDisplay()}."
                    )
                }
            } catch (e: Exception) {
                _uiState.value = EditionUiState.Error(
                    date = date,
                    message = e.localizedMessage ?: "Failed to load edition"
                )
            }
        }
    }

    fun downloadEditionToCache(openSavePickerAfter: Boolean = false) {
        val currentState = _uiState.value
        if (currentState !is EditionUiState.Success) return
        val date = currentState.edition.date

        if (currentState.cachedPdfFile != null) {
            if (openSavePickerAfter) {
                _launchSaveDocument.tryEmit("PE-CompleteEdition-${date.dateKey}.pdf")
            }
            return
        }

        if (_pdfDownloadProgress.value != null) return

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _pdfDownloadProgress.value = 0.02f
            try {
                val downloadedFile = repository.downloadPdf(date) { progress ->
                    _pdfDownloadProgress.value = progress
                }
                _pdfDownloadProgress.value = null

                val latestState = _uiState.value
                if (latestState is EditionUiState.Success && latestState.edition.date == date) {
                    _uiState.value = latestState.copy(cachedPdfFile = downloadedFile)
                    if (openSavePickerAfter) {
                        _launchSaveDocument.tryEmit("PE-CompleteEdition-${date.dateKey}.pdf")
                    }
                }
            } catch (e: Exception) {
                _pdfDownloadProgress.value = null
                _snackbarMessage.tryEmit("Failed to download edition: ${e.localizedMessage ?: "Network error"}")
            }
        }
    }

    fun requestSaveToStorage() {
        val currentState = _uiState.value
        if (currentState !is EditionUiState.Success) return
        val date = currentState.edition.date

        if (currentState.cachedPdfFile != null && currentState.cachedPdfFile.exists()) {
            _launchSaveDocument.tryEmit("PE-CompleteEdition-${date.dateKey}.pdf")
        } else {
            _snackbarMessage.tryEmit("Downloading edition to save to storage...")
            downloadEditionToCache(openSavePickerAfter = true)
        }
    }

    fun saveCachedPdfToUri(destinationUri: Uri) {
        val currentState = _uiState.value as? EditionUiState.Success ?: return
        val cachedFile = currentState.cachedPdfFile ?: return

        viewModelScope.launch {
            val ok = repository.copyPdfToUri(cachedFile, destinationUri)
            if (ok) {
                _snackbarMessage.tryEmit("Saved PE-CompleteEdition-${currentState.edition.date.dateKey}.pdf to storage")
            } else {
                _snackbarMessage.tryEmit("Could not save PDF to selected location")
            }
        }
    }
}
