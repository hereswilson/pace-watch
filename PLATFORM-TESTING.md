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
