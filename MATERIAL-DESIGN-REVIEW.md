# Wear OS Material design review

Review date: 2026-09-11. Scope: the watch app and its complete navigation flow, using production Compose screens with local preview fixtures and emulator integration checks. The phone companion remains a separate form factor; this review does not certify its visual design. Physical Samsung validation (step 9) is still deferred.

## Design rules and implementation

The watch uses `androidx.wear.compose.material3` 1.5.0. `ui/WatchTheme.kt` is the shared source of Material color roles, typography and common dimensions. No new runtime library is required. Screens use the theme rather than isolated font sizes or hardcoded palettes. Black backgrounds, light foregrounds, lime primary actions, blue targets, purple biometrics, amber cautions and pink destructive/error treatments have consistent meanings. Warnings and sensor states also have text; color alone never supplies the instruction.

Typography retains system font scaling. App-owned supporting text has a 12sp minimum; ordinary action labels use 14sp. This is our design policy, not a claim that Google mandates one font size for every watch. Timers and pace use tabular numerals. Unit suffixes on numeric metrics are scaled relative to the metric style and remain on the text baseline; ordinary names ending in “mi” are not styled as measurements. An invisible word joiner keeps the slash and unit together when text wraps. Lines can grow and scroll instead of reducing the user's requested font size. Long running section names have a compact header and a full title in totals.

Standard controls have a 48dp minimum height. Round-screen pages have shared horizontal and bottom insets. Primary, neutral and destructive buttons use paired Material foreground/container colors. Boolean settings use the native Material `SwitchButton`, including its checked accessibility state. Cyclic choices (units, lap distance, cue frequency) remain labelled buttons because they are not booleans.

## Flow audit

| Area | Findings and resulting behavior |
|---|---|
| Ready / readiness | Selected workout and offline availability remain prominent. GPS preparation and pre-run checks are separate from Start. Feedback appears before Start on the ready and readiness screens. The ready menu explains the running gestures. Starting without a good fix retains confirmation. |
| Plan list / preview | Cached plans, unavailable workouts and refresh failure remain distinguishable. Review precedes use; mixed time/distance workouts do not imply a precise total distance. Lazy lists retain bounded composition. |
| Running / totals | Section average is dominant; current pace, target and remaining amount remain separate. Pause and the textual current-pace cue stay outside the scrolling metrics. Rotary input consumes metric overflow before changing pages; the same Material scroll indicator used elsewhere signals scrollable content. Totals contain full section title, overall distance/time, GPS and available biometrics. |
| Paused / touch lock / ambient | Resume and Finish & save precede secondary controls. Discard requires confirmation. Hold-to-unlock remains deliberate and labelled. Ambient displays run state rather than stale live measurements. |
| Save / history / recovery | Local save is distinct from Runna delivery and phone backup. History opens a summary. Delete, discard and recovery remain explicit flows. Uncertain upload retains the recording and a check/recovery path rather than encouraging duplicate sends. |
| Route / splits | Route gaps remain gaps; text describes empty or unavailable data. Split targets and missing historical targets are explicit. All controls use the same theme. |
| Settings / coaching | Boolean controls now expose native switch state. Choice buttons preserve their current value. Free-run target choices now follow miles or kilometres while storing seconds per kilometre. Settings apply to the next run where indicated. |
| HR zones | The editable field has a persistent accessibility label and a full 48dp input target in addition to its hint. Validation remains in presentation; four increasing boundaries are required. |
| Account | Phone handoff, check, cancellation and confirmed sign-out remain separate. Connection progress is outside the idle-only branch, so working and cancellation states remain visible. Errors remain visible text. No account action is required to continue an offline run. |
| Music | The return label is consistently “Back” in either ready or running context. At less than 225dp screen width, playback gets its own row and track navigation uses two controls; wider screens use three controls. Disabled player actions remain disabled. Playback and workout pause are separate actions. |

## Verification

The full build gate passed: formatting, architecture boundaries, JVM coverage reporting, both debug builds and Android lint. There are 182 JVM tests (core 7, backup 11, watch 144, phone 20), with zero failures/errors/skips. The ordinary watch-emulator suite passes 58 tests, including theme contrast and typography/target-size invariants.

The unit test for metric/imperial target choices was added before its implementation; the initial run failed because the requested formatting function did not exist. Additional checks cover ownership of theme literals and reject phone Material component imports in the watch UI. These are narrow regression guards, not a substitute for visual review.

Opt-in UI probes check native switch persistence/checked state, metric target selection, the labelled 48dp HR editor, account progress/cancellation, fixed Pause bounds while metrics scroll, and media controls at two sizes. The general matrix checks six round-screen/font combinations plus actual TalkBack focus/activation. The test driver requires an explicit JUnit success result and restores device settings. Initial test failures caused by offscreen labels, preserved scroll positions and whole-page overshoot and clipped accessibility bounds were corrected using the expected navigation contract and Android's precise accessibility reveal action; they are not counted as app failures or passes.

Saved and empty route flows passed at font scales 1.0 and 1.3. A final JVM regex probe checked ordinary words, numeric pace, missing heart data and moving-time suffixes. The final small suffix-formatting follow-up was built/linted and visually rechecked; unchanged lifecycle and navigation journeys were not repeated solely for that text rule. Screenshots complement these checks; reachability alone does not prove a good layout. Final opt-in results and artifact hashes are recorded in `verification/material-design-review.json`.

## Guidance used

- [Wear design principles](https://developer.android.com/design/ui/wear/guides/get-started/design-for-wearables/principles): short interactions and essential tasks at the wrist.
- [Wear Material design language](https://developer.android.com/design/ui/wear/guides/get-started/design-language): platform components and consistent visual language.
- [Typography roles and tabular numerals](https://developer.android.com/design/ui/wear/guides/styles/typography/apply), [font scaling and accessibility](https://developer.android.com/design/ui/wear/guides/styles/typography/accessibility).
- [Color application](https://developer.android.com/design/ui/wear/guides/styles/color/apply): semantic foreground/background pairings and contrast.
- [Adaptive design](https://developer.android.com/design/ui/wear/guides/foundations/adaptive-design/principles-adding-value): adapt to display size rather than shrinking everything.
- [Wear media controls](https://developer.android.com/design/ui/wear/guides/patterns/media/controls): touch targets and two/three-control layouts.
- [Wear accessibility](https://developer.android.com/training/wearables/accessibility): labelled controls and assistive interaction.

## Remaining validation

No emulator can establish outdoor glanceability, wet-hand operation, wrist motion, Samsung font rendering, sunlight readability or audible cue quality. Those remain physical-watch acceptance items. TalkBack automation verifies focus and activation, not the quality of spoken output or a complete human accessibility audit. Translation and right-to-left layouts are not certified by this English-only pass. No new watch installation, live upload or claim of universal Wear OS compatibility is made here.

Test reveal behavior follows the [AndroidX Compose accessibility implementation](https://android.googlesource.com/platform/frameworks/support/+/79b80f2e5ba5ab7403123d8b4fe216191ed3446d/compose/ui/ui/src/androidMain/kotlin/androidx/compose/ui/platform/AndroidComposeViewAccessibilityDelegateCompat.android.kt): show-on-screen reveals a target with the minimum scroll needed.
