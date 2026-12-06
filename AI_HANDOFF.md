# Dafater (دفاتر): handoff notes for an AI assistant

Paste this file together with the project zip when asking an AI to change the app.
The family-wide rules are in STANDARD.md (ask the owner to attach it if missing).

## What this is
Dafater (v1.5) is a full-screen, offline-first Android tablet note-taking and PDF annotation app (inspired by Jnotes / Goodnotes).
Key features:
- Ultra-sharp tablet PDF rendering: `2400px` full-page renders with `FILTER_BITMAP_FLAG` + `3000px` viewport-clipped `PdfRenderer` Matrix zoom tiles + 4-page LRU background prefetch cache for instant smooth page flipping with live horizontal slide & quick-flick detection.
- Layered vector ink: Highlighters draw underneath Pen/Shapes/Text with `BlendMode.MULTIPLY`.
- Pro Toolset (1st tap selects tool cleanly; 2nd tap opens its options tray): Pen, Highlighter, Shapes, Text Notes, Lasso (move, corner resize, scale -/+, recolor, duplicate, delete), Laser (Trail / Dot-Only), and custom-icon Smart Eraser (Whole Stroke / Touch-Spot Splitting / Highlighter-Only / Size Slider / **Hold-to-Erase while writing with Pen**).
- Native multi-touch Wrist Guard (`ignoredPalmIds`), Jnotes 1-finger draw / 2-finger pan-zoom-flip mode, Read Mode, and Active Stylus (`TOOL_TYPE_STYLUS`) support.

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
