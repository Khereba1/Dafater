# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater (v1.1) is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
Features:
- Razor-sharp PDF zoom via viewport-clipped `PdfRenderer` Matrix Tile Rendering (`renderSharpTile`) + pure vector ink rendering (never blurs at up to 6x zoom).
- Full tablet toolset: Pen, Highlighter, Geometric Shapes (Line, Arrow, Rect, Oval), Text Notes, Lasso Selection (select, drag-move, delete), Laser Pointer, Smart Eraser (All strokes / Highlighter-only), Continuous Stroke Width Slider, 8 Pen + 5 Highlighter colors, and PDF Dark Mode.
- Jnotes-style 1-finger draw / 2-finger pan-zoom-flip toggle + Read Mode + draggable Wrist Guard palm-rest shield + automatic Active Stylus (`TOOL_TYPE_STYLUS`) support.
- Minimal Dark Premium Material 3 Library with book-proportioned covers, Folders, Type Filters (All / Notebooks / PDFs), Rename/Move/Delete, and native PDF export (`PdfDocument`).

Android app, Kotlin + Jetpack Compose Material 3. Source package `com.khereba1.app`, applicationId `com.khereba1.dafater`.
minSdk 29, targetSdk 34, compileSdk 35. UI languages: Arabic + English (in-app switcher + RTL). Developer: Khereba1. No INTERNET permission.

## How it is built (IMPORTANT)
Built on GitHub Actions (`.github/workflows/build.yml`) with Gradle 8.10.2 (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.10.01).
`settings.gradle.kts` includes Google's Maven Central mirror before `mavenCentral()` to prevent 429 rate-limit failures on GitHub runners.
- Avoid Kotlin JVM signature clashes (`var x` with `private set` + `fun setX`).
- Every `R.string.*` must exist in BOTH `values/strings.xml` and `values-ar/strings.xml`.

## Files (`app/src/main/java/com/khereba1/app`)
- `App.kt` — `AppLog` crash/error logger + `LocaleHelper`.
- `MainActivity.kt` — Edge-to-edge host, immersive fullscreen editor, SAF PDF import/export, `ACTION_VIEW` PDF intent.
- `data/Models.kt` — `Notebook`, `Folder`, `PageMeta`, `Stroke`, `TextAnnotation`, `ShapeKind`, `ToolType`, `PaperTemplate`.
- `data/NotebookRepository.kt` — Atomic JSON index (`library.json`), folders, PDF copy, per-page strokes+texts (`strokes/<pageId>.json`).
- `engine/PaperTemplateRenderer.kt` — Vector templates, strokes, shapes (line/arrow/rect/oval), and text annotations.
- `engine/PdfPageEngine.kt` — Thread-safe `PdfRenderer` with `renderFullPage` and viewport-clipped `renderSharpTile` (Matrix zoom).
- `engine/PdfExporter.kt` — Native `PdfDocument` exporter merging PDF/template pages, vector strokes, shapes, and text notes.
- `ui/theme/Theme.kt` — Minimal Dark Premium / Light Material 3 theme.
- `ui/library/LibraryScreen.kt` — Book-cover tablet library grid, folders, filters, search, rename/move/delete, Settings (Language + AppLog).
- `ui/editor/NoteCanvasView.kt` — Native `View` with sharp PDF tile overlay, pure vector ink, shapes, lasso, laser, text tap, PDF dark mode, Jnotes touch mode & stylus support.
- `ui/editor/EditorScreen.kt` — Minimal collapsible top HUD + draggable vertical Pro Tool Dock + style popover + Wrist Guard + Lasso action bar + page strip.

## REQUIRED answer format (the owner has only a phone/tablet + Termux)
1. Briefly say what you changed and why (Egyptian Arabic + English tech terms).
2. Deliver ONE zip (`fixN.zip`) containing ONLY the changed/new files, complete, with paths relative to project root.
3. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, and include that file.
4. Give the install command ready to copy:
   `cd ~/dafater && unzip -o "$(ls -t ~/storage/downloads/fixN*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
   (GitHub repo: Khereba1/Dafater, APK: github.com/Khereba1/Dafater/releases/tag/latest)
5. Say honestly that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends lines containing `e: ` from the Actions log; fix only those.
