# Remaining acceptance-test specification

Specified 2026-09-25 against `5826182`. These are expectations established before executable tests and fixes, not new acceptance evidence. [REMAINING-BATCHES.md](REMAINING-BATCHES.md) owns execution order/prerequisites/time limits; [IMPROVEMENT-TRACKER.md](IMPROVEMENT-TRACKER.md) owns completion; [UI-STATE-INVENTORY.md](UI-STATE-INVENTORY.md) owns individual visible states. The broader goal remains paused.

## Apply the trophy one batch at a time

First reconcile the named existing coverage and its source/artifact applicability. Extend the smallest missing check at the real boundary; do not duplicate a passing contract. Each row below is a scenario, not a mandate for a separate test method or a large initially failing suite.

For a defect: implement the expectation, demonstrate the intended assertion failure, make the smallest fix, rerun affected checks, then refactor. Compiler/setup failures, skips and broken runners are not red behavior tests. If an expectation already passes, record that fact without manufacturing a production change. Use a small deliberate fault only when needed to assess a suspect oracle; restore it before acceptance builds.

Independent oracles are fixed versioned fixtures, hand calculations, explicit identity/ordering expectations and preservation invariants. Never derive expected output with the production transformation being tested. Unchanged original bytes are a valid preservation check; paired encode/decode agreement alone cannot establish format correctness. Fake external transport, sensors and clocks while exercising real repositories, codecs and storage where relevant.

Layers: **U** focused JVM unit; **I** real component/files/codec integration; **A** Android Room/Keystore/service/lifecycle integration; **V** native UI on an identified artifact; **M** controlled measurement; **S** static/build/artifact check; **L** private live-service acceptance. A controller with a fake repository cannot establish repository durability.

Every row identifies its independent oracle and a plausible defect. Reuse references are starting points, not fresh passes. UI acceptance includes applicable pending/error/empty/content states, enabled actions after recovery, safe Back/cancel, and the inventory's 100/130/200% text obligations. Reuse inspected layouts; inspect complete text across scrolling for missing cases. Node existence alone is insufficient. Keep arithmetic/error permutations in lower layers instead of multiplying emulator journeys.

## B01 - Watch account lifecycle

Reuse: `WatchAccountStorageTest`, `WatchAccountHandlerTest`, `PresentationTest`, `AccountReleaseProbe`; [native lifecycle](verification/watch-account-lifecycle.json), [optimized sign-out](verification/watch-release-signout.json).

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B01.1 | Existing synthetic account; transport fails before renewal returns. Account survives repository recreation; no successful receipt. | Original ciphertext unchanged and literal owner retained. Catches deleting credentials or saving an incomplete replacement. | A real Keystore/atomic file; reconcile rejected-renewal coverage, extend for transport failure only if missing. |
| B01.2 | Prepared synthetic session in optimized app; demonstrably offline Check connection fails readably, releases controls and permits Back; subsequent inspection preserves account. | Fixed owner `release-synthetic`, unchanged ciphertext, actual usable actions and no success claim. Catches release-only error handling or stuck busy state. | V then scoped A private inspection after debug reinstall. Prove offline isolation before action; force-stop before network restoration. Debug inspection is not optimized in-process proof. |
| B01.3 | Cancel/expire receive window, use wrong node/replayed offer, or close during verification. No commit/receipt; fresh attempt remains possible. | Literal offer/node IDs, old account bytes, no receipt before verified durable commit. Catches late/replayed callbacks replacing credentials. | Reuse U/I handler and A storage; V only missing receive/timeout/retry presentation. |
| B01.4 | Valid replacement changes owner; expired/identity-changing renewal is rejected. Sign-out cancellation preserves; confirmation removes file and key. | Literal subjects, declared expiry, key/file absence; restored old ciphertext cannot recover account. Catches cross-account reuse or file-only sign-out. | Reuse A and optimized V sign-out. Successful optimized replacement/renewal remains X01 unless a supported controlled route exists. |

If valid renewal commits and the later profile/plan query fails, ciphertext may legitimately change. Assert retained account identity and no false overall success, not rollback of a valid token. Synthetic token shapes do not prove server signature verification. No endpoint overrides, blanket keep rules or internal-runner reconstruction.

## B02 - Watch install-over preservation

