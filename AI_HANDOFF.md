# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater (v2.5) is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
Key features:
- Supports **Android 8.0+ (`minSdk 26`)**: uses `BlendMode.MULTIPLY` on Android 10+ and `PorterDuffXfermode(MULTIPLY)` on Android 8–9 seamlessly.
- Ultra-sharp tablet PDF rendering (`2400px` full page + `FILTER_BITMAP_FLAG` + `3000px` Matrix zoom tiles + 4-page LRU prefetch cache).
- Smart gestures: Outer margins = 1-finger page-flip zone (no draw/zoom); 2-finger Intent Lock (`PAGE_SWIPE` vs `ZOOM_PAN`); configurable Page Flip Direction (`LTR` / `RTL`) in both Settings and Editor `⋮` menu.
- Flexible Lockable Pro Tool Dock (Integrated-in-Top-Bar/Right/Left/Top/Bottom + vertically scrollable side dock on compact screens + clean minimal lock/drag handle + smart active color indicator for Pen/HL/Laser).
- Real PDF Page-1 Cover Thumbnails (`thumbs/<id>.jpg`) + Long-press Multi-Select (batch move/delete) in Library + Full Light/Dark theme inside both Library and Editor + Session-only Open Tabs + Adaptive Split View (Landscape L/R, Portrait T/B with draggable divider via `NotebookPane.kt`) + External PDF View-Only vs Add-to-Library prompt + Full Pro Toolset: 8 Pen colors + 8 Highlighter colors, Shapes (with partial touch-spot erasing!), Full Pro Text Notes (color, font size, tap-to-edit/delete, and full Lasso move/resize/recolor/duplicate/delete), Lasso (move/resize/recolor/duplicate/delete), 3-mode Multi-Color Laser (Quick Trail, Multi-Stroke Explain with 2s idle clear, Dot Only), Smart Eraser (default: Partial Touch-Spot + Whole Stroke + Highlighter-Only + Size Slider + Hold-to-Erase in Pen/Highlighter/Shapes).

Android app, Kotlin + Jetpack Compose Material 3. Source package `com.khereba1.app`, applicationId `com.khereba1.dafater`.
minSdk 26, targetSdk 34, compileSdk 35. UI languages: Arabic + English. Developer: Khereba1. No INTERNET permission.

## How it is built (IMPORTANT)
Built on GitHub Actions (`.github/workflows/build.yml`) with Gradle 8.10.2 (AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.10.01).
`settings.gradle.kts` includes Google's Maven Central mirror before `mavenCentral()`. Release builds enable `isMinifyEnabled = true` + `isShrinkResources = true` with `app/proguard-rules.pro` keeping `com.khereba1.app.data.**` serializers.

## REQUIRED answer format (the owner has only a phone/tablet + Termux)
1. Briefly say what you changed and why (Egyptian Arabic + English tech terms).
2. Deliver ONE zip (`dafater-fixN.zip`) containing ONLY the changed/new files, complete, with paths relative to project root.
3. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, and include that file.
4. Give the install command ready to copy:
   `cd ~/dafater && unzip -o "$(ls -t ~/storage/downloads/dafater-fixN*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
   (GitHub repo: Khereba1/Dafater, APK: github.com/Khereba1/Dafater/releases/tag/latest)
5. Say honestly that nothing was compiled or tested, and what to check first on the tablet.
6. If the build fails, the owner sends lines containing `e: ` from the Actions log; fix only those.
