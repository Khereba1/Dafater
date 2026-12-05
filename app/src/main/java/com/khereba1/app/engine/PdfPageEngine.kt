package com.khereba1.app.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.khereba1.app.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class PdfPageEngine(private val pdfFile: File) {

    private val mutex = Mutex()
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    private fun ensureOpen(): PdfRenderer? {
        if (renderer == null && pdfFile.exists()) {
            runCatching {
                pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = pfd?.let { PdfRenderer(it) }
            }.onFailure { AppLog.log("PDF", "Failed to open PdfRenderer", it) }
        }
        return renderer
    }

    suspend fun getPageAspect(pageIndex: Int): Float = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = ensureOpen() ?: return@withLock PaperTemplateRenderer.A4_RATIO
            if (pageIndex !in 0 until r.pageCount) return@withLock PaperTemplateRenderer.A4_RATIO
            runCatching {
                r.openPage(pageIndex).use { page ->
                    if (page.width > 0) page.height.toFloat() / page.width.toFloat()
                    else PaperTemplateRenderer.A4_RATIO
                }
            }.getOrDefault(PaperTemplateRenderer.A4_RATIO)
        }
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = ensureOpen() ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null
            runCatching {
                r.openPage(pageIndex).use { page ->
                    val clampedW = targetWidthPx.coerceIn(400, 3000)
                    val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.4142f
                    val targetH = (clampedW * aspect).roundToInt().coerceAtLeast(400)
                    val bmp = Bitmap.createBitmap(clampedW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.onFailure { AppLog.log("PDF", "Render page $pageIndex failed", it) }.getOrNull()
        }
    }

    fun close() {
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
        renderer = null
        pfd = null
    }
}
