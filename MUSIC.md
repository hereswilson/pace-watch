# Music on the watch

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


During a run, swipe left from pace or totals to Music. Swipe right or use Back to run to return; upward swipe still shows totals. A section transition returns to pace. Music is also available from the ready and paused menus. Pausing music does not pause the workout.

Install and sign into Spotify or YouTube Music in the provider's watch app. Select a playlist and arrange downloads there. Connect Bluetooth headphones to the watch when playing both music and voice cues from it. Start playback, then return to Pace Watch. Playback and offline availability remain subject to the provider's account/device rules.

## Access and fallback

Embedded controls use Android media sessions. Enable music controls opens Android's notification-access settings after an explanation. Granting access is optional. MusicAccessService has no notification-reading callbacks; Pace Watch does not persist or transmit track metadata or notifications. No additional service login, Spotify SDK, network API, credentials, or audio-file access is used.

Some watches do not expose this settings screen or permit access. The UI reports that and retains Open Spotify / Open YouTube Music shortcuts. Missing players prompt installation through the watch Play Store; nothing is installed automatically. This setting is separate from permission to show Pace Watch's recording notification.

The currently playing session is preferred, then the selected session if still present, then the first available session. Controls are enabled only when that session advertises the corresponding action. Track information follows callbacks; absent metadata and session removal clear the display. Sessions are observed while the activity is started and detached when stopped. UI gets an immutable MusicState plus typed actions through the composition root; no platform access was added to Compose or the ViewModel.

This controls sessions exposed on this watch. A phone-side media-session bridge, playlist browser, embedded streaming, volume UI, and automatic player installation are not implemented. A provider might expose a remote playback session on the watch, but that is not guaranteed.

## Voice guidance

RunService requests AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK immediately before speaking, using navigation/speech attributes. If focus is denied, speech is skipped; existing haptics remain available. Completion, TTS error, interruption, and service teardown release focus. Utterance IDs prevent a flushed cue's late completion from releasing its replacement. A 15-second watchdog stops stalled speech and releases focus. Focus loss stops speech immediately. All focus/TTS lifecycle callbacks rejoin the recorder owner thread.

Compatible music playback temporarily lowers volume and restores it when focus is released. Podcast/speech players may pause, and player policy determines resumption. Audio routing, real Spotify ducking, offline playback, calls, and Samsung notification-access availability require physical-device checks; emulator evidence is not a substitute.

## Verification

Build and boundary checks: `./build.ps1 -Tasks testDebugUnitTest,lintDebug,assembleDebug`.
Run Android instrumentation with ANDROID_SERIAL=emulator-5554 and `connectedDebugAndroidTest`.

69 JVM/app tests and 22 emulator Android tests passed (91 total). MusicIntegrationTest covers supported actions, missing metadata, real MediaSession play/next commands and asynchronous state changes, session removal, overlapping cue IDs, and focus cleanup. Existing storage/recorder checks remain green. No account login or external playback occurs in these tests.

`review_music.py` exercises the actual UI with debug-only synthetic track state, music/pace/totals navigation, playback buttons, missing-player fallback, long titles and 1.0/1.3 font sizes. Review output is in `ui-review/music-*.png` and `music-result.json`. Debug fixtures cannot start on a physical watch.

Physical Samsung SM-L715U validation is pending a debugging connection. No new APK has been installed on that watch for this change yet.

References:
- https://developer.android.com/reference/android/media/session/MediaSessionManager
- https://developer.android.com/reference/android/media/session/MediaController
- https://developer.android.com/media/optimize/audio-focus
- https://support.spotify.com/us/article/spotify-on-wear-os/

Final local review passed for normal and larger text; screenshots were inspected. Real RunService GPS preparation/startup and shutdown also passed with no runtime crash or remaining service. Combined evidence: audit/music-verification.json.
