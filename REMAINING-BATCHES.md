# Remaining local acceptance batches

Planned 2026-09-25 against `bec52cd`. This is an execution plan, not new acceptance evidence or a change to the goal. [IMPROVEMENT-TRACKER.md](IMPROVEMENT-TRACKER.md) retains contract status; [UI-STATE-INVENTORY.md](UI-STATE-INVENTORY.md) retains individual UI obligations. [TEST-STRATEGY.md](TEST-STRATEGY.md) governs test selection.

There are **13 planned local batches**, **one conditional performance-fix batch (B08R)**, and **one separate live-service session (X01)**. The ordinary finish/write-failure fix in bec52cd is already complete and is not counted again. H1 physical Samsung validation remains excluded. This supersedes the rough 8-12 estimate: clean prerequisites, final release verification and category reassessment have explicit slots instead of being hidden inside other work.

A batch is a defined acceptance scope, with progress checkpoints rather than a fixed duration. The 2026-10-09 execution policy supersedes earlier time/hypothesis limits; recorded past results retain their historical scope. Every remaining obligation has an owner below. A blocked criterion stays open. Do not silently expand scope, weaken acceptance, or describe this plan as guaranteed A+ completion.

The up-front [acceptance-test specification](ACCEPTANCE-TESTS.md) defines scenarios, independent expectations, useful test layers, reuse points and plausible failures for every batch. Implement executable tests and fixes one authorized batch at a time; the specification is not execution evidence.

## Execution rules

- One active batch. Continue its already-authorized checks, fixes and verification until acceptance is complete or a specific blocker prevents meaningful progress. Starting another ID must be within authorized scope; planning alone does not resume the broader goal.
- Reconcile relevant existing evidence first. Around every 30 elapsed minutes report concrete results, remaining uncertainty and the next useful check. Time and hypothesis counts are not hard stops; keep running builds/commands and complete verification/cleanup. After two inconclusive experiments, review the approach and require a new useful discriminator rather than repeating an exhausted check.
- Each batch follows: observable contract -> existing evidence and source applicability -> smallest missing check -> reproduced failure if any -> minimal fix -> affected checks -> scoped result. Passing existing behavior needs no production rewrite or duplicate test.
- Preserve failures and unmet dependencies. Record unvalidated changes explicitly; do not call them complete. Continue useful work within the authorized batch; park an approach with no useful next check and pursue independent criteria. A specific blocker, completion or user steering determines the next action, not a timer.
- Reuse artifact evidence only at its recorded scope. Compare relevant source, dependency, manifest, schema and build changes; an unchanged filename or old passing count is insufficient. Final optimized runtime claims require an identified applicable artifact.
- Use focused units for independent math/state expectations, real component/storage tests for boundaries, and native UI only for actual controls/layout/lifecycle. Run full JVM/build/lint gates for recorder/storage/auth/architecture changes per ENGINEERING.md; otherwise use affected checks. Full Android/release gates belong to B12, except missing targeted acceptance required earlier.
- Keep the declared 100/130/200% UI obligations. Reuse already inspected states; add only missing cases and inspect full rendered text/actions across scrolling. Shared component coverage does not automatically prove every destination. Use native input early if automation disagrees with the screen.
- One evidence record per batch/issue, updated with failures and final results, plus local raw artifacts. Record elapsed time, actual defects fixed, contracts closed, reused checks, remaining gaps and next ready ID. Do not count documentation or test totals as application improvement.
- Reuse one identified release candidate until source changes invalidate it. Do not combine frame benchmarks with memory sampling or unrelated background builds. Use one explicit idle emulator at a time, synthetic fixtures, and cleanup/restoration. No physical watch, private credentials, publishing or outreach in local batches.

## Order, prerequisites and status

