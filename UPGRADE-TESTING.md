# Local install-over upgrade acceptance

Scope: versionCode 1 (0.1, source d65881c) to versionCode 2 (0.1.1). Both applications keep the same application ID and existing signing identity. The schema remains version 1; no unnecessary database migration is introduced.

The opt-in `WatchUpgradeProbe` and `PhoneUpgradeProbe` are excluded from ordinary correctness runs. `tools/upgrade_probe.py` refuses physical devices and wrong form factors, compares installed APK hashes with the supplied artifacts, and requires an increasing versionCode. It installs the baseline and candidate test APK, prepares synthetic data through baseline production repositories, force-stops the target, installs the candidate using `adb install -r`, and verifies the data in a fresh instrumentation process. It never uninstalls or clears application data. Existing accounts cause preparation to stop rather than replacing credentials.

Watch expectations: saved recording summary, GPS and heart counts, stored section pace targets, exported bytes, preferences, encrypted session bytes and usable account identity, upload snapshot hash, account binding and uncertain-send phase/counters survive. A separate committed interrupted recording remains recoverable after replacement. The synthetic upload is not scheduled or sent. Successful verification signs out the synthetic account; synthetic recordings remain available locally for inspection.

Phone expectations: encrypted account bytes survive and can be decrypted and renewed using a fake transport; a received backup still lists with the expected distance and unchanged recording bytes. No live authentication or radio pairing is exercised.

## Reproduce

Build the prior source in an isolated checkout/archive and build both current debug and instrumentation APKs. Use JDK 17 and the existing SDK described in ENGINEERING.md. Set `ADB` to platform-tools/adb. Then run:

```
python tools/upgrade_probe.py --serial emulator-5554 --module app --baseline-apk PATH/TO/BASELINE/app-debug.apk --candidate-apk app/build/outputs/apk/debug/app-debug.apk --test-apk app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk --report build/local-upgrade/watch-result.json
python tools/upgrade_probe.py --serial emulator-5556 --module phone --baseline-apk PATH/TO/BASELINE/phone-debug.apk --candidate-apk phone/build/outputs/apk/debug/phone-debug.apk --test-apk phone/build/outputs/apk/androidTest/debug/phone-debug-androidTest.apk --report build/local-upgrade/phone-result.json
```

A failed prepare/verify intentionally retains its state for diagnosis. Do not blindly rerun against an existing fixture or real account. The runner is for a controlled upgrade, not a downgrade utility; after success the installed version is newer than the baseline.

## Evidence limits

These checks validate app data across actual Android package replacement on emulators. They do not prove installer power-loss behavior, migration between different Room schema versions, Samsung firmware updates, release-signing key management or physical transport behavior. Current schema-version migration is not applicable because no schema change exists. Earlier SQLite transaction-death tests complement this check but must not be represented as interruption of the Android installer. Optimized watch release verification remains open; the phone release result below covers its scoped install-over contract.

An initial probe attempt failed JUnit initialization because its Kotlin expression inferred a non-void return type. That test-harness failure was corrected with an explicit Unit return and is not app failure or passing upgrade evidence.

## Result

Both higher-version replacements passed on emulator-5554 (watch) and emulator-5556 (phone). The separate prepare and verify phases passed with matching installed APK hashes; reports are [watch-upgrade.json](verification/watch-upgrade.json) and [phone-upgrade.json](verification/phone-upgrade.json). Baseline builds used an isolated Git archive of d65881c with the installed JDK/SDK and dependency caches. The full local gate passed (182 JVM results, formatting, architecture, coverage, both builds and lint), and ordinary Android suites passed 60 watch and 6 phone tests. Upgrade probes remain excluded from ordinary runs. No physical device or live service was used.

## Phone release result, 2026-09-12

A fresh API 35 phone emulator passes version 1 to version 2 replacement with non-debuggable release APKs, signed using the same local test key. The current instrumentation probe runs both phases against the installed production repositories. Account ciphertext and recording hashes survive; account decryption/fake renewal and the 5000m backup listing pass. Installed APK hashes match; Android rejects run-as on the final package. See [phone-release-upgrade.json](verification/phone-release-upgrade.json) for identities, source provenance and raw evidence.

Use the phone command above with signed release APK paths on a fresh emulator; retain the candidate instrumentation APK. Sign copies of unsigned outputs and verify their original ZIP entries are unchanged. The phone release is not minified. Existing dependency caches were used, so this is not clean prerequisite provisioning. Do not apply this internal instrumentation approach to the optimized watch: its original internal release runner remains unsupported.
