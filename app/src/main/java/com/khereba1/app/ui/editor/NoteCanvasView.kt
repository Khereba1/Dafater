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
import android.view.HapticFeedbackConstants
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

private enum class TwoFingerIntent { UNDECIDED, PAGE_SWIPE, ZOOM_PAN }
enum class LaserMode { TRAIL, MULTI_STROKE, DOT }

class NoteCanvasView(context: Context) : View(context) {

    var currentTool: ToolType = ToolType.PEN
    var currentShape: ShapeKind = ShapeKind.LINE
    var currentColorArgb: Long = 0xFF111827
    var currentWidthPx: Float = 5f
    var oneFingerDrawEnabled: Boolean = true

    // Eraser settings (default: Partial / Touch-Spot Only)
    var eraserPartialMode: Boolean = true
    var eraserHighlighterOnly: Boolean = false
    var eraserSizeNorm: Float = 0.025f
    var holdToEraseEnabled: Boolean = true

    // Laser settings (3 modes + custom color)
    var laserMode: LaserMode = LaserMode.TRAIL
    var laserColorArgb: Long = 0xFFEF4444L
    var rtlPageFlip: Boolean = false
    var zoomLocked: Boolean = false

    var wristGuardHeightPx: Float = 0f
        set(value) {
            if (field != value) {
                field = value.coerceAtLeast(0f)
                invalidate()
            }
        }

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
    var onEditTextTap: ((TextAnnotation) -> Unit)? = null
    var onSelectionChanged: ((count: Int) -> Unit)? = null
    var onCanvasTouchStart: (() -> Unit)? = null

    private var pageAspect: Float = PaperTemplateRenderer.A4_RATIO
    private var template: PaperTemplate = PaperTemplate.RULED
    private var pdfFullBitmap: Bitmap? = null
    private var pdfSharpTile: PdfTile? = null

    private var strokes: MutableList<Stroke> = mutableListOf()
    private var texts: MutableList<TextAnnotation> = mutableListOf()

    private var scale: Float = 1f
    private var offsetX: Float = 0f
    private var offsetY: Float = 0f
    private var pageSwipeDragX: Float = 0f

    private val ignoredPalmIds = mutableSetOf<Int>()

    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private val activePoints = mutableListOf<StrokePoint>()
    private val activePath = Path()
    private var erasedInGesture = false
    private var eraserCursorNorm: StrokePoint? = null

    // Outer margin dedicated 1-finger page-flip state (no zoom, no draw!)
    private var marginSwipePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var marginSwipeStartX: Float = 0f
    private var marginSwipeStartTime: Long = 0L

    // Hold-to-Erase state while Pen is active
    private var isTempErasing = false
    private var holdStartScreenX = 0f
    private var holdStartScreenY = 0f
    private var holdStartNorm: StrokePoint? = null
    private fun supportsHoldToErase(): Boolean =
        currentTool == ToolType.PEN || currentTool == ToolType.HIGHLIGHTER || currentTool == ToolType.SHAPE

    private val holdToEraseRunnable = Runnable {
        if (activePointerId != MotionEvent.INVALID_POINTER_ID && !isGesturing && holdToEraseEnabled && supportsHoldToErase()) {
            isTempErasing = true
            activePoints.clear()
            activePath.reset()
            erasedInGesture = false
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            holdStartNorm?.let { pt ->
                eraserCursorNorm = pt
                eraseNear(pt)
            }
            invalidate()
        }
    }

    // Lasso state (supports BOTH strokes AND text annotations!)
    private val lassoPolygon = mutableListOf<StrokePoint>()
    private val selectedIndices = mutableSetOf<Int>()
    private val selectedTextIndices = mutableSetOf<Int>()
    private var draggingSelection = false
    private var resizingSelection = false
    private var lastDragNorm: StrokePoint? = null
    private var resizeAnchorX = 0f
    private var resizeAnchorY = 0f
    private var resizeStartDist = 1f
    private var resizeSnapshot: Map<Int, Stroke> = emptyMap()
    private var resizeTextSnapshot: Map<Int, TextAnnotation> = emptyMap()

    // Laser state (supports Quick Trail, Multi-Stroke Explain, and Dot Only)
    private val laserPoints = mutableListOf<StrokePoint>()
    private val laserMultiStrokes = mutableListOf<MutableList<StrokePoint>>()
    private var laserDotPos: StrokePoint? = null
    private val clearLaserRunnable = Runnable {
        laserPoints.clear()
        laserMultiStrokes.clear()
        laserDotPos = null
        invalidate()
    }

    // Pan / Pinch / Intent-Locked Swipe + Edge Overscroll state
    private var isGesturing = false
    private var twoFingerIntent = TwoFingerIntent.UNDECIDED
    private var pinchUnlocked = false
    private var edgeOverscrollX = 0f
    private var initialPinchSpan = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var lastSpan = 0f
    private var swipeStartX = 0f
    private var swipeStartY = 0f
    private var swipeStartTime = 0L

