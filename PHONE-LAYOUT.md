# Companion layout acceptance

Scope: current phone emulator, portrait 1080x2400, text scale 1.0/1.3/2.0. Account screenshots use AccountPreviewActivity with its isolated synthetic repository; no real credentials are entered. The backup home is the actual MainActivity with the existing synthetic backup. Neither physical-watch behavior nor current Runna authentication is part of this check.

Acceptance established before capture: the main account/transfer controls and account Sign in/Back controls must be reachable within bounded scrolling; password focus must open the keyboard; keyboard dismissal must allow continued access to the account actions. Retain screenshots of top/content/actions/keyboard for visual review. Look for clipped text, controls hidden by system bars, overlapping fields, and lost scroll access. A passing hierarchy lookup alone is not visual approval.

Run `python tools/phone_layout_probe.py` with ADB configured. The script refuses a physical device or watch emulator and restores the original font scale. Raw screenshots, UI XML and result JSON are local under `build/verification/phone-layout`. The separate `review_phone_account.py` exercises actual touch coordinates for synthetic sign-in, failure, verification, link/sign-out confirmation and cancellation at normal size, with an enlarged signed-out view. Its current run passed; it does not establish all signed-in layouts at 200% text.

Open outside this bounded check: TalkBack focus/announcements on the phone, all signed-in/error/dialog variants at enlarged sizes, smaller/landscape phone configurations, long/paged backup lists, and document-picker recreation. These stay in the UI acceptance inventory until separately demonstrated.

## Initial result: not accepted

At source f383bdf, the 1.0 and 1.3 automated cases passed and inspected screenshots show readable fields/actions, including password above the keyboard. At 2.0 the keyboard screenshot shows the focused password field obscured. A separate bottom-scroll capture also shows account text drawing through the status bar. These are visual failures requiring system-bar/IME inset handling, not evidence of A+ layout.

The probe additionally stopped at `Control unreachable: Back`. Inspection found Back at `[63,2175][1017,2316]` on the 2400px screen, visibly above the navigation gesture area. Thus the probe's arbitrary 94%-height cutoff is too strict for this control; do not report Back as absent or inaccessible on that basis. Replace the percentage cutoff with actual window inset geometry while fixing and verifying the keyboard/status-bar issue. No complete results.json was produced for this failed run. Original font scale 1.0 was restored.

Evidence: `build/verification/phone-layout/account-keyboard-2.0.png`, `account-actions-2.0.png`, and `ui-review/phone-account-bottom-2-failure.png`. The original normal/enlarged synthetic touch journeys passed separately. No production changes were made in this diagnostic pass.
