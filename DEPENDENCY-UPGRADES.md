# Dependency upgrade policy and October 2026 upgrade

Authorized 2026-10-09. The testing trophy in TEST-STRATEGY.md is official development policy, enforced by AGENTS.md, the local verification gate and the review checklist.

## Scope and policy

Upgrade the Gradle wrapper, AGP/Kotlin/KSP/Compose compiler, formatter and coverage tools; direct application/test libraries; Android compile/target SDK and user-local SDK tools; and the prepared CI action pins. Use current stable publisher releases, not previews or dynamic versions. Preserve application ID, signing identity, minimum supported API 30 and stored formats. Increment the app version for install-over acceptance.

Choose a compatible set and validate it rather than independently forcing all transitive artifacts. Major upgrades run the existing contracts first, targeted tests while fixing compatibility, then a clean full local gate, native watch/phone integration and an optimized recording/reopen journey. Record exact evidence and limitations. Do not add test-count/coverage quotas or weaken tests to get green.

Room remains 2.8.5, the latest maintained Room 2 release. Room 3 uses different Maven coordinates, requires a SQLiteDriver, removes the existing synchronous storage API and changes DAO contracts. Its migration needs a separate storage behavior batch with install-over/data preservation and fault tests; it is not a patch update to the existing dependency. JUnit 4, Wear Ongoing and Play Services Wearable are retained when already latest. JDK 17 remains the supported build/toolchain baseline.

## Execution

1. Preserve existing APKs and verify publisher metadata/checksums. Update build tools and exercise core/backup contracts.
2. Update direct libraries and compile/target SDK. Add the API 36 heart-rate permission boundary expectation before changing the legacy behavior; update all requests/checks/probes together.
3. Fix compatibility at shared boundaries, retain architecture/coverage enforcement, and review formatter changes separately.
4. Run the full local gate and applicable native/release checks. Record installed artifact identities; keep physical/live-service acceptance deferred.

## Version inventory and result

Publisher metadata was checked on 2026-10-09 for all 31 direct application/test coordinates; every pin below matches the latest stable release in that artifact family. AGP Maven metadata supplies 9.4.1, newer than the 9.4.0 release-note heading from the initial review.

Build tools: Gradle 9.8.1 (distribution and wrapper JAR checksums verified), AGP 9.4.1, built-in Android Kotlin plus JVM/Compose compiler 2.4.21, KSP 2.3.12, Spotless 8.10.4, ktfmt 0.64 and JaCoCo 0.8.15. Compile SDK is 37.2, target SDK 37, build-tools 37.0.0, minimum SDK 30. Both product apps use versionCode 3 / versionName 0.2.0. SDK command-line tools 23.0, emulator 37.2.12 and already-current platform-tools 37.0.1 are installed locally; API 30/35/37 emulator images remain useful test environments, not an instruction to upgrade every simulated OS.

Common Compose UI, runtime and foundation are explicitly aligned at stable 1.12.1. The latest Wear Material 3 dependency and Lifecycle had otherwise resolved an older, mixed common Compose set (foundation 1.10.0, UI/runtime 1.11.0). The new locale lint recommendation uses an API introduced in the current UI release; those directly imported libraries are now declared explicitly. No arbitrary unrelated transitive override is used.

| Direct artifact | Stable pin |
|---|---|
| androidx.compose.runtime:runtime | 1.12.1 |
| androidx.compose.foundation:foundation | 1.12.1 |
| androidx.compose.ui:ui | 1.12.1 |
| androidx.activity:activity-compose | 1.13.0 |
| androidx.activity:activity-ktx | 1.13.0 |
| androidx.core:core-ktx | 1.19.1 |
| androidx.fragment:fragment | 1.9.1 |
| androidx.health:health-services-client | 1.1.0 |
| androidx.lifecycle:lifecycle-runtime-compose | 2.11.0 |
| androidx.lifecycle:lifecycle-runtime-ktx | 2.11.0 |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.11.0 |
| androidx.lifecycle:lifecycle-viewmodel-ktx | 2.11.0 |
| androidx.room:room-compiler | 2.8.5 |
| androidx.room:room-runtime | 2.8.5 |
| androidx.test.ext:junit | 1.3.0 |
| androidx.test:runner | 1.7.0 |
| androidx.wear.compose:compose-material3 | 1.7.1 |
| androidx.wear:wear | 1.4.0 |
| androidx.wear:wear-ongoing | 1.1.0 |
| androidx.work:work-runtime-ktx | 2.12.0 |
| com.google.android.gms:play-services-wearable | 20.0.1 |
| com.squareup.okhttp3:mockwebserver | 5.5.0 |
| com.squareup.okhttp3:okhttp | 5.5.0 |
| com.tngtech.archunit:archunit | 1.5.1 |
| junit:junit | 4.13.2 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.11.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-core | 1.11.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-guava | 1.11.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-play-services | 1.11.0 |
| org.jetbrains.kotlinx:kotlinx-coroutines-test | 1.11.0 |
| org.json:json | 20260814 |

