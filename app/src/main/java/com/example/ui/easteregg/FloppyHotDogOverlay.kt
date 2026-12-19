package com.example.ui.easteregg

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

private val MustardYellowFill = Color(0xFFFCD01C)
private val MustardYellowOutline = Color(0xFF9C7200)
private val MustardYellowGloss = Color(0x99FFF7B8)

/**
 * Wraps the reader content so when the 7-tap Easter egg is enabled:
 * - Grabbing the giant floppy hot dog steals the touch gesture and lets you drag/flop it around.
 * - Swiping over squirted mustard globs wipes them clean off the screen.
 * - All other touches pass straight through to the newspaper reader underneath.
 */
@Composable
fun FloppyHotDogHost(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        Box(modifier = modifier.fillMaxSize()) {
            content()
        }
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val densityScale = density.density

        val hotDogLayers = remember { HotDogBitmapFactory.createCrudeHotDogLayers() }
        DisposableEffect(hotDogLayers) {
            onDispose {
                hotDogLayers.recycle()
            }
        }

        val simulation = remember(widthPx.toInt(), heightPx.toInt()) {
            FloppyHotDogSimulation(
                screenWidth = widthPx,
                screenHeight = heightPx,
                density = densityScale
            )
        }

        val meshPaint = remember {
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        }

        var frameTick by remember { mutableLongStateOf(0L) }

        LaunchedEffect(simulation) {
            var lastNanos = 0L
            while (true) {
                withFrameNanos { nowNanos ->
                    if (lastNanos != 0L) {
                        val dtSec = (nowNanos - lastNanos) / 1_000_000_000f
                        simulation.step(dtSec)
                    }
                    lastNanos = nowNanos
                    frameTick = nowNanos
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(simulation) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )

                        val grabbedDog = simulation.hitTestHotDog(down.position)
                        val startedOnMustard = !grabbedDog && simulation.hitTestMustardGlob(down.position)

                        if (grabbedDog) {
                            down.consume()
                            simulation.beginDrag(down.position)
                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    simulation.endDrag(System.currentTimeMillis())
                                    break
                                }
                                change.consume()
                                simulation.updateDrag(change.position, System.currentTimeMillis())
                            }
                        } else if (startedOnMustard) {
                            down.consume()
                            var lastPos = down.position
                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) break
                                change.consume()
                                simulation.wipeMustardAlong(lastPos, change.position)
                                lastPos = change.position
                            }
                        } else {
                            // Touch landed on newspaper — let reader handle it untouched,
                            // while passively wiping any mustard globs the user swipes through.
                            var lastPos = down.position
                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) break
                                if (simulation.mustardGlobs.isNotEmpty()) {
                                    simulation.wipeMustardAlong(lastPos, change.position)
                                }
                                lastPos = change.position
                            }
                        }
                    }
                }
        ) {
            // Underlying newspaper reader & chrome
            content()

            // Non-interactive 60fps overlay for sticky mustard globs, squirt particles & floppy hot dog
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("floppy_hot_dog_overlay")
                    .semantics {
                        contentDescription = "Floppy ballpark hot dog Easter egg"
                    }
            ) {
                // Subscribe draw scope to frameTick
                val tick = frameTick
                if (tick >= 0L) {
                    // 1. Sticky mustard globs on the newspaper
                    for (glob in simulation.mustardGlobs) {
                        drawMustardGlob(glob, densityScale)
                    }

                    // 2. Flying mustard squirt droplets
                    for (particle in simulation.mustardParticles) {
                        val alpha = (1f - (particle.life / particle.maxLife)).coerceIn(0f, 1f)
                        drawCircle(
                            color = MustardYellowOutline.copy(alpha = alpha),
                            radius = particle.radius + 1.5f * densityScale,
                            center = Offset(particle.x, particle.y)
                        )
                        drawCircle(
                            color = MustardYellowFill.copy(alpha = alpha),
                            radius = particle.radius,
                            center = Offset(particle.x, particle.y)
                        )
                    }

                    // 3. Floppy ballpark hot dog in 3 layers so the frankfurter pulses inside the steady bun
                    if (!hotDogLayers.isRecycled) {
                        val meshW = simulation.meshCols - 1
                        val meshH = simulation.meshRows - 1
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            nc.drawBitmapMesh(
                                hotDogLayers.backBun,
                                meshW,
                                meshH,
                                simulation.meshVerts,
                                0,
                                null,
                                0,
                                meshPaint
                            )
                            nc.drawBitmapMesh(
                                hotDogLayers.frankfurter,
                                meshW,
                                meshH,
                                simulation.dogMeshVerts,
                                0,
                                null,
                                0,
                                meshPaint
                            )
                            nc.drawBitmapMesh(
                                hotDogLayers.frontBun,
                                meshW,
                                meshH,
                                simulation.meshVerts,
                                0,
                                null,
                                0,
                                meshPaint
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMustardGlob(glob: MustardGlob, density: Float) {
    val pts = glob.spinePoints
    val widths = glob.spineWidths
    if (pts.isEmpty() || widths.isEmpty()) return

    val wipeScale = (1f - glob.wipeProgress * 0.72f).coerceIn(0.15f, 1f)
    val alpha = (1f - glob.wipeProgress * 0.85f).coerceIn(0f, 1f)
    val outlineExtra = 1.9f * density * wipeScale

    if (pts.size == 1) {
        val r = widths[0] * wipeScale
        drawCircle(
            color = MustardYellowOutline.copy(alpha = alpha * 0.88f),
            radius = r + outlineExtra,
            center = pts[0]
        )
        drawCircle(
            color = MustardYellowFill.copy(alpha = alpha),
            radius = r,
            center = pts[0]
        )
        return
    }

    // Smoothly sample the live-emitted curved spine from thin tail -> round end glob
    val totalSegments = pts.size - 1
    val subStepsPerSeg = 6
    val totalSamples = totalSegments * subStepsPerSeg

    val sampledCenters = ArrayList<Offset>(totalSamples + 1)
    val sampledRadii = FloatArray(totalSamples + 1)

    for (s in 0..totalSamples) {
        val u = s.toFloat() / totalSamples
        val segFloat = (u * totalSegments).coerceIn(0f, totalSegments.toFloat())
        val segIdx = segFloat.toInt().coerceIn(0, totalSegments - 1)
        val localT = (segFloat - segIdx).coerceIn(0f, 1f)

        val p0 = pts[(segIdx - 1).coerceAtLeast(0)]
        val p1 = pts[segIdx]
        val p2 = pts[segIdx + 1]
        val p3 = pts[(segIdx + 2).coerceAtMost(totalSegments)]

        val cx = catmullRom(p0.x, p1.x, p2.x, p3.x, localT)
        val cy = catmullRom(p0.y, p1.y, p2.y, p3.y, localT)
        sampledCenters.add(Offset(cx, cy))

        val r1 = widths[segIdx]
        val r2 = widths[segIdx + 1]
        sampledRadii[s] = (r1 + (r2 - r1) * localT) * wipeScale
    }

    // Pass 1: Crisp mustard outline along the entire thin stream and round end glob
    for (i in sampledCenters.indices) {
        drawCircle(
            color = MustardYellowOutline.copy(alpha = alpha * 0.88f),
            radius = sampledRadii[i] + outlineExtra,
            center = sampledCenters[i]
        )
    }
    for (i in 0 until sampledCenters.size - 1) {
        val w = (sampledRadii[i] + sampledRadii[i + 1]) + outlineExtra * 2f
        drawLine(
            color = MustardYellowOutline.copy(alpha = alpha * 0.88f),
            start = sampledCenters[i],
            end = sampledCenters[i + 1],
            strokeWidth = w,
            cap = StrokeCap.Round
        )
    }

    // Pass 2: Bright ballpark yellow mustard fill
    for (i in sampledCenters.indices) {
        drawCircle(
            color = MustardYellowFill.copy(alpha = alpha),
            radius = sampledRadii[i],
            center = sampledCenters[i]
        )
    }
    for (i in 0 until sampledCenters.size - 1) {
        val w = sampledRadii[i] + sampledRadii[i + 1]
        drawLine(
            color = MustardYellowFill.copy(alpha = alpha),
            start = sampledCenters[i],
            end = sampledCenters[i + 1],
            strokeWidth = w,
            cap = StrokeCap.Round
        )
    }

    // Pass 3: Subtle glossy highlight ridge along the stream + specular shine on the end glob
    if (sampledCenters.size >= 3) {
        val shinePath = Path().apply {
            val offsetAmt = 1.8f * density * wipeScale
            moveTo(sampledCenters[0].x - offsetAmt, sampledCenters[0].y - offsetAmt)
            for (i in 1 until sampledCenters.size) {
                lineTo(sampledCenters[i].x - offsetAmt, sampledCenters[i].y - offsetAmt)
            }
        }
        drawPath(
            path = shinePath,
            color = MustardYellowGloss.copy(alpha = alpha * 0.72f),
            style = Stroke(
                width = (glob.baseRadius * 0.22f * wipeScale).coerceAtLeast(1.5f * density),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }

    val endCenter = sampledCenters.last()
    val endRadius = sampledRadii.last()
    drawCircle(
        color = MustardYellowGloss.copy(alpha = alpha * 0.82f),
        radius = endRadius * 0.30f,
        center = Offset(endCenter.x - endRadius * 0.28f, endCenter.y - endRadius * 0.26f)
    )

    // Pass 4: Round smaller satellite globules around the landing puddle
    for (drop in glob.droplets) {
        val dr = drop.radius * wipeScale
        val center = Offset(drop.x, drop.y)
        drawCircle(
            color = MustardYellowOutline.copy(alpha = alpha * 0.86f),
            radius = dr + 1.4f * density * wipeScale,
            center = center
        )
        drawCircle(
            color = MustardYellowFill.copy(alpha = alpha),
            radius = dr,
            center = center
        )
        drawCircle(
            color = MustardYellowGloss.copy(alpha = alpha * 0.75f),
            radius = dr * 0.32f,
            center = Offset(center.x - dr * 0.26f, center.y - dr * 0.26f)
        )
    }
}

private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
    val t2 = t * t
    val t3 = t2 * t
    return 0.5f * (
        (2f * p1) +
            (-p0 + p2) * t +
            (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
            (-p0 + 3f * p1 - 3f * p2 + p3) * t3
        )
}
