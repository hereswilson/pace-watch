package dev.wilson.pacewatch.domain

import dev.wilson.pacewatch.contracts.*
import kotlin.math.floor

enum class CueKind {
    SECTION,
    COUNTDOWN,
    DISTANCE,
    TIME,
    PACE,
}

data class CoachingCue(
    val kind: CueKind,
    val text: String,
    val voice: Boolean,
    val vibrate: Boolean,
)

/**
 * One bounded policy per run. Milestones are consumed even when suppressed; no stale speech queue.
 */
class CuePolicy {
    private var blockedUntil = 0L
    private var blockedPriority = 0
    private var lastPriority = 0

    private fun priority(kind: CueKind) =
        when (kind) {
            CueKind.SECTION -> 4
            CueKind.COUNTDOWN -> 3
            CueKind.DISTANCE,
            CueKind.TIME -> 2
            CueKind.PACE -> 1
        }

    private fun allowed(kind: CueKind, now: Long, speechBusy: Boolean) =
        (now >= blockedUntil || priority(kind) > blockedPriority) &&
            (!speechBusy || priority(kind) > lastPriority)

    private fun emit(cue: CoachingCue, now: Long, hold: Long): CoachingCue {
        lastPriority = priority(cue.kind)
        blockedPriority = lastPriority
        blockedUntil = now + hold
        return cue
    }

    private var distance = 0.0
    private var moving = 0L

    private fun channels(
        kind: CueKind,
        p: Preferences,
        muted: Boolean = false,
    ): Pair<Boolean, Boolean> {
        val c = p.cues
        val pair =
            when (kind) {
                CueKind.PACE -> if (muted) false to false else c.paceVoice to c.paceVibration
                CueKind.SECTION,
                CueKind.COUNTDOWN -> c.sectionVoice to c.sectionVibration
                CueKind.DISTANCE -> c.distanceVoice to c.distanceVibration
                CueKind.TIME -> c.timeVoice to c.timeVibration
            }
        return (pair.first && p.voice) to pair.second
    }

    private fun event(kind: CueKind, text: String, p: Preferences): CoachingCue? {
        val flags = channels(kind, p)
        return if (flags.first || flags.second) CoachingCue(kind, text, flags.first, flags.second)
        else null
    }

    fun onPause(s: RunSession, now: Long) {
        distance = s.distance
        moving = s.moving(now)
    }

    fun section(s: RunSession, now: Long, p: Preferences): CoachingCue? {
        val result =
            event(
                CueKind.SECTION,
                s.currentStep?.let { "Next section. ${it.title}" } ?: "Workout sections complete",
                p,
            )
        if (result != null) {
            distance = s.distance
            moving = s.moving(now)
            return emit(result, now, 15000)
        }
        blockedUntil = now
        return null
    }

    fun poll(s: RunSession, now: Long, p: Preferences, speechBusy: Boolean): CoachingCue? {
        val interval =
            when (p.cues.distance) {
                DistanceCue.OFF -> 0.0
                DistanceCue.KM -> 1000.0
                DistanceCue.MILE -> 1609.344
            }
        val distanceMarker =
            if (interval > 0 && floor(s.distance / interval) > floor(distance / interval))
                floor(s.distance / interval).toLong()
            else null
        val timeInterval = p.cues.timeMinutes * 60000L
        val active = s.moving(now)
        val timeMarker =
            if (timeInterval > 0 && active / timeInterval > moving / timeInterval)
                active / timeInterval * p.cues.timeMinutes
            else null
        distance = s.distance
        moving = active
        val pace = channels(CueKind.PACE, p, s.paceMuted)
        if (!pace.first && !pace.second) s.currentPace.resetGuidance()
        if (s.paused || s.ended) return null
        val section = channels(CueKind.COUNTDOWN, p)
        val seconds =
            s.sectionCountdown.cue(
                s.stepIndex,
                s.remainingStepSeconds(now),
                false,
                p.countdown &&
                    (section.first || section.second) &&
                    allowed(CueKind.COUNTDOWN, now, speechBusy),
            )
        if (seconds != null) {
            val next = s.plan?.steps?.getOrNull(s.stepIndex + 1)
            val text =
                "$seconds ${if(seconds==1)"second" else "seconds"} until " +
                    (next?.title ?: "the final section ends")
            return emit(requireNotNull(event(CueKind.COUNTDOWN, text, p)), now, 6000)
        }
        if (distanceMarker != null && allowed(CueKind.DISTANCE, now, speechBusy)) {
            val unit =
                if (p.cues.distance == DistanceCue.KM)
                    if (distanceMarker == 1L) "kilometer" else "kilometers"
                else if (distanceMarker == 1L) "mile" else "miles"
            event(CueKind.DISTANCE, "$distanceMarker $unit completed", p)?.let {
                return emit(it, now, 6000)
            }
        }
        if (timeMarker != null && allowed(CueKind.TIME, now, speechBusy))
            event(CueKind.TIME, "$timeMarker minutes moving", p)?.let {
                return emit(it, now, 6000)
            }
        if ((!pace.first && !pace.second) || !allowed(CueKind.PACE, now, speechBusy)) return null
        val step = s.currentStep
        val slow = step?.slow ?: if (s.plan == null) 1000.0 / (s.targetSecondsPerKm + 30) else null
        val fast = step?.fast ?: if (s.plan == null) 1000.0 / (s.targetSecondsPerKm - 30) else null
        return s.currentPace
            .cue(now, s.stepIndex, slow, fast, p.cues.paceRepeatSeconds * 1000L)
            ?.let { emit(CoachingCue(CueKind.PACE, it, pace.first, pace.second), now, 0) }
    }
}
