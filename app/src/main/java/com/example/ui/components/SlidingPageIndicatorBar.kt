package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

fun computePageWindowStart(
    currentPage: Int,
    totalPages: Int,
    maxVisibleCount: Int = 10
): Int {
    if (totalPages <= 1) return 1
    val visibleCount = minOf(maxVisibleCount, totalPages)
    val anchorIndex = ((visibleCount - 1) / 2).coerceAtLeast(0)
    val maxWindowStart = (totalPages - visibleCount + 1).coerceAtLeast(1)
    return (currentPage - anchorIndex).coerceIn(1, maxWindowStart)
}

/**
 * Computes the next scroll position (in slot units, 0f..maxScroll) when the active page changes
 * from [oldPage] to [newPage], respecting manual user scrolling:
 * - If the newly selected page is not fully visible in the current viewport, smoothly snaps to
 *   the standard anchored window.
 * - If the newly selected page IS fully visible, never repositions or auto-corrects the strip
 *   unless stepping one page crosses the normal middle anchor point (where the highlight stays
 *   put and the numbers scroll underneath it).
 */
fun computeNextPageStripScrollIndex(
    currentScrollIndex: Float,
    oldPage: Int,
    newPage: Int,
    totalPages: Int,
    maxVisibleCount: Int = 10
): Float {
    val safeTotal = totalPages.coerceAtLeast(1)
    val visibleCount = minOf(maxVisibleCount, safeTotal)
    val maxScroll = (safeTotal - visibleCount).coerceAtLeast(0).toFloat()
    val clampedCurrent = currentScrollIndex.coerceIn(0f, maxScroll)
    if (maxScroll <= 0f) return 0f

    val anchorIndex = ((visibleCount - 1) / 2).coerceAtLeast(0).toFloat()
    val oldSlot = (oldPage.coerceIn(1, safeTotal) - 1).toFloat()
    val newSlot = (newPage.coerceIn(1, safeTotal) - 1).toFloat()

    val newVisualPos = newSlot - clampedCurrent
    val isFullyVisible = newVisualPos >= -0.02f && newVisualPos <= (visibleCount - 1) + 0.02f

    // Only auto-correct when the flipped page isn't fully visible on screen
    if (!isFullyVisible) {
        return (newSlot - anchorIndex).coerceIn(0f, maxScroll)
    }

    // Direct tap on an already-visible page never shifts the strip underneath the user
    val delta = newPage - oldPage
    if (abs(delta) != 1) {
        return clampedCurrent
    }

    val oldVisualPos = oldSlot - clampedCurrent

    // Stepping forward: continue naturally from current position until crossing the middle anchor
    if (delta == 1 && oldVisualPos <= anchorIndex + 0.02f && newVisualPos > anchorIndex + 0.02f) {
        return (newSlot - anchorIndex).coerceIn(0f, maxScroll)
    }

    // Stepping backward: continue naturally from current position until crossing the middle anchor
    if (delta == -1 && oldVisualPos >= anchorIndex - 0.02f && newVisualPos < anchorIndex - 0.02f) {
        return (newSlot - anchorIndex).coerceIn(0f, maxScroll)
    }

    return clampedCurrent
}

