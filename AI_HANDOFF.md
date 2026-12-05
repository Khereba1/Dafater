# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater (v1.2) is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
Key features:
- Razor-sharp PDF zoom via viewport-clipped `PdfRenderer` Matrix Tile Rendering (`renderSharpTile`) + pure vector ink.
- Layered rendering: Highlighters ALWAYS draw underneath Pen, Shapes, and Text with `BlendMode.MULTIPLY` so black PDF text and dark ink stay 100% crisp.
- Full Pro Toolset: Pen, Highlighter, Shapes (Line/Arrow/Rect/Oval), Text Notes, Lasso (move, drag corner resize handle, quick scale -/+, recolor, duplicate, delete), Laser Pointer, Smart Eraser (All / Highlighter-only), Continuous Width Slider, PDF Dark Mode.
- True multi-touch Wrist Guard handled natively inside `NoteCanvasView` (`ignoredPalmIds`) so resting your palm on the guard never blocks stylus/finger drawing above it.
- Jnotes-style 1-finger draw / 2-finger pan-zoom-flip toggle + Read Mode + automatic Active Stylus (`TOOL_TYPE_STYLUS`) support.
- Minimal Dark Premium Material 3 Library with book covers, Folders, Type Filters, Rename/Move/Delete, and native PDF export (`PdfDocument`).

Android app, Kotlin + Jetpack Compose Material 3. Source package `com.khereba1.app`, applicationId `com.khereba1.dafater`.
minSdk 29, targetSdk 34, compileSdk 35. UI languages: Arabic + English (in-app switcher + RTL). Developer: Khereba1. No INTERNET permission.

## How it is built (IMPORTANT)
Built on GitHub Actions (`.github/workflows/build.yml`) with Gradle 8.10.2 (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.10.01).
`settings.gradle.kts` includes Google's Maven Central mirror before `mavenCentral()` to prevent 429 rate-limit failures.
- Avoid Kotlin JVM signature clashes (`var x` with `private set` + `fun setX`).
- Every `R.string.*` must exist in BOTH `values/strings.xml` and `values-ar/strings.xml`.

## Files (`app/src/main/java/com/khereba1/app`)
- `App.kt` — `AppLog` crash/error logger + `LocaleHelper`.
- `MainActivity.kt` — Edge-to-edge host, immersive fullscreen editor, SAF PDF import/export, `ACTION_VIEW` PDF intent.
- `data/Models.kt` — `Notebook`, `Folder`, `PageMeta`, `Stroke`, `TextAnnotation`, `ShapeKind`, `ToolType`, `PaperTemplate`.
- `data/NotebookRepository.kt` — Atomic JSON index (`library.json`), folders, PDF copy, per-page strokes+texts (`strokes/<pageId>.json`).
- `engine/PaperTemplateRenderer.kt` — Vector templates, MULTIPLY highlighters, pen/shapes, and text annotations.
- `engine/PdfPageEngine.kt` — Thread-safe `PdfRenderer` with `renderFullPage` and viewport-clipped `renderSharpTile`.
- `engine/PdfExporter.kt` — Native `PdfDocument` exporter merging PDF/template pages, layered highlighters/ink/shapes, and text notes.
- `ui/theme/Theme.kt` — Minimal Dark Premium / Light Material 3 theme.
- `ui/library/LibraryScreen.kt` — Book-cover tablet library grid, folders, filters, search, rename/move/delete, Settings (Language + AppLog).
- `ui/editor/NoteCanvasView.kt` — Native `View` with sharp PDF tile overlay, layered MULTIPLY highlighters + vector ink, native multi-touch Wrist Guard (`ignoredPalmIds`), Lasso corner resize/move/recolor/duplicate, shapes, laser, text tap, PDF dark mode, Jnotes touch mode & stylus support.
- `ui/editor/EditorScreen.kt` — Minimal collapsible top HUD + draggable vertical Pro Tool Dock + style popover + Wrist Guard resize handle + Pro Lasso Action Bar + page strip.

## REQUIRED answer format (the owner has only a phone/tablet + Termux)
1. Briefly say what you changed and why (Egyptian Arabic + English tech terms).
2. Deliver ONE zip (`fixN.zip`) containing ONLY the changed/new files, complete, with paths relative to project root.
3. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, and include that file.
4. Give the install command ready to copy:
   `cd ~/dafater && unzip -o "$(ls -t ~/storage/downloads/fixN*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
   (GitHub repo: Khereba1/Dafater, APK: github.com/Khereba1/Dafater/releases/tag/latest)
5. Say honestly that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends lines containing `e: ` from the Actions log; fix only those.
