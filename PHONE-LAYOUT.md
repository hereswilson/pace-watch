# Companion layout acceptance

Accessibility semantics acceptance: screen/section titles must expose heading semantics, account inputs must keep explicit permanent label associations and focusability, and account feedback must retain its polite live region. These are native metadata checks, not proof of TalkBack speech or gesture navigation. Android documents these [heading and announcement attributes](https://developer.android.com/reference/android/R.attr). Actual phone TalkBack flow remains separately required.

## TalkBack runtime probe (bounded pass)

`tools/phone_talkback_probe.py` temporarily enables the actual phone TalkBack service and touch exploration, runs an explicitly selected instrumentation test, and restores all prior accessibility/font settings. It uses UiAutomation's documented `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES` so the service is allowed to remain running ([API reference](https://developer.android.com/reference/android/app/UiAutomation)). The probe is excluded from ordinary Gradle/device gates via its TalkBackProbe annotation.

Two initial attempts verified the enabled service, touch exploration and programmatic focus on the account heading, then timed out on the injected next-item swipe. The diagnostic attempt confirmed focus remained on "Runna account" in this app; double-tap activation was not reached. Settings restoration passed both times. [Evidence](verification/phone-talkback.json). This is neither a passing TalkBack journey nor sufficient evidence of a production defect: validate the input-injection harness against a known control or emulator hardware-input path next. Spoken-output quality remains unassessed. No production app behavior changed.

That harness gap is now resolved for the bounded journey. Emulator console help identifies `event mouse ... device=0` as touchscreen input; kernel event observation confirmed that it produces virtual-touchscreen events. The host responds to instrumentation gesture requests with that interface. A next-item swipe now moves focus from the account title to the sign-in heading, and hardware double-taps activate Sign in (showing blank-input guidance) and Back (closing the preview). Programmatic accessibility focus selects the starting title and action buttons; the test does not claim a full swipe traversal of the form. Two hardware runs pass, the final in 4.037 seconds; the final screenshot was inspected after waiting for UI events to settle. All settings restore successfully. An initial host parser mismatch was fixed before the hardware gestures were sent.

No production change was required. Earlier 14-test ordinary phone evidence remains applicable; the changed opt-in test APK and formatting/lint checks pass. Spoken-output quality and remaining screen-reader journeys remain open. The previous app-injected failure log is retained at `build/verification/phone-talkback/app-injected-failure.txt`.

The semantic review found missing headings on both phone screens. Native heading flags are now set on the account page/section and backup page/recording titles. Two new tests failed at the missing-heading assertions before the fix; all 14 ordinary phone Android tests now pass. The 20 phone JVM tests, phone builds, formatting and lint also pass. Existing explicit input labels and polite account-feedback region are verified and retained. [Evidence](verification/phone-accessibility.json). TalkBack is installed on the phone emulator, but its actual navigation/announcements remain open; metadata is not treated as that acceptance. No pixel layout, account or storage behavior changed.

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

Long watch-name confirmation now passes at 100/130/200% after moving the selected name from the truncating dialog title into its message body. All three consent screenshots were inspected; Cancel and synthetic confirmation paths pass, as do five targeted PhoneAccountUiTest regressions. See verification/phone-long-watch-layout.json. Full post-link feedback visibility is not established: at 200%, its screenshot shows only the end of the message above the form, although the XML text match passed. Preserve this as a separate open flow/layout issue; current live linkage remains unverified.


## Full-text acceptance and completion positioning (T2 / U1)

The earlier XML reachability passes above did not establish complete visible text. Three native negative fixtures reproduced the false positive for ancestor clipping, fixed-height clipping and ellipsis. The new checker uses [TextView layout](https://developer.android.com/reference/android/widget/TextView) and [Layout line extents and ellipsis](https://developer.android.com/reference/android/text/Layout), comparing all lines against the view's local visible region. Existing account message assertions use this checker after layout. XML-only scripts now report `fullTextVisibilityVerified: false` and remain useful for tap/keyboard reachability.

A regression with the selected watch button scrolled near the top failed on completed link feedback. The activity now requests visibility for a changed, nonempty completed message after layout, without requesting input/accessibility focus. It ignores a deferred request if the message has since changed. Two dedicated success/error cases assert full automatic visibility without another test scroll and verify Back finishes asynchronously.

Build the phone debug and test APKs, then run:

```powershell
python tools/phone_text_visibility.py --serial emulator-5556
```

The driver requires an emulator, verifies the phone surface and installed APK hashes, runs seven existing/new account cases plus four clipping fixtures at 100/130/200%, verifies the actual resource font scale, captures synthetic feedback, and restores the previous scale. Raw output uses a unique directory. [Current evidence](verification/phone-text-visibility.json) records all 33 passing executions, six individually inspected success/error captures, 20 passing phone JVM tests, four semantics/inset cases, and build/lint results. Scrolled surrounding text is allowed; every line of the target feedback is visible. Single-line email fields retain their normal horizontal scrolling.

The real TalkBack navigation probe initially failed twice before account interaction: its injected swipe focused a password field. Reducing nine emulator mouse positions to three keeps the same horizontal path while reducing host round trips; measured final swipes took about 0.2 seconds and two unchanged navigation/activation assertions pass. This supports a driver timing explanation, not proof of an Android defect. Both failures and final logs are retained. The final blank-input feedback screenshot was inspected. Polite live-region metadata remains present; spoken-output quality and other screen-reader flows are still open under U2.

This closes the scoped text-clipping/feedback issue, not the complete UI inventory or current live Runna journey. Current release reconciliation remains a later gate.
