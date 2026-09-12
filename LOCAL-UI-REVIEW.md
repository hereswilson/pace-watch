# Local watch UI review

> Current design review: [MATERIAL-DESIGN-REVIEW.md](MATERIAL-DESIGN-REVIEW.md). Consolidated verification: [ENGINEERING.md](ENGINEERING.md). Sections below are historical feature milestones, not current test totals.


## Environment

Actual Android app, using the same Compose Material 3 screens and RunViewModel as the watch; debug PreviewActivity injects simulated recording/account dependencies. Dedicated Wear OS 7 / Android 17 x86_64 emulator (PaceWatchLocal, emulator-5554), round 498 x 498 display, 340 dpi. Hardware acceleration used the existing Windows Hypervisor Platform; no administrator installation or system driver changes were needed.

The emulator approximates the Samsung SM-L715U display and OS generation. It does not reproduce Samsung One UI or its physical hardware.

## Implemented flow

- Ready shows the selected offline workout, explicit Start, and GPS status. Selecting an imported workout requests GPS preparation. Starting without a good fix requires an explicit choice.
- Running shows section/index, dominant section-average pace, target range, separate smoothed current pace, section remaining and textual pace guidance. Pause is a direct 48 dp action. Vertical scrolling reveals total distance, moving time, heart rate, full section title, section distance and GPS details.
- Long section names truncate on the running header; the full title remains in details. Stale current speed and heart rate use placeholders. Free runs and completed plans show overall run average, labelled accordingly.
- Paused has direct Resume and Finish & save. Finish asks for confirmation. Discard is below the primary controls and also requires confirmation. Skip section is separate from marking a lap and requires confirmation.
- Successful local save opens a summary. History opens summaries, never deletion prompts. Deletion is explicit and confirmed. The screen does not claim a Runna upload has occurred.
- Account, voice and units are outside the active-running flow. Ambient renders a clock and run state without pretending that live metrics are fresh.

## Local review corrections

The first pass exposed an unsupported target separator and lower button corners clipped by the round display. Pace separators now use ASCII, and ordinary buttons are capped at 164 dp with a narrower Pause action. Added a small vertical-scroll hint to the running screen. A normal upward swipe initially left totals halfway visible; it now settles on the totals page, and a downward swipe returns to pace. At larger text sizes, scrolling stays free so no controls are skipped.

## Reproduce

Build using `build.ps1 -Tasks assembleDebug,testDebugUnitTest,lintDebug`, install the debug APK on emulator-5554, then run `review_ui.py` with Python. The script checks that the target really is an emulator. PreviewActivity is included only in debug sources and refuses to run on physical hardware. It uses simulated RunSession metrics and local test files; it does not start Health Services, sign in, or upload.

Screenshots and UI hierarchies are in `ui-review/`. `ui-review/result.json` is written only when the complete scripted check succeeds.

## Verification results

- Debug build succeeds; 39 unit/boundary tests pass; lint has zero errors (existing localization, dependency, manifest and deprecated API warnings remain).
- Emulator flow checks pass for Ready, on-pace/fast/slow/stale/weak-GPS states, Paused, completed plan and Finished.
- Pause/resume, cancelling Finish, confirming Save, reopening a saved summary, cancelling Delete, confirming Delete, and cancelling/confirming Discard pass.
- Follow-up checks cover one-swipe totals and return, control taps after swiping, 1.3 text scale and ambient rendering. These are UI checks using fixture data, not sensor accuracy checks.

## Limits still requiring physical-watch work

This review does not validate outdoor GPS accuracy/distance, battery life, Samsung ambient/resume behavior, physical buttons, vibration, speech/headphones, or network/auth/upload. Automatic upload and interruption recovery remain separate work. The speech coach retains its sustained-deviation timing; the visible current-pace label still responds immediately to the smoothed speed. Large text can require more vertical scrolling. This is a local UI review, not certification for unattended daily recording.


## Running biometrics

Added capability-gated cadence (steps/minute), total steps and estimated calories through standard Health Services; current HR, current HR zone, time-weighted average HR/cadence, maximum observed HR and saved time in zones. Settings accepts four increasing BPM boundaries for zones 2-5. There are no assumed personal zone defaults; boundaries are snapshotted at run start. Missing/stale instantaneous values show placeholders; unsupported readings are labelled unavailable.

