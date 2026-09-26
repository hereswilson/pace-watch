# Optimized release acceptance

Tracked as T1 in [IMPROVEMENT-TRACKER.md](IMPROVEMENT-TRACKER.md). Status: locally verified for the scoped black-box journey. See [artifact and failure evidence](verification/isolated-release-acceptance.json).

## Why a separate host

The original app-owned release instrumentation still crashes before executing tests because `androidx.tracing.Trace` is absent after optimization. Keep that failure as evidence. The opt-in `release-probe` application owns AndroidJUnitRunner and its test dependencies independently of the optimized target app. It imports no production classes and accesses the app through native accessibility/UI automation. No blanket R8 keep rules were added.

Android recommends [testing the final optimized build](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization). Its [UI Automator guidance](https://developer.android.com/training/testing/other-components/ui-automator) explains why testing outside the target process supports minified release applications. This small harness uses framework UiAutomation directly, not the UI Automator DSL.

## Scope and execution

Use a disposable Wear emulator with Free run selected and no recording or GPS warmup active. Leave the idle app normally to cancel preparation. Do not clear account/history data or change a private training-plan selection to satisfy this fixture. This test leaves its synthetic saved run available for inspection.

Set JAVA_HOME to JDK 17, ANDROID_HOME to the installed SDK, and ADB to adb.exe. From this project:

```powershell
./build.ps1 -Tasks ':app:assembleRelease',':release-probe:assembleDebug',':release-probe:assembleDebugAndroidTest',':release-probe:lintDebug','-PlocalReleaseProbe','-PreleaseAcceptance'
python tools/release_acceptance.py --serial emulator-5554
```

The opt-in Gradle property includes the host module; ordinary builds exclude it. The Python entry point installs the locally signed release and host artifacts on the explicit emulator, checks installed SHA-256 values, and runs the host test. It refuses physical devices and an existing RunService. Use this entry point rather than the build script's connected-test routing, which currently supports the app and phone modules only.

Acceptance requires a non-debuggable app, renamed production types in its R8 mapping, distinct target/runner processes, native current pace, positive saved distance, pause/resume/save, service shutdown, and reopening the persisted summary after a process restart. Screenshots and exact artifacts are retained under `build/verification/release-instrumentation/<run>/`. A runner that starts but fails a fixture precondition does not pass acceptance.

This black-box journey does not repair or replace every internal app instrumentation test, prove physical GPS/battery behavior, or validate live Runna uploads. Internal behavior tests continue using their existing debug harness.

## Retained failures

- `build/verification/release-instrumentation/original-runner-current.txt` and corresponding crash/artifact reports: original runner crashes with missing Trace, zero tests.
- `build/verification/release-instrumentation/1789236693821981500/report.json`: isolated runner and app have distinct PIDs; the single test fails before recording because a synthetic structured workout was selected instead of Free run.
- A subsequent attempt refused active GPS preparation before installation/test execution. This guard refusal is setup feedback, not a production recording failure.

## Verified result

Final run `1789237452567375800` passes all journey assertions. Running, saved and reopened screenshots were individually inspected; summary distance, duration and average match after restart. Correction: raw pixel analysis shows the earlier reopened summary regions exactly match the saved captures; prior claims of blank/premature screenshots were incorrect. See [capture correction](verification/capture-pixel-correction.json). The final helper waits an additional second for rendering before evidence capture. This delay is not a performance acceptance measurement. Native sensors are emulator-generated, not outdoor measurements. T2 and U2 retain broader rendered-visibility and UI acceptance work.

## Internal-runner investigation during P2

Inspection at b03bd26 confirmed that the existing releaseAndroidTest configuration already applies the app's R8 mapping and disables optimization of the test code. RunSession is renamed in the app mapping; Trace has inlined method records but no retained class entry. The crash therefore cannot be treated as evidence that test mapping was simply never configured. Adding testProguardFiles alone does not recreate an app entry point removed by optimization. No speculative test rules, production keep rules or copied SDK classes were added.

The preserved configuration and test mapping are under build/verification/route-quality/prior-release-test-configuration.txt and prior-release-test-mapping.txt, with the prior crash under release-instrumentation. This narrows the unresolved P2 fixture problem; it does not certify that every possible internal-test setup is impossible. The independent host remains the supported optimized UI test path.

## Independent phone callback boundary

The UI-less host also contains `CallbackBoundaryTest`. It refuses physical devices and Wear emulators; the existing `ReleaseFlowTest` still requires a Wear emulator. Neither test imports production code. The host manifest has no device-specific packaging declarations and is not a distributable product app.

Build the phone release and host with `-PreleaseAcceptance`. Locally sign a copy of `phone-release-unsigned.apk` using the existing Android debug test key; preserve the unsigned artifact and verify that every original ZIP entry is unchanged. Install that copy plus both host APKs on the phone emulator and verify their installed SHA-256 values. Do not substitute the phone debug build: the test explicitly rejects a debuggable target.

```powershell
adb -s emulator-5556 shell am instrument -w -e class dev.wilson.pacewatch.releaseprobe.CallbackBoundaryTest dev.wilson.pacewatch.releaseprobe.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5556 exec-out run-as dev.wilson.pacewatch.releaseprobe cat files/callback-boundary.json
```

The test binds the declared data-change service action and sends two valid empty DataHolder parcels using transaction 1 of the pinned Wearable 20.0.1 interface. It requires two explicit SDK rejection logs naming the host's non-shell UID, a distinct target UID, a remote Binder, and the same live target process afterward. This verifies rejection before callback posting; it does not prove legitimate backup delivery or all malformed/inherited transactions. Revalidate the parcel contract when updating the SDK. Current evidence and exact artifacts: [callback UID boundary](verification/callback-uid-boundary.json). The phone release is non-debuggable but is not configured for R8 minification; the optimized-watch qualification above does not apply to it.

## Optimized watch sign-out fixture

`AccountReleaseProbe` is opt-in under the existing `UpgradeProbe` exclusion. On a disposable Wear emulator with no account or active run, install the debug app/test APK and instrument `dev.wilson.pacewatch.AccountReleaseProbe` with `accountPhase=prepare`. This refuses an existing account/fixture and prepares only synthetic encrypted credentials using an intercepted verification response.

Install the same-signed optimized release without uninstalling. Verify its installed SHA, then use Settings > Runna connection > Sign out and confirm. Reinstall debug without launching the activity and run the same probe with `accountPhase=verify`. Verification asserts the encrypted file and key are absent before attempting restored-ciphertext rejection, then removes the fixture. Restore the identified release afterward. Do not invoke normal account tests between these phases because they intentionally sign out.

This establishes the optimized UI sign-out operation with subsequent native private-state verification; it does not prove live linking, optimized token renewal or account replacement. Exact evidence: [watch release sign-out](verification/watch-release-signout.json).

## Offline account preservation (B01)

`tools/review_account_offline.py --serial emulator-5554 --label after` exercises the optimized account UI with a synthetic saved session. First build `:app:assembleDebug`, `:app:assembleDebugAndroidTest`, `:release-probe:assembleDebug` and `:release-probe:assembleDebugAndroidTest` with `-PreleaseAcceptance`; separately build `:app:assembleRelease` with `-PlocalReleaseProbe`. Set ADB as for the ordinary release check. The ordinary tools/release_acceptance.py explicitly selects its original recording method; it does not run this offline-only case implicitly.

The probe refuses physical/non-Wear devices, an active RunService, and existing credentials/fixture during preparation. It records and disables emulator network settings before preparing any synthetic credentials. The separate host requires no active or alternate network before opening the app or pressing Check connection. Only that test host gains ACCESS_NETWORK_STATE; production permissions are unchanged. Preparation uses the existing intercepted synthetic verification response, never the live service.

The public release UI must show saved-account status and recovery guidance after failure, allow retry, and return through Back. Subsequent debug-only instrumentation compares retained ciphertext, decrypted owner and Keystore key. This private inspection does not claim optimized in-process assertions or successful live renewal. The driver checks installed APK hashes/R8 mapping, removes its synthetic session, restores the original app/network/screen timeout, and stops the app before restoring connectivity. It retains failed runs as well as passes under build/verification/account-offline. Each capture records actual font scale; one normal-size pass is not enlarged-layout acceptance.
