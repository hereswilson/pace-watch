# Upcoming section guidance — PW-018

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Partial implementation. The run totals page now shows the next prescribed stage, its distance/duration and numerical pace target, or clearly identifies the final prescribed section. It uses the same expanded plan order as recording and preview. Batched updates and manual skips therefore expose the actual next stage rather than replaying skipped stages.

Settings includes an opt-in Section countdown switch, off by default and persisted with other coaching preferences. During a timed stage, one cue may fire in its final five seconds, using the remaining moving time rounded up. Pause does not consume the cue or the remaining section time. It cannot repeat within the same stage, fire after zero, or invent a time estimate for a distance stage. It uses the existing one-second service loop and timed-stage wake handling, without another timer or sensor subscription.

The configurable CuePolicy now gives section transitions priority, followed by countdowns, milestones and pace. Countdown requests can preempt lower-priority speech/cooldowns while yielding to a section cue. They use the section voice/vibration choices and the voice master. See CUES.md for the current policy and tests. Existing pace smoothing, eight-second sustained-deviation filtering and repeat behavior are unchanged. The original recording and export boundaries are unchanged.

Two new JVM tests cover optional/once/pause/late/batched behavior and next-stage mapping across batched and manual transitions. The full 135-test JVM suite and 41 watch Android tests pass. Actual UI and preference persistence were reviewed on the round Wear emulator at normal/enlarged text sizes. One transient emulator rendering artifact disappeared in the settled frame (section-last-stable-1.3.png); no layout clipping remained in the new final-section message. No physical device was updated; only the phone was advertising debugging at the latest discovery check.

PW-010 independent channels, cadence, in-run mute and tested priority are now implemented locally (CUES.md). Still open: distance-stage advance-warning behavior and physical Samsung speech/haptic/timing/media validation. This timed-only countdown foundation does not close the full guidance or configurable-cue requirement. No claimed battery/runtime measurements come from these local checks.