@Composable
fun SlidingPageIndicatorBar(
    currentPage: Int,
    totalPages: Int,
    onSelectPage: (Int) -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleCount: Int = 10
) {
    val safeTotal = totalPages.coerceAtLeast(1)
    val visibleCount = minOf(maxVisibleCount, safeTotal)
    val maxScrollIndex = (safeTotal - visibleCount).coerceAtLeast(0).toFloat()
    val scope = rememberCoroutineScope()

    var previousPage by remember(safeTotal) { mutableIntStateOf(currentPage) }
    val leftPulse = remember { Animatable(0f) }
    val rightPulse = remember { Animatable(0f) }

    var scrollIndex by remember(safeTotal) {
        mutableFloatStateOf((computePageWindowStart(currentPage, safeTotal, maxVisibleCount) - 1).toFloat())
    }
    var scrollAnimJob by remember(safeTotal) { mutableStateOf<Job?>(null) }

    // On page flips, pulse the corresponding boundary chevron and update scrollIndex ONLY when
    // the new page is out of view or crosses the normal anchor point.
    LaunchedEffect(currentPage, safeTotal) {
        val prev = previousPage
        if (currentPage != prev) {
            val targetScroll = computeNextPageStripScrollIndex(
                currentScrollIndex = scrollIndex,
                oldPage = prev,
                newPage = currentPage,
                totalPages = safeTotal,
                maxVisibleCount = maxVisibleCount
            )
            if (abs(targetScroll - scrollIndex) > 0.001f) {
                scrollAnimJob?.cancel()
                val startScroll = scrollIndex
                scrollAnimJob = scope.launch {
                    animate(
                        initialValue = startScroll,
                        targetValue = targetScroll,
                        animationSpec = spring(
                            stiffness = Spring.StiffnessMediumLow,
                            dampingRatio = Spring.DampingRatioNoBouncy
                        )
                    ) { value, _ ->
                        scrollIndex = value.coerceIn(0f, maxScrollIndex)
                    }
                }
            }

            if (currentPage < prev) {
                leftPulse.snapTo(0f)
                leftPulse.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing)
                )
                leftPulse.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                )
            } else if (currentPage > prev) {
                rightPulse.snapTo(0f)
                rightPulse.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing)
                )
                rightPulse.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
                )
            }
        }
        previousPage = currentPage
    }

    val animatedHighlightPageSlot by animateFloatAsState(
        targetValue = (currentPage - 1).toFloat(),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "page_highlight_slot"
    )

    val surfaceColor = MaterialTheme.colorScheme.surface
    val primaryColor = MaterialTheme.colorScheme.primary
    val subtleInk = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sliding_page_indicator_bar"),
        color = surfaceColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            HorizontalDivider(
                thickness = EditorialBarDimensions.BottomDividerThickness,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorialBarDimensions.BottomContentHeight)
                    .clipToBounds()
            ) {
                val canGoPrev = currentPage > 1
                val canGoNext = currentPage < safeTotal

                // Layer 1: Freely scrollable page-number strip inset 48dp from each edge so numbers
                // stay cleanly separated from both 48dp arrow touch zones and rest wherever scrolled.
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 48.dp)
                        .zIndex(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val density = LocalDensity.current
                    val slotWidth = maxWidth / visibleCount
                    val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
                    val markerSize = minOf(slotWidth - 2.dp, 26.dp)
                    val markerSizePx = with(density) { markerSize.toPx() }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(safeTotal, maxScrollIndex, slotWidthPx) {
                                if (maxScrollIndex <= 0f) return@pointerInput
                                val velocityTracker = VelocityTracker()
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        scrollAnimJob?.cancel()
                                        scrollAnimJob = null
                                        velocityTracker.resetTracking()
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val deltaSlots = -dragAmount / slotWidthPx
                                        scrollIndex = (scrollIndex + deltaSlots).coerceIn(0f, maxScrollIndex)
                                    },
                                    onDragEnd = {
                                        val velocityPxPerSec = velocityTracker.calculateVelocity().x
                                        val velocitySlotsPerSec = -velocityPxPerSec / slotWidthPx
                                        if (abs(velocitySlotsPerSec) > 0.35f) {
                                            val startVal = scrollIndex
                                            scrollAnimJob?.cancel()
                                            scrollAnimJob = scope.launch {
                                                animateDecay(
                                                    initialValue = startVal,
                                                    initialVelocity = velocitySlotsPerSec,
                                                    animationSpec = FloatExponentialDecaySpec(
                                                        frictionMultiplier = 2.4f
                                                    )
                                                ) { value, _ ->
                                                    val clamped = value.coerceIn(0f, maxScrollIndex)
                                                    scrollIndex = clamped
                                                    if (value != clamped) {
                                                        scrollAnimJob?.cancel()
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        velocityTracker.resetTracking()
                                    }
                                )
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        // Animated highlight marker glued to the active page number (moves off-screen if scrolled away)
                        val darkerOutlineColor = MaterialTheme.colorScheme.onPrimaryContainer
                        Box(
                            modifier = Modifier
                                .offset {
                                    val x = ((animatedHighlightPageSlot - scrollIndex) * slotWidthPx) +
                                        (slotWidthPx - markerSizePx) / 2f
                                    IntOffset(x.roundToInt(), 0)
                                }
                                .size(markerSize)
                                .clip(CircleShape)
                                .background(primaryColor)
                                .border(1.5.dp, darkerOutlineColor, CircleShape)
                                .testTag("page_highlight_marker")
                        )

                        // Freely scrollable strip of all page numbers 1..safeTotal
                        Row(
                            modifier = Modifier
                                .wrapContentWidth(align = Alignment.Start, unbounded = true)
                                .width(slotWidth * safeTotal)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = -scrollIndex * slotWidthPx
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (pageNum in 1..safeTotal) {
                                val isSelected = pageNum == currentPage
                                Box(
                                    modifier = Modifier
                                        .width(slotWidth)
                                        .fillMaxHeight()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onSelectPage(pageNum) }
                                        .testTag("page_indicator_num_$pageNum"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = pageNum.toString(),
                                        fontSize = 12.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else subtleInk,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Layer 2: Soft edge boundary curtains so scrolling numbers emerge from behind the chevrons
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(46.dp)
                        .fillMaxHeight()
                        .zIndex(2f)
                        .background(
                            Brush.horizontalGradient(
                                0.0f to surfaceColor,
                                0.72f to surfaceColor,
                                1.0f to surfaceColor.copy(alpha = 0f)
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(46.dp)
                        .fillMaxHeight()
                        .zIndex(2f)
                        .background(
                            Brush.horizontalGradient(
                                0.0f to surfaceColor.copy(alpha = 0f),
                                0.28f to surfaceColor,
                                1.0f to surfaceColor
                            )
                        )
                )

                // Layer 3: Full 48dp clickable arrow zones with chevrons brought cleanly in from screen edges
                val leftPulseVal = leftPulse.value
                val leftBaseTint = subtleInk.copy(alpha = 0.65f)
                val leftPulseTint = lerp(leftBaseTint, primaryColor, leftPulseVal * 0.48f)
                val leftAnimatedTint = leftPulseTint.copy(
                    alpha = (leftPulseTint.alpha + leftPulseVal * 0.30f).coerceIn(0f, 1f)
                )
                IconButton(
                    onClick = onPrevPage,
                    enabled = canGoPrev,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .zIndex(3f)
                        .semantics { contentDescription = "Previous Page" }
                        .testTag("page_strip_prev_arrow")
                ) {
                    DoubleChevronBoundarySymbol(
                        pointsLeft = true,
                        color = leftAnimatedTint,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(width = 14.dp, height = 25.dp)
                            .graphicsLayer {
                                val s = 1f + 0.08f * leftPulseVal
                                scaleX = s
                                scaleY = s
                            }
                    )
                }

                val rightPulseVal = rightPulse.value
                val rightBaseTint = subtleInk.copy(alpha = 0.65f)
                val rightPulseTint = lerp(rightBaseTint, primaryColor, rightPulseVal * 0.48f)
                val rightAnimatedTint = rightPulseTint.copy(
                    alpha = (rightPulseTint.alpha + rightPulseVal * 0.30f).coerceIn(0f, 1f)
                )
                IconButton(
                    onClick = onNextPage,
                    enabled = canGoNext,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .zIndex(3f)
                        .semantics { contentDescription = "Next Page" }
                        .testTag("page_strip_next_arrow")
                ) {
                    DoubleChevronBoundarySymbol(
                        pointsLeft = false,
                        color = rightAnimatedTint,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(width = 14.dp, height = 25.dp)
                            .graphicsLayer {
                                val s = 1f + 0.08f * rightPulseVal
                                scaleX = s
                                scaleY = s
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun DoubleChevronBoundarySymbol(
    pointsLeft: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokePx = 1.25.dp.toPx()
        val w = size.width
        val h = size.height
        val topY = strokePx
        val bottomY = h - strokePx
        val midY = h / 2f
        val chevronSpan = w * 0.40f
        val gap = w * 0.36f

        val strokeStyle = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )

        val path = Path().apply {
            if (pointsLeft) {
                val tip1 = strokePx
                moveTo(tip1 + chevronSpan, topY)
                lineTo(tip1, midY)
                lineTo(tip1 + chevronSpan, bottomY)

                val tip2 = tip1 + gap
                moveTo(tip2 + chevronSpan, topY)
                lineTo(tip2, midY)
                lineTo(tip2 + chevronSpan, bottomY)
            } else {
                val tip1 = w - strokePx
                moveTo(tip1 - chevronSpan, topY)
                lineTo(tip1, midY)
                lineTo(tip1 - chevronSpan, bottomY)

                val tip2 = tip1 - gap
                moveTo(tip2 - chevronSpan, topY)
                lineTo(tip2, midY)
                lineTo(tip2 - chevronSpan, bottomY)
            }
        }

        drawPath(
            path = path,
            color = color,
            style = strokeStyle
        )
    }
}
