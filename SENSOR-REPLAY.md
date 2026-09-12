# Native sensor replay acceptance

Criteria before extraction: run the production metric-ingestion function with actual Health Services DataPointContainer objects on Android. Preserve the owner-thread/service command and cue responsibilities; introduce no new transport model or runtime dependency.

Independent fixtures must prove uptime-to-epoch conversion; sorted out-of-order intervals/samples; no summing of overlapping delta and cumulative totals; delayed GPS matching with numeric waypoint distance/speed; invalid accuracy and duplicate/stale sample rejection; pause-excluded moving time; mixed time/distance section transitions; and whole-batch capacity rejection before any cumulative distance or sample mutation. Exact expected values should come from simple 3 m/s trajectories and explicit timestamps, not another call to the implementation.

This adapter replay is separate from physical sensor accuracy, real callback scheduling, service command interleavings and battery/heap measurements. Those remain explicit requirements until independently exercised.

## Implementation and evidence

`platform/ExerciseMetrics.kt` contains the production conversion formerly embedded in RunService. The service still owns threading, commands, cues and persistence. Delayed locations are flushed after each metric batch; section advancement retains its existing flush. No runtime dependencies or payload formats changed.

Four `SensorReplayTest` Android tests pass with real SDK containers and explicit synthetic timestamps. They assert 9 metres rather than double-counted 18 metres, exact waypoint timestamps/distances/speeds, duplicate suppression, the five-second pace freshness boundary, two 6-metre/2-second sections separated by a ten-second pause, and rejection of an oversized batch before its 9,000-metre total can mutate the session. These are deterministic adapter tests, not captured outdoor traces.

The full local gate passes: 186 JVM tests, formatting, architecture, coverage report, both debug builds and lint. All 66 ordinary watch Android tests pass. The separate real emulator Health Services workout also passed pause/resume, timed/manual sections, screen-off, watch-face return, activity recreation and durable save/export. Its synthetic recording was cleaned up afterward. See [sensor-replay.json](verification/sensor-replay.json).

Reproduce with `verify.ps1`, then `tools/run_android.py --serial emulator-5554 --module app` and `tools/platform_probe.py --serial emulator-5554 --mode workout`, using the configured Python and ADB. The Android runner requires current app and test APKs; build `:app:assembleDebugAndroidTest` when test sources change. Both runners refuse physical watches.

Still open: forced service pressure during commands, additional GPS gap/jump traces, targeted adapter mutations, sustained memory/allocation budgets, and the remaining acceptance passes. No physical accuracy, battery, thermal or live Runna result is established here.
