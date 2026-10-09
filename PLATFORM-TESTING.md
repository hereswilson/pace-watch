# Wear OS platform acceptance

These opt-in emulator probes complement JVM tests and the ordinary Android integration suite. They do not use a physical watch, authenticate with Runna, or upload a recording.

## Expectations

| Check | Production boundary exercised | Pass condition |
|---|---|---|
| Synthetic workout | MainActivity, RunService, real Health Services ExerciseClient, SQLite and export | Positive distance and speed arrive from emulator Health Services; timed/manual sections advance; pause freezes elapsed time; save preserves samples and sections. |
| Screen off and lifecycle | Android power state, activity recreation and foreground recording service | The system becomes noninteractive, recording time advances, the same session survives watch-face navigation and activity recreation, and the workout returns after wake. |
| Permission denial | Real system dialog and runtime permission state | Required denial explains recovery without starting; permanent denial offers system app settings; system Location off cannot start an outdoor run. |
| Missing heart capability | Real emulator synthetic sensor provider and ExerciseClient capabilities | Heart permission stays granted, reported heart capability is absent, and the workout saves without invented heart samples. |
| Optional permissions | Actual revoked heart and notification permissions | A complete recording still saves; no heart samples are collected. |
| Mid-run revocation | Android process termination and durable archive recovery | Host revokes location after a committed checkpoint; a new process recovers exactly the committed sample count and distance. |
| Round-screen matrix | Production Compose UI through debug fixtures | 192dp/227dp, fonts 1.0/1.24/1.3: pause/resume, save/cancel, discard/cancel and a long plan title retain reachable controls with at least 40dp visible height. |
| Accessibility and rotary | Actual installed TalkBack service and rotary input injection | TalkBack is enabled and controls accept accessibility focus and activation; rotary input changes list position. |

The screen matrix uses the existing synthetic preview recorder so screenshots are repeatable. The workout and permission probes use the real platform recorder. Accessibility automation does not assess spoken pronunciation, human TalkBack gesture usability, contrast or every possible clipping case. Screenshots supplement assertions. Font 1.3 is a stress case, not a claim about every watch's maximum setting.

## Reproduce

Build `:app:assembleDebug :app:assembleDebugAndroidTest`, then install both APKs on an explicitly selected disposable Wear OS emulator. Set `ADB` if it is not on PATH.

```text
python tools/platform_probe.py --serial emulator-5554 --mode workout
python tools/platform_probe.py --serial emulator-5554 --mode permissions
python tools/platform_probe.py --serial emulator-5554 --mode capabilities
python tools/platform_probe.py --serial emulator-5554 --mode matrix
python tools/platform_probe.py --serial emulator-5554 --mode design
python tools/platform_probe.py --serial emulator-5554 --mode finish-write --font-scale 2.0
```

The normal workout and capability probes expect required and optional permissions granted. The capability probe requires an empty/default synthetic configuration, changes only heart capability, and restores that empty configuration afterward; it refuses to overwrite existing overrides. The permissions driver controls and restores runtime grants and denial flags. The matrix restores display overrides, font size and accessibility settings in a finally block. Do not run two device suites concurrently on the same emulator. The tests restore the downloaded plan and delete only recordings they created. Raw logs, JSON reports and screenshots are under `build/verification/platform` and remain local. Instrumentation's process exit code alone is not success: the driver requires its explicit JUnit pass result. Intentional permission-revocation process termination is checked separately.

`PlatformProbe` is excluded from the default correctness suite because it changes emulator settings and deliberately terminates a process. Run it for recording, lifecycle, permission and substantial UI changes; it need not run for every edit.

## Limits and later checks

Physical Samsung step 9 stays deferred. Synthetic data does not establish GPS accuracy, heart-rate accuracy, outdoor cue audibility, wet-touch usability or battery life. This pass does not run the later long-duration, phone-interruption or release-upgrade priorities. The missing-heart-capability probe is separate from the denied-permission probe. It covers one capability-absence case, not every sensor combination or manufacturer.

## Official guidance

