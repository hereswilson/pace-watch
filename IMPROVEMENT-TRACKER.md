# Engineering improvement tracker

Baseline: current-code review of 6ee1e59, recorded in b661d60. Goal: satisfy the agreed local A+ criteria in each of the twelve categories. This tracker governs closure; grades remain in [LOCAL-SCORECARD.md](LOCAL-SCORECARD.md), findings in [CURRENT-CODE-REVIEW.md](CURRENT-CODE-REVIEW.md), and individual UI cases in [UI-STATE-INVENTORY.md](UI-STATE-INVENTORY.md).

## Workflow and status

For each item: define observable acceptance -> capture a failing test or measurement -> make the smallest appropriate change -> run targeted checks -> run broader checks when shared contracts/release behavior warrant them -> retain source/APK evidence -> reassess affected grades. A code change alone is not completion.

Statuses: pending; in progress; implemented (acceptance still pending); locally verified; waiting for live service; deferred physical validation. Record failures as well as passes. No percentages or aggregate A+ grade. Do not expand this finite engineering scope with optional backlog features.

| ID | Phase / item | Status | Completion criteria | Evidence / next action |
|---|---|---|---|---|
| R1a | Recording command timeouts | Locally verified | Pause/resume/end responses bounded; completed-platform/held-response cases recover controls and preserve retry behavior; caller cancellation stays cancellation | Four native stalled-response journeys + six helper tests pass; [evidence](verification/command-response-timeouts.json) |
| R1b | Preparation and interrupted ownership | Locally verified | GPS cancellation and interrupted ownership/end waits are bounded; confirmed stops clean up truthfully; unknown ownership blocks start/recovery; failed recovery remains retryable | Five native preparation cases, nine helper tests and existing failed-cleanup presentation regression pass ([evidence](verification/confirmed-preparation-cleanup.json)); distance-goal obligation preserved separately as R1d |
| R1c | Neither response nor state callback | In progress | Unknown platform outcome preserves accepted data and provides a truthful actionable recovery path; no invented successful stop | Four unforwarded-request timeout/retry cases pass ([evidence](verification/stalled-command-requests.json)); completed operation with hidden callbacks and sustained provider outage remain open |
| R1d | Distance-milestone fallback | Pending | A stalled/rejected distance-goal request is bounded and cannot freeze recording or prevent section progression/save | Existing helper/source evidence is retained; dedicated native fault acceptance moved intact from R1b |
| T1 | Optimized release test harness | Pending | Runner executes useful tests against identified optimized app/test artifacts without blanket keep rules | Retained runner startup failure; inspect dependency ownership |
| T2 | UI visibility checks | Pending | Partially clipped full XML text fails visibility acceptance | Strengthen existing phone layout helper with rendered bounds/text evidence |
| P1 | Active-run frame repeatability | Pending | Repeated representative windows pass unchanged budgets; cause supported by profiling | verification/optimized-frame-repeat-failure.json |
| P2 | Remaining performance workloads | Pending | Final release peak memory, history/route UI, cold IO and route-preview budgets demonstrated | Existing FRAME/MEMORY/ARCHIVE/STARTUP acceptance documents |
| U1 | Phone feedback readability | Pending | Result/error messages readable at 100/130/200%; navigation and useful accessibility announcements preserved | Confirmed clipped 200% post-link feedback |
| U2 | Remaining UI flows | Pending | Every applicable existing inventory item has current evidence, including errors, recovery and accessibility | UI-STATE-INVENTORY.md is the finite sub-checklist |
| M1 | GPS/elevation quality contract | Pending | Unknown accuracy distinguished from poor/missing fixes; plausible bad fixes/elevation policy tested without inventing native distance | ExerciseMetrics missing accuracy and RunSession elevation paths |
| C1 | Emulator compatibility | Pending | API 30 route-policy result explained/tested; charging/foreground acceptance closed | Existing compatibility/provider reports; no Samsung install |
| S1 | Final security/export lifecycle | Pending | Exported callback caller evidence, account replacement/sign-out and explicit export boundaries reconciled on final release | Existing release surfaces, backup policy and private-component reports |
| D1 | Provisioning/release upgrade | Pending | Clean prerequisites and supported final release install-over preservation demonstrated | Existing debug upgrade evidence is not final release acceptance |
| I1 | Current live Runna journey | Waiting for live service | Real sign-in -> plan -> recording -> upload -> correct linkage and actual Pace Insights | Private sign-in still required; synthetic receipts do not close this item |
| G1 | Final gates and regrade | Pending | All applicable above criteria demonstrated on identified relevant artifacts; each of twelve categories reassessed | Keep goal open while any required acceptance is incomplete |
| H1 | Samsung/outdoor validation | Deferred physical validation | User resumes physical tests: GPS, battery/thermal, ambient, audio/haptics and wet-hand usability | Explicitly excluded from current local goal |

## Execution log

- Tracker created; R1a started with existing recorder pressure harness. No item marked complete from implementation alone. No physical watch contacted.

- First implementation milestone: meaningful pre-fix pause failure retained (busy after 30 seconds); cleanup race corrected in test harness. Remaining sensor futures use the existing 10-second helper, leaving existing 5-second callback cleanup intact. Four native held-response/retry cases and six helper tests pass on emulator-5554/API37. Watch build/lint and 169 app JVM tests pass; 18 unchanged core/backup results reused. R1a is locally verified; R1b/R1c remain open. No grade increase, release test, live account or physical test claimed.

- Preparation follow-up: native tests found that a completed warmup stop rejects duplicate end; the recorder previously ignored terminal callbacks with no RunSession. It now consumes those callbacks. Active ownership cleanup is shared with interrupted recovery, but is deliberately not used to infer preparation state. Four native cases and eight helper tests pass; 170 app JVM tests include failed-cleanup preservation/retry. R1b remains in progress: asynchronous cancellation can still overwrite a confirmed stop with an error and leave an idle service until cleanup; UNKNOWN ownership also needs explicit handling. These gaps are not hidden by the passing narrower tests.

- Confirmed preparation closure: four expected red failures were captured before their fixes. Awaited cancellation now succeeds when its terminal callback confirms completion; asynchronous cancellation stops the service and publishes Ready, including callback-before-cancel ordering. Unknown ownership is rejected for startup and interrupted recovery. Five native preparation scenarios, nine helper tests, watch build/lint and 170 app JVM tests pass. R1b is locally verified; its distance-goal requirement was moved intact to the explicit pending R1d item. R1c remains pending. No area grade raised.

- Active-run fault follow-up: all four commands pass when the target request is withheld entirely. Controls recover within the dispatch budget, committed samples/distance survive, and restoring responses permits retry. No production change was necessary. Metrics still arrive, so R1c remains in progress for hidden completed-state callbacks and a sustained provider outage. Debug test build and four verification-tool tests pass; no grade increase. Corrupt arrow separators in this tracker were confirmed in decoded file bytes and replaced with plain text separators.
