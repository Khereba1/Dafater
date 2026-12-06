package com.khereba1.app.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.khereba1.app.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class PdfTile(
    val bitmap: Bitmap,
    val normRect: RectF
)

class PdfPageEngine(private val pdfFile: File) {

    private val mutex = Mutex()
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null

    // Cache up to 4 rendered full pages for instantaneous smooth page flipping
    private val pageCache = object : LruCache<Int, Bitmap>(4) {}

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

    suspend fun renderFullPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val cached = pageCache.get(pageIndex)
        if (cached != null && !cached.isRecycled && cached.width >= targetWidthPx.coerceAtMost(2400) - 100) {
            return@withContext cached
        }
        mutex.withLock {
            val r = ensureOpen() ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null
            runCatching {
                r.openPage(pageIndex).use { page ->
                    // Crisp high-DPI full page render (ideal for high-res tablets!)
                    val clampedW = targetWidthPx.coerceIn(1000, 2600)
                    val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.4142f
                    val targetH = (clampedW * aspect).roundToInt().coerceAtLeast(800)
                    val bmp = Bitmap.createBitmap(clampedW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(pageIndex, bmp)
                    bmp
                }
            }.onFailure { AppLog.log("PDF", "Render full page $pageIndex failed", it) }.getOrNull()
        }
    }

    suspend fun prefetchPage(pageIndex: Int, targetWidthPx: Int) {
        if (pageCache.get(pageIndex) != null) return
        renderFullPage(pageIndex, targetWidthPx)
    }

    suspend fun renderSharpTile(
        pageIndex: Int,
        normRect: RectF,
        maxTileDimPx: Int
    ): PdfTile? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = ensureOpen() ?: return@withLock null
            if (pageIndex !in 0 until r.pageCount) return@withLock null
            runCatching {
                val clamped = RectF(
                    normRect.left.coerceIn(0f, 0.98f),
                    normRect.top.coerceIn(0f, 0.98f),
                    normRect.right.coerceIn(0.02f, 1f),
                    normRect.bottom.coerceIn(0.02f, 1f)
                )
                if (clamped.width() <= 0.01f || clamped.height() <= 0.01f) return@runCatching null

                r.openPage(pageIndex).use { page ->
                    val srcW = page.width.toFloat()
                    val srcH = page.height.toFloat()
                    val regionSrcW = srcW * clamped.width()
                    val regionSrcH = srcH * clamped.height()

                    val cap = maxTileDimPx.coerceIn(1200, 3000).toFloat()
                    val scale = if (regionSrcW >= regionSrcH) cap / regionSrcW else cap / regionSrcH

                    val bmpW = (regionSrcW * scale).roundToInt().coerceIn(64, 3000)
                    val bmpH = (regionSrcH * scale).roundToInt().coerceIn(64, 3000)

                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)

                    val matrix = Matrix().apply {
                        postTranslate(-clamped.left * srcW, -clamped.top * srcH)
                        postScale(scale, scale)
                    }
                    page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    PdfTile(bmp, clamped)
                }
            }.onFailure { AppLog.log("PDF", "Render tile $pageIndex failed", it) }.getOrNull()
        }
    }

    fun close() {
        pageCache.evictAll()
        runCatching { renderer?.close() }
        runCatching { pfd?.close() }
        renderer = null
        pfd = null
    }
}
