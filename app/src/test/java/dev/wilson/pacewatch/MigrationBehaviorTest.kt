package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.envelope
import dev.wilson.pacewatch.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Characterization contract established before the architecture/UI migration. */
class MigrationBehaviorTest {
    private fun plan() =
        WorkoutPlan(
            JSONObject(
                """{"version":1,"title":"Tempo","workoutId":"plan-123","steps":[{"id":"one","title":"Tempo","seconds":10,"minSpeed":2.5,"maxSpeed":3.0}]}"""
            )
        )

    @Test
    fun finalSectionDoesNotFinishRecording() {
        val s = RunSession(1000, "Test", plan = plan())
        assertTrue(s.advanceStep(11000))
        assertNull(s.currentStep)
        assertFalse(s.ended)
        s.metrics(70.0, 2.9)
        assertEquals(70.0, s.distance, 0.0)
    }

    @Test
    fun pauseFreezesMovingTimeAndClearsCurrentPace() {
        val s = RunSession(1000, "Test")
        s.speedSample(5000, 2.9)
        s.pause(6000)
        assertEquals(5000L, s.moving(20000))
        assertNull(s.currentPace.speedAt(6000))
        s.resume(21000)
        assertEquals(6000L, s.moving(22000))
    }

    @Test
    fun sectionAverageAndCurrentPaceAreIndependent() {
        val s = RunSession(1000, "Test", plan = plan())
        s.metrics(30.0, 4.0)
        s.speedSample(11000, 4.0)
        assertEquals(3.0, s.sectionAverageSpeed(11000)!!, 0.0)
        assertEquals(4.0, s.currentPace.speedAt(11000)!!, 0.0)
        assertNull(s.currentPace.speedAt(17000))
    }

    @Test
    fun finishRetainsPlanIdentityAndDoesNotEnableStrava() {
        val s = RunSession(1000, "Test", plan = plan())
        s.metrics(30.0, 3.0)
        s.hr(2000, 140.0)
        s.finish(11000)
        val e = s.envelope(11000, 1.0, .9)
        assertEquals("plan-123", e.getString("workoutId"))
        assertFalse(e.getBoolean("syncStrava"))
        assertEquals("PHONE", e.getJSONObject("workout").getString("recordType"))
        assertEquals(
            10000L,
            e.getJSONObject("workout").getJSONObject("summary").getLong("movingTime"),
        )
    }
}
