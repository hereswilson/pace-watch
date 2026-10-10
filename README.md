# Pace Watch

A personal Kotlin running app for Wear OS, developed for the owner's Samsung SM-L715U (reported Wear OS 7.0 / One UI Watch 9.0). The watch records independently of the phone. Runna integration remains experimental and the complete account-to-Pace-Insights workflow still needs physical validation.

Track the current engineering work in [IMPROVEMENT-TRACKER.md](IMPROVEMENT-TRACKER.md), with per-item acceptance and evidence. Current grades are in [LOCAL-SCORECARD.md](LOCAL-SCORECARD.md).

## Build and verify

Install JDK 17, Android SDK platform 37.2, build-tools 37.0.0, platform-tools, Git and Python 3. Set JAVA_HOME and ANDROID_HOME. The checked-in wrapper pins Gradle 9.8.1 with its official distribution checksum; AGP is 9.4.1. See [DEPENDENCY-UPGRADES.md](DEPENDENCY-UPGRADES.md) for the version inventory and maintained-line exceptions. Open the project in Android Studio or run:

```powershell
./verify.ps1
./verify.ps1 -Mode targeted -Module core -Test dev.wilson.pacewatch.CurrentPaceTest
```

On Linux/macOS, run `python3 tools/check_repository.py` followed by `./gradlew verify`. The local Windows environment may select Python with PACE_PYTHON. See [ENGINEERING.md](ENGINEERING.md) for UI, integration, diagnostic and mutation commands, the requirement-to-test map, and deferred physical checks.

Watch APK: `app/build/outputs/apk/debug/app-debug.apk`. Phone APK: `phone/build/outputs/apk/debug/phone-debug.apk`. Both use package `dev.wilson.pacewatch`; select the correct APK for the device. No APK is published automatically.

## Application

The app provides structured-workout previews, current and section-average pace, distance/time progress, available biometrics, configurable speech/haptics, touch lock, automatic distance laps, native watch media controls, saved-run splits and a bounded offline GPS trace. Missing or stale readings are explicit. Phone sign-in/linking, cached Runna plans, a durable upload queue and verified backup/TCX export have local implementations; their physical integration gates remain open.

Recording state belongs to a foreground service with a dedicated owner thread. Room transactions commit metadata and sample batches together, and memory is pruned only after acknowledgement. Save/recovery/export retain original recording data. A route trace is a simplified review of recorded GPS, not a map or navigation feature.

See [ARCHITECTURE.md](ARCHITECTURE.md), [BACKLOG.md](BACKLOG.md) and [POST-RUN-REVIEW.md](POST-RUN-REVIEW.md). Current verification evidence is recorded in [ENGINEERING.md](ENGINEERING.md); older audit totals are historical.

The repository is local and has no remote. Private recordings, account captures, credentials, device screenshots and build outputs are excluded from version control. The GitHub Actions workflow is prepared for a future remote but has not run on a hosted service.
