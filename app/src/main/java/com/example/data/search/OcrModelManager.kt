package com.example.data.search

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.Feature
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

sealed class OcrModelState {
    data object Checking : OcrModelState()
    data object NotInstalled : OcrModelState()
    data class Downloading(val progress: Float? = null) : OcrModelState()
    data object Installed : OcrModelState()
    data class Unavailable(val message: String) : OcrModelState()
    data class Failed(val message: String) : OcrModelState()
}

/**
 * Checks availability of and downloads the unbundled Google Play Services ML Kit Latin OCR module
 * strictly on demand when requested by the user. Uses a lightweight [OptionalModuleApi] descriptor
 * for the `vision.ocr` feature instead of calling `TextRecognition.getClient(...)` so checking
 * availability never initializes `MobileVisionBase`, never logs preload errors, and never triggers
 * an unwanted background download.
 */
class OcrModelManager(context: Context) {

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow<OcrModelState>(OcrModelState.Checking)
    val state: StateFlow<OcrModelState> = _state.asStateFlow()

    private val downloadInFlight = AtomicBoolean(false)

    private val ocrModuleApi = object : OptionalModuleApi {
        override fun getOptionalFeatures(): Array<Feature> = arrayOf(OCR_FEATURE)
    }

    private fun isPlayServicesAvailable(): Boolean {
        return try {
            GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Checks whether the optional Play Services OCR module is already present on this device.
     * Never instantiates the recognizer or triggers a download.
     * Invokes [onAlreadyInstalled] if ready for immediate offline use.
     */
    fun checkAvailability(onAlreadyInstalled: () -> Unit = {}) {
        if (downloadInFlight.get()) return
        if (!isPlayServicesAvailable()) {
            _state.value = OcrModelState.Unavailable(
                "Google Play Services is required to download optional offline OCR search."
            )
            return
        }

        try {
            val client = ModuleInstall.getClient(appContext)
            client.areModulesAvailable(ocrModuleApi)
                .addOnSuccessListener { response ->
                    if (response.areModulesAvailable()) {
                        _state.value = OcrModelState.Installed
                        onAlreadyInstalled()
                    } else if (!downloadInFlight.get()) {
                        _state.value = OcrModelState.NotInstalled
                    }
                }
                .addOnFailureListener {
                    if (!downloadInFlight.get()) {
                        _state.value = OcrModelState.NotInstalled
                    }
                }
        } catch (_: Exception) {
            if (!downloadInFlight.get()) {
                _state.value = OcrModelState.Unavailable(
                    "Optional OCR search is not available on this device."
                )
            }
        }
    }

    /**
     * Explicitly requests Google Play Services to download and install the OCR model.
     * Progress updates stream into [state]. Invokes [onInstalled] once ready for indexing.
     */
    fun startDownload(onInstalled: () -> Unit = {}) {
        if (_state.value is OcrModelState.Installed) {
            onInstalled()
            return
        }
        if (!downloadInFlight.compareAndSet(false, true)) return

        if (!isPlayServicesAvailable()) {
            downloadInFlight.set(false)
            _state.value = OcrModelState.Unavailable(
                "Google Play Services is required to download optional offline OCR search."
            )
            return
        }

        _state.value = OcrModelState.Downloading(progress = null)

        val client = try {
            ModuleInstall.getClient(appContext)
        } catch (_: Exception) {
            downloadInFlight.set(false)
            _state.value = OcrModelState.Unavailable(
                "Optional OCR search is not available on this device."
            )
            return
        }

        val completedOrCleanedUp = AtomicBoolean(false)
        lateinit var listener: InstallStatusListener

        fun cleanup() {
            if (!completedOrCleanedUp.compareAndSet(false, true)) return
            downloadInFlight.set(false)
            try {
                client.unregisterListener(listener)
            } catch (_: Exception) {
            }
        }

        listener = InstallStatusListener { update: ModuleInstallStatusUpdate ->
            when (update.installState) {
                InstallState.STATE_DOWNLOADING -> {
                    val info = update.progressInfo
                    val progress = if (info != null && info.totalBytesToDownload > 0L) {
                        (info.bytesDownloaded.toFloat() / info.totalBytesToDownload.toFloat())
                            .coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    _state.value = OcrModelState.Downloading(progress = progress)
                }

                InstallState.STATE_INSTALLING -> {
                    _state.value = OcrModelState.Downloading(progress = 1f)
                }

                InstallState.STATE_COMPLETED -> {
                    cleanup()
                    _state.value = OcrModelState.Installed
                    onInstalled()
                }

                InstallState.STATE_FAILED -> {
                    cleanup()
                    _state.value = OcrModelState.Failed(
                        "Could not download the OCR model. Check your internet connection and try again."
                    )
                }

                InstallState.STATE_CANCELED -> {
                    cleanup()
                    _state.value = OcrModelState.NotInstalled
                }

                else -> Unit
            }
        }

        try {
            val request = ModuleInstallRequest.newBuilder()
                .addApi(ocrModuleApi)
                .setListener(listener)
                .build()

            client.installModules(request)
                .addOnSuccessListener { response ->
                    if (response.areModulesAlreadyInstalled()) {
                        cleanup()
                        _state.value = OcrModelState.Installed
                        onInstalled()
                    }
                }
                .addOnFailureListener {
                    cleanup()
                    _state.value = OcrModelState.Failed(
                        "Could not start the OCR model download. Check your internet connection and try again."
                    )
                }
        } catch (_: Exception) {
            cleanup()
            _state.value = OcrModelState.Failed(
                "Could not start the OCR model download. Check your internet connection and try again."
            )
        }
    }

    companion object {
        // Matches com.google.mlkit.common.sdkinternal.OptionalModuleUtils.FEATURE_OCR
        private val OCR_FEATURE = Feature("vision.ocr", 1L)
    }
}
