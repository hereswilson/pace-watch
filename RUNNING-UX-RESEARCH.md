# Pace Watch: running UX research and recommended flows

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Research date: 2026-09-10. This extends RUNNING-UX-REVIEW.md from visual/platform guidance into competitor flows and user experience. No product code changed in this research pass.

## Method and limits

Desk research across seven experiences: Runna on Apple Watch, Apple Workout, Garmin running workflows, COROS, Samsung Health, WorkOutDoors, and Gear Tracker II; Strava Wear OS was examined as an additional sign-in/sync reference. Manufacturer/developer documentation establishes described behavior. First-person Reddit/forum accounts provide qualitative likes and complaints; these are not verified defects, representative samples, or failure-rate measurements. No competitor app was installed or usability-tested on hardware. Search included both positive and negative terms; community posts still overrepresent problems and enthusiasts. Prefer 2025–2026 accounts; clearly label older Gear Tracker feedback and historical sync reports. Do not generalize a particular model/version to every watch. Apple hardware gestures illustrate interaction patterns, not Samsung API availability.

## Competitor evidence

### Runna on Apple Watch / Runna with Garmin

Runna documents wrist-based planned workouts, coaching, a controls screen, button-based pause/resume, optional early-step advance, and confirmed ending. Its own watch app and Apple Workout integration differ: personalized Runna audio is not supplied through the latter. This makes the selected recording path part of setup UX. [Runna Apple Watch guide](https://support.runna.com/en/articles/6306200-how-to-use-your-apple-watch-with-runna)

Users describe liking audio pace coaching and having the planned session appear when they start a run on Garmin. These are separate anecdotes, not satisfaction statistics. [Audio-cue discussion, April 2025](https://www.reddit.com/r/runna/comments/1jt31zq/) and [watch integration discussion, May 2025](https://www.reddit.com/r/runna/comments/1ku6m9v/)

A September 2026 Wear OS user describes the same fragmented experience our project addresses: desired pacing cues and HR do not line up across their phone/watch apps; cumulative pace alone was insufficient for their workout. Other respondents report happy supported-watch experiences. [First-person discussion](https://www.reddit.com/r/runna/comments/1w996xx/runnastrava_pace_cues_hr/)

Missing-run accounts are concerning because congratulatory completion does not tell users whether data reached their account. An April 2024 thread includes a reported Series3-specific fix and later anecdotes, so it is not evidence that the original bug persists everywhere. Current Runna troubleshooting separately acknowledges sync delays and warns that reinstalling can erase unsynced data. [Historical user thread](https://www.reddit.com/r/runna/comments/1c4tu65/run_disappeared/) · [Current troubleshooting](https://support.runna.com/en/articles/6976566-troubleshooting-guide-for-the-apple-watch)

Lesson: download the actual plan, make audio routing clear before departure, and make local-save and cloud-confirmation states distinct.

### Apple Workout

Apple documents optional Precision Start on Ultra, physical pause/resume, end confirmation, resume reminders, and protection against accidental touches. These are useful patterns for clear recording state and error prevention. [Workout settings](https://support.apple.com/en-gb/guide/watch/apde0be691be/watchos)

A June 2026 structured-workout thread reports difficulty noticing interval changes and asks for stronger audible countdowns; replies praise Garmin's readability. Treat the missing-cue claim as a reported experience, not proof of all current Apple configurations. [Interval-cue discussion](https://www.reddit.com/r/AppleWatch/comments/1ua4o6t/running_structured_workouts_with_an_apple_watch/)

Lesson: a subtle vibration is insufficient for some runners. Offer a cue test and salient transition signal; avoid making runners continuously watch the timer.

### Garmin

The Forerunner970 manual explicitly separates stopping the timer from choosing Resume, Save, or Resume Later. This is evidence that a paused action menu can be legitimate; our earlier recommendation for direct controls is an app-specific simplification, not a universal rule. [Stopping an activity](https://www8.garmin.com/manuals/webhelp/GUID-025D75CF-3445-49E1-8D81-1AA74AB4E00F/EN-US/GUID-996CC115-E86F-4FA9-8C13-1405A9A7485F.html)

Runna users praise on-watch plan availability and a target-range indicator. Other runners dislike incessant pace warnings, especially around boundaries or on hills even when the section average is acceptable. [Positive integration report](https://www.reddit.com/r/runna/comments/1ku6m9v/) · [Pace alert discussion, 2023](https://www.reddit.com/r/Garmin/comments/16puwj2/) · [Recent duplicate phone/watch alerts, August2026](https://www.reddit.com/r/GarminWatches/comments/1vi4a2m/965_s26u_too_many_pace_alerts/)

Lesson: predictable physical controls, explicit paused state, and a target indicator are useful. Alert cadence and which device speaks must be controlled. An average-on-target section and a temporary current-speed deviation are different facts.

### COROS

COROS documents stage previews, automatic or manual advancement, upcoming-target alerts, a primary stage screen, an option to continue recording after the last stage, and short-window undo for accidental advances. [Structured workouts](https://support.coros.com/hc/en-us/articles/360044426251-How-to-Follow-Structured-Workouts-on-COROS-Watches)

Users praise simplicity and quick workout access. Others report accidental lap advances or difficulty finding the documented undo operation on their model. Documentation and discoverability can diverge. [Positive/negative discussion, January2026](https://www.reddit.com/r/Coros/comments/1qfkzck/what_actually_is_good_in_coros/) · [Accidental lap report, April2025](https://www.reddit.com/r/Coros/comments/1k2rp75/) · [Undo confusion, August2026](https://www.reddit.com/r/Coros/comments/1w3a5pj/cant_go_back_to_previous_stage_of_workout/)

Lesson: keep upcoming context available, separate plan completion from recording completion, and make accidental-step recovery explicit. Undo must preserve actual recorded timestamps and samples; it cannot fabricate a completed interval.

### Samsung Health

Samsung documents running metrics and workout completion. [Official workout guide](https://www.samsung.com/us/support/answer/ANS10006858/)

Recent August/September2026 feedback focuses on changed muscle memory: users expecting the former countdown start report running before pressing the newly required play control. Other reports describe difficulty keeping workout information visible or unexpected pause behavior. These are model/version-specific reports, not verified conditions on SM-L715U. [Start-flow feedback, August2026](https://www.reddit.com/r/GalaxyWatch/comments/1vfh3af/newest_update_driving_me_crazy_play_button_for/) · [Update complaints, September2026](https://www.reddit.com/r/GalaxyWatch/comments/1w4rjc9/horrible_samsung_health_update/) · [Frozen-display report, April2025](https://www.reddit.com/r/GalaxyWatch/comments/1k6iija/)

A hands-on reviewer separately reported a mismatch between displayed pace and coaching, plus repeated on-pace notifications. That is one reviewer's test, not an accuracy benchmark. [Running Coach review](https://www.androidcentral.com/wearables/samsung-running-coach-galaxy-watch-8-is-cool-idea-held-back-by-hardware-and-execution)

Lesson: preserve predictable start/navigation semantics. Confirm recording with a moving timer plus clear haptic/audio feedback. Display and speech should use the same guidance state.

### WorkOutDoors

The developer documents configurable metrics, layout/text size, phone-created intervals, target-specific screens and cues, and physical/gesture shortcuts. [Workout features](https://www.workoutdoors.net/Workout.html) · [Intervals](https://www.workoutdoors.net/Intervals.html) · [User guide](https://www.workoutdoors.net/UserGuide.html)

Users praise large personally relevant fields, maps, and flexible physical controls. Other users describe spending substantial time assembling schedules/screens and dislike manually recreating workouts already purchased in a training service. [Mixed feedback, June2026](https://www.reddit.com/r/applewatchultra/comments/1u94z7a/workoutdoors_or_apple_fitness_app_for_running_on/) · [Physical-control setup discussion, September/October2025](https://www.reddit.com/r/AppleWatch/comments/1nr3s67/trail_running_with_apple_watch_ultra_3_workoutdoor/)

Lesson: ship a strong default running layout and import Runna's plan. Offer a few optional presets before a full screen designer. Keep extensive configuration on the phone.

### Gear Tracker II

The developer documents phone/watch configuration sync and the option to return to a chosen data screen after lap/split/alert events. [Usage](https://www.limegreenv.com/v2/wiki/gtiidocsv2/usage/) · [Layout](https://limegreenv.com/v2/wiki/gtiidocsv2/layout/)

Older Wear OS discussions praise customizable fields, sensor support and structured-workout integrations, while noting less intuitive setup. These reports are from2024 and may not describe today's UI. [Positive setup account, December2024](https://www.reddit.com/r/WearOS/comments/1hfr4rm/) · [Interval-app discussion, September2024](https://www.reddit.com/r/WearOS/comments/1fm6kv2/)

Lesson: return predictably to the running view after a transient cue. Rich capability must not require configuring everything before the first run.

### Strava Wear OS: setup and sync reference

Strava documents using phone authentication for watch setup. This validates the usability pattern, not access to another app's session. [Official setup](https://support.strava.com/en-us/articles/15402134-wear-os-and-strava)

A2026 user reports completing an activity while neither the account nor the unsynced count showed it. That is an anecdote, not confirmed data loss. [Report](https://www.reddit.com/r/Strava/comments/1qnr84v/recorded_activity_with_strava_app_on_galaxy_watch/)

Lesson: maintain a visible local run history and support a meaningful Retry action. Strava is not our proposed upload route for Runna Pace Insights.

## Recommended flows for our app — design proposals, not existing features

| Flow | Proposed interaction | Why |
|---|---|---|
| Connect once | Phone-based sign-in, named account confirmation, watch connection success, downloaded-plan status | Minimize watch typing and hidden pairing state |
| Daily home | Today's workout first; Other workouts and Free run secondary | Copy the low-effort access users praise |
| Select/prepare | Selecting a run starts GPS preparation automatically; show plan preview, readiness, HR availability, offline availability | Avoid a redundant mandatory Prepare button |
| Start | One clear Start run action; short cancellable countdown by default; haptic and optional voice confirm actual recording | Reduce start ambiguity without accidental auto-recording |
| Offline start | Downloaded workouts remain runnable when authentication/network unavailable; unavailable workouts show Download needed | Connection troubles should not strand the runner |
| Running | Stage title/index, section average,target,current pace,status,remaining on main view; totals one vertical swipe away | Preserve this user's vertical navigation and section-average priority |
| Transition | Advance automatically for scheduled time/distance; show next target and distinctive haptic/speech then return to main view | Reduce watch checking and lost context |
| Manual skip | Explicit Next section separate from Mark lap; guard accidental activation and offer a clearly labelled undo | Prevent accidental disruption of the plan |
| Pause | Pause timer immediately, show unmistakable Paused state with Resume primary and Finish secondary | One intentional action for common control |
| Plan complete | Say Plan complete; continue recording as extra running until explicit Finish | Avoid dropping the final walk/run home |
| Finish | Confirm finishing, commit data locally, show summary; feedback/rating optional afterward | Preserve effort without blocking on network/forms |
| Upload | Saved on watch -> Uploading -> Confirmed in Runna; show retry/auth-needed states in history | Eliminate vague completion/sync messaging |
| Interrupted | Recover stored samples, explain any gap, permit safe continuation or finish when technically supported | No silent discard or invented continuity |
| Delete | Open run summary first; explicit Delete local recording with unsynced status; cloud deletion separate | Avoid turning history browsing into a destructive flow |

Start-with-poor-GPS must be an explicit informed option; never claim readiness without a usable fix. Do not silently treat a GPS-denied recording as a valid outdoor distance run. A missing HR reading should be visible but need not prevent starting.

Coaching defaults: section-transition cues on; current-pace alerts on sustained boundary changes; one back-on-pace cue; no periodic on-pace reassurance by default. Optional timed/distance summaries and quiet mode can serve different preferences. Keep a short grace period after start/transition and reject stale speed. Exact windows and cue density require testing; there is no evidence here establishing universal optimum thresholds. Current code already smooths speed and delays speech, but the visual status uses instantaneous classification of smoothed speed; align them. Do not convert a conversational-effort section into a rigid minimum pace.

Physical pause/resume should be tested on available Samsung multifunction keys; don't assume Apple/Garmin/COROS mappings or Ultra Quick Button access. Touch lock is valuable only if unlocking and essential controls remain obvious and operable.

## What this changes from our earlier advice

- Remove a mandatory extra Prepare tap from the everyday flow; do sensor preparation when the workout is selected.
- Keep an unmistakable Start rather than silently auto-starting on selection. Complaints about a redesign reflect learned behavior, not proof that explicit Start is inherently wrong.
- Separate plan-end from recording-end.
- Add explicit accidental-skip recovery and separate skip versus lap actions.
- Give sync/recovery the same priority as the running screen.
- A paused controls menu is not automatically bad UX: Garmin documents one. Our two large Resume/Finish actions suit this small app; nested dialogs and ambiguous labels are the actual issue.
- Do not build a comprehensive layout editor. Start with a validated default and, later, a small number of presets.

## Priorities and validation

P0 before relying on it daily: accurate persisted recording; offline plan access; unmistakable start/pause/finish; never delete on upload failure; explicit locally saved/cloud confirmed states; interruption recovery. P1: stage preview/transition cues, guarded skip, consistent coaching, physical controls if supported, glanceable layout and ambient return. P2: customization presets, optional summary cue cadence, cue testing and richer post-run review.

Acceptance tasks on the actual Samsung watch:
1. Open today's downloaded workout offline and start without account interaction; confirm recording using sound/haptics and moving timer.
2. Repeat start while GPS is slow or permissions denied: identify whether distance will be recorded, without guessing.
3. Jog and identify current section,target,current pace,section average and remaining without scrolling; view totals with one deliberate vertical swipe.
4. Run short intervals with headphones, without headphones, and with music; identify transitions without watching the timer. Check cue/display agreement around a pace boundary.
5. Pause/resume with sweaty hands and available buttons; accidental touches must not silently finish/discard.
6. Accidentally skip a section and recover without corrupting recorded samples; inspect section/lap semantics afterward.
7. Complete the final planned stage and continue jogging; recording must continue until Finish.
8. Finish offline, restart the app, reconnect, and retry repeatedly: local data remains, exactly one cloud activity appears, and UI status follows evidence.
9. Revoke/expire authentication: downloaded workouts still record; queued uploads ask for reconnect and preserve data.
10. Test ambient return, supported text scaling, interrupted process, and battery over a representative run. Define pass/fail from observed results, not emulator screenshots alone.

Open evidence gaps: no representative survey, no direct competitor usability sessions, sparse current Gear Tracker user feedback, uncertain Samsung Quick Button accessibility, and no validation that every reported bug remains present. These findings support our next design/test pass; they do not certify our implementation. The prior phone-session auth prototype remains built but pending on-watch installation/validation.
