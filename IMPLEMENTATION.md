# Backlog implementation progress

Active goal: implement PW-001 through PW-035 in [BACKLOG.md](BACKLOG.md), retaining the complete scope and required validation. No item is complete yet. Goal creation was progress (authoritative goal state changed); this continuation changes code and adds verification evidence.

## 2026-09-11 — Safe catalog refresh prerequisite (PW-002)

Found that catalog selections used list offsets. Reordering or filtering the catalog between display and selection could start a different workout. Replaced these transient identities with the source workout ID, rejecting absent/duplicate IDs and mismatches between catalog and embedded plan identity. A removed selection now fails without changing the selected plan.

Added validated atomic catalog replacement for the upcoming download path. Malformed replacements retain the prior catalog; successful refreshes do not overwrite the separately selected plan snapshot. Incoming catalogs are bounded to 1,000 rows and 4 MiB; existing per-workout structural bounds remain enforced. IDs use a hash set for linear duplicate checking. Storage/validation stays in the data layer and is called through IO repositories.

Evidence:
- PlanCatalogTest: reordering/removal, duplicate identities, invalid replacement preservation, selected snapshot preservation.
- The original two expectations failed before implementation; retained at audit/plan-catalog-red.xml.
- 72 JVM/app tests passed, including architecture checks; lint and assembleDebug passed.
- No screen layout changed. The production Samsung watch is not advertising debugging; no installation or outdoor validation claimed.

PW-002 remains Partial: automatic network fetch, response conversion, timestamps/staleness UI, serialized refresh, and live verification still need implementation. PW-001 remains Partial: only developer-assisted session import/renewal exists. PW-003 remains unimplemented in the watch app. These are not being replaced with narrower success criteria.

## Next work

Build and test the authenticated plan response converter from the observed scheduled-week/day and StepV2 contracts, then integrate cancellable refresh with durable catalog storage and freshness status. The captured getActiveOrderForAppleWatch field accepts an optional input and exposes scheduled weeks/days; instant-workout query inputs need separate evidence. Keep unsupported/locked workout details explicit rather than guessing or manufacturing targets. Continue account linking and uploader work against verified contracts; do not close physical gates based on local tests.


## 2026-09-11 — Paginated plan download and refresh UI (PW-002)

This continuation is progress: new converter, authenticated paginated retrieval, repository refresh, freshness state, lazy workout list, and test evidence. Scope of the full goal is unchanged.

Implemented automatic refresh when opening Upcoming workouts with a saved session and a catalog at least 15 minutes old, plus an explicit Refresh workouts action. Automatic attempts within the same ViewModel are spaced at least one minute apart. Cached selection stays usable offline. Refresh has its own cancellable job, does not block navigation/settings, coalesces repeated taps, and is cancelled on navigation/selection or when recording becomes active. Revisions prevent late jobs from changing current UI state. Repository refreshes are serialized and commit only after conversion and cancellation checks. The selected plan snapshot remains unchanged.

Observed a material API distinction: getActiveOrderForAppleWatch returned only two weeks even when numberOfWeeks was increased. Narrow schema inspection located getActiveOrderWeeks. Live checks established one-based initialWeekIndex, FORWARD direction, and a 12-week page cap. Production now reads active plan identity/length, fetches every page, verifies identity/length consistency, rejects duplicate/missing weeks, and atomically saves only a complete result. Full conversion retains scheduled IDs, completion/skipped flags, dates, repeats, SI targets and conversational caps. Locked or unsupported workouts stay visible but unavailable. No training targets are invented and sourceOutdoor is not mislabeled as complete upload metadata.

Live read-only verification from the authorized diagnostic phone session: HTTP 200, zero GraphQL errors, three requests, complete coverage of 22 weeks, 87 scheduled runs, eight runs with section details and 17 locked weeks; approximately 31 KB total response data. No activity was uploaded and no tokens or personal response bodies were persisted. See audit/plan-live-query.json and audit/check_plan_query.py. Intermediate schema/window findings are retained in the other audit/plan-*.json and schedule-pagination.json files.

Limits: UI renders rows lazily; conversion is off the main/recording thread; HTTP and aggregate page data are bounded to 4 MiB, schedules to 200 weeks/1,000 runs, and existing recursive/expanded-step bounds remain. This is structural bounding, not a measured Samsung battery/performance result.

