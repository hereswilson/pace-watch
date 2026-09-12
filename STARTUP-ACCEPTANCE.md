# Release startup acceptance

Before measurement: ten cold-process launches of the normal MainActivity on the Wear emulator must have median time to initial display at most 1,500 ms, nearest-rank p90 at most 2,500 ms, and no sample above 3,000 ms. Every observation must report success and a cold launch. These are initial local software regression limits, not Samsung performance promises. Retain all ten samples, including the first; do not discard a slow result or raise the budget to make it pass.

Use the non-debuggable release APK built with the existing opt-in local signing property. Refuse physical/non-Wear targets and refuse to begin if RunService is already present. Preserve app data and system settings. Force-stop only the app between these controlled launches; never clear data or caches. This measures cold app processes with the emulator/OS and filesystem caches already running, not cold device boot or first-ever installation.

Android documents `am start -S -W` for time-to-initial-display measurement: [startup time guidance](https://developer.android.com/topic/performance/vitals/launch-time). Initial display is distinct from fully loaded/interactable content and frame smoothness. Those remain separate acceptance requirements. Record the APK hash, emulator identity, per-launch output, medians and tail values. Avoid recording UI/account contents or changing credentials.

## Result and reproduction

All ten observations passed on API 37 `sdk_gwear_x86_64`, 498×498 pixels, density 340, font scale 1.0. Median: 617 ms; nearest-rank p90: 638 ms; maximum: 668 ms. Every launch reported COLD and success. The installed application was verified non-debuggable. The current release build and its release-vital lint passed before measurement. No production optimization, cache, thread or dependency change was needed.

Build `build.ps1 -Tasks '-PlocalReleaseProbe',':app:assembleRelease'`, set `ADB`, then run `tools/startup_probe.py --serial emulator-5554` with the configured Python. It records raw activity-manager output under `build/verification/startup`; [startup.json](verification/startup.json) retains all samples, the original budgets and the APK identity.

This is a ten-sample local regression baseline with the emulator's preserved app data. It does not establish a population percentile, a controlled large-history workload, fully loaded content, frame smoothness, first-install/boot cost, or physical Samsung responsiveness. No system performance settings or app data were cleared. The emulator is left on the normal app screen with the release build installed.

Loaded-content reporting criterion (before implementation): do not report successful readiness until the local overview has supplied preferences and selected workout. A suspended load must remain unready; a failed load must expose its error without reporting successful readiness. Use the existing AndroidX ReportDrawnWhen API, independent of background upload/network completion. Initial-display timings remain a separate metric; loaded-content timing acceptance still requires a measured release harness.

### Local-content reporting implemented

UiState now starts with localContentReady=false. A successful overview load updates saved preferences, selected workout and readiness together; failed loads retain the existing error path without falsely reporting ready. MainActivity uses the existing AndroidX ReportDrawnWhen API and also waits until local work is idle. Background network/upload work does not define local startup readiness. [AndroidX source](https://android.googlesource.com/platform/frameworks/support/+/HEAD/activity/activity-compose/src/main/java/androidx/activity/compose/ReportDrawn.kt).

TDD evidence: two new tests first failed compilation on the missing readiness contract. After implementation, all 35 PresentationTest cases passed, including suspended-load/default-preference and failed-storage expectations. Release build, formatting and lint passed. Ten guarded cold-process emulator launches passed the unchanged initial-display budgets (median 262.5 ms, p90 272 ms, maximum 441 ms). ActivityTaskManager emitted ten fully-drawn events at 249-475 ms. [APK identity, initial-display samples and separately labeled fully-drawn observations](verification/startup-content-reporting.json).

This is reporting-wiring evidence, not closure of loaded-content performance acceptance. The host probe still needs to correlate each fully-drawn event with its launch, reject missing/stale events, and apply a declared budget before measurement. Large-history, cold filesystem IO and final milestone gates remain open. No physical watch was used. No full-suite rerun is claimed for this increment.

### Fully-drawn timing gate (declared before this measurement)

Apply the existing startup limits to local loaded content as well: ten cold-process launches, median <=1500 ms, nearest-rank p90 <=2500 ms, maximum <=3000 ms. Retain all samples. Force-stop the idle app before taking the log baseline, then accept exactly one new fully-drawn event for MainActivity after each successful cold launch. Missing, ambiguous, malformed or pre-baseline events cannot pass. Do not clear device logs or app data. The host stores only matching app startup timing lines. These limits cover the preserved local overview workload; large-history and cold filesystem IO remain distinct obligations.

The fully-drawn host gate now passes on the preserved-data Wear emulator: initial display median/p90/max 261.5/282/444 ms; local content fully drawn 276/302/479 ms. [All ten samples, declared limits and release APK identity](verification/startup-fully-drawn.json). Every launch reported COLD/success and supplied exactly one new matching timing event. Raw matching timing lines remain under build/verification/startup/fully-drawn-1.txt through fully-drawn-10.txt. Device logs were not cleared and unrelated log lines were not saved.

Four runnable parser tests (`python tools/test_startup_metrics.py`) cover stale/missing/other-activity exclusion, fresh-event selection, ambiguous/malformed rejection and exact sample count/tail retention. The actual emulator execution exercised host polling and the combined initial/fully-drawn budget check. The default startup command now enforces both metrics. This closes the preserved-local-overview startup baseline; large-history UI, cold filesystem IO and final release consolidation remain open. No production change in this tooling increment, and no additional full application suite is claimed.
