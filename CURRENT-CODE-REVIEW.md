# Current-code engineering re-review

Reviewed 2026-09-12 at source `6ee1e59`. This is a fresh category-by-category static review of the primary production paths, their relevant test implementations, build configuration and retained evidence. It is not a line-by-line review of every file, a fresh full Android run, or proof of physical-watch behavior. No application source was changed and no device was installed or contacted in this review.

## Assessment method

Each category is graded independently against demonstrated local readiness. A+ requires every applicable agreed criterion to pass. A− means strong evidence with bounded unfinished acceptance; B+ means substantial strengths with an important unresolved defect or validation weakness; B means useful implementation with material blockers; C means a central required journey is unverified. Grades are reviewer judgments, not percentages, and are not averaged.

The preceding scorecard baseline was 587528c. Three grades are revised downward because the current evidence does not justify the previous assessment: visual/accessibility A− → B+, reliability A− → B, and test quality A− → B+. This is a stricter reassessment, not evidence that those areas recently regressed. No category is A+.

## Prioritized findings

### R1 — High: recording control waits can leave the app busy indefinitely

Confirmed in source, not newly reproduced with a stalled service. `RunService.kt:481` rejects further commands while busy; `:495`, `:504`, `:511`, `:539` and `:542` await pause/resume/end futures without a timeout. Preparation cancellation at `:443` and `:464` has the same gap. The startup-only `awaitSensorResponse` helper demonstrates the intended bounded pattern, but does not protect these paths. A future that never resolves prevents the finally block from clearing busy; the running Pause and paused Resume/Finish/Discard controls are disabled while busy. This can prevent the user from completing a run through the normal UI.

Acceptance: stalled and failed pause, resume, end and preparation cancellation must release controls within a declared bound, retain accepted samples, reconcile ownership/terminal callbacks, and permit an appropriate retry or durable finish. A timeout must not assert that the platform operation did not occur. `ExerciseAccessTest` currently checks startup/orphan timeout and cancellation, not this complete command lifecycle. Merely replacing every await is not sufficient acceptance.

### R2 — High acceptance blocker: optimized release lacks a working ordinary instrumentation run

`app/build.gradle.kts:28` enables R8 and resource shrinking; `:33` selects release tests for localReleaseProbe. The retained `release-optimization-candidate.json` records AndroidJUnitRunner failing before any test with missing androidx.tracing.Trace. Current test dependencies and the targeted protobuf-field keep rule contain no demonstrated resolution. Later external release recording probes are valuable but do not turn that failed instrumentation run into a pass.

Acceptance: establish dependency ownership in the test harness and execute meaningful optimized-release checks on the identified app/test pair; retain external normal-user recording checks. Do not keep the whole application or libraries solely to hide a harness problem. This review did not rebuild or rerun release instrumentation.

### R3 — High acceptance blocker: active-run frame performance is not repeatable

The retained optimized repeat has 12 windows: the first passes and the other 11 show 12.96–53.80% jank against the unchanged 10% limit; p95 is 18–19 ms against 34 ms. These metrics must be evaluated together. This is a measured failure on the report's earlier APK, not a new measurement of HEAD. No subsequent evidence closes it. `Running` uses nested scrolling/pagers and the service publishes snapshots each second, but neither is established as the root cause; no speculative threading/cache rewrite is justified.

Acceptance: explain the rendering evidence, resolve or isolate the cause, and pass repeated representative active-recording workloads on the final optimized artifact. Complete the remaining performance workloads listed in FRAME-ACCEPTANCE.md and LOCAL-SCORECARD.md.

### R4 — Medium: account feedback can be clipped, and text matching overstated visibility

Current `AccountActivity.kt:166` changes feedback text without bringing it into view. The retained 200% post-link capture shows only its final line above the form. The helper accepted the full XML TextView text despite partial rendered visibility. This is confirmed historical visual evidence applicable to the current identical phone APK and source. The fixed long-name confirmation itself remains valid; it is a different surface.

Acceptance: make changed feedback reachable/readable, test full rendered bounds or native text layout, and inspect screenshots. Preserve scrolling choice and useful accessibility announcements rather than repeatedly stealing focus. The same evidence rule must apply to the rest of the UI inventory.

### R5 — Medium: GPS quality and provider compatibility are not settled