- [Health Services synthetic data](https://developer.android.com/health-and-fitness/health-services/simulated-data): Wear OS 4+ synthetic data follows ExerciseClient lifecycle; sensor capability changes use the Studio Health Services Sensor Panel.
- [Android Studio sensor-panel implementation](https://android.googlesource.com/platform/tools/adt/idea/+/948a194/wear-whs/src/com/android/tools/idea/wearwhs/communication/ContentProviderDeviceManager.kt): source of the emulator-only synthetic provider query/update protocol. This is test tooling, not an application dependency or production API.
- [Active exercise data](https://developer.android.com/health-and-fitness/health-services/active-data): background data delivery and platform exercise lifecycle.
- [Always-on behavior](https://developer.android.com/training/wearables/always-on): ambient lifecycle.
- [Runtime permissions](https://developer.android.com/training/permissions/requesting): denial handling and user recovery.
- [Wear OS quality](https://developer.android.com/docs/quality-guidelines/wear-app-quality): round-display size coverage.
- [Wear accessibility](https://developer.android.com/training/wearables/accessibility): TalkBack, rotary input and touch targets.

## Regressions found

Required-permission denial formerly produced the generic “Permissions updated” message. The activity now explains required versus optional denial and routes a permanently denied required permission to system app settings on the next Start attempt. Denial history records actual denials, not every request, so an expired one-time grant is not automatically treated as permanent denial.

The running page formerly enabled scrolling only for enlarged fonts, leaving Pause clipped on the 192dp round screen at the default font. Scrolling now also handles small-screen overflow. The nested pager could move to totals while the pace page still needed scrolling. Paging now waits for the pace list to reach its end and finish scrolling, so a subsequent gesture can move to totals. See [VerticalPager's nested-scroll contract](https://developer.android.com/reference/kotlin/androidx/compose/foundation/pager/VerticalPager.composable).

Test development also exposed navigation assumptions: overscrolling before UI updates, cached accessibility nodes, and selecting a container that could no longer scroll forward. These failures were not counted as passes. Control checks retain the visible-height threshold and emit bounded traces/screenshots on failure.

## Verified result (2026-09-11)

180 JVM tests and 56 ordinary watch-emulator tests passed, with architecture, formatting, coverage reporting, builds and lint green. The opt-in pass completed normal and missing-heart-capability workouts, five permission/recovery cases, six size/font configurations and one TalkBack-enabled flow. Final APK smoke recording passed after the unused-import cleanup. Detailed measurements and APK hashes are in verification/platform-testing.json; raw logs/screenshots remain under build/verification/platform.

The matrix emitted 35 scene screenshots. Visual review included the smallest screen at font 1.3, running controls, save confirmation, long title and TalkBack paused controls. At enlarged fonts the page scrolls; all metrics are not expected to fit simultaneously. This is not a complete accessibility certification or physical-watch acceptance.

## Material design follow-up

The `design` mode checks metric target selection, native switch persistence and checked state, the labelled HR editor, visible account progress/cancellation, anchored Pause during overflow scrolling, and music playback/navigation at 192dp and 227dp with 130% text. Settings and display overrides are restored. Use it together with the base matrix for substantive theme/layout changes. See MATERIAL-DESIGN-REVIEW.md for the final review and evidence.

## API 30 minimum-version investigation

The app declares minSdk 30. A separate headless PaceWatchApi30 emulator now uses Google's system-images;android-30;android-wear;x86 revision 12 (Wear OS 3), at 454x454/320dpi, on emulator-5558. The existing API 37 watch and API 35 phone were left in place. The older avdmanager inferred an incorrect relative SDK path; the new AVD's image path was made absolute. Current app/test APKs install and all 68 ordinary Android tests pass. [Identified result](verification/api30-compatibility.json). This does not certify the complete supported range.

The first platform workout timed out on zero synthetic speed/distance. Unlike newer Wear emulators, Wear OS 3 requires explicitly enabling synthetic providers and starting an exercise broadcast. Following [Google's simulation guidance](https://developer.android.com/health-and-fitness/health-services/simulated-data), enable developer options, broadcast whs.USE_SYNTHETIC_PROVIDERS and whs.synthetic.user.START_RUNNING to com.google.android.wearable.healthservices, then run tools/platform_probe.py --serial emulator-5558 --mode workout. Cleanup broadcasts STOP_EXERCISE and USE_SENSOR_PROVIDERS and restores the previous developer setting. These setup commands are for the isolated emulator, not a physical device.

That setup delivered native distance, speed, heart and steps but the charging emulator remained on its watch face after sleep/wake. A controlled retry with dumpsys battery unplug (followed by battery reset in finally) passed pause/resume, noninteractive recording continuity, foreground return, watch-face return, recreation, manual section transition, durable save and positive saved distance. It then failed the unchanged Real callback samples persisted assertion. The full platform probe therefore remains FAILED. Determine why this older provider produces no accepted stored location points before making any compatibility claim; do not relax route-quality checks or remove the assertion to obtain a pass. Charging behavior remains a separately recorded limitation/investigation.

The initial failure output also exposed a Windows harness defect: ADB's UTF-8 word-joiner character in pace text could not be decoded as cp1252. platform_probe.py now decodes text output explicitly as UTF-8 while preserving byte mode for file pulls. The recovered first TestRunner log was verified to contain that character in valid UTF-8; subsequent failing instrumentation output is correctly persisted and reported. Raw ordinary output and all three trial logs remain in build/verification/api30. No production code changed in this investigation.

### API 30 location diagnosis

LegacyLocationProbe starts a bounded native ExerciseClient session using the same requested data types and production ingestExerciseMetrics conversion as the recorder. The API 30 synthetic provider emitted 51 update batches over 20 seconds, including ten locations. Every location had finite latitude, longitude and altitude but missing accuracy metadata. The adapter's existing missing-accuracy fallback is 51 metres; RunSession only accepts finite accuracy in 0..50 metres. Thus all ten locations were rejected while Health Services distance reached 41.84242271882561 metres. [Observed metadata and provenance](verification/api30-location-inspection.json). The diagnostic is excluded from ordinary suites and does not save a workout or contact Runna. Its successful completion is diagnostic evidence, not a full platform-workout pass.

The new SensorReplayTest.missingLocationAccuracyKeepsDistanceAndPaceWithoutInventingRouteQuality passes through actual SDK DataPointContainer objects and the production adapter. Three locations with absent accuracy create zero route points, while independent expectations remain 9m and 3m/s. A subsequent qualified fix is accepted at the exact expected timestamp with 12m and 5m accuracy. All seven native replay tests pass on API 30. No production quality threshold changed and no accuracy was fabricated.

The earlier full API 30 workout failure remains preserved. This observation describes the installed emulator's Health Services 0.21.24.524244904 synthetic provider; it does not prove every Wear OS 3 device omits accuracy. Further compatibility work must distinguish provider limitations and graceful missing-route behavior from a fully demonstrated GPS recording path. The diagnostic source hash and app APK are recorded; the first diagnostic's test-APK hash was not captured before the replay-test rebuild, and is explicitly marked unavailable. The separately executed replay APK is identified.


## Current API 30 compatibility contract

The earlier failures above are retained history. The current route policy represents unknown accuracy explicitly as null and omits unqualified coordinates while preserving native distance and speed. The API 30 matrix must first observe actual native location callbacks with absent accuracy and positive native distance; it cannot pass merely because no GPS points arrived.

With the current debug app and test APKs installed and permissions granted on the disposable Wear emulator, run:

```powershell
$env:ADB = 'C:/Users/Wilson/AppData/Local/RunnaWatchTools/platform-tools/adb.exe'
& 'C:/Users/Wilson/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe' tools/platform_probe.py --serial emulator-5558 --mode api30
```

This mode checks the actual SDK and installed APK hashes, refuses an existing recording service or battery override, enables Google's documented Wear OS 3 synthetic-provider protocol, and runs the provider diagnostic plus unplugged and plugged workout journeys. Results use separate timestamped directories under build/verification/platform/api30. Sensor, developer and battery overrides are restored; cleanup verifies no recording service remains.

The unknown-accuracy workout requires the truthful GPS status, positive native distance/current speed, zero invented route points, pause/resume, continued recording during a noninteractive interval, recreation, section change and durable save. The default workout retains its positive-route and automatic foreground-return assertions for qualified providers.

On this API 30 image, plugged sleep/wake launches the system ChargingActivity over the app. The plugged contract requires actual plugged power and charging/full status, verifies that exact activity owns current window focus, checks the ongoing recording notification, and invokes its real content PendingIntent to return to the same recording. It does not force the app over system UI or turn a background Activity launch into a product requirement. BatteryManager.isCharging lagged the reported plugged/charging state in a retained fixture failure; the gate uses the battery broadcast's plug and status fields instead.

This is a bounded emulator compatibility contract. Noninteractive continuity is measured directly; it does not by itself establish every ambient rendering callback, physical watch behavior, outdoor accuracy, or live Pace Insights. Optimized final runtime acceptance remains G1. The final three API 30 journeys, 19 API 30 replay/export cases and API 37 default control pass. [Results and source/artifact provenance](verification/api30-current.json) preserve the red failures and corrected fixture. No production behavior or category grade changed.

## Ordinary finish/save failure regression

`python tools/platform_probe.py --serial emulator-5554 --mode finish-write` uses the existing real-workout fixture and production UI. It rejects only the synthetic run's SQLite transition to ready, verifies readable failure guidance and retained samples, then removes the trigger and retries Finish & save. The fixture cleans up its trigger/run and restores the plan. Build/install the debug app and test APKs on an idle Wear emulator first; ADB selects the executable. [Executed normal-font result and limitations](verification/finish-write-retry.json).

## Ordinary finish-write recovery, 2026-10-09

The existing real-workout probe now captures the complete ordinary finish confirmation and stopped save-error page across bounded scroll positions. `finish-write --font-scale 1.3` and `2.0` restore the original font and write separate execution directories under `build/verification/platform/finish-write`. The native result reports the exact capture count for each scene; the driver fetches only those files and validates PNG signatures. No full matrix is implied by one mode. Read [B03 evidence](verification/b03-recording-controls.json) for the consent safety fix, final debug APK, enlarged UI inspection and still-open variants.
