package com.example.data.search

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed class OcrModelState {
    data object Checking : OcrModelState()
    data object NotInstalled : OcrModelState()
    data class Downloading(val progress: Float? = null) : OcrModelState()
    data object Installed : OcrModelState()
    data class Unavailable(val message: String) : OcrModelState()
    data class Failed(val message: String) : OcrModelState()
}

/**
 * Manages availability state for the bundled ML Kit Latin OCR engine.
 * Because `com.google.mlkit:text-recognition` ships directly inside the APK,
 * OCR is immediately ready offline with zero Play Services download required.
 */
@Suppress("UNUSED_PARAMETER")
class OcrModelManager(context: Context) {

    private val _state = MutableStateFlow<OcrModelState>(OcrModelState.Installed)
    val state: StateFlow<OcrModelState> = _state.asStateFlow()

    fun checkAvailability(onAlreadyInstalled: () -> Unit = {}) {
        _state.value = OcrModelState.Installed
        onAlreadyInstalled()
    }

    fun startDownload(onInstalled: () -> Unit = {}) {
        _state.value = OcrModelState.Installed
        onInstalled()
    }
}
