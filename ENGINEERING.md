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

Test selection and independent expectations follow [TEST-STRATEGY.md](TEST-STRATEGY.md): focused domain units, substantial real component/integration checks, and a small critical release/UI layer. [AGENTS.md](AGENTS.md) makes this persistent development policy; use the [.github/pull_request_template.md](.github/pull_request_template.md) checklist for local reviews too. Automated checks enforce executable contracts and report integrity; a reviewer must assess whether a test has the right boundary and an independent expectation.

Small UI edits: build and local UI review. Isolated logic: targeted tests then related regressions. Recording/storage/auth/upload or architecture changes: full JVM gate, relevant Android tests, build and lint. Milestones: full Android suite and UI review. Re-run broad checks only after changes that invalidate their evidence.

## Reproduce locally

Install JDK 17, Android SDK platform 37.2 / build-tools 37.0.0 / platform-tools, Git and Python 3. Set JAVA_HOME and ANDROID_HOME (or use standard Android local.properties for sdk.dir). PowerShell 7 runs verify.ps1 on Windows. PACE_PYTHON optionally selects the Python executable. UI scripts accept ADB or use adb on PATH / ANDROID_HOME. No Codex-specific runtime location is required by tracked build scripts.

- `./verify.ps1`: repository/wrapper guard, tooling tests (including the startup oracle mutation guard), formatter check, JVM tests and architecture rules, coverage, both debug APK builds, lint and JSON test summary.
- `python -m unittest discover -s tools -p 'test_*.py'`: fast tooling/oracle checks without Gradle or a device.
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

## Current local evidence (2026-09-11)

- Full local gate at source commit 3de9078: 176 JVM correctness tests (core 7, backup 11, watch app 138, phone 20), zero failures/errors/skips; architecture rules, formatting, coverage, both app builds and lint passed.
- Watch emulator: 53 correctness tests passed, excluding three explicitly marked timing diagnostics. Phone emulator: six tests passed. These are local Android tests, not physical Samsung evidence.
- All three targeted mutations were caught by assertions, and source was restored byte-for-byte before the clean full gate.
- Both apps built from a fresh local checkout of 3de9078 without local.properties or developer captures. The check reused installed JDK/SDK and dependency caches; it does not claim a completely fresh machine/network provisioning test.
- Main UI smoke scenes and pause/resume, save/cancel, history/delete/cancel, totals, discard/cancel and ambient-preview flows were verified in phases. Older fixed-swipe assumptions were replaced with bounded label lookup; those script failures were not reported as app failures or silently ignored.
- The final caption-only follow-up replaces two corrupted separators. It is rebuilt and visually checked separately; unchanged recorder, account and persistence tests are not rerun solely for text. The detailed record identifies the suite commit and final APK hash.

JVM line coverage is about 35% across all included production classes, including Android/UI classes that JVM tests do not exercise. Selected critical classes show CurrentPace 100% lines / 83% branches, DistanceLaps 98% / 82%, RunSession 96% / 66%, and RouteReducer 99% / 73%. These are execution measurements, not a promise of complete behavioral coverage. Android integration execution is reported separately, not merged into those percentages.

Legacy exploratory Python scripts remain on disk and are locally excluded from this application's Git repository. The verified build, test/report tools, UI acceptance helpers, synthetic phone fixture and feature contracts are versioned. Repository ownership was repaired for the Windows owner; no global safe-directory bypass is required.

Step 9 remains deferred by the user. Hosted CI is prepared but has not run, no remote was created, no app was published, and no live Runna upload or physical-phone/watch change was made during this cleanup.

Cleanup steps 1-8 and 10 are complete within the local scope described above. Final route acceptance passed for both saved-trace and empty-route screens at font scales 1.0 and 1.3. Corrected captions and layouts were visually inspected; route details and the Back action remain in the scrollable page. The consolidated machine-readable record is verification/engineering-cleanup.json. Step 9 is the remaining physical-device validation, explicitly deferred rather than counted as passed.

## Adversarial follow-up (2026-09-11)

The newer gate supersedes the earlier cleanup counts: 180 JVM tests and 56 watch-emulator tests pass, plus three opt-in actual process-death/recovery probes. Seeded sequences, real SQLite-full failures, partial exports and combined upload/storage/concurrency faults are documented in ADVERSARIAL-TESTING.md and verification/adversarial-testing.json. A red regression exposed stale controls rewriting the pause timeline; RunSession now validates control timestamps before mutation. These tests add no runtime dependencies. The process-death probe is excluded from ordinary instrumentation and explicitly refuses physical devices. Step 9 and hosted/live-service validation remain deferred or unrun as previously recorded.

## Platform acceptance follow-up (2026-09-11)

PLATFORM-TESTING.md describes opt-in real Health Services workout, screen-off/lifecycle, permission/revocation and missing-heart-capability probes, plus a 192dp/227dp round-screen matrix at fonts 1.0/1.24/1.3 and an actual TalkBack-enabled accessibility flow. The screen matrix uses debug recording fixtures; the workout probes use real emulator Health Services. These tests are excluded from everyday instrumentation because they change emulator settings and deliberately terminate a process. The machine-readable evidence is verification/platform-testing.json. Physical step 9 remains deferred; no live Runna upload is part of this pass.

