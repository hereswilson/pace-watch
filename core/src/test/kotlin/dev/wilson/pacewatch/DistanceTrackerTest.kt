package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class DistanceTrackerTest {
    @Test
    fun deltasAndTotalsDoNotDoubleCount() {
        val d = DistanceTracker()
        d.interval(0, 1000, 3.0)
        d.interval(1000, 2000, 4.0)
        d.total(7.0)
        assertEquals(7.0, d.meters, 0.001)
        d.interval(1000, 2000, 4.0)
        d.interval(1500, 2500, 10.0)
        assertEquals(7.0, d.meters, 0.001)
        d.interval(2000, 3000, 3.0)
        assertEquals(10.0, d.meters, 0.001)
        d.total(20.0)
        d.total(15.0)
        d.interval(3000, 4000, Double.NaN)
        assertEquals(20.0, d.meters, 0.001)
    }

    @Test
    fun deltaOnlyDistanceAdvancesASection() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Test","steps":[{"title":"Run","meters":10},{"title":"Rest","seconds":5}]}"""
                )
            )
        val s = RunSession(1000, "Test", 360, plan)
        s.distanceTracker.interval(1000, 2000, 6.0)
        s.distanceTracker.interval(2000, 3000, 4.0)
        s.metrics(s.distanceTracker.meters, null)
        assertEquals(10.0, s.sectionDistance(), 0.001)
        assertTrue(s.advanceStep(3000))
        assertFalse(s.advanceStep(3000))
        assertEquals("Rest", s.currentStep!!.title)
    }
}
