# Release frame acceptance

Before the controlled workload: use the current non-debuggable release on the Wear emulator. Open Settings, establish that a swipe moves content, perform two warm-up gesture pairs, reset gfxinfo, then execute ten up/down swipe pairs. Repeat three times without changing system performance settings or app preferences. Require at least 100 rendered frames per repetition, p95 frame time at most 34 ms, and reported janky-frame proportion at most 10%. These are initial emulator regression budgets; they are not a claim of consistently meeting a physical display's refresh deadline.

Use Android's rendering report rather than subjective inspection: [slow rendering guidance](https://developer.android.com/topic/performance/vitals/render). Save raw gfxinfo/framestats and original thresholds even if they fail. Launch/first-display frames are excluded by resetting after setup. This covers Settings scrolling only; active-run paging, large history, phone UI and fully loaded readiness remain separate. The app currently has no explicit full-draw readiness signal, so the prior initial-display benchmark must not be presented as TTFD.

## Active-run extension: criteria before measurement

Use the native synthetic workout fixture on the non-debuggable release emulator. Confirm live distance/speed and the timed section transition, demonstrate navigation to RUN TOTALS and back to SECTION AVERAGE, then warm up two vertical gesture pairs. Reset gfxinfo and perform ten 400 ms up/down pairs per repetition, three repetitions. Keep the existing 100-frame minimum, p95 <=34 ms and jank <=10% limits. Recording ID must stay unchanged, moving time must advance, and distance cannot decrease. Save raw counters through instrumentation status, avoiding debug-only file access. This is a single long distance section with normal metric updates, not every running state or physical-device timing.

### Active-run result: failed, not resolved

The first workload reported 26.9–35.1% jank at 18 ms p95. A fresh external Settings control still passed at about 1.1%. To check the test harness, the final probe also measured Settings in the same instrumentation process and input path before starting the recording. That matched control passes; the active-run failure persists:

| Workload | Frames per repetition | Reported jank | p95 |
| --- | --- | --- | --- |
| Instrumented Settings control | 518–522 | 0–0.19% | 25 ms |
| Active running gestures | 246–260 | 34.23–43.50% | 18 ms |

The running ID stayed unchanged, the moving clock advanced 8–9 seconds per repetition, and distance did not decrease. Recording correctness during the gestures passes; the frame criterion fails. Do not replace the current jank metric with the legacy metric or raise the 10% limit.

Retained framestats samples (118–119 per report, not every counted frame) show median deadlines of 16.7 ms while running versus 33.3 ms in Settings. Running CPU submission p95 is about 5.3–6.0 ms, while time from submission to GPU completion reaches about 15 ms at p95. These observations narrow the investigation toward rendering/scheduling; they do not prove the underlying cause or physical-watch behavior. A rendering trace and targeted experiments remain required before choosing a production change.

The matched-control fixture initially used the wrong Settings exit label (Back); observed UI showed Done, and the corrected final run completed all six workloads. Release test compilation, formatting and lint pass. No production code changed. [Failed acceptance and full control/stage data](verification/running-frames.json).

Reproduce with the current release APKs and `tools/running_frame_probe.py --serial emulator-5554`. The script deliberately exits nonzero while the original running budget fails; the opt-in benchmark is excluded from the ordinary suite. Raw frame data and instrumentation output are under `build/verification/running-frames`. `tools/frame_breakdown.py` compares retained samples from running, instrumented Settings and the fresh external Settings control. The fixture restores the plan and removes its synthetic recording.

## Prior Settings result

Three controlled release repetitions passed on the API 37 Wear emulator (498×498, density 340, font 1.0):

| Repetition | Rendered frames | Janky frames | Janky proportion | p95 |
| --- | --- | --- | --- | --- |
| 1 | 545 | 8 | 1.47% | 24 ms |
| 2 | 534 | 6 | 1.12% | 18 ms |
| 3 | 537 | 6 | 1.12% | 18 ms |

The installed APK hash matches the release startup benchmark. No production changes or performance-setting adjustments were needed. The initial harness failed while decoding Android's UTF-8 UI output with Windows' default encoding, before any measured workload; explicit UTF-8 corrected that harness error. All three measured runs retain the original budget.

With the release APK installed, set `ADB` and run `tools/frame_probe.py --serial emulator-5554`. It refuses physical/non-Wear/debuggable targets and an existing recording/preparation service. It locates Settings from observed UI labels, verifies content movement, warms up, then resets frame statistics before each workload. Temporary UI XML is read in memory and removed; only graphics counters are retained. It does not press preference toggles. Raw frame reports are under `build/verification/frames`; [frames.json](verification/frames.json) contains the scoped results and installed APK identity.

These measurements do not imply every frame meets the display deadline, nor certify running-screen cadence, route rendering, full-readiness latency or physical Samsung smoothness. Those remaining workloads must be measured separately. The emulator is left on Settings.
