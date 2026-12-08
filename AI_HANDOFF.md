# Daftar (دفتر) — AI handoff

This file is the whole brief. It is self-contained: you do not need any other document, and you
should not ask the owner for one.

You are changing **Daftar**, an Android app owned by Ahmed Khereba (GitHub `Khereba1`). He works
only from an Android phone in Termux: no computer, no Android Studio, no coding background. He
cannot compile, run or debug anything locally. He pushes to GitHub and GitHub Actions builds the
APK. Every change you send ships blind, so be conservative, re-read the invariants below before
writing code, and say honestly what you did not verify.

## 1. The app

- **Name:** Daftar (دفتر) · **version 2.6.2** (`versionCode 20`)
- **applicationId:** `com.khereba1.dafater` · **source namespace:** `com.khereba1.app`
  *(Note: the repo and display name were renamed from Dafater to Daftar, but `applicationId`,
  `dafater_data`, `dafater_prefs`, and `dafater_temp` intentionally keep the old `dafater` prefix
  so the APK updates in place without losing the owner's notebooks.)*
- **SDK:** minSdk 26 (Android 8.0), targetSdk 34, compileSdk 35
- **Languages:** Arabic + English, RTL supported
- **Permissions:** none. The app has no `uses-permission` at all and must stay fully offline.
- **allowBackup:** true

A full-screen, offline-first tablet note-taking and PDF annotation app, in the spirit of Jnotes and
Goodnotes: write by hand on PDF pages or on blank/ruled paper, with a flexible tool dock,
split-screen editing, and export back to PDF.

What it does:

- Notebook library with folders, PDF page-1 cover thumbnails, long-press multi-select (move/delete),
  and light/dark theme support (including independent editor light/dark mode).
- Import a PDF as a notebook, or open an external PDF view-only (temporary, not saved to library) or
  add it permanently to the library.
- Session-only open tabs in the unified top bar (cleared when the app closes), plus adaptive split
  view: two notebooks side by side in landscape, top/bottom in portrait, with a draggable divider
  and strict per-pane clipping.
- Flexible tool dock with 5 positions: **Integrated in Top Bar** (tools grouped with divider),
  **Right** (scrollable), **Left** (scrollable), **Top Floating**, and **Bottom**, plus dock lock.
- Handwriting on the page with 8 pen colours and 8 highlighter colours; geometric shapes; text notes
  with colour and font size, editable by tap; lasso to move/resize/recolour/duplicate/delete both
  strokes and text annotations.
- Eraser with several modes (touch-spot partial eraser including partial shape erasing, whole
  stroke, highlighter-only, hold-to-erase) and a size slider. A 3-mode multi-colour laser (trail,
  multi-stroke explain, dot only).
- Paper templates (blank, ruled, grid, dots), bottom page-chip strip (`PDF 1`, `2`, ...) with page
  add/delete, and PDF export.
- Gestures: outer margins are a one-finger page-flip zone; two-finger "intent lock" with a pinch
  deadzone separates smooth panning from pinch-zooming; edge-overscroll lets you flip pages with
  two fingers even while zoomed in; tapping the zoom pill resets to 100% and long-pressing it
  toggles Zoom Lock; page-flip direction is configurable (LTR/RTL).
- Sharp PDF rendering: full-page bitmap plus high-resolution tiles while zooming, with a 4-page
  prefetch cache.

It is not a cloud app, not a sync app, and has no accounts.

## 2. Stack and versions

Kotlin + Jetpack Compose Material 3, single module `app`.

Current baseline (this is what the project builds with today):

| Piece | Version |
| --- | --- |
| Gradle | 8.10.2 (installed by the workflow, there is no wrapper in the repo) |
| AGP | 8.7.3 |
| Kotlin | 2.0.21 |
| JDK | 17 |
| Compose BOM | 2024.10.01 |
| Kotlinx serialization | 1.7.3 |

**You may change the stack, the libraries, the minSdk and the targetSdk** when the app needs it —
a smaller or faster APK, a better library, a newer API level, a different UI toolkit. The table
above is a starting point, not a requirement. Two rules:

1. Every version you pick must actually exist in the repository it comes from. Check it; never
   guess a version number. A wrong version is a failed build the owner cannot debug.
2. If you change a version or a library, say so in your answer, with the reason.

What "professional" means to this owner: a real designed interface (not the default template look),
a small APK, fast start and smooth drawing, Arabic and English done properly with RTL, and no
permission the app does not need.

## 3. Files (`app/src/main/java/com/khereba1/app`)

- `App.kt` — Application class, `AppLog` (writes `filesDir/app.log`), `LocaleHelper` (in-app language).
- `MainActivity.kt` — activity, theme/locale wrapping, session-only `openTabs`, navigation between
  library and editor, and external PDF intent handling.
- `data/Models.kt` — the document model: `Notebook`, `Folder`, `LibraryIndex`, `PageMeta`,
  `PageStrokesFile`, `Stroke`, `StrokePoint`, `TextAnnotation`, `ShapeKind`, `ToolType`,
  `PaperTemplate`, `PageType`.
- `data/NotebookRepository.kt` — all storage: `library.json` index, per-notebook folders under
  `filesDir/dafater_data/`, page data, `strokes/`, `thumbs/`, PDF import, and
  `cacheDir/dafater_temp/` temporary view-only PDFs. Every save goes through here.
- `engine/PdfPageEngine.kt` — renders PDF pages (`2400px` full / `1600px` in Split View) and
  `3000px` Matrix zoom tiles (`PdfTile`) with a 4-page `LruCache` prefetch.
- `engine/PaperTemplateRenderer.kt` — draws paper templates (ruled, grid, dots) and provides
  `applyMultiplyBlend` for API-safe highlighter blending.
- `engine/PdfExporter.kt` — writes the annotated notebook back out as a PDF.
- `ui/library/LibraryScreen.kt` — library grid, folders, cover thumbnails, multi-select, filters.
- `ui/editor/EditorScreen.kt` — the editor screen: unified top bar + integrated tabs, 5-mode tool
  dock, tool option panels, zoom pill / zoom lock, dialogs, page and notebook actions.
- `ui/editor/NoteCanvasView.kt` — the drawing surface: touch handling, stroke capture, native palm
  rejection (`ignoredPalmIds`), eraser, laser, lasso (strokes + text), selection, zoom/pan with
  pinch deadzone, zoomed edge-overscroll page flip, zoom lock, and tile requests.
- `ui/editor/NotebookPane.kt` — one pane of the split view (with `.clipToBounds()`), plus shared
  tool state and pane-level zoom/page callbacks.
- `ui/theme/Theme.kt` — colours and typography, light and dark.

Resources: `res/values/strings.xml` and `res/values-ar/strings.xml` (every string must exist in
both), `res/drawable/` (`ic_eraser.xml`, `ic_launcher_foreground.xml`), `res/mipmap-anydpi-v26/`,
`res/values-night/`, and `res/xml/locales_config.xml`.

## 4. How it works (architecture & hard-won pitfalls)

Read this before editing the editor, canvas, or storage — every point below solves a bug that
already hit this project in production:

- **Normalized coordinates:** All strokes, shapes, and text annotations store normalized `[0f..1f]`
  page coordinates (`screenToNormalized` / `normalizedToScreen`) so notebooks stay aligned across
  different screen sizes, orientations, split-view widths, and zoom levels.
- **PDF rendering & 3-pass ink layering:** `PdfPageEngine` renders high-res full pages + zoom tiles.
  `NoteCanvasView` must draw PDF bitmaps with `Paint.FILTER_BITMAP_FLAG` or zoomed text looks
  pixelated. Ink renders in 3 passes: **Pass A** draws highlighter strokes underneath everything
  else using `PaperTemplateRenderer.applyMultiplyBlend` (`BlendMode.MULTIPLY` on API 29+,
  `PorterDuffXfermode(MULTIPLY)` on API 26–28) so underlying PDF text stays crisp; **Pass B** draws
  pen strokes, shapes, and text annotations on top; **Pass C** draws selection/lasso chrome and
  laser trails.
- **Native multi-touch Wrist Guard (`ignoredPalmIds`):** Palm/wrist rejection lives inside
  `NoteCanvasView.onTouchEvent`. **Never** place a touch-consuming Compose `Box` over the wrist
  guard zone — Android locks multi-touch pointer streams to the first view touched, which causes
  the wrist guard overlay to steal stylus touches above it. Only the tiny drag handle lives in
  Compose.
- **Two-finger pan vs. pinch vs. page flip:** Two-finger gestures use an intent lock with a pinch
  deadzone (`spanDelta > 44f`) before switching from pan to pinch-zoom so panning a zoomed page
  does not jitter the zoom level. When zoomed in and already at a horizontal edge, continuing a
  two-finger pull triggers an `edgeOverscrollX` page flip. Long-pressing the zoom badge toggles
  `zoomLocked` (blocks pinch-zoom and preserves viewport across page flips while still allowing pan
  and page flip).
- **Partial eraser & lasso with text:** The partial eraser converts geometric shapes into polylines
  on demand via `sampleShapeToPolylines` so users can erase part of a shape cleanly. Lasso
  selection checks both strokes and `TextAnnotation` items using `textNormBounds(...)` for hit
  testing, dragging, resizing, recolouring, duplicating, and deleting.
- **Material 3 `IconButton` 48dp trap:** Never put `.clip(CircleShape).background(...)` directly on
  a Material 3 `IconButton` for small dock buttons — M3 enforces a 48dp minimum target and creates
  oversized highlight circles. Use `CompactCircleAction` (`Box(32.dp)`) or `Box(26.dp)` instead.
- **Translucent `Surface` contrast trap:** Whenever you use `Surface(color = ...copy(alpha = ...))`,
  always pass an explicit `contentColor` and explicit `tint` on child icons; otherwise dark-theme
  icons can fall back to unreadable black.
- **Split-view clipping:** Keep `.clipToBounds()` on `NotebookPane` and
  `canvas.clipRect(0, 0, width, height)` in `NoteCanvasView.onDraw` so zoomed pages never bleed
  across the split-screen divider. Keep the side tool dock vertically scrollable so smaller screens
  in landscape never clip buttons.
- **Session tabs & temporary PDFs:** `openTabs` lives only in `MainActivity` memory (cleared on app
  exit). External PDFs opened in "View Only" mode use `isTemporary = true`, store their working copy
  in `cacheDir/dafater_temp/`, are excluded from `library.json`, and are deleted when the tab closes.

## 5. Invariants — do not break these

1. **No network.** No INTERNET permission, no analytics, no crash reporting to a server. Ever.
2. **Never rename `applicationId` or internal storage paths.** Keep `com.khereba1.dafater`,
   `dafater_data`, `dafater_prefs`, and `dafater_temp` unchanged so updates install in place and
   preserve all existing notebooks and settings.
3. **The on-disk format must keep working.** `library.json`, the per-page stroke files, the
   `thumbs/` covers and the imported PDFs are the owner's notebooks. If you must change a format,
   write a migration that reads the old files, and say so in your answer.
4. **Drawing coordinates are normalised**, not pixels (`screenToNormalized` and friends).
5. **minSdk is 26.** Do not use an API above 26 without an `SDK_INT` guard.
6. **Palm rejection stays.** `nonPalmIndices`, `ignoredPalmIds`, and the native wrist-guard area
   are why writing with a hand resting on the tablet works. Do not "simplify" the touch pipeline.
7. **The page-flip margin, two-finger intent lock, pinch deadzone, and zoom lock stay.**
8. **Never name a function `setX`/`getX` when a property `X` exists** — the JVM signature clash
   fails the build and nobody can see it until CI.
9. Every new string goes into `values/strings.xml` **and** `values-ar/strings.xml`.
10. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts` with every functional change.

## 6. Build and release (how the APK is made)

- Workflow: `.github/workflows/build.yml`, runs on every push to `main` and on manual dispatch.
- It installs JDK 17, Android SDK 35 + build-tools 35.0.0, and Gradle 8.10.2 (there is **no**
  `gradlew` in this repo — do not add one).
- Release build is minified and resource-shrunk (`isMinifyEnabled`, `isShrinkResources`) with
  `app/proguard-rules.pro` keeping the `com.khereba1.app.data.**` serializers. If you add a
  serialized class, make sure ProGuard keeps it, or the release build breaks at runtime only.
- Signing: the keystore and its passwords come from GitHub Actions secrets (`KEYSTORE_BASE64`,
  `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), set up by `setup_signing.sh`. If the secrets
  are missing the workflow signs with a temporary debug key, which produces an APK that cannot
  update the installed app. **Never ask the owner for the keystore, its password, or the secrets,
  and never commit them.** The backup of the key lives on his phone.
