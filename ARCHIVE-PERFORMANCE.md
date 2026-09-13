# Archive performance acceptance

Budgets declared before measurement: on the non-debuggable Wear emulator release, populate 10,000 synthetic metadata rows alongside the existing six-hour replay recording. Time the production archive history API for 50-row pages at offsets 0, 5,000 and 9,951 (five observations each), requiring each at most 250 ms and exact independent ID ordering. The page beyond all 10,001 rows must be empty. This is a populated, warm-database workload, not first-install or cold-storage startup.

Rebuild the six-hour recording's atomic JSON export from SQLite through `RecordingArchive.recover`, then generate TCX through `exportTcx`. Each complete operation must take at most five seconds and allocate at most 256 MiB process-wide. Allocation totals measure churn, not live/peak memory. Independently stream-parse JSON waypoint/heart array counts and TCX Trackpoint counts against the known 21,600 samples per kind. The metadata-only catalog rows are listing fixtures, not full recordings available for route/export use.

Run three separate release instrumentation repetitions via the existing memory runner, keeping the private database/cache fixture and all existing replay assertions. No account, real history, physical watch or production database is used. The UI frame/rendering cost, route preview, cold IO, native/peak memory and physical latency remain separate. Do not raise failed limits silently.

## Historical unminified-release result

These results predate R8 optimization. The current internal release test runner fails at startup; the separate black-box release host does not run this archive fixture. Current optimized-release archive acceptance remains pending under P2.

All three historical release repetitions pass on API 37 `sdk_gwear_x86_64`, with runtime debuggable off. Production code is unchanged from 5786596. Release test compilation, lint and formatting pass; no full JVM rerun was needed for this test-only extension.

| Operation | Observed range | Declared limit |
| --- | --- | --- |
| 50-row history page; 45 total observations | 13.7–24.1 ms | 250 ms each |
| Atomic JSON rebuild of six-hour recording | 321–355 ms | 5,000 ms |
| TCX export of six-hour recording | 324–349 ms | 5,000 ms |
| JSON process allocation during export | 41.9–42.0 MiB | 256 MiB |
| TCX process allocation during export | 41.9–45.1 MiB | 256 MiB |

Every repetition independently counted 21,600 JSON waypoints, 21,600 JSON heart samples and 21,600 TCX trackpoints. The JSON file is 3,505,222 bytes and TCX 7,685,036 bytes. History IDs and ordering match independently generated expectations at all tested offsets. All existing native replay, buffer and memory-budget checks also pass.

[Full observations, limits and APK identities](verification/archive-performance.json). These allocations describe total churn, not retained or peak heap. Existing streaming/paged paths meet this tested workload without a cache or concurrency change. `indexLegacy` still scans known identities when listing; passing at 10,001 rows does not prove constant-time behavior or performance at arbitrary catalog sizes. UI frames/readiness, cold storage, route preview and hardware remain open.

Reproduce: build the release probe with `-PlocalReleaseProbe`, then run `tools/memory_probe.py --serial emulator-5554 --repeats 3`. Archive observations are nested under `archive` in each report. Only synthetic metadata is added, in the private fixture database that is deleted afterward.

## Current optimized UI baseline

The opt-in `LargeArchiveReleaseProbe` prepares 10,000 metadata entries and one six-hour route in the emulator's normal archive. Run its `prepareOrCleanArchive` method with `archivePhase=prepare` under the debug test APK, then install the same-signed optimized release without uninstalling. Run startup/navigation measurements there. Reinstall debug solely for `archivePhase=cleanup`, which removes the recorded fixture IDs, verifies original run IDs, and deletes the marker; restore the optimized release afterward. Preparation refuses an unfinished fixture. Do not run this on a physical device or during a recording.

[Current evidence](verification/optimized-large-archive-baseline.json) verifies populated cold-process startup and actual route display, with checkpoint memory observations. This is separate from the historical timed archive API/export benchmark above; those current optimized budgets and peak-memory measurements remain unverified.

## Trace the optimized operations

The shipping watch manifest is shell-profileable while remaining non-debuggable, following [Android's external benchmark guidance](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview). Fixed `android.os.Trace` sections `Pace.history` and `Pace.route` surround synchronous archive work, including legacy indexing and decoding. `finally` closes them on early returns, cancellation and exceptions. They include no account, workout ID or coordinate labels. They exclude waiting to acquire the archive monitor and subsequent Compose rendering.

Use the existing large-archive fixture and external UI flow. The retained `archive.pbtxt` enables only application trace markers and initial process metadata, with a bounded duration. Join sections through thread/process tracks and require the installed target PID, positive completed durations and both requested names. Inspect trace-loss counters. [First verified capture](verification/optimized-archive-tracing.json): first-page history50.94ms and six-hour route272.75ms, each off the main thread. These are single diagnostic observations, not closure of the repeated archive/export or peak-memory budgets. The capture does not replace untraced frame acceptance.
