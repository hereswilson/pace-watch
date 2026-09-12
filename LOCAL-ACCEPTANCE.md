# Local engineering acceptance goal

Baseline: d65881c. Goal remains open. Grades require evidence, not test counts. Physical Samsung installation and step 9 remain excluded and pending. Existing reports establish a baseline; they do not establish completion of this goal.

## Pass 1: accounts and durable data

- Production accepts credentials only through explicit verified phone handoff. Legacy plaintext provisioning cannot replace an account; leftover setup files are removed without parsing or network access.
- Rejected, expired, cancelled and interrupted account replacement preserves the previous encrypted session. Renewal cannot change account identity. Sign-out clears locally owned session material.
- Supported install-over upgrades preserve recordings, targets, settings, account and upload ledger. Interrupted migration remains recoverable; no destructive fallback.
- Recording failure preserves committed samples and reports uncommitted loss honestly. Prolonged storage failure has an explicit behavior and resource limit backed by tests.

## Pass 2: correctness and failure evidence

- Replay traces through production sensor/recording adapters, with independent time/distance/section expectations and stated tolerances. Include stops, GPS gaps/jumps, batching, pauses and mixed interval boundaries.
- Seeded property/adversarial checks cover conservation, monotonicity, stale samples, sealed recordings and retry behavior. Targeted mutations must fail for the intended assertion, not infrastructure errors.
- Long recordings and crashes at durable transitions preserve committed data, safe retry and exactly-once local transitions. Do not claim server exactly-once delivery without a server guarantee.

## Pass 3: complete flows and integration

- Review every watch and companion screen/state, including error, loading, empty, offline, large-font and accessibility paths. Retain screenshots and distinguish automated semantics from human usability review.
- Current production authentication, plan download and upload contracts must be exercised with the authorized account and an identified synthetic recording; inspect resulting workout linkage and Pace Insights. Never treat a simulated receipt as live acceptance.
- Emulator/fault-injected transport tests cover disconnect, timeout, cancellation, stale receipt and retry. Physical pairing behavior remains pending.

## Pass 4: repeatability and performance

- Measure release-like startup/frame, memory/allocation, sustained recording, large history and export behavior with repeatable fixtures and explicit software regression budgets.
- Verify clean-environment builds, release behavior and supported upgrades. Record dependency/toolchain prerequisites and distinguish cached builds from fresh provisioning.
- Apply risk-based targeted checks after changes and full gates at milestones. Extract responsibilities only when it improves isolation; preserve architecture rules.

## Final assessment

The [provisional 12-category scorecard](LOCAL-SCORECARD.md) consolidates demonstrated evidence, material gaps and the remaining work order at baseline 587528c. It is not final certification; no category is yet certified A+.

Grade all 12 categories from the evaluation: running usefulness; measurement correctness; UX flows; visual/accessibility; reliability/data integrity; performance; Wear OS compatibility; interoperability/offline; security/privacy; maintainability; test quality/diagnostics; delivery/support. For each, record criteria, result, evidence and remaining risk. An A+ local result requires every applicable local criterion demonstrated. Outdoor accuracy, Samsung battery/thermal behavior, outdoor/wet-hand usability and actual paired-watch reliability remain explicitly unvalidated. Do not average away failures or redefine incomplete criteria as passed.

## Progress

- Active-run frame acceptance now has a reproducible failure: 34–43% reported jank against the unchanged 10% limit, despite 18 ms p95 and continuous recording. Settings in the same instrumentation/input path passes at 0–0.2%. [Evidence](verification/running-frames.json). Differing frame deadlines and submission/GPU timing narrow the investigation, but root cause and fix remain unproven. Performance is provisionally B; this criterion is not complete.

- Large-history and export backend budgets pass three release repetitions: 45 history-page reads over 10,001 rows take 13.7–24.1 ms; six-hour JSON export 321–355 ms and TCX 324–349 ms. Independent parsers retain all 21,600 expected points/samples. [Evidence](verification/archive-performance.json). This closes the declared warm archive-operation workload, not UI frames, cold IO, route preview or process peaks.

