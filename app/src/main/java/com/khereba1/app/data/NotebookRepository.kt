package com.khereba1.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import kotlin.math.roundToInt
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.khereba1.app.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class NotebookRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val rootDir: File get() = File(context.filesDir, "dafater_data").apply { mkdirs() }
    private val pdfsDir: File get() = File(rootDir, "pdfs").apply { mkdirs() }
    private val strokesDir: File get() = File(rootDir, "strokes").apply { mkdirs() }
    private val thumbsDir: File get() = File(rootDir, "thumbs").apply { mkdirs() }
    private val tempDir: File get() = File(context.cacheDir, "dafater_temp").apply { mkdirs() }
    private val indexFile: File get() = File(rootDir, "library.json")

    suspend fun loadLibrary(): LibraryIndex = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext LibraryIndex()
        runCatching {
            val idx = json.decodeFromString<LibraryIndex>(indexFile.readText())
            idx.copy(notebooks = idx.notebooks.sortedByDescending { it.updatedAt })
        }.onFailure { AppLog.log("REPO", "Failed to load index", it) }
            .getOrDefault(LibraryIndex())
    }

    suspend fun loadNotebooks(): List<Notebook> = loadLibrary().notebooks

    private fun saveIndexSync(index: LibraryIndex) {
        runCatching {
            val tmp = File(rootDir, "library.json.tmp")
            tmp.writeText(json.encodeToString(index))
            tmp.renameTo(indexFile)
        }.onFailure { AppLog.log("REPO", "Failed to save index", it) }
    }

    suspend fun createFolder(name: String): Folder = withContext(Dispatchers.IO) {
        val lib = loadLibrary()
        val f = Folder(id = UUID.randomUUID().toString(), name = name.trim().ifEmpty { "Folder" })
        saveIndexSync(lib.copy(folders = lib.folders + f))
        f
    }

    suspend fun deleteFolder(folderId: String) = withContext(Dispatchers.IO) {
        val lib = loadLibrary()
        val updatedFolders = lib.folders.filterNot { it.id == folderId }
        val updatedNotebooks = lib.notebooks.map {
            if (it.folderId == folderId) it.copy(folderId = null) else it
        }
        saveIndexSync(LibraryIndex(updatedFolders, updatedNotebooks))
    }

    suspend fun createNotebook(
        title: String,
        template: PaperTemplate,
        coverColorArgb: Long,
        folderId: String? = null
    ): Notebook = withContext(Dispatchers.IO) {
        val lib = loadLibrary()
        val nb = Notebook(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "دفتر جديد" },
            coverColorArgb = coverColorArgb,
            folderId = folderId,
            pdfFileName = null,
            pages = listOf(
                PageMeta(
                    id = UUID.randomUUID().toString(),
                    type = PageType.TEMPLATE,
                    template = template
                )
            ),
            lastPageIndex = 0,
            updatedAt = System.currentTimeMillis()
        )
        saveIndexSync(lib.copy(notebooks = listOf(nb) + lib.notebooks))
        nb
    }

    suspend fun importPdf(uri: Uri, coverColorArgb: Long, folderId: String? = null): Notebook? = withContext(Dispatchers.IO) {
        val displayName = queryFileName(uri)?.removeSuffix(".pdf")?.removeSuffix(".PDF") ?: "PDF"
        val nbId = UUID.randomUUID().toString()
        val destFile = File(pdfsDir, "$nbId.pdf")

        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.onFailure { AppLog.log("PDF", "Copy PDF failed", it) }.getOrDefault(false)

        if (!copied || !destFile.exists() || destFile.length() == 0L) {
            destFile.delete()
            return@withContext null
        }

        val pageCount = runCatching {
            ParcelFileDescriptor.open(destFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.onFailure { AppLog.log("PDF", "PdfRenderer open failed", it) }.getOrDefault(0)

        if (pageCount <= 0) {
            destFile.delete()
            return@withContext null
        }

        val pages = (0 until pageCount).map { idx ->
            PageMeta(
                id = UUID.randomUUID().toString(),
                type = PageType.PDF,
                pdfPageIndex = idx,
                template = PaperTemplate.BLANK
            )
        }

        val lib = loadLibrary()
        val nb = Notebook(
            id = nbId,
            title = displayName,
            coverColorArgb = coverColorArgb,
            folderId = folderId,
            pdfFileName = destFile.name,
            pages = pages,
            lastPageIndex = 0,
            updatedAt = System.currentTimeMillis()
        )
        saveIndexSync(lib.copy(notebooks = listOf(nb) + lib.notebooks))
        nb
    }

    fun queryDisplayName(uri: Uri): String {
        return queryFileName(uri)?.removeSuffix(".pdf")?.removeSuffix(".PDF") ?: "PDF"
    }

    suspend fun createTempPdfNotebook(uri: Uri): Notebook? = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri)
        val nbId = "temp_" + UUID.randomUUID().toString()
        val destFile = File(tempDir, "$nbId.pdf")

        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } != null
        }.onFailure { AppLog.log("PDF", "Temp copy PDF failed", it) }.getOrDefault(false)

        if (!copied || !destFile.exists() || destFile.length() == 0L) {
            destFile.delete()
            return@withContext null
        }

        val pageCount = runCatching {
            ParcelFileDescriptor.open(destFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer -> renderer.pageCount }
            }
        }.onFailure { AppLog.log("PDF", "Temp PdfRenderer open failed", it) }.getOrDefault(0)

        if (pageCount <= 0) {
            destFile.delete()
            return@withContext null
        }

        val pages = (0 until pageCount).map { idx ->
            PageMeta(
                id = "${nbId}_p$idx",
                type = PageType.PDF,
                pdfPageIndex = idx,
                template = PaperTemplate.BLANK
            )
        }

        Notebook(
            id = nbId,
            title = displayName,
            coverColorArgb = 0xFF334155L,
            pdfFileName = destFile.name,
            pages = pages,
            lastPageIndex = 0,
            updatedAt = System.currentTimeMillis(),
            isTemporary = true
        )
    }

    suspend fun cleanupTempNotebook(nb: Notebook) = withContext(Dispatchers.IO) {
        if (!nb.isTemporary) return@withContext
        nb.pdfFileName?.let { File(tempDir, it).delete() }
        nb.pages.forEach { File(strokesDir, "${it.id}.json").delete() }
    }

    suspend fun updateNotebook(updated: Notebook) = withContext(Dispatchers.IO) {
        if (updated.isTemporary) return@withContext
        val lib = loadLibrary()
        val list = lib.notebooks.toMutableList()
        val idx = list.indexOfFirst { it.id == updated.id }
        val stamped = updated.copy(updatedAt = System.currentTimeMillis())
        if (idx >= 0) list[idx] = stamped else list.add(0, stamped)
        saveIndexSync(lib.copy(notebooks = list))
    }

    suspend fun deleteNotebook(nb: Notebook) = withContext(Dispatchers.IO) {
        val lib = loadLibrary()
        saveIndexSync(lib.copy(notebooks = lib.notebooks.filterNot { it.id == nb.id }))
        nb.pdfFileName?.let { File(pdfsDir, it).delete() }
        File(thumbsDir, "${nb.id}.jpg").delete()
        nb.pages.forEach { File(strokesDir, "${it.id}.json").delete() }
    }

    suspend fun loadOrCreatePdfCover(nb: Notebook): Bitmap? = withContext(Dispatchers.IO) {
        if (nb.pdfFileName == null) return@withContext null
        val thumbFile = File(thumbsDir, "${nb.id}.jpg")
        if (thumbFile.exists() && thumbFile.length() > 0L) {
            return@withContext runCatching { BitmapFactory.decodeFile(thumbFile.absolutePath) }.getOrNull()
        }
        val pdfFile = getPdfFile(nb) ?: return@withContext null
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val targetW = 360
                        val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.4142f
                        val targetH = (targetW * aspect).roundToInt().coerceIn(240, 640)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        thumbFile.outputStream().use { out ->
                            bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        }
                        bmp
                    }
                }
            }
        }.onFailure { AppLog.log("THUMB", "Failed to render PDF cover for ${nb.id}", it) }.getOrNull()
    }

    fun getPdfFile(nb: Notebook): File? {
        val name = nb.pdfFileName ?: return null
        val dir = if (nb.isTemporary) tempDir else pdfsDir
        val f = File(dir, name)
        return if (f.exists()) f else null
    }

    suspend fun loadPageData(pageId: String): PageStrokesFile = withContext(Dispatchers.IO) {
        val f = File(strokesDir, "$pageId.json")
        if (!f.exists()) return@withContext PageStrokesFile()
        runCatching {
            json.decodeFromString<PageStrokesFile>(f.readText())
        }.onFailure { AppLog.log("REPO", "Load page data failed for $pageId", it) }
            .getOrDefault(PageStrokesFile())
    }

    suspend fun savePageData(pageId: String, data: PageStrokesFile) = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(strokesDir, "$pageId.json")
            val tmp = File(strokesDir, "$pageId.json.tmp")
            tmp.writeText(json.encodeToString(data))
            tmp.renameTo(f)
        }.onFailure { AppLog.log("REPO", "Save page data failed for $pageId", it) }
    }

    private fun queryFileName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
