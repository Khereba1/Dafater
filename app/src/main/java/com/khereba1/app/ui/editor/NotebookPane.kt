package com.khereba1.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.khereba1.app.data.*
import com.khereba1.app.engine.PaperTemplateRenderer
import com.khereba1.app.engine.PdfPageEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

data class SharedToolSettings(
    val tool: ToolType,
    val shapeKind: ShapeKind,
    val activeColor: Long,
    val penColor: Long,
    val textColor: Long,
    val textSizeSp: Float,
    val widthPx: Float,
    val oneFingerDraw: Boolean,
    val eraserPartialMode: Boolean,
    val eraserHlOnly: Boolean,
    val eraserSizeNorm: Float,
    val holdToEraseEnabled: Boolean,
    val laserMode: LaserMode,
    val laserColor: Long,
    val rtlPageFlip: Boolean,
    val zoomLocked: Boolean,
    val pdfDarkMode: Boolean,
    val wristGuardPx: Float
)

@Stable
class PaneController {
    var notebook by mutableStateOf<Notebook?>(null)
    var pageIdx by mutableIntStateOf(0)
    var zoomScale by mutableFloatStateOf(1f)
    var selectedCount by mutableIntStateOf(0)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    internal var onUndo: () -> Unit = {}
    internal var onRedo: () -> Unit = {}
    internal var onResetZoom: () -> Unit = {}
    internal var onClearPage: () -> Unit = {}
    internal var onAddPage: (PaperTemplate) -> Unit = {}
    internal var onDeleteCurrentPage: () -> Boolean = { false }
    internal var onGoToPage: (Int) -> Unit = {}
    internal var onScaleSelected: (Float) -> Unit = {}
    internal var onRecolorSelected: (Long) -> Unit = {}
    internal var onDuplicateSelected: () -> Unit = {}
    internal var onDeleteSelected: () -> Unit = {}
    internal var onClearSelection: () -> Unit = {}
}

