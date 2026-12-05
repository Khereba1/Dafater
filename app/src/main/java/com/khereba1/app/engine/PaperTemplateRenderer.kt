package com.khereba1.app.engine

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.khereba1.app.data.PaperTemplate
import com.khereba1.app.data.ShapeKind
import com.khereba1.app.data.Stroke
import com.khereba1.app.data.TextAnnotation
import com.khereba1.app.data.ToolType
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object PaperTemplateRenderer {

    const val LOGICAL_WIDTH = 1200f
    const val A4_RATIO = 1.4142f

    fun drawTemplate(canvas: Canvas, width: Int, height: Int, template: PaperTemplate) {
        val w = width.toFloat()
        val h = height.toFloat()

        canvas.drawColor(Color.rgb(252, 252, 250))

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(36, 15, 23, 42)
            strokeWidth = max(1f, w / 900f)
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 20, 184, 166)
            strokeWidth = max(1.8f, w / 520f)
        }

        when (template) {
            PaperTemplate.BLANK -> Unit

            PaperTemplate.RULED -> {
                val step = h / 28f
                var y = step * 2.5f
                while (y < h - step) {
                    canvas.drawLine(w * 0.06f, y, w * 0.94f, y, linePaint)
                    y += step
                }
                canvas.drawLine(w * 0.88f, 0f, w * 0.88f, h, accentPaint)
            }

            PaperTemplate.GRID -> {
                val step = w / 24f
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, linePaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, linePaint)
                    y += step
                }
            }

            PaperTemplate.DOTTED -> {
                val step = w / 24f
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(72, 15, 23, 42)
                    style = Paint.Style.FILL
                }
                val r = max(1.5f, w / 550f)
                var y = step
                while (y < h) {
                    var x = step
                    while (x < w) {
                        canvas.drawCircle(x, y, r, dotPaint)
                        x += step
                    }
                    y += step
                }
            }

            PaperTemplate.CORNELL -> {
                val topY = h * 0.12f
                val bottomY = h * 0.82f
                val cueX = w * 0.72f

                canvas.drawLine(w * 0.05f, topY, w * 0.95f, topY, accentPaint)
                canvas.drawLine(w * 0.05f, bottomY, w * 0.95f, bottomY, accentPaint)
                canvas.drawLine(cueX, topY, cueX, bottomY, accentPaint)

                val step = (bottomY - topY) / 20f
                var y = topY + step
                while (y < bottomY - step * 0.5f) {
                    canvas.drawLine(w * 0.06f, y, w * 0.94f, y, linePaint)
                    y += step
                }
            }
        }
    }

    /**
     * Draws a stroke. For HIGHLIGHTER on normal light paper/PDF, uses BlendMode.MULTIPLY
     * so black PDF text and dark ink stay 100% crisp on top (never washed out).
     */
    fun drawStroke(
        canvas: Canvas,
        stroke: Stroke,
        pageW: Float,
        pageH: Float,
        darkBackground: Boolean = false
    ) {
        val pts = stroke.points
        if (pts.isEmpty()) return

        val scale = pageW / LOGICAL_WIDTH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.colorArgb.toInt()
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = max(1.2f, stroke.widthPx * scale)
            if (stroke.tool == ToolType.HIGHLIGHTER) {
                if (darkBackground) {
                    alpha = 95
                } else {
                    alpha = 135
                    blendMode = BlendMode.MULTIPLY
                }
            }
        }

        if (stroke.tool == ToolType.SHAPE && stroke.shapeKind != null && pts.size >= 2) {
            val x1 = pts.first().x * pageW
            val y1 = pts.first().y * pageH
            val x2 = pts.last().x * pageW
            val y2 = pts.last().y * pageH
            drawShape(canvas, stroke.shapeKind, x1, y1, x2, y2, paint)
            return
        }

        if (pts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts[0].x * pageW, pts[0].y * pageH, paint.strokeWidth * 0.5f, paint)
            return
        }

        val path = Path()
        path.moveTo(pts[0].x * pageW, pts[0].y * pageH)
        for (i in 1 until pts.size - 1) {
            val x1 = pts[i].x * pageW
            val y1 = pts[i].y * pageH
            val mx = (x1 + pts[i + 1].x * pageW) * 0.5f
            val my = (y1 + pts[i + 1].y * pageH) * 0.5f
            path.quadTo(x1, y1, mx, my)
        }
        val last = pts.last()
        path.lineTo(last.x * pageW, last.y * pageH)
        canvas.drawPath(path, paint)
    }

    fun drawShape(
        canvas: Canvas,
        kind: ShapeKind,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        paint: Paint
    ) {
        when (kind) {
            ShapeKind.LINE -> canvas.drawLine(x1, y1, x2, y2, paint)
            ShapeKind.ARROW -> {
                canvas.drawLine(x1, y1, x2, y2, paint)
                val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
                val headLen = max(16f, paint.strokeWidth * 4.2f)
                val a1 = angle - Math.toRadians(28.0)
                val a2 = angle + Math.toRadians(28.0)
                canvas.drawLine(x2, y2, (x2 - headLen * cos(a1)).toFloat(), (y2 - headLen * sin(a1)).toFloat(), paint)
                canvas.drawLine(x2, y2, (x2 - headLen * cos(a2)).toFloat(), (y2 - headLen * sin(a2)).toFloat(), paint)
            }
            ShapeKind.RECT -> {
                val rect = RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
                canvas.drawRoundRect(rect, paint.strokeWidth, paint.strokeWidth, paint)
            }
            ShapeKind.OVAL -> {
                val rect = RectF(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
                canvas.drawOval(rect, paint)
            }
        }
    }

    fun drawTextAnnotation(canvas: Canvas, note: TextAnnotation, pageW: Float, pageH: Float) {
        val scale = pageW / LOGICAL_WIDTH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = note.colorArgb.toInt()
            textSize = max(12f, note.sizeSp * scale)
        }
        val x = note.x * pageW
        var y = note.y * pageH
        val lineH = paint.textSize * 1.32f
        note.text.lines().forEach { line ->
            canvas.drawText(line, x, y, paint)
            y += lineH
        }
    }
}
