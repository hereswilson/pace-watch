# Release frame acceptance

Before the controlled workload: use the current non-debuggable release on the Wear emulator. Open Settings, establish that a swipe moves content, perform two warm-up gesture pairs, reset gfxinfo, then execute ten up/down swipe pairs. Repeat three times without changing system performance settings or app preferences. Require at least 100 rendered frames per repetition, p95 frame time at most 34 ms, and reported janky-frame proportion at most 10%. These are initial emulator regression budgets; they are not a claim of consistently meeting a physical display's refresh deadline.

Use Android's rendering report rather than subjective inspection: [slow rendering guidance](https://developer.android.com/topic/performance/vitals/render). Save raw gfxinfo/framestats and original thresholds even if they fail. Launch/first-display frames are excluded by resetting after setup. This covers Settings scrolling only; active-run paging, large history, phone UI and fully loaded readiness remain separate. The app currently has no explicit full-draw readiness signal, so the prior initial-display benchmark must not be presented as TTFD.

## Result

Three controlled release repetitions passed on the API 37 Wear emulator (498×498, density 340, font 1.0):

| Repetition | Rendered frames | Janky frames | Janky proportion | p95 |
| --- | --- | --- | --- | --- |
| 1 | 545 | 8 | 1.47% | 24 ms |
| 2 | 534 | 6 | 1.12% | 18 ms |
| 3 | 537 | 6 | 1.12% | 18 ms |

The installed APK hash matches the release startup benchmark. No production changes or performance-setting adjustments were needed. The initial harness failed while decoding Android's UTF-8 UI output with Windows' default encoding, before any measured workload; explicit UTF-8 corrected that harness error. All three measured runs retain the original budget.

With the release APK installed, set `ADB` and run `tools/frame_probe.py --serial emulator-5554`. It refuses physical/non-Wear/debuggable targets and an existing recording/preparation service. It locates Settings from observed UI labels, verifies content movement, warms up, then resets frame statistics before each workload. Temporary UI XML is read in memory and removed; only graphics counters are retained. It does not press preference toggles. Raw frame reports are under `build/verification/frames`; [frames.json](verification/frames.json) contains the scoped results and installed APK identity.

These measurements do not imply every frame meets the display deadline, nor certify running-screen cadence, route rendering, full-readiness latency or physical Samsung smoothness. Those remaining workloads must be measured separately. The emulator is left on Settings.
