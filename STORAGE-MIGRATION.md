# Incremental recording storage and performance

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Implemented September 10, 2026. Local validation passed on a round Wear OS 7 emulator. Physical Samsung performance, battery use and live sensor delivery remain unmeasured for this revision.

## Changes

Production recording now uses Room 2.8.5 rather than rewriting a full JSON checkpoint. Each transaction stores a small summary/header and only new GPS, heart-rate and cadence samples. A sample is identified by run ID, kind and sequence. Revision and contiguous-sequence checks reject gaps or conflicting batches; retrying an acknowledged revision is idempotent. The exported Room schema is in app/schemas.

The recorder retains single-thread ownership. It captures detached batches; one coroutine writes on Dispatchers.IO. Samples leave memory only after a successful database acknowledgement. Explicit commands wait for pending work before capturing the next batch. Finish and discard prevent later periodic work from resurrecting a recording. No extra process, custom thread pool or general-purpose cache was added.

Healthy recording memory holds the uncommitted sample tail, route endpoints and incremental biometric aggregates. It no longer retains every historical GPS/HR/cadence sample. Storage failure deliberately retains the backlog instead of silently dropping data, so memory is not strictly bounded during prolonged failure. Lap and control-event metadata still grows with user actions. Compact biometric aggregation assumes chronological control events; retained-history mode remains available for reference tests and historical queries.

The database uses WAL and synchronous=FULL. Instrumentation verifies both settings inside a write transaction. The normal write request gate is five seconds; possible recovery loss includes this interval plus sensor delivery and storage latency. Explicit pause/resume/lap commands await their writes. These tests do not establish physical power-loss behavior of the watch filesystem.

## Save, recovery and compatibility

States are recording -> ready -> saved. Finish seals the recording before streaming its existing Runna-format envelope through Android JsonWriter in pages of 128 samples. A temporary file is flushed, synchronized and renamed before saved status appears. Failed export remains retryable from the durable ready state. The database and final JSON both remain on disk: this uses more storage in exchange for recoverability and existing export compatibility.

Interrupted runs appear in Saved runs with an explicit Recover & save confirmation. Recovery saves through the last committed checkpoint; it does not invent missing samples or resume a continuous recording. The platform releases an orphan Health Services exercise only when owned by this application. This ownership cleanup still requires physical-device validation. Old archived JSON checkpoints under recovery are preserved but are not automatically converted by this migration.

Deletion first records a deleting state, then removes export files and database rows. An interrupted deletion is completed during history reconciliation. Existing outbox JSON is indexed without modification. A streaming reader skips route arrays and extracts summaries only for new or changed files; legacy change detection uses file size and modification time. Directory/identity reconciliation remains proportional to file count. Existing malformed records remain explicitly deletable.

History reads indexed summary projections, 50 at a time. A LazyColumn composes visible rows, with More runs to fetch the next page. It does not load archived sample arrays to render the list. Plan, settings and encrypted account storage are unchanged. This change preserves the verified export format; it does not add automatic Runna upload.

## Measurements

Debug Wear OS 7 x86_64 emulator; synthetic 1 Hz GPS, HR and cadence with five-second commits. These are diagnostic timings, not Samsung hardware or release-build benchmarks. Legacy capture serializes the full retained history; incremental capture prepares only the new suffix. Raw results: storage-migration/benchmark.json.

| Run duration | Full legacy capture | Incremental capture median | Database commit median | One final streaming export |
|---|---:|---:|---:|---:|
| 15 min | 7.42 ms | 0.245 ms | 2.21 ms | 49.9 ms |
| 60 min | 31.20 ms | 0.237 ms | 2.06 ms | 118.6 ms |
| 180 min | 114.66 ms | 0.189 ms | 2.04 ms | 369.0 ms |

Maximum queued GPS samples were five and maximum batch rows were fifteen in these healthy-write fixtures. A 1,000-summary history fixture took a median 4.70 ms. Final export remains O(run length), but runs once on the I/O dispatcher; periodic capture depends on new samples rather than all past samples.

## Verification

52 JVM/app unit tests and 11 Android instrumentation tests passed, alongside APK assembly and Android lint. Coverage includes duplicate retries, transactional rollback after an injected SQLite failure, reopening and recovering committed data, retry after export failure, streamed/legacy payload and biometric JSON equivalence, pause/resume aggregation, ordered finish/discard, interrupted deletion, history pagination and database durability configuration. Reopening the database simulates persisted-state recovery; it is not an actual watch power-cut test.

The new compact-session expectations were run red before implementation (storage-migration/core-red.txt). Round-screen UI checks passed for recovery cancellation/confirmation, saved receipt, lazy history, second-page loading and pause/resume. Existing supported/stale/unsupported biometric and larger-font checks also passed. Screenshots and storage-ui-result.json are under ui-review.

Reproduce with ./build.ps1 -Tasks assembleDebug,testDebugUnitTest,lintDebug,connectedDebugAndroidTest while an emulator is connected. Instrumentation emits PaceStorageBenchmark logcat entries. Reinstall the debug APK before running review_storage.py and review_biometrics.py because connected test cleanup may remove it.

Remaining physical checks: real outdoor metric delivery, screen-off section cues, recovery with an orphan exercise, cold/warm startup, frame traces, memory growth over a long run, and battery drain. No physical-watch installation was performed for this revision.

## Design references

Google's [active exercise guidance](https://developer.android.com/health-and-fitness/health-services/active-data) describes persistent storage alongside the exercise service. The implementation follows [SQLite transaction/index guidance](https://developer.android.com/topic/performance/sqlite-performance-best-practices), [Room database testing](https://developer.android.com/training/data-storage/room/testing-db), [JsonWriter streaming](https://developer.android.com/reference/android/util/JsonWriter), and [Compose lazy lists](https://developer.android.com/develop/ui/compose/lists). Durability configuration follows [SQLite WAL synchronization guidance](https://sqlite.org/wal.html).

Audit follow-up: [audit/FIXES.md](audit/FIXES.md) describes timestamp matching before journal capture. Pending unmatched locations can wait up to two minutes before omission; they are not committed by the five-second journal gate until matched. Completed payloads retain numeric waypoint fields.