- Full-buffer release memory extension passes three repetitions: 640 KiB retained to fill the buffer, 244–248 KiB for a detached checkpoint, and 1,760 KiB allocated during first capture, within the predefined 8/8/16 MiB budgets. Exact row-count and post-stop checks pass. [Evidence](verification/full-buffer-memory.json). The harness accounts for biometric summary compaction; this establishes retained byte cost, not process/export peaks or physical memory behavior.

- A successful cold start with a lost response previously cleared the session after GPS samples arrived. The regression failed on the lost ID. Recovery now checks ownership, pauses an uncertain run and checkpoints it; confirmed empty rejection still cleans up. Both emulator cases pass with retained ID and nondecreasing accepted GPS count/distance through save; the full local gate passes with 188 JVM tests. [Evidence](verification/start-failure.json). Warm-up and compounded failures remain separate open cases.

- Lost successful platform responses exposed stale local pause state. RunService now reconciles confirmed paused/active/ended callbacks even while busy. The pause assertion failed before the fix; all four lost-response state/retry cases, four rejection cases, four pressure cases and 68 ordinary watch Android tests pass. The full local gate passes with 188 JVM tests. [Evidence](verification/lost-response.json). Start failures and arbitrary callback reorderings remain open.

- Four native-service request rejection/retry cases pass on the Wear emulator: pause, resume, and end requests for finish/discard. The session ID, committed GPS count/distance and platform ownership survive rejection; busy clears and retry saves or deliberately discards. No production changes. [Evidence](verification/request-rejection.json). Initial start failures, lost-success responses and arbitrary repeated schedules remain open.

- Actual phone TalkBack now passes a bounded account journey using virtual-touchscreen events: next-item swipe, Sign in activation with blank-input guidance, and Back activation. Two hardware runs pass and restore all settings; prior app-injected swipes did not move focus. No production change needed. [Evidence](verification/phone-talkback.json). Remaining screen-reader flows and spoken-output assessment stay open.

- Companion accessibility headings added after two expected red regressions. Account label associations/focusability and polite feedback remain verified. All 14 ordinary phone Android tests and 20 phone JVM tests pass, with build/format/lint. [Evidence](verification/phone-accessibility.json). TalkBack is installed; actual phone navigation and announcements remain the next separate acceptance step.

- Enlarged companion account journeys pass at 130/200% with actual taps: sign-in, failed replacement with retained-session guidance, connection check, link cancel/confirm and sign-out cancel/confirm. Representative screenshots inspected; native dialog buttons remain readable and reachable. [Evidence](verification/phone-account-layout.json). No production changes or live credentials; remaining dynamic variants and TalkBack remain open.

- Companion inset defects fixed: the focused password remains above the keyboard and scrolled text stays below system bars, including at 200% text. Native parent-container insets and an actual-inset geometry probe pass at 100/130/200%; 20 phone JVM and 12 ordinary phone Android tests pass, with build/format/lint. Two regression assertions failed before implementation. [Phone layout findings](PHONE-LAYOUT.md) and [evidence](verification/phone-layout.json). Signed-in/error/dialog enlarged layouts, TalkBack and remaining phone journeys stay open; this is bounded layout acceptance.

- Phone discovery/link UI recovery now passes against the production error classification: empty/failed discovery, unconfirmed acknowledgement, pending cancellation warning and successful synthetic retry. Five targeted account UI tests, phone builds, formatting and lint pass. [Evidence](verification/phone-account-flows.json). Actual Data Layer transport and live authentication remain separate open criteria.

- The [UI state inventory](UI-STATE-INVENTORY.md) maps all 15 current watch destinations, shared overlays and both companion destinations to existing checks and explicit remaining evidence. The phone error follow-up passes four targeted emulator UI tests, including eight failure types both signed out and connected. Build/format/lint pass; production behavior is unchanged. This closes that message/recovery coverage gap, not full visual or live acceptance.

