# Release frame acceptance

Before the controlled workload: use the current non-debuggable release on the Wear emulator. Open Settings, establish that a swipe moves content, perform two warm-up gesture pairs, reset gfxinfo, then execute ten up/down swipe pairs. Repeat three times without changing system performance settings or app preferences. Require at least 100 rendered frames per repetition, p95 frame time at most 34 ms, and reported janky-frame proportion at most 10%. These are initial emulator regression budgets; they are not a claim of consistently meeting a physical display's refresh deadline.

Use Android's rendering report rather than subjective inspection: [slow rendering guidance](https://developer.android.com/topic/performance/vitals/render). Save raw gfxinfo/framestats and original thresholds even if they fail. Launch/first-display frames are excluded by resetting after setup. This covers Settings scrolling only; active-run paging, large history, phone UI and fully loaded readiness remain separate. The app currently has no explicit full-draw readiness signal, so the prior initial-display benchmark must not be presented as TTFD.

## Active-run extension: criteria before measurement

Use the native synthetic workout fixture on the non-debuggable release emulator. Confirm live distance/speed and the timed section transition, demonstrate navigation to RUN TOTALS and back to SECTION AVERAGE, then warm up two vertical gesture pairs. Reset gfxinfo and perform ten 400 ms up/down pairs per repetition, three repetitions. Keep the existing 100-frame minimum, p95 <=34 ms and jank <=10% limits. Recording ID must stay unchanged, moving time must advance, and distance cannot decrease. Save raw counters through instrumentation status, avoiding debug-only file access. This is a single long distance section with normal metric updates, not every running state or physical-device timing.

### Active-run result: failed, not resolved

The first workload reported 26.9–35.1% jank at 18 ms p95. A fresh external Settings control still passed at about 1.1%. To check the test harness, the final probe also measured Settings in the same instrumentation process and input path before starting the recording. That matched control passes; the active-run failure persists:

| Workload | Frames per repetition | Reported jank | p95 |
| --- | --- | --- | --- |
| Instrumented Settings control | 518–522 | 0–0.19% | 25 ms |
| Active running gestures | 246–260 | 34.23–43.50% | 18 ms |

The running ID stayed unchanged, the moving clock advanced 8–9 seconds per repetition, and distance did not decrease. Recording correctness during the gestures passes; the frame criterion fails. Do not replace the current jank metric with the legacy metric or raise the 10% limit.

Retained framestats samples (118–119 per report, not every counted frame) show median deadlines of 16.7 ms while running versus 33.3 ms in Settings. Running CPU submission p95 is about 5.3–6.0 ms, while time from submission to GPU completion reaches about 15 ms at p95. These observations narrow the investigation toward rendering/scheduling; they do not prove the underlying cause or physical-watch behavior. A rendering trace and targeted experiments remain required before choosing a production change.

The matched-control fixture initially used the wrong Settings exit label (Back); observed UI showed Done, and the corrected final run completed all six workloads. Release test compilation, formatting and lint pass. No production code changed. [Failed acceptance and full control/stage data](verification/running-frames.json).

Reproduce with the current release APKs and `tools/running_frame_probe.py --serial emulator-5554`. The script deliberately exits nonzero while the original running budget fails; the opt-in benchmark is excluded from the ordinary suite. Raw frame data and instrumentation output are under `build/verification/running-frames`. `tools/frame_breakdown.py` compares retained samples from running, instrumented Settings and the fresh external Settings control. The fixture restores the plan and removes its synthetic recording.

## Prior Settings result

Three controlled release repetitions passed on the API 37 Wear emulator (498×498, density 340, font 1.0):

| Repetition | Rendered frames | Janky frames | Janky proportion | p95 |
| --- | --- | --- | --- | --- |
| 1 | 545 | 8 | 1.47% | 24 ms |
| 2 | 534 | 6 | 1.12% | 18 ms |
| 3 | 537 | 6 | 1.12% | 18 ms |

The installed APK hash matches the release startup benchmark. No production changes or performance-setting adjustments were needed. The initial harness failed while decoding Android's UTF-8 UI output with Windows' default encoding, before any measured workload; explicit UTF-8 corrected that harness error. All three measured runs retain the original budget.

