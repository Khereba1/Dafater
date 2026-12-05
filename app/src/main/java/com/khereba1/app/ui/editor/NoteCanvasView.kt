package com.khereba1.app.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.khereba1.app.data.PaperTemplate
import com.khereba1.app.data.Stroke
import com.khereba1.app.data.StrokePoint
import com.khereba1.app.data.ToolType
import com.khereba1.app.engine.PaperTemplateRenderer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

class NoteCanvasView(context: Context) : View(context) {

    var currentTool: ToolType = ToolType.PEN
    var currentColorArgb: Long = 0xFF111827
    var currentWidthPx: Float = 5f
    var oneFingerDrawEnabled: Boolean = true

    var onStrokesChanged: ((List<Stroke>) -> Unit)? = null
    var onPageSwipe: ((delta: Int) -> Unit)? = null
    var onZoomSettled: ((zoomScale: Float) -> Unit)? = null

    private var pageAspect: Float = PaperTemplateRenderer.A4_RATIO
    private var template: PaperTemplate = PaperTemplate.RULED
    private var pdfBitmap: Bitmap? = null

    private var strokes: MutableList<Stroke> = mutableListOf()
    private var committedInkBitmap: Bitmap? = null
    private var inkCacheDirty: Boolean = true

    private var scale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f

    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private val activePoints = mutableListOf<StrokePoint>()
    private val activePath = Path()
    private var erasedInGesture = false

    private var isGesturing = false
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastSpan = 0f
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeTriggered = false

