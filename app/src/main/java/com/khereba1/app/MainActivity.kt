package com.khereba1.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repo = NotebookRepository(applicationContext)
        val initialPdfUri = if (intent?.action == Intent.ACTION_VIEW) intent.data else null
        val savedLang = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", "system") ?: "system"
        val savedDark = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("dark_theme", true)

        setContent {
            var darkTheme by remember { mutableStateOf(savedDark) }
            var currentLang by remember { mutableStateOf(savedLang) }
            var library by remember { mutableStateOf(LibraryIndex()) }
            var activeNotebook by remember { mutableStateOf<Notebook?>(null) }
            var pendingExportNotebook by remember { mutableStateOf<Notebook?>(null) }
            var pendingImportFolderId by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()

            // Sync status bar & navigation bar icon contrast with Light/Dark theme + Editor immersive mode
            LaunchedEffect(darkTheme, activeNotebook) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
                if (activeNotebook != null) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            // System Back button inside Editor returns to Library instead of closing the app
            BackHandler(enabled = activeNotebook != null) {
                activeNotebook = null
                scope.launch { library = repo.loadLibrary() }
            }

            LaunchedEffect(Unit) {
                library = repo.loadLibrary()
                if (initialPdfUri != null) {
                    val imported = repo.importPdf(initialPdfUri, 0xFF0F766EL, null)
                    if (imported != null) {
                        library = repo.loadLibrary()
                        activeNotebook = imported
                    }
                }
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
                            activeNotebook = nb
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
                val openNb = activeNotebook
                if (openNb == null) {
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
                        onOpenNotebook = { activeNotebook = it },
                        onCreateNotebook = { title, tpl, color, fId ->
                            scope.launch {
                                val nb = repo.createNotebook(title, tpl, color, fId)
                                library = repo.loadLibrary()
                                activeNotebook = nb
                            }
                        },
                        onImportPdf = { fId ->
                            pendingImportFolderId = fId
                            importPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        onRenameNotebook = { nb, newTitle ->
                            scope.launch {
                                repo.updateNotebook(nb.copy(title = newTitle))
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
                                list.forEach { nb -> repo.deleteNotebook(nb) }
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
                        initialNotebook = openNb,
                        repo = repo,
                        darkTheme = darkTheme,
                        onBack = {
                            activeNotebook = null
                            scope.launch { library = repo.loadLibrary() }
                        },
                        onExportPdf = { nb ->
                            pendingExportNotebook = nb
                            exportPdfLauncher.launch("${nb.title}.pdf")
                        }
                    )
                }
            }
        }
    }
}
