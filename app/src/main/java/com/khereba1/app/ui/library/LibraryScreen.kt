package com.khereba1.app.ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import com.khereba1.app.AppLog
import com.khereba1.app.PREFS
import com.khereba1.app.R
import com.khereba1.app.data.Folder
import com.khereba1.app.data.Notebook
import com.khereba1.app.data.PaperTemplate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CoverPalette = listOf(
    0xFF0F766EL, 0xFF1E3A5FL, 0xFF4C1D95L, 0xFF7C2D12L, 0xFF334155L, 0xFF065F46L, 0xFF831843L
)

private enum class LibraryFilter { ALL, NOTES, PDFS }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    folders: List<Folder>,
    notebooks: List<Notebook>,
    darkTheme: Boolean,
    currentLang: String,
    onToggleTheme: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onLoadPdfCover: suspend (Notebook) -> Bitmap?,
    onOpenNotebook: (Notebook) -> Unit,
    onCreateNotebook: (title: String, template: PaperTemplate, coverColor: Long, folderId: String?) -> Unit,
    onImportPdf: (folderId: String?) -> Unit,
    onRenameNotebook: (Notebook, String) -> Unit,
    onMoveNotebook: (Notebook, String?) -> Unit,
    onDeleteNotebook: (Notebook) -> Unit,
    onBatchMoveNotebooks: (List<Notebook>, String?) -> Unit,
    onBatchDeleteNotebooks: (List<Notebook>) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }

    var showNewDialog by remember { mutableStateOf(false) }
    var showFolderDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Notebook?>(null) }
    var pendingRename by remember { mutableStateOf<Notebook?>(null) }
    var pendingMove by remember { mutableStateOf<Notebook?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchMove by remember { mutableStateOf(false) }
    var showBatchDelete by remember { mutableStateOf(false) }
    val inSelectionMode = selectedIds.isNotEmpty()

    BackHandler(enabled = inSelectionMode) {
        selectedIds = emptySet()
    }

    val filtered = remember(notebooks, searchQuery, filter, selectedFolderId) {
        notebooks.filter { nb ->
            val matchQuery = searchQuery.isBlank() || nb.title.contains(searchQuery, ignoreCase = true)
            val matchFolder = selectedFolderId == null || nb.folderId == selectedFolderId
            val matchType = when (filter) {
                LibraryFilter.ALL -> true
                LibraryFilter.NOTES -> nb.pdfFileName == null
                LibraryFilter.PDFS -> nb.pdfFileName != null
            }
            matchQuery && matchFolder && matchType
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    },
                    title = {
                        Text(
                            text = stringResource(R.string.selected_count, selectedIds.size),
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = {
                            selectedIds = if (selectedIds.size == filtered.size) emptySet()
                            else filtered.map { it.id }.toSet()
                        }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = null)
                        }
                        IconButton(onClick = { showBatchMove = true }) {
                            Icon(Icons.Rounded.DriveFileMove, contentDescription = null)
                        }
                        IconButton(onClick = { showBatchDelete = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.library_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.library_subtitle),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { showFolderDialog = true }) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                        }
                        IconButton(onClick = onToggleTheme) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = null
                            )
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Rounded.Settings, contentDescription = null)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        floatingActionButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExtendedFloatingActionButton(
                    onClick = { onImportPdf(selectedFolderId) },
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    icon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null) },
                    text = { Text(stringResource(R.string.import_pdf)) }
                )
                ExtendedFloatingActionButton(
                    onClick = { showNewDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.new_notebook)) }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(6.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = filter == LibraryFilter.ALL && selectedFolderId == null,
                        onClick = { filter = LibraryFilter.ALL; selectedFolderId = null },
                        label = { Text(stringResource(R.string.all_items)) }
                    )
                }
                item {
                    FilterChip(
                        selected = filter == LibraryFilter.NOTES,
                        onClick = { filter = LibraryFilter.NOTES },
                        leadingIcon = { Icon(Icons.Rounded.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.filter_notes)) }
                    )
                }
                item {
                    FilterChip(
                        selected = filter == LibraryFilter.PDFS,
                        onClick = { filter = LibraryFilter.PDFS },
                        leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(stringResource(R.string.filter_pdfs)) }
                    )
                }
                items(folders, key = { it.id }) { folder ->
                    InputChip(
                        selected = selectedFolderId == folder.id,
                        onClick = {
                            selectedFolderId = if (selectedFolderId == folder.id) null else folder.id
                        },
                        leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(folder.name) },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable {
                                        if (selectedFolderId == folder.id) selectedFolderId = null
                                        onDeleteFolder(folder.id)
                                    }
                            )
                        }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AutoStories,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(56.dp)
                        )
                        Text(
                            text = stringResource(R.string.empty_library),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { nb ->
                        val isSel = nb.id in selectedIds
                        NotebookBookCard(
                            notebook = nb,
                            selected = isSel,
                            inSelectionMode = inSelectionMode,
                            onLoadPdfCover = onLoadPdfCover,
                            onClick = {
                                if (inSelectionMode) {
                                    selectedIds = if (isSel) selectedIds - nb.id else selectedIds + nb.id
                                } else {
                                    onOpenNotebook(nb)
                                }
                            },
                            onLongClick = {
                                selectedIds = if (isSel) selectedIds - nb.id else selectedIds + nb.id
                            },
                            onRename = { pendingRename = nb },
                            onMove = { pendingMove = nb },
                            onDelete = { pendingDelete = nb }
                        )
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        NewNotebookDialog(
            onDismiss = { showNewDialog = false },
            onConfirm = { title, tpl, color ->
                showNewDialog = false
                onCreateNotebook(title, tpl, color, selectedFolderId)
            }
        )
    }

    if (showFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.new_folder)) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    placeholder = { Text(stringResource(R.string.folder_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (folderName.isNotBlank()) onCreateFolder(folderName)
                    showFolderDialog = false
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = {
                TextButton(onClick = { showFolderDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            currentLang = currentLang,
            onDismiss = { showSettingsDialog = false },
            onSelectLanguage = {
                showSettingsDialog = false
                onSelectLanguage(it)
            }
        )
    }

    pendingRename?.let { nb ->
        var newTitle by remember(nb.id) { mutableStateOf(nb.title) }
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newTitle.isNotBlank()) onRenameNotebook(nb, newTitle.trim())
                    pendingRename = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRename = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    pendingMove?.let { nb ->
        AlertDialog(
            onDismissRequest = { pendingMove = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.move_to_folder)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onMoveNotebook(nb, null); pendingMove = null },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.no_folder)) }
                    folders.forEach { f ->
                        FilledTonalButton(
                            onClick = { onMoveNotebook(nb, f.id); pendingMove = null },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(f.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingMove = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showBatchMove) {
        val chosen = notebooks.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { showBatchMove = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.move_to_folder)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            onBatchMoveNotebooks(chosen, null)
                            selectedIds = emptySet()
                            showBatchMove = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.no_folder)) }
                    folders.forEach { f ->
                        FilledTonalButton(
                            onClick = {
                                onBatchMoveNotebooks(chosen, f.id)
                                selectedIds = emptySet()
                                showBatchMove = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(f.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBatchMove = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showBatchDelete) {
        val chosen = notebooks.filter { it.id in selectedIds }
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.delete)) },
            text = { Text(stringResource(R.string.delete_selected_q, chosen.size)) },
            confirmButton = {
                TextButton(onClick = {
                    onBatchDeleteNotebooks(chosen)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDelete = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    pendingDelete?.let { nb ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(nb.title) },
            text = { Text(stringResource(R.string.delete_notebook_q)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteNotebook(nb)
                        pendingDelete = null
                    }
                ) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotebookBookCard(
    notebook: Notebook,
    selected: Boolean,
    inSelectionMode: Boolean,
    onLoadPdfCover: suspend (Notebook) -> Bitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val dateStr = remember(notebook.updatedAt) {
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(notebook.updatedAt))
    }
    val pdfCover by produceState<ImageBitmap?>(initialValue = null, key1 = notebook.id, key2 = notebook.pdfFileName) {
        if (notebook.pdfFileName != null) {
            value = onLoadPdfCover(notebook)?.asImageBitmap()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.76f)
                .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 16.dp, bottomEnd = 16.dp))
                .background(Color(notebook.coverColorArgb))
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 16.dp, bottomEnd = 16.dp)
                )
        ) {
            val coverBmp = pdfCover
            if (coverBmp != null) {
                Image(
                    bitmap = coverBmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Clean bottom gradient scrim so white title stays crisp on any white PDF cover
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.46f)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))
                            )
                        )
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(8.dp)
                        .background(Color.Black.copy(alpha = 0.24f))
                        .align(Alignment.CenterStart)
                )
            }

            Surface(
                color = Color.Black.copy(alpha = 0.34f),
                contentColor = Color.White,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 14.dp, top = 8.dp)
            ) {
                Text(
                    text = if (notebook.pdfFileName != null) "PDF" else "NOTE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                if (inSelectionMode) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f))
                            .border(1.5.dp, Color.White, CircleShape)
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = if (coverBmp != null) 0.42f else 0.18f))
                            .clickable { menuExpanded = true }
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = { menuExpanded = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.move_to_folder)) },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileMove, contentDescription = null) },
                        onClick = { menuExpanded = false; onMove() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, end = 10.dp, bottom = 10.dp)
            ) {
                Text(
                    text = notebook.title,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.pages_count, notebook.pages.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = dateStr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    currentLang: String,
    onDismiss: () -> Unit,
    onSelectLanguage: (String) -> Unit
) {
    var showLog by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf(AppLog.read()) }
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var rtlFlip by remember { mutableStateOf(prefs.getBoolean("rtl_page_flip", false)) }

    val langs = listOf(
        "system" to R.string.lang_system,
        "ar" to R.string.lang_arabic,
        "en" to R.string.lang_english
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.settings_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.language_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Equal-width single-line language selector pills (never wraps!)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    langs.forEach { (code, res) ->
                        val selected = currentLang == code
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { onSelectLanguage(code) }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Text(
                                    text = stringResource(res),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.swipe_direction),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(false to R.string.swipe_ltr, true to R.string.swipe_rtl).forEach { (isRtl, res) ->
                        val selected = rtlFlip == isRtl
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    rtlFlip = isRtl
                                    prefs.edit().putBoolean("rtl_page_flip", isRtl).apply()
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Text(
                                    text = stringResource(res),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(onClick = {
                        logText = AppLog.read()
                        showLog = !showLog
                    }) {
                        Text(stringResource(R.string.error_log))
                    }
                    if (showLog && logText.isNotEmpty()) {
                        TextButton(onClick = {
                            AppLog.clear()
                            logText = ""
                        }) {
                            Text(stringResource(R.string.clear_log))
                        }
                    }
                }

                if (showLog) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = logText.ifEmpty { stringResource(R.string.log_empty) },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.developer_label) + ": " + stringResource(R.string.developer_name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        }
    )
}

@Composable
private fun NewNotebookDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, PaperTemplate, Long) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var selectedTpl by remember { mutableStateOf(PaperTemplate.RULED) }
    var selectedColor by remember { mutableStateOf(CoverPalette.first()) }

    val templates = listOf(
        PaperTemplate.RULED to R.string.tpl_ruled,
        PaperTemplate.BLANK to R.string.tpl_blank,
        PaperTemplate.GRID to R.string.tpl_grid,
        PaperTemplate.DOTTED to R.string.tpl_dotted,
        PaperTemplate.CORNELL to R.string.tpl_cornell
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.new_notebook)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = { Text(stringResource(R.string.notebook_title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(stringResource(R.string.choose_template), style = MaterialTheme.typography.labelLarge)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    templates.take(3).forEach { (tpl, res) ->
                        FilterChip(
                            selected = selectedTpl == tpl,
                            onClick = { selectedTpl = tpl },
                            label = { Text(stringResource(res)) }
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    templates.drop(3).forEach { (tpl, res) ->
                        FilterChip(
                            selected = selectedTpl == tpl,
                            onClick = { selectedTpl = tpl },
                            label = { Text(stringResource(res)) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CoverPalette.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .clickable { selectedColor = c },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedColor == c) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(title, selectedTpl, selectedColor) }) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
