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