Verification covers converter targets/unsupported/locked/malformed data, complete pagination/identity changes/gaps, stale/fresh refresh, duplicate taps, navigation cancellation, retained offline selection and selected snapshot preservation. Initial converter red evidence is audit/plan-converter-red.xml. review_plans.py exercises the actual UI with fake refresh/locked/offline states at normal and 1.3 font scale; screenshots were inspected. Live GraphQL checks are separate from this fixture UI evidence.

PW-002 remains Partial pending on-watch encrypted-session/network/storage validation, device offline/reconnect testing, and verifying how source plan revisions affect an already-selected (but not running) workout. This iteration covers scheduled training-plan runs; instant/shared workouts are not in the user's training-plan requirement and have not been added. PW-001 normal linking and PW-003 completed-run upload remain next core work. No backlog item is marked complete solely from these local checks.

Final verification: 103 tests passed across JVM/app and Android instrumentation, with build and lint passing. Combined report: audit/plan-refresh-verification.json.


## 2026-09-11 — Streaming TCX export engine (PW-005)

This continuation is implementation progress; the goal remains active with all 35 IDs in scope. Prioritize a loss-preserving export contract before adding the phone transfer UI. PW-001 remains open: the inspected Amplify OAuth assertion functions are generic library code, not evidence of an app-owned callback configuration. No unverified sign-in flow or credentials were submitted.

Added a data-layer TCX exporter and an on-demand RecordingArchive.exportTcx operation. It accepts only readable, sealed recordings, retains the canonical JSON, writes through a temporary file with fsync and atomic replacement, and removes partial files after failure/cancellation. Deleting a run also deletes its derived TCX. A callback lets the eventual coroutine transfer caller check cancellation. No UI, transfer acknowledgement, or automatic upload was added in this step.

The exporter merges exact GPS/heart timestamps using two forward disk cursors, with no sample resampling or full route allocation. It preserves individual HR samples even during pauses, cumulative distance, elevation, speed extensions, lap distance and moving time. It separates tracks at pause/resume and GPS gaps over 15 seconds; timestamps remain in UTC and missing coordinates remain absent. Lap totals, ordered/in-range timestamps, numeric ranges and pause events are validated. Input is bounded to 128 MiB, metadata depth to 16 and individual arrays/objects to 20,000 members; XML uses Android's native serializer. Three sequential file scans are O(n); retained sample data is one item per cursor plus bounded metadata. This is not a measured peak-heap or physical battery claim.

TCX has required per-lap fields absent from our old recording contract. Calories=0 and TriggerMethod=Manual are explicitly documented placeholders in lap Notes, not measurements or reconstructed trigger information. Intensity uses the TCX Active default. The canonical JSON remains necessary for source metadata and exact pause event records; per-lap calories, cadence history, recovered/interrupted provenance, and distinct manual/section/automatic lap labels still need richer export contracts as their backlog features land. No FIT exporter or commercial-service import is claimed.

Evidence: the first three contract tests failed against the unimplemented exporter (audit/tcx-red.xml). Six added Android tests now cover exact timestamps/laps/HR, pause/GPS gaps, indoor/empty runs, malformed/unfinished/order errors, atomic failure/cancellation, archive sealing/deletion, and long exports. Combined existing checks: 109 passing tests (6 core, 75 app, 28 Android), build, lint and boundary rules. See audit/tcx-verification.json. The emulator test APK was rerun directly after Gradle's cleanup so the fixture could be retrieved; the final debug app remains installed on the emulator.

Independent validation: Garmin's TCX v2 and Activity Extension v2 schemas accept the fixture; python-tcxparser 2.4.0 reads the expected 40 m, 28 moving seconds, six HR values and five positions. The reader is audit-only, not an app dependency. Repeatable check: audit/check_tcx.py; result: audit/tcx-independent-validation.json. No account upload occurred. Synthetic 15/60/180-minute exports took approximately 112/117/267 ms in a single emulator diagnostic pass, with 901/3,601/10,801 samples and outputs up to 3.8 MB. Warmup affects these timings; they are not Samsung benchmarks. See audit/tcx-performance.json.