The new checks exposed generic denial messaging and small-screen Pause reachability. The activity now explains denials and provides the system-settings path for permanent denial; the running page allows overflow scrolling and waits for it to finish before paging to totals. Tests required settling and direction-aware lookup for nested pagers. No runtime dependencies or recorder/storage formats were added or changed.

## Material design review (2026-09-11)

The watch now centralizes Material color roles, typography and common control dimensions in `ui/WatchTheme.kt`. The review standardized screen headings and button roles, raised supporting text to a 12sp minimum, retained scalable tabular metrics, prevented broken pace-unit wrapping, added native switches, fixed kilometre target choices and account progress visibility, gave the HR editor a labelled 48dp target, adapted media controls to smaller displays, and kept Pause/guidance anchored outside scrollable metrics with a Material scroll indicator.

The local gate has 182 JVM tests and 58 ordinary watch-emulator tests, all passing. The opt-in matrix covers six round-screen/font combinations and actual TalkBack focus/activation; the real Health Services emulator workout passed lifecycle, section and save behavior. Additional design journeys exercise settings, account cancellation and music at enlarged fonts. Read MATERIAL-DESIGN-REVIEW.md and verification/material-design-review.json for the exact evidence and remaining limits. Physical Samsung step 9 stays deferred. No recorder/storage format or runtime dependency was changed.

Release security configuration checks: after assembling both release APKs, run `python tools/check_backup_policy.py <aapt2-path>` and `python tools/check_release_surfaces.py <aapt2-path>`. These read the APKs and print scoped JSON; they fail for missing backup exclusions, changed exported boundaries/permissions, debug-enabled artifacts or the removed distance diagnostic. They do not replace runtime account, unauthorized-caller, transfer or export checks.

`python tools/check_private_components.py <adb-path>` tests the current watch release on emulator-5554 and phone release on emulator-5556. It requires the local debug-key-signed phone copy at build/verification/phone-release-local-security.apk, verifies every source ZIP entry against phone-release-unsigned.apk, and verifies both installed APK hashes. It refuses physical/wrong-form-factor/root-shell/active-recorder targets, uses install -r, attempts only private components, requires specific non-exported denials and no app process, and clears the observed inert framework record only after proving the app has no process. It does not exercise the exported Wear callback Binder gate.

## Fresh dependency and Android SDK checks (2026-09-12)

At d4cdd2b, a fresh local clone with an initially empty GRADLE_USER_HOME passes verify.ps1: 233 JVM tests, four tooling tests, repository guard, formatting, coverage checks, both debug builds and lint. All 116 Gradle tasks execute. The wrapper retrieves its pinned distribution without an existing cache. No local.properties or generated outputs are copied into the clone.

A separate empty SDK directory receives platforms;android-35, build-tools;35.0.0 and platform-tools via sdkmanager --sdk_root. A second fresh clone builds both debug APKs against that SDK; all 73 tasks execute. Set ANDROID_HOME and ANDROID_SDK_ROOT to the isolated directory, JAVA_HOME to JDK 17, and GRADLE_USER_HOME to the cache populated by the first check before invoking build.ps1 -Tasks ':app:assembleDebug',':phone:assembleDebug'. Use new named directories rather than clearing an existing checkout or cache.

[Exact results and artifact identities](verification/fresh-cache-build.json) retain both build logs and SDK package revisions. Existing JDK/SDK command-line tools and previously accepted licenses are reused. These checks do not prove fresh OS/JDK installation, release/runtime acceptance or hosted CI. SDK CLI deprecation and XML compatibility warnings remain recorded; both commands succeed.

## Stable dependency/toolchain upgrade (2026-10-09)

The current build uses Gradle 9.8.1, AGP 9.4.1 built-in Android Kotlin, JVM/Compose compiler 2.4.21 and Android compile SDK 37.2 / target SDK 37; product version is 0.2.0/code 3. [DEPENDENCY-UPGRADES.md](DEPENDENCY-UPGRADES.md) is the official scope, inventory and upgrade policy; [verification/dependency-upgrade.json](verification/dependency-upgrade.json) supersedes historical counts for this build.

The full gate passes 238 JVM tests plus formatting, architecture, coverage-report validation, watch/phone debug and release builds and lint (zero errors; 11 watch/6 phone warnings). Five Python tooling tests include the independent startup-oracle fault check. Native suites pass 87 watch and 21 phone tests. Five permission/real emulator Health Services journeys, two enlarged round-screen Material matrices and the independent optimized recording/save/process-restart journey pass. Modules were cleaned before the upgrade gate; later fix iterations reuse unchanged outputs. Existing prerequisite/dependency caches were retained.

Version 2 -> 3 replacement preserves synthetic watch and phone data. The watch baseline is debug, followed by optimized release public checks and explicitly separate debug private inspection. The phone result is debug -> debug on API 35. Matching baseline/current test runners avoid a coroutine ABI setup failure; device SHA-256 preserves installed artifact identity without pulling the full APK. See UPGRADE-TESTING.md.

The heart-rate SDK transition has an observed pre-fix assertion failure and shared API-dependent permission selection. SDK password copying, observable Compose locale and AGP output-path compatibility are fixed without changing persisted formats or upload contracts. Current Kotlin's published fully tested range trails this stable Gradle/AGP set; the recorded local checks pass, not a publisher certification. Physical step 9, live services, battery/outdoor accuracy, hosted CI and clean-machine provisioning remain separate. The broader A+ goal stays paused.
