package com.khereba1.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.khereba1.app.AppLog
import com.khereba1.app.data.Notebook
import com.khereba1.app.data.NotebookRepository
import com.khereba1.app.data.PageType
import com.khereba1.app.data.ToolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

object PdfExporter {

    suspend fun exportNotebookToUri(
        context: Context,
        repo: NotebookRepository,
        notebook: Notebook,
        outputUri: Uri
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val pdfDoc = PdfDocument()
            val srcFile = repo.getPdfFile(notebook)
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null

            if (srcFile != null) {
                pfd = ParcelFileDescriptor.open(srcFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
            }

            try {
                notebook.pages.forEachIndexed { i, pageMeta ->
                    val pageData = repo.loadPageData(pageMeta.id)

                    val pageW = 1200
                    var pageH = (pageW * PaperTemplateRenderer.A4_RATIO).roundToInt()
                    var pdfBitmap: Bitmap? = null

                    if (pageMeta.type == PageType.PDF && renderer != null && pageMeta.pdfPageIndex != null) {
                        val idx = pageMeta.pdfPageIndex
                        if (idx in 0 until renderer.pageCount) {
                            renderer.openPage(idx).use { srcPage ->
                                val aspect = if (srcPage.width > 0) srcPage.height.toFloat() / srcPage.width.toFloat() else PaperTemplateRenderer.A4_RATIO
                                pageH = (pageW * aspect).roundToInt()
                                val renderW = 1800
                                val renderH = (renderW * aspect).roundToInt()
                                pdfBitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888).apply {
                                    eraseColor(Color.WHITE)
                                    srcPage.render(this, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                }
                            }
                        }
                    }

                    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, i + 1).create()
                    val outPage = pdfDoc.startPage(pageInfo)
                    val canvas: Canvas = outPage.canvas

                    if (pdfBitmap != null) {
                        canvas.drawBitmap(pdfBitmap!!, null, Rect(0, 0, pageW, pageH), null)
                        pdfBitmap?.recycle()
                    } else {
                        PaperTemplateRenderer.drawTemplate(canvas, pageW, pageH, pageMeta.template)
                    }

                    // Layer 1: Highlighters UNDER everything (MULTIPLY blend)
                    pageData.strokes.filter { it.tool == ToolType.HIGHLIGHTER }.forEach { stroke ->
                        PaperTemplateRenderer.drawStroke(canvas, stroke, pageW.toFloat(), pageH.toFloat(), darkBackground = false)
                    }
                    // Layer 2: Pen & Shapes ON TOP of highlighters
                    pageData.strokes.filter { it.tool != ToolType.HIGHLIGHTER }.forEach { stroke ->
                        PaperTemplateRenderer.drawStroke(canvas, stroke, pageW.toFloat(), pageH.toFloat(), darkBackground = false)
                    }
                    // Layer 3: Text annotations on top
                    pageData.texts.forEach { note ->
                        PaperTemplateRenderer.drawTextAnnotation(canvas, note, pageW.toFloat(), pageH.toFloat())
                    }

                    pdfDoc.finishPage(outPage)
                }

                context.contentResolver.openOutputStream(outputUri)?.use { out ->
                    pdfDoc.writeTo(out)
                } ?: return@runCatching false

                true
            } finally {
                pdfDoc.close()
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }.onFailure { AppLog.log("EXPORT", "PDF export failed", it) }.getOrDefault(false)
    }
}