| ID | Outcome | Tracker owner | Entry condition | Planning status |
|---|---|---|---|---|
| B01 | Watch account failure preservation and optimized lifecycle feasibility | S1, U2 CONNECTION | Idle disposable Wear emulator; synthetic account only | Offline failure path verified at 100%; remaining account visuals and successful renewal/replacement stay open ([evidence](verification/account-offline-release.json)) |
| B02 | Optimized watch install-over preservation | D1 | Identified older-version baseline, current candidate, same test signing key; supported inspection path | Scoped release install-over verified at 100%; subsequent private inspection is debug-only ([evidence](verification/watch-release-upgrade.json)) |
| B03 | Recording controls and recovery UI gaps | U2 RUNNING/PAUSED | Reconcile R1 and finish-write evidence | Scoped consent fix and enlarged finish recovery verified; remaining visual variants stay open ([evidence](verification/b03-recording-controls.json)) |
| B04 | Offline plans, readiness and preview transitions | U2 READY/READINESS/PLANS/PREVIEW | Existing synthetic plan/controller fixtures | Ready; live retrieval belongs to X01 |
| B05 | Saved-run review, upload uncertainty and phone-transfer feedback | U2 HISTORY/SUMMARY/REVIEW/ROUTE | Existing storage/queue/transfer fixtures | Ready; real delivery/Pace Insights belongs to X01 |
| B06 | Settings, zones, targets and cues | U2 SETTINGS/ZONES/TARGET/CUES | Existing keyboard/design fixtures; preserve user settings | Ready; enlarged keyboard driver must be checked first |
| B07 | Companion recovery and accessibility | U2 phone surfaces | Idle phone emulator and existing synthetic backup/account fixtures | Ready |
| B08 | One discriminating decision on the frame failure | P1 | A new falsifiable discriminator not already exhausted in retained evidence | Parked until that entry condition is met |
| B08R | Fix a demonstrated frame cause and validate it | P1 | B08 identifies a cause and a bounded code change; user authorizes this conditional slot | Conditional; not an automatic retry |
| B09 | Optimized populated archive, export, startup/UI timing and cold-IO scope | P2 | Existing large-archive fixture plus an actually callable optimized workload | Partial readiness; private-operation measurements need a supported route |
| B10 | Optimized long-recording, buffer and peak-memory acceptance | P2 | Supported optimized measurement path and justified predeclared metric/budget | Blocked for unsupported internal measurements; no runner rebuild project |
| B11 | Clean-prerequisite/delivery reproducibility gaps | D1 | Existing fresh-cache/isolated-SDK evidence and documented toolchain | Ready; network/tool downloads can become a dependency |
| B12 | Final release, regression and security gates | G1, S1, C1 | Candidate frozen; prior batch results and explicit unresolved items available | Wait for relevant fixes to settle |
| B13 | Current-code evidence reconciliation and all 12 category grades | G1 | B12 outcome, all batch outcomes and X01 status | Final assessment; incomplete criteria remain incomplete |
| X01 | Current supported account/link/plan/upload/Pace Insights journey | I1, remaining S1 | User enters credentials privately; identified candidate and selected synthetic recording | Waiting for private live-service interaction |

Default order is B01-B07, B08 only if ready, B09-B11, then B12-B13. Skip a blocked batch without closing it; proceed to the next independent ready batch. X01 can run after B01's dependency check and relevant account/upload fixes settle. If X01 or any required local criterion remains open, B13 can report grades and gaps but cannot declare the goal achieved. B08R runs only after its prerequisites and a user instruction; it is not hidden in B08's time budget.

## Batch contracts

### B01 — Watch account lifecycle

**Reuse:** [watch-account-lifecycle](verification/watch-account-lifecycle.json), [watch-release-signout](verification/watch-release-signout.json), `WatchAccountStorageTest`, `AccountReleaseProbe`, and account-bound upload queue checks. Real Keystore/repository tests already cover rejected replacement, identity-changing/expired renewal, successful synthetic replacement and sign-out.

**Check:** identify which operations the optimized public UI and existing external host can exercise. The first useful missing release case is failed connection/renewal with an existing synthetic session while network is disabled: readable failure, controls released, no account replacement, unchanged encrypted session/ownership on subsequent native inspection. Preserve the original network state and never send synthetic credentials to the service. Inspect the receive-window/cancel/timeout UI with the existing fixture; leave remaining visuals to B07 where they are on the phone.

