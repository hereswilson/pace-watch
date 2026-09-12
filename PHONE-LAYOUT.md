# Companion layout acceptance

Current result: the bounded inset/keyboard acceptance passes after the fix. Earlier failures below are retained as the reproduction history. This is not full phone UX certification.

Scope: current phone emulator, portrait 1080x2400, text scale 1.0/1.3/2.0. Account screenshots use AccountPreviewActivity with its isolated synthetic repository; no real credentials are entered. The backup home is the actual MainActivity with the existing synthetic backup. Neither physical-watch behavior nor current Runna authentication is part of this check.

Acceptance established before capture: the main account/transfer controls and account Sign in/Back controls must be reachable within bounded scrolling; password focus must open the keyboard; keyboard dismissal must allow continued access to the account actions. Retain screenshots of top/content/actions/keyboard for visual review. Look for clipped text, controls hidden by system bars, overlapping fields, and lost scroll access. A passing hierarchy lookup alone is not visual approval.

Run `python tools/phone_layout_probe.py` with ADB configured. The script refuses a physical device or watch emulator and restores the original font scale. Raw screenshots, UI XML and result JSON are local under `build/verification/phone-layout`. The separate `review_phone_account.py` exercises actual touch coordinates for synthetic sign-in, failure, verification, link/sign-out confirmation and cancellation at normal size, with an enlarged signed-out view. Its current run passed; it does not establish all signed-in layouts at 200% text.

Open outside this bounded check: TalkBack focus/announcements on the phone, remaining dynamic error/busy variants and unusually long watch names, smaller/landscape phone configurations, long/paged backup lists, and document-picker recreation. The ordinary signed-in/service-error/confirmation journeys now have enlarged evidence below. Remaining items stay in the UI acceptance inventory until separately demonstrated.

## Initial result: not accepted

At source f383bdf, the 1.0 and 1.3 automated cases passed and inspected screenshots show readable fields/actions, including password above the keyboard. At 2.0 the keyboard screenshot shows the focused password field obscured. A separate bottom-scroll capture also shows account text drawing through the status bar. These are visual failures requiring system-bar/IME inset handling, not evidence of A+ layout.

The probe additionally stopped at `Control unreachable: Back`. Inspection found Back at `[63,2175][1017,2316]` on the 2400px screen, visibly above the navigation gesture area. Thus the probe's arbitrary 94%-height cutoff is too strict for this control; do not report Back as absent or inaccessible on that basis. Replace the percentage cutoff with actual window inset geometry while fixing and verifying the keyboard/status-bar issue. No complete results.json was produced for this failed run. Original font scale 1.0 was restored.

Evidence: `build/verification/phone-layout/account-keyboard-2.0.png`, `account-actions-2.0.png`, and `ui-review/phone-account-bottom-2-failure.png`. The original normal/enlarged synthetic touch journeys passed separately. No production changes were made in this diagnostic pass.

## Inset fix acceptance

Two new Android regressions first failed on the expected missing left-cutout padding assertion in both production screen containers. The shared native container applies the union of system-bar, cutout and IME insets as padding around the ScrollView, without accumulating padding on repeated dispatch. Both activities explicitly use edge-to-edge layout consistently; scrolled content is clipped outside the usable viewport. When the keyboard opens, the focused field requests visibility after the viewport changes. No dependency or account/storage contract is added.

An intermediate attempt padded the ScrollView itself. Its inset-value tests passed, but the 200% real-keyboard check still failed because the native scroll calculation continued using the full view height. The final structure therefore insets the parent container, shrinking the ScrollView's actual height. This is why the screenshot/geometry check is required in addition to injected-inset assertions.

The corrected layout probe reads actual visible inset frames from the emulator window service instead of an arbitrary percentage. It also asserts that the focused input lies above the keyboard, beyond simply checking that the keyboard appeared. This follows [Google's Views inset guidance](https://developer.android.com/develop/ui/views/layout/edge-to-edge). Regression assertions cover repeated dispatch and keyboard dismissal; real screenshots must separately verify the focus/scroll result at all three text sizes.

Final verification: 20 phone JVM tests and all 12 ordinary phone Android tests pass; phone debug/test builds, formatting and lint pass. The geometry/keyboard script passes at 1.0, 1.3 and 2.0. Inspected final keyboard and bottom screenshots confirm focused-field visibility, clipped status-bar content and reachable Back at 200%; normal/enlarged examples and the populated home remain readable. Sign in may require scrolling or keyboard dismissal at enlarged sizes, which the checked flow supports. Font scale restored to 1.0. The original failed captures were copied to `build/verification/phone-layout-before-insets` before rerunning. Exact APK identities and limitations are in [phone-layout.json](verification/phone-layout.json). Unchanged watch/recorder suites were not rerun for this companion-only layout change.

## Enlarged signed-in and confirmation journeys

On the same f75c6f5 APK, `tools/phone_account_layout.py` passes at text scales 1.3 and 2.0 using actual emulator taps and scrolling. It enters only synthetic credentials into AccountPreviewActivity, signs in, triggers a failed replacement, verifies the retained-session message, checks the connection, cancels then confirms linking, cancels then confirms sign-out, and checks the signed-out result. Screenshots show readable signed-in and service-error text and visible confirmation controls. At 200%, the native sign-out dialog stacks buttons successfully. Horizontal scrolling within the single-line email field is expected for a long address; its permanent label remains visible.

This closes those enlarged flow/layout cases without runtime edits. The bounded fixture's observed screen and system-bar geometry are now enforced at startup; that guard was checked separately after the successful journeys. Font scale returned to 1.0. [Evidence and limits](verification/phone-account-layout.json). Existing unit/instrumentation evidence is retained rather than rerunning unchanged code for this new UI-only diagnostic script.
