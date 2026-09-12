# Release startup acceptance

Before measurement: ten cold-process launches of the normal MainActivity on the Wear emulator must have median time to initial display at most 1,500 ms, nearest-rank p90 at most 2,500 ms, and no sample above 3,000 ms. Every observation must report success and a cold launch. These are initial local software regression limits, not Samsung performance promises. Retain all ten samples, including the first; do not discard a slow result or raise the budget to make it pass.

Use the non-debuggable release APK built with the existing opt-in local signing property. Refuse physical/non-Wear targets and refuse to begin if RunService is already present. Preserve app data and system settings. Force-stop only the app between these controlled launches; never clear data or caches. This measures cold app processes with the emulator/OS and filesystem caches already running, not cold device boot or first-ever installation.

Android documents `am start -S -W` for time-to-initial-display measurement: [startup time guidance](https://developer.android.com/topic/performance/vitals/launch-time). Initial display is distinct from fully loaded/interactable content and frame smoothness. Those remain separate acceptance requirements. Record the APK hash, emulator identity, per-launch output, medians and tail values. Avoid recording UI/account contents or changing credentials.

## Result and reproduction

All ten observations passed on API 37 `sdk_gwear_x86_64`, 498×498 pixels, density 340, font scale 1.0. Median: 617 ms; nearest-rank p90: 638 ms; maximum: 668 ms. Every launch reported COLD and success. The installed application was verified non-debuggable. The current release build and its release-vital lint passed before measurement. No production optimization, cache, thread or dependency change was needed.

Build `build.ps1 -Tasks '-PlocalReleaseProbe',':app:assembleRelease'`, set `ADB`, then run `tools/startup_probe.py --serial emulator-5554` with the configured Python. It records raw activity-manager output under `build/verification/startup`; [startup.json](verification/startup.json) retains all samples, the original budgets and the APK identity.

This is a ten-sample local regression baseline with the emulator's preserved app data. It does not establish a population percentile, a controlled large-history workload, fully loaded content, frame smoothness, first-install/boot cost, or physical Samsung responsiveness. No system performance settings or app data were cleared. The emulator is left on the normal app screen with the release build installed.
