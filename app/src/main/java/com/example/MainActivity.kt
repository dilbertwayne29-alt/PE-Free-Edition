package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.DatePickerModal
import com.example.ui.components.NewspaperReaderView
import com.example.ui.components.PEDashTopAppBar
import com.example.ui.components.PageThumbnailStrip
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.EditionUiState
import com.example.ui.viewmodel.NewspaperViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: NewspaperViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                PEDashApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun PEDashApp(viewModel: NewspaperViewModel) {
    val currentDate by viewModel.currentDate.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentPage by viewModel.currentPage.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.pdfDownloadProgress.collectAsStateWithLifecycle()
    val isThumbnailStripVisible by viewModel.isThumbnailStripVisible.collectAsStateWithLifecycle()
    val isImmersiveMode by viewModel.isImmersiveMode.collectAsStateWithLifecycle()

    var showDatePicker by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val view = LocalView.current

    // SAF Save-to-Storage document launcher (zero permissions required)
    val saveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            viewModel.saveCachedPdfToUri(uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.launchSaveDocument.collect { suggestedFilename ->
            saveDocumentLauncher.launch(suggestedFilename)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Handle true edge-to-edge immersive system bars when reading full-screen
    if (!view.isInEditMode) {
        DisposableEffect(isImmersiveMode) {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            if (controller != null) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (isImmersiveMode) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Exit immersive mode on system back press
    BackHandler(enabled = isImmersiveMode) {
        viewModel.setImmersiveMode(false)
    }

    if (showDatePicker) {
        DatePickerModal(
            initialDate = currentDate,
            onDateSelected = { newDate ->
                viewModel.setDate(newDate)
            },
            onDismiss = { showDatePicker = false }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("pe_dash_main_scaffold")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Single compact header bar (collapses completely in immersive mode)
            AnimatedVisibility(
                visible = !isImmersiveMode,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                PEDashTopAppBar(
                    currentDate = currentDate,
                    isEditionAvailable = uiState is EditionUiState.Success,
                    isThumbnailStripVisible = isThumbnailStripVisible,
                    onPrevDay = { viewModel.walkDay(-1) },
                    onNextDay = { viewModel.walkDay(1) },
                    onOpenDatePicker = { showDatePicker = true },
                    onSaveToStorage = { viewModel.requestSaveToStorage() },
                    onToggleThumbnailStrip = { viewModel.toggleThumbnailStrip() }
                )
            }

            // Main Content Canvas (Maximized edge-to-edge real estate)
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
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Loading ${state.date.formatShortDisplay()}...",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Checking Press Enterprise front page",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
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
                                    Spacer(modifier = Modifier.height(18.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { viewModel.walkDay(-1) },
                                            modifier = Modifier.testTag("error_prev_day_btn")
                                        ) {
                                            Text("Previous Day")
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.goToToday() },
                                            modifier = Modifier.testTag("error_today_btn")
                                        ) {
                                            Text("Today")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is EditionUiState.Success -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            NewspaperReaderView(
                                currentDate = state.edition.date,
                                currentPage = currentPage,
                                totalPages = state.edition.pageCount,
                                pdfFile = state.cachedPdfFile,
                                pdfSizeBytes = state.edition.pdfSize,
                                downloadProgress = downloadProgress,
                                isImmersiveMode = isImmersiveMode,
                                onPrevPage = { viewModel.prevPage() },
                                onNextPage = { viewModel.nextPage() },
                                onLoadEditionToCache = { viewModel.downloadEditionToCache() },
                                onToggleImmersiveMode = { viewModel.toggleImmersiveMode() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )

                            // Optional collapsible page thumbnail rail
                            AnimatedVisibility(
                                visible = !isImmersiveMode && isThumbnailStripVisible && state.edition.pages.isNotEmpty(),
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                PageThumbnailStrip(
                                    pages = state.edition.pages,
                                    currentPage = currentPage,
                                    onSelectPage = { page -> viewModel.selectPage(page) }
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 12.dp)
        )
    }
}
