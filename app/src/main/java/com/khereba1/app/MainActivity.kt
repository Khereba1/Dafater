package com.khereba1.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.khereba1.app.data.LibraryIndex
import com.khereba1.app.data.Notebook
import com.khereba1.app.data.NotebookRepository
import com.khereba1.app.engine.PdfExporter
import com.khereba1.app.ui.editor.EditorScreen
import com.khereba1.app.ui.library.LibraryScreen
import com.khereba1.app.ui.theme.DafaterTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var externalPdfUriState = mutableStateOf<Uri?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            externalPdfUriState.value = intent.data
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repo = NotebookRepository(applicationContext)
        if (intent?.action == Intent.ACTION_VIEW && intent.data != null) {
            externalPdfUriState.value = intent.data
        }
        val savedLang = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", "system") ?: "system"
        val savedDark = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("dark_theme", true)

        setContent {
            var darkTheme by remember { mutableStateOf(savedDark) }
            var currentLang by remember { mutableStateOf(savedLang) }
            var library by remember { mutableStateOf(LibraryIndex()) }

            // Session-only open tabs (forgotten cleanly when the app is closed!)
            var openTabs by remember { mutableStateOf<List<Notebook>>(emptyList()) }
            var activeTabId by remember { mutableStateOf<String?>(null) }
            var inEditor by remember { mutableStateOf(false) }

            var pendingExportNotebook by remember { mutableStateOf<Notebook?>(null) }
            var pendingImportFolderId by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()

            fun openNotebookInSession(nb: Notebook) {
                val updatedTabs = if (openTabs.any { it.id == nb.id }) {
                    openTabs.map { if (it.id == nb.id) nb else it }
                } else {
                    (openTabs + nb).takeLast(6)
                }
                openTabs = updatedTabs
                activeTabId = nb.id
                inEditor = true
            }

            LaunchedEffect(darkTheme, inEditor) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
                if (inEditor) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            BackHandler(enabled = inEditor) {
                inEditor = false
                scope.launch { library = repo.loadLibrary() }
            }

            LaunchedEffect(Unit) {
                library = repo.loadLibrary()
            }

            val importPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                val fId = pendingImportFolderId
                pendingImportFolderId = null
                if (uri != null) {
                    scope.launch {
                        val nb = repo.importPdf(uri, 0xFF0F766EL, fId)
                        if (nb != null) {
                            library = repo.loadLibrary()
                            openNotebookInSession(nb)
                        } else {
                            Toast.makeText(this@MainActivity, getString(R.string.import_failed), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            val exportPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { uri ->
                val nb = pendingExportNotebook
                pendingExportNotebook = null
                if (uri != null && nb != null) {
                    scope.launch {
                        val ok = PdfExporter.exportNotebookToUri(this@MainActivity, repo, nb, uri)
                        Toast.makeText(
                            this@MainActivity,
                            getString(if (ok) R.string.export_success else R.string.export_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }

            DafaterTheme(darkTheme = darkTheme) {
                val currentActiveId = activeTabId
                if (!inEditor || openTabs.isEmpty() || currentActiveId == null) {
                    LibraryScreen(
                        folders = library.folders,
                        notebooks = library.notebooks,
                        darkTheme = darkTheme,
                        currentLang = currentLang,
                        onToggleTheme = {
                            darkTheme = !darkTheme
                            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("dark_theme", darkTheme).apply()
                        },
                        onSelectLanguage = { lang ->
                            currentLang = lang
                            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lang", lang).apply()
                            recreate()
                        },
                        onLoadPdfCover = { repo.loadOrCreatePdfCover(it) },
                        onOpenNotebook = { openNotebookInSession(it) },
                        onCreateNotebook = { title, tpl, color, fId ->
                            scope.launch {
                                val nb = repo.createNotebook(title, tpl, color, fId)
                                library = repo.loadLibrary()
                                openNotebookInSession(nb)
                            }
                        },
                        onImportPdf = { fId ->
                            pendingImportFolderId = fId
                            importPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        onRenameNotebook = { nb, newTitle ->
                            scope.launch {
                                val renamed = nb.copy(title = newTitle)
                                repo.updateNotebook(renamed)
                                openTabs = openTabs.map { if (it.id == renamed.id) renamed else it }
                                library = repo.loadLibrary()
                            }
                        },
                        onMoveNotebook = { nb, folderId ->
                            scope.launch {
                                repo.updateNotebook(nb.copy(folderId = folderId))
                                library = repo.loadLibrary()
                            }
                        },
                        onDeleteNotebook = { nb ->
                            scope.launch {
                                repo.deleteNotebook(nb)
                                openTabs = openTabs.filterNot { it.id == nb.id }
                                library = repo.loadLibrary()
                            }
                        },
                        onBatchMoveNotebooks = { list, folderId ->
                            scope.launch {
                                list.forEach { nb -> repo.updateNotebook(nb.copy(folderId = folderId)) }
                                library = repo.loadLibrary()
                            }
                        },
                        onBatchDeleteNotebooks = { list ->
                            scope.launch {
                                val delIds = list.map { it.id }.toSet()
                                list.forEach { nb -> repo.deleteNotebook(nb) }
                                openTabs = openTabs.filterNot { it.id in delIds }
                                library = repo.loadLibrary()
                            }
                        },
                        onCreateFolder = { name ->
                            scope.launch {
                                repo.createFolder(name)
                                library = repo.loadLibrary()
                            }
                        },
                        onDeleteFolder = { fId ->
                            scope.launch {
                                repo.deleteFolder(fId)
                                library = repo.loadLibrary()
                            }
                        }
                    )
                } else {
                    EditorScreen(
                        openTabs = openTabs,
                        activeTabId = currentActiveId,
                        allNotebooks = library.notebooks,
                        repo = repo,
                        darkTheme = darkTheme,
                        onSelectTab = { id -> activeTabId = id },
                        onOpenNewTab = { nb -> openNotebookInSession(nb) },
                        onCloseTab = { id ->
                            val closed = openTabs.firstOrNull { it.id == id }
                            val remaining = openTabs.filterNot { it.id == id }
                            openTabs = remaining
                            if (closed != null && closed.isTemporary) {
                                scope.launch { repo.cleanupTempNotebook(closed) }
                            }
                            if (remaining.isEmpty()) {
                                activeTabId = null
                                inEditor = false
                            } else if (activeTabId == id) {
                                activeTabId = remaining.last().id
                            }
                        },
                        onNotebookUpdated = { updated ->
                            openTabs = openTabs.map { if (it.id == updated.id) updated else it }
                        },
                        onBack = {
                            inEditor = false
                            scope.launch { library = repo.loadLibrary() }
                        },
                        onExportPdf = { nb ->
                            pendingExportNotebook = nb
                            exportPdfLauncher.launch("${nb.title}.pdf")
                        }
                    )
                }

                // External PDF Choice Dialog ("View Only (Temporary)" vs "Add to My Notebooks")
                val extUri = externalPdfUriState.value
                if (extUri != null) {
                    val fileName = remember(extUri) { repo.queryDisplayName(extUri) }
                    AlertDialog(
                        onDismissRequest = { externalPdfUriState.value = null },
                        containerColor = MaterialTheme.colorScheme.surface,
                        title = { Text(stringResource(R.string.external_pdf_title)) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(stringResource(R.string.external_pdf_msg, fileName))
                                Button(
                                    onClick = {
                                        externalPdfUriState.value = null
                                        scope.launch {
                                            val nb = repo.createTempPdfNotebook(extUri)
                                            if (nb != null) openNotebookInSession(nb)
                                            else Toast.makeText(this@MainActivity, getString(R.string.import_failed), Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.open_temp_only))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        externalPdfUriState.value = null
                                        scope.launch {
                                            val nb = repo.importPdf(extUri, 0xFF0F766EL, null)
                                            if (nb != null) {
                                                library = repo.loadLibrary()
                                                openNotebookInSession(nb)
                                            } else {
                                                Toast.makeText(this@MainActivity, getString(R.string.import_failed), Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.add_to_library))
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = {
                            TextButton(onClick = { externalPdfUriState.value = null }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    )
                }
            }
        }
    }
}
