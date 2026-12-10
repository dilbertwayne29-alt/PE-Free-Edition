package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.data.model.EditionDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

@Composable
fun NewspaperReaderView(
    currentDate: EditionDate,
    currentPage: Int,
    totalPages: Int,
    pdfFile: File?,
    pdfSizeBytes: Long,
    downloadProgress: Float?,
    isImmersiveMode: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onLoadEditionToCache: () -> Unit,
    onToggleImmersiveMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPdf by remember { mutableStateOf(false) }

    var scale by remember(currentPage, currentDate) { mutableFloatStateOf(1f) }
    var offset by remember(currentPage, currentDate) { mutableStateOf(Offset.Zero) }
    var swipePreviewOffset by remember(currentPage, currentDate) { mutableFloatStateOf(0f) }

    // Render crisp high-definition vector bitmap from cached PDF when available
    LaunchedEffect(pdfFile, currentPage, currentDate) {
        if (pdfFile == null || !pdfFile.exists()) {
            pageBitmap = null
            return@LaunchedEffect
        }

        isRenderingPdf = true
        withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val pageIndex = (currentPage - 1).coerceIn(0, renderer.pageCount - 1)

                renderer.openPage(pageIndex).use { page ->
                    val maxDim = maxOf(page.width, page.height).toFloat().coerceAtLeast(1f)
                    val densityMultiplier = (3600f / maxDim).coerceIn(2.0f, 4.0f)
                    val bmpW = (page.width * densityMultiplier).toInt()
                    val bmpH = (page.height * densityMultiplier).toInt()
                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    withContext(Dispatchers.Main) {
                        pageBitmap = bmp
                        isRenderingPdf = false
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    isRenderingPdf = false
                }
            } finally {
                try {
                    renderer?.close()
                    pfd?.close()
                } catch (_: Exception) {}
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0C10))
            .pointerInput(currentPage, currentDate, totalPages) {
                val touchSlop = viewConfiguration.touchSlop
                val swipeThreshold = 72.dp.toPx()

                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var zoom = 1f
                    var pan = Offset.Zero
                    var pastTouchSlop = false
                    var totalSwipeX = 0f
                    var totalSwipeY = 0f
                    var isSwiping = false

                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val pointerCount = event.changes.count { it.pressed }
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()

                            if (pointerCount >= 2 || scale > 1.05f) {
                                if (!pastTouchSlop) {
                                    zoom *= zoomChange
                                    pan += panChange
                                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                    val zoomMotion = abs(1f - zoom) * centroidSize
                                    val panMotion = pan.getDistance()
                                    if (zoomMotion > touchSlop || panMotion > touchSlop) {
                                        pastTouchSlop = true
                                    }
                                }

                                if (pastTouchSlop) {
                                    if (zoomChange != 1f || panChange != Offset.Zero) {
                                        val newScale = (scale * zoomChange).coerceIn(1f, 8f)
                                        scale = newScale
                                        if (newScale > 1.02f) {
                                            val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                            val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                            offset = Offset(
                                                x = (offset.x + panChange.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                y = (offset.y + panChange.y).coerceIn(-maxOffsetY, maxOffsetY)
                                            )
                                        } else {
                                            scale = 1f
                                            offset = Offset.Zero
                                        }
                                    }
                                    event.changes.forEach {
                                        if (it.positionChanged()) {
                                            it.consume()
                                        }
                                    }
                                }
                            } else if (pointerCount == 1 && scale <= 1.05f) {
                                totalSwipeX += panChange.x
                                totalSwipeY += panChange.y
                                if (!isSwiping &&
                                    abs(totalSwipeX) > touchSlop &&
                                    abs(totalSwipeX) > abs(totalSwipeY) * 1.2f
                                ) {
                                    isSwiping = true
                                }
                                if (isSwiping) {
                                    swipePreviewOffset = totalSwipeX.coerceIn(-size.width * 0.25f, size.width * 0.25f)
                                    event.changes.forEach {
                                        if (it.positionChanged()) {
                                            it.consume()
                                        }
                                    }
                                }
                            }
                        }
                    } while (!canceled && event.changes.any { it.pressed })

                    if (isSwiping) {
                        if (totalSwipeX < -swipeThreshold && currentPage < totalPages) {
                            onNextPage()
                        } else if (totalSwipeX > swipeThreshold && currentPage > 1) {
                            onPrevPage()
                        }
                        swipePreviewOffset = 0f
                    }
                }
            }
            .pointerInput(currentPage, currentDate, totalPages) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        if (scale > 1.15f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val targetScale = 3.2f
                            scale = targetScale
                            val maxOffsetX = (size.width * (targetScale - 1f)) / 2f
                            val maxOffsetY = (size.height * (targetScale - 1f)) / 2f
                            offset = Offset(
                                x = ((size.width / 2f - tapOffset.x) * (targetScale - 1f)).coerceIn(-maxOffsetX, maxOffsetX),
                                y = ((size.height / 2f - tapOffset.y) * (targetScale - 1f)).coerceIn(-maxOffsetY, maxOffsetY)
                            )
                        }
                    },
                    onTap = { tapOffset ->
                        if (scale <= 1.05f) {
                            val leftEdgeLimit = size.width * 0.20f
                            val rightEdgeStart = size.width * 0.80f
                            when {
                                tapOffset.x < leftEdgeLimit -> {
                                    if (currentPage > 1) onPrevPage()
                                }
                                tapOffset.x > rightEdgeStart -> {
                                    if (currentPage < totalPages) onNextPage()
                                }
                                else -> onToggleImmersiveMode()
                            }
                        } else {
                            onToggleImmersiveMode()
                        }
                    }
                )
            }
            .testTag("newspaper_reader_canvas"),
        contentAlignment = Alignment.Center
    ) {
        val hasHdBitmap = pageBitmap != null

        // Full edge-to-edge paper surface
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x + swipePreviewOffset
                    translationY = offset.y
                },
            contentAlignment = Alignment.Center
        ) {
            if (hasHdBitmap) {
                Image(
                    bitmap = pageBitmap!!.asImageBitmap(),
                    contentDescription = "Page $currentPage (High-Def PDF)",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("hd_page_image")
                )
            } else {
                // Fast lightweight front page / page preview (no PDF downloaded yet)
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(currentDate.toPageImageUrl(currentPage))
                        .crossfade(true)
                        .build(),
                    contentDescription = "Page $currentPage Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("preview_page_image"),
                    loading = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    },
                    error = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Preview unavailable for page $currentPage",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp
                            )
                        }
                    }
                )
            }
        }

        if (isRenderingPdf) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
        }

        // Invisible Left Edge Click/Accessibility Zone (Back Page)
        if (currentPage > 1 && scale <= 1.05f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(56.dp)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = "Previous Page"
                        onClick {
                            onPrevPage()
                            true
                        }
                    }
                    .testTag("page_nav_prev_btn")
            )
        }

        // Invisible Right Edge Click/Accessibility Zone (Next Page)
        if (currentPage < totalPages && scale <= 1.05f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(56.dp)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = "Next Page"
                        onClick {
                            onNextPage()
                            true
                        }
                    }
                    .testTag("page_nav_next_btn")
            )
        }

        // Minimal unobtrusive top indicator (auto-hides in immersive mode)
        AnimatedVisibility(
            visible = !isImmersiveMode || scale > 1.15f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isImmersiveMode) {
                    Surface(
                        color = Color(0xAA000000),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (currentPage == 1) "Front • 1 / $totalPages" else "$currentPage / $totalPages",
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (hasHdBitmap) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.HighQuality,
                                    contentDescription = "High-Def PDF Loaded",
                                    tint = Color(0xFF4ADE80),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                if (scale > 1.15f) {
                    Surface(
                        onClick = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                        color = Color(0xCC000000),
                        shape = CircleShape,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(30.dp)
                            .testTag("reset_zoom_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.ZoomOutMap,
                                contentDescription = "Reset Zoom",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Explicit User Choice: Load Full Edition (PDF into app cache) when not yet downloaded
        AnimatedVisibility(
            visible = !hasHdBitmap && (!isImmersiveMode || downloadProgress != null),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 12.dp)
        ) {
            if (downloadProgress != null) {
                Surface(
                    color = Color(0xEE1E293B),
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = Color(0xFF93C5FD),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Caching Edition (${(downloadProgress * 100).toInt()}%)...",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            } else {
                val sizeLabel = if (pdfSizeBytes > 0) {
                    val mb = pdfSizeBytes / (1024f * 1024f)
                    " (${String.format("%.1f", mb)} MB)"
                } else {
                    ""
                }

                FilledTonalButton(
                    onClick = onLoadEditionToCache,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color(0xE61E293B),
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("load_edition_pdf_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        tint = Color(0xFF93C5FD),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "View HD Edition$sizeLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
