package com.example.ui.easteregg

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Three-layer ballpark hot dog artwork deformed by the same soft-body mesh so the frankfurter
 * can visibly expand, surge, and retract inside the steady bun while pumping mustard out.
 */
data class HotDogBitmaps(
    val backBun: Bitmap,
    val frankfurter: Bitmap,
    val frontBun: Bitmap
) {
    val isRecycled: Boolean
        get() = backBun.isRecycled || frankfurter.isRecycled || frontBun.isRecycled

    fun recycle() {
        if (!backBun.isRecycled) backBun.recycle()
        if (!frankfurter.isRecycled) frankfurter.recycle()
        if (!frontBun.isRecycled) frontBun.recycle()
    }
}

/**
 * Generates charmingly crude, hand-drawn MS-Paint / Sharpie-doodle ballpark hot dog layers
 * with transparent backgrounds, designed to be deformed in real time via Canvas.drawBitmapMesh.
 */
object HotDogBitmapFactory {

    fun createCrudeHotDogLayers(width: Int = 340, height: Int = 620): HotDogBitmaps {
        val w = width.toFloat()
        val h = height.toFloat()

        val inkOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(26, 22, 18)
            style = Paint.Style.STROKE
            strokeWidth = 7.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        // Layer 1: Back half of the toasted bun (slightly crooked, crudely hand-drawn)
        val backBunBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val backCanvas = AndroidCanvas(backBunBitmap)
        val backBunFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(222, 170, 96)
            style = Paint.Style.FILL
        }
        val backBunPath = AndroidPath().apply {
            moveTo(w * 0.25f, h * 0.23f)
            cubicTo(w * 0.08f, h * 0.27f, w * 0.07f, h * 0.74f, w * 0.24f, h * 0.78f)
            quadTo(w * 0.42f, h * 0.81f, w * 0.48f, h * 0.74f)
            lineTo(w * 0.47f, h * 0.25f)
            quadTo(w * 0.37f, h * 0.20f, w * 0.25f, h * 0.23f)
            close()
        }
        backCanvas.drawPath(backBunPath, backBunFill)
        backCanvas.drawPath(backBunPath, inkOutline)

        // Layer 2: Giant ballpark frankfurter + grill marks + mustard squiggle (pulses inside the bun)
        val dogBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val dogCanvas = AndroidCanvas(dogBitmap)
        val dogFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(198, 78, 52)
            style = Paint.Style.FILL
        }
        val dogHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(95, 255, 196, 165)
            style = Paint.Style.STROKE
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
        }
        val dogShade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(65, 110, 26, 14)
            style = Paint.Style.STROKE
            strokeWidth = 16f
            strokeCap = Paint.Cap.ROUND
        }

        val dogPath = AndroidPath().apply {
            moveTo(w * 0.33f, h * 0.14f)
            cubicTo(w * 0.34f, h * 0.03f, w * 0.68f, h * 0.03f, w * 0.67f, h * 0.15f)
            cubicTo(w * 0.69f, h * 0.38f, w * 0.66f, h * 0.62f, w * 0.68f, h * 0.85f)
            cubicTo(w * 0.68f, h * 0.96f, w * 0.34f, h * 0.96f, w * 0.33f, h * 0.85f)
            cubicTo(w * 0.31f, h * 0.63f, w * 0.34f, h * 0.37f, w * 0.33f, h * 0.14f)
            close()
        }
        dogCanvas.drawPath(dogPath, dogFill)

        val shinePath = AndroidPath().apply {
            moveTo(w * 0.42f, h * 0.11f)
            cubicTo(w * 0.40f, h * 0.35f, w * 0.42f, h * 0.65f, w * 0.41f, h * 0.87f)
        }
        dogCanvas.drawPath(shinePath, dogHighlight)

        val shadePath = AndroidPath().apply {
            moveTo(w * 0.60f, h * 0.12f)
            cubicTo(w * 0.62f, h * 0.37f, w * 0.59f, h * 0.63f, w * 0.61f, h * 0.86f)
        }
        dogCanvas.drawPath(shadePath, dogShade)

        val grillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(145, 78, 22, 12)
            style = Paint.Style.STROKE
            strokeWidth = 6.5f
            strokeCap = Paint.Cap.ROUND
        }
        val grillYs = floatArrayOf(0.16f, 0.29f, 0.45f, 0.60f, 0.74f, 0.85f)
        for (gy in grillYs) {
            dogCanvas.drawLine(
                w * 0.37f,
                h * (gy + 0.02f),
                w * 0.62f,
                h * (gy - 0.02f),
                grillPaint
            )
        }

        dogCanvas.drawPath(dogPath, inkOutline)

        val dimplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(95, 30, 18)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
        }
        dogCanvas.drawArc(
            RectF(w * 0.45f, h * 0.06f, w * 0.55f, h * 0.10f),
            20f,
            140f,
            false,
            dimplePaint
        )

        // Messy ballpark yellow mustard zig-zag squiggle along the frankfurter
        val mustardOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(148, 108, 0)
            style = Paint.Style.STROKE
            strokeWidth = 22f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val mustardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(252, 208, 28)
            style = Paint.Style.STROKE
            strokeWidth = 15f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val mustardShine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(150, 255, 248, 180)
            style = Paint.Style.STROKE
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val mustardPath = AndroidPath().apply {
            moveTo(w * 0.50f, h * 0.13f)
            cubicTo(w * 0.36f, h * 0.19f, w * 0.63f, h * 0.26f, w * 0.44f, h * 0.34f)
            cubicTo(w * 0.32f, h * 0.40f, w * 0.62f, h * 0.46f, w * 0.46f, h * 0.55f)
            cubicTo(w * 0.35f, h * 0.62f, w * 0.61f, h * 0.68f, w * 0.45f, h * 0.77f)
            quadTo(w * 0.39f, h * 0.82f, w * 0.51f, h * 0.86f)
        }
        dogCanvas.drawPath(mustardPath, mustardOutline)
        dogCanvas.drawPath(mustardPath, mustardFill)
        dogCanvas.drawPath(mustardPath, mustardShine)

        // Layer 3: Front half of the toasted bun hugging the right side (stays steady while frankfurter pumps)
        val frontBunBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val frontCanvas = AndroidCanvas(frontBunBitmap)
        val frontBunFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(240, 195, 124)
            style = Paint.Style.FILL
        }
        val frontBunCrust = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(110, 196, 132, 54)
            style = Paint.Style.STROKE
            strokeWidth = 14f
            strokeCap = Paint.Cap.ROUND
        }
        val frontBunPath = AndroidPath().apply {
            moveTo(w * 0.57f, h * 0.24f)
            quadTo(w * 0.72f, h * 0.19f, w * 0.82f, h * 0.26f)
            cubicTo(w * 0.94f, h * 0.35f, w * 0.93f, h * 0.68f, w * 0.80f, h * 0.77f)
            quadTo(w * 0.69f, h * 0.82f, w * 0.56f, h * 0.76f)
            cubicTo(w * 0.61f, h * 0.60f, w * 0.60f, h * 0.40f, w * 0.57f, h * 0.24f)
            close()
        }
        frontCanvas.drawPath(frontBunPath, frontBunFill)
        frontCanvas.drawLine(w * 0.81f, h * 0.30f, w * 0.81f, h * 0.71f, frontBunCrust)
        frontCanvas.drawPath(frontBunPath, inkOutline)

        return HotDogBitmaps(
            backBun = backBunBitmap,
            frankfurter = dogBitmap,
            frontBun = frontBunBitmap
        )
    }
}

data class MustardDroplet(
    val x: Float,
    val y: Float,
    val radius: Float
)

data class MustardGlob(
    val id: Long,
    var x: Float,
    var y: Float,
    val baseRadius: Float,
    val spinePoints: MutableList<Offset>,
    val spineWidths: MutableList<Float>,
    val droplets: MutableList<MustardDroplet>,
    var isComplete: Boolean = false,
    var wipeProgress: Float = 0f
)

private data class ActiveMustardSquirt(
    var elapsed: Float = 0f,
    var nextPulseIndex: Int = 0
)

data class MustardParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val radius: Float,
    var life: Float,
    val maxLife: Float
)

private enum class SpringKind {
    HORIZONTAL,
    VERTICAL,
    SHEAR,
    BEND_HORIZ,
    BEND2_VERT,
    BEND3_VERT
}

