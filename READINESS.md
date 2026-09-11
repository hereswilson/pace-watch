# Pre-run checks (PW-030 / PW-002)

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Open **Pre-run checks** from the watch home screen. It shows the retained workout, warnings about the downloaded catalog, live GPS status, capability/permission checks, connected audio devices and vibration support. Start and GPS preparation remain explicit actions. Heart-rate support is not a live contact reading; the page says that readings become available during recording.

The optional **Test voice & vibration** action makes one test of both channels without changing saved cue settings. It does not prepare/start an exercise, create a recording or invoke an upload. A speech completion callback confirms engine completion only; the runner must confirm audibility and vibration. Connected devices are not a guaranteed speech route.

## Offline selection contract

RecordingFiles.readiness reads the selected snapshot and a bounded, validated local catalog. Missing/unreadable catalogs, removed/completed/skipped/unavailable runs, changed plan contents, unknown/future fetch times and catalogs at least 24 hours old produce warnings. A catalog refresh never replaces the selection. Local plans without Runna workout IDs do not acquire invented freshness claims. Unreadable selected plans fail rather than becoming free runs.

Start captures the reviewed selection hash (empty string identifies free run) and free-run target. Plan and weak-GPS warnings share one confirmation. The service validates that revision before starting Health Services and consumes the same snapshot it validated. Selecting a different plan or clearing it while the review is open requires a new review. Catalog changes alone do not alter the retained selection.

## Layers, cancellation and cost

Portable values and interfaces live in core contracts. File parsing/hashing stays in the repository on IO. Platform capability checks use an awaited Health Services future with a five-second bound; they do not subscribe to exercise data. UI displays immutable values and the existing live GPS snapshot. There is no added recording timer, sensor stream, growing collection or periodic network task.

The cue test owns one temporary native TTS instance, vibration request and the existing audio-focus helper on the main dispatcher. Initialization/completion callbacks complete deferred values; they cannot mutate UI or reopen released resources. A ten-second bound covers initialization and speech. All exits stop/shutdown speech, cancel vibration and release audio focus. Start waits for current cue-test cleanup; navigation, Activity stop and active recording cancel the test. Revision checks reject late UI results. The native adapter cleanup contains no suspensions.

References: [Android TextToSpeech lifecycle and asynchronous speak](https://developer.android.com/reference/android/speech/tts/TextToSpeech), [utterance completion and stop callbacks](https://developer.android.com/reference/android/speech/tts/UtteranceProgressListener), [AudioManager connected-device enumeration](https://developer.android.com/reference/android/media/AudioManager#getDevices(int)). The output enumeration reports connected output devices, not the route actually used by a TTS engine.

## Validation and open gates

Behavior tests cover freshness/unavailability, changed and corrupt selection, free-run identity, combined warnings, cancellation after navigation/another recording, duplicate cue taps, no exercise on test, and cleanup before Start. The emulator native test verifies that inspection and a canceled cue test retain exercise status and preferences and do not create RunService.

Physical SM-L715U checks remain required: outdoor fix/permission changes, headphones/speaker routing, actual speech/haptic sensation, interruption by another audio source, leaving/returning to the app, cue-to-recording handoff, offline operation and energy use. No emulator result establishes these physical outcomes. The private phone sign-in flow is untouched.
