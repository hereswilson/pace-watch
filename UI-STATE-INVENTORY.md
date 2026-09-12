# UI acceptance inventory

Inspected at 8a34de0 plus the phone error-test follow-up. Source of truth: `Screen`, `Commit` and `UiState` in `RunViewModel.kt`, `PaceApp.kt`, and the two production phone activities. This covers the 15 watch destinations, shared overlays and two companion destinations. A listed script is an available check, not proof it has run on the current revision. Execution evidence is in [material review](verification/material-design-review.json), [platform review](verification/platform-testing.json), [engineering review](verification/engineering-cleanup.json), [storage](verification/storage-failure.json), [buffer limit](verification/buffer-limit.json) and [phone account flows](verification/phone-account-flows.json).

For each destination, acceptance requires its applicable content/loading/empty/error states, reachable primary and Back actions, safe state transitions, and readable normal/enlarged layout. Do not require irrelevant combinations such as an empty static settings page. Shared working/message handling must be checked where it can obscure a primary action. An automated text match is not visual approval.

| Watch destination | Applicable states and transitions | Existing check sources | Remaining evidence to reconcile or collect |
|---|---|---|---|
| READY | Free/selected run, preview, start, permission denial, restored initial overview | `review_ui.py`, `review_preview.py`, `PlatformFlowProbe` | Loading/failure and saved-plan retry pass presentation regressions and actual emulator taps at 100/130/200% text; screenshots inspected (verification/startup-recovery-ui.json). Preserve separate permission/platform evidence |
| READINESS | Checks ready/warning/unavailable, start warning confirmation, Back | `review_readiness.py`, platform permission probes | Refresh error visibility, actual retry and Back pass at 100/130/200% with inspected error captures (verification/readiness-recovery-ui.json). Initial/pending checks and disabled capabilities at enlarged layout remain open |
| RUNNING | In/fast/slow/stale pace; GPS poor/missing; current/section/total values; complete sections; sensor absence; storage warning; totals/music paging | `review_ui.py`, `review_section_guidance.py`, platform matrix, storage probe | Reconcile all status variants with screenshots; active-run frame workload |
| PAUSED | Resume, finish, discard, skip/lap; sealed STOPPED with no resume | `review_ui.py`, buffer/storage UI probes | Failed finish/save recovery visibly remains actionable |
| HISTORY | Empty/populated, paging, selection, read failure | `review_ui.py` | Initial failure visibility, actual retry and empty state pass at 100/130/200% (verification/history-recovery-ui.json). Synthetic 75-row paging, visible page failure and actual retry pass at 100/130/200%; paging/error/final captures inspected (verification/history-paging-ui.json). Release scrolling performance remains separate and open |
| SUMMARY | Readable, interrupted/recoverable, unreadable; upload unavailable/queued/uncertain/received; phone pending/received; delete | `review_storage.py`, `review_upload.py`, `review_phone_transfer.py` | Reconcile uncertain/error/retry and recovery screenshots; current live receipt remains open |
| SETTINGS | Units, lap options, cue/account/zone/target navigation, Done | platform design matrix, `review_auto_laps.py` | Reconcile option persistence and accessible state announcements |
| PLANS | Empty, cached, refreshing, offline cache, locked workout, refresh unavailable | `review_plans.py` | Empty/no-account/busy evidence; current live plan retrieval |
| CONNECTION | Unlinked, receive window, working, cancel, linked, sign-out | `review_watch_account.py`, platform design matrix | Timeout/rejection/stale-receipt UI; current actual link |
| ZONES | Configured/unconfigured, editable values, validation, save/cancel | `review_biometrics.py`, platform design matrix | Invalid input and error recovery with enlarged text |
| TARGET | Units and target selections, save/Back | platform design matrix | Reconcile selected values and navigation persistence |
| PREVIEW | Selected/candidate, locked, section list, use, Back | `review_preview.py` | Stale revision/reload failure presentation |
| CUES | Toggles and cadence options, test idle/working/result, pace mute | `review_cues.py`, platform design matrix | Cue-test unavailable/failure presentation; audible quality remains hardware/human scope |
| REVIEW | Splits and target comparisons, legacy missing targets, Back | `review_splits.py` | Delayed loading, read failure/retry and canceled late errors pass controller tests; actual failure visibility/retry pass at 100/130/200% with inspected captures and split-heading circle clearance (verification/detail-recovery-ui.json); pending-read progress and fully readable Done cancellation pass at 100/130/200% (verification/detail-loading-ui.json); 36-row section/automatic-lap traversal and Back pass at 100/130/200% with inspected samples (verification/long-review-ui.json); this is functional traversal, not frame-performance evidence |
| ROUTE | Recorded segments, no usable GPS, explicit gaps, Back | `review_routes.py`, material route evidence | Delayed loading, read failure/retry and canceled late errors pass controller tests; actual failure visibility/retry pass at 100/130/200% with inspected captures (verification/detail-recovery-ui.json); pending-read progress and fully readable Done cancellation pass at 100/130/200% (verification/detail-loading-ui.json); release rendering workload remains open |