`ExerciseMetrics.kt:70` maps missing horizontal accuracy to 51 m; RunSession accepts only 0–50 m. The API 30 provider inspection found missing metadata, so routes are absent despite usable native distance/pace. This is a deliberate rejection policy with a real compatibility consequence, not proof that distance calculation is broken. Plausible in-range coordinate jumps remain accepted raw data; RouteReducer disconnects temporal/pause gaps but does not establish geographic plausibility. `RunSession.appendLocation` also sums positive elevation deltas without noise filtering; this identifies an unvalidated ascent-quality limitation, not a measured error rate.

Acceptance: explicitly distinguish unknown accuracy, low quality and missing GPS; establish a user-visible route/elevation quality policy and independent tests. Do not derive authoritative distance from geographic jumps or silently fabricate accuracy. Full GPS-free speed history is not persisted as its own sample series, so summary preservation alone does not prove equivalent exported pace detail.

### R6 — External validation dependency: current Runna end-to-end acceptance is missing

RunnaPlanCatalog bounds and validates schedule pages, order identity and supported steps. RunUploadQueue binds immutable hashed snapshots to an account, checks receipts, obtains fresh signing and moves interrupted/uncertain uploads to checking rather than automatically reposting. RunUploadContract validates the destination, policy, checksum, size and receipt identity. These are strong local contracts. They do not show that today's real account, plan and completed recording reach matching linked Pace Insights. The current private sign-in request remains pending; historical app-probe success is not current watch acceptance. No credentials or network requests were captured here.

Acceptance: complete the already agreed live journey when private sign-in is available, without conflating a synthetic receipt or successful object upload with actual Pace Insights. Phone password sign-in explicitly excludes Google/Apple and additional verification steps; that is a supported-scope limitation, not a promise of universal account compatibility.

## Category reassessment

| Category | Previous | Reviewed | Strengths checked | Required for A+ |
|---|---|---|---|---|
| Running usefulness | B | B | Separate section average/current pace, explicit finish, remaining distance/time and capability-aware metrics are implemented. | Finish the primary running UI-state matrix and current real plan → recording → linked Pace Insights journey. |
| Measurement correctness | A− | A− | Timestamped smoothing, monotonic native distance, pause accounting, bounded samples and route-gap policy have meaningful independent tests. | Resolve unknown-accuracy provider behavior and document/test treatment of plausible but wrong fixes and elevation noise; retain native distance independence. |
| UX flows | B | B | Confirmation gates and cancellation/revision guards exist; recent readiness, history and detail recovery evidence applies within its scope. | Close the inventory of upload uncertainty, account timeout, plan offline/busy, failed save, zone validation and companion export/recreation paths. |
| Visual consistency and accessibility | A− | B+ | Wear Material 3 palette/type/control roles are centralized; latest cue and long-name confirmation source/APK identities match. | Fix confirmed clipped phone feedback at 200%; complete companion layout and dynamic accessibility checks with full rendered-text visibility. |
| Reliability and data integrity | A− | B | Transactional journaling acknowledges only committed suffixes; failed saves retain data; commands share one recorder owner. | Bound pause/resume/end/preparation waits and reconcile actual platform state on timeout; prove retry/save/discard remain reachable. |
| Performance | B | B | Bounded retained samples, ordered metric maps, streamed exports and bounded route previews are appropriate choices. | Close the failed optimized active-run frame repeat, then measure peak memory, history/route UI and cold IO on a final identified release artifact. |
| Wear OS compatibility | B | B | Health Services capabilities, optional biometrics, foreground recording and ambient UI are implemented. | Resolve API 30 missing-accuracy behavior and remaining emulator charging/foreground acceptance; do not generalize to every watch. |
| Interoperability and offline behavior | C | C | Cached plans, account-bound upload snapshots, signed-form validation and uncertain-send protection are implemented. | Demonstrate current real sign-in, plan download, independent upload and matching linked Pace Insights; reconcile transport faults. Social/additional-step login remains unsupported. |
| Security and privacy | A− | A− | Keystore AES-GCM, no-backup credential storage, explicit receive window, destination checks and restricted components provide concrete protection. | Finish exported callback runtime evidence and credential/export lifecycle reconciliation on the final release. Existing shell denial is not an untrusted-app Binder test. |
| Maintainability | A− | A− | JVM core, explicit contracts, constructor wiring and executable dependency rules are present; no new abstraction is warranted merely by file size. | Reconcile stale historical documentation and evidence mapping; keep unclassified/root-package wiring and shared lifecycle ownership under review. |
| Test quality and diagnostics | A− | B+ | Independent numeric invariants, deterministic seeds, transaction/recovery tests and boundary-rule rejection are useful. | Resolve release runner startup failure and visibility-harness false positives; add command-stall acceptance and reconcile final test/artifact coverage. |
| Delivery and support | B | B | Pinned wrapper/actions, repository guard, local verify command and scoped install-over tests exist. | Prove final optimized release behavior/upgrade and clean provisioning; current verify and hosted CI definition cover debug, not release acceptance. |