**B01 result (2026-09-25):** fixed raw connection-error feedback at the data boundary; optimized offline failure/retry/Back and subsequent encrypted-account preservation verified at 100%. Full JVM/build/lint gates pass. Retained the initial visibility-wait mistake, architecture rejection and separately verified restoration-query failure. Remaining receive-window/enlarged UI and successful live operations remain open. See [one batch record](verification/account-offline-release.json). Next independent ready batch is B02.

**Exit:** applicable existing evidence plus the missing supported release failure case; separately list successful optimized replacement/renewal still needing X01 or a proven supported test route. The existing debug interceptor does not prove that an optimized release used it. No production endpoint override, weakened verification, blanket keep rules or rebuilding the failed internal runner just to make this test possible. If no supported route is found in the initial feasibility check, stop that part and retain its dependency.

### B02 — Optimized watch upgrade

**Reuse:** [watch-upgrade](verification/watch-upgrade.json), [phone-release-upgrade](verification/phone-release-upgrade.json), `WatchUpgradeProbe` and `tools/upgrade_probe.py` contracts. The latter invokes app-owned instrumentation and must not be assumed to work against the current minified watch.

**Check:** prove baseline/candidate version and signing identity, then seed a disposable baseline with a saved recording, interrupted checkpoint, targets/settings, encrypted synthetic account and uncertain upload ledger. Install the optimized candidate without uninstall/data clearing or an intermediate debug install across the actual upgrade. Verify visible history/settings/recovery in the optimized app; use subsequent private-state inspection only with its limitation stated. Compare independent recorded IDs, sample counts, setting values, encrypted bytes and ledger attempts/phase; uncertain uploads must not become fresh POSTs.

**Exit:** current optimized install-over preservation with artifact identities and exact observed scope. If baseline provisioning or private inspection depends on the unsupported release runner, record that unsupported prerequisite and pursue independent authorized checks; do not turn this into runner reconstruction. Schema/signing migrations not present in the product, OS installer power-loss, and production-distribution signing remain distinct limitations.

**B02 result (2026-09-26):** actual same-key non-debuggable v1 -> optimized v2 upgrade passes on a fresh offline Wear API37 emulator. Public target/history/recovery cancellation and confirmation pass before separate debug-only storage inspection; original IDs, literal totals/sample counts, targets/preferences, ciphertext/export/snapshot bytes and uncertain ledger counters survive. No app defect or production change. Retained typography/UTF-8 harness errors and one Java11 setup failure; corrected stages pass without repeating the actual upgrade. Synthetic account removed, release/settings restored, emulator stopped. See [one batch record](verification/watch-release-upgrade.json). D1 clean provisioning remains B11; next independent ready batch is B03.

### B03 — Running, stopped and recovery controls

**Reuse:** R1a-R1d reports, [finish-write-retry](verification/finish-write-retry.json), [outage-scroll-visibility](verification/outage-scroll-visibility.json), `PresentationTest`, `PlatformFlowProbe`, `review_ui.py` and existing platform/design acceptance.

**Check:** reconcile current/in-range/fast/slow/stale pace, section/total values, poor/missing GPS, absent sensors, section changes, storage warning, totals/music paging and lock/ambient controls. Then target the missing ordinary finish failure at 130/200%, other command-error/busy variants, and cancellation/double-submit guards. Keep domain combinations in unit tests; use the existing native real-service failure mode only when a UI/control path is not established.

**Exit:** name each covered RUNNING/PAUSED variant, readable/reachable recovery actions, preserved run identity, sealed-state no-Resume, and any remaining variants blocked by a specific prerequisite. Touch-lock and synthetic media controls are included; real other-player compatibility/cue audibility remains H1. No new performance capture here; P1 owns it.

**B03 result (2026-10-09):** fixed unsafe Finish/Discard/Skip confirmation dispatch by binding consent to the original idle recording. Independent controller red/green and cancel/double-confirm checks pass. Ordinary finish sealing failure, full-message scrolling, Cancel and actual same-run retry pass at 130/200%; final fixed debug APK reruns 200%. Full required gate passes with 180 fresh app JVM tests and 56 unchanged module results; five tooling tests pass. One app defect fixed, no layout/dependency/schema change. Original emulator APKs/settings restored and emulator stopped. [One batch record](verification/b03-recording-controls.json) retains general command/busy, RUNNING status and enlarged lock/music gaps; this does not close all B03/U2. Next independent ready batch B04; no automatic continuation.

