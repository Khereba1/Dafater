package com.khereba1.app.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.khereba1.app.PREFS
import com.khereba1.app.R
import com.khereba1.app.data.*
import com.khereba1.app.engine.PaperTemplateRenderer
import com.khereba1.app.engine.PdfPageEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private enum class DockPosition { RIGHT, LEFT, TOP, BOTTOM }

private val PenColors = listOf(
    0xFF111827L,
    0xFF1D4ED8L,
    0xFFDC2626L,
    0xFF0F766EL,
    0xFF7C3AEDL,
    0xFFD97706L,
    0xFF059669L,
    0xFFFFFFFFL
)

private val HighlightColors = listOf(
    0xFFFACC15L, // Yellow
    0xFF4ADE80L, // Mint Green
    0xFF38BDF8L, // Sky Blue
    0xFFF472B6L, // Rose Pink
    0xFFFB923CL, // Orange
    0xFFC084FCL, // Soft Lavender
    0xFFF87171L, // Soft Coral
    0xFF94A3B8L  // Cool Gray
)

private val LaserColors = listOf(
    0xFFEF4444L, // Laser Red
    0xFF3B82F6L, // Electric Blue
    0xFF22C55EL, // Bright Green
    0xFFEAB308L, // Gold Yellow
    0xFFA855F7L  // Neon Violet
)

