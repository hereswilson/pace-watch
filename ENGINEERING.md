# Engineering cleanup and verification

Physical Samsung testing is deferred at the user's request. It is not a completion prerequisite for the local cleanup, and no local evidence closes those device gates.

## Acceptance map

| Requirement | Automated evidence | Remaining evidence / limitation |
|---|---|---|
| Current pace uses recent speed; section average excludes pauses | CurrentPaceTest, RunSessionTest, AuditRegressionTest | Measured outdoor speed / GPS quality |
| Sections and laps preserve moving time and recorded targets | DistanceLapsTest, SectionGuidanceTest, SplitReviewTest, RecordingDatabaseTest | Real section audio/haptics |
| Recording is durable; failed writes retain recoverable data | RecordingDatabaseTest transaction failure, reopen, save ordering, failed export | Actual process termination and storage exhaustion on watch |
| Upload is account-bound and uncertain sends are not duplicated | RunUploadContractTest, RunUploadQueueTest, UploadSchedulingTest | Live signed upload and Pace Insights |
| Credentials stay local and account handoff is explicit | PhoneAccountTest, RunnaPasswordAuthTest, WatchAccountHandlerTest, WatchAccountStorageTest, AccountLinkTest | Paired devices / radio interruption |
| Plan snapshots remain usable offline and cannot change after review | PlanReadinessTest, WorkoutPreviewTest, RunnaPlanCatalogTest | Physical offline start |
| Touch lock and delayed UI work cannot interrupt a run | PresentationTest, local UI scripts | Wet hands / accessibility / hardware buttons |
| Backup/export preserves samples and confirms durable receipt | BackupBundleTest, TcxExportTest, RecordingDatabaseTest | Physical transfer/reconnect; third-party import compatibility |
| Route review bounds memory and preserves visible discontinuities | RoutePreviewTest, RouteStorageTest, PresentationTest, review_routes.py | Actual route usability on Samsung |
| Layers remain separate | ArchitectureTest, PhoneArchitectureTest, deliberate invalid fixture | Reflection is outside static enforcement |

## Evidence interpretation

Unit tests use deterministic input and fake collaborators where appropriate. Android integration tests exercise real Android storage/Keystore and adapters; fake ExerciseClient tests do not exercise physical sensors. UI previews use synthetic data. Performance diagnostics are separate from ordinary correctness tests; a measurement is not a battery or latency guarantee. Legacy/new equality checks protect compatibility, while independently calculated fixtures check correctness. Coverage reports describe JVM execution only and are not a completeness score.

## Later physical test (step 9)

Record build SHA, watch model/OS, permissions, headphone/player setup and battery at start/end. On a measured outdoor route: verify total and section distance, current and average pace, pause/resume, section transitions, screen-off/ambient return, GPS loss/recovery, touch lock and cue routing. Verify finish/save and a separate interrupted-record recovery. Then test offline plan selection, account/link refresh, phone backup/reconnect, and one explicitly selected real recording through Runna upload to Pace Insights. Preserve originals, record discrepancies and avoid duplicate retries of uncertain uploads. Do not infer long-run battery life from a short test.

## Review policy

Small UI edits: build and local UI review. Isolated logic: targeted tests then related regressions. Recording/storage/auth/upload or architecture changes: full JVM gate, relevant Android tests, build and lint. Milestones: full Android suite and UI review. Re-run broad checks only after changes that invalidate their evidence.

## Reproduce locally

Install JDK 17, Android SDK platform 35 / build-tools 35.0.0 / platform-tools, Git and Python 3. Set JAVA_HOME and ANDROID_HOME (or use standard Android local.properties for sdk.dir). PowerShell 7 runs verify.ps1 on Windows. PACE_PYTHON optionally selects the Python executable. UI scripts accept ADB or use adb on PATH / ANDROID_HOME. No Codex-specific runtime location is required by tracked build scripts.

- `./verify.ps1`: repository/wrapper guard, formatter check, JVM tests and architecture rules, coverage, both debug APK builds, lint and JSON test summary.
- `./verify.ps1 -Mode targeted -Module core -Test dev.wilson.pacewatch.CurrentPaceTest`: focused JVM test; other module values are app, phone and backup.
- `./gradlew.bat spotlessApply`: pinned ktfmt formatting (review its diff separately).
- `python tools/mutation_smoke.py`: three deliberate faults, each restored byte-for-byte; run full verification afterward. Do not run concurrently with builds or edits.
- `./verify.ps1 -Mode device -Serial emulator-5554`: watch Android correctness suite with a target-kind check. Gradle may replace the emulator APK/data during instrumentation. Use only the intended device.
- `./verify.ps1 -Mode diagnostics`: desktop timing report, explicitly separate from correctness tests.
- Device diagnostics: select the Diagnostic annotation with AndroidJUnitRunner. Default correctness runs exclude it; AsyncPerformanceTest's ownership/cancellation tests remain in the correctness suite.

HTML/XML coverage is under build/reports/jacoco/coverageReport; JVM test reports are under each module's build/reports/tests. tools/report_tests.py emits build/verification/tests.json. Coverage includes all four JVM test execution files, including AGP's outputs/unit_test_code_coverage paths. These reports do not include the later physical Samsung test.

The checked-in GitHub Actions workflow uses immutable action revisions and read-only repository permissions. It is prepared but not enabled: this local repository has no remote and nothing has been published. The local equivalent is verified here; a hosted run remains untested until a remote is chosen.

Windows CLI builds use a single-use Gradle daemon and in-process Kotlin compilation. Repeated intentional rebuilds reproduced a compiler JAR handle lock with the old persistent process; isolating each invocation resolved it. This is build-tool behavior, not an application threading change. Compiler/lint deprecation and available-dependency-update warnings remain informational; errors still fail the gate.

The local UI reader now rejects stale XML after an accessibility dump failure and retries a fresh dump at most three times. Screenshots remain private/local. A passing text assertion is supplemented by visual inspection of normal and enlarged layouts.

## Test-quality findings addressed

Pace smoothing now has an independently calculated numeric expectation and tests the exact freshness boundary, invalid readings and a long-gap reset. Cue tests assert the complete timestamped warning/recovery sequence, so extra cues cannot be hidden by overwriting a variable. An unfinished-save test checks both rejection and absence of published recording/metrics files. Route tests cover budgets across input sizes, zero missing counts, explicit missing rows, pause/gap preservation, cancellation and native/legacy agreement. Failure messages identify the boundary/point rather than dumping an entire route.

Three deliberate faults were detected by the expected assertion failures: accepting stale pace for an extra second; missing an exact automatic-lap boundary; and allowing publication of an unfinished recording. An initial storage mutation run hit a compiler file lock and was explicitly rejected as unverified, then rerun successfully. This targeted mutation smoke test is not a whole-codebase mutation score.

Coverage aggregation initially omitted Android-module execution files; the corrected report reads AGP's actual paths. The report checker now fails if expected exercised critical classes have zero coverage, guarding against silently incomplete aggregation. No arbitrary coverage percentage gate has been imposed.
