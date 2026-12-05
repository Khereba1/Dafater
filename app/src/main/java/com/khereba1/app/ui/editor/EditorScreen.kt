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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.khereba1.app.R
import com.khereba1.app.data.*
import com.khereba1.app.engine.PaperTemplateRenderer
import com.khereba1.app.engine.PdfPageEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private val PenColors = listOf(
    0xFF111827L, // Ink Black
    0xFF1D4ED8L, // Royal Blue
    0xFFDC2626L, // Crimson Red
    0xFF0F766EL, // Deep Teal
    0xFF7C3AEDL, // Violet
    0xFFD97706L, // Amber
    0xFF059669L, // Emerald
    0xFFFFFFFFL  // White (great on dark PDFs)
)

private val HighlightColors = listOf(
    0xFFFACC15L, // Yellow
    0xFF4ADE80L, // Green
    0xFF38BDF8L, // Sky
    0xFFF472B6L, // Pink
    0xFFFB923CL  // Orange
)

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

    // Active tool & options
    var tool by remember { mutableStateOf(ToolType.PEN) }
    var shapeKind by remember { mutableStateOf(ShapeKind.LINE) }
    var penColor by remember { mutableLongStateOf(PenColors.first()) }
    var hlColor by remember { mutableLongStateOf(HighlightColors.first()) }
    var widthPx by remember { mutableFloatStateOf(5.5f) }
    var eraserHlOnly by remember { mutableStateOf(false) }

    // Modes
    var oneFingerDraw by remember { mutableStateOf(true) }
    var wristGuardEnabled by remember { mutableStateOf(false) }
    var wristGuardHeightDp by remember { mutableFloatStateOf(155f) }
    var pdfDarkMode by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    // Collapsible UI state
    var uiVisible by remember { mutableStateOf(true) }
    var showStyleTray by remember { mutableStateOf(false) }
    var showPageStrip by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var selectedCount by remember { mutableIntStateOf(0) }

    // Floating dock drag offset
    var dockOffsetX by remember { mutableFloatStateOf(0f) }
    var dockOffsetY by remember { mutableFloatStateOf(0f) }

    // Undo / Redo per page
    var history by remember { mutableStateOf<List<PageStrokesFile>>(listOf(PageStrokesFile())) }
    var historyPos by remember { mutableIntStateOf(0) }

    var canvasViewRef by remember { mutableStateOf<NoteCanvasView?>(null) }
    var tileJob by remember { mutableStateOf<Job?>(null) }

    val pdfEngine = remember(notebook.id, notebook.pdfFileName) {
        repo.getPdfFile(notebook)?.let { PdfPageEngine(it) }
    }
    DisposableEffect(pdfEngine) {
        onDispose { pdfEngine?.close() }
    }

    val currentPage = notebook.pages.getOrNull(pageIdx)

    LaunchedEffect(pageIdx, currentPage?.id) {
        val page = currentPage ?: return@LaunchedEffect
        tileJob?.cancel()
        val loaded = repo.loadPageData(page.id)
        history = listOf(loaded)
        historyPos = 0

        var aspect = PaperTemplateRenderer.A4_RATIO
        var bmp: Bitmap? = null
        if (page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
            aspect = pdfEngine.getPageAspect(page.pdfPageIndex)
            bmp = pdfEngine.renderFullPage(page.pdfPageIndex, 1600)
        }
        canvasViewRef?.updatePageContent(
            aspect = aspect,
            paperTemplate = page.template,
            pdfBmp = bmp,
            initialData = loaded,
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
            .background(Color(0xFF0A0F12))
    ) {
        // 1. FULL-SCREEN RAZOR-SHARP CANVAS
        AndroidView(
            factory = { ctx ->
                NoteCanvasView(ctx).apply {
                    canvasViewRef = this
                }
            },
            update = { view ->
                view.currentTool = tool
                view.currentShape = shapeKind
                view.currentColorArgb = activeColor
                view.currentWidthPx = widthPx
                view.oneFingerDrawEnabled = oneFingerDraw
                view.eraserHighlighterOnly = eraserHlOnly
                view.pdfDarkMode = pdfDarkMode
                view.onZoomChanged = { z -> zoomScale = z }
                view.onSelectionChanged = { c -> selectedCount = c }
                view.onTextTap = { nx, ny -> pendingTextPos = nx to ny }
                view.onPageDataChanged = { newData ->
                    val page = currentPage
                    if (page != null) {
                        val trimmed = history.take(historyPos + 1) + listOf(newData)
                        history = if (trimmed.size > 50) trimmed.drop(1) else trimmed
                        historyPos = history.lastIndex
                        scope.launch { repo.savePageData(page.id, newData) }
                    }
                }
                view.onPageSwipe = { delta ->
                    val target = (pageIdx + delta).coerceIn(0, notebook.pages.lastIndex)
                    if (target != pageIdx) pageIdx = target
                }
                view.onRequestSharpTile = { normRect, _ ->
                    val page = currentPage
                    if (page != null && page.type == PageType.PDF && page.pdfPageIndex != null && pdfEngine != null) {
                        tileJob?.cancel()
                        tileJob = scope.launch {
                            val maxDim = maxOf(view.width, view.height).coerceIn(1200, 2200)
                            val tile = pdfEngine.renderSharpTile(page.pdfPageIndex, normRect, maxDim)
                            if (tile != null) view.updateSharpTile(tile)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. WRIST GUARD OVERLAY (Draggable bottom palm shield)
        if (wristGuardEnabled) {
            val density = LocalDensity.current
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(wristGuardHeightDp.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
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
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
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

        // 3. MINIMAL TOP HUD BAR (Collapsible)
        AnimatedVisibility(
            visible = uiVisible,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                    Text(
                        text = notebook.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    // Zoom indicator chip (tap to reset 100%)
                    if (zoomScale > 1.04f || zoomScale < 0.96f) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clickable { canvasViewRef?.resetZoom() }
                        ) {
                            Text(
                                text = "${(zoomScale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Page navigation pill
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { showPageStrip = !showPageStrip }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                enabled = pageIdx > 0,
                                onClick = { pageIdx-- },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.ChevronLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${pageIdx + 1} / ${notebook.pages.size}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            IconButton(
                                enabled = pageIdx < notebook.pages.lastIndex,
                                onClick = { pageIdx++ },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    // Undo / Redo
                    IconButton(
                        enabled = historyPos > 0,
                        onClick = {
                            if (historyPos > 0) {
                                historyPos--
                                val restored = history[historyPos]
                                canvasViewRef?.updateDataFromExternal(restored)
                                currentPage?.let { p -> scope.launch { repo.savePageData(p.id, restored) } }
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
                                canvasViewRef?.updateDataFromExternal(restored)
                                currentPage?.let { p -> scope.launch { repo.savePageData(p.id, restored) } }
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.Redo, contentDescription = null, modifier = Modifier.size(20.dp))
                    }

                    // Overflow Menu (Insert Page, PDF Dark Mode, Clear, Export)
                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.add_page)) },
                                leadingIcon = { Icon(Icons.Rounded.NoteAdd, contentDescription = null) },
                                onClick = { showMoreMenu = false; showAddPageDialog = true }
                            )
                            if (notebook.pdfFileName != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.pdf_dark_mode)) },
                                    leadingIcon = {
                                        Icon(
                                            if (pdfDarkMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = { showMoreMenu = false; pdfDarkMode = !pdfDarkMode }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.export_pdf)) },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = { showMoreMenu = false; onExportPdf(notebook) }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.clear_page), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { showMoreMenu = false; showClearDialog = true }
                            )
                        }
                    }

                    // Hide all toolbars for 100% distraction-free view
                    IconButton(onClick = { uiVisible = false; showStyleTray = false }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Fullscreen, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        // Compact floating restore button when UI is collapsed
        if (!uiVisible) {
            FilledTonalIconButton(
                onClick = { uiVisible = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(14.dp)
                    .size(44.dp)
            ) {
                Icon(Icons.Rounded.FullscreenExit, contentDescription = null)
            }
        }

        // 4. FLOATING PRO TOOL DOCK (Draggable, Compact, with Style Popover)
        AnimatedVisibility(
            visible = uiVisible,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp)
                .offset { IntOffset(dockOffsetX.roundToInt(), dockOffsetY.roundToInt()) }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Popover Style Tray (Colors, Width Slider, Shape Picker, or Eraser Mode)
                AnimatedVisibility(visible = showStyleTray) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                        tonalElevation = 6.dp,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .width(220.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            when (tool) {
                                ToolType.ERASER -> {
                                    FilterChip(
                                        selected = !eraserHlOnly,
                                        onClick = { eraserHlOnly = false },
                                        label = { Text(stringResource(R.string.eraser_all)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    FilterChip(
                                        selected = eraserHlOnly,
                                        onClick = { eraserHlOnly = true },
                                        label = { Text(stringResource(R.string.eraser_hl_only)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                else -> {
                                    if (tool == ToolType.SHAPE) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            ShapeIconBtn(shapeKind == ShapeKind.LINE, Icons.Rounded.HorizontalRule) { shapeKind = ShapeKind.LINE }
                                            ShapeIconBtn(shapeKind == ShapeKind.ARROW, Icons.Rounded.ArrowOutward) { shapeKind = ShapeKind.ARROW }
                                            ShapeIconBtn(shapeKind == ShapeKind.RECT, Icons.Rounded.CropSquare) { shapeKind = ShapeKind.RECT }
                                            ShapeIconBtn(shapeKind == ShapeKind.OVAL, Icons.Rounded.RadioButtonUnchecked) { shapeKind = ShapeKind.OVAL }
                                        }
                                    }
                                    // Color swatches grid (2 rows of 4)
                                    val rows = colorsList.chunked(4)
                                    rows.forEach { rowColors ->
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            rowColors.forEach { c ->
                                                val sel = activeColor == c
                                                Box(
                                                    modifier = Modifier
                                                        .size(if (sel) 28.dp else 24.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(c))
                                                        .border(
                                                            width = if (sel) 2.5.dp else 1.dp,
                                                            color = if (sel) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.45f),
                                                            shape = CircleShape
                                                        )
                                                        .clickable {
                                                            if (tool == ToolType.HIGHLIGHTER) hlColor = c else penColor = c
                                                        }
                                                )
                                            }
                                        }
                                    }
                                    // Smooth stroke width slider
                                    Slider(
                                        value = widthPx,
                                        onValueChange = { widthPx = it },
                                        valueRange = 2f..18f,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                // Vertical Pro Tool Dock Capsule
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                    ) {
                        // Drag handle
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(22.dp)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        dockOffsetX += dragAmount.x
                                        dockOffsetY += dragAmount.y
                                    }
                                }
                        )

                        DockToolButton(tool == ToolType.PEN, Icons.Rounded.Edit) {
                            if (tool == ToolType.PEN) showStyleTray = !showStyleTray else { tool = ToolType.PEN; showStyleTray = false }
                        }
                        DockToolButton(tool == ToolType.HIGHLIGHTER, Icons.Rounded.Brush) {
                            if (tool == ToolType.HIGHLIGHTER) showStyleTray = !showStyleTray else { tool = ToolType.HIGHLIGHTER; showStyleTray = false }
                        }
                        DockToolButton(tool == ToolType.SHAPE, Icons.Rounded.Category) {
                            if (tool == ToolType.SHAPE) showStyleTray = !showStyleTray else { tool = ToolType.SHAPE; showStyleTray = true }
                        }
                        DockToolButton(tool == ToolType.TEXT, Icons.Rounded.TextFields) {
                            tool = ToolType.TEXT; showStyleTray = false
                        }
                        DockToolButton(tool == ToolType.LASSO, Icons.Rounded.Gesture) {
                            tool = ToolType.LASSO; showStyleTray = false
                            Toast.makeText(context, context.getString(R.string.lasso_hint), Toast.LENGTH_SHORT).show()
                        }
                        DockToolButton(tool == ToolType.LASER, Icons.Rounded.Flare) {
                            tool = ToolType.LASER; showStyleTray = false
                        }
                        DockToolButton(tool == ToolType.ERASER, Icons.Rounded.AutoFixOff) {
                            if (tool == ToolType.ERASER) showStyleTray = !showStyleTray else { tool = ToolType.ERASER; showStyleTray = false }
                        }

                        // Active color dot quick-open
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(activeColor))
                                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                .clickable { showStyleTray = !showStyleTray }
                        )

                        HorizontalDivider(modifier = Modifier.width(24.dp))

                        // Jnotes Mode Toggle: 1-Finger Write / 2-Finger Pan vs Read & Pan
                        IconButton(
                            onClick = {
                                oneFingerDraw = !oneFingerDraw
                                val msg = if (oneFingerDraw) context.getString(R.string.mode_draw_one_finger)
                                else context.getString(R.string.mode_read_pan)
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (oneFingerDraw) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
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

                        // Wrist Guard Toggle
                        IconButton(
                            onClick = { wristGuardEnabled = !wristGuardEnabled },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (wristGuardEnabled) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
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
                    }
                }
            }
        }

        // 5. LASSO FLOATING ACTION BAR (appears when strokes are selected)
        AnimatedVisibility(
            visible = selectedCount > 0,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (wristGuardEnabled) (wristGuardHeightDp + 12f).dp else 20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    TextButton(onClick = { canvasViewRef?.deleteSelectedStrokes() }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.lasso_delete), color = MaterialTheme.colorScheme.error)
                    }
                    FilledTonalButton(onClick = { canvasViewRef?.clearSelection() }) {
                        Text(stringResource(R.string.lasso_clear))
                    }
                }
            }
        }

        // 6. COLLAPSIBLE BOTTOM PAGE STRIP
        AnimatedVisibility(
            visible = showPageStrip && selectedCount == 0,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (wristGuardEnabled) (wristGuardHeightDp + 12f).dp else 14.dp)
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
                                color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { pageIdx = idx }
                            ) {
                                Text(
                                    text = if (p.type == PageType.PDF) "PDF ${idx + 1}" else "${idx + 1}",
                                    color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = { showAddPageDialog = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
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

    // Text annotation input dialog
    pendingTextPos?.let { (nx, ny) ->
        var noteText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            title = { Text(stringResource(R.string.add_text_title)) },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = { Text(stringResource(R.string.text_note_hint)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val page = currentPage
                    if (noteText.isNotBlank() && page != null) {
                        val cur = history.getOrNull(historyPos) ?: PageStrokesFile()
                        val added = TextAnnotation(
                            id = UUID.randomUUID().toString(),
                            x = nx,
                            y = ny,
                            text = noteText.trim(),
                            colorArgb = penColor,
                            sizeSp = 28f
                        )
                        val updatedData = cur.copy(texts = cur.texts + added)
                        val trimmed = history.take(historyPos + 1) + listOf(updatedData)
                        history = trimmed
                        historyPos = history.lastIndex
                        canvasViewRef?.updateDataFromExternal(updatedData)
                        scope.launch { repo.savePageData(page.id, updatedData) }
                    }
                    pendingTextPos = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPos = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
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
                        val empty = PageStrokesFile()
                        val trimmed = history.take(historyPos + 1) + listOf(empty)
                        history = trimmed
                        historyPos = history.lastIndex
                        canvasViewRef?.updateDataFromExternal(empty)
                        scope.launch { repo.savePageData(page.id, empty) }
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
private fun DockToolButton(
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ShapeIconBtn(
    selected: Boolean,
    icon: ImageVector,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}