private data class MeshSpring(
    val a: Int,
    val b: Int,
    val restLength: Float,
    val kind: SpringKind,
    val isBaseSection: Boolean,
    val isTipRow: Boolean,
    val isCenterCol: Boolean = false,
    val isHingeSpring: Boolean = false
)

/**
 * 2D Verlet soft-body physics simulation for the giant floppy ballpark hot dog,
 * plus mustard squirt particles and sticky mustard globs that stay until swiped off.
 */
class FloppyHotDogSimulation(
    private val screenWidth: Float,
    private val screenHeight: Float,
    private val density: Float
) {
    val meshCols: Int = 5
    val meshRows: Int = 9
    val vertexCount: Int = meshCols * meshRows

    val posX = FloatArray(vertexCount)
    val posY = FloatArray(vertexCount)
    private val prevX = FloatArray(vertexCount)
    private val prevY = FloatArray(vertexCount)

    // Packed [x0, y0, x1, y1, ...] arrays fed into android.graphics.Canvas.drawBitmapMesh:
    // meshVerts = steady bun halves; dogMeshVerts = frankfurter (includes pronounced pump pulse)
    val meshVerts = FloatArray(vertexCount * 2)
    val dogMeshVerts = FloatArray(vertexCount * 2)

    private val springs = mutableListOf<MeshSpring>()
    private val grabWeights = FloatArray(vertexCount)
    private val grippedRowMask = BooleanArray(meshRows)
    private val grabOffsetX = FloatArray(vertexCount)
    private val grabOffsetY = FloatArray(vertexCount)
    private val grabLocalRight = FloatArray(vertexCount)
    private val grabLocalAlong = FloatArray(vertexCount)
    private var restCellW: Float = 0f
    private var restCellH: Float = 0f

    var isDragging: Boolean = false
        private set
    var rigidity: Float = 0f
        private set
    private var grabRow: Int = 4
    private var grabTurnFreedom: Float = 0f
    private var grabPivotX: Float = 0f
    private var grabPivotY: Float = 0f
    private var grabCurrDirX: Float = 0f
    private var grabCurrDirY: Float = 1f
    private var lastDragDeltaX: Float = 0f
    private var lastDragDeltaY: Float = 0f
    private var grabPointerPos: Offset = Offset.Zero
    private var dragStartPos: Offset = Offset.Zero
    private var dragAccumulatedDist: Float = 0f
    private var squirtCharge: Float = 0f
    private var verticalStrokeDir: Int = 0
    private var verticalStrokeRun: Float = 0f
    private var lastSquirtTimeMs: Long = 0L
    private var nextGlobId: Long = 1L

    private var squirtPulseElapsed: Float = -1f
    private val squirtPulseDuration: Float = 0.64f
    val isSquirtPulsing: Boolean
        get() = squirtPulseElapsed in 0f..squirtPulseDuration

    private val random = Random(System.currentTimeMillis())

    val mustardGlobs = mutableListOf<MustardGlob>()
    val mustardParticles = mutableListOf<MustardParticle>()
    private val activeSquirts = mutableListOf<ActiveMustardSquirt>()

    init {
        initializeMesh()
    }

    private fun indexOf(col: Int, row: Int): Int = row * meshCols + col

    private fun initializeMesh() {
        val dogWidth = (screenWidth * 0.50f).coerceIn(170f * density, 260f * density)
        val dogHeight = (dogWidth * 1.82f).coerceAtMost(screenHeight * 0.54f)

        // Start near the top of the page with the rigid base (row 8) pointed upward and
        // the floppy front two-thirds (rows 0..5) hanging downward.
        val startX = (screenWidth - dogWidth) * 0.5f
        val startY = (screenHeight * 0.10f).coerceIn(62f * density, 118f * density)
        val cellW = dogWidth / (meshCols - 1)
        val cellH = dogHeight / (meshRows - 1)
        restCellW = cellW
        restCellH = cellH

        val centerCol = meshCols / 2
        val tiltRad = PI.toFloat() - 0.14f
        val centerX = startX + dogWidth * 0.5f
        val centerY = startY + dogHeight * 0.5f
        val cosT = cos(tiltRad)
        val sinT = sin(tiltRad)

        for (r in 0 until meshRows) {
            // Visible limp curve on the floppy front two-thirds right from frame 0,
            // staying cleanly within the per-joint/cumulative angular limits.
            val droopFrac = if (r <= 5) (6 - r) / 6f else 0f
            val droopCurveX = droopFrac * droopFrac * (44f * density)
            val droopDropY = droopFrac * droopFrac * (6f * density)
            val swayKick = droopFrac * (11f * density)

            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                val lx = (startX + c * cellW) - centerX
                val ly = (startY + r * cellH) - centerY
                val rx = centerX + lx * cosT - ly * sinT + droopCurveX
                val ry = centerY + lx * sinT + ly * cosT + droopDropY
                posX[i] = rx
                posY[i] = ry
                // Lively initial side-to-side swing on the hanging front end
                prevX[i] = rx - swayKick
                prevY[i] = ry
            }
        }

        springs.clear()
        for (r in 0 until meshRows) {
            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                val isBase = r >= 6
                val isTip = r <= 1
                val isCenter = c == centerCol

                if (c + 1 < meshCols) {
                    springs.add(MeshSpring(i, indexOf(c + 1, r), cellW, SpringKind.HORIZONTAL, isBase, isTip, isCenter, false))
                }
                if (r + 1 < meshRows) {
                    val vBase = r >= 6
                    val isHinge = r == 5
                    springs.add(MeshSpring(i, indexOf(c, r + 1), cellH, SpringKind.VERTICAL, vBase, isTip, isCenter, isHinge))
                }
                val diag = hypot(cellW, cellH)
                if (c + 1 < meshCols && r + 1 < meshRows) {
                    springs.add(MeshSpring(i, indexOf(c + 1, r + 1), diag, SpringKind.SHEAR, r >= 6, isTip, isCenter, r == 5))
                }
                if (c - 1 >= 0 && r + 1 < meshRows) {
                    springs.add(MeshSpring(i, indexOf(c - 1, r + 1), diag, SpringKind.SHEAR, r >= 6, isTip, isCenter, r == 5))
                }
                if (c + 2 < meshCols) {
                    springs.add(MeshSpring(i, indexOf(c + 2, r), cellW * 2f, SpringKind.BEND_HORIZ, isBase, isTip, isCenter, false))
                }
                if (r + 2 < meshRows) {
                    val isHinge = r <= 5 && (r + 2) >= 6
                    springs.add(MeshSpring(i, indexOf(c, r + 2), cellH * 2f, SpringKind.BEND2_VERT, r >= 6, isTip, isCenter, isHinge))
                }
                if (r + 3 < meshRows) {
                    val isHinge = r <= 5 && (r + 3) >= 6
                    springs.add(MeshSpring(i, indexOf(c, r + 3), cellH * 3f, SpringKind.BEND3_VERT, r >= 6, isTip, isCenter, isHinge))
                }
            }
        }

        syncPackedVertices()
    }

    private fun springStiffness(s: MeshSpring): Float {
        val r = rigidity
        val r2 = r * r
        return when (s.kind) {
            SpringKind.HORIZONTAL -> 0.96f
            SpringKind.BEND_HORIZ -> 0.72f
            SpringKind.VERTICAL -> when {
                s.isBaseSection -> 0.94f
                // Keep center spine inextensible while freeing outer edges to stretch/compress on bends
                s.isCenterCol -> 0.96f
                // Base hinge stays flexible even when the upper shaft becomes rigid
                s.isHingeSpring -> 0.08f + 0.06f * r2
                s.isTipRow -> 0.06f + 0.62f * r2
                else -> 0.09f + 0.64f * r2
            }
            SpringKind.SHEAR -> when {
                s.isBaseSection -> 0.92f
                s.isHingeSpring -> 0.10f + 0.06f * r2
                s.isTipRow -> 0.08f + 0.62f * r2
                else -> 0.11f + 0.66f * r2
            }
            SpringKind.BEND2_VERT -> when {
                s.isBaseSection -> 0.78f
                s.isHingeSpring -> 0.0f
                // Keep straight-line bend springs soft so the shaft can hold its firm upward curl
                else -> 0.0f + 0.10f * r2
            }
            SpringKind.BEND3_VERT -> when {
                s.isBaseSection -> 0.48f
                s.isHingeSpring -> 0.0f
                else -> 0.0f + 0.06f * r2
            }
        }
    }

    fun hitTestHotDog(point: Offset): Boolean {
        val hitRadius = 34f * density
        val hitRadiusSq = hitRadius * hitRadius
        // Quick bounding check
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (i in 0 until vertexCount) {
            val x = posX[i]
            val y = posY[i]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        if (point.x < minX - hitRadius || point.x > maxX + hitRadius ||
            point.y < minY - hitRadius || point.y > maxY + hitRadius
        ) {
            return false
        }
        for (i in 0 until vertexCount) {
            val dx = posX[i] - point.x
            val dy = posY[i] - point.y
            if (dx * dx + dy * dy <= hitRadiusSq) return true
        }
        return false
    }

    fun hitTestMustardGlob(point: Offset): Boolean {
        for (glob in mustardGlobs) {
            val scale = 1f - glob.wipeProgress * 0.45f
            val pts = glob.spinePoints
            if (pts.size == 1) {
                val r = glob.spineWidths[0] * scale + 18f * density
                if (hypot(point.x - pts[0].x, point.y - pts[0].y) <= r) return true
            } else {
                for (i in 0 until pts.size - 1) {
                    val r = max(glob.spineWidths[i], glob.spineWidths[i + 1]) * scale + 18f * density
                    val dist = distancePointToSegment(
                        point.x, point.y,
                        pts[i].x, pts[i].y,
                        pts[i + 1].x, pts[i + 1].y
                    )
                    if (dist <= r) return true
                }
            }
            for (drop in glob.droplets) {
                val r = drop.radius * scale + 16f * density
                if (hypot(point.x - drop.x, point.y - drop.y) <= r) return true
            }
        }
        return false
    }

    fun beginDrag(point: Offset) {
        isDragging = true
        grabPointerPos = point
        dragStartPos = point
        dragAccumulatedDist = 0f
        verticalStrokeDir = 0
        verticalStrokeRun = 0f

        grabWeights.fill(0f)
        grippedRowMask.fill(false)

        // Find the closest row under the user's finger.
        // Grabbing at the base (rows 6..8) locks the base's orientation rigidly while the tip flops freely.
        // Grabbing closer to the spurting end (rows 0..5) increases turning freedom so you can easily
        // swing & aim the hot dog around its base like a pivot.
        var closestRow = meshRows / 2
        var closestDistSq = Float.MAX_VALUE
        for (i in 0 until vertexCount) {
            val dx = posX[i] - point.x
            val dy = posY[i] - point.y
            val distSq = dx * dx + dy * dy
            if (distSq < closestDistSq) {
                closestDistSq = distSq
                closestRow = i / meshCols
            }
        }

        val centerCol = meshCols / 2
        grabRow = closestRow
        grabTurnFreedom = ((6f - closestRow) / 6f).coerceIn(0f, 1f)
        val pivotIdx = indexOf(centerCol, meshRows - 2)
        grabPivotX = posX[pivotIdx]
        grabPivotY = posY[pivotIdx]
        lastDragDeltaX = 0f
        lastDragDeltaY = 0f

        if (closestRow >= 6) {
            // Holding the base: lock all three base rows at their exact orientation so the tip flops around it
            grippedRowMask[6] = true
            grippedRowMask[7] = true
            grippedRowMask[8] = true
        } else {
            val secondRow = when (closestRow) {
                0 -> 1
                else -> {
                    val upIdx = indexOf(centerCol, closestRow - 1)
                    val downIdx = indexOf(centerCol, closestRow + 1)
                    val dUp = hypot(posX[upIdx] - point.x, posY[upIdx] - point.y)
                    val dDown = hypot(posX[downIdx] - point.x, posY[downIdx] - point.y)
                    if (dUp <= dDown) closestRow - 1 else closestRow + 1
                }
            }
            grippedRowMask[closestRow] = true
            grippedRowMask[secondRow] = true
        }

        // Capture initial local orientation frame (pointing from base -> tip) at the grabbed section
        val rPrev = max(0, closestRow - 1)
        val rNext = min(meshRows - 1, closestRow + 1)
        var dirX = posX[indexOf(centerCol, rPrev)] - posX[indexOf(centerCol, rNext)]
        var dirY = posY[indexOf(centerCol, rPrev)] - posY[indexOf(centerCol, rNext)]
        val dirLen = hypot(dirX, dirY).coerceAtLeast(0.001f)
        dirX /= dirLen
        dirY /= dirLen
        grabCurrDirX = dirX
        grabCurrDirY = dirY
        val rightX = -dirY
        val rightY = dirX

        for (r in 0 until meshRows) {
            if (!grippedRowMask[r]) continue
            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                grabWeights[i] = 1f
                val ox = posX[i] - point.x
                val oy = posY[i] - point.y
                grabOffsetX[i] = ox
                grabOffsetY[i] = oy
                grabLocalRight[i] = ox * rightX + oy * rightY
                grabLocalAlong[i] = ox * dirX + oy * dirY
            }
        }
    }

    fun updateDrag(newPos: Offset, nowMs: Long) {
        if (!isDragging) return
        val dx = newPos.x - grabPointerPos.x
        val dy = newPos.y - grabPointerPos.y
        val absDx = kotlin.math.abs(dx)
        val absDy = kotlin.math.abs(dy)
        val stepDist = hypot(dx, dy)
        dragAccumulatedDist += stepDist
        grabPointerPos = newPos
        if (stepDist > 0.5f) {
            lastDragDeltaX = dx
            lastDragDeltaY = dy
        }

        if (stepDist > 0.5f) {
            // Up-and-down motion builds rigidity & squirt charge faster than general dragging,
            // taking ~10-20s of moving around to reach full rigidity before mustard can squirt.
            val verticalDominance = (absDy / (absDx + absDy + 0.001f))
            val verticalGain = absDy * (0.40f + verticalDominance * 0.65f)
            val generalGain = absDx * 0.22f
            var motionGain = verticalGain + generalGain

            // Bonus energy on crisp up/down direction reversals
            if (absDy > absDx * 0.95f && absDy > 2.0f * density) {
                val dir = if (dy > 0f) 1 else -1
                if (verticalStrokeDir == 0 || verticalStrokeDir == dir) {
                    verticalStrokeDir = dir
                    verticalStrokeRun += absDy
                } else {
                    if (verticalStrokeRun >= 22f * density) {
                        motionGain += 65f * density
                    }
                    verticalStrokeDir = dir
                    verticalStrokeRun = absDy
                }
            }

            if (rigidity < 1f) {
                val fullRigidityEnergy = 3600f * density
                rigidity = (rigidity + motionGain / fullRigidityEnergy).coerceIn(0f, 1f)
            } else {
                // Only accumulate squirt charge once fully rigid
                squirtCharge += motionGain
            }
        }

        val chargeThreshold = 460f * density
        if (rigidity >= 0.99f && squirtCharge >= chargeThreshold && (nowMs - lastSquirtTimeMs) > 2600L) {
            squirtCharge = 0f
            squirtMustard(nowMs)
        }
    }

    fun endDrag(nowMs: Long) {
        if (!isDragging) return
        isDragging = false

        // Clamp peak fling velocity on release so tossing stays smoothly floppy
        val maxReleaseStep = 55f * density
        for (i in 0 until vertexCount) {
            val vx = posX[i] - prevX[i]
            val vy = posY[i] - prevY[i]
            val speed = hypot(vx, vy)
            if (speed > maxReleaseStep) {
                val s = maxReleaseStep / speed
                prevX[i] = posX[i] - vx * s
                prevY[i] = posY[i] - vy * s
            }
            grabWeights[i] = 0f
        }
        grippedRowMask.fill(false)
        grabTurnFreedom = 0f
        lastDragDeltaX = 0f
        lastDragDeltaY = 0f
        verticalStrokeDir = 0
        verticalStrokeRun = 0f

        val netMoveDist = hypot(
            grabPointerPos.x - dragStartPos.x,
            grabPointerPos.y - dragStartPos.y
        )
        if (dragAccumulatedDist > 75f * density || netMoveDist > 58f * density) {
            if (rigidity < 1f) {
                rigidity = (rigidity + (95f * density) / (3600f * density)).coerceIn(0f, 1f)
            } else {
                squirtCharge += 75f * density
                if (squirtCharge >= 460f * density && (nowMs - lastSquirtTimeMs) > 2600L) {
                    squirtCharge = 0f
                    squirtMustard(nowMs)
                }
            }
        }
    }

    /**
     * Wipes any mustard puddles touched along the swipe segment [from] -> [to].
     * Returns true if any puddle was wiped or modified.
     */
    fun wipeMustardAlong(from: Offset, to: Offset): Boolean {
        if (mustardGlobs.isEmpty()) return false
        val swipeLen = hypot(to.x - from.x, to.y - from.y)
        if (swipeLen < 1f) return false

        var touchedAny = false
        val iterator = mustardGlobs.iterator()
        while (iterator.hasNext()) {
            val glob = iterator.next()
            val scale = 1f - glob.wipeProgress * 0.45f
            var hit = false
            for (i in glob.spinePoints.indices) {
                val p = glob.spinePoints[i]
                val effectiveRadius = glob.spineWidths[i] * scale + 24f * density
                val dist = distancePointToSegment(p.x, p.y, from.x, from.y, to.x, to.y)
                if (dist <= effectiveRadius) {
                    hit = true
                    break
                }
            }
            if (!hit) {
                for (drop in glob.droplets) {
                    val effectiveRadius = drop.radius * scale + 22f * density
                    val dist = distancePointToSegment(drop.x, drop.y, from.x, from.y, to.x, to.y)
                    if (dist <= effectiveRadius) {
                        hit = true
                        break
                    }
                }
            }
            if (hit) {
                touchedAny = true
                glob.wipeProgress += (swipeLen / (glob.baseRadius * 2.1f)).coerceIn(0.18f, 0.72f)
                if (glob.wipeProgress >= 1f) {
                    iterator.remove()
                }
            }
        }
        return touchedAny
    }

    private fun squirtMustard(nowMs: Long) {
        lastSquirtTimeMs = nowMs
        squirtPulseElapsed = 0f
        activeSquirts.add(ActiveMustardSquirt(elapsed = 0f, nextPulseIndex = 0))
    }

    private fun advanceActiveSquirts(dt: Float) {
        if (activeSquirts.isEmpty()) return

        // Timed right as each traveling pulse wave reaches the squirting tip (strong -> medium -> weak)
        val pulseTimes = floatArrayOf(0.16f, 0.38f, 0.58f)
        val pulseStrengths = floatArrayOf(1.0f, 0.68f, 0.44f)

        val tipIdx = indexOf(meshCols / 2, 0)
        val neckIdx = indexOf(meshCols / 2, 2)
        val tipX = posX[tipIdx]
        val tipY = posY[tipIdx]
        val tipVx = (posX[tipIdx] - prevX[tipIdx]) / dt.coerceAtLeast(0.004f)
        val tipVy = (posY[tipIdx] - prevY[tipIdx]) / dt.coerceAtLeast(0.004f)
        val tipSpeed = hypot(tipVx, tipVy)

        var liveDirX = tipX - posX[neckIdx]
        var liveDirY = tipY - posY[neckIdx]
        val liveLen = hypot(liveDirX, liveDirY).coerceAtLeast(1f)
        liveDirX /= liveLen
        liveDirY /= liveLen

        val iter = activeSquirts.iterator()
        while (iter.hasNext()) {
            val squirt = iter.next()
            squirt.elapsed += dt
            while (squirt.nextPulseIndex < pulseTimes.size && squirt.elapsed >= pulseTimes[squirt.nextPulseIndex]) {
                val strength = pulseStrengths[squirt.nextPulseIndex]
                emitSplatPuddle(
                    strength = strength,
                    tipX = tipX,
                    tipY = tipY,
                    tipVx = tipVx,
                    tipVy = tipVy,
                    tipSpeed = tipSpeed,
                    liveDirX = liveDirX,
                    liveDirY = liveDirY
                )
                squirt.nextPulseIndex += 1
            }
            if (squirt.nextPulseIndex >= pulseTimes.size) {
                iter.remove()
            }
        }
    }

    private fun emitSplatPuddle(
        strength: Float,
        tipX: Float,
        tipY: Float,
        tipVx: Float,
        tipVy: Float,
        tipSpeed: Float,
        liveDirX: Float,
        liveDirY: Float
    ) {
        // Blend live tip direction with tip velocity so flicking/wiggling steers and shapes each splat
        val blendX = liveDirX * 0.72f + (tipVx / (tipSpeed + 180f * density)) * 0.58f
        val blendY = liveDirY * 0.72f + (tipVy / (tipSpeed + 180f * density)) * 0.58f
        val blendLen = hypot(blendX, blendY).coerceAtLeast(0.001f)
        val dirX = blendX / blendLen
        val dirY = blendY / blendLen
        val perpX = -dirY
        val perpY = dirX

        // Gravity effect on squirting:
        // downwardFactor = +1 (shooting straight down) -> much farther reach, longer & more spread-out stain
        // downwardFactor = -1 (shooting straight up) -> shorter reach, tighter compact splat & closer globules
        val downwardFactor = dirY.coerceIn(-1f, 1f)
        val gravityReachScale = (1.0f + downwardFactor * 0.56f).coerceIn(0.46f, 1.62f)
        val gravitySpreadScale = (1.0f + downwardFactor * 0.45f).coerceIn(0.58f, 1.55f)
        val gravityDropY = if (downwardFactor < 0f) {
            (-downwardFactor) * (16f * strength * density)
        } else {
            (1f - downwardFactor) * (12f * strength * density)
        }

        val motion = (tipSpeed / (620f * density)).coerceIn(0f, 1f)
        val baseReach = (14f + (26f + motion * 64f + random.nextFloat() * 18f) * strength) * density
        val reach = baseReach * gravityReachScale
        val lateralJitter = (random.nextFloat() - 0.5f) * (12f * density * strength * gravitySpreadScale)

        val headPt = clampToScreen(
            x = tipX + dirX * reach + perpX * lateralJitter,
            y = tipY + dirY * reach + perpY * lateralJitter + gravityDropY
        )

        // Progressively smaller puddle radii across the 3 weakening pulses (~11.5dp -> ~8dp -> ~5.3dp)
        val puddleRadius = ((10.2f + random.nextFloat() * 2.6f) * strength) * density

        val spinePoints = mutableListOf<Offset>()
        val spineWidths = mutableListOf<Float>()

        // Downward squirts stretch into longer stains even with light movement; upward squirts stay tight
        val stainStretch = (motion * 1.05f + max(0f, downwardFactor) * 0.85f) *
            (if (downwardFactor < 0f) (1f + downwardFactor * 0.42f) else 1f)

        if (stainStretch < 0.22f) {
            // Compact organic round splat puddle (especially when shooting upward or still)
            val wobbleAngle = random.nextFloat() * (2f * PI.toFloat())
            val offsetDist = puddleRadius * 0.26f
            val tailPt = clampToScreen(
                x = headPt.x - cos(wobbleAngle) * offsetDist,
                y = headPt.y - sin(wobbleAngle) * offsetDist
            )
            spinePoints.add(tailPt)
            spineWidths.add(puddleRadius * 0.86f)
            spinePoints.add(headPt)
            spineWidths.add(puddleRadius)
        } else {
            // Motion- and gravity-stretched splat stain (longer & more spread out when shooting downward)
            val splatSpan = puddleRadius * (0.80f + stainStretch * 1.25f)
            val curveAmt = ((tipVx * perpX + tipVy * perpY) / (tipSpeed + 120f * density)) * puddleRadius * 0.55f
            val stainDirX = dirX
            val stainDirY = (dirY + max(0f, downwardFactor) * 0.35f).coerceIn(-1f, 1.35f)
            val stainLen = hypot(stainDirX, stainDirY).coerceAtLeast(0.001f)
            val sdx = stainDirX / stainLen
            val sdy = stainDirY / stainLen

            val tailPt = clampToScreen(
                x = headPt.x - sdx * splatSpan - perpX * curveAmt * 0.6f,
                y = headPt.y - sdy * splatSpan - perpY * curveAmt * 0.6f
            )
            val midPt = clampToScreen(
                x = headPt.x - sdx * (splatSpan * 0.46f) + perpX * curveAmt * 0.35f,
                y = headPt.y - sdy * (splatSpan * 0.46f) + perpY * curveAmt * 0.35f
            )
            spinePoints.add(tailPt)
            spineWidths.add(puddleRadius * 0.40f)
            spinePoints.add(midPt)
            spineWidths.add(puddleRadius * 0.76f)
            spinePoints.add(headPt)
            spineWidths.add(puddleRadius)
        }

        // Small round glossy splash droplets: tighter cluster shooting upward, wider spread shooting downward
        val droplets = mutableListOf<MustardDroplet>()
        val dropCount = (1 + (strength * 2.4f).toInt() + random.nextInt(2)).coerceIn(1, 4)
        for (d in 0 until dropCount) {
            val baseAngle = kotlin.math.atan2(dirY, dirX)
            val spread = if (motion > 0.25f || downwardFactor > 0.35f) {
                (random.nextFloat() - 0.5f) * 1.8f
            } else {
                random.nextFloat() * (2f * PI.toFloat())
            }
            val angle = baseAngle + spread
            val dist = puddleRadius * (1.15f + random.nextFloat() * (0.85f + motion * 0.55f)) * gravitySpreadScale
            val dp = clampToScreen(
                x = headPt.x + cos(angle) * dist,
                y = headPt.y + sin(angle) * dist + max(0f, downwardFactor) * (4f * density)
            )
            droplets.add(
                MustardDroplet(
                    x = dp.x,
                    y = dp.y,
                    radius = ((1.8f + random.nextFloat() * 2.0f) * (0.65f + 0.35f * strength)) * density
                )
            )
        }

        if (mustardGlobs.size >= 14) {
            mustardGlobs.removeAt(0)
        }
        mustardGlobs.add(
            MustardGlob(
                id = nextGlobId++,
                x = headPt.x,
                y = headPt.y,
                baseRadius = puddleRadius,
                spinePoints = spinePoints,
                spineWidths = spineWidths,
                droplets = droplets,
                isComplete = true
            )
        )

        // Crisp flying spurt particles shooting out from the tip (gravity accelerates downward / slows upward)
        val particleCount = (3 + (strength * 4f).toInt()).coerceIn(3, 7)
        for (p in 0 until particleCount) {
            val speed = (120f + random.nextFloat() * 175f) * (0.55f + 0.45f * strength) *
                gravityReachScale.coerceIn(0.65f, 1.35f) * density
            mustardParticles.add(
                MustardParticle(
                    x = tipX,
                    y = tipY,
                    vx = dirX * speed + tipVx * 0.30f + (random.nextFloat() - 0.5f) * 65f * density,
                    vy = dirY * speed + tipVy * 0.30f + (random.nextFloat() - 0.5f) * 65f * density,
                    radius = ((1.8f + random.nextFloat() * 2.2f) * (0.6f + 0.4f * strength)) * density,
                    life = 0f,
                    maxLife = 0.11f + 0.08f * strength
                )
            )
        }
    }

    private fun clampToScreen(x: Float, y: Float): Offset {
        val marginX = 28f * density
        val marginTop = 60f * density
        val marginBottom = 68f * density
        return Offset(
            x = x.coerceIn(marginX, max(marginX + 1f, screenWidth - marginX)),
            y = y.coerceIn(marginTop, max(marginTop + 1f, screenHeight - marginBottom))
        )
    }

    fun step(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0.004f, 0.025f)
        val dtSq = dt * dt

        if (squirtPulseElapsed >= 0f) {
            squirtPulseElapsed += dt
            if (squirtPulseElapsed > squirtPulseDuration) {
                squirtPulseElapsed = -1f
            }
        }

        if (!isDragging) {
            if (squirtCharge > 0f) {
                squirtCharge = max(0f, squirtCharge - 18f * density * dt)
            }
            if (rigidity > 0f && activeSquirts.isEmpty()) {
                // Very slow idle softening when left completely untouched
                rigidity = max(0f, rigidity - 0.012f * dt)
            }
        }

        // Front two-thirds (rows 0..5) experience downward gravity (never pulling the base itself)
        // so it hangs limp & flops side-to-side when pointed down and droops sharply when horizontal.
        // As rigidity reaches 1.0, the upper shaft (rows 0..4) stays firm and slightly curled upward
        // out of the bun while the base hinge (row 5) retains lively floppy bounce.
        val r2 = rigidity * rigidity
        val gravityScale = 1f - 0.52f * r2
        val baseFrontGravity = (if (isDragging) 3000f else 2600f) * density * gravityScale
        val upwardCurveStrength = ((rigidity - 0.35f) / 0.65f).coerceIn(0f, 1f).let { it * it }

        val centerCol = meshCols / 2

        // Orientation turning when grabbing closer to the spurting tip (after a tiny drag deadzone
        // so simply tapping/holding doesn't suddenly twitch the base):
        // smoothly rotate the held front grip and pivot the anchored base (rows 6..8) around the
        // fixed pivot point (only dragging the pivot along when pulled beyond the hot dog's reach).
        // When grabbing the base (grabTurnFreedom == 0), orientation stays strictly locked while the tip flops.
        if (isDragging && grabTurnFreedom > 0.01f && dragAccumulatedDist > 4f * density) {
            val pivotIdx = indexOf(centerCol, meshRows - 2)
            val maxReach = (meshRows - 2 - grabRow).coerceAtLeast(1) * restCellH * 1.02f
            val toPtrX = grabPointerPos.x - grabPivotX
            val toPtrY = grabPointerPos.y - grabPivotY
            val ptrDist = hypot(toPtrX, toPtrY)
            if (ptrDist > maxReach && ptrDist > 1f) {
                val pull = ptrDist - maxReach
                grabPivotX += (toPtrX / ptrDist) * pull
                grabPivotY += (toPtrY / ptrDist) * pull
            }

            var aimX = grabPointerPos.x - grabPivotX
            var aimY = grabPointerPos.y - grabPivotY
            val aimDist = hypot(aimX, aimY)
            if (aimDist > restCellH * 0.9f) {
                aimX /= aimDist
                aimY /= aimDist
            } else {
                val moveLen = hypot(lastDragDeltaX, lastDragDeltaY)
                if (moveLen > 0.5f) {
                    aimX = lastDragDeltaX / moveLen
                    aimY = lastDragDeltaY / moveLen
                } else {
                    aimX = grabCurrDirX
                    aimY = grabCurrDirY
                }
            }

            val tf = grabTurnFreedom
            val tf2 = tf * tf
            val gripTurnAlpha = 1f - exp(-(4f * tf + 28f * tf2) * dt)
            val gripDot = (grabCurrDirX * aimX + grabCurrDirY * aimY).coerceIn(-1f, 1f)
            val gripCross = grabCurrDirX * aimY - grabCurrDirY * aimX
            var gripAngleDelta = kotlin.math.atan2(gripCross, gripDot)
            if (gripDot < -0.96f && kotlin.math.abs(gripCross) < 0.08f) {
                val sideHint = lastDragDeltaX * (-grabCurrDirY) + lastDragDeltaY * grabCurrDirX
                gripAngleDelta = if (sideHint >= 0f) PI.toFloat() else -PI.toFloat()
            }
            val stepGripAngle = gripAngleDelta * gripTurnAlpha
            if (kotlin.math.abs(stepGripAngle) > 0.0001f) {
                val cA = cos(stepGripAngle)
                val sA = sin(stepGripAngle)
                val nx = grabCurrDirX * cA - grabCurrDirY * sA
                val ny = grabCurrDirX * sA + grabCurrDirY * cA
                val nLen = hypot(nx, ny).coerceAtLeast(0.001f)
                grabCurrDirX = nx / nLen
                grabCurrDirY = ny / nLen
            }

            if (tf > 0.15f && aimDist > restCellH * 1.15f) {
                // Keep row 7 smoothly tethered to the anchored pivot so turning never pushes the base downward
                val pivotPullX = (grabPivotX - posX[pivotIdx]) * (0.35f * tf2)
                val pivotPullY = (grabPivotY - posY[pivotIdx]) * (0.35f * tf2)
                for (r in 6 until meshRows) {
                    if (grippedRowMask[r]) continue
                    for (c in 0 until meshCols) {
                        val idx = indexOf(c, r)
                        posX[idx] += pivotPullX
                        posY[idx] += pivotPullY
                        prevX[idx] += pivotPullX
                        prevY[idx] += pivotPullY
                    }
                }

                val pivotX = posX[pivotIdx]
                val pivotY = posY[pivotIdx]
                val baseTopIdx = indexOf(centerCol, 6)
                val baseBotIdx = indexOf(centerCol, meshRows - 1)
                var baseDirX = posX[baseTopIdx] - posX[baseBotIdx]
                var baseDirY = posY[baseTopIdx] - posY[baseBotIdx]
                val baseLen = hypot(baseDirX, baseDirY).coerceAtLeast(0.001f)
                baseDirX /= baseLen
                baseDirY /= baseLen

                val baseDot = (baseDirX * aimX + baseDirY * aimY).coerceIn(-1f, 1f)
                val baseCross = baseDirX * aimY - baseDirY * aimX
                val baseAngleDelta = kotlin.math.atan2(baseCross, baseDot)
                val baseTurnAlpha = 1f - exp(-(18f * tf2) * dt)
                val stepBaseAngle = baseAngleDelta * baseTurnAlpha

                if (kotlin.math.abs(stepBaseAngle) > 0.0001f) {
                    val cB = cos(stepBaseAngle)
                    val sB = sin(stepBaseAngle)
                    for (r in 6 until meshRows) {
                        if (grippedRowMask[r]) continue
                        for (c in 0 until meshCols) {
                            val idx = indexOf(c, r)
                            val rx = posX[idx] - pivotX
                            val ry = posY[idx] - pivotY
                            posX[idx] = pivotX + rx * cB - ry * sB
                            posY[idx] = pivotY + rx * sB + ry * cB

                            val prx = prevX[idx] - pivotX
                            val pry = prevY[idx] - pivotY
                            prevX[idx] = pivotX + prx * cB - pry * sB
                            prevY[idx] = pivotY + prx * sB + pry * cB
                        }
                    }
                }
            }
        }

        val spineTipIdx = indexOf(centerCol, 0)
        val spineBaseIdx = indexOf(centerCol, meshRows - 1)
        var spineTx = posX[spineBaseIdx] - posX[spineTipIdx]
        var spineTy = posY[spineBaseIdx] - posY[spineTipIdx]
        val spineLen = hypot(spineTx, spineTy).coerceAtLeast(1f)
        spineTx /= spineLen
        spineTy /= spineLen
        // Component of world-up (0, -1) perpendicular to spine axis: max when horizontal, 0 when vertical
        val upPerpX = spineTx * spineTy
        val upPerpY = -(spineTx * spineTx)

        val maxStepVelocity = 26f * density
        for (r in 0 until meshRows) {
            val isBaseRow = r >= 6
            val isTipRow = r <= 2
            val isHingeRow = r == 5
            val rowDamping = when {
                isDragging && isBaseRow && !grippedRowMask[r] -> 0.960f - 0.42f * grabTurnFreedom
                isDragging && isHingeRow -> 0.972f
                isDragging && isTipRow -> 0.972f
                isDragging -> 0.962f
                isBaseRow -> 0.55f // Base stays strictly anchored where placed (zero gravity pull)
                isHingeRow -> 0.964f // Base hinge keeps lively floppy bounce even when shaft is rigid
                isTipRow -> 0.968f // Lively rubbery whip & swing on the floppy tip
                else -> 0.955f
            }
            val droopWeight = if (r <= 5) 0.75f + 0.50f * ((6 - r) / 6f) else 1f
            val rowGravityY = when {
                // Never apply gravity to the rigid base (rows 6..8) — only pull the floppy section
                isBaseRow -> 0f
                // When steering/pivoting from near the tip, don't pull the unheld rear down beneath the base
                isDragging && r > grabRow && grabTurnFreedom > 0.25f -> 0f
                isDragging && r > grabRow -> baseFrontGravity * droopWeight * (1f - 0.82f * grabTurnFreedom)
                else -> baseFrontGravity * droopWeight
            }
            val tipWeight = if (r <= 4) ((5 - r) / 5f).let { it * it } else 0f
            val curveAccel = upwardCurveStrength * tipWeight * (2100f * density)

            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                val x = posX[i]
                val y = posY[i]
                if (isDragging && grabWeights[i] >= 0.99f) {
                    prevX[i] = x
                    prevY[i] = y
                } else {
                    var vx = (x - prevX[i]) * rowDamping
                    var vy = (y - prevY[i]) * rowDamping
                    val speed = hypot(vx, vy)
                    if (speed > maxStepVelocity) {
                        val s = maxStepVelocity / speed
                        vx *= s
                        vy *= s
                    }
                    prevX[i] = x
                    prevY[i] = y
                    posX[i] = x + vx + (upPerpX * curveAccel) * dtSq
                    posY[i] = y + vy + (rowGravityY + upPerpY * curveAccel) * dtSq
                }
            }
        }

        // Constraint relaxation passes: held grip & base stay rigid while unheld front flops & droops
        val wallPad = 8f * density

        repeat(8) {
            if (isDragging) {
                applyRigidGrip(wallPad)
            }

            // Relax spring constraints (held vertices and resting base stay fixed so gravity on the
            // floppy section never pulls the whole hot dog across the page)
            for (s in springs) {
                val rowA = s.a / meshCols
                val rowB = s.b / meshCols
                val wa = when {
                    isDragging && grabWeights[s.a] >= 0.99f -> 0f
                    !isDragging && rowA >= 6 -> 0f
                    isDragging && grabTurnFreedom > 0.10f && rowA >= 7 -> 1f - 0.85f * grabTurnFreedom
                    isDragging && grabTurnFreedom > 0.10f && rowA == 6 -> 1f - 0.40f * grabTurnFreedom
                    else -> 1f
                }
                val wb = when {
                    isDragging && grabWeights[s.b] >= 0.99f -> 0f
                    !isDragging && rowB >= 6 -> 0f
                    isDragging && grabTurnFreedom > 0.10f && rowB >= 7 -> 1f - 0.85f * grabTurnFreedom
                    isDragging && grabTurnFreedom > 0.10f && rowB == 6 -> 1f - 0.40f * grabTurnFreedom
                    else -> 1f
                }
                val wSum = wa + wb
                if (wSum <= 0f) continue

                val dx = posX[s.b] - posX[s.a]
                val dy = posY[s.b] - posY[s.a]
                val dist = hypot(dx, dy)
                if (dist > 0.0001f) {
                    val diff = ((dist - s.restLength) / dist) * springStiffness(s)
                    val corrX = dx * diff
                    val corrY = dy * diff
                    posX[s.a] += corrX * (wa / wSum)
                    posY[s.a] += corrY * (wa / wSum)
                    posX[s.b] -= corrX * (wb / wSum)
                    posY[s.b] -= corrY * (wb / wSum)
                }
            }

            // Prevent sharp hairpin folds and cross-section inversion on unheld rows
            enforceAntiFoldAndOrientation()

            // Edge walls: allow non-squirting base end (rows 6..8) partial off-screen overhang
            // while front & squirting end hit the screen borders and flop against them.
            for (r in 0 until meshRows) {
                if (isDragging && grippedRowMask[r]) continue
                val margin = rowWallMargin(r, wallPad)
                val minX = margin
                val maxX = (screenWidth - margin).coerceAtLeast(minX + 1f)
                val minY = margin
                val maxY = (screenHeight - margin).coerceAtLeast(minY + 1f)

                for (c in 0 until meshCols) {
                    val i = indexOf(c, r)
                    if (posX[i] < minX) posX[i] = minX
                    if (posX[i] > maxX) posX[i] = maxX
                    if (posY[i] < minY) posY[i] = minY
                    if (posY[i] > maxY) posY[i] = maxY
                }
            }
        }

        // Clamp post-constraint Verlet velocity so hard snaps or walls never inject wrap-inducing energy
        val maxPostStep = 30f * density
        for (i in 0 until vertexCount) {
            if (isDragging && grabWeights[i] >= 0.99f) continue
            val vx = posX[i] - prevX[i]
            val vy = posY[i] - prevY[i]
            val speed = hypot(vx, vy)
            if (speed > maxPostStep) {
                val s = maxPostStep / speed
                prevX[i] = posX[i] - vx * s
                prevY[i] = posY[i] - vy * s
            }
        }

        // Advance active physics-driven mustard squirts following live hot dog wiggle/motion
        advanceActiveSquirts(dt)

        // Step flying mustard squirt particles under downward gravity
        val pIter = mustardParticles.iterator()
        while (pIter.hasNext()) {
            val p = pIter.next()
            p.life += dt
            if (p.life >= p.maxLife) {
                pIter.remove()
            } else {
                p.vy += 680f * density * dt
                p.x += p.vx * dt
                p.y += p.vy * dt
            }
        }

        syncPackedVertices()
    }

    private fun rowWallMargin(row: Int, wallPad: Float): Float = when (row) {
        meshRows - 1 -> -(restCellH * 2.40f)
        meshRows - 2 -> -(restCellH * 1.55f)
        meshRows - 3 -> -(restCellH * 0.70f)
        else -> wallPad
    }

    private fun applyRigidGrip(wallPad: Float) {
        // Compute a single group translation clamp so the held band stays 100% rigid even at screen walls.
        // When grabbing the base (grabTurnFreedom == 0), orientation stays fixed; closer to the spurting tip,
        // the held frame rotates smoothly around the base pivot.
        val rightX = -grabCurrDirY
        val rightY = grabCurrDirX
        var shiftMinX = 0f
        var shiftMaxX = 0f
        var shiftMinY = 0f
        var shiftMaxY = 0f

        for (r in 0 until meshRows) {
            if (!grippedRowMask[r]) continue
            val margin = rowWallMargin(r, wallPad)
            val minX = margin
            val maxX = (screenWidth - margin).coerceAtLeast(minX + 1f)
            val minY = margin
            val maxY = (screenHeight - margin).coerceAtLeast(minY + 1f)

            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                val tx = grabPointerPos.x + rightX * grabLocalRight[i] + grabCurrDirX * grabLocalAlong[i]
                val ty = grabPointerPos.y + rightY * grabLocalRight[i] + grabCurrDirY * grabLocalAlong[i]
                if (tx < minX) shiftMinX = max(shiftMinX, minX - tx)
                if (tx > maxX) shiftMaxX = min(shiftMaxX, maxX - tx)
                if (ty < minY) shiftMinY = max(shiftMinY, minY - ty)
                if (ty > maxY) shiftMaxY = min(shiftMaxY, maxY - ty)
            }
        }

        val shiftX = shiftMinX + shiftMaxX
        val shiftY = shiftMinY + shiftMaxY

        for (r in 0 until meshRows) {
            if (!grippedRowMask[r]) continue
            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                posX[i] = grabPointerPos.x + rightX * grabLocalRight[i] + grabCurrDirX * grabLocalAlong[i] + shiftX
                posY[i] = grabPointerPos.y + rightY * grabLocalRight[i] + grabCurrDirY * grabLocalAlong[i] + shiftY
            }
        }
    }

    private fun enforceAntiFoldAndOrientation() {
        val centerCol = meshCols / 2

        // 1. Hard geometric spine angle clamping walking outward from the anchor row.
        // - When floppy (rigidity == 0): all front joints (r = 1..5) droop freely up to ~105° total.
        // - When rigid (rigidity == 1): the upper shaft & tip out of the bun (r = 1..4) stay firm with
        //   a slight upward curl (~28° total when horizontal), while the hinge at the base where the
        //   floppiness begins (r = 5) stays bouncy and floppy (±22°).
        val anchorRow = if (isDragging) grabRow.coerceIn(0, meshRows - 1) else (meshRows - 2)
        val degToRad = (PI.toFloat() / 180f)
        val r2 = rigidity * rigidity
        val maxCumulativeRad = (98f - 46f * r2) * degToRad

        fun maxJointFlexRad(jointRow: Int): Float = when {
            jointRow >= 6 -> 6f * degToRad
            // Base hinge stays floppy even when the rest of the shaft is fully rigid!
            jointRow == 5 -> (22f - 2f * r2) * degToRad
            jointRow == 4 -> (21f - 17f * r2) * degToRad
            jointRow == 3 -> (21f - 17f * r2) * degToRad
            jointRow == 2 -> (22f - 18f * r2) * degToRad
            else -> (22f - 17.5f * r2) * degToRad
        }

        // Desired slight upward curl angle per joint on the front shaft sticking out of the bun
        // (max when horizontal, smoothly zero when hanging straight up or down).
        fun targetCurlRad(jointRow: Int, refX: Float, reverseWalk: Boolean): Float {
            if (jointRow >= 5 || r2 < 0.02f) return 0f
            val baseDeg = when (jointRow) {
                4 -> 4.0f
                3 -> 6.0f
                2 -> 8.0f
                else -> 10.0f
            }
            val horizFactor = kotlin.math.abs(refX).coerceIn(0f, 1f)
            val upSign = if (reverseWalk) {
                if (refX >= 0f) 1f else -1f
            } else {
                if (refX >= 0f) -1f else 1f
            }
            return upSign * horizFactor * (baseDeg * r2) * degToRad
        }

        // Reference base direction pointing from base (row 8) -> front (row 6).
        // When grabbing near the tip to steer/pivot around the base, align the cumulative
        // reference with the held direction so the chain stays curve-limited without fighting the turn.
        val bTop = indexOf(centerCol, 6)
        val bBot = indexOf(centerCol, meshRows - 1)
        var baseDirX = posX[bTop] - posX[bBot]
        var baseDirY = posY[bTop] - posY[bBot]
        val baseDirLen = hypot(baseDirX, baseDirY).coerceAtLeast(0.001f)
        baseDirX /= baseDirLen
        baseDirY /= baseDirLen

        val cumRefX: Float
        val cumRefY: Float
        if (isDragging && grabTurnFreedom > 0.15f) {
            cumRefX = grabCurrDirX
            cumRefY = grabCurrDirY
        } else {
            cumRefX = baseDirX
            cumRefY = baseDirY
        }

        // Walk toward the tip (r = anchorRow - 1 down to 0)
        for (r in (anchorRow - 1) downTo 0) {
            if (isDragging && grippedRowMask[r]) continue
            val iCurr = indexOf(centerCol, r)
            val iPrev = indexOf(centerCol, r + 1)

            val segX = posX[iCurr] - posX[iPrev]
            val segY = posY[iCurr] - posY[iPrev]
            val segLen = hypot(segX, segY).coerceAtLeast(0.001f)
            var dirX = segX / segLen
            var dirY = segY / segLen

            // Clamp joint bend angle around its target upward curl relative to (r+2 -> r+1)
            if (r + 2 < meshRows) {
                val iPrev2 = indexOf(centerCol, r + 2)
                val rxRaw = posX[iPrev] - posX[iPrev2]
                val ryRaw = posY[iPrev] - posY[iPrev2]
                val rLen = hypot(rxRaw, ryRaw).coerceAtLeast(0.001f)
                val refX = rxRaw / rLen
                val refY = ryRaw / rLen
                val targetAngle = targetCurlRad(r + 1, refX, reverseWalk = false)
                val flex = maxJointFlexRad(r + 1)
                val clampedLocal = clampVectorAngleRange(refX, refY, dirX, dirY, targetAngle - flex, targetAngle + flex)
                dirX = clampedLocal.x
                dirY = clampedLocal.y
            }

            // Clamp cumulative bend angle relative to the reference axis so it can NEVER curl into a loop
            val clampedCum = clampVectorAngle(cumRefX, cumRefY, dirX, dirY, maxCumulativeRad)
            dirX = clampedCum.x
            dirY = clampedCum.y

            val targetX = posX[iPrev] + dirX * restCellH
            val targetY = posY[iPrev] + dirY * restCellH
            val shiftX = targetX - posX[iCurr]
            val shiftY = targetY - posY[iCurr]
            for (c in 0 until meshCols) {
                val idx = indexOf(c, r)
                posX[idx] += shiftX
                posY[idx] += shiftY
            }
        }

        // Walk toward the base (r = anchorRow + 1 up to meshRows - 1) when grabbing ahead of the base
        for (r in (anchorRow + 1) until meshRows) {
            if (isDragging && grippedRowMask[r]) continue
            val iCurr = indexOf(centerCol, r)
            val iPrev = indexOf(centerCol, r - 1)

            val segX = posX[iCurr] - posX[iPrev]
            val segY = posY[iCurr] - posY[iPrev]
            val segLen = hypot(segX, segY).coerceAtLeast(0.001f)
            var dirX = segX / segLen
            var dirY = segY / segLen

            if (r - 2 >= 0) {
                val iPrev2 = indexOf(centerCol, r - 2)
                val rxRaw = posX[iPrev] - posX[iPrev2]
                val ryRaw = posY[iPrev] - posY[iPrev2]
                val rLen = hypot(rxRaw, ryRaw).coerceAtLeast(0.001f)
                val refX = rxRaw / rLen
                val refY = ryRaw / rLen
                val targetAngle = targetCurlRad(r - 1, refX, reverseWalk = true)
                val flex = maxJointFlexRad(r - 1)
                val clampedLocal = clampVectorAngleRange(refX, refY, dirX, dirY, targetAngle - flex, targetAngle + flex)
                dirX = clampedLocal.x
                dirY = clampedLocal.y
            }

            // Clamp cumulative angle relative to -cumRef (tip -> base)
            val clampedCum = clampVectorAngle(-cumRefX, -cumRefY, dirX, dirY, maxCumulativeRad)
            dirX = clampedCum.x
            dirY = clampedCum.y

            val targetX = posX[iPrev] + dirX * restCellH
            val targetY = posY[iPrev] + dirY * restCellH
            val shiftX = targetX - posX[iCurr]
            val shiftY = targetY - posY[iCurr]
            for (c in 0 until meshCols) {
                val idx = indexOf(c, r)
                posX[idx] += shiftX
                posY[idx] += shiftY
            }
        }

        // 2. Cross-section orientation: keep unheld columns cleanly aligned perpendicular to spine tangent
        // so the artwork never twists, pinches, or folds across its width.
        for (r in 0 until meshRows) {
            if (isDragging && grippedRowMask[r]) continue
            val rPrev = max(0, r - 1)
            val rNext = min(meshRows - 1, r + 1)
            val iCenter = indexOf(centerCol, r)
            val cx = posX[iCenter]
            val cy = posY[iCenter]

            var tx = posX[indexOf(centerCol, rNext)] - posX[indexOf(centerCol, rPrev)]
            var ty = posY[indexOf(centerCol, rNext)] - posY[indexOf(centerCol, rPrev)]
            val tLen = hypot(tx, ty)
            if (tLen < 0.001f) continue
            tx /= tLen
            ty /= tLen

            val rightX = ty
            val rightY = -tx

            for (c in 0 until meshCols) {
                if (c == centerCol) continue
                val i = indexOf(c, r)
                val colOffset = (c - centerCol) * restCellW
                val idealX = cx + rightX * colOffset
                val idealY = cy + rightY * colOffset
                posX[i] += (idealX - posX[i]) * 0.72f
                posY[i] += (idealY - posY[i]) * 0.72f
            }
        }
    }

    private fun clampVectorAngle(
        refX: Float,
        refY: Float,
        vecX: Float,
        vecY: Float,
        maxAngleRad: Float
    ): Offset = clampVectorAngleRange(refX, refY, vecX, vecY, -maxAngleRad, maxAngleRad)

    private fun clampVectorAngleRange(
        refX: Float,
        refY: Float,
        vecX: Float,
        vecY: Float,
        minAngleRad: Float,
        maxAngleRad: Float
    ): Offset {
        val refLen = hypot(refX, refY).coerceAtLeast(0.0001f)
        val rx = refX / refLen
        val ry = refY / refLen
        val vecLen = hypot(vecX, vecY).coerceAtLeast(0.0001f)
        val vx = vecX / vecLen
        val vy = vecY / vecLen
        val dot = (rx * vx + ry * vy).coerceIn(-1f, 1f)
        val cross = rx * vy - ry * vx
        val angle = kotlin.math.atan2(cross, dot)
        if (angle in minAngleRad..maxAngleRad) {
            return Offset(vx, vy)
        }
        val clamped = angle.coerceIn(minAngleRad, maxAngleRad)
        val c = cos(clamped)
        val s = sin(clamped)
        return Offset(rx * c - ry * s, rx * s + ry * c)
    }

    private fun syncPackedVertices() {
        // Bun halves always track the clean base physics mesh (steady while frankfurter pumps)
        for (i in 0 until vertexCount) {
            meshVerts[i * 2] = posX[i]
            meshVerts[i * 2 + 1] = posY[i]
        }

        val pulseTime = squirtPulseElapsed
        if (pulseTime < 0f || pulseTime > squirtPulseDuration) {
            for (i in 0 until vertexCount) {
                dogMeshVerts[i * 2] = posX[i]
                dogMeshVerts[i * 2 + 1] = posY[i]
            }
            return
        }

        // Distinct traveling pulse wave on ONLY the frankfurter layer:
        // Starts about a third of the way up from the base (rowFrac = 0.68) and travels all the way
        // to the squirting tip (rowFrac = 0.0) across 3 weakening beats synced with the 3 splat puddles.
        val centerCol = meshCols / 2
        val denom = (meshRows - 1).coerceAtLeast(1).toFloat()

        val wavePhase: Float
        val waveAmp: Float
        when {
            pulseTime < 0.24f -> {
                wavePhase = pulseTime / 0.24f
                waveAmp = 1.0f
            }
            pulseTime < 0.45f -> {
                wavePhase = (pulseTime - 0.24f) / 0.21f
                waveAmp = 0.68f
            }
            else -> {
                wavePhase = ((pulseTime - 0.45f) / 0.19f).coerceIn(0f, 1f)
                waveAmp = 0.44f
            }
        }

        // Smooth fade-in near 1/3 up and brisk pop-out right as the crest reaches the squirting tip
        val fadeIn = (wavePhase / 0.16f).coerceIn(0f, 1f)
        val fadeOut = ((1f - wavePhase) / 0.18f).coerceIn(0f, 1f)
        val envelope = fadeIn * fadeOut * waveAmp

        // Crest sweeps smoothly from ~1/3 up from the bottom (rowFrac 0.68) -> squirting tip (rowFrac 0.0)
        val travelT = (wavePhase / 0.80f).coerceIn(0f, 1f)
        val crestRowFrac = 0.68f * (1f - travelT)

        // Crisp forward tip surge & quick retract right as each traveling pulse hits the tip (0.60..1.0)
        val tipPop = when {
            wavePhase < 0.56f -> 0f
            wavePhase < 0.80f -> sin(((wavePhase - 0.56f) / 0.24f) * PI.toFloat())
            else -> -0.38f * sin(((wavePhase - 0.80f) / 0.20f) * PI.toFloat())
        }

        for (r in 0 until meshRows) {
            val rowFrac = r / denom // 0f = squirting tip, 1f = non-squirting bottom end
            val iCenter = indexOf(centerCol, r)
            val cx = posX[iCenter]
            val cy = posY[iCenter]

            val rPrev = max(0, r - 1)
            val rNext = min(meshRows - 1, r + 1)
            var tx = posX[indexOf(centerCol, rNext)] - posX[indexOf(centerCol, rPrev)]
            var ty = posY[indexOf(centerCol, rNext)] - posY[indexOf(centerCol, rPrev)]
            val tLen = hypot(tx, ty).coerceAtLeast(0.001f)
            tx /= tLen
            ty /= tLen

            // Focused swelling ring traveling up the frankfurter with a trailing squeeze right behind it
            val dBulge = (rowFrac - crestRowFrac) / 0.14f
            val bulge = exp(-(dBulge * dBulge))
            val dPinch = (rowFrac - (crestRowFrac + 0.17f)) / 0.13f
            val pinch = exp(-(dPinch * dPinch))
            val radialScale = 1f + envelope * (0.36f * bulge - 0.13f * pinch)

            // Localized forward pump & retract near the tip right when the wave arrives
            val tipWeight = ((0.42f - rowFrac) / 0.42f).coerceIn(0f, 1f).let { it * it }
            val axialSlide = waveAmp * tipPop * tipWeight * (11.5f * density)
            val shiftX = -tx * axialSlide
            val shiftY = -ty * axialSlide

            for (c in 0 until meshCols) {
                val i = indexOf(c, r)
                dogMeshVerts[i * 2] = cx + (posX[i] - cx) * radialScale + shiftX
                dogMeshVerts[i * 2 + 1] = cy + (posY[i] - cy) * radialScale + shiftY
            }
        }
    }

    private fun distancePointToSegment(
        px: Float,
        py: Float,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float
    ): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 0.0001f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = x1 + t * dx
        val projY = y1 + t * dy
        return hypot(px - projX, py - projY)
    }
}
