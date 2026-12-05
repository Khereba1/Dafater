# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
It supports importing PDFs, inserting paper template pages (Blank, Ruled, Grid, Dotted, Cornell) anywhere inside a PDF, low-latency vector handwriting with cached bitmap ink rendering, collapsible & draggable floating pill toolbar, Jnotes-style 1-finger draw / 2-finger pan-zoom-swipe toggle, a draggable Wrist Guard palm-rest shield for passive capacitive styluses, automatic active stylus (`TOOL_TYPE_STYLUS`) support, and exporting annotated notebooks back to PDF.

Android app, Kotlin + Jetpack Compose Material 3 (Minimal Dark Premium / Light).
Source package `com.khereba1.app`, applicationId `com.khereba1.dafater`.
minSdk 29, targetSdk 34, compileSdk 35. UI languages: Arabic + English (in-app switcher + RTL).
Developer name: Khereba1.
No INTERNET permission (100% offline, privacy-first).

## How it is built (IMPORTANT)
The owner has only a phone/tablet (Android 12 tablet + Termux). There is NO local build. Code is pushed from Termux to GitHub and GitHub Actions (`.github/workflows/build.yml`) builds the APK with Gradle 8.10.2 (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.10.01).
You cannot compile: be careful and conservative. A mistake shows up only as a failed Actions run.
- Avoid Kotlin JVM signature clashes (`var x` with `private set` plus `fun setX(...)` breaks the build). Use names like `updateX`.
- Every new string MUST have an entry in BOTH `values/strings.xml` and `values-ar/strings.xml`.
- Do not bump library versions without checking that the exact version exists.
- Keep all file/PDF I/O inside `Dispatchers.IO` with `runCatching` and log errors to `AppLog.log(...)`.

## Architecture & Key Design Rules
- **4-Layer Editor Canvas (`NoteCanvasView.kt`):**
  1. Background: `PdfRenderer` bitmap (re-rendered at higher resolution when pinch-zoom settles) or vector `PaperTemplateRenderer`.
  2. Committed Ink Cache: offscreen `Bitmap` caching all finished strokes on the page (redrawn only on stroke commit, erase, or undo/redo — zero lag during drawing).
  3. Live Active Stroke: `Path` drawn live using `MotionEvent` historical samples (`getHistoricalX/Y/Pressure`).
  4. Overlay UI (`EditorScreen.kt`): collapsible draggable floating toolbar pill, collapsible bottom page strip, and draggable translucent Wrist Guard palm pad.
- **Input Modes:**
  - Active Stylus (`TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER`): always draws/erases with hardware palm rejection while fingers pan/zoom.
  - Jnotes Mode (`oneFingerDraw = true`): 1 finger/passive stylus writes; 2 fingers pan, pinch-zoom, and swipe left/right to flip pages.
  - Read Mode (`oneFingerDraw = false`): 1 finger pans and flips pages safely with zero accidental marks.
- **Storage:** Private app directory `filesDir/dafater_data/` with atomic JSON index (`library.json`), copied PDFs (`pdfs/<nbId>.pdf`), and per-page vector strokes (`strokes/<pageId>.json`).

## Files (`app/src/main/java/com/khereba1/app`)
- `App.kt` — Application entry point, `AppLog` crash/error logger, `LocaleHelper` in-app language switcher (`system`/`ar`/`en`).
- `MainActivity.kt` — Edge-to-edge host, immersive fullscreen controller for Editor, PDF import/export SAF launchers, `ACTION_VIEW` PDF intent handler.
- `data/Models.kt` — `@Serializable` models (`Notebook`, `PageMeta`, `Stroke`, `StrokePoint`, `PaperTemplate`, `PageType`, `ToolType`).
- `data/NotebookRepository.kt` — Local storage repository for notebooks, PDF import/copy, and per-page stroke persistence.
- `engine/PaperTemplateRenderer.kt` — Vector paper templates (Blank, Ruled, Grid, Dotted, Cornell) and quadratic Bezier vector stroke renderer.
- `engine/PdfPageEngine.kt` — Thread-safe `PdfRenderer` wrapper with aspect-ratio lookup and dynamic high-DPI page rendering.
- `engine/PdfExporter.kt` — Native `android.graphics.pdf.PdfDocument` exporter combining PDF/template pages and vector strokes.
- `ui/theme/Theme.kt` — Minimal Dark Premium / Light Material 3 color schemes (dark slate/teal palette).
- `ui/library/LibraryScreen.kt` — Adaptive tablet notebook grid, search, create notebook dialog, PDF import, and Settings dialog (Language, Theme, Error Log).
- `ui/editor/NoteCanvasView.kt` — Custom native `View` for PDF/template rendering, cached vector ink, active stylus, Jnotes 1-finger/2-finger gestures, and zoom settle callbacks.
- `ui/editor/EditorScreen.kt` — Full-screen editor UI with collapsible draggable floating toolbar pill, Wrist Guard overlay, page strip, add-page dialog, and undo/redo.

## REQUIRED answer format (the owner has only a phone/tablet + Termux)
1. Briefly say what you changed and why (plain language; the owner writes Egyptian Arabic mixed with English terms, reply in the same).
2. Deliver ONE zip containing only the changed/new files, complete (never snippets or diffs), with paths relative to the project root.
   Name it `fixN.zip` (fix1, fix2, ...). If you cannot create a zip, give each file in full in its own code block with its path, and say so.
3. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts` for every functional change, and include that file.
4. Give the install command, ready to copy, with the real folder name:
   `cd ~/dafater && unzip -o "$(ls -t ~/storage/downloads/fixN*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
   (GitHub repo: Khereba1/Dafater, APK: github.com/Khereba1/Dafater/releases/tag/latest)
5. Say honestly that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends lines containing `e: ` from the Actions log; fix only those.

## Signing and sharing
The stable signing key lives in GitHub Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
Never print, commit or ask for them, and never ask for the backup folder.
`bash share_zip.sh` builds a clean `dafater-for-AI.zip` (no keys, env files, build output or APKs) for sharing.