A sample is held for at most 15 seconds when calculating averages and zone durations; pauses and older gaps contribute no time. These metrics are stored in local `metrics/<recording-id>.json` sidecars. The existing Runna workout payload is unchanged. An interrupted metrics summary is checkpointed separately. Historical recordings without a sidecar still open normally.

14 unit tests pass, including time weighting across pauses/gaps, invalid and out-of-order data, monotonic cumulative totals, invalid zone boundaries and the unchanged upload contract. Emulator screenshots use simulated values; actual SM-L715U cadence/calorie support must still be checked during a run. No Samsung-specific sensor SDK or biometric permission expansion is needed for these additions.


## Historical color and component guidance (before Compose migration)

This earlier version used native Android Views and shared label/button helpers. The Compose migration below superseded that implementation; the current Material theme and components are documented in MATERIAL-DESIGN-REVIEW.md.

Applied semantic colors: lime primary/success, light blue targets/cadence, lavender heart data, amber corrections, coral destructive controls. HR zones retain numeric labels and a neutral/blue/lime/amber/coral progression; unavailable or stale live metrics are neutral. Added native bounded ripple feedback to custom button surfaces. These are our app's palette choices, not mandatory Google color assignments.

The tested text/background pairs exceed 4.5:1 contrast (lowest measured: coral on its dark surface, 8.1:1). Built and visually checked running, metrics, fast-pace warning, destructive controls and stale readings on the emulator. Black backgrounds and textual state labels remain.

Sources: https://developer.android.com/design/ui/wear/guides/styles/color and https://developer.android.com/training/wearables/compose

## Compose architecture migration (September 10, 2026)

The current APK uses Compose for Wear OS Material 3 Button, Text, theme and app/screen scaffolds, with a vertical pager for the two live-run pages. Active metrics stay in stable positions at ordinary font size; larger text supports scrolling. Menu/summary screens support touch and rotary scrolling. UI state comes from RunViewModel, with lifecycle-aware collection of service snapshots.

The full `review_ui.py` sequence passed after migration, including save/delete/discard confirmation cancellation and actual local fixture save. Confirmation dismissal preserves the prior scroll position. Summaries for different recordings use distinct saved UI state. A focused `review_migration.py` additionally covers the final narrower confirmation buttons, free-run selection, account/settings/zone navigation and Back from totals. `review_biometrics.py` covers supported, stale and unsupported metrics and the persisted biometric sidecar.

Screenshots prefixed `compose-` show the migrated UI; `running.png`, `totals.png`, `running-large-font.png` and other scripted screenshots have also been refreshed by the Compose review. Older `color-` and `type-` images remain baseline references.

This migration was installed only on the local emulator. The physical Samsung watch was not changed during this migration.

Final migration checks: `review_migration.py` and `review_biometrics.py` both passed on the final APK. Selecting a workout returns to the top of Ready; cancellation preserves scroll only within the current screen. Both confirmation buttons fit inside the round display at normal text scale. Biometric checks validate current/stale/unsupported labels and saved HR/cadence/steps/zone-time values. The payload-builder body was also compared against baseline-source.zip and matched after whitespace normalization.

## Storage migration review

review_storage.py passed recovery cancellation/confirmation, saved receipt, lazy history, loading a second page and pause/resume. review_biometrics.py passed supported/stale/unsupported metrics and enlarged fonts. Visually inspected storage-recovery.png, storage-recovered.png and storage-history.png on the round 498px emulator. Actual Room behavior is covered separately by 11 instrumentation tests. Physical Samsung validation remains pending.


Six-finding audit fix pass: review_storage.py and review_biometrics.py passed against the final emulator build. Visually checked the saved recovery receipt. See audit/fixes-verification.json for the APK hash and 81 passing tests. Samsung installation remains pending.


Async pass: local UI regression scripts passed. Also exercised real MainActivity -> GPS preparation -> Home, verifying owner-thread callbacks and service shutdown without a workout. Screenshot: ui-review/async-real-service.png. Results: audit/async-verification.json (88 tests, build and lint pass).