## Shared watch surfaces

- Confirmations: START, FINISH, DISCARD, SKIP, DELETE, SIGN_OUT, RECOVER, UPLOAD. Existing scripts cover several confirm/cancel journeys; match each enum value to executed evidence before calling the set complete. Verify Back/cancel preserve data and busy actions cannot double-submit.
- Touch lock: `review_touch_lock.py` covers short touch/Back rejection and accessible long-unlock. Ambient/recreation has separate platform evidence; neither proves wet-touch usability.
- Music page: empty player, available controls, track change, long metadata and permission/connection availability. Existing `review_music.py` and design matrix cover synthetic states. Other-player interoperability and cue audibility are separate from layout.
- Generic status/progress: working, accountWorking, plansRefreshing, phoneWorking, uploadWorking and cueTesting. Associate each with the destination above; completion/error must restore the right enabled actions without losing the user's context.

## Companion surfaces

| Destination | Applicable states and transitions | Existing check sources | Open acceptance |
|---|---|---|---|
| MainActivity / backups | Empty/populated/paged, refresh busy/error; TCX/ZIP document picker success/cancel/failure; return from account | `review_phone.py`, phone presentation/storage tests | Enlarged layout, accessibility, paging/refresh failure UI and picker recreation evidence |
| AccountActivity | Signed out/in, secure fields, working/cancel, all sign-in problem messages, check, watch discovery empty/list, link confirm/cancel/unconfirmed, sign-out confirm/cancel | `PhoneAccountUiTest`, `review_phone_account.py`, account contract tests; [keyboard/inset and enlarged account journeys](PHONE-LAYOUT.md) | Remaining dynamic error/busy and long-name layouts; TalkBack; current real authentication |

Phone synthetic error acceptance: INPUT, CREDENTIALS, ADDITIONAL_STEP, TRY_LATER, NETWORK, STORAGE, SERVICE and INVALID_RESPONSE display recovery guidance with and without a saved account. Failed replacement retains connected presentation; password clears and inputs re-enable; a subsequent connection check succeeds against the synthetic repository. A separate discovery/link-operation fixture now verifies empty discovery, LINK_UNCONFIRMED, pending-link cancellation guidance and successful retry. Five targeted phone UI tests pass; see [phone flow evidence](verification/phone-account-flows.json). This is programmatic view/controller acceptance, not visual or actual transport certification.

## Completion rule

Close each open item with an existing scoped report, a newly executed check and retained screenshot where visual evidence is required, or a source-based explanation that the state cannot occur. Do not close it merely because a fixture or test exists. Preserve live-service and physical-device distinctions. This inventory bounds the current app; optional backlog features do not add destinations until implemented.