    private val pageShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(55, 0, 0, 0)
    }
    private val pdfNormalPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pdfInvertPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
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
        color = Color.argb(210, 20, 184, 166)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val resizeHandleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 184, 166)
        style = Paint.Style.FILL
    }
    private val resizeHandleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val laserTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(239, 68, 68)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 7f
    }
    private val laserGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(95, 239, 68, 68)
        style = Paint.Style.FILL
    }
    private val laserCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(239, 68, 68)
        style = Paint.Style.FILL
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(185, 20, 184, 166)
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val tempEraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 248, 113, 113)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val wristGuardBgPaint = Paint().apply {
        color = Color.argb(185, 17, 25, 30)
        style = Paint.Style.FILL
    }
    private val wristGuardBorderPaint = Paint().apply {
        color = Color.argb(140, 20, 184, 166)
        style = Paint.Style.STROKE
        strokeWidth = 3f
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
        selectedTextIndices.clear()
        pageSwipeDragX = 0f
        onSelectionChanged?.invoke(0)
        if (resetViewport) {
            scale = 1f
            offsetX = 0f
            offsetY = 0f
            onZoomChanged?.invoke(1f)
        } else {
            // Preserve locked zoom across pages, re-centered cleanly & trigger sharp tile render
            offsetX = 0f
            offsetY = 0f
            if (scale > 1.15f) scheduleSharpTile()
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
        selectedTextIndices.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
    }

    fun scaleSelectedStrokes(factor: Float) {
        if (selectedIndices.isEmpty() && selectedTextIndices.isEmpty()) return
        val normBox = selectionNormBounds() ?: return
        val cx = normBox.centerX()
        val cy = normBox.centerY()
        val f = factor.coerceIn(0.4f, 2.5f)
        for (idx in selectedIndices) {
            val st = strokes.getOrNull(idx) ?: continue
            strokes[idx] = st.copy(
                widthPx = (st.widthPx * f).coerceIn(1.5f, 42f),
                points = st.points.map { p ->
                    p.copy(
                        x = (cx + (p.x - cx) * f).coerceIn(0f, 1f),
                        y = (cy + (p.y - cy) * f).coerceIn(0f, 1f)
                    )
                }
            )
        }
        for (idx in selectedTextIndices) {
            val note = texts.getOrNull(idx) ?: continue
            texts[idx] = note.copy(
                x = (cx + (note.x - cx) * f).coerceIn(0f, 0.95f),
                y = (cy + (note.y - cy) * f).coerceIn(0.02f, 0.98f),
                sizeSp = (note.sizeSp * f).coerceIn(14f, 84f)
            )
        }
        invalidate()
        emitChanged()
    }

    fun recolorSelectedStrokes(newColorArgb: Long) {
        if (selectedIndices.isEmpty() && selectedTextIndices.isEmpty()) return
        for (idx in selectedIndices) {
            val st = strokes.getOrNull(idx) ?: continue
            strokes[idx] = st.copy(colorArgb = newColorArgb)
        }
        for (idx in selectedTextIndices) {
            val note = texts.getOrNull(idx) ?: continue
            texts[idx] = note.copy(colorArgb = newColorArgb)
        }
        invalidate()
        emitChanged()
    }

    fun duplicateSelectedStrokes() {
        if (selectedIndices.isEmpty() && selectedTextIndices.isEmpty()) return
        val newIndices = mutableSetOf<Int>()
        for (idx in selectedIndices.sorted()) {
            val st = strokes.getOrNull(idx) ?: continue
            val copy = st.copy(
                points = st.points.map { p ->
                    p.copy(x = (p.x + 0.03f).coerceIn(0f, 1f), y = (p.y + 0.03f).coerceIn(0f, 1f))
                }
            )
            strokes.add(copy)
            newIndices.add(strokes.lastIndex)
        }
        val newTextIndices = mutableSetOf<Int>()
        for (idx in selectedTextIndices.sorted()) {
            val note = texts.getOrNull(idx) ?: continue
            val copy = note.copy(
                id = java.util.UUID.randomUUID().toString(),
                x = (note.x + 0.03f).coerceIn(0f, 0.95f),
                y = (note.y + 0.03f).coerceIn(0.02f, 0.98f)
            )
            texts.add(copy)
            newTextIndices.add(texts.lastIndex)
        }
        selectedIndices.clear()
        selectedIndices.addAll(newIndices)
        selectedTextIndices.clear()
        selectedTextIndices.addAll(newTextIndices)
        onSelectionChanged?.invoke(selectedIndices.size + selectedTextIndices.size)
        invalidate()
        emitChanged()
    }

    fun deleteSelectedStrokes() {
        if (selectedIndices.isEmpty() && selectedTextIndices.isEmpty()) return
        strokes = strokes.filterIndexed { idx, _ -> idx !in selectedIndices }.toMutableList()
        texts = texts.filterIndexed { idx, _ -> idx !in selectedTextIndices }.toMutableList()
        selectedIndices.clear()
        selectedTextIndices.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
        emitChanged()
    }

    fun clearSelection() {
        selectedIndices.clear()
        selectedTextIndices.clear()
        lassoPolygon.clear()
        onSelectionChanged?.invoke(0)
        invalidate()
    }

    private fun textNormBounds(note: TextAnnotation): RectF {
        val lines = note.text.lines()
        val maxChars = (lines.maxOfOrNull { it.length } ?: 1).coerceAtLeast(2)
        val charW = (note.sizeSp * 0.56f) / PaperTemplateRenderer.LOGICAL_WIDTH
        val lineH = (note.sizeSp * 1.32f) / (PaperTemplateRenderer.LOGICAL_WIDTH * pageAspect)
        val w = (maxChars * charW).coerceIn(0.05f, 0.85f)
        val top = (note.y - lineH * 0.85f).coerceIn(0f, 1f)
        val bottom = (note.y + (lines.size - 1) * lineH + lineH * 0.3f).coerceIn(0f, 1f)
        return RectF(note.x.coerceIn(0f, 1f), top, (note.x + w).coerceIn(0f, 1f), bottom)
    }

    fun resetZoom() {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
        pageSwipeDragX = 0f
        pdfSharpTile = null
        onZoomChanged?.invoke(1f)
        invalidate()
    }

    private fun emitChanged() {
        onPageDataChanged?.invoke(PageStrokesFile(strokes.toList(), texts.toList()))
    }

    private fun isInsideWristGuard(screenY: Float): Boolean {
        return wristGuardHeightPx > 0f && screenY >= (height - wristGuardHeightPx)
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

    /** Returns true if screen point (sx, sy) lies inside the visible page frame. */
    private fun isInsidePageFrame(sx: Float, sy: Float): Boolean {
        val base = computeBasePageRect()
        val cx = width * 0.5f
        val cy = height * 0.5f
        val pageX = (sx - offsetX - pageSwipeDragX - cx) / scale + cx
        val pageY = (sy - offsetY - cy) / scale + cy
        return base.contains(pageX, pageY)
    }

    private fun screenToNormalized(sx: Float, sy: Float, clamp: Boolean = true): StrokePoint? {
        val base = computeBasePageRect()
        val cx = width * 0.5f
        val cy = height * 0.5f
        val pageX = (sx - offsetX - pageSwipeDragX - cx) / scale + cx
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

    private fun selectionNormBounds(): RectF? {
        if (selectedIndices.isEmpty() && selectedTextIndices.isEmpty()) return null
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
        for (idx in selectedTextIndices) {
            val note = texts.getOrNull(idx) ?: continue
            val tb = textNormBounds(note)
            minX = min(minX, tb.left)
            minY = min(minY, tb.top)
            maxX = max(maxX, tb.right)
            maxY = max(maxY, tb.bottom)
        }
        return if (minX <= maxX) RectF(minX, minY, maxX, maxY) else null
    }

    private fun selectionBounds(base: RectF): RectF? {
        val nb = selectionNormBounds() ?: return null
        val pad = 12f / scale
        return RectF(
            base.left + nb.left * base.width() - pad,
            base.top + nb.top * base.height() - pad,
            base.left + nb.right * base.width() + pad,
            base.top + nb.bottom * base.height() + pad
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.clipRect(0, 0, width, height)
        val base = computeBasePageRect()
        if (base.width() <= 1f || base.height() <= 1f) return

        canvas.save()
        val cx = width * 0.5f
        val cy = height * 0.5f
        canvas.translate(offsetX + pageSwipeDragX, offsetY)
        canvas.scale(scale, scale, cx, cy)

        canvas.drawRoundRect(
            base.left + 3f, base.top + 6f, base.right + 3f, base.bottom + 6f,
            8f, 8f, pageShadowPaint
        )

        val isDarkPaper = pdfDarkMode && pdfFullBitmap != null

        // 1. Background
        val pdfBase = pdfFullBitmap
        val pdfPaint = if (pdfDarkMode) pdfInvertPaint else pdfNormalPaint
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

        // 2. Layered Vector Ink & Text
        canvas.save()
        canvas.translate(base.left, base.top)
        canvas.clipRect(0f, 0f, base.width(), base.height())

        val strokeScale = base.width() / PaperTemplateRenderer.LOGICAL_WIDTH

        for (st in strokes) {
            if (st.tool == ToolType.HIGHLIGHTER) {
                PaperTemplateRenderer.drawStroke(canvas, st, base.width(), base.height(), isDarkPaper)
            }
        }
        if (activePoints.isNotEmpty() && currentTool == ToolType.HIGHLIGHTER && !isTempErasing) {
            drawActiveLivePath(canvas, base, strokeScale, isDarkPaper)
        }

        for (st in strokes) {
            if (st.tool != ToolType.HIGHLIGHTER) {
                PaperTemplateRenderer.drawStroke(canvas, st, base.width(), base.height(), isDarkPaper)
            }
        }
        if (activePoints.isNotEmpty() && (currentTool == ToolType.PEN || currentTool == ToolType.SHAPE) && !isTempErasing) {
            drawActiveLivePath(canvas, base, strokeScale, isDarkPaper)
        }

        for (note in texts) {
            PaperTemplateRenderer.drawTextAnnotation(canvas, note, base.width(), base.height())
        }

        if (lassoPolygon.size > 1) {
            val lp = Path()
            lp.moveTo(lassoPolygon[0].x * base.width(), lassoPolygon[0].y * base.height())
            for (i in 1 until lassoPolygon.size) {
                lp.lineTo(lassoPolygon[i].x * base.width(), lassoPolygon[i].y * base.height())
            }
            lassoPaint.strokeWidth = 2.5f / scale
            canvas.drawPath(lp, lassoPaint)
        }

        // Eraser visual cursor (teal for normal eraser, coral-red for Hold-to-Erase)
        eraserCursorNorm?.let { ep ->
            val radiusPx = (eraserSizeNorm / scale.coerceIn(1f, 3f)) * base.width()
            val p = if (isTempErasing) tempEraserCursorPaint else eraserCursorPaint
            p.strokeWidth = 2.5f / scale
            canvas.drawCircle(ep.x * base.width(), ep.y * base.height(), radiusPx, p)
        }

        // Sync laser paints with selected laserColorArgb
        val lc = laserColorArgb.toInt()
        laserTrailPaint.color = lc
        laserCorePaint.color = lc
        laserGlowPaint.color = Color.argb(95, Color.red(lc), Color.green(lc), Color.blue(lc))

        when (laserMode) {
            LaserMode.DOT -> {
                laserDotPos?.let { dp ->
                    val lx = dp.x * base.width()
                    val ly = dp.y * base.height()
                    canvas.drawCircle(lx, ly, 16f / scale, laserGlowPaint)
                    canvas.drawCircle(lx, ly, 7f / scale, laserCorePaint)
                }
            }
            LaserMode.MULTI_STROKE -> {
                laserTrailPaint.strokeWidth = 7f / scale
                for (seg in laserMultiStrokes) {
                    if (seg.size > 1) {
                        val lp = Path()
                        lp.moveTo(seg[0].x * base.width(), seg[0].y * base.height())
                        for (i in 1 until seg.size) {
                            lp.lineTo(seg[i].x * base.width(), seg[i].y * base.height())
                        }
                        canvas.drawPath(lp, laserTrailPaint)
                    } else if (seg.size == 1) {
                        canvas.drawCircle(seg[0].x * base.width(), seg[0].y * base.height(), 5f / scale, laserCorePaint)
                    }
                }
                laserMultiStrokes.lastOrNull()?.lastOrNull()?.let { tip ->
                    val lx = tip.x * base.width()
                    val ly = tip.y * base.height()
                    canvas.drawCircle(lx, ly, 12f / scale, laserGlowPaint)
                    canvas.drawCircle(lx, ly, 5f / scale, laserCorePaint)
                }
            }
            LaserMode.TRAIL -> {
                if (laserPoints.size > 1) {
                    val lp = Path()
                    lp.moveTo(laserPoints[0].x * base.width(), laserPoints[0].y * base.height())
                    for (i in 1 until laserPoints.size) {
                        lp.lineTo(laserPoints[i].x * base.width(), laserPoints[i].y * base.height())
                    }
                    laserTrailPaint.strokeWidth = 7f / scale
                    canvas.drawPath(lp, laserTrailPaint)
                }
                laserPoints.lastOrNull()?.let { tip ->
                    val lx = tip.x * base.width()
                    val ly = tip.y * base.height()
                    canvas.drawCircle(lx, ly, 12f / scale, laserGlowPaint)
                    canvas.drawCircle(lx, ly, 5f / scale, laserCorePaint)
                }
            }
        }

        canvas.restore()

        selectionBounds(base)?.let { box ->
            selectionBoxPaint.strokeWidth = 2.5f / scale
            canvas.drawRoundRect(box, 8f / scale, 8f / scale, selectionBoxPaint)
            val handleR = 13f / scale
            resizeHandleStroke.strokeWidth = 3f / scale
            canvas.drawCircle(box.right, box.bottom, handleR, resizeHandleFill)
            canvas.drawCircle(box.right, box.bottom, handleR, resizeHandleStroke)
        }

        canvas.restore()

        // 3. Wrist Guard zone
        if (wristGuardHeightPx > 0f) {
            val topY = height - wristGuardHeightPx
            canvas.drawRect(0f, topY, width.toFloat(), height.toFloat(), wristGuardBgPaint)
            canvas.drawLine(0f, topY, width.toFloat(), topY, wristGuardBorderPaint)
        }
    }

    private fun drawActiveLivePath(canvas: Canvas, base: RectF, strokeScale: Float, isDarkPaper: Boolean) {
        activePaint.color = currentColorArgb.toInt()
        activePaint.strokeWidth = max(1.2f, (if (currentTool == ToolType.HIGHLIGHTER) currentWidthPx * 3.8f else currentWidthPx) * strokeScale)
        if (currentTool == ToolType.HIGHLIGHTER) {
            activePaint.alpha = if (isDarkPaper) 95 else 135
            PaperTemplateRenderer.applyMultiplyBlend(activePaint, !isDarkPaper)
        } else {
            activePaint.alpha = 255
            PaperTemplateRenderer.applyMultiplyBlend(activePaint, false)
        }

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
        } else if (activePoints.size == 1) {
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

    private fun nonPalmIndices(event: MotionEvent): List<Int> {
        val list = ArrayList<Int>(event.pointerCount)
        for (i in 0 until event.pointerCount) {
            val pid = event.getPointerId(i)
            if (pid !in ignoredPalmIds) list.add(i)
        }
        return list
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIdx = event.actionIndex
        val actionPid = event.getPointerId(actionIdx)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                ignoredPalmIds.clear()
                marginSwipePointerId = MotionEvent.INVALID_POINTER_ID
                pageSwipeDragX = 0f

                if (isInsideWristGuard(event.getY(0))) {
                    ignoredPalmIds.add(actionPid)
                    return true
                }

                onCanvasTouchStart?.invoke()

                // Touch OUTSIDE the page frame -> Dedicated 1-finger page-flip zone (NEVER zooms, NEVER draws!)
                if (!isInsidePageFrame(event.getX(0), event.getY(0))) {
                    marginSwipePointerId = actionPid
                    marginSwipeStartX = event.getX(0)
                    marginSwipeStartTime = System.currentTimeMillis()
                    return true
                }

                startSinglePointerAction(event, 0)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Any touch inside Wrist Guard is silently ignored without disturbing active pen/eraser!
                if (isInsideWristGuard(event.getY(actionIdx))) {
                    ignoredPalmIds.add(actionPid)
                    return true
                }

                onCanvasTouchStart?.invoke()

                // If currently in an outer-margin swipe, ignore extra fingers (margins never zoom!)
                if (marginSwipePointerId != MotionEvent.INVALID_POINTER_ID) {
                    return true
                }

                // If this new pointer is outside the page frame and we haven't started drawing yet
                val valid = nonPalmIndices(event)
                if (valid.size == 1) {
                    if (!isInsidePageFrame(event.getX(actionIdx), event.getY(actionIdx))) {
                        marginSwipePointerId = actionPid
                        marginSwipeStartX = event.getX(actionIdx)
                        marginSwipeStartTime = System.currentTimeMillis()
                        return true
                    }
                    startSinglePointerAction(event, actionIdx)
                    return true
                }

                // 2+ valid pointers inside the page -> switch to Intent-Locked 2-finger gesture
                if (!isInsidePageFrame(event.getX(actionIdx), event.getY(actionIdx))) {
                    return true
                }

                removeCallbacks(holdToEraseRunnable)
                isTempErasing = false

                val primaryTool = event.getToolType(valid[0])
                val isStylus = primaryTool == MotionEvent.TOOL_TYPE_STYLUS || primaryTool == MotionEvent.TOOL_TYPE_ERASER
                if (!isStylus) {
                    if (activePointerId != MotionEvent.INVALID_POINTER_ID && activePoints.size <= 4) {
                        activePoints.clear()
                        activePath.reset()
                    } else if (activePointerId != MotionEvent.INVALID_POINTER_ID && (currentTool == ToolType.PEN || currentTool == ToolType.HIGHLIGHTER)) {
                        commitActiveStroke()
                    }
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    eraserCursorNorm = null
                    draggingSelection = false
                    resizingSelection = false
                    lassoPolygon.clear()
                    isGesturing = true
                    pinchUnlocked = false
                    edgeOverscrollX = 0f
                    twoFingerIntent = if (scale > 1.06f) TwoFingerIntent.ZOOM_PAN else TwoFingerIntent.UNDECIDED
                    updateGestureFocus(event, valid)
                    initialPinchSpan = lastSpan
                    swipeStartX = lastFocusX
                    swipeStartY = lastFocusY
                    swipeStartTime = System.currentTimeMillis()
                    pageSwipeDragX = 0f
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // Handle dedicated outer-margin 1-finger page flip
                if (marginSwipePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val idx = event.findPointerIndex(marginSwipePointerId)
                    if (idx >= 0) {
                        val dx = event.getX(idx) - marginSwipeStartX
                        pageSwipeDragX = dx.coerceIn(-width * 0.45f, width * 0.45f)
                        invalidate()
                    }
                    return true
                }

                if (activePointerId != MotionEvent.INVALID_POINTER_ID && !isGesturing) {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx >= 0) {
                        // Cancel hold-to-erase only if user clearly starts writing (> 34px) before 380ms
                        if (!isTempErasing && supportsHoldToErase() && holdToEraseEnabled) {
                            val moveDist = hypot((event.getX(idx) - holdStartScreenX).toDouble(), (event.getY(idx) - holdStartScreenY).toDouble())
                            if (moveDist > 34.0) {
                                removeCallbacks(holdToEraseRunnable)
                            }
                        }

                        if (isTempErasing) {
                            screenToNormalized(event.getX(idx), event.getY(idx), clamp = false)?.let { pt ->
                                eraserCursorNorm = pt
                                eraseNear(pt)
                                invalidate()
                            }
                            return true
                        }

                        if (currentTool == ToolType.LASSO) {
                            screenToNormalized(event.getX(idx), event.getY(idx))?.let { pt ->
                                if (resizingSelection) {
                                    val dist = hypot((pt.x - resizeAnchorX).toDouble(), (pt.y - resizeAnchorY).toDouble()).toFloat()
                                    val factor = (dist / max(0.015f, resizeStartDist)).coerceIn(0.25f, 4.0f)
                                    for ((sIdx, orig) in resizeSnapshot) {
                                        if (sIdx in strokes.indices) {
                                            strokes[sIdx] = orig.copy(
                                                widthPx = (orig.widthPx * factor).coerceIn(1.5f, 42f),
                                                points = orig.points.map { p ->
                                                    p.copy(
                                                        x = (resizeAnchorX + (p.x - resizeAnchorX) * factor).coerceIn(0f, 1f),
                                                        y = (resizeAnchorY + (p.y - resizeAnchorY) * factor).coerceIn(0f, 1f)
                                                    )
                                                }
                                            )
                                        }
                                    }
                                    for ((tIdx, orig) in resizeTextSnapshot) {
                                        if (tIdx in texts.indices) {
                                            texts[tIdx] = orig.copy(
                                                x = (resizeAnchorX + (orig.x - resizeAnchorX) * factor).coerceIn(0f, 0.95f),
                                                y = (resizeAnchorY + (orig.y - resizeAnchorY) * factor).coerceIn(0.02f, 0.98f),
                                                sizeSp = (orig.sizeSp * factor).coerceIn(14f, 84f)
                                            )
                                        }
                                    }
                                } else if (draggingSelection) {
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
                                    for (tIdx in selectedTextIndices) {
                                        val note = texts.getOrNull(tIdx) ?: continue
                                        texts[tIdx] = note.copy(
                                            x = (note.x + dx).coerceIn(0f, 0.95f),
                                            y = (note.y + dy).coerceIn(0.02f, 0.98f)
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
                                when (laserMode) {
                                    LaserMode.DOT -> laserDotPos = pt
                                    LaserMode.MULTI_STROKE -> {
                                        if (laserMultiStrokes.isEmpty()) laserMultiStrokes.add(mutableListOf())
                                        laserMultiStrokes.last().add(pt)
                                    }
                                    LaserMode.TRAIL -> {
                                        laserPoints.add(pt)
                                        if (laserPoints.size > 40) laserPoints.removeAt(0)
                                    }
                                }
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
                    val valid = nonPalmIndices(event)
                    if (valid.isNotEmpty()) handleGestureMove(event, valid)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (actionPid in ignoredPalmIds) {
                    ignoredPalmIds.remove(actionPid)
                    return true
                }
                if (actionPid == marginSwipePointerId) {
                    finishMarginSwipe()
                    return true
                }
                if (actionPid == activePointerId) {
                    finishActivePointer(event.getToolType(actionIdx))
                    return true
                }
                if (isGesturing) {
                    val remaining = nonPalmIndices(event).filter { event.getPointerId(it) != actionPid }
                    if (remaining.size == 1 && twoFingerIntent == TwoFingerIntent.ZOOM_PAN) {
                        lastFocusX = event.getX(remaining[0])
                        lastFocusY = event.getY(remaining[0])
                        lastSpan = 0f
                    } else if (remaining.isEmpty() || twoFingerIntent == TwoFingerIntent.PAGE_SWIPE) {
                        finishGesture()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ignoredPalmIds.clear()
                removeCallbacks(holdToEraseRunnable)
                if (marginSwipePointerId != MotionEvent.INVALID_POINTER_ID) {
                    finishMarginSwipe()
                }
                if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    finishActivePointer(event.getToolType(actionIdx))
                }
                if (isGesturing) {
                    finishGesture()
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isTempErasing = false
                eraserCursorNorm = null
                isGesturing = false
                twoFingerIntent = TwoFingerIntent.UNDECIDED
                lastSpan = 0f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishMarginSwipe() {
        val drag = pageSwipeDragX
        val elapsed = (System.currentTimeMillis() - marginSwipeStartTime).coerceAtLeast(1L)
        marginSwipePointerId = MotionEvent.INVALID_POINTER_ID
        pageSwipeDragX = 0f
        invalidate()
        val isQuickFlick = elapsed < 280L && abs(drag) > 36f
        val isFarDrag = abs(drag) > width * 0.10f
        if (isQuickFlick || isFarDrag) {
            val delta = if (drag < 0) 1 else -1
            onPageSwipe?.invoke(if (rtlPageFlip) -delta else delta)
        }
    }

    private fun startSinglePointerAction(event: MotionEvent, idx: Int) {
        val pid = event.getPointerId(idx)
        val x = event.getX(idx)
        val y = event.getY(idx)
        val toolType = event.getToolType(idx)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val shouldDraw = isStylus || oneFingerDrawEnabled

        if (!shouldDraw) {
            isGesturing = true
            pinchUnlocked = false
            edgeOverscrollX = 0f
            twoFingerIntent = if (scale > 1.06f) TwoFingerIntent.ZOOM_PAN else TwoFingerIntent.PAGE_SWIPE
            lastFocusX = x
            lastFocusY = y
            swipeStartX = x
            swipeStartY = y
            swipeStartTime = System.currentTimeMillis()
            pageSwipeDragX = 0f
            return
        }

        val pt = screenToNormalized(x, y) ?: return

        if (currentTool == ToolType.TEXT) {
            // Check if user tapped an existing text note -> open Edit dialog instead of adding a new one!
            val hit = texts.lastOrNull { note ->
                val tb = textNormBounds(note)
                val pad = 0.025f
                pt.x in (tb.left - pad)..(tb.right + pad) && pt.y in (tb.top - pad)..(tb.bottom + pad)
            }
            if (hit != null) {
                onEditTextTap?.invoke(hit)
            } else {
                onTextTap?.invoke(pt.x, pt.y)
            }
            return
        }

        if (currentTool == ToolType.LASSO) {
            val base = computeBasePageRect()
            val box = selectionBounds(base)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val px = (x - offsetX - cx) / scale + cx
            val py = (y - offsetY - cy) / scale + cy
            val handleHitR = 34f / scale

            if (box != null && hypot((px - box.right).toDouble(), (py - box.bottom).toDouble()) <= handleHitR) {
                val nb = selectionNormBounds()
                if (nb != null) {
                    resizingSelection = true
                    draggingSelection = false
                    resizeAnchorX = nb.left
                    resizeAnchorY = nb.top
                    resizeStartDist = hypot((pt.x - resizeAnchorX).toDouble(), (pt.y - resizeAnchorY).toDouble()).toFloat().coerceAtLeast(0.02f)
                    resizeSnapshot = selectedIndices.mapNotNull { i -> strokes.getOrNull(i)?.let { i to it } }.toMap()
                    resizeTextSnapshot = selectedTextIndices.mapNotNull { i -> texts.getOrNull(i)?.let { i to it } }.toMap()
                }
            } else if (box != null && box.contains(px, py)) {
                draggingSelection = true
                resizingSelection = false
                lastDragNorm = pt
            } else {
                draggingSelection = false
                resizingSelection = false
                selectedIndices.clear()
                selectedTextIndices.clear()
                onSelectionChanged?.invoke(0)
                lassoPolygon.clear()
                lassoPolygon.add(pt)
            }
            activePointerId = pid
            invalidate()
            return
        }

        if (currentTool == ToolType.LASER) {
            removeCallbacks(clearLaserRunnable)
            when (laserMode) {
                LaserMode.DOT -> {
                    laserPoints.clear()
                    laserMultiStrokes.clear()
                    laserDotPos = pt
                }
                LaserMode.MULTI_STROKE -> {
                    laserDotPos = null
                    laserPoints.clear()
                    laserMultiStrokes.add(mutableListOf(pt))
                }
                LaserMode.TRAIL -> {
                    laserDotPos = null
                    laserMultiStrokes.clear()
                    laserPoints.clear()
                    laserPoints.add(pt)
                }
            }
            activePointerId = pid
            invalidate()
            return
        }

        activePointerId = pid
        isTempErasing = false
        activePoints.clear()
        activePath.reset()
        erasedInGesture = false

        if (supportsHoldToErase() && holdToEraseEnabled && toolType != MotionEvent.TOOL_TYPE_ERASER) {
            holdStartScreenX = x
            holdStartScreenY = y
            holdStartNorm = pt
            removeCallbacks(holdToEraseRunnable)
            postDelayed(holdToEraseRunnable, 380L)
        }

        handleDrawPoint(pt.copy(p = event.getPressure(idx)), isStart = true, isEraserStylus = toolType == MotionEvent.TOOL_TYPE_ERASER)
    }

    private fun finishActivePointer(toolType: Int) {
        removeCallbacks(holdToEraseRunnable)
        if (isTempErasing) {
            isTempErasing = false
            eraserCursorNorm = null
            invalidate()
            if (erasedInGesture) emitChanged()
            activePointerId = MotionEvent.INVALID_POINTER_ID
            return
        }

        when {
            currentTool == ToolType.LASSO -> {
                if (resizingSelection) {
                    resizingSelection = false
                    resizeSnapshot = emptyMap()
                    resizeTextSnapshot = emptyMap()
                    emitChanged()
                } else if (draggingSelection) {
                    draggingSelection = false
                    emitChanged()
                } else if (lassoPolygon.size >= 3) {
                    selectStrokesInsideLasso()
                }
                lassoPolygon.clear()
                invalidate()
            }
            currentTool == ToolType.LASER -> {
                when (laserMode) {
                    LaserMode.DOT -> {
                        laserDotPos = null
                        invalidate()
                    }
                    LaserMode.MULTI_STROKE -> {
                        postDelayed(clearLaserRunnable, 2000)
                    }
                    LaserMode.TRAIL -> {
                        postDelayed(clearLaserRunnable, 1100)
                    }
                }
            }
            currentTool == ToolType.ERASER || toolType == MotionEvent.TOOL_TYPE_ERASER -> {
                eraserCursorNorm = null
                invalidate()
                if (erasedInGesture) emitChanged()
            }
            else -> commitActiveStroke()
        }
        activePointerId = MotionEvent.INVALID_POINTER_ID
    }

    private fun finishGesture() {
        isGesturing = false
        val intent = twoFingerIntent
        twoFingerIntent = TwoFingerIntent.UNDECIDED
        pinchUnlocked = false
        val overscroll = edgeOverscrollX
        edgeOverscrollX = 0f

        if (intent == TwoFingerIntent.PAGE_SWIPE && abs(pageSwipeDragX) > 16f) {
            val elapsed = (System.currentTimeMillis() - swipeStartTime).coerceAtLeast(1L)
            val isQuickFlick = elapsed < 280L && abs(pageSwipeDragX) > 36f
            val isFarDrag = abs(pageSwipeDragX) > width * 0.10f
            val rawDir = if (pageSwipeDragX < 0) 1 else -1
            val dir = if (rtlPageFlip) -rawDir else rawDir
            pageSwipeDragX = 0f
            invalidate()
            if (isQuickFlick || isFarDrag) {
                onPageSwipe?.invoke(dir)
            }
        } else if (intent == TwoFingerIntent.ZOOM_PAN && abs(overscroll) > width * 0.13f) {
            // Smooth edge-overscroll page flip even while zoomed in!
            val rawDir = if (overscroll < 0) 1 else -1
            val dir = if (rtlPageFlip) -rawDir else rawDir
            pageSwipeDragX = 0f
            invalidate()
            onPageSwipe?.invoke(dir)
        } else {
            pageSwipeDragX = 0f
            invalidate()
            scheduleSharpTile()
        }
    }

    private fun scheduleSharpTile() {
        removeCallbacks(tileRequestRunnable)
        postDelayed(tileRequestRunnable, 140)
    }

    private fun selectStrokesInsideLasso() {
        selectedIndices.clear()
        selectedTextIndices.clear()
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
        texts.forEachIndexed { idx, note ->
            val tb = textNormBounds(note)
            if (RectF.intersects(box, tb)) {
                selectedTextIndices.add(idx)
            }
        }
        onSelectionChanged?.invoke(selectedIndices.size + selectedTextIndices.size)
    }

    private fun handleDrawPoint(pt: StrokePoint, isStart: Boolean, isEraserStylus: Boolean) {
        if (currentTool == ToolType.ERASER || isEraserStylus) {
            eraserCursorNorm = pt
            eraseNear(pt)
            invalidate()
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
        val threshold = eraserSizeNorm / scale.coerceIn(1f, 3f)
        var changed = false

        if (!eraserPartialMode) {
            val before = strokes.size
            strokes.removeAll { st ->
                if (eraserHighlighterOnly && st.tool != ToolType.HIGHLIGHTER) return@removeAll false
                st.points.any { p ->
                    hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble()) < threshold
                }
            }
            if (strokes.size != before) changed = true
        } else {
            val updatedList = ArrayList<Stroke>(strokes.size)
            for (st in strokes) {
                if (eraserHighlighterOnly && st.tool != ToolType.HIGHLIGHTER) {
                    updatedList.add(st)
                    continue
                }
                // Convert 2-point geometric shapes to dense polylines on demand so Partial Eraser erases ONLY the touched spot!
                val candidateStrokes: List<Stroke> = if (st.tool == ToolType.SHAPE && st.shapeKind != null && st.points.size == 2) {
                    PaperTemplateRenderer.sampleShapeToPolylines(st.shapeKind, st.points[0], st.points[1]).map { poly ->
                        st.copy(tool = ToolType.PEN, shapeKind = null, points = poly)
                    }
                } else {
                    listOf(st)
                }

                var anySubModified = false
                val subResults = mutableListOf<Stroke>()
                for (sub in candidateStrokes) {
                    var subModified = false
                    val seg = mutableListOf<StrokePoint>()
                    for (p in sub.points) {
                        val dist = hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble())
                        if (dist < threshold) {
                            subModified = true
                            if (seg.size >= 2) subResults.add(sub.copy(points = seg.toList()))
                            seg.clear()
                        } else {
                            seg.add(p)
                        }
                    }
                    if (subModified) {
                        anySubModified = true
                        if (seg.size >= 2) subResults.add(sub.copy(points = seg.toList()))
                    } else {
                        subResults.add(sub)
                    }
                }
                if (anySubModified) {
                    changed = true
                    updatedList.addAll(subResults)
                } else {
                    updatedList.add(st)
                }
                continue

                var strokeModified = false
                val currentSeg = mutableListOf<StrokePoint>()
                for (p in st.points) {
                    val dist = hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble())
                    if (dist < threshold) {
                        strokeModified = true
                        if (currentSeg.size >= 2) {
                            updatedList.add(st.copy(points = currentSeg.toList()))
                        }
                        currentSeg.clear()
                    } else {
                        currentSeg.add(p)
                    }
                }
                if (strokeModified) {
                    changed = true
                    if (currentSeg.size >= 2) {
                        updatedList.add(st.copy(points = currentSeg.toList()))
                    }
                } else {
                    updatedList.add(st)
                }
            }
            if (changed) {
                strokes = updatedList
            }
        }

        if (!eraserHighlighterOnly) {
            val beforeTexts = texts.size
            texts.removeAll { note ->
                hypot((note.x - pt.x).toDouble(), (note.y - pt.y).toDouble()) < threshold * 2f
            }
            if (texts.size != beforeTexts) changed = true
        }

        if (changed) {
            erasedInGesture = true
        }
    }

    private fun updateGestureFocus(event: MotionEvent, valid: List<Int>) {
        if (valid.size >= 2) {
            val i0 = valid[0]; val i1 = valid[1]
            lastFocusX = (event.getX(i0) + event.getX(i1)) * 0.5f
            lastFocusY = (event.getY(i0) + event.getY(i1)) * 0.5f
            lastSpan = hypot((event.getX(i0) - event.getX(i1)).toDouble(), (event.getY(i0) - event.getY(i1)).toDouble()).toFloat()
        } else if (valid.size == 1) {
            lastFocusX = event.getX(valid[0])
            lastFocusY = event.getY(valid[0])
            lastSpan = 0f
        }
    }

    private fun handleGestureMove(event: MotionEvent, valid: List<Int>) {
        val focusX: Float
        val focusY: Float
        var currentSpan = lastSpan
        if (valid.size >= 2) {
            val i0 = valid[0]; val i1 = valid[1]
            focusX = (event.getX(i0) + event.getX(i1)) * 0.5f
            focusY = (event.getY(i0) + event.getY(i1)) * 0.5f
            currentSpan = hypot((event.getX(i0) - event.getX(i1)).toDouble(), (event.getY(i0) - event.getY(i1)).toDouble()).toFloat()
        } else {
            focusX = event.getX(valid[0])
            focusY = event.getY(valid[0])
        }

        val dx = focusX - lastFocusX
        val dy = focusY - lastFocusY
        lastFocusX = focusX
        lastFocusY = focusY

        // Intent lock for 2-finger gestures at 1x zoom
        if (twoFingerIntent == TwoFingerIntent.UNDECIDED && valid.size >= 2) {
            val totalDx = abs(focusX - swipeStartX)
            val totalDy = abs(focusY - swipeStartY)
            val spanDelta = abs(currentSpan - initialPinchSpan)
            if (!zoomLocked && spanDelta > 44f) {
                twoFingerIntent = TwoFingerIntent.ZOOM_PAN
                pinchUnlocked = true
            } else if (totalDx > 28f && totalDx > totalDy * 1.15f && (zoomLocked || spanDelta < 40f)) {
                twoFingerIntent = TwoFingerIntent.PAGE_SWIPE
            }
        }

        if (twoFingerIntent == TwoFingerIntent.PAGE_SWIPE) {
            pageSwipeDragX = (focusX - swipeStartX).coerceIn(-width * 0.45f, width * 0.45f)
            lastSpan = currentSpan
            invalidate()
            return
        }

        if (twoFingerIntent == TwoFingerIntent.ZOOM_PAN) {
            // Pinch Deadzone: while panning with 2 fingers, zoom stays rock-solid until fingers deliberately pinch > 36px (and zoom isn't locked)!
            if (!zoomLocked && valid.size >= 2 && lastSpan > 20f && currentSpan > 20f) {
                if (!pinchUnlocked && abs(currentSpan - initialPinchSpan) > 36f) {
                    pinchUnlocked = true
                }
                if (pinchUnlocked) {
                    val factor = currentSpan / lastSpan
                    val newScale = (scale * factor).coerceIn(0.6f, 6.0f)
                    if (newScale != scale) {
                        scale = newScale
                        onZoomChanged?.invoke(scale)
                    }
                }
            }
            lastSpan = currentSpan
            if (scale > 1.03f) {
                val base = computeBasePageRect()
                val maxPanX = max(0f, (base.width() * scale - width) * 0.5f + 24f)
                val maxPanY = max(0f, (base.height() * scale - height) * 0.5f + 24f)

                val nextX = offsetX + dx
                if (!pinchUnlocked && nextX < -maxPanX && dx < 0f && abs(dx) > abs(dy) * 1.1f) {
                    offsetX = -maxPanX
                    edgeOverscrollX += dx
                    pageSwipeDragX = (edgeOverscrollX * 0.45f).coerceIn(-width * 0.28f, 0f)
                } else if (!pinchUnlocked && nextX > maxPanX && dx > 0f && abs(dx) > abs(dy) * 1.1f) {
                    offsetX = maxPanX
                    edgeOverscrollX += dx
                    pageSwipeDragX = (edgeOverscrollX * 0.45f).coerceIn(0f, width * 0.28f)
                } else {
                    edgeOverscrollX = 0f
                    pageSwipeDragX = 0f
                    offsetX = nextX.coerceIn(-maxPanX, maxPanX)
                }
                offsetY = (offsetY + dy).coerceIn(-maxPanY, maxPanY)
            } else {
                offsetX = 0f
                offsetY = 0f
                edgeOverscrollX = 0f
                pageSwipeDragX = 0f
            }
            invalidate()
        } else {
            lastSpan = currentSpan
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(tileRequestRunnable)
        removeCallbacks(clearLaserRunnable)
        removeCallbacks(holdToEraseRunnable)
    }
}