Reuse: `WatchUpgradeProbe`, tools/upgrade_probe.py; [watch upgrade](verification/watch-upgrade.json), [phone upgrade](verification/phone-release-upgrade.json).

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B02.1 | Identified older baseline -> same-key optimized candidate installs over it without clearing data or interposing debug across the upgrade. | Package/version/certificate/APK hash and R8 mapping read from artifacts. Catches testing a clean install or different/unoptimized app. | S prerequisite; record unsupported baseline/inspection prerequisites and pursue independent authorized checks. |
| B02.2 | Seed saved run, interrupted checkpoint, preferences/targets, encrypted synthetic account and uncertain-upload ledger. Upgrade preserves all. | Frozen pre-upgrade manifest: explicit IDs, counts, values, ciphertext and ledger phase/attempts. Catches reset settings, lost data/account or uncertainty reset. | A provisioning; V candidate history/settings/recovery; scoped A private inspection afterward. Do not derive expectations from candidate readback. |
| B02.3 | Open saved/interrupted entries and inspect uncertain upload. Recovery stays explicit; cancel preserves; uncertainty cannot create a fresh POST. | Same IDs/content and attempt count; original remains on cancellation. Catches silent recovery or duplicate sends after migration. | Existing real Room/queue tests plus missing optimized upgrade observation. Reuse unchanged phone upgrade. |

## B03 - Recording and recovery controls

Reuse: `CurrentPaceTest`, `RunSessionTest`, `SectionGuidanceTest`, `PresentationTest`, `PlatformFlowProbe`, `MusicIntegrationTest`; R1 reports, [finish retry](verification/finish-write-retry.json), [outage visibility](verification/outage-scroll-visibility.json).

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B03.1 | Controlled speeds/progress/pauses show distinct current, section and overall values; stale speed gives no current guidance. | Existing hand values: 3.850406068278632m/s smoothed result; cues at 10s/23s. Pause fixture: 20,000ms moving, 30,000ms elapsed, 150m, 7.5m/s average. Catches average substitution/pause leakage. | Reuse U; V reconcile fast/slow/in-range/stale, section/total, poor/missing GPS and absent-sensor presentation. |
| B03.2 | Ordinary finish cannot seal SQLite record. Stopped run retained, friendly error, no Resume; retry saves exactly once. | Same ID, nondecreasing committed counts/distance, no saved receipt before commit, stopped exercise afterward. Catches raw SQL error, loss or unsafe Resume. | A real-service 100% case already passes. Fill V 130/200% full-message/reachable-retry gaps. |
| B03.3 | Pause/resume/finish/discard is pending/fails. Bounded recovery; duplicate submissions and stale consent cannot affect another run. | Fixed command/run IDs, declared timeout and receipt ordering. Catches stuck busy state or stale command ownership. | Reuse U/R1 A; name missing V busy/error variants individually. |
| B03.4 | SKIP/FINISH/SAVE_LOCAL/DISCARD: Back/cancel preserves; confirmation affects only eligible same run. Section transition cues once. | Explicit command/cue sequence and unchanged data on cancel. Catches unconfirmed discard or duplicate transitions. | U combinations, existing A command boundary; V missing consent actions only. Audibility/haptics are H1. |
| B03.5 | Lock/ambient/background/recreation and totals/music navigation preserve live run; short touch/Back cannot stop locked run; unlock works. | Same run ID, single service session, continuing metrics and explicit synthetic media actions. Catches navigation starting another run or lock bypass. | Reuse U/A/V platform/music. Physical wet hands/other players/battery are H1; timing belongs B08. |

## B04 - Ready, readiness, plans and preview