Next PW-005 step: a user-initiated watch-to-phone transfer and a phone save/share flow using Wear OS Data Layer, with durable receipt verification, retry, and retained local recordings. Do not expose an "exported to phone" status before that receiver exists and confirms persistence. PW-005 remains Partial; no backlog item is closed by this engine alone. Continue normal account linking and completed-run upload after the transfer foundation; physical watch gates remain open.

References:
- Garmin schemas: https://www8.garmin.com/xmlschemas/TrainingCenterDatabasev2.xsd and https://www8.garmin.com/xmlschemas/ActivityExtensionv2.xsd (local audit copies only).
- Independent reader: https://github.com/vkurup/python-tcxparser
- Wear OS transfer guidance: https://developer.android.com/training/wearables/data/client-types and https://developer.android.com/training/wearables/data/overview


## 2026-09-11 — Phone companion, backup delivery and document flows (PW-005)

Previous goal turn was progress (TCX implementation and evidence); this continuation is also progress. The full 35-item goal remains active, with no completed-backlog claim.

Added :phone and :backup modules, a versioned SHA-256-verified ZIP contract, an on-demand watch offer, a phone WorkManager receiver, durable matching receipts, retry/cancellation behavior, a phone backup list and Android document saves for TCX/full ZIP. Watch Summary now distinguishes queued from received and keeps deletion separate. Presentation jobs remain independent of navigation and sensor recording. Data/logic/UI boundaries are enforced for the new module. Full implementation, limits, usage and validation scope are in PHONE-BACKUP.md.

The test-first package expectations failed before implementation; six shared tests now cover the package lifecycle and rejection/repair paths. A synthetic 5 km/30-minute recording created by the watch's real archive/exporter was stored and saved by the phone implementation. Both TCX and ZIP DocumentsUI outputs matched byte for byte, and cancel retained the source. Independent Garmin schema validation and python-tcxparser confirmed 5,000 m, 1,800 moving seconds and 601 HR samples. Actual UI screenshots were reviewed at normal and enlarged font scale. Two source-encoding issues were corrected. A Windows generated-JAR lock was resolved by stopping a confirmed idle Gradle daemon, then successfully rebuilding.

Final evidence is audit/phone-backup-verification.json: 124 passing tests (6 core, 78 watch JVM, 6 backup JVM, 4 phone JVM, 29 watch Android, 1 phone Android), both APK builds and lint. Matching application IDs/signing certificates were checked. Build wrapper safeguards now reject wrong-device or mixed-module instrumentation; existing unqualified watch instrumentation remains scoped to :app. See audit/instrumentation-guards.json.

The tested companion APK was installed on the connected SM-S947U phone, without launching it or adding synthetic data. Only the phone was advertising Wi-Fi debugging; the physical SM-L715U watch could not be updated. Therefore PW-005 stays Partial pending real wireless delivery/reconnect/process-loss/device performance validation. Existing emulator throughput figures do not establish radio or Samsung battery performance. No Runna uploads, sign-in changes or publication occurred.

Next: validate the real watch/phone Data Layer path when the watch is available, including receipt and retry. Continue PW-001 normal account linking and PW-003 completed-run upload using the verified phone transport foundation. Other backlog items and hardware gates remain in scope; no narrower success condition replaces them.


### PW-001 — observed email sign-in contract and native phone adapter (2026-09-11)

Traced the app-specific email handler to an explicit `USER_PASSWORD_AUTH` call, distinct from generic SDK availability. Added a native phone adapter and nine behavior tests; all 13 phone JVM tests, phone lint and APK build pass. Request cancellation closes the call, response size is bounded, credentials retain their exact password text, errors are sanitized, and challenge responses cannot be mistaken for authentication. No live credentials, sign-in attempts or installation were used. See RUNNA-SIGN-IN.md and audit/phone-signin-adapter.json.

PW-001 remains Partial: the adapter is not wired into a user-facing screen, encrypted storage, API verification or watch handoff. The existing phone APK installed on the physical device remains the earlier backup companion build. No backlog item is closed by this step.


### PW-001 — phone account UI, secure session lifecycle (2026-09-11)

Replaced the adapter-only state with a usable phone account screen and repository. Added API verification before storing, Android Keystore/AES-GCM/AtomicFile persistence outside backups, renewal with subject consistency and refresh-token retention, cancelled-request/password cleanup, confirmed local sign-out and fixed error categories. Kept network and storage outside presentation. The real credential screen blocks screenshots and credential instance-state restoration; UI screenshots use a separate synthetic debug screen.

