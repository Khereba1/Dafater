package com.khereba1.app.ui.editor

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.khereba1.app.R
import com.khereba1.app.data.*
import com.khereba1.app.engine.PaperTemplateRenderer
import com.khereba1.app.engine.PdfPageEngine
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private val PenColors = listOf(
    0xFF111827L,
    0xFF1D4ED8L,
    0xFFDC2626L,
    0xFF0F766EL,
    0xFF7C3AEDL,
    0xFFD97706L
)

private val HighlightColors = listOf(
    0xFFFACC15L,
    0xFF4ADE80L,
    0xFF38BDF8L,
    0xFFF472B6L,
    0xFFFB923CL
)

private val StrokeWidths = listOf(3f, 6f, 11f)

@Composable
fun EditorScreen(
    initialNotebook: Notebook,
    repo: NotebookRepository,
    onBack: () -> Unit,
    onExportPdf: (Notebook) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var notebook by remember { mutableStateOf(initialNotebook) }
    var pageIdx by remember {
        mutableIntStateOf(initialNotebook.lastPageIndex.coerceIn(0, (initialNotebook.pages.size - 1).coerceAtLeast(0)))
    }

    var tool by remember { mutableStateOf(ToolType.PEN) }
    var penColor by remember { mutableLongStateOf(PenColors.first()) }
    var hlColor by remember { mutableLongStateOf(HighlightColors.first()) }
    var widthPx by remember { mutableFloatStateOf(StrokeWidths[1]) }

    var oneFingerDraw by remember { mutableStateOf(true) }
    var wristGuardEnabled by remember { mutableStateOf(false) }
    var wristGuardHeightDp by remember { mutableFloatStateOf(150f) }

    var toolbarExpanded by remember { mutableStateOf(true) }
    var showPageStrip by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    var toolbarOffsetX by remember { mutableFloatStateOf(0f) }
    var toolbarOffsetY by remember { mutableFloatStateOf(0f) }

    var history by remember { mutableStateOf<List<List<Stroke>>>(listOf(emptyList())) }
    var historyPos by remember { mutableIntStateOf(0) }

    var canvasViewRef by remember { mutableStateOf<NoteCanvasView?>(null) }

    val pdfEngine = remember(notebook.id, notebook.pdfFileName) {
        repo.getPdfFile(notebook)?.let { PdfPageEngine(it) }
    }
    DisposableEffect(pdfEngine) {
        onDispose { pdfEngine?.close() }
    }

    val currentPage = notebook.pages.getOrNull(pageIdx)

    LaunchedEffect(pageIdx, currentPage?.id) {
        val page = currentPage ?: return@LaunchedEffect
        val loadedStrokes = repo.loadPageStrokes(page.id)
        history = listOf(loadedStrokes)
        historyPos = 0

        var aspect = PaperTemplateRenderer.A4_RATIO
        var bmp: Bitmap? = null
        if (page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
            aspect = pdfEngine.getPageAspect(page.pdfPageIndex)
            bmp = pdfEngine.renderPage(page.pdfPageIndex, 1500)
        }
        canvasViewRef?.updatePageContent(
            aspect = aspect,
            paperTemplate = page.template,
            pdfBmp = bmp,
            initialStrokes = loadedStrokes,
            resetViewport = true
        )
        val updated = notebook.copy(lastPageIndex = pageIdx)
        notebook = updated
        repo.updateNotebook(updated)
    }

    val activeColor = if (tool == ToolType.HIGHLIGHTER) hlColor else penColor
    val colorsList = if (tool == ToolType.HIGHLIGHTER) HighlightColors else PenColors

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AndroidView(
            factory = { ctx ->
                NoteCanvasView(ctx).apply {
                    canvasViewRef = this
                }
            },
            update = { view ->
                view.currentTool = tool
                view.currentColorArgb = activeColor
                view.currentWidthPx = widthPx
                view.oneFingerDrawEnabled = oneFingerDraw
                view.onStrokesChanged = { newStrokes ->
                    val page = currentPage
                    if (page != null) {
                        val trimmed = history.take(historyPos + 1) + listOf(newStrokes)
                        history = if (trimmed.size > 50) trimmed.drop(1) else trimmed
                        historyPos = history.lastIndex
                        scope.launch { repo.savePageStrokes(page.id, newStrokes) }
                    }
                }
                view.onPageSwipe = { delta ->
                    val target = (pageIdx + delta).coerceIn(0, notebook.pages.lastIndex)
                    if (target != pageIdx) pageIdx = target
                }
                view.onZoomSettled = { zoomScale ->
                    val page = currentPage
                    if (page != null && page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
                        scope.launch {
                            val hiResWidth = (1500 * zoomScale.coerceIn(1f, 2.2f)).roundToInt()
                            val sharpBmp = pdfEngine.renderPage(page.pdfPageIndex, hiResWidth)
                            if (sharpBmp != null) view.updatePdfBitmap(sharpBmp)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (wristGuardEnabled) {
            val density = LocalDensity.current
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(wristGuardHeightDp.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(34.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f))
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val deltaDp = with(density) { dragAmount.y.toDp().value }
                                wristGuardHeightDp = (wristGuardHeightDp - deltaDp).coerceIn(80f, 380f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.wrist_guard_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 10.dp, start = 12.dp, end = 12.dp)
                .offset { IntOffset(toolbarOffsetX.roundToInt(), toolbarOffsetY.roundToInt()) }
        ) {
            if (!toolbarExpanded) {
                FilledTonalIconButton(
                    onClick = { toolbarExpanded = true },
                    modifier = Modifier
                        .size(46.dp)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                toolbarOffsetX += dragAmount.x
                                toolbarOffsetY += dragAmount.y
                            }
                        }
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null)
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        RoundedCornerShape(22.dp)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DragIndicator,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(22.dp)
                                    .pointerInput(Unit) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            toolbarOffsetX += dragAmount.x
                                            toolbarOffsetY += dragAmount.y
                                        }
                                    }
                            )

                            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(20.dp))
                            }

                            ToolPillButton(
                                selected = tool == ToolType.PEN,
                                icon = Icons.Rounded.Edit,
                                onClick = { tool = ToolType.PEN }
                            )
                            ToolPillButton(
                                selected = tool == ToolType.HIGHLIGHTER,
                                icon = Icons.Rounded.Brush,
                                onClick = { tool = ToolType.HIGHLIGHTER }
                            )
                            ToolPillButton(
                                selected = tool == ToolType.ERASER,
                                icon = Icons.Rounded.AutoFixOff,
                                onClick = { tool = ToolType.ERASER }
                            )

                            IconButton(
                                onClick = {
                                    oneFingerDraw = !oneFingerDraw
                                    val msg = if (oneFingerDraw) context.getString(R.string.mode_draw_one_finger)
                                    else context.getString(R.string.mode_read_pan)
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (oneFingerDraw) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                            ) {
                                Icon(
                                    imageVector = if (oneFingerDraw) Icons.Rounded.TouchApp else Icons.Rounded.PanTool,
                                    contentDescription = null,
                                    tint = if (oneFingerDraw) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(
                                onClick = { wristGuardEnabled = !wristGuardEnabled },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (wristGuardEnabled) MaterialTheme.colorScheme.primaryContainer
                                        else Color.Transparent
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BackHand,
                                    contentDescription = null,
                                    tint = if (wristGuardEnabled) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            IconButton(
                                enabled = historyPos > 0,
                                onClick = {
                                    if (historyPos > 0) {
                                        historyPos--
                                        val restored = history[historyPos]
                                        canvasViewRef?.updateStrokesFromExternal(restored)
                                        currentPage?.let { p -> scope.launch { repo.savePageStrokes(p.id, restored) } }
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Undo, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                enabled = historyPos < history.lastIndex,
                                onClick = {
                                    if (historyPos < history.lastIndex) {
                                        historyPos++
                                        val restored = history[historyPos]
                                        canvasViewRef?.updateStrokesFromExternal(restored)
                                        currentPage?.let { p -> scope.launch { repo.savePageStrokes(p.id, restored) } }
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Rounded.Redo, contentDescription = null, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { showClearDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { showAddPageDialog = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { showPageStrip = !showPageStrip }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.ViewCarousel, contentDescription = null, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { onExportPdf(notebook) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(19.dp))
                            }

                            IconButton(onClick = { toolbarExpanded = false }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(22.dp))
                            }
                        }

                        if (tool != ToolType.ERASER) {
                            Spacer(Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                colorsList.forEach { c ->
                                    val selected = activeColor == c
                                    Box(
                                        modifier = Modifier
                                            .size(if (selected) 24.dp else 20.dp)
                                            .clip(CircleShape)
                                            .background(Color(c))
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                if (tool == ToolType.HIGHLIGHTER) hlColor = c else penColor = c
                                            }
                                    )
                                }

                                Spacer(Modifier.width(6.dp))

                                StrokeWidths.forEach { w ->
                                    val selected = widthPx == w
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                            )
                                            .clickable { widthPx = w },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size((w + 3f).dp.coerceAtMost(14.dp))
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.onSurface)
                                        )
                                    }
                                }

                                Spacer(Modifier.width(6.dp))

                                IconButton(
                                    enabled = pageIdx > 0,
                                    onClick = { pageIdx-- },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Text(
                                    text = "${pageIdx + 1}/${notebook.pages.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                IconButton(
                                    enabled = pageIdx < notebook.pages.lastIndex,
                                    onClick = { pageIdx++ },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { canvasViewRef?.resetZoom() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ZoomOutMap, contentDescription = null, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showPageStrip,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (wristGuardEnabled) (wristGuardHeightDp + 10f).dp else 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                tonalElevation = 4.dp,
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        itemsIndexed(notebook.pages) { idx, p ->
                            val isSel = idx == pageIdx
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { pageIdx = idx }
                            ) {
                                Text(
                                    text = if (p.type == PageType.PDF) "PDF ${idx + 1}" else "${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (notebook.pages.size <= 1) {
                                Toast.makeText(context, context.getString(R.string.min_one_page), Toast.LENGTH_SHORT).show()
                            } else {
                                val newPages = notebook.pages.toMutableList().apply { removeAt(pageIdx) }
                                val newIdx = pageIdx.coerceAtMost(newPages.lastIndex)
                                val updated = notebook.copy(pages = newPages, lastPageIndex = newIdx)
                                notebook = updated
                                pageIdx = newIdx
                                scope.launch { repo.updateNotebook(updated) }
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.clear_page)) },
            text = { Text(stringResource(R.string.clear_page_q)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        val page = currentPage ?: return@TextButton
                        val trimmed = history.take(historyPos + 1) + listOf(emptyList())
                        history = trimmed
                        historyPos = history.lastIndex
                        canvasViewRef?.updateStrokesFromExternal(emptyList())
                        scope.launch { repo.savePageStrokes(page.id, emptyList()) }
                    }
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showAddPageDialog) {
        val templates = listOf(
            PaperTemplate.RULED to R.string.tpl_ruled,
            PaperTemplate.BLANK to R.string.tpl_blank,
            PaperTemplate.GRID to R.string.tpl_grid,
            PaperTemplate.DOTTED to R.string.tpl_dotted,
            PaperTemplate.CORNELL to R.string.tpl_cornell
        )
        AlertDialog(
            onDismissRequest = { showAddPageDialog = false },
            title = { Text(stringResource(R.string.add_page)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    templates.forEach { (tpl, res) ->
                        FilledTonalButton(
                            onClick = {
                                showAddPageDialog = false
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
                                scope.launch { repo.updateNotebook(updated) }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(res))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddPageDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun ToolPillButton(
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(19.dp)
        )
    }
}