Reuse: `PresentationTest`, `PlanReadinessTest`, `WorkoutPreviewTest`, `RunnaPlanCatalogTest`; tracked startup/readiness tools and UI reports.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B04.1 | No account/empty catalog/offline cache: truthful state; cached reviewed workout starts without auth/network. | Fixed catalog `run`/Tempo keeps selected 1000m step when later catalog says 2000m. Catches silent target substitution or login dependency. | I real RecordingFiles plus U; V missing cached-start/plan state. Live retrieval is X01. |
| B04.2 | Refresh pending/fails/cancels; late response after navigation. Cache remains usable, busy clears, newer selection/run cannot be replaced. | Original catalog bytes/IDs and controlled response order. Catches cache erasure or stale result wins. | I parser/files plus U ownership; V missing feedback only. |
| B04.3 | Locked/unsupported or changed preview; reload fails. Browsing never selects; Use binds reviewed revision; unavailable state remains explicit. | Literal workout/revision/steps; exact known totals, no invented mixed time/distance total. Catches stale preview or parse error treated as empty plan. | Existing U/I; reconcile PREVIEW V stale/reload failure. |
| B04.4 | Overview/readiness pending/fails -> no start with defaults; retry restores saved targets; denied then restored permission updates readiness. | Fixed stored values, no exercise start before cleanup, actual OS permission state. Catches default-target start or stale permission warning. | U delayed results; A permission restoration; reuse 100/130/200% V failures/Back. |
| B04.5 | START warning: cancel starts nothing; confirm starts reviewed selection once after preparation cleanup. | Fixed revision and command ordering; zero start on cancel. Catches consent reused for changed targets or duplicate start. | Existing U/A; one missing V consent path if needed. |

## B05 - Saved runs, routes, uploads and transfers

Reuse: `RecordingDatabaseTest`, `RunUploadQueueTest`, `RouteStorageTest`, `RoutePreviewTest`, `PresentationTest`, backup/phone tests and tracked history/detail/route tools.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B05.1 | History paging/read fails -> retain rows/summary, retry same offset; stale page cannot append after refresh. | Fixed ordered IDs/page membership and selected identity; source samples unchanged. Catches skipped/duplicated rows or late results hiding active run. | A indexed history + U delayed reads; reuse native paging/error layouts. Timing is B09. |
| B05.2 | Saved/interrupted/unreadable summary; DELETE/RECOVER require confirmation. Cancel preserves; failure stays recoverable; success requires persistence. | Frozen ID/original bytes/committed rows; reopen verifies deletion/recovery without reimporting deleted export. Catches browsing deleting data or premature success. | A files/Room plus U confirmation; V missing summary/retry states. |
| B05.3 | Upload POST response lost/cancelled; reopen/retry only checks receipt. Wrong receipt cannot confirm delivery. | Literal run/account/activity IDs, immutable bytes, one POST for uncertain send. Catches duplicate Runna activities or false success. | Reuse A queue/ledger tests with controlled transport; V missing queued/checking/error states. |
| B05.4 | Account changes, copy corrupts or signing is definitely rejected. Preserve source; block wrong owner; renew signing for same frozen bytes. | Literal owner/IDs, independently hashed bytes, unchanged original. Catches cross-account upload or payload drift. | Existing A queue + fixed U contract fixtures. A definitely rejected signing request differs from an ambiguous POST; no actual upload here. |
| B05.5 | Phone send pending/mismatched receipt -> no Received claim; matching durable receipt confirms exactly that run; navigation remains usable. | Fixed versioned receipt/run/digest, durable backup before receipt. Catches queued radio callback mistaken for saved backup. | I codec/backup + A storage + U coalescing; V missing feedback. Physical radio is H1. |
| B05.6 | Splits/targets and GPS route include missing legacy data, bad fixes, pauses/gaps. Keep correct values and explicit discontinuities; cancel returns to summary. | Hand-calculated splits, fixed segment membership/coordinates and absent-target state. Catches joining gaps or inventing historical targets. | U math + A persisted route; reuse V loading/error/long-list checks. Rendering speed is B09. |

## B06 - Settings, zones, targets and cues

Reuse: `PresentationTest`, `CueSettingsTest`, `CuePolicyTest`, `RunTextTest`, Material/design checks and [keyboard evidence](verification/zones-keyboard-done.json).

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B06.1 | Change units/lap/targets; save/recreate/reopen retains choices. Back/cancel preserves prior values where an explicit editor exists. | Literal choices and hand-converted display values with declared rounding; actual stored preferences. Catches UI-only updates or double conversion. | U conversion/coordination + A persistence; V remaining selected-state/navigation evidence. |
| B06.2 | Empty, out-of-range or unordered zones reject commit; correct via native keyboard -> Done/Save/reopen retains valid values. | Valid `120,140,160,180`; reject empty, `24,140,160,180`, `120,140,160,251`, duplicates and reversed values; accept ascending boundary case `25,100,150,250`. Prior preferences unchanged on rejection/cancel. Catches invalid ranges or keyboard trapping Save. | U invalid combinations, A persistence, V missing 130/200% native correction. Driver currently supports only font 1.0; do not remove its guard and claim enlarged acceptance. |
| B06.3 | Cue toggles/cadence and temporary mute behave separately; unavailable/error cue test releases controls for retry. | Literal preference values and independent event sequence; separate voice/vibration results. Catches permanent temporary-mute or one failed output reported successful. | U/I policy, A settings; reuse recent V cue-result evidence. Audibility is H1. |
| B06.4 | SETTINGS/ZONES/TARGET/CUES at enlarged text/accessibility retain complete labels, state and reachable primary/Back actions. | Actual line extents plus inspected captures and selected/enabled semantics for fixed inputs. Catches clipped Save/error or inaccessible toggle state. | V uncovered layouts only; static theme rules are supplementary. |

