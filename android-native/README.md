# MBBS Recall — Native Android app

This is a separate native Android application in the existing MBBS Recall repository. It does not replace or modify the existing web/PWA app.

## Build
Open this folder in Android Studio, or run:
`gradle assembleDebug`

The APK is generated at:
`app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions builds the APK when files in this folder change and uploads the artifact **MBBS-Recall-debug-apk**. The workflow is in `.github/workflows/build-android-apk.yml`.

## Current implementation
- Native Kotlin + Jetpack Compose interface
- Local Room database; no account or network needed
- Subject / chapter / topic entry
- Daily due queue and topic review screen
- Again / Hard / Good / Easy ratings
- FSRS-6 21-weight memory model, including same-day stability handling, retrievability, difficulty updates, and retention-based intervals

The initial implementation uses day-based topic reviews (rather than Anki's minute-based learning/relearning steps). The algorithm weights and core equations follow the published FSRS-6 specification. The optimizer is not included; default FSRS-6 parameters are used.

## Next
Backup/restore, CSV import, editing, subject filters, settings for desired retention, and richer analytics are planned for the next iteration.
