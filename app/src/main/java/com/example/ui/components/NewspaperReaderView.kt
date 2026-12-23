package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.example.data.model.EditionDate
import com.example.data.model.EditionInfo
import com.example.data.repository.NewspaperRepository
import com.example.data.search.NormalizedHighlightRect
import com.example.data.storage.PdfPageRenderCache
import com.example.ui.theme.NewsprintWhite
import com.example.ui.theme.SearchHighlightBorder
import com.example.ui.theme.SearchHighlightFill
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

private enum class ReaderSingleFingerGesture {
    Undecided,
    HorizontalSwipe,
    VerticalScroll
}

@Composable
fun NewspaperReaderView(
    edition: EditionInfo,
    cachedPdfFile: File?,
    isEditionSaved: Boolean,
    prevCachedPdfFile: File?,
    nextCachedPdfFile: File?,
    prevAvailableDate: EditionDate?,
    nextAvailableDate: EditionDate?,
    isViewingPaper: Boolean,
    currentPage: Int,
    canGoPrevDay: Boolean,
    canGoNextDay: Boolean,
    downloadProgress: Float?,
    highlightRects: List<NormalizedHighlightRect> = emptyList(),
    highlightQuery: String? = null,
    onClearHighlights: () -> Unit = {},
    onOpenPaper: () -> Unit,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayedPage = if (isViewingPaper) currentPage else 1
    val totalPages = edition.pageCount.coerceAtLeast(1)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val hasPrevSlot = if (isViewingPaper) currentPage > 1 else canGoPrevDay
    val hasNextSlot = if (isViewingPaper) currentPage < totalPages else canGoNextDay

    val prevDate = if (canGoPrevDay) prevAvailableDate else null
    val nextDate = if (canGoNextDay) nextAvailableDate else null

    val prevPdfFile = if (isViewingPaper) {
        if (currentPage > 1) cachedPdfFile else null
    } else {
        if (canGoPrevDay) prevCachedPdfFile else null
    }
    val prevPdfPage = if (isViewingPaper) (currentPage - 1).coerceAtLeast(1) else 1

    val nextPdfFile = if (isViewingPaper) {
        if (currentPage < totalPages) cachedPdfFile else null
    } else {
        if (canGoNextDay) nextCachedPdfFile else null
    }
    val nextPdfPage = if (isViewingPaper) (currentPage + 1).coerceAtMost(totalPages) else 1

    // Synchronously seed bitmaps from PdfPageRenderCache so committed slides land with zero flicker
    var pageBitmap by remember(edition.date, cachedPdfFile, displayedPage) {
        mutableStateOf(
            PdfPageRenderCache.getBestCachedBitmap(cachedPdfFile, displayedPage, preferHd = true)
        )
    }
    var isRenderingPdf by remember(edition.date, cachedPdfFile, displayedPage) {
        mutableStateOf(cachedPdfFile != null && pageBitmap == null)
    }
    var prevPageBitmap by remember(prevPdfFile, prevPdfPage, isViewingPaper, edition.date) {
        mutableStateOf(
            PdfPageRenderCache.getBestCachedBitmap(prevPdfFile, prevPdfPage, preferHd = false)
        )
    }
    var nextPageBitmap by remember(nextPdfFile, nextPdfPage, isViewingPaper, edition.date) {
        mutableStateOf(
            PdfPageRenderCache.getBestCachedBitmap(nextPdfFile, nextPdfPage, preferHd = false)
        )
    }

    // Render current page first, then immediately pre-render adjacent pages so pulling either side is instant,
    // then upgrade the active page to full HD in the background for crisp deep zooming.
    LaunchedEffect(
        cachedPdfFile,
        displayedPage,
        prevPdfFile,
        prevPdfPage,
        nextPdfFile,
        nextPdfPage,
        edition.date
    ) {
        if (cachedPdfFile != null && cachedPdfFile.exists()) {
            if (pageBitmap == null) {
                isRenderingPdf = true
                pageBitmap = PdfPageRenderCache.getOrRenderStandard(cachedPdfFile, displayedPage)
                isRenderingPdf = false
            } else {
                isRenderingPdf = false
            }
        } else {
            pageBitmap = null
            isRenderingPdf = false
        }

        // Pre-render adjacent sheets (next first, then previous) so they are waiting off-screen
        if (nextPdfFile != null && nextPdfFile.exists() && nextPageBitmap == null) {
            nextPageBitmap = PdfPageRenderCache.getOrRenderStandard(nextPdfFile, nextPdfPage)
        }
        if (prevPdfFile != null && prevPdfFile.exists() && prevPageBitmap == null) {
            prevPageBitmap = PdfPageRenderCache.getOrRenderStandard(prevPdfFile, prevPdfPage)
        }

        // Upgrade active page to high-definition for sharp deep pinch-zooming
        if (cachedPdfFile != null && cachedPdfFile.exists() &&
            PdfPageRenderCache.getHdCachedBitmap(cachedPdfFile, displayedPage) == null
        ) {
            val hd = PdfPageRenderCache.getOrRenderHd(cachedPdfFile, displayedPage)
            if (hd != null) {
                pageBitmap = hd
            }
        }
    }

    // Current & adjacent page/cover painters (matched to bounded PREVIEW_MAX_IMAGE_SIZE prefetch keys
    // so mislabeled 3600x6600 "300W" JPEGs never OOM-crash, and JPG-only editions like 2023-01-01 can flip all pages)
    val activePreviewUrl = if (isViewingPaper && cachedPdfFile == null) {
        edition.date.toPageImageUrl(displayedPage)
    } else {
        edition.frontPageUrl
    }
    val previewPainter = rememberAsyncImagePainter(
        model = ImageRequest.Builder(context)
            .data(activePreviewUrl)
            .size(NewspaperRepository.PREVIEW_MAX_IMAGE_SIZE)
            .precision(Precision.INEXACT)
            .scale(Scale.FIT)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .crossfade(false)
            .build()
    )
    val previewState = previewPainter.state

    val prevPreviewUrl = when {
        isViewingPaper && cachedPdfFile == null && currentPage > 1 -> {
            edition.date.toPageImageUrl(currentPage - 1)
        }
        !isViewingPaper && prevDate != null -> {
            prevDate.toPageImageUrl(1)
        }
        else -> null
    }
    val prevPreviewPainter = if (prevPreviewUrl != null) {
        rememberAsyncImagePainter(
            model = ImageRequest.Builder(context)
                .data(prevPreviewUrl)
                .size(NewspaperRepository.PREVIEW_MAX_IMAGE_SIZE)
                .precision(Precision.INEXACT)
                .scale(Scale.FIT)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        )
    } else {
        null
    }

    val nextPreviewUrl = when {
        isViewingPaper && cachedPdfFile == null && currentPage < totalPages -> {
            edition.date.toPageImageUrl(currentPage + 1)
        }
        !isViewingPaper && nextDate != null -> {
            nextDate.toPageImageUrl(1)
        }
        else -> null
    }
    val nextPreviewPainter = if (nextPreviewUrl != null) {
        rememberAsyncImagePainter(
            model = ImageRequest.Builder(context)
                .data(nextPreviewUrl)
                .size(NewspaperRepository.PREVIEW_MAX_IMAGE_SIZE)
                .precision(Precision.INEXACT)
                .scale(Scale.FIT)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        )
    } else {
        null
    }

    // Default scale = 1f opens full-width edge-to-edge top-aligned.
    // Pinching out (< 1f) reveals side margins; pinching in (> 1f) zooms closer.
    var scale by remember(edition.date, displayedPage) { mutableFloatStateOf(1f) }
    var offset by remember(edition.date, displayedPage) { mutableStateOf(Offset.Zero) }
    var carouselOffsetPx by remember(edition.date, displayedPage) { mutableFloatStateOf(0f) }
    var carouselAnimJob by remember(edition.date, displayedPage) { mutableStateOf<Job?>(null) }
    var isCommittingCarousel by remember(edition.date, displayedPage) { mutableStateOf(false) }

    val latestIsViewingPaper by rememberUpdatedState(isViewingPaper)
    val latestHasPrevSlot by rememberUpdatedState(hasPrevSlot)
    val latestHasNextSlot by rememberUpdatedState(hasNextSlot)
    val latestPrevDay by rememberUpdatedState(onPrevDay)
    val latestNextDay by rememberUpdatedState(onNextDay)
    val latestPrevPage by rememberUpdatedState(onPrevPage)
    val latestNextPage by rememberUpdatedState(onNextPage)
    val latestCurrentPage by rememberUpdatedState(currentPage)
    val latestTotalPages by rememberUpdatedState(totalPages)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NewsprintWhite)
            .testTag("newspaper_reader_root")
    ) {
        // Unified Clipped Full-Width Zoomable, Draggable & Live-Carousel Canvas
        val deskGapColor = MaterialTheme.colorScheme.background
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
                .background(
                    if (abs(carouselOffsetPx) > 0.5f) deskGapColor else NewsprintWhite
                )
                .testTag("newspaper_reader_canvas"),
            contentAlignment = Alignment.TopCenter
        ) {
            val density = LocalDensity.current
            val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val pageGapPx = with(density) { 14.dp.toPx() }
            val pageStridePx = containerW + pageGapPx

            val contentAspect = when {
                pageBitmap != null -> {
                    pageBitmap!!.width.toFloat() / pageBitmap!!.height.toFloat().coerceAtLeast(1f)
                }
                previewPainter.intrinsicSize.isSpecified &&
                    previewPainter.intrinsicSize.width > 0f &&
                    previewPainter.intrinsicSize.height > 0f -> {
                    previewPainter.intrinsicSize.width / previewPainter.intrinsicSize.height
                }
                else -> 300f / 550f
            }

            val baseWidthPx = containerW
            val baseHeightPx = baseWidthPx / contentAspect
            val baseWidthDp = with(density) { baseWidthPx.toDp() }
            val baseHeightDp = with(density) { baseHeightPx.toDp() }

            val fitHeightScale = if (baseHeightPx > containerH) {
                (containerH / baseHeightPx).coerceIn(0.35f, 1f)
            } else {
                1f
            }
            val minScale = fitHeightScale

            fun clampOffset(rawX: Float, rawY: Float, targetScale: Float): Offset {
                val scaledW = baseWidthPx * targetScale
                val scaledH = baseHeightPx * targetScale
                val clampedX = if (scaledW > containerW) {
                    val maxOffsetX = (scaledW - containerW) / 2f
                    rawX.coerceIn(-maxOffsetX, maxOffsetX)
                } else {
                    0f
                }
                val clampedY = if (scaledH > containerH) {
                    val minOffsetY = -(scaledH - containerH)
                    rawY.coerceIn(minOffsetY, 0f)
                } else {
                    (containerH - scaledH) / 2f
                }
                return Offset(clampedX, clampedY)
            }

            fun animateCarouselTo(
                targetOffset: Float,
                initialVelocity: Float = 0f,
                commitDirection: Int = 0
            ) {
                carouselAnimJob?.cancel()
                if (commitDirection != 0) {
                    isCommittingCarousel = true
                }
                val startOffset = carouselOffsetPx
                carouselAnimJob = scope.launch {
                    try {
                        animate(
                            initialValue = startOffset,
                            targetValue = targetOffset,
                            initialVelocity = initialVelocity,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) { value, _ ->
                            carouselOffsetPx = value
                        }
                        if (commitDirection > 0) {
                            if (latestIsViewingPaper) latestNextPage() else latestNextDay()
                        } else if (commitDirection < 0) {
                            if (latestIsViewingPaper) latestPrevPage() else latestPrevDay()
                        }
                    } finally {
                        if (commitDirection != 0) {
                            isCommittingCarousel = false
                        }
                    }
                }
            }

            LaunchedEffect(baseWidthPx, baseHeightPx, containerW, containerH) {
                offset = clampOffset(offset.x, offset.y, scale)
            }

            // Gently scroll down once to the first search match when opening a highlighted page
            // so later HD bitmap upgrades never jump the viewport while reading
            var hasAutoScrolledHighlight by remember(edition.date, displayedPage, highlightRects) {
                mutableStateOf(false)
            }
            LaunchedEffect(edition.date, displayedPage, highlightRects, baseHeightPx, containerH) {
                if (hasAutoScrolledHighlight) return@LaunchedEffect
                val first = highlightRects.firstOrNull() ?: return@LaunchedEffect
                if (baseHeightPx > 0f && containerH > 0f) {
                    if (scale <= 1.05f && baseHeightPx > containerH) {
                        val targetY = -(first.top * baseHeightPx) + containerH * 0.28f
                        offset = clampOffset(offset.x, targetY, scale)
                    }
                    hasAutoScrolledHighlight = true
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(
                        edition.date,
                        displayedPage,
                        isViewingPaper,
                        baseWidthPx,
                        baseHeightPx,
                        containerW,
                        containerH
                    ) {
                        val touchSlop = viewConfiguration.touchSlop
                        val edgeDeadzonePx = 10.dp.toPx()
                        val minFlickDragPx = 32.dp.toPx()
                        val flickVelocityThreshold = 750.dp.toPx()

                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            if (isCommittingCarousel) return@awaitEachGesture

                            // Cancel any in-flight bounce-back animation so the user can grab mid-flight
                            carouselAnimJob?.cancel()
                            carouselAnimJob = null

                            val velocityTracker = VelocityTracker()
                            var zoom = 1f
                            var pan = Offset.Zero
                            var pastTouchSlop = false
                            var hadMultiTouch = false
                            var totalDragX = 0f
                            var totalDragY = 0f
                            var zoomedEdgePushX = 0f
                            var gestureUsedZoomedPull = false
                            var singleFingerMode = if (abs(carouselOffsetPx) > 0.5f) {
                                ReaderSingleFingerGesture.HorizontalSwipe
                            } else {
                                ReaderSingleFingerGesture.Undecided
                            }

                            do {
                                val event = awaitPointerEvent()
                                val canceled = event.changes.any { it.isConsumed }
                                if (!canceled) {
                                    val pressedChanges = event.changes.filter { it.pressed }
                                    val pointerCount = pressedChanges.size
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()

                                    if (pointerCount >= 2) {
                                        hadMultiTouch = true
                                        velocityTracker.resetTracking()
                                        if (carouselOffsetPx != 0f) {
                                            carouselOffsetPx = 0f
                                        }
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
                                            val centroid = event.calculateCentroid(useCurrent = false)
                                            val oldScale = scale
                                            val newScale = (oldScale * zoomChange).coerceIn(minScale, 8f)
                                            val zoomFactor = newScale / oldScale
                                            val pivotX = containerW / 2f
                                            val pivotY = 0f

                                            val targetX = centroid.x -
                                                (centroid.x - offset.x - pivotX) * zoomFactor -
                                                pivotX + panChange.x
                                            val targetY = centroid.y -
                                                (centroid.y - offset.y - pivotY) * zoomFactor -
                                                pivotY + panChange.y

                                            scale = newScale
                                            offset = clampOffset(targetX, targetY, newScale)

                                            event.changes.forEach {
                                                if (it.positionChanged()) {
                                                    it.consume()
                                                }
                                            }
                                        }
                                    } else if (pointerCount == 1) {
                                        val primaryChange = pressedChanges.first()
                                        if (!hadMultiTouch) {
                                            velocityTracker.addPosition(
                                                primaryChange.uptimeMillis,
                                                primaryChange.position
                                            )
                                        }

                                        if (scale > 1.02f) {
                                            if (!pastTouchSlop) {
                                                pan += panChange
                                                if (pan.getDistance() > touchSlop) {
                                                    pastTouchSlop = true
                                                }
                                            }
                                            if (pastTouchSlop && panChange != Offset.Zero) {
                                                val currentSlide = carouselOffsetPx
                                                if (!hadMultiTouch && abs(currentSlide) > 0.5f) {
                                                    // Actively pulling adjacent page/edition from the zoomed edge
                                                    gestureUsedZoomedPull = true
                                                    val candidate = currentSlide + panChange.x
                                                    if (currentSlide < 0f) {
                                                        if (candidate < 0f) {
                                                            carouselOffsetPx = candidate.coerceIn(-pageStridePx, 0f)
                                                        } else {
                                                            carouselOffsetPx = 0f
                                                            zoomedEdgePushX = 0f
                                                            offset = clampOffset(
                                                                offset.x + candidate,
                                                                offset.y + panChange.y,
                                                                scale
                                                            )
                                                        }
                                                    } else {
                                                        if (candidate > 0f) {
                                                            carouselOffsetPx = candidate.coerceIn(0f, pageStridePx)
                                                        } else {
                                                            carouselOffsetPx = 0f
                                                            zoomedEdgePushX = 0f
                                                            offset = clampOffset(
                                                                offset.x + candidate,
                                                                offset.y + panChange.y,
                                                                scale
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    val rawX = offset.x + panChange.x
                                                    val rawY = offset.y + panChange.y
                                                    val clamped = clampOffset(rawX, rawY, scale)
                                                    val overflowX = rawX - clamped.x
                                                    offset = clamped

                                                    if (!hadMultiTouch && overflowX != 0f) {
                                                        val isHorizontalPush = abs(panChange.x) > abs(panChange.y) * 1.15f
                                                        if (overflowX < 0f && latestHasNextSlot && isHorizontalPush) {
                                                            zoomedEdgePushX += overflowX
                                                            if (zoomedEdgePushX < -edgeDeadzonePx) {
                                                                gestureUsedZoomedPull = true
                                                                carouselOffsetPx = (zoomedEdgePushX + edgeDeadzonePx)
                                                                    .coerceIn(-pageStridePx, 0f)
                                                            }
                                                        } else if (overflowX > 0f && latestHasPrevSlot && isHorizontalPush) {
                                                            zoomedEdgePushX += overflowX
                                                            if (zoomedEdgePushX > edgeDeadzonePx) {
                                                                gestureUsedZoomedPull = true
                                                                carouselOffsetPx = (zoomedEdgePushX - edgeDeadzonePx)
                                                                    .coerceIn(0f, pageStridePx)
                                                            }
                                                        } else {
                                                            // No adjacent sheet on this side: stop strictly at the paper border
                                                            zoomedEdgePushX = 0f
                                                        }
                                                    } else if (overflowX == 0f) {
                                                        zoomedEdgePushX = 0f
                                                    }
                                                }

                                                event.changes.forEach {
                                                    if (it.positionChanged()) {
                                                        it.consume()
                                                    }
                                                }
                                            }
                                        } else if (!hadMultiTouch) {
                                            totalDragX += panChange.x
                                            totalDragY += panChange.y

                                            if (singleFingerMode == ReaderSingleFingerGesture.Undecided &&
                                                (abs(totalDragX) > touchSlop || abs(totalDragY) > touchSlop)
                                            ) {
                                                singleFingerMode = if (abs(totalDragX) > abs(totalDragY) * 1.15f) {
                                                    ReaderSingleFingerGesture.HorizontalSwipe
                                                } else {
                                                    ReaderSingleFingerGesture.VerticalScroll
                                                }
                                            }

                                            when (singleFingerMode) {
                                                ReaderSingleFingerGesture.HorizontalSwipe -> {
                                                    val nextVal = carouselOffsetPx + panChange.x
                                                    carouselOffsetPx = when {
                                                        nextVal < 0f -> {
                                                            if (latestHasNextSlot) {
                                                                nextVal.coerceIn(-pageStridePx, 0f)
                                                            } else if (!latestIsViewingPaper) {
                                                                // Browse mode at newest edition: gentle rubber-band fling-back
                                                                (carouselOffsetPx + panChange.x * 0.25f)
                                                                    .coerceIn(-containerW * 0.12f, 0f)
                                                            } else {
                                                                // Reading mode on last page: strict border stop
                                                                0f
                                                            }
                                                        }
                                                        nextVal > 0f -> {
                                                            if (latestHasPrevSlot) {
                                                                nextVal.coerceIn(0f, pageStridePx)
                                                            } else if (!latestIsViewingPaper) {
                                                                // Browse mode at earliest edition: gentle rubber-band fling-back
                                                                (carouselOffsetPx + panChange.x * 0.25f)
                                                                    .coerceIn(0f, containerW * 0.12f)
                                                            } else {
                                                                // Reading mode on first page: strict border stop
                                                                0f
                                                            }
                                                        }
                                                        else -> 0f
                                                    }

                                                    event.changes.forEach {
                                                        if (it.positionChanged()) {
                                                            it.consume()
                                                        }
                                                    }
                                                }
                                                ReaderSingleFingerGesture.VerticalScroll -> {
                                                    if (panChange.y != 0f) {
                                                        offset = clampOffset(
                                                            offset.x,
                                                            offset.y + panChange.y,
                                                            scale
                                                        )
                                                        event.changes.forEach {
                                                            if (it.positionChanged()) {
                                                                it.consume()
                                                            }
                                                        }
                                                    }
                                                }
                                                ReaderSingleFingerGesture.Undecided -> Unit
                                            }
                                        }
                                    }
                                }
                            } while (!canceled && event.changes.any { it.pressed })

                            val finalOffset = carouselOffsetPx
                            if (abs(finalOffset) > 0.5f) {
                                val velocityX = velocityTracker.calculateVelocity().x
                                val commitNext: Boolean
                                val commitPrev: Boolean

                                if (gestureUsedZoomedPull || scale > 1.02f) {
                                    // Zoomed-in mode requires dragging past a deliberate distance threshold
                                    // so normal panning near the edge bounces cleanly back instead of flipping.
                                    val zoomedCommitThreshold = containerW * 0.28f
                                    commitNext = latestHasNextSlot && finalOffset <= -zoomedCommitThreshold
                                    commitPrev = latestHasPrevSlot && finalOffset >= zoomedCommitThreshold
                                } else {
                                    // Normal 1x view commits on crossing distance threshold OR a brisk flick
                                    val normalCommitThreshold = containerW * 0.24f
                                    commitNext = latestHasNextSlot && (
                                        finalOffset <= -normalCommitThreshold ||
                                            (velocityX < -flickVelocityThreshold && finalOffset < -minFlickDragPx)
                                        )
                                    commitPrev = latestHasPrevSlot && (
                                        finalOffset >= normalCommitThreshold ||
                                            (velocityX > flickVelocityThreshold && finalOffset > minFlickDragPx)
                                        )
                                }

                                when {
                                    commitNext -> {
                                        animateCarouselTo(
                                            targetOffset = -pageStridePx,
                                            initialVelocity = velocityX.coerceAtMost(0f),
                                            commitDirection = 1
                                        )
                                    }
                                    commitPrev -> {
                                        animateCarouselTo(
                                            targetOffset = pageStridePx,
                                            initialVelocity = velocityX.coerceAtLeast(0f),
                                            commitDirection = -1
                                        )
                                    }
                                    else -> {
                                        animateCarouselTo(
                                            targetOffset = 0f,
                                            initialVelocity = 0f,
                                            commitDirection = 0
                                        )
                                    }
                                }
                            }
                        }
                    }
                    .pointerInput(
                        edition.date,
                        displayedPage,
                        isViewingPaper,
                        baseWidthPx,
                        baseHeightPx,
                        containerW,
                        containerH
                    ) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                if (isCommittingCarousel || abs(carouselOffsetPx) > 1f) return@detectTapGestures
                                if (scale > 1.15f || scale < 0.96f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    val oldScale = scale
                                    val targetScale = 2.6f
                                    val zoomFactor = targetScale / oldScale
                                    val pivotX = containerW / 2f
                                    val pivotY = 0f

                                    val targetX = tapOffset.x -
                                        (tapOffset.x - offset.x - pivotX) * zoomFactor -
                                        pivotX
                                    val targetY = tapOffset.y -
                                        (tapOffset.y - offset.y - pivotY) * zoomFactor -
                                        pivotY

                                    scale = targetScale
                                    offset = clampOffset(targetX, targetY, targetScale)
                                }
                            },
                            onTap = { tapOffset ->
                                if (isCommittingCarousel || abs(carouselOffsetPx) > 1f) return@detectTapGestures
                                if (latestIsViewingPaper && scale <= 1.05f) {
                                    val leftEdgeLimit = size.width * 0.20f
                                    val rightEdgeStart = size.width * 0.80f
                                    when {
                                        tapOffset.x < leftEdgeLimit && latestCurrentPage > 1 -> {
                                            animateCarouselTo(
                                                targetOffset = pageStridePx,
                                                commitDirection = -1
                                            )
                                        }
                                        tapOffset.x > rightEdgeStart && latestCurrentPage < latestTotalPages -> {
                                            animateCarouselTo(
                                                targetOffset = -pageStridePx,
                                                commitDirection = 1
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
            ) {
                // Previous Page / Previous Edition waiting just off-screen to the left
                if (hasPrevSlot && carouselOffsetPx > 0.5f) {
                    AdjacentSheetSlot(
                        bitmap = prevPageBitmap,
                        painter = prevPreviewPainter,
                        containerW = containerW,
                        contentDescription = if (isViewingPaper) {
                            "Page ${currentPage - 1}"
                        } else {
                            "Previous Edition"
                        },
                        translationXProvider = { -pageStridePx + carouselOffsetPx }
                    )
                }

                // Active / Current Page or Front Page
                val isCurrentSheetLoading = (cachedPdfFile != null && isRenderingPdf && pageBitmap == null) ||
                    (cachedPdfFile == null && (previewState is AsyncImagePainter.State.Loading || previewState is AsyncImagePainter.State.Empty))

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x + carouselOffsetPx
                            translationY = offset.y
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (pageBitmap != null) {
                        Box(
                            modifier = Modifier
                                .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                                .size(width = baseWidthDp, height = baseHeightDp)
                        ) {
                            Image(
                                bitmap = pageBitmap!!.asImageBitmap(),
                                contentDescription = "Page $displayedPage (High-Def PDF)",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(NewsprintWhite)
                                    .testTag("hd_page_image")
                            )

                            if (highlightRects.isNotEmpty()) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("page_search_highlights_canvas")
                                ) {
                                    val padX = size.width * 0.0035f
                                    val padY = size.height * 0.002f
                                    val fill = SearchHighlightFill.copy(alpha = 0.42f)
                                    val border = SearchHighlightBorder.copy(alpha = 0.78f)
                                    val strokeWidth = 1.5.dp.toPx()
                                    val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

                                    for (rect in highlightRects) {
                                        val left = (rect.left * size.width - padX).coerceAtLeast(0f)
                                        val top = (rect.top * size.height - padY).coerceAtLeast(0f)
                                        val right = (rect.right * size.width + padX).coerceAtMost(size.width)
                                        val bottom = (rect.bottom * size.height + padY).coerceAtMost(size.height)
                                        if (right > left && bottom > top) {
                                            val boxSize = Size(right - left, bottom - top)
                                            drawRoundRect(
                                                color = fill,
                                                topLeft = Offset(left, top),
                                                size = boxSize,
                                                cornerRadius = radius
                                            )
                                            drawRoundRect(
                                                color = border,
                                                topLeft = Offset(left, top),
                                                size = boxSize,
                                                cornerRadius = radius,
                                                style = Stroke(width = strokeWidth)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (cachedPdfFile == null || displayedPage == 1) {
                        Image(
                            painter = previewPainter,
                            contentDescription = "Front Page for ${edition.date.formatShortDisplay()}",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                                .size(width = baseWidthDp, height = baseHeightDp)
                                .background(NewsprintWhite)
                                .testTag("front_page_cover_image")
                        )
                    }
                }

                // Move loading placeholder in lockstep with the active sheet during carousel slides
                if (isCurrentSheetLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = carouselOffsetPx
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        EditionImageLoadingPlaceholder()
                    }
                }

                // Next Page / Next Edition waiting just off-screen to the right
                if (hasNextSlot && carouselOffsetPx < -0.5f) {
                    AdjacentSheetSlot(
                        bitmap = nextPageBitmap,
                        painter = nextPreviewPainter,
                        containerW = containerW,
                        contentDescription = if (isViewingPaper) {
                            "Page ${currentPage + 1}"
                        } else {
                            "Next Edition"
                        },
                        translationXProvider = { pageStridePx + carouselOffsetPx }
                    )
                }
            }

            if (cachedPdfFile == null && previewState is AsyncImagePainter.State.Error) {
                Text(
                    text = "Front page preview unavailable.\nTap 'Download to read this edition' below.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }

            // Invisible Left/Right Edge Page-Turn Accessibility Zones (active only when an adjacent page exists)
            if (isViewingPaper && currentPage > 1 && scale <= 1.05f) {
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

            if (isViewingPaper && currentPage < totalPages && scale <= 1.05f) {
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

            // Dismissible search highlight pill when arriving from Search
            androidx.compose.animation.AnimatedVisibility(
                visible = !highlightQuery.isNullOrBlank() && highlightRects.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp)
            ) {
                Surface(
                    onClick = onClearHighlights,
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.9f),
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_search_highlights_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        val matchWord = if (highlightRects.size == 1) "highlight" else "highlights"
                        Text(
                            text = "${highlightRects.size} $matchWord · \"${highlightQuery.orEmpty()}\"",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search highlights",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Floating Reset Zoom Pill when zoomed in or pinched out
            androidx.compose.animation.AnimatedVisibility(
                visible = scale > 1.15f || scale < 0.96f,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Surface(
                    onClick = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reset_zoom_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.ZoomOutMap,
                            contentDescription = "Reset Zoom",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Bottom Bar:
        // - Reading Mode (after hitting button): Sliding page-number span « 1 - 10 »
        // - Browse Mode (before hitting button): Full-width Read / Download progress button
        if (isViewingPaper) {
            SlidingPageIndicatorBar(
                currentPage = currentPage,
                totalPages = totalPages,
                onSelectPage = onSelectPage,
                onPrevPage = onPrevPage,
                onNextPage = onNextPage
            )
        } else {
            ReadEditionBottomBar(
                isCached = isEditionSaved,
                hasPdf = edition.hasPdf,
                downloadProgress = downloadProgress,
                onButtonClick = onOpenPaper
            )
        }
    }
}

@Composable
private fun AdjacentSheetSlot(
    bitmap: Bitmap?,
    painter: AsyncImagePainter?,
    containerW: Float,
    contentDescription: String,
    translationXProvider: () -> Float
) {
    val density = LocalDensity.current
    val slotAspect = when {
        bitmap != null -> bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        painter != null &&
            painter.intrinsicSize.isSpecified &&
            painter.intrinsicSize.width > 0f &&
            painter.intrinsicSize.height > 0f -> {
            painter.intrinsicSize.width / painter.intrinsicSize.height
        }
        else -> 300f / 550f
    }

    val sheetWidthDp = with(density) { containerW.toDp() }
    val sheetHeightDp = with(density) { (containerW / slotAspect).toDp() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = translationXProvider()
            },
        contentAlignment = Alignment.TopCenter
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                        .size(width = sheetWidthDp, height = sheetHeightDp)
                        .background(NewsprintWhite)
                )
            }
            painter != null -> {
                val isPainterLoading = painter.state is AsyncImagePainter.State.Loading ||
                    painter.state is AsyncImagePainter.State.Empty
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NewsprintWhite),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Image(
                        painter = painter,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .wrapContentSize(align = Alignment.TopCenter, unbounded = true)
                            .size(width = sheetWidthDp, height = sheetHeightDp)
                    )
                    if (isPainterLoading) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            EditionImageLoadingPlaceholder()
                        }
                    }
                }
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NewsprintWhite),
                    contentAlignment = Alignment.Center
                ) {
                    EditionImageLoadingPlaceholder()
                }
            }
        }
    }
}

@Composable
private fun EditionImageLoadingPlaceholder() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .padding(24.dp)
            .testTag("edition_image_loading_placeholder")
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(30.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Image loading...",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
