package dev.wilson.pacewatch

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class CuePolicyTest {
    private fun run() = RunSession(1000, "test")

    @Test
    fun paceMuteAndVoiceMasterLeaveSectionVibrationIndependent() {
        val s = run()
        s.paceMuted = true
        val p =
            Preferences(
                voice = false,
                cues = CueOptions(paceVibration = false, sectionVibration = true),
            )
        val cue = s.cuePolicy.section(s, 2000, p)!!
        assertEquals(CueKind.SECTION, cue.kind)
        assertFalse(cue.voice)
        assertTrue(cue.vibrate)
        assertNull(s.cuePolicy.poll(s, 30000, p, false))
    }

    @Test
    fun batchedMilestonesCoalesceAndDoNotReplaySuppressedCues() {
        val s = run()
        val p = Preferences(cues = CueOptions(distance = DistanceCue.KM, timeMinutes = 5))
        s.metrics(3500.0, 3.0)
        val cue = s.cuePolicy.poll(s, 601000, p, false)!!
        assertEquals(CueKind.DISTANCE, cue.kind)
        assertTrue(cue.text.startsWith("3 kilometers"))
        assertNull(s.cuePolicy.poll(s, 602000, p, false))
        s.metrics(4500.0, 3.0)
        assertNull(s.cuePolicy.poll(s, 603000, p, true))
        assertNull(s.cuePolicy.poll(s, 620000, p, false))
    }

    @Test
    fun sectionPreemptsAndMutedSectionsDoNotCreatePhantomCooldown() {
        val s = run()
        val p = Preferences(cues = CueOptions(distance = DistanceCue.KM))
        s.metrics(1100.0, 3.0)
        assertNotNull(s.cuePolicy.section(s, 10000, p))
        assertNull(s.cuePolicy.poll(s, 10001, p, false))
        assertNull(s.cuePolicy.poll(s, 30000, p, false))
        val silent = p.copy(cues = p.cues.copy(sectionVoice = false, sectionVibration = false))
        s.metrics(2100.0, 3.0)
        assertNull(s.cuePolicy.section(s, 40000, silent))
        assertEquals(CueKind.DISTANCE, s.cuePolicy.poll(s, 40001, silent, false)!!.kind)
    }

    @Test
    fun enablingRemindersMidRunDoesNotReplayHistoryAndPauseDoesNotAdvanceTime() {
        val s = run()
        s.metrics(5500.0, 3.0)
        s.cuePolicy.poll(s, 601000, Preferences(), false)
        val p = Preferences(cues = CueOptions(distance = DistanceCue.KM, timeMinutes = 5))
        assertNull(s.cuePolicy.poll(s, 602000, p, false))
        s.pause(603000)
        assertNull(s.cuePolicy.poll(s, 1200000, p, false))
        s.resume(1200000)
        assertNull(s.cuePolicy.poll(s, 1201000, p, false))
        s.metrics(6100.0, 3.0)
        assertEquals(CueKind.DISTANCE, s.cuePolicy.poll(s, 1202000, p, false)!!.kind)
    }

    @Test
    fun aMilestoneAtPauseDoesNotBecomeStaleSpeechAfterALongBreak() {
        val s = run()
        val p = Preferences(cues = CueOptions(timeMinutes = 5))
        assertNull(s.cuePolicy.poll(s, 300000, p, false))
        s.pause(301000)
        s.resume(2000000)
        assertNull(s.cuePolicy.poll(s, 2001000, p, false))
    }

    @Test
    fun countdownPreemptsMilestoneSpeechAndCooldownButYieldsToSection() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Test","steps":[{"title":"Work","seconds":30},{"title":"Recover","seconds":4}]}"""
                )
            )
        val s = RunSession(1000, "test", plan = plan)
        val p = Preferences(countdown = true, cues = CueOptions(distance = DistanceCue.KM))
        s.metrics(1100.0, 3.0)
        assertEquals(CueKind.DISTANCE, s.cuePolicy.poll(s, 25000, p, false)!!.kind)
        assertEquals(CueKind.COUNTDOWN, s.cuePolicy.poll(s, 26000, p, true)!!.kind)
        s.advanceStep(27000, true)
        assertEquals(CueKind.SECTION, s.cuePolicy.section(s, 27000, p)!!.kind)
        assertNull(s.cuePolicy.poll(s, 28000, p, true))
        assertNull(s.cuePolicy.poll(s, 29000, p, false))
    }

    @Test
    fun guidanceResetKeepsSpeedAndLongerRepeatRetainsDeviationFilter() {
        val c = CurrentPace()
        var emitted = 0
        for (i in 0..90) {
            val at = 100000 + i * 1000L
            c.add(at, 2.0)
            if (c.cue(at, 0, 3.0, 4.0, 60000) != null) emitted++
        }
        assertEquals(2, emitted)
        c.resetGuidance()
        assertEquals(2.0, c.speedAt(190000)!!, 0.0)
        assertNull(c.cue(190000, 0, 3.0, 4.0, 60000))
    }
}