    private val pageShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 0, 0, 0)
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val zoomSettleRunnable = Runnable {
        onZoomSettled?.invoke(scale)
    }

    fun updatePageContent(
        aspect: Float,
        paperTemplate: PaperTemplate,
        pdfBmp: Bitmap?,
        initialStrokes: List<Stroke>,
        resetViewport: Boolean
    ) {
        pageAspect = aspect.coerceIn(0.4f, 2.5f)
        template = paperTemplate
        pdfBitmap = pdfBmp
        strokes = initialStrokes.toMutableList()
        inkCacheDirty = true
        if (resetViewport) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
        }
        invalidate()
    }

    fun updatePdfBitmap(pdfBmp: Bitmap?) {
        pdfBitmap = pdfBmp
        invalidate()
    }

    fun updateStrokesFromExternal(newStrokes: List<Stroke>) {
        strokes = newStrokes.toMutableList()
        inkCacheDirty = true
        invalidate()
    }

    fun resetZoom() {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        invalidate()
        onZoomSettled?.invoke(1f)
    }

    private fun computeBasePageRect(): RectF {
        if (width <= 0 || height <= 0) return RectF(0f, 0f, 1f, 1f)
        val pad = 16f
        val availW = (width - pad * 2).coerceAtLeast(100f)
        val availH = (height - pad * 2).coerceAtLeast(100f)
        val pageW: Float
        val pageH: Float
        if (availW * pageAspect <= availH) {
            pageW = availW
            pageH = availW * pageAspect
        } else {
            pageH = availH
            pageW = availH / pageAspect
        }
        val left = (width - pageW) * 0.5f
        val top = (height - pageH) * 0.5f
        return RectF(left, top, left + pageW, top + pageH)
    }

    private fun screenToNormalized(sx: Float, sy: Float): StrokePoint? {
        val base = computeBasePageRect()
        val cx = width * 0.5f
        val cy = height * 0.5f
        val pageX = (sx - offsetX - cx) / scale + cx
        val pageY = (sy - offsetY - cy) / scale + cy
        val nx = (pageX - base.left) / base.width()
        val ny = (pageY - base.top) / base.height()
        if (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f) return null
        return StrokePoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
    }

    private fun ensureInkCache(baseW: Int, baseH: Int) {
        val targetW = (baseW * 1.5f).roundToInt().coerceIn(600, 2200)
        val targetH = (baseH * 1.5f).roundToInt().coerceIn(600, 3100)
        val bmp = committedInkBitmap
        if (bmp == null || bmp.width != targetW || bmp.height != targetH) {
            bmp?.recycle()
            committedInkBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            inkCacheDirty = true
        }
        if (inkCacheDirty) {
            committedInkBitmap?.let { cache ->
                cache.eraseColor(Color.TRANSPARENT)
                val c = Canvas(cache)
                for (st in strokes) {
                    PaperTemplateRenderer.drawStroke(c, st, cache.width.toFloat(), cache.height.toFloat())
                }
            }
            inkCacheDirty = false
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val base = computeBasePageRect()
        if (base.width() <= 1f || base.height() <= 1f) return

        ensureInkCache(base.width().roundToInt(), base.height().roundToInt())

        canvas.save()
        val cx = width * 0.5f
        val cy = height * 0.5f
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale, cx, cy)

        canvas.drawRoundRect(
            base.left + 3f, base.top + 5f, base.right + 3f, base.bottom + 5f,
            8f, 8f, pageShadowPaint
        )

        val pdf = pdfBitmap
        if (pdf != null && !pdf.isRecycled) {
            canvas.drawBitmap(pdf, null, base, null)
        } else {
            canvas.save()
            canvas.translate(base.left, base.top)
            canvas.clipRect(0f, 0f, base.width(), base.height())
            PaperTemplateRenderer.drawTemplate(canvas, base.width().roundToInt(), base.height().roundToInt(), template)
            canvas.restore()
        }

        committedInkBitmap?.let { cache ->
            if (!cache.isRecycled) {
                canvas.drawBitmap(cache, null, base, null)
            }
        }

        if (activePoints.isNotEmpty() && currentTool != ToolType.ERASER) {
            val strokeScale = base.width() / PaperTemplateRenderer.LOGICAL_WIDTH
            activePaint.color = currentColorArgb.toInt()
            activePaint.strokeWidth = max(1.2f, currentWidthPx * strokeScale)
            activePaint.alpha = if (currentTool == ToolType.HIGHLIGHTER) 92 else 255
            canvas.save()
            canvas.translate(base.left, base.top)
            if (activePoints.size == 1) {
                val prevStyle = activePaint.style
                activePaint.style = Paint.Style.FILL
                canvas.drawCircle(
                    activePoints[0].x * base.width(),
                    activePoints[0].y * base.height(),
                    activePaint.strokeWidth * 0.5f,
                    activePaint
                )
                activePaint.style = prevStyle
            } else {
                canvas.drawPath(activePath, activePaint)
            }
            canvas.restore()
        }

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val pointerCount = event.pointerCount
        val primaryTool = event.getToolType(0)
        val isStylus = primaryTool == MotionEvent.TOOL_TYPE_STYLUS ||
            primaryTool == MotionEvent.TOOL_TYPE_ERASER

        val shouldDraw = isStylus || (oneFingerDrawEnabled && pointerCount == 1 && !isGesturing)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                swipeTriggered = false
                if (shouldDraw) {
                    activePointerId = event.getPointerId(0)
                    activePoints.clear()
                    activePath.reset()
                    erasedInGesture = false
                    val pt = screenToNormalized(event.x, event.y)
                    if (pt != null) {
                        handleDrawPoint(pt.copy(p = event.pressure), isStart = true, isEraserStylus = primaryTool == MotionEvent.TOOL_TYPE_ERASER)
                    }
                } else {
                    isGesturing = true
                    lastFocusX = event.x
                    lastFocusY = event.y
                    swipeStartX = event.x
                    swipeStartY = event.y
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!isStylus) {
                    if (activePointerId != MotionEvent.INVALID_POINTER_ID && activePoints.size <= 4) {
                        activePoints.clear()
                        activePath.reset()
                    } else if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                        commitActiveStroke()
                    }
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    isGesturing = true
                    updateGestureFocus(event)
                    swipeStartX = lastFocusX
                    swipeStartY = lastFocusY
                    swipeTriggered = false
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (activePointerId != MotionEvent.INVALID_POINTER_ID && !isGesturing) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        val isEraserStylus = event.getToolType(idx) == MotionEvent.TOOL_TYPE_ERASER
                        for (h in 0 until event.historySize) {
                            val hx = event.getHistoricalX(idx, h)
                            val hy = event.getHistoricalY(idx, h)
                            val hp = event.getHistoricalPressure(idx, h)
                            screenToNormalized(hx, hy)?.let {
                                handleDrawPoint(it.copy(p = hp), isStart = false, isEraserStylus = isEraserStylus)
                            }
                        }
                        screenToNormalized(event.getX(idx), event.getY(idx))?.let {
                            handleDrawPoint(it.copy(p = event.getPressure(idx)), isStart = false, isEraserStylus = isEraserStylus)
                        }
                    }
                } else if (isGesturing) {
                    handleGestureMove(event)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (isGesturing && event.pointerCount - 1 == 1) {
                    val remainIdx = if (event.actionIndex == 0) 1 else 0
                    lastFocusX = event.getX(remainIdx)
                    lastFocusY = event.getY(remainIdx)
                    lastSpan = 0f
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    if (currentTool == ToolType.ERASER || primaryTool == MotionEvent.TOOL_TYPE_ERASER) {
                        if (erasedInGesture) onStrokesChanged?.invoke(strokes.toList())
                    } else {
                        commitActiveStroke()
                    }
                }
                if (isGesturing) {
                    removeCallbacks(zoomSettleRunnable)
                    postDelayed(zoomSettleRunnable, 240)
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isGesturing = false
                lastSpan = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleDrawPoint(pt: StrokePoint, isStart: Boolean, isEraserStylus: Boolean) {
        if (currentTool == ToolType.ERASER || isEraserStylus) {
            eraseNear(pt)
            return
        }
        val base = computeBasePageRect()
        if (isStart) {
            activePoints.add(pt)
            activePath.moveTo(pt.x * base.width(), pt.y * base.height())
            invalidate()
            return
        }
        val prev = activePoints.lastOrNull() ?: return
        if (hypot((pt.x - prev.x).toDouble(), (pt.y - prev.y).toDouble()) < 0.0012) return

        val px = prev.x * base.width()
        val py = prev.y * base.height()
        val cx = pt.x * base.width()
        val cy = pt.y * base.height()
        activePath.quadTo(px, py, (px + cx) * 0.5f, (py + cy) * 0.5f)
        activePoints.add(pt)
        invalidate()
    }

    private fun commitActiveStroke() {
        if (activePoints.isEmpty()) return
        val newStroke = Stroke(
            tool = currentTool,
            colorArgb = currentColorArgb,
            widthPx = if (currentTool == ToolType.HIGHLIGHTER) currentWidthPx * 3.8f else currentWidthPx,
            points = activePoints.toList()
        )
        strokes.add(newStroke)
        activePoints.clear()
        activePath.reset()
        inkCacheDirty = true
        invalidate()
        onStrokesChanged?.invoke(strokes.toList())
    }

    private fun eraseNear(pt: StrokePoint) {
        val threshold = 0.024f
        val before = strokes.size
        strokes.removeAll { st ->
            st.points.any { p ->
                hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble()) < threshold
            }
        }
        if (strokes.size != before) {
            erasedInGesture = true
            inkCacheDirty = true
            invalidate()
        }
    }

    private fun updateGestureFocus(event: MotionEvent) {
        if (event.pointerCount >= 2) {
            lastFocusX = (event.getX(0) + event.getX(1)) * 0.5f
            lastFocusY = (event.getY(0) + event.getY(1)) * 0.5f
            lastSpan = hypot((event.getX(0) - event.getX(1)).toDouble(), (event.getY(0) - event.getY(1)).toDouble()).toFloat()
        } else {
            lastFocusX = event.x
            lastFocusY = event.y
            lastSpan = 0f
        }
    }

    private fun handleGestureMove(event: MotionEvent) {
        val focusX: Float
        val focusY: Float
        if (event.pointerCount >= 2) {
            focusX = (event.getX(0) + event.getX(1)) * 0.5f
            focusY = (event.getY(0) + event.getY(1)) * 0.5f
            val span = hypot((event.getX(0) - event.getX(1)).toDouble(), (event.getY(0) - event.getY(1)).toDouble()).toFloat()
            if (lastSpan > 20f && span > 20f) {
                val factor = span / lastSpan
                scale = (scale * factor).coerceIn(0.6f, 5.0f)
            }
            lastSpan = span
        } else {
            focusX = event.x
            focusY = event.y
        }

        val dx = focusX - lastFocusX
        val dy = focusY - lastFocusY
        lastFocusX = focusX
        lastFocusY = focusY

        if (scale <= 1.08f && !swipeTriggered) {
            val totalDx = focusX - swipeStartX
            val totalDy = focusY - swipeStartY
            if (abs(totalDx) > width * 0.22f && abs(totalDx) > abs(totalDy) * 1.6f) {
                swipeTriggered = true
                onPageSwipe?.invoke(if (totalDx < 0) 1 else -1)
                return
            }
        }

        if (scale > 1.02f) {
            offsetX += dx
            offsetY += dy
            val maxPanX = width * (scale - 0.5f)
            val maxPanY = height * (scale - 0.5f)
            offsetX = offsetX.coerceIn(-maxPanX, maxPanX)
            offsetY = offsetY.coerceIn(-maxPanY, maxPanY)
        } else {
            offsetX = 0f
            offsetY = 0f
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(zoomSettleRunnable)
        committedInkBitmap?.recycle()
        committedInkBitmap = null
    }
}