With the release APK installed, set `ADB` and run `tools/frame_probe.py --serial emulator-5554`. It refuses physical/non-Wear/debuggable targets and an existing recording/preparation service. It locates Settings from observed UI labels, verifies content movement, warms up, then resets frame statistics before each workload. Temporary UI XML is read in memory and removed; only graphics counters are retained. It does not press preference toggles. Raw frame reports are under `build/verification/frames`; [frames.json](verification/frames.json) contains the scoped results and installed APK identity.

These measurements do not imply every frame meets the display deadline, nor certify running-screen cadence, route rendering, full-readiness latency or physical Samsung smoothness. Those remaining workloads must be measured separately. The emulator is left on Settings.

## System trace follow-up: variation remains unresolved

The same production and test APKs were measured with Perfetto enabled. The first attempt failed the navigation preflight (Run Totals reached, SECTION AVERAGE not reached after six return gestures); no running frame result was emitted. Its raw output and finalized trace remain in ignored build/verification/trace-tools/navigation-failure.*. This is an unresolved navigation/harness observation, not evidence of a successful workout gesture sequence.

The unchanged second attempt completed and met the existing frame budgets: running 252/310/321 frames, 0/2.90/1.87% reported jank, p95 11/20/17 ms. Settings reported 0.18/0.19/0.57% jank and p95 29/29/28 ms. Both APK hashes still match the earlier failing benchmark. [Traced counters](verification/running-traced-frames.json). A passing traced attempt does not supersede the reproducible untraced failure or establish repeatability; no grade is raised.

The finalized 96,216,309-byte trace has no nonzero error-severity ingestion statistics. Queries use each raw gfxinfo Stats-since timestamp through its Uptime timestamp to isolate all six measured windows, rather than mixing launch, controls and workout. [Window analysis](verification/running-trace.json). Running recomposition means were 0.51-0.62 ms and maxima 3.35-3.92 ms. Buffer dequeue means were 0.14-1.77 ms, with occasional waits up to 22.08 ms. Most running FrameTimeline entries were labeled Buffer Stuffing, with additional power-mode changes and some deadline misses. Settings also shows buffer stuffing, so that label alone does not explain the original differential.

