# Service pressure acceptance

Before implementation: exercise the actual RunService on a Wear emulator, holding a real platform command response while injecting an oversized native Health Services update on its recorder owner thread. Cover pause, resume, finish and discard. Do not add a production injection endpoint or runtime dependency.

While the response is held, the session must be sealed and paused, the command must remain busy, and accepted distance must not change. After release, save exactly once (or retain the explicit discard intent), end the platform exercise once, and leave no owned exercise running. Saved records must retain accepted GPS and the buffer-limit stop reason. Restore the test interception even on failure; preserve existing emulator data and clean up only the synthetic fixture. This is a deterministic injected interleaving, not evidence of physical callback timing or heap usage.

## Request rejection criteria (before execution)

The `rejection` probe rejects one pause/resume request, or the end request for finish/discard, before forwarding that request to Health Services. The same real emulator workout fixture must retain its recording ID and committed GPS/distance, clear busy, expose the failure, and retain a platform-owned exercise. A rejected finish may already have successfully paused; it must remain paused and recoverable. Retrying against the real client must complete the action and then save (or intentionally discard) without leaving an owned exercise. This does not model a request that succeeds remotely but loses its response, initial start failures, or process death.

Run with `tools/platform_probe.py --serial emulator-5554 --mode rejection` after installing the current debug app and test APKs.

All four rejection/retry cases pass on emulator-5554. The check asserts the same recording ID and row state after rejection, nondecreasing committed GPS count/distance, cleared busy state, an explicit error, correct pause state and retained platform ownership. Retry reaches saved state (pause/resume/finish) or deletion (discard), leaving no owned platform exercise. This is bounded count/distance conservation, not a comparison of every stored sample's content. The production app is unchanged; see [request-rejection.json](verification/request-rejection.json). Both debug APK builds, formatting and watch lint pass. All four original pressure cases were rerun on this test APK and pass, checking the shared harness's existing path. No full production suite was rerun for this test-only change.

## Pressure result

All four command interleavings passed on emulator-5554. The production code is unchanged from 9f88343. The test forwards actual ExerciseClient requests to the emulator, holds the completion returned to RunService, and delivers 2,049 native heart samples through its real callback on RecorderThread. The whole-batch budget seals the session while the command is still busy.

Pause, resume and finish produce a saved record with exactly the sealed session's distance, GPS count and heart count, plus `sample_buffer_limit` in local biometrics. Discard removes the row and outbox entry. Every case observes one platform end call and no owned exercise after completion. This proves final saved state and sample conservation; it does not instrument/count every intermediate database write or prove server exactly-once delivery.

The first runtime attempt exposed a fixture precondition: distance was available before a GPS checkpoint, so a positive GPS count could not yet be expected. The corrected probe waits for an actual committed GPS sample before injecting pressure. Reflection accesses the pinned SDK's internal constructor and RunService's client delegate only inside androidTest; an SDK/field change will fail this test explicitly. No production hook, API or dependency was added. The existing workout fixture restores the plan/settings and deletes its synthetic recording.

Reproduce: build `spotlessApply :app:assembleDebugAndroidTest :app:lintDebug`, install the current test APK on the Wear emulator, then run `tools/platform_probe.py --serial emulator-5554 --mode pressure` with configured Python/ADB. These opt-in cases remain excluded from the ordinary suite. Test compilation, formatting and watch lint passed. The prior full gate (186 JVM, 66 ordinary watch tests) remains the unchanged production baseline; it was not redundantly rerun for this test-only change. Evidence: [service-pressure.json](verification/service-pressure.json).

Still open: failures while platform requests themselves are pending, pressure during initial start/checkpoint, repeated command/error schedules, sustained memory/allocation budgets and release-like performance. Hardware and live Runna acceptance remain separate.
