# Native replay memory acceptance

Criteria before measurement: on the Wear emulator, replay six simulated hours at 1 Hz through the production Health Services adapter, recorder owner, incremental journal and a private SQLite database, committing every five samples. Preserve exact distance and all GPS/heart/cadence samples. This is accelerated simulated duration, not six hours of wall-clock running.

After a one-hour warm-up, managed heap growth at hours two through six must remain within 8 MiB of the one-hour post-GC observation. Buffered entries must never exceed 4,096. Mean adapter execution must remain below 1 ms per simulated second, and process-wide allocation must remain below 64 KiB per simulated second. These are initial local regression budgets, not Samsung battery or latency promises. The allocation budget includes fixture/SQLite/instrumentation work; timing measures only adapter work.

For unacknowledged storage, fill through native batches until the entry guard stops recording. Then deliver 100,000 more batches: distance and sample counts must stay sealed, and post-GC managed heap growth must stay below 8 MiB. This measures retention when persistence makes no progress; prior SQLite fault tests establish actual write-failure handling separately.

Use a non-debuggable release build with the same release settings as the app, locally signed solely for emulator instrumentation. Confirm the runtime debuggable flag is off. Preserve normal release signing defaults when the opt-in property is absent. ART allocation statistics are approximate and process-wide; see [Android Debug API](https://developer.android.com/reference/android/os/Debug#getRuntimeStat(java.lang.String)). Report raw observations and limitations, and do not silently raise a failed budget.

## Reproduction and scope

Build with `build.ps1 -Tasks 'spotlessApply','-PlocalReleaseProbe',':app:assembleRelease',':app:assembleReleaseAndroidTest'`. Set `ADB` and run `tools/memory_probe.py --serial emulator-5554` with the configured Python. It refuses physical/non-Wear targets, installs both release APKs with the local test key and runs three separate instrumentation processes. The test checks the actual runtime debuggable flag. Without the property, normal debug instrumentation and release signing defaults remain unchanged. Current release settings do not enable R8 minification; this measures that existing release configuration.

Each test creates and deletes a uniquely named database/cache fixture, preserving the application's account, plans and saved recordings. Reports are sent through instrumentation status (no debug-only run-as access) and retained with the release APK hash under `build/verification/memory`. No network or account is needed. Android's testing runtime shares the measured process, so the numbers include its overhead. Post-GC observations are retention measurements, not peak heap or proof that GC always occurs on demand. UI, service lifecycle, actual sensors, export peak memory, and wall-clock battery/thermal endurance remain separate checks.

The initial harness omitted RunService's section-advancement stage, which also prunes time-indexed metrics, and hit the entry guard. The corrected sequence ingests native metrics, advances sections, captures the incremental journal, commits on IO and acknowledges on the recorder owner. This fixture failure was not reported as a production leak; the original budgets are unchanged.

## Verified result

Three final repetitions passed on API 37 `sdk_gwear_x86_64`, with the runtime debuggable flag off. Each preserved 64,800 metres, 21,600,000 moving milliseconds and 21,600 actual SQLite rows for each of GPS, heart rate and cadence. Row counts were queried directly, independently of recording summary counters.

| Observation | Final repetitions | Original limit |
| --- | --- | --- |
| Maximum heap growth after first simulated hour | 12 KiB each | 8 MiB |
| Mean native adapter time | 25.3–26.9 microseconds | 1,000 microseconds |
| Process allocations per simulated second | 14.4–14.8 KiB | 64 KiB |
| Maximum normal retained entries | 269 | 4,096 |
| Retained entries at no-acknowledgment stop | 4,092 | 4,096 |
| Heap growth after 100,000 post-stop calls | 0–4 KiB | 8 MiB |

The no-acknowledgment fixture sealed at second 771; distance and counts remained unchanged afterward. Release build/test compilation, release lint, formatting and the ordinary debug build configuration checks passed. No production threading, cache or data-structure change was needed. The host parser was corrected to accept Android's inline instrumentation-status formatting; an initial successful assertion run was rejected by that parser and was not counted among the final three repetitions.

Machine-readable raw observations, fixed budgets and APK identity: [native-memory.json](verification/native-memory.json). These results establish the stated replay retention/allocation criteria. They do not measure the incremental byte cost of filling the buffer, peak allocation during incoming batches/export, startup/frame timing, UI workloads, or six hours of real-time service scheduling. Those remain open in the wider acceptance goal.
