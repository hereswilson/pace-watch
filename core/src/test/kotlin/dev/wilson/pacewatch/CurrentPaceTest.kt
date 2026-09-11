package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class CurrentPaceTest {
    @Test
    fun smoothsSpeedAndRejectsOldOrStaleSamples() {
        val p = CurrentPace()
        p.add(1000, 3.0)
        p.add(2000, 6.0)
        assertEquals(
            "One second at a 3-second smoothing constant",
            3.850406068278632,
            p.speedAt(2000)!!,
            1e-12,
        )
        val before = p.speedAt(2000)
        p.add(1500, 100.0)
        assertEquals(before, p.speedAt(2000))
        assertNull(p.speedAt(8000))
        p.reset()
        assertNull(p.speedAt(8000))
    }

    @Test
    fun announcesSustainedDeviationAndRecoveryOnly() {
        val p = CurrentPace()
        val cues = mutableListOf<Pair<Long, String>>()
        for (t in 1000L..40000L step 1000) {
            p.add(t, if (t <= 12000) 2.0 else 2.8)
            p.cue(t, 0, 2.5, 3.0)?.let { cues.add(t to it) }
        }
        assertEquals(
            "Exactly one sustained warning followed by one recovery",
            listOf(10000L to "Speed up", 23000L to "Back on pace"),
            cues,
        )
        assertNull("Stale speed must not produce guidance", p.cue(50000, 0, 2.5, 3.0))
    }

    @Test
    fun invalidReadingsFreshnessBoundaryAndLongGapsAreExplicit() {
        val p = CurrentPace()
        p.add(1000, 3.0)
        for (value in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) p.add(2000, value)
        assertEquals(3.0, p.speedAt(6000)!!, 0.0)
        assertNull("Five-second freshness expires immediately afterward", p.speedAt(6001))
        assertNull("Future sample is not current", p.speedAt(999))
        p.add(12000, 6.0)
        assertEquals("Long gap resets smoothing", 6.0, p.speedAt(12000)!!, 0.0)
    }

    @Test
    fun sectionAverageResetsAndExcludesPause() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Test","steps":[{"title":"One","seconds":10},{"title":"Two","seconds":10}]}"""
                )
            )
        val s = RunSession(1000, "Test", 360, plan)
        s.metrics(30.0, 3.0)
        assertEquals(3.0, s.sectionAverageSpeed(11000)!!, 0.001)
        s.advanceStep(11000)
        assertNull(s.sectionAverageSpeed(11000))
        s.pause(12000)
        s.resume(22000)
        s.metrics(50.0, 4.0)
        assertEquals(4.0, s.sectionAverageSpeed(26000)!!, 0.001)
    }
}
