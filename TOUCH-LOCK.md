# Touch lock (PW-008)

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


During a run, swipe up to totals and choose **Lock touch**. The locked screen keeps the lock label and **Hold to unlock** control fixed. Section/run average pace, current pace, distance, remaining work and guidance continue to update; the metrics area scrolls at larger text sizes. Back and short taps do not unlock or expose run controls. Holding the native Wear button restores the normal run screen, where Pause/Finish remain available.

The native button exposes a labeled long-click accessibility action (Unlock run controls), following [Android long-click accessibility guidance](https://developer.android.com/develop/ui/compose/accessibility/api-defaults). The platform supplies the long-press gesture threshold and accessibility semantics. Actual TalkBack use and wet/sweaty handling still require the physical Samsung gate; this app control lock is not a claim of system water-lock behavior.

The ViewModel rejects recording/navigation/settings actions while locked. Live recorder snapshots still flow, and no service, cue policy, GPS/HR subscription, upload or recording data is changed. Locking does not pause a run or mute announcements. An existing confirmation must be resolved before locking. The lock belongs to the current recording identity and clears if that recording ends or changes. It is presentation state, not a durable recording field. No timer, worker or dependency was added.

Local validation covers blocked Pause/Skip/Finish/Discard/Confirm/navigation/mute actions, live metric updates, explicit unlock, changed/ended recording identity, accessible long-click semantics and actual gesture recovery. Physical Samsung checks remain for awake/ambient transitions, leaving/returning to the app, TalkBack, sweaty handling and simultaneous section/audio/haptic cues. Hardware button behavior remains a separate PW-009 requirement.


Final local evidence: 163 JVM tests including layer rules and both app builds/lint passed. Normal/enlarged-font gesture checks passed, as did Home/return and font-configuration lock retention. Visual review caught the fixed unlock label disappearing after metric scrolling; rendering that button in its own button-sized offscreen layer resolved the reproduced case. The metrics viewport is clipped independently. No polling, sensor or recording-thread work was added. The final drawing-only change passed app build/lint and repeated gesture/screenshot review; lifecycle evidence preceded that drawing-only fix. See audit/touch-lock-verification.json. No physical phone/watch APK was changed.
