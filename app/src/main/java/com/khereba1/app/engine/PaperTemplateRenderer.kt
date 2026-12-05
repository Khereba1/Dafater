package com.khereba1.app.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.khereba1.app.data.PaperTemplate
import com.khereba1.app.data.Stroke
import com.khereba1.app.data.ToolType
import kotlin.math.max

object PaperTemplateRenderer {

    const val LOGICAL_WIDTH = 1200f
    const val A4_RATIO = 1.4142f

    fun drawTemplate(canvas: Canvas, width: Int, height: Int, template: PaperTemplate) {
        val w = width.toFloat()
        val h = height.toFloat()

        canvas.drawColor(Color.rgb(252, 252, 250))

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 15, 23, 42)
            strokeWidth = max(1f, w / 900f)
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 20, 184, 166)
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
                    color = Color.argb(70, 15, 23, 42)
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

    fun drawStroke(canvas: Canvas, stroke: Stroke, pageW: Float, pageH: Float) {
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
                alpha = 92
            }
        }

        if (pts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts[0].x * pageW, pts[0].y * pageH, paint.strokeWidth / 2f, paint)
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
}