### B04 — Pre-run and offline training flows

**Reuse:** startup/readiness recovery, loading, initial-failure and cue-result reports; `PresentationTest`, `PlanReadinessTest`, `WorkoutPreviewTest`, `RunnaPlanCatalogTest`, and tracked tools/review_startup_recovery.py plus tools/review_readiness_*.py.

**Check:** empty/no-account/offline cached plans, refresh busy/error/cancel, locked workout, stale preview revision/reload failure, unavailable capability/permission restoration, and START confirmation. A cached workout must retain reviewed targets and start without authentication/network; late responses must not replace a new screen/run. Verify visible actionable pending/error states only where existing controller and native evidence leave a gap.

**Exit:** applicable READY/READINESS/PLANS/PREVIEW states mapped to evidence, including safe Back/cancel and enabled start after recovery. Current live plan retrieval is X01, not simulated acceptance. Reuse cue-result visual work; do not repeat its whole matrix just because CUES also displays a result.

### B05 — Saved recordings, uncertainty and transfers

**Reuse:** history paging/recovery, detail recovery/loading, long-review and route reports; `RecordingDatabaseTest`, `RunUploadQueueTest`, backup/phone-transfer contracts, tracked review_routes.py and tools/review_history_*.py / review_detail_*.py / review_long_splits.py.

**Check:** unreadable/interrupted/saved summary distinctions; upload unavailable/queued/checking/received/failure; phone pending versus durable receipt; cancel/delete/recover/upload confirmation. Use real queue/repository/file boundaries with controlled transport, including uncertain-send checking without duplicate POST and cancellation/late-result behavior. Match fixed recording/receipt identities, not only a success label. Add native visible error/retry evidence for missing states; archive scrolling speed belongs to B09.

**Exit:** remaining HISTORY/SUMMARY/REVIEW/ROUTE functional and feedback obligations reconciled, with safe cancel/back and recoverability. Preserve real-service and real-pairing limits. Do not run an actual upload as part of this local batch.

### B06 — Preferences, native keyboard and cues

**Reuse:** Material/design review, target/unit/lap tests, [zones-keyboard-done](verification/zones-keyboard-done.json), zones-enlarged investigation, cue-result reports and `tools/review_zones_keyboard.py`.

**Check:** unit/lap/target selection persistence; zone validation (empty, order, range) and corrected input -> Done -> Save -> reopen, including 130/200%; cancel preserves stored values. Verify cue toggles/cadence/mute and available/unavailable test feedback and accessible state announcements. Invalid-input combinations belong in focused tests; native keyboard/navigation needs actual input.

**Exit:** independent persisted preference expectations and readable/usable missing layouts. The existing keyboard script explicitly supports only API37/498px/font1.0: do not remove that guard and call enlarged input verified. Use direct observed native input first, then the smallest driver adjustment if needed. After two inconclusive input experiments, review the approach and choose a new discriminator; park the input route if none exists and continue independent checks. Do not build a general keyboard automation framework.

### B07 — Companion flows and accessibility

**Reuse:** [release-document-export](verification/release-document-export.json), [phone-account-flows](verification/phone-account-flows.json), [phone-text-visibility](verification/phone-text-visibility.json), phone presentation/account tests, `PhoneAccountUiTest`, tools/phone_layout_probe.py, phone_account_layout.py and phone_talkback_probe.py.

**Check:** backup empty/paged/pending/read failure/retry; TCX/ZIP picker feedback/cancel/failure and return from account; account sign-in/link/replacement/timeout/unconfirmed receipt/cancel states. Preserve previously demonstrated release picker process-death behavior without replaying it unless changed. Fill remaining enlarged-layout and actual TalkBack focus/activation/announcement checks for these primary actions. Static semantics do not substitute for rendered text or actual service navigation.

**Exit:** both phone destination inventories mapped to applicable evidence with no false completion/receipt; remaining spoken-output/provider variations stated. No credentials in previews, captures or logs. Cloud document providers and physical radio delivery are not inferred from the emulator.

