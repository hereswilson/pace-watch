package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.recordingSnapshot
import dev.wilson.pacewatch.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SectionGuidanceTest {
    @Test
    fun countdownIsOptionalOncePerSectionAndPauseAware() {
        val c = SectionCountdown()
        assertNull(c.cue(0, 6.0, false, true))
        assertNull(c.cue(0, 4.5, true, true))
        assertNull(c.cue(0, 4.5, false, false))
        assertEquals(5, c.cue(0, 4.5, false, true))
        assertNull(c.cue(0, 3.0, false, true))
        assertNull(c.cue(0, 2.0, true, true))
        assertNull(c.cue(0, 2.0, false, true))
        assertNull(c.cue(1, 0.0, false, true))
        assertNull(c.cue(2, null, false, true))
        assertEquals(2, c.cue(3, 1.2, false, true))
    }

    @Test
    fun batchedAdvanceOnlyExposesTheActualUpcomingStage() {
        val p =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Intervals","steps":[{"repeat":3,"steps":[{"title":"Work","seconds":10,"minSpeed":3},{"title":"Recover","seconds":10}]}]}"""
                )
            )
        val s = RunSession(1000, "test", plan = p)
        assertEquals("Recover", recordingSnapshot(s, 1000).nextStage!!.title)
        s.advanceStep(36000)
        assertEquals(3, s.stepIndex)
        assertEquals("Work", recordingSnapshot(s, 36000).nextStage!!.title)
        s.advanceStep(36000, true)
        assertEquals("Recover", recordingSnapshot(s, 36000).nextStage!!.title)
        s.advanceStep(36000, true)
        assertNull(recordingSnapshot(s, 36000).nextStage)
    }
}