- Acceptance criteria recorded before implementation. Passes 1-4 remain in progress/not yet complete.
- Account import hardening complete locally: obsolete plaintext provisioning is cleanup-only; verified handoff is the only production new-account path. The cleanup regression failed on the expected assertion before the fix. All five account-storage tests pass, including encrypted-account preservation for rejected/closed handoff and identity-changing/expired refresh, and sign-out cleanup. Full gate passes (182 JVM tests, formatting, architecture, coverage, both builds and lint); 60 ordinary watch-emulator tests pass. Evidence: [local-account-hardening.json](verification/local-account-hardening.json). No live credentials or physical devices used.
- Actual install-over upgrade passed on watch and phone emulators: baseline d65881c/versionCode 1 to candidate versionCode 2 (0.1.1), with no uninstall or data clear. Both Room databases, recording targets/samples/exports, settings, encrypted accounts, uncertain-upload ledger state and phone backup were verified. A committed interrupted recording remained recoverable. See [UPGRADE-TESTING.md](UPGRADE-TESTING.md), [watch evidence](verification/watch-upgrade.json), and [phone evidence](verification/phone-upgrade.json). Both schemas remain version 1, so this does not claim a schema migration or installer power-loss test. Full local gate passes with 182 JVM tests; ordinary Android suites pass 60 watch and 6 phone tests with upgrade probes excluded.
- Persistent storage failure and throttled retries implemented and verified locally: failure survives ordinary sensor/status changes until a successful commit; running/paused UI prioritize the warning. See [STORAGE-FAILURE.md](STORAGE-FAILURE.md). The SQLite regression verifies rollback and explicit recovery; status mapping and main-screen visibility are separate checks. Full gate passed with 183 JVM tests; final UI/emulator evidence is recorded separately.
- A 4,096-entry whole-batch sample budget is implemented with sealed-run recovery, no Resume after stop, preserved accepted data and local stop-reason review. Three boundary/long-sequence tests, SQLite save-failure/retry and four stopped-screen UI journeys pass. Full local gate: 186 JVM; ordinary watch Android: 62. See [BUFFER-LIMIT.md](BUFFER-LIMIT.md) and [evidence](verification/buffer-limit.json).
- Native production adapter replay now passes four independent synthetic cases, including oversized Health Services containers, exact timestamp/distance/speed values, delayed GPS, duplicate/stale data and mixed paused sections. Full gate: 186 JVM; ordinary watch Android: 66. The real emulator Health Services lifecycle/save probe also passes. See [SENSOR-REPLAY.md](SENSOR-REPLAY.md) and [evidence](verification/sensor-replay.json).
- Four controlled native service-pressure interleavings pass: pause/resume/finish preserve sealed data; discard preserves intent; all make one platform end call and leave no owned exercise. Test-only interception uses the actual owner thread and callback. See [SERVICE-PRESSURE.md](SERVICE-PRESSURE.md) and [evidence](verification/service-pressure.json). These bounded cases do not prove arbitrary scheduling or request failures.
- Three non-debuggable release memory replays pass the original budgets: six simulated hours with exact distance/time and actual SQLite sample-row counts; 12 KiB post-warm-up heap growth; 25–27 microseconds mean adapter time; stable counts after 100,000 post-stop callbacks. See [MEMORY-ACCEPTANCE.md](MEMORY-ACCEPTANCE.md) and [raw evidence](verification/native-memory.json). These are accelerated adapter/journal measurements, not peak memory, UI or wall-clock endurance.
- GPS gap replay found and fixed long-bracket route interpolation: unmatched fixes beyond 15 seconds are omitted and counted while fresh fixes/native distance remain usable. Boundary and derived-speed tests, native stale/recovery and geographic-distance independence cases pass. A guard-disabling mutation is caught by the intended assertion. Final full gate: 188 JVM; ordinary watch Android: 68. See [GPS-GAPS.md](GPS-GAPS.md) and [evidence](verification/gps-gaps.json). Raw geographic outlier filtering is not established.
- Phone account UI now has three passing emulator cases covering secure credential lifecycle plus synthetic offline/rejected/cancel/retry and link/sign-out confirmation flows. See [PHONE-ACCOUNT-FLOWS.md](PHONE-ACCOUNT-FLOWS.md) and [evidence](verification/phone-account-flows.json). These programmatic view tests do not establish full visual/accessibility or live-service acceptance.
- Current live integration prerequisite verified: neither emulator has its encrypted Runna session file; private user sign-in is needed. The request to open a visible phone emulator remains pending. Do not substitute old captures or fake receipts for current authentication/upload/Pace Insights.
- Ten non-debuggable release cold-process startup observations pass fixed initial-display budgets: median 617 ms, nearest-rank p90 638 ms, maximum 668 ms. See [STARTUP-ACCEPTANCE.md](STARTUP-ACCEPTANCE.md) and [raw samples](verification/startup.json). This does not establish fully loaded content, frame smoothness, or large-history/device startup performance.
- Controlled Settings scrolling passes fixed release frame budgets in three repetitions (534–545 frames each, p95 18–24 ms, 1.12–1.47% janky frames). See [FRAME-ACCEPTANCE.md](FRAME-ACCEPTANCE.md) and [raw counters](verification/frames.json). This does not establish active-run/history/route rendering or full-readiness timing.
- Next: peak memory, full-readiness and remaining UI frame workloads, remaining start/request-failure schedules, raw route outlier handling and broader adapter mutations. Full UI/phone/offline, current live integration and release/clean-environment criteria remain open; do not mark the A+ goal complete.

