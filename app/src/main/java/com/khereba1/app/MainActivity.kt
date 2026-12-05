package com.khereba1.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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

        setContent {
            var darkTheme by remember { mutableStateOf(true) }
            var notebooks by remember { mutableStateOf<List<Notebook>>(emptyList()) }
            var activeNotebook by remember { mutableStateOf<Notebook?>(null) }
            var pendingExportNotebook by remember { mutableStateOf<Notebook?>(null) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(activeNotebook) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (activeNotebook != null) {
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            LaunchedEffect(Unit) {
                notebooks = repo.loadNotebooks()
                if (initialPdfUri != null) {
                    val imported = repo.importPdf(initialPdfUri, 0xFF0F766E)
                    if (imported != null) {
                        notebooks = repo.loadNotebooks()
                        activeNotebook = imported
                    }
                }
            }

            val importPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    scope.launch {
                        val nb = repo.importPdf(uri, 0xFF0F766E)
                        if (nb != null) {
                            notebooks = repo.loadNotebooks()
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
                        notebooks = notebooks,
                        darkTheme = darkTheme,
                        onToggleTheme = { darkTheme = !darkTheme },
                        onSelectLanguage = { lang ->
                            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lang", lang).apply()
                            recreate()
                        },
                        onOpenNotebook = { activeNotebook = it },
                        onCreateNotebook = { title, tpl, color ->
                            scope.launch {
                                val nb = repo.createNotebook(title, tpl, color)
                                notebooks = repo.loadNotebooks()
                                activeNotebook = nb
                            }
                        },
                        onImportPdf = {
                            importPdfLauncher.launch(arrayOf("application/pdf"))
                        },
                        onDeleteNotebook = { nb ->
                            scope.launch {
                                repo.deleteNotebook(nb)
                                notebooks = repo.loadNotebooks()
                            }
                        }
                    )
                } else {
                    EditorScreen(
                        initialNotebook = openNb,
                        repo = repo,
                        onBack = {
                            activeNotebook = null
                            scope.launch { notebooks = repo.loadNotebooks() }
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
