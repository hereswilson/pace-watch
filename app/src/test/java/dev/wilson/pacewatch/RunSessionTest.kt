package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.envelope
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class RunSessionTest {
    @Test
    fun exactDistanceDoesNotInventSpeedAcrossAWideGap() {
        val s = RunSession(1000, "Rate gap", timestamped = true)
        s.metricsAt(2000, 3.0, null)
        s.location(2000, 40.0, -88.0, 100.0, 5.0)
        s.metricsAt(61000, 180.0, null)
        s.location(61000, 40.001, -88.0, 100.0, 5.0)
        s.metricsAt(62000, 183.0, null)
        s.location(62000, 40.0011, -88.0, 100.0, 5.0)
        assertEquals(2, s.points.length())
        assertEquals(1, s.droppedRouteSamples)
        assertEquals(62000L, s.points.getJSONObject(1).getLong("timestamp"))
        assertEquals(3.0, s.points.getJSONObject(1).getDouble("speed"), 0.0)
        assertEquals(183.0, s.distance, 0.0)
    }

    @Test
    fun routeInterpolationHasAnInclusiveFifteenSecondWindowAndDoesNotBlockFreshFixes() {
        for (gap in listOf(15000L, 15001L, 59000L)) {
            val s = RunSession(1000, "Gap test", timestamped = true)
            s.metricsAt(2000, 3.0, 3.0)
            s.location(2000, 40.0, -88.0, 100.0, 5.0)
            val middle = 2000 + gap / 2
            s.location(middle, 40.0001, -88.0, 100.0, 5.0)
            val end = 2000 + gap
            val meters = 3.0 + gap * .003
            s.metricsAt(end, meters, 3.0)
            s.location(end, 40.0002, -88.0, 100.0, 5.0)
            s.flushLocations()
            assertEquals("Gap $gap", if (gap == 15000L) 3 else 2, s.points.length())
            assertEquals(if (gap == 15000L) 0 else 1, s.droppedRouteSamples)
            assertEquals(meters, s.distance, 0.0)
            assertEquals(end, s.points.getJSONObject(s.points.length() - 1).getLong("timestamp"))
            if (gap == 15000L)
                assertEquals(25.5, s.points.getJSONObject(1).getDouble("distance"), 0.0)
        }
    }

    @Test
    fun pauseLapAndEnvelopePreserveUnits() {
        val s = RunSession(1000, "Test watch")
        s.metrics(100.0, 3.0)
        s.location(2000, 34.0, -86.0, 100.0, 5.0)
        s.pause(11000)
        s.metrics(100.0, 0.0)
        s.location(12000, 34.0, -86.0, 100.0, 5.0)
        assertEquals(1, s.points.length())
        s.resume(21000)
        s.metrics(150.0, 2.0)
        s.hr(22000, 145.0)
        s.location(22000, 34.001, -86.0, 101.0, 5.0)
        s.finish(31000)
        val e = s.envelope(31000, 0.8, 0.79)
        val a = e.getJSONObject("workout")
        val sum = a.getJSONObject("summary")
        assertEquals(20000L, sum.getLong("movingTime"))
        assertEquals(30000L, sum.getLong("totalTime"))
        assertEquals(7.5, sum.getDouble("averageSpeed"), 0.001)
        assertEquals(1, a.getJSONArray("laps").length())
        assertFalse(e.getBoolean("syncStrava"))
        assertEquals("end", a.getJSONArray("waypoints").getJSONObject(1).getString("event"))
        assertEquals(145, a.getJSONArray("hkHeartRate").getJSONArray(0).getInt(1))
        assertEquals(10000L, s.moving(16000))
    }

    @Test
    fun repeatedActionsAndInvalidSamplesDoNotCorruptSession() {
        val s = RunSession(1000, "Test")
        s.pause(2000)
        s.pause(2500)
        s.resume(3000)
        s.resume(3500)
        s.location(4000, Double.NaN, 0.0, 0.0, 1.0)
        s.hr(4000, Double.NaN)
        s.finish(5000)
        s.finish(6000)
        assertEquals(2, s.events.length())
        assertEquals(3000L, s.moving(7000))
        assertEquals(0, s.points.length())
        assertEquals(1, s.laps.length())
    }

    @Test
    fun repeatedStepsAdvanceAndKeepPlanIdentity() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Intervals","workoutId":"planned-day-id","plannedWorkoutMetadata":{"day":{"id":"planned-day-id"}},"steps":[{"id":"reps","repeat":2,"steps":[{"id":"run","title":"Run","seconds":10,"minSpeed":2.5,"maxSpeed":3.0}]}]}"""
                )
            )
        assertNotEquals(plan.steps[0].id, plan.steps[1].id)
        val s = RunSession(1000, "Test", 360, plan)
        assertFalse(s.advanceStep(10000))
        assertTrue(s.advanceStep(11000))
        s.pause(12000)
        assertFalse(s.advanceStep(30000))
        s.resume(31000)
        assertFalse(s.advanceStep(35000))
        assertTrue(s.advanceStep(40000))
        s.finish(41000)
        val e = s.envelope(41000, 1.0, 0.9)
        assertEquals("planned-day-id", e.getString("workoutId"))
        assertEquals(
            "planned-day-id",
            e.getJSONObject("workout")
                .getJSONObject("plannedWorkoutMetadata")
                .getJSONObject("day")
                .getString("id"),
        )
    }
}
