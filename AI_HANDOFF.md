# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater (v1.6) is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
Key features:
- Ultra-sharp tablet PDF rendering (`2400px` full page + `FILTER_BITMAP_FLAG` + `3000px` Matrix zoom tiles + 4-page LRU prefetch cache).
- Smart gestures: Outer margins around the page frame act as a dedicated **1-finger page-flip zone** (even in Draw Mode, zero zoom); inside the page, 2-finger gestures use **Intent Locking (`PAGE_SWIPE` vs `ZOOM_PAN`)** so swiping never accidentally zooms.
- Flexible, persistent Pro Tool Dock: Dockable to **Right (Vertical), Left (Vertical), Top under HUD (Horizontal), or Bottom (Horizontal)**, plus a **Lock Position** toggle.
- Native multi-touch Wrist Guard resizable up to **85% of screen height** (`ignoredPalmIds`), fully compatible with Hold-to-Erase (`380ms` long press while Pen is active).
- Layered vector ink (`BlendMode.MULTIPLY` highlighters under PDF text/ink), Shapes, Text Notes, Lasso (move/corner resize/scale/recolor/duplicate/delete), Laser (Trail/Dot), and Smart Eraser (**default: Touch-Spot Partial Eraser** + Whole Stroke + Highlighter-Only + Size Slider + Hold-to-Erase).

Android app, Kotlin + Jetpack Compose Material 3. Source package `com.khereba1.app`, applicationId `com.khereba1.dafater`.
minSdk 29, targetSdk 34, compileSdk 35. UI languages: Arabic + English. Developer: Khereba1. No INTERNET permission.

## How it is built (IMPORTANT)
Built on GitHub Actions (`.github/workflows/build.yml`) with Gradle 8.10.2 (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.10.01).
`settings.gradle.kts` includes Google's Maven Central mirror before `mavenCentral()`.

## REQUIRED answer format (the owner has only a phone/tablet + Termux)
1. Briefly say what you changed and why (Egyptian Arabic + English tech terms).
2. Deliver ONE zip (`dafater-fixN.zip`) containing ONLY the changed/new files, complete, with paths relative to project root.
3. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, and include that file.
4. Give the install command ready to copy:
   `cd ~/dafater && unzip -o "$(ls -t ~/storage/downloads/dafater-fixN*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
   (GitHub repo: Khereba1/Dafater, APK: github.com/Khereba1/Dafater/releases/tag/latest)
5. Say honestly that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends lines containing `e: ` from the Actions log; fix only those.
