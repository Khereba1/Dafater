# Daftar (دفتر) — AI handoff

This file is the whole brief. It is self-contained: you do not need any other document, and you
should not ask the owner for one.

You are changing **Daftar**, an Android app owned by Ahmed Khereba (GitHub `Khereba1`). He works
only from an Android phone in Termux: no computer, no Android Studio, no coding background. He
cannot compile, run or debug anything locally. He pushes to GitHub and GitHub Actions builds the
APK. Every change you send ships blind, so be conservative, re-read the invariants below before
writing code, and say honestly what you did not verify.

## 1. The app

- **Name:** Daftar (دفتر) · **version 2.5.2** (`versionCode 18`)
- **applicationId:** `com.khereba1.dafater` · **source namespace:** `com.khereba1.app`
- **SDK:** minSdk 26 (Android 8.0), targetSdk 34, compileSdk 35
- **Languages:** Arabic + English, RTL supported
- **Permissions:** none. The app has no `uses-permission` at all and must stay fully offline.
- **allowBackup:** true

A full-screen, offline-first tablet note-taking and PDF annotation app, in the spirit of Jnotes and
Goodnotes: write by hand on PDF pages or on blank/ruled paper, with a tool dock, split-screen
editing, and export back to PDF.

What it does:

- Notebook library with folders, PDF page-1 cover thumbnails, long-press multi-select (move/delete).
- Import a PDF as a notebook, or open an external PDF view-only or add it to the library.
- Handwriting on the page with 8 pen colours and 8 highlighter colours; shapes; text notes with
  colour and font size, editable by tap; lasso to move/resize/recolour/duplicate/delete.
- Eraser with several modes (touch-spot, whole stroke, highlighter-only, hold-to-erase) and a size
  slider. A 3-mode multi-colour laser (trail, multi-stroke explain, dot only).
- Paper templates, page thumbnails, page add/delete/reorder, PDF export.
- Adaptive split view: two notebooks side by side in landscape, top/bottom in portrait, with a
  draggable divider.
- Gestures: the outer margins are a one-finger page-flip zone; a two-finger "intent lock" decides
  between page swipe and zoom/pan; page-flip direction is configurable (LTR/RTL).
- Sharp PDF rendering: a full-page bitmap plus high-resolution tiles while zooming, with a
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
- `MainActivity.kt` — activity, theme/locale wrapping, navigation between library and editor.
- `data/Models.kt` — the document model: `Notebook`, `Folder`, `LibraryIndex`, `PageMeta`,
  `PageStrokesFile`, `Stroke`, `StrokePoint`, `TextAnnotation`, `ShapeKind`, `ToolType`,
  `PaperTemplate`, `PageType`.
- `data/NotebookRepository.kt` — all storage: `library.json` index, per-notebook folders, page data,
  `strokes/`, `thumbs/`, PDF import and the PDF file itself. Every save goes through here.
- `engine/PdfPageEngine.kt` — renders PDF pages into tiles (`PdfTile`) for sharp zoom, with the
  prefetch cache.
- `engine/PaperTemplateRenderer.kt` — draws the paper templates (ruled, grid, dots) behind the page.
- `engine/PdfExporter.kt` — writes the annotated notebook back out as a PDF.
- `ui/library/LibraryScreen.kt` — library grid, folders, cover thumbnails, multi-select, filters.
- `ui/editor/EditorScreen.kt` — the editor screen: top bar, tool dock, panels, dialogs, page and
  notebook actions.
- `ui/editor/NoteCanvasView.kt` — the drawing surface: touch handling, stroke capture, palm
  rejection, eraser, laser, lasso, selection, zoom/pan, tile requests.
- `ui/editor/NotebookPane.kt` — one pane of the split view, plus the tool settings shared between
  panes.
- `ui/theme/Theme.kt` — colours and typography, light and dark.

Resources: `res/values/strings.xml` and `res/values-ar/strings.xml` (every string must exist in
both), `res/drawable` icons, `res/font`.

## 4. Invariants — do not break these

1. **No network.** No INTERNET permission, no analytics, no crash reporting to a server. Ever.
2. **The on-disk format must keep working.** `library.json`, the per-page stroke files, the
   `thumbs/` covers and the imported PDFs are the owner's notebooks. If you must change a format,
   write a migration that reads the old files, and say so in your answer.
3. **Drawing coordinates are normalised**, not pixels (`screenToNormalized` and friends). Keep it
   that way or the same notebook breaks at another zoom level or screen size.
4. **minSdk is 26.** Multiply blending uses `BlendMode.MULTIPLY` on Android 10+ and
   `PorterDuffXfermode(MULTIPLY)` on 8–9. Do not use an API above 26 without a guard.
5. **Palm rejection stays.** `nonPalmIndices` and the wrist-guard area are why writing with a hand
   resting on the tablet works. Do not "simplify" the touch pipeline.
6. **The page-flip margin and the two-finger intent lock stay.** They are the reason drawing does
   not fight with navigation.
7. **Never name a function `setX`/`getX` when a property `X` exists** — the JVM signature clash
   fails the build and nobody can see it until CI.
8. Every new string goes into `values/strings.xml` **and** `values-ar/strings.xml`.
9. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts` with every functional change.

## 5. Build and release (how the APK is made)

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

## 6. What to send back (exact format)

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

## 7. How to test it (the owner has no computer)

After the push, wait for the Actions run, then download `Daftar.apk` from the `latest` release and
install it over the old one (it updates in place only if the signing key is the same). Check, in
this order: the app opens to the library; an existing notebook still opens and its pages still show
the old writing; draw a stroke, undo it; zoom and pan a PDF page; open the split view; export a
notebook to PDF and open the file. If something crashes, `filesDir/app.log` has the app's own log.

## 8. Current state

- Version 2.5.2 (`versionCode 18`) is the newest work: the display name changed to Daftar (دفتر) and
  nothing else. 2.5.1 built and published cleanly (Actions run 47745120719, release replaced at
  05:52 on 7 Dec), so the `latest` release holds a working 2.5.1 APK as `Dafater.apk`.
- The repo was renamed from `Dafater` to `Daftar` on 7 Dec, so **the next successful build publishes
  the APK as `Daftar.apk`** (the workflow names the file after the repo). Old `Dafater` links
  redirect. If the next run fails, ask the owner for the `e: ` lines first and fix only those.
- The push that failed before 2.5.1 was `v2.5`: it died at the Gradle step after 44 seconds. That
  history matters only as a reminder to keep changes small.
- The app is in daily use on the owner's tablet, so treat every change as a change to live data.
