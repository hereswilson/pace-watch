package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class DistanceLapsTest {
    @Test
    fun oneThousandMileBoundariesDoNotLoseFloatingPointCrossings() {
        val laps = DistanceLaps(1000, 1609.344)
        for (i in 1..1000) {
            laps.sample(1000 + i * 600000L, i * 1609.344) { it - 1000 }
            assertEquals(i, laps.completed.size)
        }
    }

    @Test
    fun recordingPersistsAutomaticSplitsSeparatelyFromRunnaSections() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Run","meters":5000}]}"""
                )
            )
        val run = RunSession(1000, "test", plan = plan, timestamped = true, autoLapMeters = 1000.0)
        run.metricsAt(751000, 2500.0, 3.0)
        run.advanceStep(751000)
        assertEquals(0, run.laps.length())
        val checkpoint = RecordingJournal(run).capture(751000, 1.0, .9)
        val saved = org.json.JSONObject(checkpoint.run.biometrics).getJSONObject("automaticLaps")
        assertEquals(2, saved.getJSONArray("completed").length())
        assertEquals(500.0, saved.getJSONObject("partial").getDouble("distance"), 0.0)
        run.finish(751000)
        assertEquals(
            1,
            run.envelope(751000, 1.0, .9).getJSONObject("workout").getJSONArray("laps").length(),
        )
        assertEquals(2, run.automaticLaps!!.completed.size)
    }

    @Test
    fun batchedCrossingsAreExactOnceAndFinalRemainderIsSeparate() {
        val laps = DistanceLaps(1000, 1000.0)
        laps.sample(751000, 2500.0) { it - 1000 }
        assertEquals(listOf(1000.0, 1000.0), laps.completed.map { it.distance })
        assertEquals(listOf(301000L, 601000L), laps.completed.map { it.end })
        laps.sample(751000, 2500.0) { it - 1000 }
        assertEquals(2, laps.completed.size)
        val remaining = laps.remainder(751000) { it - 1000 }!!
        assertEquals(500.0, remaining.distance, 0.0)
        assertEquals(150000L, remaining.moving)
    }

    @Test
    fun pauseTimeDoesNotLowerSplitPaceOrMoveBoundariesIntoThePause() {
        val run = RunSession(1000, "test")
        run.pause(101000)
        run.resume(201000)
        val laps = DistanceLaps(run.start, 1000.0)
        laps.sample(401000, 1500.0, run::moving)
        val first = laps.completed.single()
        assertEquals(301000L, first.end)
        assertEquals(200000L, first.moving)
        assertEquals(5.0, first.distance / (first.moving / 1000.0), 0.0)
    }

    @Test
    fun staleRegressiveAndInvalidReadingsCannotDuplicateSplits() {
        val laps = DistanceLaps(1000, 1000.0)
        laps.sample(301000, 1000.0) { it - 1000 }
        laps.sample(201000, 2000.0) { it - 1000 }
        laps.sample(401000, 900.0) { it - 1000 }
        laps.sample(401000, Double.NaN) { it - 1000 }
        laps.sample(401000, Double.POSITIVE_INFINITY) { it - 1000 }
        assertEquals(1, laps.completed.size)
        laps.sample(601000, 2000.0) { it - 1000 }
        assertEquals(2, laps.completed.size)
        assertNull(laps.remainder(601000) { it - 1000 })
    }

    @Test
    fun mileBoundariesRetainPrecisionAndDoNotAdvanceWorkoutSections() {
        val plan =
            WorkoutPlan(
                org.json.JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Run","meters":5000}]}"""
                )
            )
        val run = RunSession(1000, "test", plan = plan)
        val laps = DistanceLaps(run.start, 1609.344)
        run.metrics(3218.688, 3.0)
        laps.sample(1001000, run.distance, run::moving)
        assertEquals(2, laps.completed.size)
        assertEquals(1609.344, laps.completed[1].distance, 0.000001)
        assertEquals(0, run.stepIndex)
        assertEquals(0, run.laps.length())
    }

    @Test
    fun impossibleBatchIsRejectedWithoutAllocatingOrPartiallyAdvancing() {
        val laps = DistanceLaps(1000, 1000.0)
        try {
            laps.sample(2000, 1e12) { it - 1000 }
            fail("Oversized batch")
        } catch (_: IllegalArgumentException) {}
        assertTrue(laps.completed.isEmpty())
        laps.sample(301000, 1000.0) { it - 1000 }
        assertEquals(1, laps.completed.size)
    }
}