All 108 JVM tests (including five new account presentation tests), both app builds/lints and six phone Android tests pass. Keystore tests demonstrate recreation, no cleartext credentials, verification-before-commit, prior-session preservation, refresh/revocation, identity-switch rejection, corrupted ciphertext rejection and deletion. See RUNNA-SIGN-IN.md and audit/phone-account-verification.json. Backup TCX/ZIP document flows still pass. Installed the phone build on SM-S947U and asked the user to test sign-in privately; awaiting their result. PW-001 is still Partial: secure watch handoff, additional/social auth and own-account/device evidence remain open. No new watch build was installed and no backlog item was closed.


### PW-001 — explicit phone/watch session handoff (2026-09-11)

Implemented transient Wear Data Layer RPC linking with watch receive-window/challenge, reachable-device discovery, phone confirmation and a request-matched receipt only after watch verification/encrypted storage. Added strict bounded codec, one-node/one-claim window, lifecycle cleanup (including late registration), recording-state guards and cancellation/unknown-outcome messaging. The watch's waiting screen keeps Cancel directly visible. See ACCOUNT-LINK.md for contracts, instructions and limitations.

119 JVM tests, 32 watch Android tests and six phone Android tests pass; both apps build/lint. Emulator UI flows use synthetic repositories and do not prove wireless delivery. New builds installed on emulators only; the physical phone retains its preceding private sign-in test build, and no physical watch currently advertises debugging. Real account/paired transport validation remains open and PW-001 stays Partial. No other backlog item was closed. Next core implementation: PW-003 durable upload queue using the already generated native recording envelope and signed-upload contract, with processing confirmation distinct from HTTP upload success.


### PW-003 — durable upload queue and saved-run controls (2026-09-11)

Implemented byte-identical, checksum-bound native recording snapshots and an independent Room delivery ledger; authenticated signing/receipt adapters; cancellable multipart POST; and unique, constrained background work. The flow binds the original account and recording ID, verifies planned-workout availability, checks ingestion before sending, renews expired signing and preserves uncertain POSTs for receipt checks instead of automatic resends. Original recordings remain intact; local deletion cancels work and retains minimal duplicate-prevention metadata. Active recording cancels/defer uploads, and startup queue repair no longer blocks Start (regression reproduced before the fix). Large JSON validation remains streaming and cancellable.

The saved-run screen now provides explicit upload confirmation, live ledger status and Check / retry, with separate queued/sending/awaiting/received/auth/review states. A matching activity confirms ingestion, not Pace Insights availability. Local UI review at 1.0/1.3 font scales caught excessive status spacing, which was corrected. The full review passed; scrolling remains available for enlarged text and long messages.

127 JVM tests including boundary rules and 41 watch Android tests pass; both apps build/lint. The phone's six Android tests passed in the preceding account-link step and were not rerun here. Signing-only live probes verified the exact file-key, MD5 and expiration policy; read-only lookup found the prior test activity and returned null for an unused UUID. No new activity was uploaded, credentials were not captured, and no physical device was updated. See UPLOADS.md and audit/upload-verification.json for contracts, evidence and limits.

PW-003 stays Partial pending real account/watch upload, linked workout/Pace Insights confirmation and Samsung reconnect/reboot/expiry/power validation. PW-001/002/005 and physical PW-004 gates also remain open. Continue with independent backlog implementation, beginning full workout preview (PW-006), while awaiting the private sign-in/device response. All 35 items remain within the active goal; no production/physical requirement is closed by these local tests.


### PW-006 — full workout preview (2026-09-11)

Workout selection now opens a preview of ordered stages and every expanded repeat, pace bounds, and only the totals the inputs establish. Mixed distance/time sums are labelled separately; no total distance is invented for timed stages. Unavailable, removed and blank-reason workouts receive an explanation and cannot be selected. Ready can preview the frozen selected snapshot offline. Use workout verifies the reviewed revision, follows existing permission/preparation handling and returns to Ready without starting a recording. Back returns to the catalog; late loads cannot replace an active run screen.