@Composable
fun NotebookPane(
    initialNotebook: Notebook,
    repo: NotebookRepository,
    settings: SharedToolSettings,
    controller: PaneController,
    isSplitMode: Boolean,
    isActivePane: Boolean,
    darkTheme: Boolean,
    onActivate: () -> Unit,
    onNotebookUpdated: (Notebook) -> Unit,
    onCloseSplitPane: (() -> Unit)? = null,
    onCanvasTouchStart: () -> Unit = {},
    onRequestTextDialog: (existing: TextAnnotation?, onSave: (text: String, color: Long, sizeSp: Float) -> Unit, onDelete: (() -> Unit)?) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var notebook by remember(initialNotebook.id) { mutableStateOf(initialNotebook) }
    var pageIdx by remember(initialNotebook.id) {
        mutableIntStateOf(initialNotebook.lastPageIndex.coerceIn(0, (initialNotebook.pages.size - 1).coerceAtLeast(0)))
    }
    var history by remember(initialNotebook.id) { mutableStateOf<List<PageStrokesFile>>(listOf(PageStrokesFile())) }
    var historyPos by remember(initialNotebook.id) { mutableIntStateOf(0) }
    var canvasViewRef by remember(initialNotebook.id) { mutableStateOf<NoteCanvasView?>(null) }
    var tileJob by remember(initialNotebook.id) { mutableStateOf<Job?>(null) }

    val pdfEngine = remember(notebook.id, notebook.pdfFileName) {
        repo.getPdfFile(notebook)?.let { PdfPageEngine(it) }
    }
    DisposableEffect(pdfEngine) {
        onDispose { pdfEngine?.close() }
    }

    val currentPage = notebook.pages.getOrNull(pageIdx)
    val baseRenderWidth = if (isSplitMode) 1600 else 2400

    // Sync controller state
    LaunchedEffect(notebook, pageIdx, historyPos, history.size) {
        controller.notebook = notebook
        controller.pageIdx = pageIdx
        controller.canUndo = historyPos > 0
        controller.canRedo = historyPos < history.lastIndex
    }

    // Wire controller actions
    DisposableEffect(controller, notebook.id, pageIdx, historyPos, history) {
        controller.onUndo = {
            if (historyPos > 0) {
                historyPos--
                val restored = history[historyPos]
                canvasViewRef?.updateDataFromExternal(restored)
                currentPage?.let { p -> scope.launch { repo.savePageData(p.id, restored) } }
            }
        }
        controller.onRedo = {
            if (historyPos < history.lastIndex) {
                historyPos++
                val restored = history[historyPos]
                canvasViewRef?.updateDataFromExternal(restored)
                currentPage?.let { p -> scope.launch { repo.savePageData(p.id, restored) } }
            }
        }
        controller.onResetZoom = { canvasViewRef?.resetZoom() }
        controller.onGoToPage = { idx ->
            pageIdx = idx.coerceIn(0, notebook.pages.lastIndex)
        }
        controller.onClearPage = {
            val page = currentPage
            if (page != null) {
                val empty = PageStrokesFile()
                val trimmed = history.take(historyPos + 1) + listOf(empty)
                history = trimmed
                historyPos = history.lastIndex
                canvasViewRef?.updateDataFromExternal(empty)
                scope.launch { repo.savePageData(page.id, empty) }
            }
        }
        controller.onAddPage = { tpl ->
            val newPage = PageMeta(
                id = UUID.randomUUID().toString(),
                type = PageType.TEMPLATE,
                template = tpl
            )
            val newList = notebook.pages.toMutableList().apply {
                add((pageIdx + 1).coerceAtMost(size), newPage)
            }
            val updated = notebook.copy(pages = newList, lastPageIndex = pageIdx + 1)
            notebook = updated
            pageIdx += 1
            onNotebookUpdated(updated)
            scope.launch { repo.updateNotebook(updated) }
        }
        controller.onDeleteCurrentPage = {
            if (notebook.pages.size <= 1) {
                false
            } else {
                val newPages = notebook.pages.toMutableList().apply { removeAt(pageIdx) }
                val newIdx = pageIdx.coerceAtMost(newPages.lastIndex)
                val updated = notebook.copy(pages = newPages, lastPageIndex = newIdx)
                notebook = updated
                pageIdx = newIdx
                onNotebookUpdated(updated)
                scope.launch { repo.updateNotebook(updated) }
                true
            }
        }
        controller.onScaleSelected = { f -> canvasViewRef?.scaleSelectedStrokes(f) }
        controller.onRecolorSelected = { c -> canvasViewRef?.recolorSelectedStrokes(c) }
        controller.onDuplicateSelected = { canvasViewRef?.duplicateSelectedStrokes() }
        controller.onDeleteSelected = { canvasViewRef?.deleteSelectedStrokes() }
        controller.onClearSelection = { canvasViewRef?.clearSelection() }
        onDispose {}
    }

    // Load page content whenever pageIdx changes
    LaunchedEffect(notebook.id, pageIdx, currentPage?.id, isSplitMode) {
        val page = currentPage ?: return@LaunchedEffect
        tileJob?.cancel()
        val loaded = repo.loadPageData(page.id)
        history = listOf(loaded)
        historyPos = 0

        var aspect = PaperTemplateRenderer.A4_RATIO
        var bmp: Bitmap? = null
        if (page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
            aspect = pdfEngine.getPageAspect(page.pdfPageIndex)
            bmp = pdfEngine.renderFullPage(page.pdfPageIndex, baseRenderWidth)
        }
        canvasViewRef?.updatePageContent(
            aspect = aspect,
            paperTemplate = page.template,
            pdfBmp = bmp,
            initialData = loaded,
            resetViewport = !settings.zoomLocked
        )
        val updated = notebook.copy(lastPageIndex = pageIdx)
        notebook = updated
        onNotebookUpdated(updated)
        repo.updateNotebook(updated)
        if (pdfEngine != null) {
            notebook.pages.getOrNull(pageIdx + 1)?.pdfPageIndex?.let { nextIdx ->
                scope.launch { pdfEngine.prefetchPage(nextIdx, baseRenderWidth) }
            }
            notebook.pages.getOrNull(pageIdx - 1)?.pdfPageIndex?.let { prevIdx ->
                scope.launch { pdfEngine.prefetchPage(prevIdx, baseRenderWidth) }
            }
        }
    }

    val borderColor = if (isSplitMode && isActivePane) Color(0xFF14B8A6)
    else if (isSplitMode) (if (darkTheme) Color(0xFF283640) else Color(0xFFCBD5E1))
    else Color.Transparent

    Box(
        modifier = modifier
            .clipToBounds()
            .then(if (isSplitMode) Modifier.border(if (isActivePane) 2.dp else 1.dp, borderColor) else Modifier)
    ) {
        key(notebook.id) {
            AndroidView(
                factory = { ctx ->
                    NoteCanvasView(ctx).apply {
                        canvasViewRef = this
                        setOnTouchListener { _, _ ->
                            if (!isActivePane) onActivate()
                            false
                        }
                    }
                },
                update = { view ->
                    view.currentTool = settings.tool
                    view.currentShape = settings.shapeKind
                    view.currentColorArgb = settings.activeColor
                    view.currentWidthPx = settings.widthPx
                    view.oneFingerDrawEnabled = settings.oneFingerDraw
                    view.eraserPartialMode = settings.eraserPartialMode
                    view.eraserHighlighterOnly = settings.eraserHlOnly
                    view.eraserSizeNorm = settings.eraserSizeNorm
                    view.holdToEraseEnabled = settings.holdToEraseEnabled
                    view.laserMode = settings.laserMode
                    view.laserColorArgb = settings.laserColor
                    view.rtlPageFlip = settings.rtlPageFlip
                    view.zoomLocked = settings.zoomLocked
                    view.pdfDarkMode = settings.pdfDarkMode
                    view.wristGuardHeightPx = if (isActivePane || !isSplitMode) settings.wristGuardPx else 0f
                    view.onZoomChanged = { z -> controller.zoomScale = z }
                    view.onSelectionChanged = { c -> controller.selectedCount = c }
                    view.onCanvasTouchStart = onCanvasTouchStart
                    view.onTextTap = { nx, ny ->
                        onActivate()
                        onRequestTextDialog(
                            null,
                            { text, color, size ->
                                val page = currentPage
                                if (text.isNotBlank() && page != null) {
                                    val cur = history.getOrNull(historyPos) ?: PageStrokesFile()
                                    val added = TextAnnotation(
                                        id = UUID.randomUUID().toString(),
                                        x = nx,
                                        y = ny,
                                        text = text.trim(),
                                        colorArgb = color,
                                        sizeSp = size
                                    )
                                    val updatedData = cur.copy(texts = cur.texts + added)
                                    val trimmed = history.take(historyPos + 1) + listOf(updatedData)
                                    history = trimmed
                                    historyPos = history.lastIndex
                                    view.updateDataFromExternal(updatedData)
                                    scope.launch { repo.savePageData(page.id, updatedData) }
                                }
                            },
                            null
                        )
                    }
                    view.onEditTextTap = { existing ->
                        onActivate()
                        onRequestTextDialog(
                            existing,
                            { text, color, size ->
                                val page = currentPage
                                if (text.isNotBlank() && page != null) {
                                    val cur = history.getOrNull(historyPos) ?: PageStrokesFile()
                                    val updatedList = cur.texts.map {
                                        if (it.id == existing.id) it.copy(text = text.trim(), colorArgb = color, sizeSp = size)
                                        else it
                                    }
                                    val updatedData = cur.copy(texts = updatedList)
                                    val trimmed = history.take(historyPos + 1) + listOf(updatedData)
                                    history = trimmed
                                    historyPos = history.lastIndex
                                    view.updateDataFromExternal(updatedData)
                                    scope.launch { repo.savePageData(page.id, updatedData) }
                                }
                            },
                            {
                                val page = currentPage
                                if (page != null) {
                                    val cur = history.getOrNull(historyPos) ?: PageStrokesFile()
                                    val updatedData = cur.copy(texts = cur.texts.filterNot { it.id == existing.id })
                                    val trimmed = history.take(historyPos + 1) + listOf(updatedData)
                                    history = trimmed
                                    historyPos = history.lastIndex
                                    view.updateDataFromExternal(updatedData)
                                    scope.launch { repo.savePageData(page.id, updatedData) }
                                }
                            }
                        )
                    }
                    view.onPageDataChanged = { newData ->
                        onActivate()
                        val page = currentPage
                        if (page != null) {
                            val trimmed = history.take(historyPos + 1) + listOf(newData)
                            history = if (trimmed.size > 50) trimmed.drop(1) else trimmed
                            historyPos = history.lastIndex
                            scope.launch { repo.savePageData(page.id, newData) }
                        }
                    }
                    view.onPageSwipe = { delta ->
                        onActivate()
                        val target = (pageIdx + delta).coerceIn(0, notebook.pages.lastIndex)
                        if (target != pageIdx) pageIdx = target
                    }
                    view.onRequestSharpTile = { normRect, _ ->
                        val page = currentPage
                        if (page != null && page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
                            tileJob?.cancel()
                            tileJob = scope.launch {
                                val maxDim = (maxOf(view.width, view.height) * 1.4f).roundToInt().coerceIn(1400, 2600)
                                val tile = pdfEngine.renderSharpTile(page.pdfPageIndex, normRect, maxDim)
                                if (tile != null) view.updateSharpTile(tile)
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Compact floating mini header badge for each pane ONLY in Split View
        if (isSplitMode) {
            val pillBg = if (isActivePane) Color(0xFF0F766E) else (if (darkTheme) Color(0xFF131C21) else Color(0xFFFFFFFF))
            val pillFg = if (isActivePane) Color.White else (if (darkTheme) Color(0xFFE2E8F0) else Color(0xFF0F172A))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = pillBg.copy(alpha = 0.92f),
                contentColor = pillFg,
                shadowElevation = 3.dp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .clickable { onActivate() }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = notebook.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp)
                    )
                    Text(
                        text = "${pageIdx + 1}/${notebook.pages.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = pillFg.copy(alpha = 0.85f)
                    )
                    if (onCloseSplitPane != null) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = null,
                            tint = pillFg,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onCloseSplitPane() }
                        )
                    }
                }
            }
        }
    }
}