## B07 - Phone backup and account flows

Reuse: `PhonePresentationTest`, `PhoneAccountTest`, `PhoneBackupTest`, `PhoneAccountUiTest`, `PhoneTalkBackTest`; release-document-export, phone-text-visibility and phone-account-flows reports.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B07.1 | Empty/populated/paged backup, pending refresh/read failure and return from account retain useful content; retry recovers. | Fixed backup IDs/page order/content; no false Saved claim. Catches stale paging or failure becoming empty success. | I/A repository + U coordinator; V missing enlarged/pending/retry. |
| B07.2 | TCX/ZIP picker succeeds/cancels/write fails; restored result arrives during initial refresh. One complete export or truthful failure/retry. | Fixed run/sample manifest, independently parsed XML/ZIP content, one destination write. Catches truncated, duplicated or lost restored exports. | Reuse non-debuggable real-provider process-death report if applicable; V missing feedback. Fake picker does not replace this evidence. |
| B07.3 | Login/link pending/rejected/timeout/cancelled/superseded by sign-out. Retain old account on failure, clear password, release controls, reject late success. | Literal owner/receipt/node IDs; credentials absent from UI state/log evidence; no receipt before verified storage. Catches stale relink, retained password or unconfirmed connection. | Existing U/I/A; V missing cancellation/timeout/unconfirmed flows. Successful live auth is X01. |
| B07.4 | Actual TalkBack traverses/activates backup/account actions with enlarged text. Focus, feedback, secure fields and retry/cancel remain usable. | Observed focus/action/announcements against intended result; complete rendered text. Catches inaccessible feedback despite valid semantics. | V real accessibility service; record spoken-output/provider limitations. |

## B08 / B08R - Rendering investigation and conditional fix

Reuse: [FRAME-ACCEPTANCE.md](FRAME-ACCEPTANCE.md), frame-renderer-investigation, frame-timeline-reconciliation and gfx-tracing-control reports. This is a measurement decision, not an invitation to invent failing unit tests.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and entry gate |
|---|---|---|---|
| B08.1 | Review prior trials; identify a new variable, competing predictions and minimal discriminator, or leave P1 parked. | Retained outcomes exclude repeating frozen UI/pager/display/tracing/renderer guesses. Catches equivalent experiments relabeled as progress. | Review applicable evidence before experiments; no new discriminator means no capture. |
| B08.2 | Controlled experiments establish a supported cause or a precise remaining dependency; reconsider after two inconclusive experiments. | Preserve predicted distinctions, all windows/raw counters and artifact/workload identity. Catches observer effects and simultaneous variable changes. | M; traced pass is diagnostic. No cache/thread/process rewrite from a guess. |
| B08R.1 | Authorized fix for supported cause passes original repeated untraced workload, recording save/reopen intact. | Each applicable window >=100 frames, p95 <=34ms, jank <=10%; retain 12-window protocol and all results. Same run ID/data preserved. | M + relevant correctness evidence. Conditional authorization required; failed candidate stops, budgets unchanged. |

## B09 - Populated archive and IO/UI performance