@Composable
fun EditorScreen(
    initialNotebook: Notebook,
    repo: NotebookRepository,
    darkTheme: Boolean,
    onBack: () -> Unit,
    onExportPdf: (Notebook) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var notebook by remember { mutableStateOf(initialNotebook) }
    var pageIdx by remember {
        mutableIntStateOf(initialNotebook.lastPageIndex.coerceIn(0, (initialNotebook.pages.size - 1).coerceAtLeast(0)))
    }

    var tool by remember { mutableStateOf(ToolType.PEN) }
    var shapeKind by remember { mutableStateOf(ShapeKind.LINE) }
    var penColor by remember { mutableLongStateOf(PenColors.first()) }
    var hlColor by remember { mutableLongStateOf(HighlightColors.first()) }
    var widthPx by remember { mutableFloatStateOf(5.5f) }

    // Persisted Eraser, Laser & Dock preferences (Default eraser = Partial / Touch Spot Only!)
    var eraserPartialMode by remember { mutableStateOf(prefs.getBoolean("eraser_partial", true)) }
    var eraserHlOnly by remember { mutableStateOf(false) }
    var eraserSizeNorm by remember { mutableFloatStateOf(0.025f) }
    var holdToEraseEnabled by remember { mutableStateOf(prefs.getBoolean("hold_to_erase", true)) }
    var laserMode by remember { mutableStateOf(LaserMode.TRAIL) }
    var laserColor by remember { mutableLongStateOf(LaserColors.first()) }
    var rtlPageFlip by remember { mutableStateOf(prefs.getBoolean("rtl_page_flip", false)) }

    var dockPosition by remember {
        val saved = prefs.getString("dock_pos", DockPosition.RIGHT.name) ?: DockPosition.RIGHT.name
        mutableStateOf(runCatching { DockPosition.valueOf(saved) }.getOrDefault(DockPosition.RIGHT))
    }
    var dockLocked by remember { mutableStateOf(prefs.getBoolean("dock_locked", false)) }

    var oneFingerDraw by remember { mutableStateOf(true) }
    var wristGuardEnabled by remember { mutableStateOf(false) }
    var wristGuardHeightDp by remember { mutableFloatStateOf(160f) }
    val maxWristGuardDp = (config.screenHeightDp * 0.85f).coerceAtLeast(360f)

    var pdfDarkMode by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1f) }

    var uiVisible by remember { mutableStateOf(true) }
    var showStyleTray by remember { mutableStateOf(false) }
    var showPageStrip by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDockDialog by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var pendingTextPos by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var selectedCount by remember { mutableIntStateOf(0) }

    var dockOffsetX by remember { mutableFloatStateOf(0f) }
    var dockOffsetY by remember { mutableFloatStateOf(0f) }

    var history by remember { mutableStateOf<List<PageStrokesFile>>(listOf(PageStrokesFile())) }
    var historyPos by remember { mutableIntStateOf(0) }

    var canvasViewRef by remember { mutableStateOf<NoteCanvasView?>(null) }
    var tileJob by remember { mutableStateOf<Job?>(null) }

    BackHandler(enabled = showStyleTray || showPageStrip || selectedCount > 0) {
        when {
            selectedCount > 0 -> canvasViewRef?.clearSelection()
            showStyleTray -> showStyleTray = false
            showPageStrip -> showPageStrip = false
        }
    }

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
            bmp = pdfEngine.renderFullPage(page.pdfPageIndex, 2400)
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
        if (pdfEngine != null) {
            notebook.pages.getOrNull(pageIdx + 1)?.pdfPageIndex?.let { nextIdx ->
                scope.launch { pdfEngine.prefetchPage(nextIdx, 2400) }
            }
            notebook.pages.getOrNull(pageIdx - 1)?.pdfPageIndex?.let { prevIdx ->
                scope.launch { pdfEngine.prefetchPage(prevIdx, 2400) }
            }
        }
    }

    val activeColor = if (tool == ToolType.HIGHLIGHTER) hlColor else penColor
    val colorsList = if (tool == ToolType.HIGHLIGHTER) HighlightColors else PenColors
    val wristGuardPx = with(density) { if (wristGuardEnabled) wristGuardHeightDp.dp.toPx() else 0f }

    val canvasBackdrop = if (darkTheme) Color(0xFF0A0F12) else Color(0xFFE3E8EE)
    val hudBg = if (darkTheme) Color(0xFF131C21).copy(alpha = 0.95f) else Color(0xFFFFFFFF).copy(alpha = 0.96f)
    val hudChipBg = if (darkTheme) Color(0xFF1E293B) else Color(0xFFF1F5F9)
    val hudFg = if (darkTheme) Color(0xFFE2E8F0) else Color(0xFF0F172A)
    val hudMuted = if (darkTheme) Color(0xFF64748B) else Color(0xFF94A3B8)
    val hudBorder = if (darkTheme) Color(0xFF283640) else Color(0xFFCBD5E1)
    val activeChipBg = if (darkTheme) Color(0xFF115E59) else Color(0xFFCCFBF1)
    val activeChipFg = if (darkTheme) Color(0xFFCCFBF1) else Color(0xFF0F766E)

    val isHorizontalDock = dockPosition == DockPosition.TOP || dockPosition == DockPosition.BOTTOM

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackdrop)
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
                view.eraserPartialMode = eraserPartialMode
                view.eraserHighlighterOnly = eraserHlOnly
                view.eraserSizeNorm = eraserSizeNorm
                view.holdToEraseEnabled = holdToEraseEnabled
                view.laserMode = laserMode
                view.laserColorArgb = laserColor
                view.rtlPageFlip = rtlPageFlip
                view.pdfDarkMode = pdfDarkMode
                view.wristGuardHeightPx = wristGuardPx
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
                            val maxDim = (maxOf(view.width, view.height) * 1.45f).roundToInt().coerceIn(1800, 3000)
                            val tile = pdfEngine.renderSharpTile(page.pdfPageIndex, normRect, maxDim)
                            if (tile != null) view.updateSharpTile(tile)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. WRIST GUARD RESIZE HANDLE (unlimited upward resize up to 85% of screen!)
        if (wristGuardEnabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (wristGuardHeightDp - 16f).coerceAtLeast(0f).dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF115E59).copy(alpha = 0.94f))
                    .pointerInput(maxWristGuardDp) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { dragAmount.y.toDp().value }
                            wristGuardHeightDp = (wristGuardHeightDp - deltaDp).coerceIn(80f, maxWristGuardDp)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = Color(0xFFCCFBF1),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.wrist_guard_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFCCFBF1)
                    )
                }
            }
        }

        // 3. MINIMAL TOP HUD BAR
        AnimatedVisibility(
            visible = uiVisible,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = hudBg,
                contentColor = hudFg,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, hudBorder, RoundedCornerShape(16.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = hudFg)
                    }
                    Text(
                        text = notebook.title,
                        color = hudFg,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    if (zoomScale > 1.04f || zoomScale < 0.96f) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF115E59),
                            contentColor = Color(0xFFCCFBF1),
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clickable { canvasViewRef?.resetZoom() }
                        ) {
                            Text(
                                text = "${(zoomScale * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = hudChipBg,
                        contentColor = hudFg,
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
                                Icon(
                                    Icons.Rounded.ChevronLeft,
                                    contentDescription = null,
                                    tint = if (pageIdx > 0) hudFg else hudMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "${pageIdx + 1} / ${notebook.pages.size}",
                                color = hudFg,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            IconButton(
                                enabled = pageIdx < notebook.pages.lastIndex,
                                onClick = { pageIdx++ },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = if (pageIdx < notebook.pages.lastIndex) hudFg else hudMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(4.dp))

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
                        Icon(
                            Icons.Rounded.Undo,
                            contentDescription = null,
                            tint = if (historyPos > 0) hudFg else hudMuted,
                            modifier = Modifier.size(20.dp)
                        )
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
                        Icon(
                            Icons.Rounded.Redo,
                            contentDescription = null,
                            tint = if (historyPos < history.lastIndex) hudFg else hudMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                        }
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.toolbar_layout)) },
                                leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                onClick = { showMoreMenu = false; showDockDialog = true }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.swipe_direction) + ": " +
                                            stringResource(if (rtlPageFlip) R.string.swipe_rtl else R.string.swipe_ltr)
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                                onClick = {
                                    rtlPageFlip = !rtlPageFlip
                                    prefs.edit().putBoolean("rtl_page_flip", rtlPageFlip).apply()
                                    showMoreMenu = false
                                }
                            )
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

                    IconButton(onClick = { uiVisible = false; showStyleTray = false }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Fullscreen, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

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

        // 4. FLEXIBLE PRO TOOL DOCK (Right / Left / Top-under-HUD / Bottom-Horizontal + Lockable!)
        val dockAlignment = when (dockPosition) {
            DockPosition.RIGHT -> Alignment.CenterEnd
            DockPosition.LEFT -> Alignment.CenterStart
            DockPosition.TOP -> Alignment.TopCenter
            DockPosition.BOTTOM -> Alignment.BottomCenter
        }
        val dockPaddingModifier = when (dockPosition) {
            DockPosition.RIGHT -> Modifier.padding(end = 12.dp)
            DockPosition.LEFT -> Modifier.padding(start = 12.dp)
            DockPosition.TOP -> Modifier.statusBarsPadding().padding(top = 64.dp, start = 12.dp, end = 12.dp)
            DockPosition.BOTTOM -> Modifier.navigationBarsPadding().padding(
                bottom = if (wristGuardEnabled) (wristGuardHeightDp + 26f).dp else 14.dp,
                start = 12.dp,
                end = 12.dp
            )
        }

        AnimatedVisibility(
            visible = uiVisible,
            modifier = Modifier
                .align(dockAlignment)
                .then(dockPaddingModifier)
                .offset { IntOffset(dockOffsetX.roundToInt(), dockOffsetY.roundToInt()) }
        ) {
            val styleTrayContent: @Composable () -> Unit = {
                AnimatedVisibility(visible = showStyleTray) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = hudBg,
                        contentColor = hudFg,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .width(228.dp)
                            .border(1.dp, hudBorder, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            when (tool) {
                                ToolType.ERASER -> {
                                    FilterChip(
                                        selected = eraserPartialMode,
                                        onClick = {
                                            eraserPartialMode = true
                                            prefs.edit().putBoolean("eraser_partial", true).apply()
                                        },
                                        label = { Text(stringResource(R.string.eraser_partial)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    FilterChip(
                                        selected = !eraserPartialMode,
                                        onClick = {
                                            eraserPartialMode = false
                                            prefs.edit().putBoolean("eraser_partial", false).apply()
                                        },
                                        label = { Text(stringResource(R.string.eraser_stroke)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(color = hudBorder)
                                    FilterChip(
                                        selected = eraserHlOnly,
                                        onClick = { eraserHlOnly = !eraserHlOnly },
                                        label = { Text(stringResource(R.string.eraser_hl_only)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    FilterChip(
                                        selected = holdToEraseEnabled,
                                        onClick = {
                                            holdToEraseEnabled = !holdToEraseEnabled
                                            prefs.edit().putBoolean("hold_to_erase", holdToEraseEnabled).apply()
                                        },
                                        label = { Text(stringResource(R.string.eraser_hold_pen)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Slider(
                                        value = eraserSizeNorm,
                                        onValueChange = { eraserSizeNorm = it },
                                        valueRange = 0.012f..0.065f,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                ToolType.LASER -> {
                                    FilterChip(
                                        selected = laserMode == LaserMode.TRAIL,
                                        onClick = { laserMode = LaserMode.TRAIL },
                                        label = { Text(stringResource(R.string.laser_trail)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    FilterChip(
                                        selected = laserMode == LaserMode.MULTI_STROKE,
                                        onClick = { laserMode = LaserMode.MULTI_STROKE },
                                        label = { Text(stringResource(R.string.laser_multi)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    FilterChip(
                                        selected = laserMode == LaserMode.DOT,
                                        onClick = { laserMode = LaserMode.DOT },
                                        label = { Text(stringResource(R.string.laser_dot)) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    HorizontalDivider(color = hudBorder)
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        LaserColors.forEach { c ->
                                            val sel = laserColor == c
                                            Box(
                                                modifier = Modifier
                                                    .size(if (sel) 26.dp else 22.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(c))
                                                    .border(
                                                        width = if (sel) 2.5.dp else 1.dp,
                                                        color = if (sel) Color.White else Color.Gray.copy(alpha = 0.5f),
                                                        shape = CircleShape
                                                    )
                                                    .clickable { laserColor = c }
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    if (tool == ToolType.SHAPE) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            ShapeIconBtn(shapeKind == ShapeKind.LINE, Icons.Rounded.HorizontalRule, hudFg) { shapeKind = ShapeKind.LINE }
                                            ShapeIconBtn(shapeKind == ShapeKind.ARROW, Icons.Rounded.ArrowOutward, hudFg) { shapeKind = ShapeKind.ARROW }
                                            ShapeIconBtn(shapeKind == ShapeKind.RECT, Icons.Rounded.CropSquare, hudFg) { shapeKind = ShapeKind.RECT }
                                            ShapeIconBtn(shapeKind == ShapeKind.OVAL, Icons.Rounded.RadioButtonUnchecked, hudFg) { shapeKind = ShapeKind.OVAL }
                                        }
                                    }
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
                                                            color = if (sel) Color(0xFF14B8A6) else Color.Gray.copy(alpha = 0.5f),
                                                            shape = CircleShape
                                                        )
                                                        .clickable {
                                                            if (tool == ToolType.HIGHLIGHTER) hlColor = c else penColor = c
                                                        }
                                                )
                                            }
                                        }
                                    }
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
            }

            val dockItemsContent: @Composable () -> Unit = {
                // Clean minimal handle/lock icon with comfortable 30dp breathing room (no background circle)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clickable { showDockDialog = true }
                        .pointerInput(dockLocked) {
                            if (!dockLocked) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    dockOffsetX += dragAmount.x
                                    dockOffsetY += dragAmount.y
                                }
                            }
                        }
                ) {
                    Icon(
                        imageVector = if (dockLocked) Icons.Rounded.Lock else Icons.Rounded.DragHandle,
                        contentDescription = null,
                        tint = if (dockLocked) Color(0xFF14B8A6) else hudMuted,
                        modifier = Modifier.size(if (dockLocked) 19.dp else 22.dp)
                    )
                }

                DockToolButton(tool == ToolType.PEN, Icons.Rounded.Edit, hudFg) {
                    if (tool == ToolType.PEN) showStyleTray = !showStyleTray else { tool = ToolType.PEN; showStyleTray = false }
                }
                DockToolButton(tool == ToolType.HIGHLIGHTER, Icons.Rounded.Brush, hudFg) {
                    if (tool == ToolType.HIGHLIGHTER) showStyleTray = !showStyleTray else { tool = ToolType.HIGHLIGHTER; showStyleTray = false }
                }
                DockToolButton(tool == ToolType.SHAPE, Icons.Rounded.Category, hudFg) {
                    if (tool == ToolType.SHAPE) showStyleTray = !showStyleTray else { tool = ToolType.SHAPE; showStyleTray = false }
                }
                DockToolButton(tool == ToolType.TEXT, Icons.Rounded.TextFields, hudFg) {
                    tool = ToolType.TEXT; showStyleTray = false
                }
                DockToolButton(tool == ToolType.LASSO, Icons.Rounded.Gesture, hudFg) {
                    tool = ToolType.LASSO; showStyleTray = false
                    Toast.makeText(context, context.getString(R.string.lasso_hint), Toast.LENGTH_SHORT).show()
                }
                DockToolButton(tool == ToolType.LASER, Icons.Rounded.Flare, hudFg) {
                    if (tool == ToolType.LASER) showStyleTray = !showStyleTray else { tool = ToolType.LASER; showStyleTray = false }
                }
                IconButton(
                    onClick = {
                        if (tool == ToolType.ERASER) showStyleTray = !showStyleTray else { tool = ToolType.ERASER; showStyleTray = false }
                    },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (tool == ToolType.ERASER) Color(0xFF14B8A6) else Color.Transparent)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_eraser),
                        contentDescription = null,
                        tint = if (tool == ToolType.ERASER) Color(0xFF042F2E) else hudFg,
                        modifier = Modifier.size(20.dp)
                    )
                }

                val indicatorColor: Long? = when (tool) {
                    ToolType.PEN, ToolType.SHAPE, ToolType.TEXT -> penColor
                    ToolType.HIGHLIGHTER -> hlColor
                    ToolType.LASER -> laserColor
                    ToolType.ERASER, ToolType.LASSO -> null
                }
                if (indicatorColor != null) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(indicatorColor))
                            .border(1.5.dp, hudFg.copy(alpha = 0.6f), CircleShape)
                            .clickable {
                                if (tool != ToolType.TEXT) showStyleTray = !showStyleTray
                            }
                    )
                }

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
                        .background(if (oneFingerDraw) activeChipBg else Color.Transparent)
                ) {
                    Icon(
                        imageVector = if (oneFingerDraw) Icons.Rounded.TouchApp else Icons.Rounded.PanTool,
                        contentDescription = null,
                        tint = if (oneFingerDraw) activeChipFg else hudMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(
                    onClick = { wristGuardEnabled = !wristGuardEnabled },
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(if (wristGuardEnabled) activeChipBg else Color.Transparent)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BackHand,
                        contentDescription = null,
                        tint = if (wristGuardEnabled) activeChipFg else hudMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            if (isHorizontalDock) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dockPosition == DockPosition.BOTTOM) styleTrayContent()
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = hudBg,
                        contentColor = hudFg,
                        shadowElevation = 6.dp,
                        modifier = Modifier.border(1.dp, hudBorder, RoundedCornerShape(24.dp))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            dockItemsContent()
                        }
                    }
                    if (dockPosition == DockPosition.TOP) styleTrayContent()
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (dockPosition == DockPosition.RIGHT) styleTrayContent()
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = hudBg,
                        contentColor = hudFg,
                        shadowElevation = 6.dp,
                        modifier = Modifier.border(1.dp, hudBorder, RoundedCornerShape(24.dp))
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                        ) {
                            dockItemsContent()
                        }
                    }
                    if (dockPosition == DockPosition.LEFT) styleTrayContent()
                }
            }
        }

        // 5. PRO LASSO TRANSFORM & ACTION BAR
        val bottomExtra = if (dockPosition == DockPosition.BOTTOM && uiVisible) 66f else 0f
        AnimatedVisibility(
            visible = selectedCount > 0,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = ((if (wristGuardEnabled) wristGuardHeightDp + 24f else 20f) + bottomExtra).dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = hudBg,
                contentColor = hudFg,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .border(1.dp, hudBorder, RoundedCornerShape(22.dp))
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PenColors.take(6).forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .border(1.dp, Color.Gray.copy(alpha = 0.5f), CircleShape)
                                    .clickable { canvasViewRef?.recolorSelectedStrokes(c) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { canvasViewRef?.scaleSelectedStrokes(0.85f) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { canvasViewRef?.scaleSelectedStrokes(1.18f) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                        }
                        IconButton(
                            onClick = { canvasViewRef?.duplicateSelectedStrokes() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = hudFg, modifier = Modifier.size(19.dp))
                        }
                        IconButton(
                            onClick = { canvasViewRef?.deleteSelectedStrokes() },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        FilledTonalButton(
                            onClick = { canvasViewRef?.clearSelection() },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(stringResource(R.string.lasso_clear))
                        }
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
                .padding(bottom = ((if (wristGuardEnabled) wristGuardHeightDp + 24f else 14f) + bottomExtra).dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = hudBg,
                contentColor = hudFg,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .border(1.dp, hudBorder, RoundedCornerShape(16.dp))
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
                                color = if (isSel) Color(0xFF14B8A6) else hudChipBg,
                                contentColor = if (isSel) Color(0xFF042F2E) else hudFg,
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
                        onClick = { showAddPageDialog = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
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
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    // Toolbar Position & Lock Dialog
    if (showDockDialog) {
        val options = listOf(
            DockPosition.RIGHT to R.string.dock_right,
            DockPosition.LEFT to R.string.dock_left,
            DockPosition.TOP to R.string.dock_top,
            DockPosition.BOTTOM to R.string.dock_bottom
        )
        AlertDialog(
            onDismissRequest = { showDockDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.toolbar_layout)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { (pos, res) ->
                        FilterChip(
                            selected = dockPosition == pos,
                            onClick = {
                                dockPosition = pos
                                dockOffsetX = 0f
                                dockOffsetY = 0f
                                prefs.edit().putString("dock_pos", pos.name).apply()
                            },
                            label = { Text(stringResource(res)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    HorizontalDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.dock_lock), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = dockLocked,
                            onCheckedChange = {
                                dockLocked = it
                                prefs.edit().putBoolean("dock_locked", it).apply()
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDockDialog = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    pendingTextPos?.let { (nx, ny) ->
        var noteText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingTextPos = null },
            containerColor = MaterialTheme.colorScheme.surface,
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
            containerColor = MaterialTheme.colorScheme.surface,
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
            containerColor = MaterialTheme.colorScheme.surface,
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
    defaultTint: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(if (selected) Color(0xFF14B8A6) else Color.Transparent)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) Color(0xFF042F2E) else defaultTint,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ShapeIconBtn(
    selected: Boolean,
    icon: ImageVector,
    defaultTint: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFF115E59) else Color.Transparent)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) Color(0xFFCCFBF1) else defaultTint,
            modifier = Modifier.size(20.dp)
        )
    }
}
