package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class AuditRegressionTest {
    private fun plan(vararg lengths: Double) =
        WorkoutPlan(
            JSONObject()
                .put("version", 1)
                .put("title", "Test")
                .put(
                    "steps",
                    JSONArray().apply {
                        lengths.forEach { put(JSONObject().put("title", "Step").put("meters", it)) }
                    },
                )
        )

    @Test
    fun batchAndIndividualDeliveryHaveSameHistoricalMetrics() {
        fun run(batch: Boolean): RunSession {
            val s = RunSession(1000, "Test")
            for (i in 1..3) {
                s.metricsAt(1000L + i * 1000, i * 10.0, i.toDouble())
                if (!batch) s.location(1000L + i * 1000, 41.0, -87.0, 100.0, 5.0)
            }
            if (batch) for (i in 1..3) s.location(1000L + i * 1000, 41.0, -87.0, 100.0, 5.0)
            return s
        }
        val a = run(false)
        val b = run(true)
        for (i in 0..2) {
            assertEquals(
                a.points.getJSONObject(i).getDouble("distance"),
                b.points.getJSONObject(i).getDouble("distance"),
                0.0,
            )
            assertEquals((i + 1).toDouble(), b.points.getJSONObject(i).getDouble("speed"), 0.0)
        }
    }

    @Test
    fun automaticOvershootCarriesAcrossMultipleSections() {
        val s = RunSession(1000, "Test", 360, plan(100.0, 100.0, 100.0))
        s.metricsAt(27000, 260.0, 10.0)
        assertTrue(s.advanceStep(27000))
        assertEquals(2, s.stepIndex)
        assertEquals(60.0, s.sectionDistance(), .001)
        assertEquals(40.0, s.remainingStepMeters()!!, .001)
        assertEquals(100.0, s.laps.getJSONObject(0).getDouble("distance"), .001)
    }

    @Test
    fun manualSkipStartsNextSectionAtActualPosition() {
        val s = RunSession(1000, "Test", 360, plan(100.0, 100.0))
        s.metricsAt(4000, 30.0, 10.0)
        s.advanceStep(4000, true)
        assertEquals(0.0, s.sectionDistance(), 0.0)
    }

    @Test
    fun timedOvershootExcludesPause() {
        val p =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Time","steps":[{"title":"A","seconds":10},{"title":"B","seconds":10}]}"""
                )
            )
        val s = RunSession(1000, "Test", 360, p)
        s.pause(6000)
        s.resume(16000)
        s.metricsAt(26000, 150.0, 10.0)
        s.advanceStep(26000)
        assertEquals(5.0, s.remainingStepSeconds(26000)!!, .001)
        assertEquals(10000L, s.laps.getJSONObject(0).getLong("movingTime"))
    }

    @Test
    fun interpolationUsesMovingTimeAndMissingFutureDataIsUnknown() {
        val s = RunSession(1000, "Test")
        s.metricsAt(6000, 50.0, 10.0)
        s.pause(6000)
        s.resume(16000)
        s.metricsAt(21000, 100.0, 10.0)
        s.location(18500, 41.0, -87.0, 100.0, 5.0)
        assertEquals(75.0, s.points.getJSONObject(0).getDouble("distance"), .001)
        s.location(23000, 41.0, -87.0, 100.0, 5.0)
        assertEquals(1, s.points.length())
        s.metricsAt(26000, 150.0, 10.0)
        s.flushLocations()
        assertEquals(120.0, s.points.getJSONObject(1).getDouble("distance"), .001)
    }

    @Test
    fun locationsCanArriveBeforeDistanceWithoutZeroOrNullPayloadFields() {
        val s = RunSession(1000, "Test", timestamped = true)
        s.location(2000, 41.0, -87.0, 100.0, 5.0)
        assertEquals(0, s.points.length())
        s.metricsAt(2000, 10.0, 10.0)
        s.flushLocations()
        assertEquals(10.0, s.points.getJSONObject(0).getDouble("distance"), 0.0)
        assertEquals(10.0, s.points.getJSONObject(0).getDouble("speed"), 0.0)
    }

    @Test
    fun cumulativeCorrectionAtSameTimestampCanReplaceIntervalEstimate() {
        val s = RunSession(1000, "Test")
        s.metricsAt(2000, 9.0, null)
        s.metricsAt(2000, 10.0, 10.0)
        s.location(2000, 41.0, -87.0, 100.0, 5.0)
        assertEquals(10.0, s.points.getJSONObject(0).getDouble("distance"), 0.0)
    }

    @Test
    fun timedCueDoesNotWaitForGps() {
        val p =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Time","steps":[{"title":"A","seconds":10},{"title":"B","seconds":10}]}"""
                )
            )
        val s = RunSession(1000, "Test", 360, p, timestamped = true)
        assertTrue(s.advanceStep(11000))
        assertEquals(1, s.stepIndex)
    }

    @Test
    fun unresolvedGpsTailExpiresInsteadOfGrowingForWholeRun() {
        val s = RunSession(1000, "Test", timestamped = true)
        for (i in 1..300) {
            s.location(1000L + i * 1000, 41.0, -87.0, 100.0, 5.0)
            s.advanceStep(1000L + i * 1000)
        }
        assertTrue(s.droppedRouteSamples > 0)
        s.finish(302000)
        assertEquals(300, s.droppedRouteSamples)
        assertEquals(0, s.points.length())
    }

    @Test
    fun mixedDistanceAndTimeSectionsCarryTheSameOvershoot() {
        val p =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Mixed","steps":[{"title":"A","meters":100},{"title":"B","seconds":10},{"title":"C","meters":100}]}"""
                )
            )
        val s = RunSession(1000, "Test", 360, p)
        s.metricsAt(27000, 260.0, 10.0)
        s.advanceStep(27000)
        assertEquals(2, s.stepIndex)
        assertEquals(60.0, s.sectionDistance(), .001)
        assertEquals(100.0, s.laps.getJSONObject(1).getDouble("distance"), .001)
    }

    @Test
    fun metricLookupMemoryDoesNotGrowWithRunDuration() {
        val s = RunSession(1000, "Test", timestamped = true, retainHistory = false)
        for (i in 1..10800) {
            val at = 1000L + i * 1000
            s.metricsAt(at, i * 3.0, 3.0)
            s.advanceStep(at)
        }
        for (name in listOf("distances", "speeds")) {
            val field = RunSession::class.java.getDeclaredField(name).apply { isAccessible = true }
            assertTrue((field.get(s) as Map<*, *>).size <= 122)
        }
    }
}