Reuse: `LargeArchiveReleaseProbe`, `archivePerformance` in ArchivePerformanceProbe.kt, startup tools; optimized-large-archive-baseline, optimized-archive-tracing and archive-performance reports.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and entry gate |
|---|---|---|---|
| B09.1 | Frozen large catalog/six-hour recording yields complete first/deep pages, route and JSON/TCX. | Manifest of 10,000 catalog rows plus any separate long-run row, ordered IDs and 21,600 samples per specified stream; matching replay expects 64,800m/21,600,000ms. Catches skipped deep rows or truncation. | A/I correctness; prove optimized operations callable before timing. Record actual total, distinguish 10,000 from 10,001 fixtures; expected page membership cannot come from repository output. |
| B09.2 | Matching warm offsets 0/5000/9951 and JSON/TCX export repetitions preserve content within budgets. | History <=250ms, export <=5000ms, allocation <=256MiB; retain existing protocol/all repetitions. Catches quadratic paging or full export materialization. | M supported optimized operations only; internal trace duration is not lock-wait/render latency. |
| B09.3 | Populated cold-process startup/UI traversal has ready content and usable actions within matching declared budgets. | Matching ten-launch startup: median <=1500ms, p90 <=2500ms, max <=3000ms; frame limits only for equivalent workload. Catches reporting startup before content loads. | M/V; new workload budget justified before capture. Reuse unchanged small-history measurements. |
| B09.4 | Cold-storage claim has demonstrated cache state or remains unavailable. | Recorded process/cache/device state; force-stop alone means cold process. Catches cached reads reported as cold IO. | M feasibility; no destructive workaround or pass without predeclared metric/budget. |

## B10 - Long recording and memory

Reuse: [MEMORY-ACCEPTANCE.md](MEMORY-ACCEPTANCE.md), `NativeMemoryProbe`, full-buffer-memory and optimized-memory-baseline reports. Unsupported optimized internal measurements remain blocked.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and entry gate |
|---|---|---|---|
| B10.1 | Supported optimized six-hour replay through adapter/journal/Room preserves full recording with bounded working state. | 64,800m, 21,600,000ms, 21,600 directly queried rows per GPS/heart/cadence stream; <=4096 buffered entries. Catches dropped samples hidden by summary counters. | A/M; debug/old unminified replay cannot close optimized acceptance. Simulated duration is not six-hour endurance. |
| B10.2 | Warm-up then hours two-six; stall persistence/full buffer; deliver 100,000 post-stop batches. Retention bounded, stopped values sealed. | <=8MiB post-warm-up growth, <1ms mean adapter time, <64KiB allocation/simulated second; unchanged sealed distance/counts and <8MiB post-stop growth. Catches append-after-stop or unbounded histories/pending writes. | M existing definitions; no-ack simulation is separate from actual storage failure. |
| B10.3 | Keep buffer/detached checkpoint alive through observation; measured retention/capture within budgets. | <=8MiB buffer, <=8MiB additional detached state, <=16MiB capture allocation; expected accepted per-stream rows. Catches falsely low result due to compaction or released objects. | M preserve existing three-repetition protocol; separate compacted baseline and capture allocations. |
| B10.4 | Transient route/export/incoming-batch or total-process peak acceptance requires supported capture and justified metric/budget first. | No total-process peak budget currently exists. Distinguish retained heap, allocation, PSS snapshots and RSS high-water. Catches snapshots relabeled as peak memory. | M prerequisite open; no fitted threshold, simultaneous frames or runner reconstruction. |

## B11 - Reproducible prerequisites

Reuse: [ENGINEERING.md](ENGINEERING.md), wrapper/repository checks and [fresh-cache evidence](verification/fresh-cache-build.json).

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and gap |
|---|---|---|---|
| B11.1 | Fresh-checkout prerequisites locate/provision JDK17, SDK/CLI, Python, wrapper and local signing without admin install. | Pinned versions/checksums and official integrity metadata; no agent-specific paths required. Catches hidden local dependencies. | S and only newly unverified user-local bootstrap; consult current official sources when acquiring artifacts. Existing licenses remain reused. |
| B11.2 | Newly verified prerequisite path builds identified artifacts with documented remaining dependencies. | Actual logs/hashes and cache provenance. Catches an existing cached toolchain called a clean machine. | S/build; reuse empty Gradle-cache/isolated-SDK proof. Hosted CI stays unrun without remote; no publication. |

## B12 - Frozen candidate and final gates

