# Local install-over upgrade acceptance

Scope: versionCode 1 (0.1, source d65881c) to versionCode 2 (0.1.1). Both applications keep the same application ID and existing signing identity. The schema remains version 1; no unnecessary database migration is introduced.

The opt-in `WatchUpgradeProbe` and `PhoneUpgradeProbe` are excluded from ordinary correctness runs. `tools/upgrade_probe.py` refuses physical devices and wrong form factors, compares installed APK hashes with the supplied artifacts, and requires an increasing versionCode. In ordinary debug/phone mode it installs the baseline and candidate test APK, prepares synthetic data through baseline production repositories, force-stops the target, installs the candidate using `adb install -r`, and verifies the data in a fresh instrumentation process. It never uninstalls or clears application data. Existing accounts cause preparation to stop rather than replacing credentials.

Watch expectations: saved recording summary, GPS and heart counts, stored section pace targets, exported bytes, preferences, encrypted session bytes and usable account identity, upload snapshot hash, account binding and uncertain-send phase/counters survive. A separate committed interrupted recording remains recoverable after replacement. The synthetic upload is not scheduled or sent. Successful verification signs out the synthetic account; synthetic recordings remain available locally for inspection.

Phone expectations: encrypted account bytes survive and can be decrypted and renewed using a fake transport; a received backup still lists with the expected distance and unchanged recording bytes. No live authentication or radio pairing is exercised.

## Reproduce

Build the prior source in an isolated checkout/archive and build both current debug and instrumentation APKs. Use JDK 17 and the existing SDK described in ENGINEERING.md. Set `ADB` to platform-tools/adb. Then run:

```
python tools/upgrade_probe.py --serial emulator-5554 --module app --baseline-apk PATH/TO/BASELINE/app-debug.apk --candidate-apk app/build/outputs/apk/debug/app-debug.apk --test-apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk --report build/local-upgrade/watch-result.json
python tools/upgrade_probe.py --serial emulator-5556 --module phone --baseline-apk PATH/TO/BASELINE/phone-debug.apk --candidate-apk phone/build/outputs/apk/debug/phone-debug.apk --test-apk phone/build/outputs/apk/androidTest/debug/phone-debug-androidTest.apk --report build/local-upgrade/phone-result.json
```

For a runtime-library upgrade, supply `--baseline-test-apk` compiled for the baseline libraries. Preparation uses that runner; verification always installs the current runner after the candidate. A new coroutine runner cannot execute against an older runtime with a different ABI. Installed APK identity is checked with on-device SHA-256 against the supplied file.

A failed prepare/verify intentionally retains its state for diagnosis. Do not blindly rerun against an existing fixture or real account. The runner is for a controlled upgrade, not a downgrade utility; after success the installed version is newer than the baseline.

## Evidence limits

These checks validate app data across actual Android package replacement on emulators. They do not prove installer power-loss behavior, migration between different Room schema versions, Samsung firmware updates, release-signing key management or physical transport behavior. Current schema-version migration is not applicable because no schema change exists. Earlier SQLite transaction-death tests complement this check but must not be represented as interruption of the Android installer. The optimized watch result below adds public release verification followed by explicitly separate debug-only private inspection; the phone result covers its scoped install-over contract.

An initial probe attempt failed JUnit initialization because its Kotlin expression inferred a non-void return type. That test-harness failure was corrected with an explicit Unit return and is not app failure or passing upgrade evidence.

## Result

Both higher-version replacements passed on emulator-5554 (watch) and emulator-5556 (phone). The separate prepare and verify phases passed with matching installed APK hashes; reports are [watch-upgrade.json](verification/watch-upgrade.json) and [phone-upgrade.json](verification/phone-upgrade.json). Baseline builds used an isolated Git archive of d65881c with the installed JDK/SDK and dependency caches. The full local gate passed (182 JVM results, formatting, architecture, coverage, both builds and lint), and ordinary Android suites passed 60 watch and 6 phone tests. Upgrade probes remain excluded from ordinary runs. No physical device or live service was used.

## Phone release result, 2026-09-12

A fresh API 35 phone emulator passes version 1 to version 2 replacement with non-debuggable release APKs, signed using the same local test key. The current instrumentation probe runs both phases against the installed production repositories. Account ciphertext and recording hashes survive; account decryption/fake renewal and the 5000m backup listing pass. Installed APK hashes match; Android rejects run-as on the final package. See [phone-release-upgrade.json](verification/phone-release-upgrade.json) for identities, source provenance and raw evidence.

