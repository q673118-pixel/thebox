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
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
    private val lastIds = IntArray(state.size) { Int.MIN_VALUE }
    private val paint = Paint().apply { isFilterBitmap = false; isDither = false }
    private val colorById = IntArray((registry.all().maxOfOrNull { it.id } ?: 0) + 1).also { colors ->
        registry.all().forEach { if (it.id in colors.indices) colors[it.id] = it.color }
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
    private var drawing = false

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
        canvas.drawColor(0xFF0D131D.toInt())
        synchronized(stateLock) {
            val currentRevision = stateRevision.get()
            if (bitmapRevision != currentRevision) {
                val ids = state.materialIds
                for (y in 0 until state.height) {
                    val row = y * state.width
                    var runStart = -1
                    for (x in 0 until state.width) {
                        val i = row + x
                        val id = ids[i]
                        if (id != lastIds[i]) {
                            lastIds[i] = id
                            pixels[i] = if (id == 0) 0xFF111722.toInt()
                                else if (id in colorById.indices && colorById[id] != 0) colorById[id] else 0xFFFFFFFF.toInt()
                            if (runStart < 0) runStart = x
                        } else if (runStart >= 0) {
                            bitmap.setPixels(pixels, row + runStart, state.width, runStart, y, x - runStart, 1)
                            runStart = -1
                        }
                    }
                    if (runStart >= 0) {
                        bitmap.setPixels(pixels, row + runStart, state.width, runStart, y, state.width - runStart, 1)
                    }
                }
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
        offsetX = offsetX.coerceIn(min(0f, width - drawW), max(0f, width - drawW))
        offsetY = offsetY.coerceIn(min(0f, height - drawH), max(0f, height - drawH))
        destination.set(offsetX, offsetY, offsetX + drawW, offsetY + drawH)
        canvas.drawBitmap(bitmap, null, destination, paint)
        if (animating) postInvalidateDelayed(33)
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
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val d = distance(event)
                    if (pinchDistance > 0f) {
                        val oldScale = scale
                        scale = (pinchScale * d / pinchDistance).coerceIn(1f, 8f)
                        val ratio = scale / oldScale
                        val centerX = (event.getX(0) + event.getX(1)) * 0.5f
                        val centerY = (event.getY(0) + event.getY(1)) * 0.5f
                        offsetX = centerX - (centerX - offsetX) * ratio
                        offsetY = centerY - (centerY - offsetY) * ratio
                    }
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
            MotionEvent.ACTION_POINTER_UP -> { pinchDistance = 0f; return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drawing = false; pinchDistance = 0f; return true
            }
        }
        return true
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
            // Brush value is an exact pixel width/height: size 1 paints exactly one cell.
            // Even sizes are biased consistently to the upper-left of the pointer cell.
            val startX = x - (brushRadius - 1) / 2
            val startY = y - (brushRadius - 1) / 2
            for (dy in 0 until brushRadius) for (dx in 0 until brushRadius) {
                val cx = startX + dx
                val cy = startY + dy
                if (cx in 0 until state.width && cy in 0 until state.height) state.set(cx, cy, id)
            }
            stateRevision.incrementAndGet()
        }
        invalidate()
    }
}