## Code and test paths inspected

- Running/measurement: CurrentPace, DistanceTracker, RunSession (metric ingestion, section/time accounting, retention, pause and location paths), ExerciseMetrics, ExerciseAccess, RunService, RouteReducer and RouteReader.
- Durability/integration: RecordingJournal, JournalPersistence, RecordingDatabase, RunUploadQueue, RunUploadTransport, RunUploadContract and RunnaPlanCatalog.
- Security/account: RunnaSession credential/acceptance paths, PhoneAccountStore credential paths, WatchAccountReceiver/handler, both manifests; sender/transfer timeout call sites. Existing compiled-component and SDK-caller inspection remain separately scoped evidence.
- Presentation/UI: RunViewModel job/revision guards, confirmation and navigation paths; PaceApp primary running/paused/readiness/status structure; WatchTheme; MainActivity permission/ambient host; phone AccountActivity and companion export host.
- Tests/build: ArchitectureTest, AdversarialSessionTest and ExerciseAccessTest assertions; startup-metric harness tests; all module/root build configuration, ProGuard rules, verify/build scripts, CI workflow and upgrade evidence. Other test suites were accounted for through the gate/reports, not all read line by line.

## Verification performed in this review

`verify.ps1` completed successfully at 6ee1e59 with the configured JDK 17/SDK. The repository guard checked 322 tracked files; its pattern scan is not a complete secret audit. Four Python tooling tests executed and passed. Gradle verified formatting, debug builds/lint and coverage/test dependencies. The report contains 207 passing JVM results (core 7, backup 11, app 169, phone 20), no failures/errors/skips; unchanged JVM task results were reused, so these are not 207 newly executed tests. No native suite, live service, release benchmark, screenshot capture or clean provisioning run was performed in this review.

The cue-result report's five source hashes and the long-watch report's two source hashes all match current files. Both current debug APK hashes exactly match those reports. This establishes applicability of those scoped recent checks; it does not promote older broad design/platform reports to a current full run. Older release/security/performance reports identify their own artifacts and remain useful historical evidence with the limitations above.

The latest JVM-only coverage report shows 337/346 RunSession lines and 53/53 CurrentPace lines, but 293/384 and 50/60 branches respectively; RunUploadContract has 71/71 lines and 91/136 branches. These are diagnostic hints, not complete native/UI coverage or an A+ threshold. Coroutine-generated classes further limit interpreting individual class ratios. The failed release runner and visibility false positive matter more than increasing a headline percentage.

## Ordered closure plan

1. Characterize and fix R1 with command-state timeout/recovery tests, including callback-before-failed-response behavior and safe finishing.
2. Resolve R2, then validate final release recording and repeatable performance for R3; use profiling to choose changes.
3. Fix R4 and systematically close the existing UI inventory; keep actual rendered visibility distinct from semantics text presence.
4. Resolve the R5 quality/compatibility contract, then test the intended behavior at the native adapter and export boundaries.
5. Complete final exported-callback/security and credential/export checks, clean provisioning and supported release-upgrade evidence.
6. Complete R6 when sign-in is available, then reconcile the final source/APK evidence and regrade each category. Independent local work can continue while this dependency is pending.

Physical Samsung installation, outdoor accuracy, battery/thermal behavior, wet-hand use and paired-watch reliability remain deferred. Optional backlog features are not added to this acceptance scope. The A+ goal remains open.

## Follow-up to baseline findings

The findings above retain the reviewed baseline. R4/T2/U1 are now locally verified by verification/phone-text-visibility.json: native clipping negatives, the corrected automatic feedback position, three-size matrix, inspected screenshots and scoped accessibility regression evidence. Remaining UI inventory and spoken-output assessment stay open. Category grades are unchanged pending the broader gates. T1 release-harness closure is separately recorded in verification/isolated-release-acceptance.json; the original internal release runner still fails, as described above.