Data/JSON/hash work stays behind the repository, presentation uses platform-independent preview values, and a lazy list bounds composed stages. Existing parser limits remain (300 expanded stages). Added four storage/total tests and two navigation regressions. All 133 JVM tests and architecture rules pass; both apps build/lint. Local 1.0/1.3-font UI flows and the updated catalog refresh/offline regression pass; screenshots inspected. See PREVIEWS.md and audit/preview-verification.json. No API calls or physical device updates were made. Existing sensor/recording instrumentation was not rerun for this preview-only change; its prior 41-test result is not new hardware evidence.

PW-006 is Validate for Samsung usability. Existing PW-001 through PW-005 gates remain open, including private sign-in response and physical watch availability. Broader selected-plan staleness before Start belongs to PW-002/PW-030 and is not claimed solved by revision checks at selection. Next: configurable cues (PW-010) and upcoming section/countdown (PW-018), then readiness/cue test (PW-030). The active goal remains the entire 35-item backlog.


### PW-018 — next-stage display and optional timed countdown (2026-09-11)

Added the actual upcoming expanded stage to the recording snapshot and run totals page, including distance/duration and pace bounds; the final prescribed section is explicit. Added a persisted, default-off timed countdown with one cue per section, pause-aware remaining moving time and no stale/zero-time announcement. Existing section-transition/speech priority is preserved; countdown temporarily suppresses pace cues. No additional timer, sensor subscription or recording/export field was added.

All 135 JVM tests, architecture checks and 41 watch Android tests pass; both apps build/lint. Local UI at font scales 1.0/1.3 and preference persistence passed. A transient emulator frame artifact was checked again after settling; the final-section display was intact. Only the phone still advertises debugging, and the private sign-in response is still pending. No physical devices, account state or uploads were changed. See SECTION-GUIDANCE.md and audit/section-guidance-verification.json.

PW-018 remains Partial. Timed countdowns are a foundation, not a narrowed completion definition: distance-stage warning behavior, PW-010 separate cue channels/cadence/in-run mute/unified priority and Samsung audio/haptic/timing validation remain outstanding. Continue those features next, retaining the complete 35-item active goal and all earlier physical/account gates.


### PW-010 — independent cue channels, cadence, reminders and temporary mute (2026-09-11)

Added separate pace/section/distance/time voice and vibration preferences, 30/60/120-second repeated pace guidance, optional km/mile and 5/10/15-minute moving-time reminders, and recorder-owned pace mute for the current run. The master voice switch and legacy defaults are retained. Mute is available near the top of run totals after one swipe and while paused; it does not reset measured speed or change section settings. A preference-only mute command does not create a recording checkpoint.

Replaced scattered service cue gates with a bounded domain CuePolicy. It preserves pace stability filtering, coalesces delayed milestones and prioritizes section > countdown > distance/time > pace. Regression tests exposed and fixed swallowed milestones under muted sections, blocked countdown preemption and stale reminders following a long pause. Audio focus/TTS remain native on the existing recorder owner; haptic-only higher-priority requests stop lower-priority speech. Recording/export timing and distance calculations are retained.

All 143 JVM tests and layer rules pass, both apps build/lint, and 44 watch Android tests pass including preference migration/persistence and the owner timing diagnostic. All channel toggles, cadence/interval cycles, process recreation and running/paused mute passed local UI review at 1.0/1.3 fonts; the final mute-placement check confirms visibility after one swipe. The final production delta after instrumentation was only moving that button. The policy diagnostic measured median 4.83 microseconds/tick without pauses and 18.02 with 100 pause/resume pairs; this excludes platform audio/settings/power and does not establish Samsung battery performance. See CUES.md and audit/cues-verification.json.

PW-010 is Validate pending Samsung audio/haptic/headphone/media and long-run checks. Only the phone still advertised debugging; its private sign-in screen/logs were not touched and no physical APK was updated. PW-018 remains Partial for distance-stage warnings and physical validation. Continue PW-030 readiness/cue testing and remaining guidance, then the other prioritized features. All 35 backlog requirements and earlier account/upload/backup/physical gates remain in the active goal.


### PW-030 / PW-002 — pre-run readiness, cue test and reviewed start (2026-09-11)

Added a pre-run page with offline selected-plan status, catalog-age/change/unavailability warnings, existing live GPS status, read-only sensor/permission checks, connected audio outputs and vibration support. A one-off native speech/haptic test uses the existing audio-focus helper, bounded asynchronous initialization/completion and unconditional resource cleanup. It does not start an exercise or upload. Navigation, Activity stop and a recording cancel it; Start waits for cleanup. Available outputs and engine completion are labeled honestly, without claiming physical audibility or an actual TTS route.

