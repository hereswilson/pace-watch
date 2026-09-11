# Running UX review — 2026-09-10

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Scope: source review of MainActivity.kt, RunnaConnectionActivity.kt, CurrentPace.kt and RunService.kt against current official Wear OS guidance, with Samsung material used as supporting context. Not an on-watch visual or outdoor usability validation. No UI code changed by this review.

Assessment: functional running prototype with useful sensor/coaching behavior; not yet optimized or validated for use while running.

Existing strengths: section-average pace separated from smoothed current pace, target range, section remaining, dark high-contrast display, main buttons48dp tall, explicit textual current-pace status, pause/save/discard confirmation, GPS preparation, foreground/OngoingActivity integration, ambient lifecycle handling, haptic/audio section transitions. These are implemented features, not proof of field reliability.

Priorities:
1. Separate ready/running/paused/finished states. Active dashboard currently scrolls into account setup, saved-run deletion, units, target and other settings. Preserve user's vertical-scrolling preference: active metrics first, one deliberate vertical swipe to totals, configuration outside this flow.
2. Improve glanceability. GPS and SECTION AVERAGE labels are9sp; important labels should be larger in the next design. Current section name/index is down in details while GPS occupies the top. Use brief section label at top, largest section-average value, smaller clear target, current pace, and section remaining. These hierarchy choices are specific to this user's training goals, not a platform-mandated metric order.
3. Fix touch geometry. Main buttons48dp high meet the common Android minimum dimension, but the clickable GPS label is only12dp high. Make GPS details a full-size target on the ready screen. Fixed24dp side margins and fixed row heights do not establish round-screen safety or large-font support. Verify the actual498px/340dpi display (~234dp), round clipping and font scaling.
4. Simplify running controls. Current Pause / End pauses then opens a generic dialog; paused Resume / End also opens a menu. Use direct Pause and direct Resume, distinct Finish with confirmation, and separate Discard. Saved-run selection currently opens deletion immediately; show a summary first, with explicit local/synced state before deletion.
5. Add physical-button support only after detecting actual exposed buttons. No onKeyDown mapping exists. Wear OS documents foreground multifunction-button control for fitness; do not assume Samsung Ultra Quick Button is exposed to our app. Test device keycodes/capabilities before promising pause/lap assignments. Preserve system Home behavior.
6. Align visual guidance and spoken guidance. Audio waits for8seconds sustained deviation; displayed Current: Too fast/slow switches immediately from smoothed speed. Prefer a consistent stable guidance state to reduce flicker and contradictory signals. Keep distinct section-transition haptics and optional speech. Running-display smoothing exists; field tuning remains needed.
7. Improve ambient layout without misleading live metrics. Current ambient replaces everything with clock,RUN ACTIVE/PAUSED,Raise wrist for metrics. It correctly avoids presenting stale live values but loses spatial continuity. Keep key fields in familiar positions, show time and section context, and use placeholders for live values unless updates are demonstrably fresh. Respect low-bit/burn-in flags where applicable; don't force a bright screen for the entire run.
8. Use concise watch-native account/setup UI. New Runna connection page uses generic Android buttons and developer setup text. It is a diagnostic connection screen, not a finished consumer login experience. Move lengthy authentication setup to phone; show Connected/Reconnect/Sign out on watch. A toolkit migration alone would not fix the above interaction issues.

Proposed active hierarchy: section name/index -> section-average pace (largest) -> target range -> current pace and textual cue -> section distance/time remaining -> direct Pause. One vertical swipe to total distance,elapsed time,HR and lap details. Ready screen shows selected plan,permission/GPS readiness and Start. Paused screen offers Resume/Finish, with Discard separate. Finished screen summarizes data and distinguishes saved locally from confirmed Runna synchronization. Exact sizes must be established in round-device previews and movement tests, not chosen from this document alone.

Acceptance checks: essential metrics readable in a brief wrist glance while walking/jogging; no scroll required for target/current/section-average/remaining; safe Pause/Resume with sweaty hands; accidental taps don't finish/discard; no clipped labels at supported font sizes; low GPS and stale pace remain understandable; returning from ambient preserves active-run context; voice and haptics behave during section transitions/headphone changes; battery measured over a representative run. Hardware button support and ambient freshness need physical-device testing.

Sources:
- https://developer.android.com/design/ui/wear/guides/get-started/design-for-wearables — round-first layout and movement/distraction glanceability testing.
- https://support.google.com/accessibility/android/answer/7101858 —48dp touch target guidance (general Android accessibility).
- https://developer.android.com/training/wearables/user-input/physical-buttons — foreground multifunction buttons, capability metadata and fitness controls.
- https://developer.android.com/training/wearables/always-on — critical content,mostly black screen,stale-data placeholders,consistent layout,time and device-specific ambient requirements.
- https://developer.android.com/training/wearables/user-interfaces — current Wear UI toolkit/surface guidance.
- https://developer.samsung.com/one-ui-watch-tizen/wearables/overview.html — legacy Tizen design principles only; not current Wear OS implementation guidance.
- https://design.samsung.com/global/contents/galaxy-watch-8/index.html — Samsung rationale for glanceable circular watch UI; not API guarantees for SM-L715U.
