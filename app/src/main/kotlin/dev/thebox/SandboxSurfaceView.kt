package dev.thebox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import dev.thebox.core.MaterialRegistry
import dev.thebox.core.MaterialState
import dev.thebox.core.MaterialPhase
import dev.thebox.core.PlacementRules
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

enum class PaintTool { BRUSH, ERASER }

class SandboxSurfaceView(
    context: Context,
    private val state: MaterialState,
    private val registry: MaterialRegistry,
    private val stateLock: Any,
    private val stateRevision: AtomicLong
) : View(context) {
    private val bitmap = Bitmap.createBitmap(state.width, state.height, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(state.size)
    // Reused snapshots let pixel shading and bitmap upload happen outside stateLock.
    private val snapshotIds = IntArray(state.size)
    private val snapshotTemperatures = FloatArray(state.size)
    private val snapshotAges = IntArray(state.size)
    // Cached while the bitmap is rebuilt; particle rendering never rescans the grid.
    private val fireSourceIndices = IntArray(state.size)
    private var fireSourceCount = 0
    private val uraniumParticleIndices = IntArray(state.size)
    private var uraniumParticleCount = 0
    private val uraniumGlowPaint = Paint().apply { isAntiAlias = true; style = Paint.Style.FILL }
    private val paint = Paint().apply { isFilterBitmap = false; isDither = false }
    private val sparkPaint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
    private val sceneBorderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = 0xFF11151B.toInt()
        isAntiAlias = true
    }
    private val sceneBorderHighlightPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
        color = 0xFF69727D.toInt()
        isAntiAlias = true
    }
    private val colorById = IntArray((registry.all().maxOfOrNull { it.id } ?: 0) + 1)
    private val phaseById = IntArray(colorById.size) { -1 }
    init {
        registry.all().forEach {
            if (it.id in colorById.indices) {
                colorById[it.id] = it.color
                phaseById[it.id] = it.phase.ordinal
            }
        }
    }
    @Volatile private var animating = true
    private val destination = RectF()
    private var bitmapRevision = Long.MIN_VALUE
    @Volatile private var nativePixels: IntArray? = null

    fun setNativePixels(values: IntArray?) {
        nativePixels = values?.takeIf { it.size == pixels.size }?.copyOf()
        invalidate()
    }
    private var materialId = 2
    private var brushRadius = 4
    private var tool = PaintTool.BRUSH
    private var scale = 1f
    private var offsetX = Float.NaN
    private var offsetY = Float.NaN
    private var lastX = 0f
    private var lastY = 0f
    private var pinchDistance = 0f
    private var pinchScale = 1f
    private var lastPinchCenterX = 0f
    private var lastPinchCenterY = 0f
    private var drawing = false
    private val particleRandom = Random.Default
    private val particleX = FloatArray(72)
    private val particleY = FloatArray(72)
    private val particleVX = FloatArray(72)
    private val particleVY = FloatArray(72)
    private val particleLife = IntArray(72)
    private val particleColor = IntArray(72)
    private var particleCursor = 0

    init { isClickable = true }

    fun setAnimating(enabled: Boolean) {
        if (animating != enabled) {
            animating = enabled
            if (enabled) postInvalidateOnAnimation()
        }
    }

    fun setBrush(id: Int, radius: Int, selectedTool: PaintTool) {
        materialId = id
        brushRadius = radius.coerceIn(1, 14)
        tool = selectedTool
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(0xFF24282F.toInt())
        var revisionToRender = Long.MIN_VALUE
        synchronized(stateLock) {
            val currentRevision = stateRevision.get()
            if (bitmapRevision != currentRevision) {
                System.arraycopy(state.materialIds, 0, snapshotIds, 0, state.size)
                System.arraycopy(state.temperatures, 0, snapshotTemperatures, 0, state.size)
                System.arraycopy(state.ages, 0, snapshotAges, 0, state.size)
                revisionToRender = currentRevision
            }
        }
        if (revisionToRender != Long.MIN_VALUE) {
            fireSourceCount = 0
            uraniumParticleCount = 0
            val nativeFrame = nativePixels
            if (nativeFrame != null && nativeFrame.size == pixels.size) {
                System.arraycopy(nativeFrame, 0, pixels, 0, pixels.size)
            } else {
            for (i in snapshotIds.indices) {
                val id = snapshotIds[i]
                if (id == 6) fireSourceIndices[fireSourceCount++] = i
                if (id == 186) uraniumParticleIndices[uraniumParticleCount++] = i
                if (id == 0) {
                    pixels[i] = 0xFF24282F.toInt()
                    continue
                }
                val base = if (id in colorById.indices && colorById[id] != 0)
                    colorById[id] else 0xFFFFFFFF.toInt()
                val x = i % state.width
                val y = i / state.width
                // Stable, low-contrast material texture. Avoid per-cell white noise:
                // neighboring cells share broad bands and facets, so objects read as
                // coherent surfaces instead of random colored pixels.
                val grain = ((x * 17 + y * 31 + id * 13) xor ((x * y) shl 1)) and 31
                val broad = ((x / 3 * 7 + y / 3 * 11 + id * 5) and 15)
                val fine = ((x * 3 + y * 5 + id) and 7)
                val temp = snapshotTemperatures[i]
                val textured = when {
                    id == 121 -> when {
                        snapshotAges[i] >= 270 -> 0xFFFFF8DF.toInt()
                        snapshotAges[i] >= 220 -> 0xFFFFE9A3.toInt()
                        snapshotAges[i] >= 150 -> 0xFFFFD35B.toInt()
                        else -> shade(base, 0.92f + fine * 0.012f)
                    }
                    id == 179 -> {
                        val glow = (snapshotAges[i] / 12 + grain) and 7
                        when {
                            snapshotAges[i] >= 70 -> 0xFFFFF2D0.toInt()
                            glow < 2 -> 0xFFFFF0A0.toInt()
                            glow < 5 -> 0xFFFFC84A.toInt()
                            else -> 0xFFE98927.toInt()
                        }
                    }
                    id == 180 -> shade(base, 0.9f + fine * 0.01f)
                    id == 178 && snapshotAges[i] > 0 -> {
                        val flowPulse = ((x + y) and 3)
                        shade(blend(base, 0xFF55C9F0.toInt(), 0.62f),
                            if (flowPulse == 0) 1.12f else 0.96f)
                    }
                    id == 181 -> {
                        val edge = (x + y) and 3
                        shade(base, if (edge == 0) 1.18f else 0.94f + fine * 0.008f)
                    }
                    id == 182 -> {
                        val pulse = (snapshotAges[i] + x + y) and 7
                        shade(blend(base, 0xFFFFC078.toInt(), 0.42f),
                            if (pulse < 3) 1.18f else 0.94f)
                    }
                    id == 183 -> {
                        val charged = snapshotAges[i].coerceIn(0, 24) / 24f
                        blend(base, 0xFF65D9F2.toInt(), 0.18f + charged * 0.58f)
                    }
                    id == 184 -> {
                        val output = snapshotAges[i].coerceIn(0, 40) / 40f
                        blend(base, 0xFF8DFFB6.toInt(), 0.18f + output * 0.62f)
                    }
                    id == 185 -> shade(blend(base, 0xFF72CBEF.toInt(), 0.38f),
                        if (((x + y) and 3) == 0) 1.12f else 0.96f)
                    id == 186 -> {
                        val particleAge = ((snapshotAges[i] and Int.MAX_VALUE) ushr 3).coerceIn(0, 100)
                        val fade = 1f - particleAge / 100f
                        val hot = if (particleAge < 5) 0xFFFFF4C2.toInt()
                            else 0xFFFF9A32.toInt()
                        blend(base, hot, (0.28f + fade * 0.72f).coerceIn(0f, 1f))
                    }
                    id == 6 -> {
                        val flicker = (grain * 3 + snapshotAges[i] * 5 + x * 11) and 31
                        when {
                            flicker < 3 -> 0xFFFFF9C4.toInt()
                            flicker < 8 -> 0xFFFFD45B.toInt()
                            flicker < 16 -> 0xFFFF982D.toInt()
                            flicker < 25 -> 0xFFEF5425.toInt()
                            else -> 0xFFB92F1D.toInt()
                        }
                    }
                    id == 3 || phaseById.getOrElse(id) { -1 } == MaterialPhase.LIQUID.ordinal -> {
                        val ripple = (x / 4 + y / 2 + broad) and 7
                        shade(base, when (ripple) {
                            0 -> 1.13f
                            1, 2 -> 1.04f
                            3, 4, 5 -> 0.96f
                            else -> 0.88f
                        })
                    }
                    id == 4 || id == 88 || id == 170 || id == 168 -> {
                        val glint = (x * 5 + y * 3 + broad) and 15
                        shade(base, if (glint < 2) 1.28f else if (glint < 6) 1.10f else 0.94f)
                    }
                    id == 5 || id == 83 || id == 161 -> {
                        val grainLine = (y + (x / 4) + id) and 7
                        shade(base, if (grainLine == 0) 0.76f else 0.91f + fine * 0.012f)
                    }
                    id in 57..60 || id in 79..81 || id in 144..149 || id in 171..174 -> {
                        val brushed = (y + broad / 3) and 7
                        shade(base, if (brushed == 0) 1.12f else 0.91f + fine * 0.012f)
                    }
                    id == 1 || id in 61..70 || id in 86..87 || id == 176 -> {
                        val facet = (x / 2 * 3 + y / 2 * 5 + id) and 7
                        shade(base, when (facet) {
                            0 -> 1.12f
                            1, 2 -> 1.02f
                            3, 4, 5 -> 0.91f
                            else -> 0.82f
                        })
                    }
                    id == 55 || id == 56 || id == 177 -> {
                        val highlight = ((x * 7 + y * 11 + broad) and 15) < 3
                        shade(base, if (highlight) 1.22f else 0.92f + fine * 0.012f)
                    }
                    phaseById.getOrElse(id) { -1 } == MaterialPhase.POWDER.ordinal -> {
                        shade(base, 0.91f + ((grain + broad) and 7) * 0.014f)
                    }
                    phaseById.getOrElse(id) { -1 } == MaterialPhase.GAS.ordinal -> {
                        shade(base, 0.94f + ((broad + fine) and 7) * 0.012f)
                    }
                    else -> {
                        val facet = (x / 3 * 5 + y / 3 * 7 + id) and 7
                        shade(base, 0.88f + facet * 0.025f)
                    }
                }
                pixels[i] = when {
                    temp > 90f -> blend(textured, 0xFFFF642E.toInt(),
                        ((temp - 90f) / 900f).coerceIn(0f, 0.42f))
                    temp < 0f -> blend(textured, 0xFF75BFFF.toInt(),
                        (-temp / 180f).coerceIn(0f, 0.28f))
                    else -> textured
                }
            }
            }
            bitmap.setPixels(pixels, 0, state.width, 0, 0, state.width, state.height)
            bitmapRevision = revisionToRender
        }
        val fit = min(width.toFloat() / state.width, height.toFloat() / state.height)
        val drawW = state.width * fit * scale
        val drawH = state.height * fit * scale
        if (offsetX.isNaN() || offsetY.isNaN()) {
            offsetX = (width - drawW) * 0.5f
            offsetY = (height - drawH) * 0.5f
        }
        clampPan(drawW, drawH)
        destination.set(offsetX, offsetY, offsetX + drawW, offsetY + drawH)
        canvas.drawBitmap(bitmap, null, destination, paint)
        // Oversized glow makes each energy pixel read as a bright moving spark,
        // rather than a single ordinary grid cell.
        if (uraniumParticleCount > 0) {
            val cellW = destination.width() / state.width
            val cellH = destination.height() / state.height
            val radius = min(cellW, cellH)
            for (p in 0 until uraniumParticleCount) {
                val index = uraniumParticleIndices[p]
                val age = ((snapshotAges[index] and Int.MAX_VALUE) ushr 3).coerceIn(0, 100)
                val fade = 1f - age / 100f
                val cx = destination.left + (index % state.width + 0.5f) * cellW
                val cy = destination.top + (index / state.width + 0.5f) * cellH
                val hot = blend(0xFFFF8A20.toInt(), 0xFFFFF4C2.toInt(),
                    (0.18f + fade * 0.68f).coerceIn(0f, 1f))
                // Soft outer halo plus an oversized bright core make the pixel
                // cloud readable at phone scale without adding simulation cells.
                uraniumGlowPaint.color = hot
                uraniumGlowPaint.alpha = (34 + fade * 92f).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, cy, radius * 2.15f, uraniumGlowPaint)
                uraniumGlowPaint.alpha = (125 + fade * 130f).toInt().coerceIn(0, 255)
                canvas.drawCircle(cx, cy, radius * 1.18f, uraniumGlowPaint)
            }
        }
        // Explicit world bounds: everything outside the scene remains graphite.
        canvas.drawRect(destination, sceneBorderPaint)
        val inset = sceneBorderPaint.strokeWidth * 0.5f + sceneBorderHighlightPaint.strokeWidth * 0.5f
        val innerBorder = RectF(destination).apply { inset(inset, inset) }
        canvas.drawRect(innerBorder, sceneBorderHighlightPaint)
        if (animating) {
            drawFireParticles(canvas)
            postInvalidateDelayed(50)
        }
    }

    /**
     * Lightweight render-only embers. They are deliberately separate from the
     * cellular material grid, so sparks do not become permanent fire cells.
     */
    private fun drawFireParticles(canvas: Canvas) {
        for (source in 0 until fireSourceCount step 4) {
            if (particleRandom.nextFloat() > 0.018f) continue
            val i = fireSourceIndices[source]
            val slot = particleCursor
            particleCursor = (particleCursor + 1) % particleX.size
            particleX[slot] = (i % state.width) + particleRandom.nextFloat()
            particleY[slot] = (i / state.width) + particleRandom.nextFloat() * 0.65f
            particleVX[slot] = (particleRandom.nextFloat() - 0.5f) * 0.42f
            particleVY[slot] = -0.25f - particleRandom.nextFloat() * 0.65f
            particleLife[slot] = 9 + particleRandom.nextInt(15)
            particleColor[slot] = when (particleRandom.nextInt(3)) {
                0 -> 0xFFFFE58A.toInt()
                1 -> 0xFFFF9A32.toInt()
                else -> 0xFFE94B24.toInt()
            }
        }

        val cellWidth = destination.width() / state.width
        val cellHeight = destination.height() / state.height
        val radius = (min(cellWidth, cellHeight) * 0.22f).coerceAtLeast(0.7f)
        for (i in particleLife.indices) {
            if (particleLife[i] <= 0) continue
            particleX[i] += particleVX[i]
            particleY[i] += particleVY[i]
            particleVY[i] += 0.018f
            particleLife[i]--
            sparkPaint.color = particleColor[i]
            val alpha = (255 * (particleLife[i] / 23f).coerceIn(0.18f, 1f)).toInt()
            sparkPaint.alpha = alpha
            canvas.drawRect(
                destination.left + particleX[i] * cellWidth,
                destination.top + particleY[i] * cellHeight,
                destination.left + particleX[i] * cellWidth + radius,
                destination.top + particleY[i] * cellHeight + radius,
                sparkPaint
            )
        }
    }

    private fun shade(color: Int, factor: Float): Int {
        val a = color ushr 24 and 0xFF
        val r = ((color ushr 16 and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = ((color ushr 8 and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        val a = 0xFF
        val r = ((from ushr 16 and 0xFF) * (1f - t) + (to ushr 16 and 0xFF) * t).toInt()
        val g = ((from ushr 8 and 0xFF) * (1f - t) + (to ushr 8 and 0xFF) * t).toInt()
        val b = ((from and 0xFF) * (1f - t) + (to and 0xFF) * t).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                nativePixels = null
                drawing = true
                lastX = event.x; lastY = event.y
                paintAt(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                drawing = false
                pinchDistance = distance(event)
                pinchScale = scale
                lastPinchCenterX = (event.getX(0) + event.getX(1)) * 0.5f
                lastPinchCenterY = (event.getY(0) + event.getY(1)) * 0.5f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val d = distance(event)
                    val centerX = (event.getX(0) + event.getX(1)) * 0.5f
                    val centerY = (event.getY(0) + event.getY(1)) * 0.5f
                    if (pinchDistance > 0f) {
                        val oldScale = scale
                        scale = (scale * d / pinchDistance).coerceIn(0.16f, 12f)
                        val ratio = scale / oldScale
                        // Zoom around the moving two-finger midpoint, then apply
                        // its translation: pinch-to-zoom and pan work together.
                        offsetX = centerX - (centerX - offsetX) * ratio
                        offsetY = centerY - (centerY - offsetY) * ratio
                        offsetX += centerX - lastPinchCenterX
                        offsetY += centerY - lastPinchCenterY
                        val fit = min(width.toFloat() / state.width, height.toFloat() / state.height)
                        val drawW = state.width * fit * scale
                        val drawH = state.height * fit * scale
                        clampPan(drawW, drawH)
                    }
                    pinchDistance = d
                    lastPinchCenterX = centerX
                    lastPinchCenterY = centerY
                    invalidate()
                } else if (drawing) {
                    nativePixels = null
                    val x = event.x; val y = event.y
                    val dx = x - lastX; val dy = y - lastY
                    val steps = max(1, (max(abs(dx), abs(dy)) / 5f).toInt())
                    for (step in 1..steps) paintAt(lastX + dx * step / steps, lastY + dy * step / steps)
                    lastX = x; lastY = y
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                pinchDistance = 0f
                drawing = false
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drawing = false; pinchDistance = 0f; return true
            }
        }
        return true
    }

    /**
     * Keep only a small part of the canvas reachable at the edge. This permits
     * zooming out below the viewport size and seeing the empty world around it.
     */
    private fun clampPan(drawW: Float, drawH: Float) {
        val visibleFraction = 0.18f
        val minX = -drawW * (1f - visibleFraction)
        val maxX = width - drawW * visibleFraction
        val minY = -drawH * (1f - visibleFraction)
        val maxY = height - drawH * visibleFraction
        offsetX = offsetX.coerceIn(minX, maxX)
        offsetY = offsetY.coerceIn(minY, maxY)
    }

    private fun distance(e: MotionEvent): Float {
        val dx = e.getX(0) - e.getX(1)
        val dy = e.getY(0) - e.getY(1)
        return sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
    }

    private fun paintAt(px: Float, py: Float) {
        if (destination.width() <= 0f || destination.height() <= 0f) return
        val x = ((px - offsetX) / destination.width() * state.width).toInt()
        val y = ((py - offsetY) / destination.height() * state.height).toInt()
        if (x !in 0 until state.width || y !in 0 until state.height) return
        val id = if (tool == PaintTool.ERASER) 0 else materialId
        synchronized(stateLock) {
            // Brush size is an exact cell width/height: size 1 paints exactly one cell.
            val startX = x - (brushRadius - 1) / 2
            val startY = y - (brushRadius - 1) / 2
            for (dy in 0 until brushRadius) for (dx in 0 until brushRadius) {
                val cx = startX + dx
                val cy = startY + dy
                if (cx in 0 until state.width && cy in 0 until state.height) {
                    val index = cy * state.width + cx
                    val existingId = state.materialIds[index]
                    if (tool == PaintTool.ERASER ||
                        PlacementRules.canPlace(id, existingId, registry)) {
                        state.set(cx, cy, id)
                    }
                }
            }
            stateRevision.incrementAndGet()
        }
        invalidate()
    }
}