Start now captures a selected-plan revision and target, combines GPS/plan warnings in one confirmation, and validates/consumes the same offline snapshot in RunService before starting Health Services. A corrupt selection fails, and changing/clearing selection cannot silently change the reviewed run. The catalog remains bounded and on IO; capabilities have a five-second bound, speech ten seconds, and there is no added recording timer or sensor stream. Red tests caught ignored plan warnings and late starts after navigation before implementation.

All 151 JVM tests (including architecture boundaries), both app builds/lint and 45 watch-emulator Android tests passed. Native inspection and a canceled test retain exercise state/preferences and do not create RunService. Normal/enlarged-font readiness, cue result, warning/cancel and start flows passed with synthetic controllers. The final change after instrumentation shortened warning text; app unit/lint/build checks passed again. See READINESS.md and audit/readiness-verification.json for the final UI evidence.

PW-030 is Validate pending Samsung GPS/permissions, actual speaker/headphone/haptic behavior and lifecycle/energy checks. PW-002 remains Partial for earlier physical account/network/offline gates. Physical phone sign-in was not inspected or overwritten, and this APK was installed only on the watch emulator. All 35 items remain the active goal; next work can continue with manual/automatic lap controls and the other prioritized running features without waiting on the unavailable physical watch.


### PW-012 — independent automatic distance laps (2026-09-11)

Added Off / km / mile settings captured at run start, independent timestamped cumulative-distance split calculation and separate live count. Splits interpolate moving-time crossings through the recorded pause timeline, reject duplicate/old/regressive/nonfinite readings, retain explicit partial splits and protect against pathological batch allocation. A 1,000-mile regression exposed an exact-boundary floating-point floor error; comparison against the next distance multiple fixes it.

Automatic split reports are stored in local metrics, journal checkpoints and verified backup metrics.json. Database reopen/recovery preserves the committed report. Native Runna lap/section data is unchanged. Existing TCX still exports manual/section laps; standard automatic-split export remains work to finish, not a waived requirement. No additional sensor, timer, network job or thread was added.

All 158 JVM tests, layer checks, both app builds/lint and 48 watch-emulator Android tests pass. Settings cycling/recreation and separate live counts passed normal/enlarged-font UI checks; screenshots inspected. Native recovery/verified-backup and preference tests passed. The recorder-owner diagnostic measured enabled medians 10.60/24.93 microseconds per tick for 0/100 pause pairs (disabled 5.27/5.45), including periodic metrics serialization but excluding storage/sensors/energy. See AUTOMATIC-LAPS.md and audit/auto-laps-verification.json.

PW-012 remains Partial for standard automatic-split export and physical Samsung gates. Only the emulator received the APK; private phone sign-in and all earlier device/account/upload gates remain untouched. Continue PW-012 export/post-run integration, then remaining prioritized items. The active goal still includes all 35 backlog IDs.


### PW-012 / PW-005 — standard automatic-split TCX export (2026-09-11)

TCX export now consumes the independently recorded automatic-lap report when present. It validates boundaries, interval/count, partial data and aggregate distance/moving/elapsed time; completed splits use Distance triggers and a final remainder uses Manual. Exact-boundary trailing pause time is represented explicitly and recorded in lap Notes. Malformed/incomplete reports do not replace a previous export. Native recording JSON retains section/manual laps, and backup metrics retain the original automatic report. Route and HR samples continue through the existing streaming exporter without invented coordinates or resampling.

All 161 JVM tests, architecture checks, both app builds/lint and 51 watch-emulator tests pass. Garmin XSD and python-tcxparser independently validate three fixtures: partial split, exact-boundary pause tail and preserved GPS/HR samples. The GPS fixture reports the expected full 2,500 m distance with all six original samples. For GPS-free files the reader's overall distance property is zero because it depends on trackpoints; its parsed lap distance totals are correct. This limitation is recorded explicitly. No screens changed, so prior normal/enlarged auto-lap UI evidence remains applicable. See audit/auto-tcx-verification.json.

PW-012 is Validate pending physical Samsung gates. Rich post-run section/lap review, achieved-versus-target pace and route presentation remain PW-007; continue those and touch-lock controls next. PW-005 and earlier account/device gates retain their existing status. No physical phone/watch, API, account or upload was changed. The goal remains all 35 backlog items.


