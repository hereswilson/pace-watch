# Adversarial testing

The tests use synthetic workouts and mock upload responses. They never contact Runna or operate a physical watch. Seeds and event indices are included in randomized assertion failures so each failure is reproducible.

## Contracts under stress

| Area | Faults | Required outcome |
| --- | --- | --- |
| Session | 64 seeds x 500 repeated controls, invalid/stale samples and lap actions | Moving time matches an independent accumulated clock; distance never regresses; laps conserve moving time; finish seals state |
| Control timestamps | Resume before pause, pause before resume, finish before start | Reject stale commands without rewriting history |
| Route | 64 seeds x 2,000 invalid, delayed and missing fixes, varying output budgets | Finite normalized coordinates and bounded output |
| Recording database | Real SQLITE_FULL by limiting the synthetic database page count | Whole suffix rolls back, pending samples remain available, retry commits once and export survives reopen |
| File export | Injected IOException after 0, 1, 8,192 and 32,768 bytes, including a flushed partial file | Last good payload survives, temporary output is removed, later export succeeds |
| Upload | Seeded retry/reopen/account-loss sequence after an ambiguous POST | One POST, original bytes preserved, confirmation only after a matching receipt |
| Upload ledger | Storage update failure after POST, then reopen and eight concurrent processors | Durable uploading state prevents resending; matching receipt eventually confirms delivery |
| Process death | SIGKILL inside a transaction, after commit before acknowledgement, and after sealing before export | New process sees exactly the last committed revision; integrity check and repeated recovery/export succeed |

SQLite documents that growth beyond `max_page_count` returns SQLITE_FULL: [SQLite limits](https://www.sqlite.org/limits.html#max_page_count) and [PRAGMA max_page_count](https://www.sqlite.org/pragma.html#pragma_max_page_count). This exercises a real database-full error without exhausting the host or emulator filesystem. It is not a test of physical flash failure or total filesystem exhaustion.

## Run

Use the JDK/SDK setup in ENGINEERING.md. Regular JVM and Android correctness suites include bounded random sequences and storage/upload fault cases. No new test framework or runtime fault-injection dependency is needed.

```powershell
./verify.ps1 -Mode targeted -Module app -Test dev.wilson.pacewatch.AdversarialSessionTest
./build.ps1 -Tasks ':app:assembleDebug', ':app:assembleDebugAndroidTest'
python tools/run_android.py --serial emulator-5554 --module app
python tools/crash_probe.py --serial emulator-5554
```

The crash probe is opt-in and excluded from ordinary instrumentation. Its driver refuses physical devices, requires both the expected process-death report and a successful fresh-process verification, and saves logs/results under `build/verification/crash`. A unique invocation token in the durable marker prevents accepting stale results from a previous run. Run it only on a disposable watch emulator with no real recordings: instrumentation starts the target app process. Each case uses a dedicated synthetic database and cache directory, cleaned after verification. A failed verification preserves logs; another crash-phase run resets only that case's synthetic store.

## Findings and evidence

The first red run caught out-of-order controls rewriting the pause timeline. The fix validates control timestamps in the shared RunSession before mutating pause, resume, manual lap or finish state. An initial route generator incorrectly counted missing points twice; that generator error was corrected separately and is not presented as an application bug.

The initial database-full injection also failed its own assertion: setting the limit through an unpinned Android SQLite connection did not constrain the write connection. The test now applies the page limit and append inside the same transaction. It records an actual SQLiteFullException inside that transaction, because SQLite's automatic rollback can cause Android's outer transaction cleanup to replace it with "cannot rollback - no transaction is active." An arbitrary SQL exception does not count as exercising the full-database fault; the typed inner exception and all preservation/retry assertions are required.

Final local results: 180 JVM tests and 56 watch-emulator correctness tests passed; all three actual process-death/recovery probes passed. Formatting, architecture checks, coverage aggregation, lint and both app builds passed. The later Android-only harness corrections were rebuilt and the complete watch suite rerun; unchanged JVM code was not retested unnecessarily. See verification/adversarial-testing.json for counts, hashes and fault evidence. Physical Samsung validation remains deferred. These bounded seeds and selected crash boundaries do not prove every interleaving, power-loss scenario, or hardware behavior.

Navigation races: PresentationTest now covers a first/next-page history read that ignores cancellation and returns after a refresh, plus a saved-run read returning after recording starts. Exact fresh row IDs and active screen/ID are asserted. All 42 presentation tests pass after the cancellation/publication-order fixes; see LOCAL-ACCEPTANCE.md for red/green evidence and scope.

Saved-detail cancellation regression: PresentationTest.cancelledDetailFailureCannotShowAnErrorOnTheNewScreen exercises route and split reads that deliberately ignore cancellation, then throw after Back or a new recording. The original handler failed by publishing the old read error. Checking cancellation before error publication fixes the failure in the shared work handler. savedDetailFailurePreservesSummaryAndCanRetry separately proves current read failures remain visible in state and can retry without losing the saved summary. All 44 presentation tests pass; this does not establish visual placement or a new native-service result.
