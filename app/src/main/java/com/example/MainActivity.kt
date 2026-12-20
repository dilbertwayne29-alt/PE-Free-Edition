package com.example

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.ui.components.DatePickerModal
import com.example.ui.components.NewspaperReaderView
import com.example.ui.components.PressEnterpriseHeader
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
            statusBarStyle = SystemBarStyle.light(
                AndroidColor.TRANSPARENT,
                AndroidColor.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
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

    var showDatePicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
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

    // Pause release polling in background and refresh seamlessly on resume
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setAppInForeground(true)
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

    // Pressing system Back closes Settings first, or exits reading mode back to front-page browse mode
    BackHandler(enabled = showSettings) {
        showSettings = false
    }
    BackHandler(enabled = !showSettings && isViewingPaper) {
        viewModel.exitPaperView()
    }

    if (showSettings) {
        SettingsScreen(
            settings = userSettings,
            storageStats = storageStats,
            onSelectThemeMode = { mode -> viewModel.setThemeMode(mode) },
            onToggleWifiOnlyDownloads = { enabled -> viewModel.setWifiOnlyDownloads(enabled) },
            onToggleRememberLastPage = { enabled -> viewModel.setRememberLastPagePerEdition(enabled) },
            onPickDownloadFolder = { folderPickerLauncher.launch(null) },
            onResetDownloadFolder = { viewModel.resetDownloadFolderToDefault() },
            onClearTemporaryCache = { viewModel.clearTemporaryCache() },
            onLogoTap = {
                if (viewModel.onAboutLogoTapped()) {
                    showSettings = false
                }
            },
            onBack = { showSettings = false }
        )
        return
    }

    val cellularPromptDates = pendingCellularDownloadDates
    if (cellularPromptDates.isNotEmpty()) {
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

    FloppyHotDogHost(
        enabled = isHotDogEasterEggEnabled,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("pe_desk_main_scaffold")
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top header: Centered masthead + upper-right Settings gear, and Prev/Back | Date | Next row
            PressEnterpriseHeader(
                currentDate = currentDate,
                isViewingPaper = isViewingPaper,
                canGoPrev = canGoPrevDay,
                canGoNext = canGoNextDay,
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
                }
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
            }
        }
        }
    }
}
