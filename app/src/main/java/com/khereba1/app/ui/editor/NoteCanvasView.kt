package com.khereba1.app.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.khereba1.app.data.PageStrokesFile
import com.khereba1.app.data.PaperTemplate
import com.khereba1.app.data.ShapeKind
import com.khereba1.app.data.Stroke
import com.khereba1.app.data.StrokePoint
import com.khereba1.app.data.TextAnnotation
import com.khereba1.app.data.ToolType
import com.khereba1.app.engine.PaperTemplateRenderer
import com.khereba1.app.engine.PdfTile
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class NoteCanvasView(context: Context) : View(context) {

    var currentTool: ToolType = ToolType.PEN
    var currentShape: ShapeKind = ShapeKind.LINE
    var currentColorArgb: Long = 0xFF111827
    var currentWidthPx: Float = 5f
    var oneFingerDrawEnabled: Boolean = true
    var eraserHighlighterOnly: Boolean = false
    var pdfDarkMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var onPageDataChanged: ((PageStrokesFile) -> Unit)? = null
    var onPageSwipe: ((delta: Int) -> Unit)? = null
    var onZoomChanged: ((zoomScale: Float) -> Unit)? = null
    var onRequestSharpTile: ((normRect: RectF, zoomScale: Float) -> Unit)? = null
    var onTextTap: ((normX: Float, normY: Float) -> Unit)? = null
    var onSelectionChanged: ((count: Int) -> Unit)? = null

    private var pageAspect: Float = PaperTemplateRenderer.A4_RATIO
    private var template: PaperTemplate = PaperTemplate.RULED
    private var pdfFullBitmap: Bitmap? = null
    private var pdfSharpTile: PdfTile? = null

    private var strokes: MutableList<Stroke> = mutableListOf()
    private var texts: MutableList<TextAnnotation> = mutableListOf()

    private var scale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f

    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private val activePoints = mutableListOf<StrokePoint>()
    private val activePath = Path()
    private var erasedInGesture = false

    // Lasso state
    private val lassoPolygon = mutableListOf<StrokePoint>()
    private val selectedIndices = mutableSetOf<Int>()
    private var draggingSelection = false
    private var lastDragNorm: StrokePoint? = null

    // Laser pointer temporary trail
    private val laserPoints = mutableListOf<StrokePoint>()
    private val clearLaserRunnable = Runnable {
        laserPoints.clear()
        invalidate()
    }

    // Pan / Pinch / Swipe state
    private var isGesturing = false
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastSpan = 0f
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeTriggered = false

    private val pageShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 0, 0, 0)
    }
    private val pdfInvertPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -0.92f, 0f, 0f, 0f, 240f,
                    0f, -0.92f, 0f, 0f, 242f,
                    0f, 0f, -0.92f, 0f, 245f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 184, 166)
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    }
    private val selectionBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 20, 184, 166)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val laserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(239, 68, 68)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 7f
    }

    private val tileRequestRunnable = Runnable {
        if (scale > 1.15f) {
            val vis = computeVisibleNormRect()
            if (vis != null) onRequestSharpTile?.invoke(vis, scale)
        } else {
            pdfSharpTile = null
            invalidate()
        }
    }

    fun updatePageContent(
        aspect: Float,
        paperTemplate: PaperTemplate,
        pdfBmp: Bitmap?,
        initialData: PageStrokesFile,
        resetViewport: Boolean
    ) {
        pageAspect = aspect.coerceIn(0.4f, 2.5f)
        template = paperTemplate
        pdfFullBitmap = pdfBmp
        pdfSharpTile = null
        strokes = initialData.strokes.toMutableList()
        texts = initialData.texts.toMutableList()
        selectedIndices.clear()
        onSelectionChanged?.invoke(0)
        if (resetViewport) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            onZoomChanged?.invoke(1f)
        }
        invalidate()
    }

    fun updateSharpTile(tile: PdfTile?) {
        pdfSharpTile = tile
        invalidate()
    }

    fun updateDataFromExternal(data: PageStrokesFile) {
        strokes = data.strokes.toMutableList()
        texts = data.texts.toMutableList()
        selectedIndices.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
    }

    fun deleteSelectedStrokes() {
        if (selectedIndices.isEmpty()) return
        val kept = strokes.filterIndexed { idx, _ -> idx !in selectedIndices }
        strokes = kept.toMutableList()
        selectedIndices.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
        emitChanged()
    }

    fun clearSelection() {
        selectedIndices.clear()
        lassoPolygon.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
    }

    fun resetZoom() {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        pdfSharpTile = null
        onZoomChanged?.invoke(1f)
        invalidate()
    }

    private fun emitChanged() {
        onPageDataChanged?.invoke(PageStrokesFile(strokes.toList(), texts.toList()))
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

    private fun screenToNormalized(sx: Float, sy: Float, clamp: Boolean = true): StrokePoint? {
        val base = computeBasePageRect()
        val cx = width * 0.5f
        val cy = height * 0.5f
        val pageX = (sx - offsetX - cx) / scale + cx
        val pageY = (sy - offsetY - cy) / scale + cy
        val nx = (pageX - base.left) / base.width()
        val ny = (pageY - base.top) / base.height()
        if (clamp && (nx < -0.02f || nx > 1.02f || ny < -0.02f || ny > 1.02f)) return null
        return StrokePoint(nx.coerceIn(0f, 1f), ny.coerceIn(0f, 1f))
    }

    private fun computeVisibleNormRect(): RectF? {
        if (width <= 0 || height <= 0) return null
        val tl = screenToNormalized(0f, 0f, clamp = false) ?: return null
        val br = screenToNormalized(width.toFloat(), height.toFloat(), clamp = false) ?: return null
        val margin = 0.04f
        val rect = RectF(
            (tl.x - margin).coerceIn(0f, 1f),
            (tl.y - margin).coerceIn(0f, 1f),
            (br.x + margin).coerceIn(0f, 1f),
            (br.y + margin).coerceIn(0f, 1f)
        )
        return if (rect.width() > 0.02f && rect.height() > 0.02f) rect else null
    }

    private fun selectionBounds(base: RectF): RectF? {
        if (selectedIndices.isEmpty()) return null
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        for (idx in selectedIndices) {
            val st = strokes.getOrNull(idx) ?: continue
            for (pt in st.points) {
                minX = min(minX, pt.x)
                minY = min(minY, pt.y)
                maxX = max(maxX, pt.x)
                maxY = max(maxY, pt.y)
            }
        }
        if (minX > maxX) return null
        val pad = 10f / scale
        return RectF(
            base.left + minX * base.width() - pad,
            base.top + minY * base.height() - pad,
            base.left + maxX * base.width() + pad,
            base.top + maxY * base.height() + pad
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val base = computeBasePageRect()
        if (base.width() <= 1f || base.height() <= 1f) return

        canvas.save()
        val cx = width * 0.5f
        val cy = height * 0.5f
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale, cx, cy)

        // Subtle sheet shadow
        canvas.drawRoundRect(
            base.left + 3f, base.top + 6f, base.right + 3f, base.bottom + 6f,
            8f, 8f, pageShadowPaint
        )

        // 1. Background layer (PDF base + sharp zoomed tile overlay OR crisp vector paper template)
        val pdfBase = pdfFullBitmap
        val pdfPaint = if (pdfDarkMode) pdfInvertPaint else null
        if (pdfBase != null && !pdfBase.isRecycled) {
            canvas.drawBitmap(pdfBase, null, base, pdfPaint)
            val tile = pdfSharpTile
            if (tile != null && !tile.bitmap.isRecycled && scale > 1.1f) {
                val dest = RectF(
                    base.left + tile.normRect.left * base.width(),
                    base.top + tile.normRect.top * base.height(),
                    base.left + tile.normRect.right * base.width(),
                    base.top + tile.normRect.bottom * base.height()
                )
                canvas.drawBitmap(tile.bitmap, null, dest, pdfPaint)
            }
        } else {
            canvas.save()
            canvas.translate(base.left, base.top)
            canvas.clipRect(0f, 0f, base.width(), base.height())
            PaperTemplateRenderer.drawTemplate(canvas, base.width().roundToInt(), base.height().roundToInt(), template)
            canvas.restore()
        }

        // 2. Vector Ink & Text Layer — drawn directly in vector space so it is INFINITELY SHARP at any zoom!
        canvas.save()
        canvas.translate(base.left, base.top)
        canvas.clipRect(0f, 0f, base.width(), base.height())

        for (st in strokes) {
            PaperTemplateRenderer.drawStroke(canvas, st, base.width(), base.height())
        }
        for (note in texts) {
            PaperTemplateRenderer.drawTextAnnotation(canvas, note, base.width(), base.height())
        }

        // 3. Active Live Stroke / Shape / Laser / Lasso
        val strokeScale = base.width() / PaperTemplateRenderer.LOGICAL_WIDTH
        if (activePoints.isNotEmpty()) {
            activePaint.color = currentColorArgb.toInt()
            activePaint.strokeWidth = max(1.2f, (if (currentTool == ToolType.HIGHLIGHTER) currentWidthPx * 3.8f else currentWidthPx) * strokeScale)
            activePaint.alpha = if (currentTool == ToolType.HIGHLIGHTER) 90 else 255

            if (currentTool == ToolType.SHAPE && activePoints.size >= 2) {
                PaperTemplateRenderer.drawShape(
                    canvas,
                    currentShape,
                    activePoints.first().x * base.width(),
                    activePoints.first().y * base.height(),
                    activePoints.last().x * base.width(),
                    activePoints.last().y * base.height(),
                    activePaint
                )
            } else if (currentTool == ToolType.PEN || currentTool == ToolType.HIGHLIGHTER) {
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
            }
        }

        // Lasso polygon preview
        if (lassoPolygon.size > 1) {
            val lp = Path()
            lp.moveTo(lassoPolygon[0].x * base.width(), lassoPolygon[0].y * base.height())
            for (i in 1 until lassoPolygon.size) {
                lp.lineTo(lassoPolygon[i].x * base.width(), lassoPolygon[i].y * base.height())
            }
            lassoPaint.strokeWidth = 2.5f / scale
            canvas.drawPath(lp, lassoPaint)
        }

        // Laser trail
        if (laserPoints.size > 1) {
            val lp = Path()
            lp.moveTo(laserPoints[0].x * base.width(), laserPoints[0].y * base.height())
            for (i in 1 until laserPoints.size) {
                lp.lineTo(laserPoints[i].x * base.width(), laserPoints[i].y * base.height())
            }
            laserPaint.strokeWidth = 7f / scale
            canvas.drawPath(lp, laserPaint)
        }

        canvas.restore()

        // Selection bounding box
        selectionBounds(base)?.let { box ->
            selectionBoxPaint.strokeWidth = 2.5f / scale
            canvas.drawRoundRect(box, 8f / scale, 8f / scale, selectionBoxPaint)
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
                    val pt = screenToNormalized(event.x, event.y) ?: return true

                    if (currentTool == ToolType.TEXT) {
                        onTextTap?.invoke(pt.x, pt.y)
                        return true
                    }

                    if (currentTool == ToolType.LASSO) {
                        val base = computeBasePageRect()
                        val box = selectionBounds(base)
                        val cx = width * 0.5f
                        val cy = height * 0.5f
                        val px = (event.x - offsetX - cx) / scale + cx
                        val py = (event.y - offsetY - cy) / scale + cy
                        if (box != null && box.contains(px, py)) {
                            draggingSelection = true
                            lastDragNorm = pt
                        } else {
                            draggingSelection = false
                            selectedIndices.clear()
                            onSelectionChanged?.invoke(0)
                            lassoPolygon.clear()
                            lassoPolygon.add(pt)
                        }
                        activePointerId = event.getPointerId(0)
                        invalidate()
                        return true
                    }

                    if (currentTool == ToolType.LASER) {
                        removeCallbacks(clearLaserRunnable)
                        laserPoints.clear()
                        laserPoints.add(pt)
                        activePointerId = event.getPointerId(0)
                        invalidate()
                        return true
                    }

                    activePointerId = event.getPointerId(0)
                    activePoints.clear()
                    activePath.reset()
                    erasedInGesture = false
                    handleDrawPoint(pt.copy(p = event.pressure), isStart = true, isEraserStylus = primaryTool == MotionEvent.TOOL_TYPE_ERASER)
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
                    } else if (activePointerId != MotionEvent.INVALID_POINTER_ID && (currentTool == ToolType.PEN || currentTool == ToolType.HIGHLIGHTER)) {
                        commitActiveStroke()
                    }
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    draggingSelection = false
                    lassoPolygon.clear()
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
                        if (currentTool == ToolType.LASSO) {
                            screenToNormalized(event.getX(idx), event.getY(idx))?.let { pt ->
                                if (draggingSelection) {
                                    val prev = lastDragNorm ?: pt
                                    val dx = pt.x - prev.x
                                    val dy = pt.y - prev.y
                                    lastDragNorm = pt
                                    for (sIdx in selectedIndices) {
                                        val st = strokes.getOrNull(sIdx) ?: continue
                                        strokes[sIdx] = st.copy(
                                            points = st.points.map { p ->
                                                p.copy(x = (p.x + dx).coerceIn(0f, 1f), y = (p.y + dy).coerceIn(0f, 1f))
                                            }
                                        )
                                    }
                                } else {
                                    lassoPolygon.add(pt)
                                }
                                invalidate()
                            }
                            return true
                        }

                        if (currentTool == ToolType.LASER) {
                            screenToNormalized(event.getX(idx), event.getY(idx))?.let { pt ->
                                laserPoints.add(pt)
                                if (laserPoints.size > 40) laserPoints.removeAt(0)
                                invalidate()
                            }
                            return true
                        }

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
                    when {
                        currentTool == ToolType.LASSO -> {
                            if (draggingSelection) {
                                draggingSelection = false
                                emitChanged()
                            } else if (lassoPolygon.size >= 3) {
                                selectStrokesInsideLasso()
                            }
                            lassoPolygon.clear()
                            invalidate()
                        }
                        currentTool == ToolType.LASER -> {
                            postDelayed(clearLaserRunnable, 1200)
                        }
                        currentTool == ToolType.ERASER || primaryTool == MotionEvent.TOOL_TYPE_ERASER -> {
                            if (erasedInGesture) emitChanged()
                        }
                        else -> commitActiveStroke()
                    }
                }
                if (isGesturing) {
                    scheduleSharpTile()
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isGesturing = false
                lastSpan = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scheduleSharpTile() {
        removeCallbacks(tileRequestRunnable)
        postDelayed(tileRequestRunnable, 160)
    }

    private fun selectStrokesInsideLasso() {
        selectedIndices.clear()
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        for (p in lassoPolygon) {
            minX = min(minX, p.x); minY = min(minY, p.y)
            maxX = max(maxX, p.x); maxY = max(maxY, p.y)
        }
        val box = RectF(minX, minY, maxX, maxY)
        strokes.forEachIndexed { idx, st ->
            if (st.points.any { box.contains(it.x, it.y) }) {
                selectedIndices.add(idx)
            }
        }
        onSelectionChanged?.invoke(selectedIndices.size)
    }

    private fun handleDrawPoint(pt: StrokePoint, isStart: Boolean, isEraserStylus: Boolean) {
        if (currentTool == ToolType.ERASER || isEraserStylus) {
            eraseNear(pt)
            return
        }
        if (currentTool == ToolType.SHAPE) {
            if (isStart) {
                activePoints.clear()
                activePoints.add(pt)
                activePoints.add(pt)
            } else if (activePoints.size >= 2) {
                activePoints[1] = pt
            }
            invalidate()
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
        if (hypot((pt.x - prev.x).toDouble(), (pt.y - prev.y).toDouble()) < 0.001) return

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
            points = activePoints.toList(),
            shapeKind = if (currentTool == ToolType.SHAPE) currentShape else null
        )
        strokes.add(newStroke)
        activePoints.clear()
        activePath.reset()
        invalidate()
        emitChanged()
    }

    private fun eraseNear(pt: StrokePoint) {
        val threshold = 0.025f / scale.coerceIn(1f, 3f)
        val beforeStrokes = strokes.size
        strokes.removeAll { st ->
            if (eraserHighlighterOnly && st.tool != ToolType.HIGHLIGHTER) return@removeAll false
            st.points.any { p ->
                hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble()) < threshold
            }
        }
        val beforeTexts = texts.size
        if (!eraserHighlighterOnly) {
            texts.removeAll { note ->
                hypot((note.x - pt.x).toDouble(), (note.y - pt.y).toDouble()) < threshold * 2f
            }
        }
        if (strokes.size != beforeStrokes || texts.size != beforeTexts) {
            erasedInGesture = true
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
                val newScale = (scale * factor).coerceIn(0.6f, 6.0f)
                if (newScale != scale) {
                    scale = newScale
                    onZoomChanged?.invoke(scale)
                }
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
            val maxPanX = width * (scale - 0.4f)
            val maxPanY = height * (scale - 0.4f)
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
        removeCallbacks(tileRequestRunnable)
        removeCallbacks(clearLaserRunnable)
    }
}