Prepared CI action pins resolve to checkout v7.0.1, setup-java v6.0.1, upload-artifact v7.0.2 and setup-android v4.0.4. References remain immutable commit SHAs; hosted CI remains unrun because the repository has no remote.

AGP 9 built-in Kotlin replaces the Android Kotlin plugin and inherits JVM target 17 from compileOptions. Architecture and aggregate coverage read the actual new built_in_kotlinc output; phone rules now reject empty imports as watch rules already do. The SDK migration selects legacy body-sensor access through API 35 and granular heart-rate access from API 36, with separate new-permission prompt history. No recording schema or Runna wire-format change is intended.

## Completed validation

[Machine-readable evidence](verification/dependency-upgrade.json) records exact versions, artifact hashes, commands, raw-log paths and limits.

- The full local gate passes: 238 JVM tests with no failures/errors/skips, formatting, non-empty architecture rules, aggregate coverage validation, watch/phone debug and release builds, release host/test builds and lint. Lint has zero errors; 11 watch and 6 phone informational warnings remain. Modules were cleaned initially; the final gate reused unchanged outputs after compatibility fixes.
- Ordinary native suites pass 87 watch and 21 phone tests. Five actual permission/Health Services journeys pass, including denied optional heart access, required denial/settings recovery, disabled location and revocation recovery.
- Material UI checks pass at round 192dp and 227dp with font scale 1.3. Optimized recording/current and average pace, saved/reopened summary, retained upgrade target/recovery and enlarged small-screen target/Pause captures were visually reviewed.
- An independent external host passes start, pause/resume, positive distance/current pace, save, service stop and process-restart/reopen against the non-debuggable R8 watch app. The saved emulator run shows 0.04 km and 0:14; this is synthetic movement, not outdoor accuracy.
- Actual version 2 -> 3 install-over passes on watch and phone. The preserved watch baseline is debug -> optimized release; public release UI runs before separate debug-only private inspection. Phone debug -> debug preserves account ciphertext/decryption/fake renewal and backup bytes/listing. See UPGRADE-TESTING.md for the exact contracts and scope.
- Compiled watch/phone release backup exclusions and exported-component boundaries pass the existing policy checks. Final staged/tracked repository guards and all five Python tooling tests pass.
- The API 36 permission test produced the intended assertion failure before the fix. SDK compilation, locale lint, common Compose API alignment and baseline/current test-runner ABI failures were diagnosed and retained; no setup failure is counted as a passing regression check.

The watch acceptance uses Wear OS 7 / API 37; the phone uses API 35. Existing JDK/SDK/dependency caches were reused. The Kotlin publisher's fully tested matrix ends at Gradle 9.7 / AGP 9.3.1; our newer stable set passed these local gates, but that does not extend the publisher's matrix. Gradle 10 deprecations remain recorded.

No physical Samsung install, live Runna upload, hosted CI, battery/thermal benchmark, clean-machine provisioning or complete accessibility/device matrix was performed. Room schema remains version 1. The broader paused A+ work is outside this upgrade.


Publisher sources: [Gradle](https://gradle.org/releases/), [AGP](https://developer.android.com/build/releases/gradle-plugin), [Kotlin compatibility](https://kotlinlang.org/docs/gradle-configure-project.html), [AndroidX](https://developer.android.com/jetpack/androidx/versions), [KSP](https://github.com/google/ksp/releases), [Room 3 migration](https://developer.android.com/jetpack/androidx/releases/room3), and Maven Central/Google Maven metadata for the exact artifacts. Runtime permission migration follows [Health Services permissions](https://developer.android.com/health-and-fitness/health-services/permissions).