- Perfetto follow-up found a passing unchanged traced frame run after a navigation-preflight failure. Windowed analysis shows buffer waits and power-mode transitions; the earlier frame failure remains unresolved, and performance stays B. See FRAME-ACCEPTANCE.md and verification/running-trace.json. No production or physical-device changes.

- Running frame preflight now requires settled pages and full-page setup gestures. The restored production source passes one corrected untraced workload (2.0-3.3% jank); repeated acceptance and rapid partial-gesture assessment remain open. The ineffective production experiment was reverted. See FRAME-ACCEPTANCE.md and verification/running-settled-frames.json.

- Corrected running-frame setup still fails repeatability: the third fresh launch rose to 16.0/33.9% jank. Removing the dynamic pager gate also failed (25.3%) and was reverted. All outcomes are retained in verification/running-repeatability.json; production source unchanged and performance remains B.

- Nine continuous running-frame windows captured the actual performance transition under lightweight tracing: first three pass, remaining six report 37-48% jank. FrameTimeline completion and presentation classifications differ; detailed wait analysis remains open. Evidence: verification/running-continuous-trace.json. No production changes; performance B.

- Identified software graphics (SwiftShader) in the Wear emulator; restarted it with verified Intel Arc host acceleration. Same APKs passed nine untraced windows at 1.8-2.3% jank with stable frame counts. Repeated host acceptance remains pending; software failures retained. Renderer is now recorded in future benchmark reports. See verification/running-host-gpu.json.

- Host GPU repeatability failed on the third launch (84-99% jank). A frozen production running UI also reproduced 78-80% jank after the synthetic recorder was stopped, narrowing the remaining investigation to UI/gesture/rendering rather than requiring active sensor or storage work. See verification/static-running-frames.json.

- Wear-specific pager substitution also failed the frozen-running frame test and was reverted. A twelve-window Settings-only control passes; host acceptance now checks all budgets and requested count. This narrows the remaining issue toward running UI gestures/layout. See verification/long-settings-frames.json.

Failure geometry diagnostic: twelve frozen-running windows reproduce frame failures with identical endpoint heading/button bounds. Opt-in screenshot capture is retained; persistent layout shift is not supported by this evidence. See FRAME-ACCEPTANCE.md and verification/running-frame-geometry.json. Production unchanged; frame acceptance remains open.