### B08 — Decide the unresolved rendering investigation

**Reuse first:** [frame-renderer-investigation](verification/frame-renderer-investigation.json), [frame-timeline-reconciliation](verification/frame-timeline-reconciliation.json), [gfx-tracing-control](verification/gfx-tracing-control.json), FRAME-ACCEPTANCE.md and the current external optimized frame workload. Frozen-running, pager substitutions, display state, tracing modes and unsupported Vulkan already have retained outcomes.

**Entry test:** review existing evidence and state one not-yet-exhausted variable, competing predictions, and the smallest measurement that distinguishes app work from emulator/input/presentation timing. Cite what prior evidence rules out. If no new discriminator exists, leave P1 parked without another capture. Another traced/untraced pair or renderer toggle is not a new hypothesis by itself.

**Check:** choose discriminating experiments under the unchanged workload/settings/artifact conditions; preserve failed windows and raw counters. After two inconclusive experiments, review the approach; further work requires a useful new discriminator. Use tracing diagnostically only: traced passes cannot replace the failing untraced acceptance.

**Exit:** demonstrated causal path and a bounded candidate for B08R, or a specific unresolved dependency and what new evidence would justify returning. No cache/thread/process/layout rewrite from a guess, budget relaxation, or performance-grade increase from diagnostic success.

**B08R conditional exit:** only after a cause is supported, reproduce a behavior/measurement failure, make the smallest fix and pass the original repeated untraced workload on the candidate. Retain >=100 frames/window, p95 <=34ms, jank <=10%, and the current 12-window repeat where applicable; preserve recording identity/time/distance and save/reopen checks. If the candidate fails, retain that result and stop rather than trying endless variants.

### B09 — Populated archive and IO/UI performance

**Reuse:** [optimized-large-archive-baseline](verification/optimized-large-archive-baseline.json), [optimized-archive-tracing](verification/optimized-archive-tracing.json), [archive-performance](verification/archive-performance.json), LargeArchiveReleaseProbe and existing startup/route/history tools.

**Check:** reuse the 10,000-row/21,600-sample six-hour fixture. Establish whether each required optimized operation is callable before timing it: first/deep history pages (including offsets 5000/9951), route preview, JSON/TCX export, large-history startup/readiness and applicable UI traversal. Verify exact independent row/point counts and exported identity/content. Existing trace sections exclude monitor wait and rendering; do not label their durations complete user latency.

**Budgets:** retain history-page <=250ms, export <=5000ms and export allocation <=256MiB from archive-performance.json, plus published startup/frame budgets only for matching workloads. Keep all repetitions. A new workload needs a justified, recorded budget before measurement; no threshold fitted to its observed result.

**Exit:** only supported measured workloads close. Distinguish warm IO, cold process and cold storage. Force-stop does not flush filesystem cache; do not clear user data or claim cold-storage acceptance from it. Unsupported optimized private calls and unavailable cold-storage measurement remain dependencies; no production test endpoint or alternate test application counted as the shipped artifact. Do not rerun ten small-history startup launches already covered unless relevant source/artifact changes justify them.

### B10 — Long recording, retention and peak memory

**Reuse:** MEMORY-ACCEPTANCE.md, NativeMemoryProbe, the full-buffer/native-memory reports and [optimized-memory-baseline](verification/optimized-memory-baseline.json). The historical internal replay used an unminified release; external memory snapshots do not close that optimized replay obligation.

**Entry test:** identify a supported optimized workload and distinguish retained managed bytes, allocations, sampled PSS/RSS and peak observations. Existing script --memory is diagnostic only. No current pass/fail total-process peak budget is established: predeclare and justify the relevant metric/budget before new measurements; if this cannot be established, retain the explicit dependency instead of inventing a pass.

**Check when ready:** six simulated hours through actual adapter/journal/storage with independent 64,800m, 21,600,000ms and 21,600 rows per sensor-kind expectations; stalled persistence and sealed post-stop state; route/export transient memory. Keep <=4096 buffered entries, <=8MiB post-warm-up retained growth, <1ms mean adapter time, <64KiB allocation/simulated-second, <=8/8/16MiB filled-buffer/detached-checkpoint/capture-allocation budgets from the existing protocols. Accelerated data is not six hours of wall-clock endurance.

