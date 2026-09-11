package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AutomaticTcxLapsTest {
    private fun run() = RunSession(1000, "test", timestamped = true, autoLapMeters = 1000.0)

    private fun laps(s: RunSession) =
        automaticTcxLaps(
            s.envelope(s.endTime!!, 1.0, .9).getJSONObject("workout").getJSONObject("summary"),
            s.metricsReport(s.endTime!!).getJSONObject("automaticLaps"),
        )!!

    @Test
    fun partialAndPausedTailPreserveDistanceMovingAndElapsed() {
        val s = run()
        s.metricsAt(751000, 2500.0, 3.0)
        s.pause(751000)
        s.finish(761000)
        val rows = laps(s)
        assertEquals(3, rows.length())
        assertEquals(500.0, rows.getJSONObject(2).getDouble("distance"), 0.0)
        assertEquals(160000L, rows.getJSONObject(2).getLong("totalTime"))
        assertEquals(150000L, rows.getJSONObject(2).getLong("movingTime"))
        assertEquals("Distance", rows.getJSONObject(0).getString("trigger"))
        assertEquals("Manual", rows.getJSONObject(2).getString("trigger"))
    }

    @Test
    fun exactBoundaryThenPauseGetsExplicitZeroDistanceTail() {
        val s = run()
        s.metricsAt(301000, 1000.0, 3.0)
        s.pause(301000)
        s.finish(311000)
        val rows = laps(s)
        assertEquals(2, rows.length())
        assertEquals(0.0, rows.getJSONObject(1).getDouble("distance"), 0.0)
        assertEquals(0L, rows.getJSONObject(1).getLong("movingTime"))
        assertEquals(10000L, rows.getJSONObject(1).getLong("totalTime"))
    }

    @Test
    fun corruptOrIncompleteAutomaticReportsCannotProducePlausibleSplits() {
        val s = run()
        s.metricsAt(751000, 2500.0, 3.0)
        s.finish(751000)
        val summary = s.envelope(751000, 1.0, .9).getJSONObject("workout").getJSONObject("summary")
        val report = s.metricsReport(751000).getJSONObject("automaticLaps")
        report.getJSONArray("completed").getJSONObject(0).put("distance", 999)
        try {
            automaticTcxLaps(summary, report)
            fail("Corrupt distance")
        } catch (_: IllegalArgumentException) {}
        val missing =
            s.metricsReport(751000).getJSONObject("automaticLaps").put("partial", JSONObject.NULL)
        try {
            automaticTcxLaps(summary, missing)
            fail("Missing remainder")
        } catch (_: IllegalArgumentException) {}
    }
}
