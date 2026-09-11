# Configurable coaching cues — PW-010

> Current consolidated verification: see [ENGINEERING.md](ENGINEERING.md). Test totals and device evidence below describe the original feature milestone.


Implemented locally; Samsung speaker/headphone/haptic and media-interaction validation remains outstanding.

## Controls

Settings > Cue settings provides independent voice and vibration choices for pace, section, distance and moving-time cues. The existing all-voice switch remains a master; vibration is independent. Older preferences retain their voice/zone/unit/target values, pace and section cues default to their previous behavior, and new distance/time reminders default off.

Pace-repeat choices are 30, 60 or 120 seconds. They only change repeated reminders for the same sustained deviation; the existing eight-second stability filter, freshness checks and minimum spacing for a new state remain. Distance reminders can be off, every kilometer or every mile, independent of display units. Moving-time reminders can be off or every 5, 10 or 15 minutes. Timed-section countdown remains opt-in and uses the section channel choices.

Mute pace cues is near the top of run totals and also available while paused. It is temporary for the current RunSession, does not change stored category choices, and does not mute section/countdown/reminder channels. The recorder owns the state and the UI waits for its snapshot. Muting stops an in-progress pace utterance/vibration, and unmuting restarts guidance qualification without resetting the measured speed. Starting another run clears the temporary mute. This command does not write a recording checkpoint solely for a presentation preference.

## Priority and timing

The pure CuePolicy is owned by each RunSession and used on the existing recorder owner thread. Section transitions have highest priority, then countdowns, then distance/time milestones, then pace coaching. Distance wins a same-tick distance/time tie; no second stale message is queued. Higher-priority countdowns can replace milestone or pace speech/cooldowns; they cannot replace a section cue. Haptic-only higher-priority cues stop lower-priority speech. Existing CueAudioFocus IDs prevent an old TTS callback from releasing a newer utterance's focus.

Section announcements hold lower-priority cues for 15 seconds; countdowns and milestones hold lower/equal-priority cues for six seconds. Muted sections create no phantom cooldown and do not consume a simultaneous milestone. Suppressed, paused or batched milestones update the cursor without accumulating a speech queue. A batch crossing several boundaries reports at most its latest milestone. Enabling reminders after progress has already been observed does not replay historical milestones. RunSession.pause consumes pending boundary progress so it cannot surface as stale speech after a long break. None of this changes the underlying distance, moving time, section/lap or export calculations.

Speech still depends on platform readiness and audio focus; a cue request is not proof of audible delivery. The native layer handles TTS, focus and haptics, while UI sees contracts and actions only. There is no new timer, sensor subscription, worker thread, external library or unbounded pending-cue list.

## Validation and limits

Behavior tests cover channel independence/master voice, pace mute, coalesced/suppressed milestones, muted section boundaries, real pause/resume behavior, countdown preemption and existing pace filtering with longer repeats. Tests also cover serialized preference edits and recorder-owned mute state. Android tests check preference recreation and legacy defaults without resetting unrelated settings. Emulator UI checks exercise every channel, all interval/cadence cycles, process restart, and running/paused mute at normal/enlarged text sizes.

The recorder-thread diagnostic simulates 3,000 one-second ticks per round, discards warm-up and reports the median of three rounds. On this emulator it measured about 4.83 microseconds/tick with no pauses and 18.02 microseconds with 100 pause/resume pairs. It includes metric/speed updates and the existing moving-time calculation; it excludes settings loading, platform audio/haptics and physical battery/radio behavior. The pause-dependent cost comes from the existing moving-time query, not an accumulating cue queue. These measurements do not justify adding a cache or another thread to this policy. Results are in audit/cue-policy-benchmark.json.

Physical SM-L715U verification is still required for audibility, haptics, focus/ducking with music/headphones, countdown timing and long-run power use. PW-018 distance-stage advance warnings remain open. PW-030 will add explicit pre-run cue testing/readiness. Current local evidence and build hashes are tracked in audit/cues-verification.json.