Use the phone command above with signed release APK paths on a fresh emulator; retain the candidate instrumentation APK. Sign copies of unsigned outputs and verify their original ZIP entries are unchanged. The phone release is not minified. Existing dependency caches were used, so this is not clean prerequisite provisioning. Do not apply this internal instrumentation approach to the optimized watch: its original internal release runner remains unsupported.

## Optimized watch result, 2026-09-26

A fresh Wear API37 emulator passes an actual direct v1 release -> v2 optimized release install-over with matching test signing keys and installed hashes. Both targets are non-debuggable; the older baseline is unminified and the candidate uses R8. The external host verifies retained 5:17/km target, saved totals, and explicit interrupted-run cancellation/recovery. Only afterward, the same-version debug app inspects original IDs, sample counts, preferences/targets, encrypted account and export/snapshot hashes, and uncertain-upload phase/counters. This later inspection does not imply private instrumentation inside the optimized process. See [watch-release-upgrade.json](verification/watch-release-upgrade.json).

Use a fresh disposable watch emulator. Build the older source in isolation with the opt-in WatchUpgradeProbe test fixture; leave its production/build inputs unchanged. Its unminified release supports preparation with the same-signed test APK. Sign a copy of that release with the same local test key as the candidate and verify certificate/version/ZIP-entry provenance. Build current release, debug inspection app, app AndroidTest, and external release-probe host/test using the documented JDK17 and `-PreleaseAcceptance` build property. Then:

```
python tools/upgrade_probe.py --serial emulator-5560 --module app --optimized-watch --baseline-apk PATH/TO/SIGNED-BASELINE-RELEASE.apk --baseline-test-apk PATH/TO/BASELINE/app-debug-androidTest.apk --candidate-apk app/build/outputs/apk/release/app-release.apk --inspection-apk app/build/outputs/apk/debug/app-debug.apk --test-apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk --report build/verification/watch-release-upgrade/result.json
```

This mode refuses an emulator with existing Pace Watch packages, disables networking before synthetic account preparation, and requires no networks during public UI checks. It restores the candidate release and original settings only after private verification removes the synthetic account. A failure leaves the disposable emulator offline for diagnosis. Never blindly repeat preparation or downgrade an existing fixture.

The recorded run continued in stages after a typography expectation and Windows UTF-8 log-decoding failure. The actual upgrade was performed once; the corrected UI ran on that same upgraded release before any debug inspection. The raw failed report remains alongside passing native and continuation results. The final corrected driver was not rerun end-to-end on a second fresh emulator. No app defect was found, no full-suite rerun was needed, and no physical/live-service or clean-prerequisite claim is made.

## Toolchain upgrade result, 2026-10-09

Version 2 (0.1.1) -> version 3 (0.2.0) passes on fresh disposable Wear OS 7 / API 37 and API 35 phone emulators using the existing same-schema fixtures. Exact artifact hashes, baseline runner provenance and retained raw reports are in [verification/dependency-upgrade.json](verification/dependency-upgrade.json).

The preserved watch baseline is the version 2 **debug APK**, replaced directly by the locally test-key-signed version 3 **optimized release APK**. The external host first verifies public target/history/interrupted recovery against that release. Only then does a same-version debug inspection verify original IDs/sample counts/targets/preferences, encrypted account/export/upload-snapshot bytes and uncertain-send state. It removes the synthetic account, restores the optimized candidate and restores network/screen settings. This result does not claim version 2 release -> version 3 release or private tests executing in an obfuscated process.

The phone uses debug -> debug and separate baseline-matched preparation/current verification runners. Its account ciphertext/decryption/fake renewal and 5000m backup listing/recording bytes survive. The old phone runner was rebuilt from isolated baseline source 9b8ed98; no app data was cleared or package uninstalled.

Two preliminary phone harness failures occurred before preparation: current ADB could not pull the installed APK, then the current coroutine runner could not initialize against the old runtime ABI. Absence of synthetic fixture/account files was verified before continuing. Device SHA-256 replaces the pull; --baseline-test-apk now applies to ordinary mode too, and the current runner is always installed before verification. Both corrected drivers pass end-to-end.

The full local upgrade gate, ordinary native suites and independent optimized recording/save/reopen check also pass. Physical watch, production signing, live Runna, schema migration, installer power loss and clean-machine provisioning remain untested by this result.
