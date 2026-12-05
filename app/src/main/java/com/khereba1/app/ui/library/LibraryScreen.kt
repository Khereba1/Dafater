package com.khereba1.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.khereba1.app.AppLog
import com.khereba1.app.R
import com.khereba1.app.data.Notebook
import com.khereba1.app.data.PaperTemplate

private val CoverPalette = listOf(
    0xFF0F766E, 0xFF1E3A5F, 0xFF4C1D95, 0xFF7C2D12, 0xFF334155, 0xFF065F46
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    notebooks: List<Notebook>,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSelectLanguage: (String) -> Unit,
    onOpenNotebook: (Notebook) -> Unit,
    onCreateNotebook: (title: String, template: PaperTemplate, coverColor: Long) -> Unit,
    onImportPdf: () -> Unit,
    onDeleteNotebook: (Notebook) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showNewDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Notebook?>(null) }

    val filtered = remember(notebooks, searchQuery) {
        if (searchQuery.isBlank()) notebooks
        else notebooks.filter { it.title.contains(searchQuery, ignoreCase = true) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.library_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                actions = {
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = null
                        )
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Rounded.Settings, contentDescription = null)
                    }
                    FilledTonalButton(
                        onClick = onImportPdf,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.import_pdf))
                    }
                    Button(
                        onClick = { showNewDialog = true },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.new_notebook))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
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
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.empty_library),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 180.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { nb ->
                        NotebookCard(
                            notebook = nb,
                            onClick = { onOpenNotebook(nb) },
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
                onCreateNotebook(title, tpl, color)
            }
        )
    }

    if (showSettingsDialog) {
        SettingsDialog(
            onDismiss = { showSettingsDialog = false },
            onSelectLanguage = {
                showSettingsDialog = false
                onSelectLanguage(it)
            }
        )
    }

    pendingDelete?.let { nb ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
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

@Composable
private fun SettingsDialog(
    onDismiss: () -> Unit,
    onSelectLanguage: (String) -> Unit
) {
    var showLog by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf(AppLog.read()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(stringResource(R.string.language_label), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onSelectLanguage("system") }) {
                        Text(stringResource(R.string.lang_system))
                    }
                    OutlinedButton(onClick = { onSelectLanguage("ar") }) {
                        Text(stringResource(R.string.lang_arabic))
                    }
                    OutlinedButton(onClick = { onSelectLanguage("en") }) {
                        Text(stringResource(R.string.lang_english))
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
private fun NotebookCard(
    notebook: Notebook,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .background(Color(notebook.coverColorArgb))
                    .padding(12.dp)
            ) {
                if (notebook.pdfFileName != null) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Text(
                            text = "PDF",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = notebook.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.pages_count, notebook.pages.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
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
