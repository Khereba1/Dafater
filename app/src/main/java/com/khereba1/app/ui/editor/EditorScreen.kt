package com.khereba1.app.ui.editor

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.khereba1.app.PREFS
import com.khereba1.app.R
import com.khereba1.app.data.*
import kotlin.math.roundToInt

private enum class DockPosition { INTEGRATED, RIGHT, LEFT, TOP, BOTTOM }

private data class TextDialogRequest(
    val existing: TextAnnotation?,
    val onSave: (String, Long, Float) -> Unit,
    val onDelete: (() -> Unit)?
)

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
    0xFFFACC15L,
    0xFF4ADE80L,
    0xFF38BDF8L,
    0xFFF472B6L,
    0xFFFB923CL,
    0xFFC084FCL,
    0xFFF87171L,
    0xFF94A3B8L
)

private val LaserColors = listOf(
    0xFFEF4444L,
    0xFF3B82F6L,
    0xFF22C55EL,
    0xFFEAB308L,
    0xFFA855F7L
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EditorScreen(
    openTabs: List<Notebook>,
    activeTabId: String,
    allNotebooks: List<Notebook>,
    repo: NotebookRepository,
    darkTheme: Boolean,
    onSelectTab: (String) -> Unit,
    onOpenNewTab: (Notebook) -> Unit,
    onCloseTab: (String) -> Unit,
    onNotebookUpdated: (Notebook) -> Unit,
    onBack: () -> Unit,
    onExportPdf: (Notebook) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    val primaryNotebook = openTabs.firstOrNull { it.id == activeTabId } ?: openTabs.firstOrNull() ?: return

    // Split View state (session-only)
    var splitNotebook by remember { mutableStateOf<Notebook?>(null) }
    var activePane by remember { mutableIntStateOf(0) } // 0 = primary, 1 = split
    var splitRatio by remember { mutableFloatStateOf(0.5f) }

    val paneA = remember { PaneController() }
    val paneB = remember { PaneController() }
    val activeController = if (splitNotebook != null && activePane == 1) paneB else paneA
    val activeNb = activeController.notebook ?: if (splitNotebook != null && activePane == 1) splitNotebook!! else primaryNotebook

    // Shared Tool State
    var tool by remember { mutableStateOf(ToolType.PEN) }
    var shapeKind by remember { mutableStateOf(ShapeKind.LINE) }
    var penColor by remember { mutableLongStateOf(PenColors.first()) }
    var hlColor by remember { mutableLongStateOf(HighlightColors.first()) }
    var textColor by remember { mutableLongStateOf(PenColors.first()) }
    var textSizeSp by remember { mutableFloatStateOf(28f) }
    var widthPx by remember { mutableFloatStateOf(5.5f) }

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
    var zoomLocked by remember { mutableStateOf(false) }

    var uiVisible by remember { mutableStateOf(true) }
    var showStyleTray by remember { mutableStateOf(false) }
    var showPageStrip by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDockDialog by remember { mutableStateOf(false) }
    var showAddPageDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var pickerMode by remember { mutableStateOf<String?>(null) } // "TAB" or "SPLIT"
    var textDialogRequest by remember { mutableStateOf<TextDialogRequest?>(null) }

    var dockOffsetX by remember { mutableFloatStateOf(0f) }
    var dockOffsetY by remember { mutableFloatStateOf(0f) }

    BackHandler(enabled = showStyleTray || showPageStrip || activeController.selectedCount > 0) {
        when {
            activeController.selectedCount > 0 -> activeController.onClearSelection()
            showStyleTray -> showStyleTray = false
            showPageStrip -> showPageStrip = false
        }
    }

    val activeColor = if (tool == ToolType.HIGHLIGHTER) hlColor else penColor
    val colorsList = if (tool == ToolType.HIGHLIGHTER) HighlightColors else PenColors
    val wristGuardPx = with(density) { if (wristGuardEnabled) wristGuardHeightDp.dp.toPx() else 0f }

    val sharedSettings = SharedToolSettings(
        tool = tool,
        shapeKind = shapeKind,
        activeColor = activeColor,
        penColor = penColor,
        textColor = textColor,
        textSizeSp = textSizeSp,
        widthPx = widthPx,
        oneFingerDraw = oneFingerDraw,
        eraserPartialMode = eraserPartialMode,
        eraserHlOnly = eraserHlOnly,
        eraserSizeNorm = eraserSizeNorm,
        holdToEraseEnabled = holdToEraseEnabled,
        laserMode = laserMode,
        laserColor = laserColor,
        rtlPageFlip = rtlPageFlip,
        zoomLocked = zoomLocked,
        pdfDarkMode = pdfDarkMode,
        wristGuardPx = wristGuardPx
    )

    val canvasBackdrop = if (darkTheme) Color(0xFF0A0F12) else Color(0xFFE3E8EE)
    val hudBg = if (darkTheme) Color(0xFF131C21).copy(alpha = 0.95f) else Color(0xFFFFFFFF).copy(alpha = 0.96f)
    val hudChipBg = if (darkTheme) Color(0xFF1E293B) else Color(0xFFF1F5F9)
    val hudFg = if (darkTheme) Color(0xFFE2E8F0) else Color(0xFF0F172A)
    val hudMuted = if (darkTheme) Color(0xFF64748B) else Color(0xFF94A3B8)
    val hudBorder = if (darkTheme) Color(0xFF283640) else Color(0xFFCBD5E1)
    val activeChipBg = if (darkTheme) Color(0xFF115E59) else Color(0xFFCCFBF1)
    val activeChipFg = if (darkTheme) Color(0xFFCCFBF1) else Color(0xFF0F766E)

    val isHorizontalDock = dockPosition == DockPosition.TOP || dockPosition == DockPosition.BOTTOM
    val isLandscape = config.screenWidthDp > config.screenHeightDp
    val showTabsBar = uiVisible && openTabs.size > 1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackdrop)
    ) {
        // 1. SINGLE OR SPLIT CANVAS WORKSPACE (clears top HUD + tabs cleanly; expands 100% in fullscreen!)
        val isIntegratedDock = dockPosition == DockPosition.INTEGRATED
        val workspaceTopPad = when {
            !uiVisible -> 0.dp
            showTabsBar && isIntegratedDock -> 136.dp
            showTabsBar -> 90.dp
            isIntegratedDock -> 102.dp
            else -> 54.dp
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (uiVisible) Modifier.statusBarsPadding() else Modifier)
                .padding(top = workspaceTopPad)
        ) {
        val secondNb = splitNotebook
        if (secondNb == null) {
            NotebookPane(
                initialNotebook = primaryNotebook,
                repo = repo,
                settings = sharedSettings,
                controller = paneA,
                isSplitMode = false,
                isActivePane = true,
                darkTheme = darkTheme,
                onActivate = { activePane = 0 },
                onNotebookUpdated = onNotebookUpdated,
                onCanvasTouchStart = { if (showStyleTray) showStyleTray = false },
                onRequestTextDialog = { ex, onSave, onDel -> textDialogRequest = TextDialogRequest(ex, onSave, onDel) },
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLandscape) {
            // Landscape Split: Left + Draggable Vertical Divider + Right
            val totalWidthPx = with(density) { config.screenWidthDp.dp.toPx() }.coerceAtLeast(1f)
            Row(modifier = Modifier.fillMaxSize()) {
                NotebookPane(
                    initialNotebook = primaryNotebook,
                    repo = repo,
                    settings = sharedSettings,
                    controller = paneA,
                    isSplitMode = true,
                    isActivePane = activePane == 0,
                    darkTheme = darkTheme,
                    onActivate = { activePane = 0 },
                    onNotebookUpdated = onNotebookUpdated,
                    onCanvasTouchStart = { if (showStyleTray) showStyleTray = false },
                onRequestTextDialog = { ex, onSave, onDel -> textDialogRequest = TextDialogRequest(ex, onSave, onDel) },
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(splitRatio)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(12.dp)
                        .background(hudBorder.copy(alpha = 0.5f))
                        .pointerInput(totalWidthPx) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                splitRatio = (splitRatio + dragAmount.x / totalWidthPx).coerceIn(0.25f, 0.75f)
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(44.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF14B8A6))
                    )
                }
                NotebookPane(
                    initialNotebook = secondNb,
                    repo = repo,
                    settings = sharedSettings,
                    controller = paneB,
                    isSplitMode = true,
                    isActivePane = activePane == 1,
                    darkTheme = darkTheme,
                    onActivate = { activePane = 1 },
                    onNotebookUpdated = { updated ->
                        splitNotebook = updated
                        onNotebookUpdated(updated)
                    },
                    onCloseSplitPane = {
                        splitNotebook = null
                        activePane = 0
                    },
                    onCanvasTouchStart = { if (showStyleTray) showStyleTray = false },
                onRequestTextDialog = { ex, onSave, onDel -> textDialogRequest = TextDialogRequest(ex, onSave, onDel) },
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(1f - splitRatio)
                )
            }
        } else {
            // Portrait Split: Top + Draggable Horizontal Divider + Bottom
            val totalHeightPx = with(density) { config.screenHeightDp.dp.toPx() }.coerceAtLeast(1f)
            Column(modifier = Modifier.fillMaxSize()) {
                NotebookPane(
                    initialNotebook = primaryNotebook,
                    repo = repo,
                    settings = sharedSettings,
                    controller = paneA,
                    isSplitMode = true,
                    isActivePane = activePane == 0,
                    darkTheme = darkTheme,
                    onActivate = { activePane = 0 },
                    onNotebookUpdated = onNotebookUpdated,
                    onCanvasTouchStart = { if (showStyleTray) showStyleTray = false },
                onRequestTextDialog = { ex, onSave, onDel -> textDialogRequest = TextDialogRequest(ex, onSave, onDel) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(splitRatio)
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .background(hudBorder.copy(alpha = 0.5f))
                        .pointerInput(totalHeightPx) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                splitRatio = (splitRatio + dragAmount.y / totalHeightPx).coerceIn(0.25f, 0.75f)
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(44.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF14B8A6))
                    )
                }
                NotebookPane(
                    initialNotebook = secondNb,
                    repo = repo,
                    settings = sharedSettings,
                    controller = paneB,
                    isSplitMode = true,
                    isActivePane = activePane == 1,
                    darkTheme = darkTheme,
                    onActivate = { activePane = 1 },
                    onNotebookUpdated = { updated ->
                        splitNotebook = updated
                        onNotebookUpdated(updated)
                    },
                    onCloseSplitPane = {
                        splitNotebook = null
                        activePane = 0
                    },
                    onCanvasTouchStart = { if (showStyleTray) showStyleTray = false },
                onRequestTextDialog = { ex, onSave, onDel -> textDialogRequest = TextDialogRequest(ex, onSave, onDel) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f - splitRatio)
                )
            }
        }

        }

        // 2. WRIST GUARD RESIZE HANDLE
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

        // 3. UNIFIED TOP HUD BAR + INTEGRATED SESSION TABS STRIP
        AnimatedVisibility(
            visible = uiVisible,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 4.dp)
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
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = hudFg)
                        }

                        // Tapping title opens quick picker to open another notebook in a new Tab!
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { pickerMode = "TAB" }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = activeNb.title,
                                color = hudFg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (activeNb.isTemporary) {
                                Spacer(Modifier.width(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = activeChipBg,
                                    contentColor = activeChipFg
                                ) {
                                    Text(
                                        text = stringResource(R.string.temp_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = hudMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (activeController.zoomScale > 1.04f || activeController.zoomScale < 0.96f || zoomLocked) {
                            val pct = (activeController.zoomScale * 100).roundToInt()
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (zoomLocked) Color(0xFF14B8A6) else activeChipBg,
                                contentColor = if (zoomLocked) Color(0xFF042F2E) else activeChipFg,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .combinedClickable(
                                        onClick = {
                                            zoomLocked = false
                                            activeController.onResetZoom()
                                        },
                                        onLongClick = {
                                            zoomLocked = !zoomLocked
                                            val msg = if (zoomLocked) context.getString(R.string.zoom_locked_msg, pct)
                                            else context.getString(R.string.zoom_unlocked_msg)
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    if (zoomLocked) {
                                        Icon(
                                            Icons.Rounded.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = "$pct%",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (zoomLocked) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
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
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                            ) {
                                IconButton(
                                    enabled = activeController.pageIdx > 0,
                                    onClick = { activeController.onGoToPage(activeController.pageIdx - 1) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ChevronLeft,
                                        contentDescription = null,
                                        tint = if (activeController.pageIdx > 0) hudFg else hudMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "${activeController.pageIdx + 1}/${activeNb.pages.size}",
                                    color = hudFg,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 3.dp)
                                )
                                IconButton(
                                    enabled = activeController.pageIdx < activeNb.pages.lastIndex,
                                    onClick = { activeController.onGoToPage(activeController.pageIdx + 1) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = if (activeController.pageIdx < activeNb.pages.lastIndex) hudFg else hudMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        // Quick Split View toggle button
                        IconButton(
                            onClick = {
                                if (splitNotebook != null) {
                                    splitNotebook = null
                                    activePane = 0
                                } else {
                                    pickerMode = "SPLIT"
                                }
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerticalSplit,
                                contentDescription = null,
                                tint = if (splitNotebook != null) Color(0xFF14B8A6) else hudFg,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        IconButton(
                            enabled = activeController.canUndo,
                            onClick = { activeController.onUndo() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Undo,
                                contentDescription = null,
                                tint = if (activeController.canUndo) hudFg else hudMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            enabled = activeController.canRedo,
                            onClick = { activeController.onRedo() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Redo,
                                contentDescription = null,
                                tint = if (activeController.canRedo) hudFg else hudMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        Box {
                            IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = hudFg, modifier = Modifier.size(19.dp))
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.open_in_new_tab)) },
                                    leadingIcon = { Icon(Icons.Rounded.Tab, contentDescription = null) },
                                    onClick = { showMoreMenu = false; pickerMode = "TAB" }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (splitNotebook != null) R.string.close_split else R.string.split_view)) },
                                    leadingIcon = { Icon(Icons.Rounded.VerticalSplit, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        if (splitNotebook != null) {
                                            splitNotebook = null
                                            activePane = 0
                                        } else {
                                            pickerMode = "SPLIT"
                                        }
                                    }
                                )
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
                                if (activeNb.pdfFileName != null) {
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
                                    onClick = { showMoreMenu = false; onExportPdf(activeNb) }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.clear_page), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = { showMoreMenu = false; showClearDialog = true }
                                )
                            }
                        }

                        IconButton(onClick = { uiVisible = false; showStyleTray = false }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = null, tint = hudFg, modifier = Modifier.size(19.dp))
                        }
                    }

                    // Integrated Session Tab Strip inside the unified Top HUD Bar (visible only when 2+ notebooks are open)
                    if (showTabsBar) {
                        HorizontalDivider(color = hudBorder.copy(alpha = 0.65f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            openTabs.forEach { tabNb ->
                                val isSel = tabNb.id == primaryNotebook.id
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isSel) activeChipBg else hudChipBg,
                                    contentColor = if (isSel) activeChipFg else hudFg,
                                    modifier = Modifier
                                        .height(26.dp)
                                        .border(
                                            1.dp,
                                            if (isSel) Color(0xFF14B8A6) else Color.Transparent,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            onSelectTab(tabNb.id)
                                            activePane = 0
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.padding(horizontal = 9.dp)
                                    ) {
                                        Text(
                                            text = tabNb.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 126.dp)
                                        )
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = null,
                                            tint = if (isSel) activeChipFg else hudMuted,
                                            modifier = Modifier
                                                .size(13.dp)
                                                .clickable { onCloseTab(tabNb.id) }
                                        )
                                    }
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = hudChipBg,
                                contentColor = hudFg,
                                modifier = Modifier
                                    .size(26.dp)
                                    .border(1.dp, hudBorder.copy(alpha = 0.7f), CircleShape)
                                    .clickable { pickerMode = "TAB" }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }

                    // Integrated Horizontal Tools Row: Drawing tools on Start, Input modes (Draw/Palm) neatly pushed to End!
                    if (dockPosition == DockPosition.INTEGRATED) {
                        HorizontalDivider(color = hudBorder.copy(alpha = 0.65f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState())
                            ) {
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
                                    if (tool == ToolType.TEXT) showStyleTray = !showStyleTray else { tool = ToolType.TEXT; showStyleTray = false }
                                }
                                DockToolButton(tool == ToolType.LASSO, Icons.Rounded.Gesture, hudFg) {
                                    tool = ToolType.LASSO; showStyleTray = false
                                    Toast.makeText(context, context.getString(R.string.lasso_hint), Toast.LENGTH_SHORT).show()
                                }
                                DockToolButton(tool == ToolType.LASER, Icons.Rounded.Flare, hudFg) {
                                    if (tool == ToolType.LASER) showStyleTray = !showStyleTray else { tool = ToolType.LASER; showStyleTray = false }
                                }
                                CompactCircleAction(
                                    selected = tool == ToolType.ERASER,
                                    selectedBg = Color(0xFF14B8A6),
                                    onClick = {
                                        if (tool == ToolType.ERASER) showStyleTray = !showStyleTray else { tool = ToolType.ERASER; showStyleTray = false }
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_eraser),
                                        contentDescription = null,
                                        tint = if (tool == ToolType.ERASER) Color(0xFF042F2E) else hudFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                val indCol: Long? = when (tool) {
                                    ToolType.PEN, ToolType.SHAPE -> penColor
                                    ToolType.TEXT -> textColor
                                    ToolType.HIGHLIGHTER -> hlColor
                                    ToolType.LASER -> laserColor
                                    ToolType.ERASER, ToolType.LASSO -> null
                                }
                                if (indCol != null) {
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 3.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(indCol))
                                            .border(1.5.dp, hudFg.copy(alpha = 0.6f), CircleShape)
                                            .clickable { showStyleTray = !showStyleTray }
                                    )
                                }
                            }

                            VerticalDivider(
                                modifier = Modifier
                                    .padding(horizontal = 8.dp)
                                    .height(20.dp),
                                color = hudBorder
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CompactCircleAction(
                                    selected = oneFingerDraw,
                                    selectedBg = activeChipBg,
                                    onClick = {
                                        oneFingerDraw = !oneFingerDraw
                                        val msg = if (oneFingerDraw) context.getString(R.string.mode_draw_one_finger)
                                        else context.getString(R.string.mode_read_pan)
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (oneFingerDraw) Icons.Rounded.TouchApp else Icons.Rounded.PanTool,
                                        contentDescription = null,
                                        tint = if (oneFingerDraw) activeChipFg else hudMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                CompactCircleAction(
                                    selected = wristGuardEnabled,
                                    selectedBg = activeChipBg,
                                    onClick = { wristGuardEnabled = !wristGuardEnabled }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BackHand,
                                        contentDescription = null,
                                        tint = if (wristGuardEnabled) activeChipFg else hudMuted,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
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

        // 4. FLEXIBLE PRO TOOL DOCK
        val dockAlignment = when (dockPosition) {
            DockPosition.INTEGRATED -> Alignment.TopCenter
            DockPosition.RIGHT -> Alignment.CenterEnd
            DockPosition.LEFT -> Alignment.CenterStart
            DockPosition.TOP -> Alignment.TopCenter
            DockPosition.BOTTOM -> Alignment.BottomCenter
        }
        val topDockOffsetDp = if (showTabsBar) 96.dp else 58.dp
        val sideTopSafePad = if (showTabsBar) 94.dp else 56.dp
        val dockPaddingModifier = when (dockPosition) {
            DockPosition.INTEGRATED -> Modifier.statusBarsPadding().padding(top = if (showTabsBar) 142.dp else 108.dp)
            DockPosition.RIGHT -> Modifier.statusBarsPadding().navigationBarsPadding().padding(top = sideTopSafePad, bottom = 10.dp, end = 10.dp)
            DockPosition.LEFT -> Modifier.statusBarsPadding().navigationBarsPadding().padding(top = sideTopSafePad, bottom = 10.dp, start = 10.dp)
            DockPosition.TOP -> Modifier.statusBarsPadding().padding(top = topDockOffsetDp, start = 12.dp, end = 12.dp)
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
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .clickable { laserColor = c }
                                            ) {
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
                                                )
                                            }
                                        }
                                    }
                                }
                                ToolType.TEXT -> {
                                    val rows = PenColors.chunked(4)
                                    rows.forEach { rowColors ->
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceEvenly,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            rowColors.forEach { c ->
                                                val sel = textColor == c
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(CircleShape)
                                                        .clickable { textColor = c }
                                                ) {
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
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = stringResource(R.string.text_size_label, textSizeSp.roundToInt()),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = hudMuted
                                    )
                                    Slider(
                                        value = textSizeSp,
                                        onValueChange = { textSizeSp = it },
                                        valueRange = 16f..64f,
                                        modifier = Modifier.fillMaxWidth()
                                    )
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
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .clip(CircleShape)
                                                        .clickable {
                                                            if (tool == ToolType.HIGHLIGHTER) hlColor = c else penColor = c
                                                        }
                                                ) {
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
                                                    )
                                                }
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
                    if (tool == ToolType.TEXT) showStyleTray = !showStyleTray else { tool = ToolType.TEXT; showStyleTray = false }
                }
                DockToolButton(tool == ToolType.LASSO, Icons.Rounded.Gesture, hudFg) {
                    tool = ToolType.LASSO; showStyleTray = false
                    Toast.makeText(context, context.getString(R.string.lasso_hint), Toast.LENGTH_SHORT).show()
                }
                DockToolButton(tool == ToolType.LASER, Icons.Rounded.Flare, hudFg) {
                    if (tool == ToolType.LASER) showStyleTray = !showStyleTray else { tool = ToolType.LASER; showStyleTray = false }
                }
                CompactCircleAction(
                    selected = tool == ToolType.ERASER,
                    selectedBg = Color(0xFF14B8A6),
                    onClick = {
                        if (tool == ToolType.ERASER) showStyleTray = !showStyleTray else { tool = ToolType.ERASER; showStyleTray = false }
                    }
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_eraser),
                        contentDescription = null,
                        tint = if (tool == ToolType.ERASER) Color(0xFF042F2E) else hudFg,
                        modifier = Modifier.size(18.dp)
                    )
                }

                val indicatorColor: Long? = when (tool) {
                    ToolType.PEN, ToolType.SHAPE -> penColor
                    ToolType.TEXT -> textColor
                    ToolType.HIGHLIGHTER -> hlColor
                    ToolType.LASER -> laserColor
                    ToolType.ERASER, ToolType.LASSO -> null
                }
                if (indicatorColor != null) {
                    Box(
                        modifier = Modifier
                            .padding(3.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(indicatorColor))
                            .border(1.5.dp, hudFg.copy(alpha = 0.6f), CircleShape)
                            .clickable { showStyleTray = !showStyleTray }
                    )
                }

                // Restored clean divider separating drawing tools from input modes!
                if (isHorizontalDock) {
                    VerticalDivider(modifier = Modifier.padding(horizontal = 4.dp).height(20.dp), color = hudBorder)
                } else {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp).width(22.dp), color = hudBorder)
                }

                CompactCircleAction(
                    selected = oneFingerDraw,
                    selectedBg = activeChipBg,
                    onClick = {
                        oneFingerDraw = !oneFingerDraw
                        val msg = if (oneFingerDraw) context.getString(R.string.mode_draw_one_finger)
                        else context.getString(R.string.mode_read_pan)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(
                        imageVector = if (oneFingerDraw) Icons.Rounded.TouchApp else Icons.Rounded.PanTool,
                        contentDescription = null,
                        tint = if (oneFingerDraw) activeChipFg else hudMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                CompactCircleAction(
                    selected = wristGuardEnabled,
                    selectedBg = activeChipBg,
                    onClick = { wristGuardEnabled = !wristGuardEnabled }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BackHand,
                        contentDescription = null,
                        tint = if (wristGuardEnabled) activeChipFg else hudMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            if (dockPosition == DockPosition.INTEGRATED) {
                // Only show the Style Tray popover below the integrated top bar when requested!
                styleTrayContent()
            } else if (isHorizontalDock) {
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
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp, horizontal = 6.dp)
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
            visible = activeController.selectedCount > 0,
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
                                    .clickable { activeController.onRecolorSelected(c) }
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(onClick = { activeController.onScaleSelected(0.85f) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { activeController.onScaleSelected(1.18f) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { activeController.onDuplicateSelected() }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = hudFg, modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { activeController.onDeleteSelected() }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        FilledTonalButton(
                            onClick = { activeController.onClearSelection() },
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
            visible = showPageStrip && activeController.selectedCount == 0,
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
                        itemsIndexed(activeNb.pages) { idx, p ->
                            val isSel = idx == activeController.pageIdx
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) Color(0xFF14B8A6) else hudChipBg,
                                contentColor = if (isSel) Color(0xFF042F2E) else hudFg,
                                modifier = Modifier.clickable { activeController.onGoToPage(idx) }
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
                    IconButton(onClick = { showAddPageDialog = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = hudFg, modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            if (!activeController.onDeleteCurrentPage()) {
                                Toast.makeText(context, context.getString(R.string.min_one_page), Toast.LENGTH_SHORT).show()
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

    // Quick Notebook Picker Dialog (for Open in New Tab OR Split View!)
    pickerMode?.let { mode ->
        AlertDialog(
            onDismissRequest = { pickerMode = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(stringResource(if (mode == "SPLIT") R.string.split_view else R.string.open_in_new_tab))
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    val choices = (openTabs + allNotebooks).distinctBy { it.id }
                    choices.forEach { nb ->
                        FilledTonalButton(
                            onClick = {
                                if (mode == "SPLIT") {
                                    splitNotebook = nb
                                    activePane = 1
                                } else {
                                    onOpenNewTab(nb)
                                    activePane = 0
                                }
                                pickerMode = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = nb.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (nb.pdfFileName != null) "PDF" else "NOTE",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pickerMode = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showDockDialog) {
        val options = listOf(
            DockPosition.INTEGRATED to R.string.dock_integrated,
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

    textDialogRequest?.let { req ->
        var noteText by remember(req) { mutableStateOf(req.existing?.text ?: "") }
        var dlgColor by remember(req) { mutableLongStateOf(req.existing?.colorArgb ?: textColor) }
        var dlgSize by remember(req) { mutableFloatStateOf(req.existing?.sizeSp ?: textSizeSp) }
        AlertDialog(
            onDismissRequest = { textDialogRequest = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(if (req.existing != null) R.string.edit_text_title else R.string.add_text_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        placeholder = { Text(stringResource(R.string.text_note_hint)) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    // Color picker inside Add/Edit Text dialog
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        PenColors.take(7).forEach { c ->
                            val sel = dlgColor == c
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .clickable { dlgColor = c }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (sel) 26.dp else 22.dp)
                                        .clip(CircleShape)
                                        .background(Color(c))
                                        .border(
                                            width = if (sel) 2.5.dp else 1.dp,
                                            color = if (sel) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }
                    // Font size slider inside Add/Edit Text dialog
                    Column {
                        Text(
                            text = stringResource(R.string.text_size_label, dlgSize.roundToInt()),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = dlgSize,
                            onValueChange = { dlgSize = it },
                            valueRange = 16f..64f,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (noteText.isNotBlank()) {
                        textColor = dlgColor
                        textSizeSp = dlgSize
                        req.onSave(noteText, dlgColor, dlgSize)
                    }
                    textDialogRequest = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (req.onDelete != null) {
                        TextButton(onClick = {
                            req.onDelete.invoke()
                            textDialogRequest = null
                        }) {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { textDialogRequest = null }) { Text(stringResource(R.string.cancel)) }
                }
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
                        activeController.onClearPage()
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
                                activeController.onAddPage(tpl)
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
private fun CompactCircleAction(
    selected: Boolean,
    selectedBg: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (selected) selectedBg else Color.Transparent)
            .clickable(onClick = onClick)
    ) {
        content()
    }
}

@Composable
private fun DockToolButton(
    selected: Boolean,
    icon: ImageVector,
    defaultTint: Color,
    onClick: () -> Unit
) {
    CompactCircleAction(
        selected = selected,
        selectedBg = Color(0xFF14B8A6),
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) Color(0xFF042F2E) else defaultTint,
            modifier = Modifier.size(18.dp)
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