### PW-008 — deliberate touch lock and recovery (2026-09-11)

Added Lock touch on run totals and a locked live-metrics surface with fixed status/recovery controls. The ViewModel blocks accidental control/navigation/settings actions while snapshots continue; it does not issue recorder commands on lock/unlock. Lock state belongs to one active recording and clears on completion/identity change. Existing confirmations must be resolved before locking. The native Wear button exposes a labeled long-click unlock action; short taps and Back cannot expose run controls.

All 163 JVM tests and layer checks pass; both apps build/lint. Emulator UI checks verify normal/enlarged text, repeated short taps, Back, scrolling, accessible long-click semantics, hold recovery and working Pause afterward. Home/return and font configuration preserve lock. Visual review found a disappearing unlock label after scrolling; isolating the button in a bounded offscreen layer fixed the reproduced case, and final gesture/screenshots passed again. No service, sensor, cue policy, data format or worker changed, so prior recording/storage instrumentation was not presented as a new run. See TOUCH-LOCK.md and audit/touch-lock-verification.json.

PW-008 is Validate pending physical Samsung sweaty handling, TalkBack, ambient/app return and simultaneous cues. Hardware buttons remain PW-009. Only the emulator received the APK, and all private account/device gates remain untouched. Continue rich post-run review (PW-007) and the remaining prioritized backlog; all 35 IDs remain the goal.


### PW-007 — recorded-target split review (2026-09-11)

Added Review splits near the saved summary's main actions. Section/manual splits show recorded distance, moving duration and achieved average pace against the original captured pace bounds. Automatic laps remain a separate group. Targetless stages and recordings without saved targets are explicit, invalid optional automatic reports do not hide valid manual splits, and recovery identifies data retained through the last committed checkpoint. Current catalog/selection changes cannot replace saved targets.

New local metrics preserve a versioned expanded target snapshot; native Runna JSON remains unchanged. Native review reads the metadata-only database envelope, while legacy review uses bounded streaming header parsing. Repository work stays on IO, navigation rejects stale results after recording starts, and UI uses lazy rows/rotary scrolling. Unsealed legacy records are rejected. Existing biometric values retain field-for-field verification alongside separately asserted review metadata.

All 168 JVM tests and layer rules, both app builds/lint, and 53 watch-emulator tests pass. Normal/enlarged UI checks cover pace comparison states, independent auto laps, missing targets and return to Summary; final screenshots inspected. The recorder-owner diagnostic measured target capture/serialization at median 22.46 microseconds with no plan and 1.61 ms with a valid 300-section repeated plan (20,333 bytes), excluding disk/sensors/energy. See POST-RUN-REVIEW.md and audit/split-review-verification.json.

PW-007 remains Partial: route display, sample-gap/missing-route presentation and physical Samsung validation are required next. This does not redefine review as splits only. No physical phone/watch, credentials, API or upload was touched; earlier account/device gates remain open. All 35 backlog items remain the active goal.

### Engineering cleanup and PW-007 route review (2026-09-11)

Completed the local engineering cleanup requested after the backlog/test audit: private Git history with separate behavioral/formatting commits, checksum-verified Gradle wrapper, environment-configured build, pinned formatter, architecture/coverage gates, requirement-to-test map, improved assertions, explicit diagnostic separation and three deliberate-fault checks. Added a prepared CI workflow; no remote/publication was performed.

PW-007 now has a bounded north-up GPS trace with endpoint markers, explicit missing/invalid sample notices, pause/gap breaks and cancellation. Native and legacy readers are checked against each other, with independent reducer fixtures. Integration testing caught zero missing-count calls incorrectly introducing gaps; the shared fix and failing-then-passing regression are retained. Local visual review also corrected empty-route layout, trace sizing and two corrupted caption separators.

Current evidence is consolidated in ENGINEERING.md and verification/engineering-cleanup.json. The full suite baseline is 176 JVM tests, 53 watch-emulator correctness tests and six phone-emulator tests; timing-only diagnostics are no longer mixed into those counts. Both apps built from a fresh checkout. Physical Samsung step 9 is explicitly deferred by the user, so account/upload/backup/outdoor gates remain open. This completes the local cleanup, not the entire 35-item product backlog.
