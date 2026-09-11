> Historical first performance pass. The full-JSON limitations and proposed follow-ups below are superseded by the completed [incremental storage migration](STORAGE-MIGRATION.md), which includes current measurements and validation.

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


# Performance pass — September 10, 2026

## Findings and implemented changes

The largest measured hot paths were repeated biometric aggregation and full-recording checkpoint encoding/writes. The recorder originally scanned all HR/cadence samples for every one-second UI snapshot, repeatedly traversing the pause timeline for each sample. It also encoded and synchronously wrote the entire recording on each sensor update, including two fsync calls.

Biometric summaries now cache only intervals closed by the next sample. New samples extend the aggregate; the final sample remains provisional so late batches can correctly shorten its contribution. Pause/resume/finish revisions and time-rewinding queries invalidate the cache. Capability and zone inputs are copied on construction. This adds constant-size aggregate state, not a second copy of the sample history. Tests compare cached results with full scans across pause/resume, missing readings, delayed samples, and historical queries; a work-count assertion ensures steady updates do not rescan 10,000 old samples.

RecordingPersistence now sends detached immutable strings to Dispatchers.IO. One periodic write may be in flight; updates rejected by the gate do not even encode a snapshot. The normal checkpoint gate is five seconds. Explicit pause/resume/lap checkpoints bypass that throttle and await disk completion. Finish and discard block new periodic requests, wait for the prior write, then commit or delete. Final-save failure leaves the prior checkpoint and permits retry. This avoids both unbounded worker queues and old checkpoints reappearing after a terminal operation.

The mutable RunSession and sensor calculations retain one owner thread. No mutable JSON arrays or sample lists are sent to an I/O worker. The UI remains driven by immutable snapshots through the existing architecture boundaries. Initial plan/recovery file access also moved to Dispatchers.IO.

## Comparative measurements

Desktop JVM diagnostics, not Samsung watch timings. Fixture: 1 Hz HR/cadence/GPS, a ten-second pause every five minutes, 15/60/180-minute runs. Five warmups precede median measurements: 21 UI snapshots, 11 envelope encodes and 5 checkpoints. The full checkpoint number includes encoding and local Windows disk I/O. Cache measurements are for repeated, warmed snapshots; initial scans and timeline invalidation still cost more.

| Run length | UI snapshot before | UI snapshot after | Full checkpoint before | Full checkpoint after |
|---|---:|---:|---:|---:|
| 15 minutes | 1.21 ms | 0.014 ms | 8.76 ms | 10.02 ms |
| 60 minutes | 1.87 ms | 0.018 ms | 17.68 ms | 16.50 ms |
| 180 minutes | 12.31 ms | 0.010 ms | 62.86 ms | 40.83 ms |

The snapshot improvement is substantial. Disk timing is noisy, and no disk speedup is claimed for short runs. The persistence scheduling improvement is that disk work no longer blocks the main thread and periodic writes occur at most once per five seconds, rather than on every sensor callback. For 1 Hz callbacks, the periodic request ceiling falls from 3,600 to 720 per hour; explicit commands may add writes.

Raw values: `performance/before.csv` and `performance/after.csv`. The three-hour JSON envelope is approximately 1.63 MB. It still takes about 45 ms to encode on this computer. Encoding remains on the recorder thread to obtain a safe detached snapshot, so this is the remaining main-thread hot spot. Moving disk writes does not solve that CPU cost.

## Data structures, algorithms and patterns reviewed

| Area | Assessment / action |
|---|---|
| Current pace smoothing and distance totals | Constant-time incremental calculations and constant-size state; retained. More threads would not help these small operations. |
| Biometric aggregation | Was approximately O(samples × pause events) each refresh. Cached prefix makes steady work depend on new/tail samples and the pause timeline. A timeline change still causes a full rebuild. |
| Sample collections | Array-backed append-only lists fit chronological ingestion and sequential scans. Linked lists or per-sample tasks would add allocation/coordination costs. Retained samples still consume O(run length) memory. |
| Sensor batch sorting | O(batch size × log batch size), retained to preserve timestamp order and handle batched data safely. No evidence this dominates. |
| Checkpoint persistence | Bounded worker, immutable inputs, explicit terminal ordering. Full snapshots still have O(recording size) encoding and write cost. |
| UI | One-second snapshot cadence, not frame-rate sensor polling; lifecycle-aware collection. No new blanket UI cache. End-to-end watch frame timing is still unmeasured. |
| Saved-run history | Parses full recordings, so work grows with total archived bytes; runs on I/O dispatcher but can delay the list. A persisted summary index and lazy list are the next candidates for large archives. This path has not been benchmarked in this pass. |
| Authentication/network | Already in I/O repositories and outside the recording hot path. No new credential/network cache. |
| Timers and wake locks | Existing timed-section wake lock supports section cues with the display off. Retained; its battery cost needs physical-device measurement. |

## Caching / threads / processes

Caching is justified for completed biometric intervals with precise invalidation. A broad cache of live pace, GPS readiness, or account state risks stale guidance and adds invalidation work.

Background I/O is justified for files and network. The shared coroutine dispatcher is sufficient; no dedicated thread pool or process was added. Single-owner recorder state prevents races among pause, incoming batches, section advancement and save. Multiple processes would add IPC, memory and lifecycle costs without fixing repeated work or whole-history serialization.

For longer runs, the next larger change is an append-only recording journal or a database with incremental inserts, then one streaming export at finish. That would address full-history encoding and repeated whole-file rewrites. It deserves its own crash/recovery and payload-equivalence tests rather than a serializer shortcut during this pass. A saved-run summary index can be tackled independently when archive latency is measured.

## Validation and practical limits

48 tests pass (including the comparative diagnostic), and Android lint reports zero errors. New checks cover bounded pending work, save/discard ordering, detached snapshots, retry after final-save failure, aggregate equivalence and bounded aggregate work. Emulator smoke checks pass for pause/resume/save and supported/stale/unsupported biometric displays. The emulator uses fixture dependencies; service I/O ordering is covered by controlled-dispatcher tests, not by a real sensor workout.

Periodic checkpoints now have a five-second request gate. Crash recovery can lag by that interval plus sensor delivery and write latency; slower storage can extend the gap because pending work is bounded. Explicit commands still await completion. This is a deliberate durability/throughput tradeoff, not a guarantee of at most five seconds of data loss.

Physical Samsung CPU/frame timing, battery, thermal behavior, GPS and speech under load remain unmeasured. No physical watch was connected during this pass. Only the emulator received an APK.

Reproduce: `./build.ps1 -Tasks assembleDebug,testDebugUnitTest,lintDebug`; the diagnostic writes `performance/latest.csv`. Use `testDebugUnitTest --rerun-tasks` through Gradle when a fresh diagnostic is needed and tests are otherwise up to date. Then run `review_biometrics.py` against the emulator. Real-device follow-up should measure cold/warm startup, frame-time traces during a long run, memory growth, checkpoint stalls, and screen-off battery use.

Google guidance: [main-safe coroutine work and I/O dispatch](https://developer.android.com/kotlin/coroutines/coroutines-best-practices), [performance measurement tools](https://developer.android.com/topic/performance/measuring-performance), and [physical-device performance testing](https://developer.android.com/training/testing/instrumented-tests/performance).
