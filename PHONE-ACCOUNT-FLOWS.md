# Phone account flow acceptance

Before adding checks: exercise the actual AccountActivity views against the existing synthetic-only debug repository. Verify network/rejected-credential recovery, immediate password clearing on submission, visible busy cancellation, confirmed linking and cancel/confirm sign-out dialogs. Re-creation and stopped-activity credential protection remain separate real-screen checks. Synthetic tests must not construct the HTTP/account-storage repository or claim live account verification.

Current live prerequisite: neither local emulator has an encrypted Runna account file. The phone emulator is headless. A private user sign-in is required before current authentication, plan and upload/Pace Insights can be verified; old captures and synthetic receipts do not close this criterion. A request to open a visible emulator for private sign-in is pending. No credential values were read.

## Verified local flows

Three PhoneAccountUiTest cases pass on emulator-5556. The synthetic repository now supports a deterministic offline failure and a request that waits until cancelled. Tests drive the actual AccountActivity view/controller path through offline failure, rejected credentials, cancellation and subsequent successful synthetic sign-in. Password text clears immediately on submission. A second journey cancels and confirms the link dialog, cancels sign-out while retaining the account, then confirms sign-out and returns to the signed-out state. The real secure-screen check additionally verifies password clearing across stop/resume, alongside FLAG_SECURE and no credential restoration after recreation.

Phone debug/test builds, formatting and lint pass. No production account behavior, network contract or secure storage implementation changed. These are view/state/dialog tests with programmatic clicks, not proof of physical touch reachability, large-font layout, TalkBack speech, or real authentication/transport. The synthetic receipt deliberately does not count as a live Runna result.

Reproduce by building `:phone:assembleDebug :phone:assembleDebugAndroidTest`, installing both APKs on the phone emulator, and running the `dev.wilson.pacewatch.phone.PhoneAccountUiTest` instrumentation class. Exact evidence and APK identity: [phone-account-flows.json](verification/phone-account-flows.json). Unrelated JVM/watch/storage suites retain their earlier scoped evidence.

## Error-state inventory follow-up

All four account UI cases now pass on emulator-5556 (26.039 seconds). The additional case exercises INPUT, CREDENTIALS, ADDITIONAL_STEP, TRY_LATER, NETWORK, STORAGE, SERVICE and INVALID_RESPONSE through the actual activity with the synthetic repository, both without and with a saved synthetic account. Each failure shows its recovery message, clears the password and re-enables the fields. Failed replacements retain connected presentation; service/invalid-response failures explicitly report preservation. A subsequent Check connection succeeds. This establishes view/controller recovery, not secure-storage preservation or a real service response; those require their separate evidence.

The targeted phone debug/test builds, formatter and lint pass. No production source changed. Watch-discovery/link failures, keyboard and touch reachability, enlarged visual layouts and live service acceptance remain open in [UI-STATE-INVENTORY.md](UI-STATE-INVENTORY.md). LINK_UNCONFIRMED is not claimed by a sign-in fixture.
