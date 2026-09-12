# Native replay memory acceptance

Criteria before measurement: on the Wear emulator, replay six simulated hours at 1 Hz through the production Health Services adapter, recorder owner, incremental journal and a private SQLite database, committing every five samples. Preserve exact distance and all GPS/heart/cadence samples. This is accelerated simulated duration, not six hours of wall-clock running.

After a one-hour warm-up, managed heap growth at hours two through six must remain within 8 MiB of the one-hour post-GC observation. Buffered entries must never exceed 4,096. Mean adapter execution must remain below 1 ms per simulated second, and process-wide allocation must remain below 64 KiB per simulated second. These are initial local regression budgets, not Samsung battery or latency promises. The allocation budget includes fixture/SQLite/instrumentation work; timing measures only adapter work.

For unacknowledged storage, fill through native batches until the entry guard stops recording. Then deliver 100,000 more batches: distance and sample counts must stay sealed, and post-GC managed heap growth must stay below 8 MiB. This measures retention when persistence makes no progress; prior SQLite fault tests establish actual write-failure handling separately.

Use a non-debuggable release build with the same release settings as the app, locally signed solely for emulator instrumentation. Confirm the runtime debuggable flag is off. Preserve normal release signing defaults when the opt-in property is absent. ART allocation statistics are approximate and process-wide; see [Android Debug API](https://developer.android.com/reference/android/os/Debug#getRuntimeStat(java.lang.String)). Report raw observations and limitations, and do not silently raise a failed budget.

## Reproduction and scope

### Full-buffer extension: budgets before measurement

After the existing native replay warms the adapter/journal, measure post-GC managed heap before filling a new session with unacknowledged native batches and after the guard seals it. The incremental retained cost must be at most 8 MiB. Keep the sealed session alive while capturing its full pending checkpoint: the additional post-GC retained cost must be at most 8 MiB, and process-wide allocation during that capture at most 16 MiB. Verify detached row count equals accepted GPS + heart + cadence counts, and keep the detached checkpoint live through the post-stop measurement. Run three release repetitions without raising failed limits.

These are local regression budgets for the existing 4,096-entry cap, not a total heap cap or a peak RSS measurement. Incoming oversized SDK containers, transient GC peaks, native memory and full-run export remain outside this extension. Final results follow below.

The first three observations exposed a measurement confound: `RunBiometrics.summary` compacts its prefix history during checkpoint capture, reducing retained entries from 4,092 to 2,554. Its 184–188 KiB net heap increase therefore was not the standalone checkpoint size. The final harness records entries before compaction, measures the first capture's allocations, releases that temporary capture, then measures an identical detached checkpoint against the post-compaction session baseline. It verifies identical row counts and keeps both the final checkpoint and session live through post-stop observations. Original limits remain unchanged.

Build with `build.ps1 -Tasks 'spotlessApply','-PlocalReleaseProbe',':app:assembleRelease',':app:assembleReleaseAndroidTest'`. Set `ADB` and run `tools/memory_probe.py --serial emulator-5554` with the configured Python. It refuses physical/non-Wear targets, installs both release APKs with the local test key and runs three separate instrumentation processes. The test checks the actual runtime debuggable flag. Without the property, normal debug instrumentation and release signing defaults remain unchanged. Those historical measurements used an unminified release. The current app enables R8, and its original in-process instrumentation runner fails before executing tests. The independent optimized-release host in [RELEASE-TESTING.md](RELEASE-TESTING.md) does not execute this internal memory fixture. These results therefore do not certify current optimized-release memory acceptance.

Each test creates and deletes a uniquely named database/cache fixture, preserving the application's account, plans and saved recordings. Reports are sent through instrumentation status (no debug-only run-as access) and retained with the release APK hash under `build/verification/memory`. No network or account is needed. Android's testing runtime shares the measured process, so the numbers include its overhead. Post-GC observations are retention measurements, not peak heap or proof that GC always occurs on demand. UI, service lifecycle, actual sensors, export peak memory, and wall-clock battery/thermal endurance remain separate checks.

The initial harness omitted RunService's section-advancement stage, which also prunes time-indexed metrics, and hit the entry guard. The corrected sequence ingests native metrics, advances sections, captures the incremental journal, commits on IO and acknowledges on the recorder owner. This fixture failure was not reported as a production leak; the original budgets are unchanged.

## Prior native replay result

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

Machine-readable raw observations, fixed budgets and APK identity: [native-memory.json](verification/native-memory.json). That baseline established the stated replay retention/allocation criteria. The incremental full-buffer cost is now measured by the extension below. Peak allocation during incoming batches/export, startup/frame timing, UI workloads and six hours of real-time service scheduling remain separate.

## Full-buffer final result

Three corrected repetitions pass on the current non-debuggable API 37 Wear emulator release. Production code is unchanged from 5786596. The test-only extension builds and passes release lint/formatting; no full JVM suite rerun was needed for this measurement change.

| Observation | Three repetitions | Declared limit |
| --- | --- | --- |
| Filling the buffer, retained managed bytes | 640 KiB each | 8 MiB |
| Detached checkpoint against compacted-session baseline | 244–248 KiB | 8 MiB |
| Allocations during the first checkpoint capture | 1,760 KiB each | 16 MiB |
| Entries when the buffer seals / after summary compaction | 4,092 / 2,554 | 4,096 before compaction |
| Detached sample rows | 2,310 each; accepted GPS + heart + cadence | Exact count equality |
| Heap growth after 100,000 post-stop calls, checkpoint retained | 4 KiB each | 8 MiB |

The six-hour replay assertions also pass again: exact 64,800 metres, moving time and 21,600 SQLite rows per sensor kind. Mean adapter time is 28.1–29.3 microseconds and post-warm-up heap growth 12 KiB. The buffer seals at simulated second 771; subsequent attempts cannot change its accepted distance or GPS/heart counts. The measurement correction prevents summary compaction from hiding checkpoint retention, and temporary capture objects are released before the detached-size baseline.

[Full observations, fixed budgets and APK identities](verification/full-buffer-memory.json). This closes the incremental retained-buffer/checkpoint byte-cost criterion. It does not close process peak memory, incoming-container size, export peaks, physical-device memory or battery acceptance. No new cache, thread, process or production data structure was needed for this workload.

## Current optimized-release diagnostic workload

Before collecting the controlled baseline, run tools/review_optimized_recording.py --memory for three separate cold-process journeys: ready, native synthetic free-run recording, save, force-stop, and history summary reopen. Retain the APK hash, device fingerprint, each process ID, raw /proc/PID/status and dumpsys meminfo at ready/running/saved/reopened checkpoints. The recording PID must remain stable through save and change after restart. Existing pace, positive distance, service-stop and persisted-summary assertions still apply. Do not combine memory inspection with frame acceptance.

These are diagnostic baseline observations, with no newly claimed pass/fail memory budget. VmHWM is the kernel-reported RSS high-water counter, explicitly approximate in the [Linux proc documentation](https://man7.org/linux/man-pages/man5/proc_pid_status.5.html); VmPeak is virtual address space and is not RAM consumption. [Android dumpsys](https://developer.android.com/tools/dumpsys) provides PSS/RSS snapshots, which do not establish peak PSS between checkpoints. No forced GC or in-process test runner is involved. Process restarts prevent comparing high-water counters as one continuous allocation history.

Counter discovery previously observed 170,916 KiB VmHWM in an uncontrolled already-open summary process. That observation is not a cold baseline or acceptance limit. This short workload excludes six-hour replay/export, incoming oversized containers, populated history/route UI, cold storage, and physical battery/thermal behavior. P2 stays open until its broader workloads and explicit justified budgets are demonstrated.

### Current baseline observations

Three complete optimized-release journeys pass the existing recording/save/restart/reopen assertions on the same installed non-debuggable APK. Recording-process RSS high-water reports are 177,904 / 177,832 / 177,792 KiB; increases from ready through saved are 4,512 / 8,292 / 8,616 KiB. All checkpoint PSS observations range from 28,119 to 33,025 KiB. These counters measure different things and must not be compared as interchangeable heap measurements.

The first capture failed before recording because the parser did not accept ADB's CRLF line endings. Its raw output and failed report remain retained. Eight targeted parser/process fixtures pass after correction, and combined memory/frame invocation is rejected before ADB access. The installed APK hash matches all three reports; package flags are non-debuggable and no RunService remains. App production source and APK are unchanged, so no application rebuild or full-suite rerun was warranted for this diagnostic tooling change.

[Current baseline, exact artifacts, raw-file hashes and scope](verification/optimized-memory-baseline.json). The retained history population was not counted or controlled; no large-history claim follows. No memory grade or budget is raised. Next P2 work must establish a supported repeatable populated-history/long-recording fixture for the optimized app and measure route/export/transient memory under that workload; the internal runner limitation is still unresolved. P1's untraced frame failure also remains open.
