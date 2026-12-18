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
    // Cached while the bitmap is rebuilt; particle rendering never rescans the grid.
    private val fireSourceIndices = IntArray(state.size)
    private var fireSourceCount = 0
    private val paint = Paint().apply { isFilterBitmap = false; isDither = false }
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
        canvas.drawColor(0xFF897875.toInt())
        synchronized(stateLock) {
            val currentRevision = stateRevision.get()
            if (bitmapRevision != currentRevision) {
                val ids = state.materialIds
                val temperatures = state.temperatures
                val ages = state.ages
                fireSourceCount = 0
                for (i in ids.indices) {
                    val id = ids[i]
                    if (id == 6) fireSourceIndices[fireSourceCount++] = i
                    if (id == 0) {
                        pixels[i] = 0xFF897875.toInt()
                        continue
                    }
                    val base = if (id in colorById.indices && colorById[id] != 0)
                        colorById[id] else 0xFFFFFFFF.toInt()
                    val x = i % state.width
                    val y = i / state.width
                    val grain = ((x * 17 + y * 31 + id * 13) xor ((x * y) shl 1)) and 31
                    val frame = currentRevision.toInt()
                    val pattern = (x * 19 + y * 13 + id * 7 + grain * 3) and 63
                    val temp = temperatures[i]
                    val textured = when {
                        id == 6 -> {
                            val flicker = (grain * 3 + ages[i] * 5 + frame * 7 + x * 11) and 31
                            when {
                                flicker < 3 -> 0xFFFFF9C4.toInt()
                                flicker < 8 -> 0xFFFFD45B.toInt()
                                flicker < 16 -> 0xFFFF982D.toInt()
                                flicker < 25 -> 0xFFEF5425.toInt()
                                else -> 0xFFB92F1D.toInt()
                            }
                        }
                        id == 3 -> {
                            // Water: broad horizontal bands, moving highlights and
                            // restrained surface shimmer instead of random noise.
                            val wave = (x * 3 + frame / 2 + (y and 3) * 2) and 15
                            val factor = when {
                                wave < 2 -> 1.34f
                                wave < 5 -> 1.14f
                                wave < 11 -> 0.98f
                                else -> 0.82f
                            }
                            shade(base, factor)
                        }
                        id in intArrayOf(4, 88, 170, 168) -> {
                            // Gas and smoke use soft, clustered density variation.
                            val cloud = 0.64f + ((grain * 5 + x * 3 + y * 7 + frame / 3) and 15) * 0.036f
                            shade(base, cloud.coerceIn(0.62f, 1.16f))
                        }
                        id == 5 || id == 83 || id == 161 -> {
                            // Wood grain follows long fibres.
                            val fibre = ((x * 5 + y + (grain shr 1)) and 7)
                            shade(base, if (fibre == 0 || fibre == 1) 0.72f else 0.88f + (pattern % 9) * 0.025f)
                        }
                        id in intArrayOf(57, 58, 59, 60, 79, 80, 81, 144, 145, 146, 147, 148, 149, 171, 172, 173, 174) -> {
                            // Metal: narrow specular bands and fine machining marks.
                            val band = (y * 7 + x / 3 + frame / 5 + grain) and 15
                            val factor = if (band < 2) 1.28f else if (band < 5) 1.08f else 0.78f + (pattern % 7) * 0.025f
                            shade(base, factor)
                        }
                        id in intArrayOf(1, 61, 62, 66, 67, 68, 69, 70, 86, 87, 176) -> {
                            // Stone, brick and concrete: irregular aggregate and mortar.
                            val seam = ((x + y * 2 + id) % 9 == 0)
                            val factor = if (seam) 0.62f else 0.76f + (pattern % 13) * 0.025f
                            shade(base, factor)
                        }
                        id == 55 || id == 56 || id == 177 -> {
                            // Ice and glass: cool body with sharp local highlights.
                            val highlight = ((x * 7 + y * 11 + frame / 4) and 15) < 3
                            shade(base, if (highlight) 1.32f else 0.86f + (pattern % 8) * 0.025f)
                        }
                        phaseById.getOrElse(id) { -1 } == MaterialPhase.LIQUID.ordinal -> {
                            val wave = (x * 5 + y * 3 + frame / 3 + grain) and 15
                            shade(base, if (wave < 3) 1.16f else 0.84f + (wave % 6) * 0.035f)
                        }
                        phaseById.getOrElse(id) { -1 } == MaterialPhase.POWDER.ordinal -> {
                            val speckle = (x * 11 + y * 17 + grain * 5) and 31
                            shade(base, 0.72f + speckle * 0.018f)
                        }
                        else -> {
                            val variation = 0.72f + (pattern % 20) * 0.018f
                            shade(base, variation)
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
                // A single bulk upload keeps rendering inexpensive on low-memory phones.
                bitmap.setPixels(pixels, 0, state.width, 0, 0, state.width, state.height)
                bitmapRevision = currentRevision
            }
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
        if (animating) {
            drawFireParticles(canvas)
            postInvalidateDelayed(33)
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
        val sparkPaint = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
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