Reuse: verify.ps1, tools/report_tests.py, repository/backup/private-component/release-surface checks; `ReleaseFlowTest`, `ServicePermissionTest`, `CallbackBoundaryTest` and security reports.

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and required evidence |
|---|---|---|---|
| B12.1 | Frozen candidate passes static boundaries, build/lint, required JVM/tooling and ordinary watch/phone Android suites, or reports failures explicitly. | Assertion/exit results and complete reports; no setup errors/skips called passes. Architecture negative fixture fails for forbidden dependency. Catches missing suites/layer crossing. | S/U/I/A milestone gate once; exact source/APK/R8 hashes. Historical test counts are not quotas. |
| B12.2 | External-host optimized start/pause/resume/save/restart/reopen preserves native progress and durable summary; service stops. | Distinct runner/app PIDs, non-debuggable/R8-renamed target, positive native pace/distance, same ID/content. Catches wrong artifact or summary without persistence. | V supported journey. Phone non-debuggable does not imply minified; rerun only invalidated specialized evidence. |
| B12.3 | Compiled backup/export/components and separate-UID attempts protect private data; valid supported callback/return still works. | Explicit denied side effects and manifest/resource policy; synthetic secrets absent from output; observed valid return. Catches exposed internals, leakage or security blocking legitimate use. | S + A/V real UID boundary. Denial alone does not prove functionality. |
| B12.4 | Review changed auth/upload/logging and account/upgrade/min-API evidence. Each claim is applicable or explicitly open. | Relevant source/dependency/schema/build diff against recorded artifacts; no credentials/private payloads in tracked evidence. Catches old passes presented as current release proof. | S and invalidated A/V only; fresh/reused matrix. Keep running commands through progress checkpoints and report criteria still blocked by specific prerequisites. |

## B13 - Reassessment of all categories

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and required evidence |
|---|---|---|---|
| B13.1 | Review current critical source/diffs and results. Each of twelve categories has grade, criteria, applicable proof, risks and exact gaps. | Original acceptance/category map, not counts or averaged grades. Catches grading a plan or stale baseline. | Targeted code/evidence review, including layers, async ownership/cancellation and test oracles; no whole-repository audit claim. |
| B13.2 | Reconcile scorecard/tracker/review/acceptance prose. No contradictory status or completion while required local/X01 gaps remain. | Actual scoped evidence for each closure; dates/artifact limits preserved; H1 excluded. Catches diagnostic pass becoming A+. | Documentation review; no artificial tests for prose/grades. |

## X01 - Live Runna acceptance

| ID | Setup/action and expected result | Independent oracle / defect caught | Smallest useful layer and required evidence |
|---|---|---|---|
| X01.1 | User privately signs in through supported phone route and links candidate; successful replacement/renewal keeps intended account binding. | User-confirmed intended account and actual service result; receipt follows verified durable commit. Catches local fake success rejected by real service. | L/V, credentials excluded from logs/captures. User interaction prerequisite; no replayed credentials or endpoint override. |
| X01.2 | Fetch actual plan/select workout. Sections/targets match source; reviewed snapshot remains usable offline. | Actual workout/section identities and pace/distance/time values compared with plan source. Catches parser drift/wrong workout linkage. | L; simulated catalog cannot close this. Retain only necessary nonsecret result metadata. |
| X01.3 | Upload explicitly selected synthetic completed recording. Matching Runna workout and actual Pace Insights appear. | Known recording identity/totals and corresponding remote result; inspect uncertain status before retry. Catches object upload without ingestion/linkage or duplicate activity. | L; server receipt and Pace Insights are distinct. Preserve originals; physical-watch install not implied. |

## Handoff to execution

**B01.2 is the first planned missing release check**, subject to offline-isolation and supported inspection prerequisites. Reconcile B01.1/B01.3/B01.4 coverage first; do not rerun every listed test. If the release route is unsupported, retain the exact gap rather than weaken authentication or add production test endpoints.

For each authorized batch update one evidence record with scenario IDs, source/artifact, chosen oracle, actual red assertion or already-passing result, minimal fix if any, commands/outcomes, reused evidence, residual dependency, elapsed time and cleanup. Keep completion in the tracker, not a second status ledger here. Existing authorization covers the batch through completion or a specific blocker; checkpoints require no renewed permission. A new batch must remain within authorized scope; this specification alone does not resume the broader goal.

The batch plan maps all fifteen watch destinations, nine confirmations, shared overlays/progress states, both phone surfaces and twelve engineering categories. These scenarios refine that scope. Unobserved inventory variants stay open even when a related test passes. No new features, framework, blanket mutation run, test ratio/count target, full-suite rerun for documentation or physical Samsung session is needed to adopt this specification.
