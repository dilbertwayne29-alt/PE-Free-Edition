package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.example.ui.components.DatePickerModal
import com.example.ui.components.NewspaperReaderView
import com.example.ui.components.PressEnterpriseHeader
import com.example.ui.theme.MyApplicationTheme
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
            MyApplicationTheme {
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

    var showDatePicker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val canGoPrevDay = currentDate.isAfter(earliestAvailableDate)
    val canGoNextDay = currentDate.isBefore(latestAvailableDate)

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

    // Pressing system Back while viewing pages returns cleanly to front-page browse mode
    BackHandler(enabled = isViewingPaper) {
        viewModel.exitPaperView()
    }

    if (showDatePicker) {
        DatePickerModal(
            initialDate = currentDate,
            earliestAvailableDate = earliestAvailableDate,
            latestAvailableDate = latestAvailableDate,
            cachedDateKeys = cachedEditionDateKeys,
            unavailableDateKeys = unavailableDateKeys,
            onDisplayedMonthChanged = { year, month ->
                viewModel.checkMonthAvailability(year, month)
            },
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
            .testTag("pe_desk_main_scaffold")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top header: Browse mode shows Prev/Next; Reading mode shows Back (exit) and dimmed untappable Next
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
                                        if (canGoPrevDay) {
                                            Button(
                                                onClick = { viewModel.walkDay(-1) },
                                                modifier = Modifier.testTag("error_prev_day_btn")
                                            ) {
                                                Text("Previous Day")
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.goToLatestAvailable() },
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
                        NewspaperReaderView(
                            edition = state.edition,
                            cachedPdfFile = state.cachedPdfFile,
                            prevCachedPdfFile = state.prevCachedPdfFile,
                            nextCachedPdfFile = state.nextCachedPdfFile,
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
