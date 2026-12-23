package com.example

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.EditionDate
import com.example.data.update.ApkDownloadState
import com.example.data.update.GitHubUpdateChecker
import com.example.data.update.UpdateCheckState
import java.io.File
import com.example.ui.components.DatePickerModal
import com.example.ui.components.NewspaperReaderView
import com.example.ui.components.PressEnterpriseHeader
import com.example.ui.components.SearchResultsPanel
import com.example.ui.components.SettingsScreen
import com.example.ui.easteregg.FloppyHotDogHost
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.NewsprintCream
import com.example.ui.theme.PlayfairFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.isThemeModeDark
import com.example.ui.viewmodel.EditionUiState
import com.example.ui.viewmodel.NewspaperViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: NewspaperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT
            )
        )

        setContent {
            val userSettings by viewModel.userSettings.collectAsStateWithLifecycle()
            val isDarkTheme = isThemeModeDark(userSettings.themeMode)

            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
                onDispose { }
            }

            MyApplicationTheme(darkTheme = isDarkTheme) {
                PEDeskApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun PEDeskApp(viewModel: NewspaperViewModel) {
    val currentDate by viewModel.currentDate.collectAsStateWithLifecycle()
    val earliestAvailableDate by viewModel.earliestAvailableDate.collectAsStateWithLifecycle()
    val latestAvailableDate by viewModel.latestAvailableDate.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isViewingPaper by viewModel.isViewingPaper.collectAsStateWithLifecycle()
    val currentPage by viewModel.currentPage.collectAsStateWithLifecycle()
    val downloadProgressByDate by viewModel.downloadProgressByDate.collectAsStateWithLifecycle()
    val cachedEditionDateKeys by viewModel.cachedEditionDateKeys.collectAsStateWithLifecycle()
    val unavailableDateKeys by viewModel.unavailableDateKeys.collectAsStateWithLifecycle()
    val userSettings by viewModel.userSettings.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()
    val pendingCellularDownloadDates by viewModel.pendingCellularDownloadDates.collectAsStateWithLifecycle()
    val isHotDogEasterEggEnabled by viewModel.isHotDogEasterEggEnabled.collectAsStateWithLifecycle()
    val isSearchOpen by viewModel.isSearchOpen.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val ocrIndexStatus by viewModel.ocrIndexStatus.collectAsStateWithLifecycle()
    val ocrModelState by viewModel.ocrModelState.collectAsStateWithLifecycle()
    val activePageHighlight by viewModel.activePageHighlight.collectAsStateWithLifecycle()
    val isCheckingEmbeddedText by viewModel.isCheckingEmbeddedText.collectAsStateWithLifecycle()
    val embeddedTextReport by viewModel.embeddedTextReport.collectAsStateWithLifecycle()
    val updateCheckState by viewModel.updateCheckState.collectAsStateWithLifecycle()
    val apkDownloadState by viewModel.apkDownloadState.collectAsStateWithLifecycle()
    val showUpdatePromptDialog by viewModel.showUpdatePromptDialog.collectAsStateWithLifecycle()

    var showDatePicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var pendingInstallApkFile by remember { mutableStateOf<File?>(null) }
    var showInstallPermissionDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(treeUri, flags)
            } catch (_: SecurityException) {
                // Proceed even if provider did not grant persistable flags
            }
            viewModel.setCustomDownloadFolder(treeUri)
        }
    }

    val prevAvailableDate = remember(currentDate, earliestAvailableDate, latestAvailableDate, unavailableDateKeys) {
        EditionDate.stepSkippingUnavailable(
            from = currentDate,
            delta = -1,
            earliest = earliestAvailableDate,
            latest = latestAvailableDate,
            unavailableDateKeys = unavailableDateKeys
        )
    }
    val nextAvailableDate = remember(currentDate, earliestAvailableDate, latestAvailableDate, unavailableDateKeys) {
        EditionDate.stepSkippingUnavailable(
            from = currentDate,
            delta = 1,
            earliest = earliestAvailableDate,
            latest = latestAvailableDate,
            unavailableDateKeys = unavailableDateKeys
        )
    }
    val canGoPrevDay = prevAvailableDate != null
    val canGoNextDay = nextAvailableDate != null

    fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser app found to open link.", Toast.LENGTH_SHORT).show()
        }
    }

    fun tryLaunchApkInstaller(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            pendingInstallApkFile = apkFile
            showInstallPermissionDialog = true
            return
        }
        pendingInstallApkFile = null
        showInstallPermissionDialog = false
        try {
            context.startActivity(GitHubUpdateChecker.createInstallIntent(context, apkFile))
        } catch (_: Exception) {
            Toast.makeText(context, "Could not launch the Android installer.", Toast.LENGTH_SHORT).show()
        }
    }

    // Pause release polling in background and refresh seamlessly on resume; also resume pending APK install
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.setAppInForeground(true)
                    val pendingFile = pendingInstallApkFile
                    if (pendingFile != null &&
                        pendingFile.exists() &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                            context.packageManager.canRequestPackageInstalls())
                    ) {
                        showInstallPermissionDialog = false
                        pendingInstallApkFile = null
                        try {
                            context.startActivity(GitHubUpdateChecker.createInstallIntent(context, pendingFile))
                        } catch (_: Exception) {
                            Toast.makeText(context, "Could not launch the Android installer.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> viewModel.setAppInForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.installApkEvent.collect { apkFile ->
            tryLaunchApkInstaller(apkFile)
        }
    }

    // Pressing system Back closes Settings first, then Search, then exits reading mode
    BackHandler(enabled = showSettings) {
        showSettings = false
    }
    BackHandler(enabled = !showSettings && isSearchOpen) {
        viewModel.closeSearch()
    }
    BackHandler(enabled = !showSettings && !isSearchOpen && isViewingPaper) {
        viewModel.exitPaperView()
    }

    if (showInstallPermissionDialog) {
        val dialogAccent = if (LocalIsDarkTheme.current) NewsprintCream else MaterialTheme.colorScheme.primary
        AlertDialog(
            onDismissRequest = {
                showInstallPermissionDialog = false
            },
            title = {
                Text(
                    text = "Allow app updates",
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "To install the downloaded update directly, turn on \"Allow from this source\" for PE Desk in Android Settings. Once enabled, you'll be returned to the installer automatically.",
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showInstallPermissionDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            try {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "Open Android Settings to allow installs.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                    modifier = Modifier.testTag("install_permission_open_settings_btn")
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showInstallPermissionDialog = false
                        pendingInstallApkFile = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = dialogAccent),
                    modifier = Modifier.testTag("install_permission_cancel_btn")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val availableUpdate = updateCheckState as? UpdateCheckState.UpdateAvailable
    if (!showSettings && !showInstallPermissionDialog && showUpdatePromptDialog && availableUpdate != null) {
        val dialogAccent = if (LocalIsDarkTheme.current) NewsprintCream else MaterialTheme.colorScheme.primary
        val release = availableUpdate.release
        val hasDirectApk = !release.apkDownloadUrl.isNullOrBlank()
        AlertDialog(
            onDismissRequest = {
                if (apkDownloadState !is ApkDownloadState.Downloading) {
                    viewModel.dismissUpdatePromptDialog()
                }
            },
            title = {
                Text(
                    text = "Update available",
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = availableUpdate.summary,
                        fontFamily = PlusJakartaFontFamily,
                        fontSize = 14.sp
                    )
                    val assetDetails = listOfNotNull(
                        release.apkAssetName,
                        release.formatApkSize()
                    ).joinToString(" · ")
                    if (assetDetails.isNotEmpty()) {
                        Text(
                            text = assetDetails,
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (release.body.isNotBlank()) {
                        Text(
                            text = release.body,
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4
                        )
                    }
                    if (apkDownloadState is ApkDownloadState.Downloading) {
                        val dl = apkDownloadState as ApkDownloadState.Downloading
                        Spacer(modifier = Modifier.height(4.dp))
                        val progress = dl.progress
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                        val pctText = dl.progress?.let { " (${(it * 100).toInt()}%)" }.orEmpty()
                        Text(
                            text = "Downloading update…$pctText",
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (apkDownloadState is ApkDownloadState.Failed) {
                        Text(
                            text = (apkDownloadState as ApkDownloadState.Failed).message,
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                when (val dl = apkDownloadState) {
                    is ApkDownloadState.Downloading -> {
                        TextButton(
                            onClick = { viewModel.cancelApkDownload() },
                            colors = ButtonDefaults.textButtonColors(contentColor = dialogAccent),
                            modifier = Modifier.testTag("update_prompt_cancel_download_btn")
                        ) {
                            Text("Cancel")
                        }
                    }
                    is ApkDownloadState.ReadyToInstall -> {
                        Button(
                            onClick = { viewModel.installDownloadedApk(dl.apkFile) },
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                            modifier = Modifier.testTag("update_prompt_install_btn")
                        ) {
                            Text("Install Update")
                        }
                    }
                    else -> {
                        if (hasDirectApk) {
                            Button(
                                onClick = { viewModel.downloadAndInstallUpdate(release) },
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                modifier = Modifier.testTag("update_prompt_download_btn")
                            ) {
                                Text("Download & Install")
                            }
                        } else {
                            Button(
                                onClick = {
                                    viewModel.dismissUpdatePromptDialog()
                                    openExternalUrl(release.htmlUrl)
                                },
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                                modifier = Modifier.testTag("update_prompt_open_github_btn")
                            ) {
                                Text("Open on GitHub")
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (apkDownloadState !is ApkDownloadState.Downloading) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (hasDirectApk) {
                            TextButton(
                                onClick = {
                                    viewModel.dismissUpdatePromptDialog()
                                    openExternalUrl(release.htmlUrl)
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = dialogAccent),
                                modifier = Modifier.testTag("update_prompt_github_btn")
                            ) {
                                Text("GitHub")
                            }
                        }
                        TextButton(
                            onClick = { viewModel.dismissUpdatePromptDialog() },
                            colors = ButtonDefaults.textButtonColors(contentColor = dialogAccent),
                            modifier = Modifier.testTag("update_prompt_later_btn")
                        ) {
                            Text("Not Now")
                        }
                    }
                }
            }
        )
    }

    val cellularPromptDates = pendingCellularDownloadDates
    if (!showSettings && cellularPromptDates.isNotEmpty()) {
        val dialogAccent = if (LocalIsDarkTheme.current) NewsprintCream else MaterialTheme.colorScheme.primary
        val promptMessage = if (cellularPromptDates.size == 1) {
            "You're currently on mobile data. Full ${cellularPromptDates.first().formatCompactDisplay()} editions are typically 15–25 MB. Download this edition anyway?"
        } else {
            "You're currently on mobile data. Full editions are typically 15–25 MB each. Download these ${cellularPromptDates.size} editions anyway?"
        }
        AlertDialog(
            onDismissRequest = { viewModel.dismissCellularDownloadPrompt() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.WifiOff,
                    contentDescription = null,
                    tint = dialogAccent
                )
            },
            title = {
                Text(
                    text = "Wi-Fi only downloads is on",
                    fontFamily = PlayfairFontFamily,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = promptMessage,
                    fontFamily = PlusJakartaFontFamily,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmCellularDownloadOverride() },
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onPrimaryContainer),
                    modifier = Modifier.testTag("cellular_override_confirm_btn")
                ) {
                    Text("Download Anyway")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissCellularDownloadPrompt() },
                    colors = ButtonDefaults.textButtonColors(contentColor = dialogAccent),
                    modifier = Modifier.testTag("cellular_override_cancel_btn")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDatePicker) {
        DatePickerModal(
            initialDate = currentDate,
            earliestAvailableDate = earliestAvailableDate,
            latestAvailableDate = latestAvailableDate,
            cachedDateKeys = cachedEditionDateKeys,
            downloadingDateKeys = downloadProgressByDate.keys,
            unavailableDateKeys = unavailableDateKeys,
            onDisplayedMonthChanged = { year, month ->
                viewModel.checkMonthAvailability(year, month)
            },
            onDateSelected = { newDate ->
                viewModel.setDate(newDate)
            },
            onMultipleDatesDownload = { selectedDates ->
                viewModel.downloadMultipleEditions(selectedDates)
            },
            onDismiss = { showDatePicker = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    FloppyHotDogHost(
        enabled = isHotDogEasterEggEnabled && !showSettings,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("pe_desk_main_scaffold")
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top header: Centered masthead + upper-right Search & Settings, and Prev/Back | Date | Next row
            PressEnterpriseHeader(
                currentDate = currentDate,
                isViewingPaper = isViewingPaper,
                canGoPrev = canGoPrevDay,
                canGoNext = canGoNextDay,
                isSearchOpen = isSearchOpen,
                searchQuery = searchQuery,
                onOpenSearch = { viewModel.openSearch() },
                onCloseSearch = { viewModel.closeSearch() },
                onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                onPrevDay = { viewModel.walkDay(-1) },
                onNextDay = { viewModel.walkDay(1) },
                onExitReadingMode = { viewModel.exitPaperView() },
                onOpenDatePicker = {
                    viewModel.refreshLatestAvailability()
                    showDatePicker = true
                },
                onOpenSettings = {
                    viewModel.refreshStorageStats()
                    showSettings = true
                },
                hasUpdateAvailable = updateCheckState is UpdateCheckState.UpdateAvailable
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (val state = uiState) {
                    is EditionUiState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .testTag("edition_loading_view"),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = "Loading ${state.date.formatShortDisplay()}...",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    is EditionUiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .padding(24.dp)
                                .testTag("edition_error_view"),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = "Edition Not Available",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = state.message,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        val actionBorder = BorderStroke(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        if (canGoPrevDay) {
                                            Button(
                                                onClick = { viewModel.walkDay(-1) },
                                                border = actionBorder,
                                                modifier = Modifier.testTag("error_prev_day_btn")
                                            ) {
                                                Text("Previous Day")
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.goToLatestAvailable() },
                                            border = actionBorder,
                                            modifier = Modifier.testTag("error_today_btn")
                                        ) {
                                            Text("Latest Edition")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is EditionUiState.Success -> {
                        val activeDownloadProgress = downloadProgressByDate[state.edition.date.dateKey]
                        val isEditionSaved = state.cachedPdfFile != null ||
                            cachedEditionDateKeys.contains(state.edition.date.dateKey)
                        val displayedPageForHighlights = if (isViewingPaper) currentPage else 1
                        val matchingHighlight = activePageHighlight?.takeIf {
                            it.dateKey == state.edition.date.dateKey &&
                                it.pageNumber == displayedPageForHighlights
                        }
                        NewspaperReaderView(
                            edition = state.edition,
                            cachedPdfFile = state.cachedPdfFile,
                            isEditionSaved = isEditionSaved,
                            prevCachedPdfFile = state.prevCachedPdfFile,
                            nextCachedPdfFile = state.nextCachedPdfFile,
                            prevAvailableDate = prevAvailableDate,
                            nextAvailableDate = nextAvailableDate,
                            isViewingPaper = isViewingPaper,
                            currentPage = currentPage,
                            canGoPrevDay = canGoPrevDay,
                            canGoNextDay = canGoNextDay,
                            downloadProgress = activeDownloadProgress,
                            highlightRects = matchingHighlight?.rects.orEmpty(),
                            highlightQuery = matchingHighlight?.query,
                            onClearHighlights = { viewModel.clearActivePageHighlight() },
                            onOpenPaper = { viewModel.onReadOrDownloadButtonClicked() },
                            onPrevDay = { viewModel.walkDay(-1) },
                            onNextDay = { viewModel.walkDay(1) },
                            onPrevPage = { viewModel.prevPage() },
                            onNextPage = { viewModel.nextPage() },
                            onSelectPage = { page -> viewModel.selectPage(page) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (isSearchOpen) {
                    SearchResultsPanel(
                        query = searchQuery,
                        results = searchResults,
                        isSearching = isSearching,
                        indexStatus = ocrIndexStatus,
                        ocrModelState = ocrModelState,
                        downloadedEditionCount = cachedEditionDateKeys.size,
                        onDownloadOcrModel = { viewModel.downloadOcrModel() },
                        onResultClick = { date, page ->
                            viewModel.openEditionAtPage(date, page)
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        }
    }

    if (showSettings) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            SettingsScreen(
                settings = userSettings,
                storageStats = storageStats,
                updateCheckState = updateCheckState,
                apkDownloadState = apkDownloadState,
                ocrModelState = ocrModelState,
                ocrIndexStatus = ocrIndexStatus,
                isCheckingEmbeddedText = isCheckingEmbeddedText,
                embeddedTextReport = embeddedTextReport,
                onSelectThemeMode = { mode -> viewModel.setThemeMode(mode) },
                onToggleWifiOnlyDownloads = { enabled -> viewModel.setWifiOnlyDownloads(enabled) },
                onToggleRememberLastPage = { enabled -> viewModel.setRememberLastPagePerEdition(enabled) },
                onPickDownloadFolder = {
                    folderPickerLauncher.launch(viewModel.getDefaultDownloadsInitialUri())
                },
                onResetDownloadFolder = { viewModel.resetDownloadFolderToDefault() },
                onClearTemporaryCache = { viewModel.clearTemporaryCache() },
                onDownloadOcrModel = { viewModel.downloadOcrModel() },
                onRebuildSearchIndex = { viewModel.rebuildSearchIndex() },
                onCheckEmbeddedText = { viewModel.checkDownloadedPdfsForEmbeddedText() },
                onGitHubRepoChange = { repo -> viewModel.setGitHubRepo(repo) },
                onCheckForUpdates = { repo -> viewModel.checkForGitHubUpdates(repo) },
                onDownloadAndInstallUpdate = { release -> viewModel.downloadAndInstallUpdate(release) },
                onCancelUpdateDownload = { viewModel.cancelApkDownload() },
                onInstallDownloadedApk = { apkFile -> viewModel.installDownloadedApk(apkFile) },
                onOpenExternalUrl = { url -> openExternalUrl(url) },
                onLogoTap = {
                    if (viewModel.onAboutLogoTapped()) {
                        showSettings = false
                    }
                },
                onBack = { showSettings = false }
            )
        }
    }
    }
}