Perfetto explains that buffer stuffing can add presentation latency even when cadence remains smooth; it is not interchangeable with the gfxinfo jank percentage. [Official FrameTimeline guidance](https://perfetto.dev/docs/data-sources/frametimeline). The trace narrows investigation toward scheduling/buffer behavior, but does not prove tracing caused the improvement or that production computation needs optimization. Do not add caches or change refresh targets on this evidence.

Next: reproduce a failing measured window under tracing, capture screen/power/page state at navigation failures, and distinguish display-mode effects from app navigation behavior with a controlled experiment. Preserve the original thresholds and all contradictory outcomes.

Reproduction: use official Perfetto trace_processor v58.2 (Windows artifact SHA256 adfa6bad3d72be3ba9b83fa2b17b69fa13b3ab1cad0f42e52b86188bd5f0f997), tools/running_trace.pbtxt, and the existing emulator-only running_frame_probe.py. Android requires feeding this config through stdin when /data/local/tmp is inaccessible to Perfetto. Start tracing before the workload; it has a 120-second bound. When stopping early, terminate only the PID returned by Perfetto and wait for final output before pulling: a pull immediately after SIGTERM can retrieve an empty, unflushed file. Keep traces local; no logs or account payloads are collected. Run tools/analyze_running_trace.py with --processor, --trace, --frames (raw report directory), and --output paths. It rejects missing workload data and was exercised successfully against all six actual windows. Trace data remains ignored; the bounded SQL summary and config are committed.

### Interactive-state check

Test-only observations now record PowerManager.isInteractive and default-display state before every swipe, plus visible labels at preflight/end checkpoints. The untraced run failed again (21.53/44.44/40.65% jank; p95 19/18/18 ms). All 70 cumulative running observations were interactive with display state ON (2); Settings also stayed interactive. This weakens the ambient-mode explanation for this failure, but samples cannot rule out transitions between observations. Both navigation assertions passed.

An immediate run with the same app/test APKs and full Perfetto tracing passed (0/0/1.61% jank; p95 9/8/20 ms), with all 72 cumulative running observations also interactive/ON. This is the second observed untraced-failure/traced-pass sequence. Tracing may perturb timing; causality remains unproven. Keep the grade and unresolved acceptance unchanged. [Counters, checkpoint labels and state counts](verification/running-display-states.json).

Some preflight/end snapshots contain portions of both pager pages. Accessibility visibility alone does not establish that paging has settled. The original intermittent navigation failure remains open; do not infer a production navigation defect solely from that preflight. Android distinguishes currentPage from settledPage during animation ([Pager guidance](https://developer.android.com/develop/ui/compose/layouts/pager)). Next check: use a lighter FrameTimeline-only trace to limit tracing effects, and separately verify settled navigation without changing the measured gesture workload.

Release instrumentation compilation, formatting and lint passed. The host's new diagnostic parser was exercised against both real outputs and recovered all four checkpoints each. Raw diagnostics are preserved even on preflight failures. Production APK remains unchanged at 5f7ba09be316185400260497ab45eb7aff97454f46a753101f10b0400078da41; diagnostic test APK is 887bbb0cb08379f9f147a72358f1a6f94443d67b57932f3a443f494f534dfe74. No full ordinary-suite rerun was needed for these opt-in diagnostic-only changes.

### Settled setup and lightweight tracing

The FrameTimeline-only configuration (tools/running_frame_timeline.pbtxt) produced a 1,964,438-byte trace and passed the old workload: 489/483/485 running frames, 3.48/4.14/4.33% jank, p95 18 ms. It omitted ftrace/atrace. The analyzer initially rejected the trace because the newly started process had no captured name; matching the package-validated PID from gfxinfo recovered all six windows. Detailed CPU slices are absent by design, not evidence of zero CPU work. [Light trace](verification/running-light-trace.json), [counters](verification/running-light-frames.json).

The old preflight incorrectly equated transient heading visibility with arriving at a page. Requiring stable heading bounds for three successive 100 ms observations and absence of the other page's label exposed a failure: six 40%-screen upward gestures returned to pace without settling at totals. A candidate removing dynamic userScrollEnabled gating also failed identically and was reverted. There is no remaining production-source change from that experiment.

Preflight now uses 60%-screen gestures (70% to 10%, reversed for return) with the stable-page check. Only setup changes: the measured ten gesture pairs still run from 65% to 25% over 400 ms with the same budgets. On the restored production source, both setup directions passed: totals showed RUN TOTALS, Lock touch and Mute pace cues with no Pause; pace showed SECTION AVERAGE and Pause with no RUN TOTALS. The untraced measured repetitions passed at 495/493/490 frames, 2.02/2.43/3.27% jank and p95 18/18/19 ms. Recording identity, moving time and nondecreasing distance passed. [Settled setup counters](verification/running-settled-frames.json).

This identifies a real test setup weakness and weakens the earlier inference that tracing itself explains passing runs. It does not prove that every previous frame failure was caused by setup, or that rapid partial swipes never jank. Retain the original failures and performance B until the corrected setup repeats and the partial-gesture case is assessed separately. The final production source is unchanged, but rebuilding yielded a different APK hash (33e4344e0c0c8d309b8fb892724068e77a69f82e9b3056d618e3987584cf2c9b); do not describe this as a byte-identical comparison with historical results. Release compilation, formatting and lint pass; no ordinary full-suite rerun is claimed for these final diagnostic-only changes.

### Repeatability remains failed after settled setup

Three fresh launches of the corrected preflight used byte-identical app/test APKs (33e4344e... / 7639e6c1...). The initial launch and first repeat passed. The second repeat passed its first measurement, then failed at 15.98% and 33.86% jank. Frames fell from 499 to 363 to 251 within that same workout while p95 stayed 19 ms. Settings passed all controls. All observed gestures remained interactive/ON and recording continuity checks passed. Thus corrected setup is necessary for meaningful navigation evidence but is not a sufficient performance fix. [All launch results](verification/running-repeatability.json).

Retained rows from the failed repeat show median FrameDeadline minus IntendedVsync changing from 33.3 ms in measurement 1 to 16.7 ms in measurements 2 and 3. CPU submission p95 stayed under 8 ms, while post-submission GPU completion p95 was 14-15.3 ms. These are retained samples, not the full frame population; the change is an observation rather than a root-cause diagnosis.

The dynamic pager userScrollEnabled gate was tested again against corrected setup, because the earlier experiment had stopped before frame measurement. Removing it passed one launch but failed the next at 25.27% jank in its third measurement. The candidate was rejected and reverted; no production change remains. Its distinct APK identity and both outcomes are included in the same evidence report. Candidate release compilation/format/lint passed; a full ordinary test gate is not claimed or required for a reverted experiment.

Keep performance B and acceptance open. Next: capture the within-workout transition in a lightweight trace over repeated measured windows, preserving the settled preflight and original budgets. Do not attribute the failure to ambient mode, navigation setup, dynamic gating, or expensive CPU computation without further evidence. Do not keep repeating isolated passing launches as a substitute for explaining the failed ones.

### Continuous trace captures the transition

The opt-in host and Android probe now accept 3-12 running repetitions (default remains 3); Settings remains three controls. The same gestures, per-window reset, recording invariants and budgets remain in force. Nine windows in one workout reproduced a sustained transition under lightweight tracing: jank 2.41/4.16/6.26%, then 38.62/37.25/42.51/40.41/37.65/48.18%. Frames dropped from roughly 480 to roughly 246 per window; p95 stayed 18-19 ms. [All counters](verification/running-continuous-frames.json). This disproves the idea that enabling lightweight tracing necessarily prevents the failure.

The 2,645,845-byte finalized local trace spans the transition; its hash and all 12 workload windows are recorded in [trace analysis](verification/running-continuous-trace.json). No nonzero error-severity ingestion statistics were reported. Analysis now includes expected FrameTimeline durations, on_time_finish and jank severity, separating actual app completion from presentation classification. Every recorded expected app duration in these running windows is 16.667 ms. Most actual frames are Buffer Stuffing with On-time Present, including in the failed windows. However, many have on_time_finish=0: their mean completion is about 16.6-16.8 ms both before and after the transition. Do not equate on-time presentation with timely completion or zero latency.

Android's HWUI JankTracker adjusts deadlines for buffer stuffing and tracks an unstuffed next-frame start; the unstuffed state can reset after pauses. [AOSP source](https://android.googlesource.com/platform/frameworks/base/+/master/libs/hwui/JankTracker.cpp). This is current upstream implementation context, not a verified source mapping to the emulator's exact system image. It helps explain why gfxinfo and FrameTimeline must not be treated as identical metrics, but does not justify replacing the failed acceptance metric with a favorable one.

Next useful capture: the same extended workout with detailed scheduling/rendering traces to locate the completion waits before and after the transition. Short successful traces are insufficient; the new extended probe captures the previously missed regime. No production change. Release test compilation/format/lint pass, and the extended analyzer was executed against all nine running plus three Settings windows. Trace duration for this capture was 180 seconds, obtained by replacing the 120-second duration in the existing lightweight config; the process was explicitly finalized after the workload. Raw trace and reports remain under ignored build/verification/trace-tools and build/verification/continuous-frames.

### Graphics tracing and emulator renderer comparison

A full nine-window trace (gfx/view/input/wm and scheduler events) passed all windows, while an otherwise matching trace with gfx removed failed seven of nine at 10.3-36.6% jank. Both used identical production/test APKs. [Counters and clipped per-window main/RenderThread scheduler totals](verification/running-graphics-tracing.json). The detailed trace is 155,027,466 bytes; the no-gfx trace is 59,324,364 bytes. Raw files are under build/verification/trace-tools/continuous-detail.perfetto-trace and continuous-no-gfx.perfetto-trace. Scheduler aggregation clips overlapping thread-state slices to each raw gfxinfo Stats-since/Uptime window. These totals do not identify individual function costs or prove GPU execution time. The comparison narrows the tracing effect; it is not a production performance fix.

Environment inspection then found hw.gpu.enabled=no in the saved PaceWatchLocal config. SurfaceFlinger confirmed Google SwiftShader 4.0.0.1 as the actual renderer, despite an available Intel Arc GPU. This distinction was missing from prior reports. Android documents the -gpu host option for hardware graphics acceleration ([guidance](https://developer.android.com/studio/run/emulator-acceleration)).

The idle Wear emulator was restarted headlessly with -gpu host -no-snapshot, preserving its data and leaving the phone emulator untouched. The first launch attempt collided with the old emulator's shutdown; after process exit was verified, the retry booted successfully. SurfaceFlinger confirmed Intel Arc with driver 32.0.101.8991. No saved AVD config, app source, benchmark budget or physical device was changed. The CLI override must be retained for future accelerated launches; the saved config still disables acceleration.

The same production/test APKs then passed nine untraced windows with stable 492-495 frame counts, 1.82-2.24% jank and 18 ms p95. All controls and recording continuity checks passed. [Host renderer evidence](verification/running-host-gpu.json). This strongly implicates the software-rendering environment; restart is also a changed condition, so do not claim a completely isolated causal proof or erase the SwiftShader failures. Next: repeat the extended untraced host-GPU workload from fresh app launches, then reassess the scoped frame criterion. Hardware-watch performance remains unvalidated.

Future running-frame reports now automatically record the actual SurfaceFlinger GLES renderer. The extraction was verified against the current device response; Python syntax validation passes. No production changes or additional ordinary-suite reruns are claimed for this tooling/environment investigation. Performance remains provisional B until the remaining acceptance work is demonstrated.

### Host repeatability fails; frozen UI also reproduces

Host acceleration is not a sufficient fix. The third same-APK host launch failed windows 5-9 at 84.47-98.77% jank despite verified Intel Arc rendering. The first two nine-window launches passed. [All host launches](verification/host-gpu-repeatability.json). Retain the failed acceptance; this contradicts any interpretation of the first accelerated pass as resolution.

An explicit --static diagnostic now snapshots the actual running UiState and preferences after the normal native start/section transition, discards the synthetic workout, waits for both recording ID and RunService.current to clear, then renders production PaceApp with that immutable snapshot. It uses the same settled preflight and gestures; each measured window asserts the recorder remains absent. Controls remain no-op in the frozen view, and staticRecording=true distinguishes this diagnostic from native acceptance. Default behavior is unchanged.

The first frozen nine-window run passed at 2.02-5.03% jank. A fresh twelve-window repeat passed its first nine windows, then failed at 11.36%, 80.22% and 77.98%; p95 stayed 18 ms. Moving-time delta was zero throughout, and the absence assertions passed. [Frozen comparisons](verification/static-running-frames.json). Both retain exact APK identities and renderer. This demonstrates that active recording, live sensor metrics and persistence work are not required to reproduce the frame failure. It does not prove the final UI/rendering/platform cause, nor that recorders have no independent performance costs.

The remaining investigation can focus on gesture/rendering behavior without speculative recorder caching or concurrency changes. Release test compilation, formatting and lint passed; both diagnostic runs executed the new branch and cleanup. Production app source is unchanged; no full ordinary-suite rerun is claimed for opt-in instrumentation changes. Performance remains B and the original criteria remain open.

### Wear pager candidate rejected; extended Settings control passes

The installed Wear Compose 1.5 dependency includes a Wear-specific VerticalPager ([API](https://developer.android.com/reference/kotlin/androidx/wear/compose/foundation/pager/VerticalPager.composable)). It was evaluated with its matching PagerState and default fling behavior; built-in rotary handling was disabled to preserve the existing metrics-first rotary routing. The twelve-window frozen-running workload still failed heavily. [Candidate result](verification/wear-pager-experiment.json). It did not resolve the measured issue and was reverted. No dependency or production source change remains. This outcome does not assert the generic pager is preferable for every UX requirement; it rejects this substitution as the frame fix.

A new --settings-only diagnostic measures Settings for the requested 3-12 repetitions and returns before starting the synthetic workout. Twelve consecutive Settings windows passed with the restored production source on host graphics. [Long control](verification/long-settings-frames.json). The host now checks requested window count and all unchanged budgets itself, including controls; Android's control branch intentionally emits diagnostics without frame assertions. The actual host acceptance expression was verified against this captured pass and counterexamples with 99 frames, 35 ms p95, 10.01% jank, and a missing window; each counterexample was rejected.

The long Settings result and failed frozen-running comparisons narrow the next investigation toward running UI gestures/layout rather than assuming either recorder activity or long measurement duration alone causes degradation. Nested scroll behavior remains to be isolated; no root cause is established. Release build, test compilation, formatting and lint passed for the final diagnostic change. All prior failures remain evidence; performance stays B.

### Failure endpoint geometry

The opt-in `--capture-failure` diagnostic records visible heading/button bounds after each measured window and captures one screenshot after the first jank failure. The normal benchmark and budgets are unchanged. A twelve-window frozen-running run failed windows 5, 11 and 12 at 73.91%, 12.90% and 81.18% jank. [All windows, geometry and APK identities](verification/running-frame-geometry.json). The recording service remained absent throughout this diagnostic.

Every endpoint had identical SECTION AVERAGE bounds [140,60][358,90] and Pause bounds [143,396][356,431], with neither RUN TOTALS nor Lock touch visible. Visual inspection of the local synthetic failure screenshot showed the normal pace page. This weakens a persistent page-offset explanation; it does not exclude transient mid-gesture behavior. Screenshot capture followed window 5, then five windows passed before failures returned. Added diagnostic work can perturb later windows, so this sequence is not causal proof of recovery. The screenshot and raw output remain in ignored build/verification/frame-geometry.

Release instrumentation compilation, formatting and lint passed for this opt-in diagnostic; the twelve-window execution exercised screenshot capture and cleanup and correctly exited with failure. No production source change or full-suite rerun is claimed. Performance remains B.

Input investigation: the emulator's `input` usage exposes swipe duration but no frequency option. Current [AOSP InputShellCommand](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/input/InputShellCommand.java) caps swipe injection at 120 Hz. That upstream source is not yet mapped to the emulator's exact image; older implementations must not be used to claim the present workload floods events. Input cadence remains a diagnostic hypothesis, not grounds for relaxing the workload or accepting the failed result.

### Measured input cadence in retained traces

`tools/analyze_running_input.py` matches actual app-channel publishMotionEvent timestamps to all 24 raw gfxinfo windows from the detailed-graphics and no-gfx captures. Every window has exactly 20 matched DOWN/UP pairs with no incomplete gesture. [Trace hashes and results](verification/running-input-cadence.json). This is retained-trace analysis, not a new performance run.

In both traces, running window 1 has a median 24 move events per gesture (16.68/17.15 ms median interval), while subsequent running windows have 12 (roughly 33.1–33.4 ms). Settings also has 12. Yet detailed-graphics windows 2–9 pass with 0–2.3% jank, while corresponding no-gfx windows 2–7 fail with 13.28–36.63% jank and windows 8–9 pass. Thus similar app-channel event publication cadence occurs in both passing and failing windows. This does not support an input-frequency flood explanation or a cadence-only explanation of the tracing difference. Publication timestamps are not hardware sampling rates or app-consumption latency.

The detailed trace's recorded RenderRate counter is always 60 and VsyncWorkDuration-app always 16,666,666 ns; RefreshRateChangePending is always zero. The no-gfx trace contains none of those counters, so it cannot establish unchanged display policy in the failing capture. Do not infer a 30 Hz display mode just from roughly 33 ms input intervals. The retained failures and original budgets remain unchanged; performance stays B. A useful next investigation is render/deadline behavior with minimal tracing perturbation, not speculative input throttling, recorder caching or thread changes. No app code or installed APK changed for this analysis.
