# Architecture migration contract

## Dependency direction

- `core` / `domain`: JVM-only workout models and calculations. Android and Compose are absent from its compilation classpath; dependency tests prohibit file/network access.
- `core` / `contracts`: immutable snapshots, settings, plan/history summaries and narrow repository/recording interfaces.
- `presentation`: ViewModel, UI state and actions. Depends on contracts/domain only (plus AndroidX lifecycle/coroutines); never files, Health Services, credentials or concrete repositories.
- `ui`: Wear Compose Material 3 screens. Depends on presentation/contracts and Compose; no direct service, file, network, JSON or preferences access.
- `data`: local recording/plan/settings and encrypted Runna session adapters. Maps existing JSON files without changing the verified Runna payload.
- `platform`: foreground service, Health Services, notifications, speech, haptics and permissions. Owns active recording lifetime.
- composition root: MainActivity and application wiring create/connect implementations. UI state does not contain mutable RunSession or credentials.

Enforcement: JVM module compilation plus bytecode dependency tests. These tests run with the ordinary Gradle check/test workflow. A deliberately forbidden dependency must fail a rule self-test. Reflection cannot be guaranteed by static checks; production reflection-based boundary bypasses are prohibited.

## Behavior acceptance baseline

1. Start is explicit; missing GPS requires an explicit choice. Downloaded plans work independently of authentication.
2. Pause stops moving time/current pace. Resume does not start a second recording.
3. Current pace and section average remain separate. Stale readings become placeholders.
4. Completing the final section does not finish the recording. Skip is confirmed and distinct from a free-run lap.
5. Finish/discard/delete require confirmation; cancelling produces no mutation.
6. A saved summary appears only after durable local save. History opens a summary first.
7. Existing outbox, plan, settings and encrypted-session formats remain readable. Upload status remains truthful.
8. Closing/recreating a screen does not own or terminate the active recording. Process death still requires explicit checkpoint recovery; no invented continuity.
9. UI exposes capability-dependent biometrics and preserves configured zones with each run.
10. Ambient screen uses clock/run state; round-screen and larger-font QA remain required.

## TDD sequence

Characterize the existing recorder and payload; run green. Add presentation/storage expectations before implementations and capture the red result. Implement contracts/repositories/ViewModel; run green. Move UI to Compose and rerun local emulator interactions. Add architecture rules and prove they reject forbidden edges. Keep physical-watch sensor, battery, speech and Samsung ambient validation separate from emulator evidence.

Source baseline: migration/baseline-source.zip. Existing screenshots remain under ui-review for comparison.

## Implemented migration

Native View screens were replaced with Compose for Wear OS Material 3. MainActivity is the composition/lifecycle/permission host. RunViewModel exposes immutable UiState and accepts explicit actions. The foreground RunService remains responsible for exercise lifetime, Health Services, section advancement, speech and vibration; recomposing or recreating UI does not start or stop an active workout.

```mermaid
flowchart TD
    Host[MainActivity / composition root] --> UI[Compose Material 3 screens]
    UI --> VM[RunViewModel / UiState / actions]
    VM --> C[core: immutable contracts]
    Data[Data repositories / JSON / encrypted account] --> C
    Platform[Foreground service / Health Services / cues] --> C
    Platform --> Data
    Platform --> D[core: workout calculations]
    Data --> D
```

Manual constructor injection supplies production repositories and the service controller; the emulator substitutes fakes through the same contracts. UI never receives credentials, mutable RunSession, Context, files, or a concrete repository. The host alone coordinates Android permission requests, including the existing once-only notification request.

### Enforce and reproduce

Run `./verify.ps1` from this directory with JDK 17, Android SDK and Python configured as described in ENGINEERING.md. The full gate checks formatting, unit/boundary tests, coverage, both builds and lint. The default `./build.ps1` also runs unit/boundary tests. Direct `assembleDebug` alone only packages the APK and is not the verification gate.

- `:core` is Kotlin/JVM, so importing Android or Compose fails compilation.
- `ArchitectureTest` examines production class files from both modules and enforces six dependency rules. It fails for empty source packages, avoiding silently skipped checks after a package rename.
- A seventh rule test imports a deliberately invalid UI fixture using java.io.File and asserts that enforcement rejects it.
- `testDebugUnitTest` depends on `:core:test`, so both modules are checked in the standard command.
- These are static dependency checks, not a security sandbox. Reflective calls, string-based dispatch and new unclassified packages still require code review.

### TDD and compatibility evidence

39 tests pass: 6 JVM calculation tests plus 33 app tests covering characterization, ViewModel flows, storage, biometric aggregation, payload formatting and architecture. New presentation and storage tests were run red before implementation; XML evidence is retained in `migration/presentation-red.xml`, `migration/storage-red.xml`, and `migration/unreadable-history-red.xml`. Additional checks cover failed-save state and reattaching presentation to an existing recording.

The source baseline is preserved in `migration/baseline-source.zip`. Outbox envelopes, biometric sidecars, checkpoints, plan JSON, preference names/keys and encrypted-session storage are preserved. The Runna payload mapper moved to data without changing the upload contract. Existing saved runs without biometric sidecars remain readable. Unreadable history entries remain available for explicit, confirmed deletion.

### Deliberate limits

This is a small layered app, not a use-case class for every button or a dependency-injection framework. Core still contains the existing org.json-based plan/point representation; the Runna envelope adapter is in data. JSON is supplied by Android at runtime and by the JVM test dependency for tests.

The subsequent storage migration uses Room transactions, acknowledged sample pruning, paged history and streaming final JSON export. Explicit interrupted-run recovery is implemented; automatic upload and finished phone/watch session transport remain separate work. See STORAGE-MIGRATION.md for storage contracts and measurements.

Google references: [architecture recommendations](https://developer.android.com/topic/architecture/recommendations), [active exercise architecture](https://developer.android.com/health-and-fitness/health-services/active-data), [Compose for Wear OS](https://developer.android.com/training/wearables/compose).

Historical storage-migration verification was 52 JVM/app tests plus 11 Android instrumentation tests. Current verification and its limitations are recorded in ENGINEERING.md. See STORAGE-MIGRATION.md for the current persistence design and five-second checkpoint tradeoff.


Async follow-up: the recorder now has a dedicated HandlerThread owner, with Health Services callbacks and journal acknowledgements on that same thread. Controllers consume immutable snapshots; mutable RunSession is private to the service. Account HTTP calls are cancellable, account jobs are independent of navigation, and local mutations retain serialization. See audit/ASYNC.md for measurements and lifecycle contracts.