**Exit:** measurements on the identified optimized candidate with honest instrumentation/sampling limits, or blocked measurement prerequisites. RSS high-water is not exact peak PSS; memory inspection cannot run alongside frame acceptance. Do not repair the unsupported internal runner indefinitely or treat debug replay as optimized proof.

### B11 — Reproducible prerequisites and delivery

**Reuse:** [fresh-cache-build](verification/fresh-cache-build.json): empty Gradle cache and separately installed SDK packages already succeeded, using an existing JDK/CLI/licenses. Reuse phone release upgrade evidence from B02; do not repeat downloads for an unchanged dependency graph.

**Check:** reconcile declared JDK17, SDK/CLI, wrapper/checksum, Python, signing and verify prerequisites against a fresh checkout. Close any actual missing user-local JDK/CLI bootstrap with official artifacts and integrity checks; no admin install or OS rebuild. Existing licensed SDK acceptance remains explicitly recorded, not called clean-license provisioning. Exercise only the newly unverified prerequisite path; retain logs and which caches were reused.

**Exit:** reproducible documented local build path, dependencies and release-signing scope, plus precise unavailable provisioning limitations. Hosted CI/branch protection has not run because there is no remote; publication is not authorized by this plan. Download/install stalls consume the same batch budget and do not trigger repeated fresh environments.

### B12 — Final candidate and regression/security gates

**Prerequisite:** relevant production fixes settled; identify candidate source, watch R8 mapping/APK and phone release APK. If a blocker remains, gates may still run for a useful candidate, but they cannot certify that blocked category.

**Check:** run the full local gate once; ordinary watch/phone Android suites and the supported external optimized start/pause/resume/save/restart/reopen journey. Rerun only invalidated specialized account, storage/recovery, minimum-API or upgrade evidence. Reconcile compiled backup/export/permission surfaces and independent-UID denials with tools/check_backup_policy.py, check_release_surfaces.py, check_private_components.py and the existing callback/service host tests. Check relevant logging/redaction and legitimate callback/return functionality; denial alone does not prove useful functionality.

**Exit:** pass/failure and exact artifact matrix, including freshly executed versus reused results. Preserve 233-JVM-era results as historical, not a required count. Phone non-debuggable is not phone minified. A source change after this batch invalidates the affected gates; it does not silently reuse the old candidate. If the combined gate spans a progress checkpoint, keep the running command and report its status. Complete the remaining authorized gates unless a specific blocker prevents progress.

### B13 — Current-code regrade and documentation reconciliation

**Check:** review current critical paths and relevant diffs for each category against its original acceptance, using all batch outcomes. Resolve stale present-tense claims and contradictory next steps in scorecard/review/acceptance documents; retain historical reports with dates and artifact scope. Confirm architecture boundaries, async ownership/cancellation, test independent expectations and evidence applicability. This is a targeted current-code reassessment, not a claimed line-by-line audit of every file.

**Exit:** each of the 12 categories has criteria, current grade, evidence, remaining risks and exact unmet conditions. No average score, test-count target, or A+ by default. Record no application defect fixed if this is assessment only. Overall completion requires all applicable criteria including X01; physical H1 remains excluded. If a batch could not close its criteria, list that dependency rather than creating a new unbounded plan.

### X01 — Private live Runna acceptance

After relevant local auth/queue fixes, use the supported phone sign-in/handoff route with credentials entered by the user and excluded from logs/captures. On an identified candidate, verify current plan retrieval, selected section/pace targets, a clearly selected synthetic completed recording, authenticated upload and matching workout linkage plus actual Pace Insights. Where supported, exercise successful optimized account replacement/renewal left from B01. A downloaded file/object-storage success or simulated receipt is insufficient; uncertain uploads require checking before any retry.

Record account scope and artifact/result metadata without secrets. Additional/social sign-in remains outside the implemented supported route. A service/auth limitation is an external dependency, not a reason to weaken authentication or manufacture acceptance. This does not authorize installing/testing on the physical Samsung watch; H1 requires a separate user instruction. A live session still observes the bounded investigation policy.

