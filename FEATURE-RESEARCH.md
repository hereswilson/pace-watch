# Running-watch feature research

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Research date: 2026-09-11. Companion to [BACKLOG.md](BACKLOG.md) and the earlier [UX research](RUNNING-UX-RESEARCH.md).

## Method and limits

Reviewed official documentation for seven experiences: Apple Workout, Garmin, COROS, Samsung Health, Suunto, WorkOutDoors, and Gear Tracker II. These establish advertised behavior, not that we tested it. Capabilities vary by model, software, subscription, and region; another platform's feature does not establish Wear OS API access. Community posts below are qualitative anecdotes, including older posts, not prevalence measurements or current defect claims. Priorities and acceptance criteria are our product judgments for a personal SM-L715U running app. No competitor software was installed and no application code changed.

## Findings and sources

### R01 — COROS structured workouts

Stage preview, advance warnings, optional manual progression, short-window undo, and stage review are documented. These support making interval transitions understandable and recoverable. Our app already advances sections and keeps recording after the plan ends; those are not new backlog features. New work is countdown/upcoming context, manual stages, and undo (PW-018–020), plus the existing preview/review gaps (PW-006–007). [Official structured-workout guide](https://support.coros.com/hc/en-us/articles/360044426251-How-to-Follow-Structured-Workouts-on-COROS-Watches)

### R02 — Apple Workout

Pacer compares actual progress to a time/distance goal. Race Route compares a repeated route with a prior result. Track mode includes lane selection and lap alerts. These suggest ahead/behind time, a previous-run comparison, and a dedicated track experience (PW-021, 022, 028). We should not equate ordinary GPS recording with lane-aware track accuracy. [Apple outdoor-running guide](https://support.apple.com/en-euro/guide/watch/apdf2260a232/watchos)

### R03 — COROS Virtual Pacer

Shows remaining distance, estimated finish time, and a lead/deficit against a goal. This is useful context beyond instantaneous or section-average pace. PW-021 would preserve both existing pace readings and add a clearly labeled target comparison. [Virtual Pacer](https://support.coros.com/hc/en-us/articles/25514212194580-Virtual-Pacer)

### R04 — WorkOutDoors

The developer lists rolling pace windows, customizable fields, metric alerts, route overlays, offline maps, deviation warnings, and file export. Its interval guide supports several target types and configurable spoken information. These support PW-023–026 and reinforce the existing export, data-screen, and cue-setting items. Start with presets rather than exposing hundreds of settings. [Feature overview](https://www.workoutdoors.net/) · [Interval configuration](https://www.workoutdoors.net/Intervals.html)

### R05 — Suunto climb guidance

A route's elevation profile can show remaining ascent/descent and upcoming climbs. PW-027 would be a separate trail-running enhancement, dependent on usable route elevation data and validated elevation processing. It must not turn noisy altitude samples into precise-looking claims. [Suunto Vertical climb guidance](https://www.suunto.com/Support/Product-support/suunto_vertical/suunto_vertical/navigation/climb-guidance/)

### R06 — Garmin PacePro

Garmin describes a course-based pace strategy informed by elevation changes. PW-035 is a discovery item for optional terrain-aware guidance; it must remain distinct from the user's Runna targets. The official support page was searchable, but direct retrieval returned HTTP 403; this observation relies on its indexed official excerpt, not a full manual review. [Garmin PacePro support](https://support.garmin.com/en-GB/?faq=svpm2I38YB2sU5CiqFXyfA)

### R07 — Gear Tracker II on Wear OS

Its phone/watch sync lets users configure workouts on the larger phone screen. Its source settings distinguish metric sources, include external sensors, and describe signal-loss feedback. These are directly relevant examples for a phone configuration companion and transparent sensor selection (PW-029, 033). We will independently validate our own Health Services behavior rather than copy its fallback algorithms. [Phone/watch usage](https://www.limegreenv.com/v2/wiki/gtiidocsv2/usage/) · [Metric sources](https://limegreenv.com/v2/wiki/gtiidocsv2/sources/)

### R08 — Samsung Health / Ultra2

Samsung's product guide demonstrates importing a GPX trail route through the phone and selecting it on the watch. This reinforces the relevance of PW-026 to this hardware family. A Samsung first-party capability is not proof that our app has the same integration access. [Samsung Ultra2 feature guide](https://www.samsung.com/us/watches/galaxy-watch-ultra2/)

### R09 — COROS nutrition reminders

Timed nutrition reminders are a documented activity feature. PW-025 would offer user-chosen reminder timing; the app would not prescribe nutrition or estimate medical needs. [Nutrition alerts](https://support.coros.com/hc/en-us/articles/4956724088468-Setting-Up-Nutrition-Alerts)

### R10 — COROS track running

A dedicated track mode provides lane-aware behavior. This is another example for PW-028, not evidence that matching algorithms or calibration are available to us. [Track Run](https://support.coros.com/hc/en-us/articles/360039841832-Track-Run)

### R11 — COROS training notes

Selected COROS models support post-workout perceived-exertion ratings and voice notes. PW-031 starts with a simple optional effort rating and note, leaving voice capture as a later option. [Training notes and RPE](https://support.coros.com/hc/en-us/articles/43054305787924-Log-Training-Notes-and-RPE-with-Your-Voice)

### R12 — COROS Resume Later

The documented mode saves progress during an extended break and later combines recording segments. Our interrupted-recording recovery currently saves committed data; it does not provide this deliberate suspend-and-resume workflow. PW-032 needs explicit gap semantics and durable session ownership. [Resume Later](https://support.coros.com/hc/en-us/articles/4409363080980-How-to-Use-Resume-Later)

### R13 — COROS phone music controls

The December 2025 update documents controlling music/podcasts playing on a phone. Our current media integration observes watch-local sessions, so PW-034 is separate companion work. [Feature update](https://support.coros.com/hc/en-us/articles/43762420861076-December-2025-Feature-Update-Highlights)

## What runners praise and complain about

- A March 2024 Wear OS discussion asks for split announcements, configurable pace/heart-rate alerts, and export. One reply recommends Gear Tracker II. The author later notes an announced Pixel update, so this is evidence of desired workflows, not a claim that Fitbit still lacks them. Implication: prioritize clear cues and data portability (PW-005, 010, 024). [Discussion](https://www.reddit.com/r/WearOS/comments/1b675lj/running_apps_better_than_fitbit/)
- A December 2024 Garmin discussion describes repeated in/out-of-range alerts near a pace boundary. Direct page retrieval failed; only the indexed discussion excerpt was available. Implication: preserve our sustained-deviation filtering, allow pace cues to be muted independently, and avoid overlapping announcements (PW-010). [Discussion](https://www.reddit.com/r/Garmin/comments/1h4tumt/)
- A January 2024 lap-undo discussion contains both enthusiasm for correcting accidental laps and complaints about unintentionally triggering undo. Implication: make the action explicit and short-lived rather than remapping a common button without explanation (PW-020). This is historical feedback, not a current Garmin capability audit. [Discussion](https://www.reddit.com/r/Garmin/comments/194zw8d/)
- The earlier project research includes positive reactions to configurable WorkOutDoors displays and complaints about setup effort. That argues for strong defaults and phone configuration, not maximal settings density. [Earlier evidence and links](RUNNING-UX-RESEARCH.md)

## Recommended adaptation

The most valuable near-term additions are workout preview, upcoming-section/countdown cues, a pre-run sound/haptic test, selective alert controls, and a target-time lead/deficit. The cue test (PW-030) is our own inference from this project's audio-routing uncertainty and the earlier UX research, not a claimed competitor feature.

Keep navigation, track calibration, terrain-adjusted guidance, and previous-route comparison behind feasibility work. They require validated data and could increase battery use or distract from Runna workouts. Navigation, fuel reminders, and pace alerts must share a cue priority policy: a section transition should not be buried under a lower-priority reminder.

This is a backlog, not a commitment to copy every competitor capability. For personal use, reliable recording, recoverable files, and the plan-to-upload workflow retain priority over feature breadth.