- Output: the APK is uploaded as a build artifact and published to the **`latest`** release:
  `github.com/Khereba1/Daftar/releases/tag/latest` (file `Daftar.apk`). That URL is the download
  link the owner uses; the release is replaced on every successful build.
- `setup_signing.sh` and `share_zip.sh` are helper scripts. `bash share_zip.sh` builds a clean
  `<folder>-for-AI.zip` without keys, env files, build output or APKs, for sending the project to
  an AI.

## 7. What to send back (exact format)

1. A short answer in plain language: what you changed and why. The owner writes Egyptian Arabic
   mixed with English technical terms; reply the same way.
2. **One zip named `daftar-fix1.zip`, `daftar-fix2.zip`, …** (app name + `fix` + number, never a
   bare `fix1.zip`). It contains **only the changed and new files, complete** — never snippets,
   never diffs — with paths relative to the project root, e.g.
   `app/src/main/java/com/khereba1/app/ui/editor/EditorScreen.kt`.
   If you cannot produce a zip, give each file in full in its own code block with its path and say so.
3. `app/build.gradle.kts` included, with `versionCode` +1 and `versionName` raised.
4. The install command, ready to copy:
   `cd ~/Daftar && unzip -o "$(ls -t ~/storage/downloads/daftar-fix*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
5. One honest line that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends the lines containing `e: ` from the Actions log. Fix only
   those lines.

## 8. How to test it (the owner has no computer)

After the push, wait for the Actions run, then download `Daftar.apk` from the `latest` release and
install it over the old one (it updates in place only if the signing key and `applicationId` stay
the same). Check, in this order: the app opens to the library; an existing notebook still opens and
its pages still show the old writing; draw a stroke, undo it; zoom and pan a PDF page (and
long-press the zoom pill to test Zoom Lock); open the split view; export a notebook to PDF and open
the file. If something crashes, `filesDir/app.log` has the app's own log.

## 9. Current state

- **Version 2.6.2 (`versionCode 20`)** is the newest release-ready state: includes fixed-slot
  color swatches (no row wobble), auto-dismissing tool style tray on canvas touch, all `v2.6`
  navigation/zoom improvements (pinch deadzone, zoomed edge-overscroll page flip, long-press
  Zoom Lock), the `Daftar (دفتر)` display/repo rename, and this complete 9-section handoff.
- The repo was renamed from `Dafater` to `Daftar` on 7 Dec 2026; successful builds publish the APK
  as **`Daftar.apk`** under `github.com/Khereba1/Daftar/releases/tag/latest`.
- The app is in daily use on the owner's tablet, so treat every change as a change to live data.