## Coverage map: nothing disappears between batches

| Inventory or criterion | Owning batch | Evidence deliberately reused / remaining distinction |
|---|---|---|
| READY, READINESS, PLANS, PREVIEW | B04; X01 live retrieval | Existing loading/error/native-font checks; actual permission restoration remains explicit |
| RUNNING, PAUSED | B03; B08/B08R performance | R1a-R1d and ordinary finish fix; remaining variants are not all closed by one screenshot |
| HISTORY, SUMMARY, REVIEW, ROUTE | B05; B09 performance | History/detail/long-list checks; upload acceptance requires X01 |
| SETTINGS, ZONES, TARGET, CUES | B06 | Material/preferences/cue checks; audible perception is H1 |
| CONNECTION | B01; X01 successful live link/renewal | Synthetic account-state evidence versus actual production service |
| START, SKIP, FINISH, SAVE_LOCAL, DISCARD confirmations | B04 (START), B03 (others) | Cancel/Back, same-recording consent and busy/duplicate suppression |
| DELETE, RECOVER, UPLOAD, SIGN_OUT confirmations | B05 (first three), B01 (SIGN_OUT) | Preserve originals and uncertain-send state |
| Touch lock, ambient, synthetic music controls | B03 | Physical wet-hand/other-player/audio quality is H1 |
| All working/progress flags | B03-B07/B01 by destination | Completion/error restores actions; no separate combinatorial progress matrix |
| Phone backups/export and AccountActivity | B07; B12 security; X01 live auth | Real release picker recreation is already verified |
| Reliability, measurement and min-API compatibility | B03/B12 applicability check | R1/M1/C1 closed scoped contracts; rerun only invalidated evidence |
| Security/privacy | B01/B12; X01 live release gap | Existing Keystore, sign-out, UID and export evidence |
| Startup/frame/archive/memory/cold IO | B08-B10 | Maintain original budgets, metric definitions and unresolved dependencies |
| Install-over and clean provisioning | B02/B11/B12 | Phone upgrade/fresh cache/isolated SDK are not new work unless invalidated |
| Maintainability and test quality | Every change; B12/B13 final | Architecture gates, independent oracles, T1/T2 and trophy review |
| All 12 final grades and overall goal | B13, depends on X01 and open criteria | Original local scope; H1 explicitly excluded |

Only review_ui.py and review_routes.py from the root review_* scripts are currently tracked. Other legacy root scripts named in old reports are historical references, not reliable fresh-checkout entry points. Prefer tracked tools and native tests above. If an untracked script is essential, inspect it and either use an existing tracked equivalent or bring only the needed helper under version control within that batch; do not bulk-import exploratory tooling.

## Owners for the 12 goal categories

B13 makes the final judgment; these batches supply the missing evidence.

| Category | Batch owners |
|---|---|
| Running usefulness | B03-B05, X01 |
| Measurement correctness | Existing M1/R1 evidence; B03/B12 applicability and regression checks |
| UX flows | B01, B03-B07 |
| Visual consistency and accessibility | B03-B07 |
| Reliability and data integrity | Existing R1 evidence; B02/B03/B05/B12 |
| Performance | B08/B08R/B09/B10 |
| Wear OS compatibility | Existing C1 evidence; B02/B03/B12 |
| Interoperability and offline behavior | B01/B04/B05/B07, X01 |
| Security and privacy | B01/B02/B12, X01 for successful release account operations |
| Maintainability | Every changed boundary; B11/B12/B13 |
| Test quality and diagnostics | Every batch's trophy review; B12/B13 |
| Delivery and support | B02/B11/B12/B13 |

## Handoff record for each authorized batch

Update the corresponding row status and tracker with: start/end and elapsed; source/artifact; contract and chosen failing hypothesis; evidence reused; commands/results; fixed defect or none; exact closed criteria; residual criteria/dependency and next ready ID. Keep one coherent record through the authorized batch. Checkpoints do not end authorization; completion or a specific blocker determines the next decision. A new batch must remain within authorized scope.
