package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SplitReviewTest {
    @Test
    fun reviewUsesRecordedTargetsAndKeepsAutomaticLapsSeparate() {
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Fast","meters":1000,"minSpeed":3.0,"maxSpeed":4.0},{"title":"Recover","meters":1000}]}"""
                )
            )
        val run = RunSession(1000, "test", plan = plan, timestamped = true, autoLapMeters = 1000.0)
        run.metricsAt(301000, 1000.0, 3.33)
        run.advanceStep(301000)
        run.metricsAt(501000, 1500.0, 2.5)
        run.finish(501000)
        val report = run.metricsReport(501000)
        val review = splitReview(run.envelope(501000, 1.0, .9).getJSONObject("workout"), report)
        assertEquals("Fast", review.splits[0].title)
        assertEquals(3.0, review.splits[0].slow!!, 0.0)
        assertEquals(4.0, review.splits[0].fast!!, 0.0)
        assertNull(review.splits[1].slow)
        assertEquals(2, review.automatic.size)
        assertEquals(500.0, review.automatic[1].distance, 0.0)
        assertTrue(review.notice.isBlank())
    }

    @Test
    fun invalidAutomaticReportDoesNotHideValidManualSplits() {
        val run = RunSession(1000, "old")
        run.metrics(100.0, 2.0)
        run.finish(51000)
        val review =
            splitReview(
                run.envelope(51000, 1.0, .9).getJSONObject("workout"),
                JSONObject().put("automaticLaps", JSONObject().put("version", 999)),
            )
        assertEquals(1, review.splits.size)
        assertTrue(review.automatic.isEmpty())
        assertTrue(review.notice.contains("Automatic splits unavailable"))
    }

    @Test
    fun unsealedLegacyRecordingCannotBePresentedAsFinishedReview() {
        val run = RunSession(1000, "unfinished")
        try {
            splitReview(run.envelope(2000, 1.0, .9).getJSONObject("workout"), JSONObject())
            fail("Unsealed recording accepted")
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun olderRunsDoNotBorrowTargetsAndInvalidSplitsFail() {
        val run = RunSession(1000, "old")
        run.metrics(100.0, 2.0)
        run.finish(51000)
        val header = run.envelope(51000, 1.0, .9).getJSONObject("workout")
        val review = splitReview(header, JSONObject())
        assertNull(review.splits.single().slow)
        assertTrue(review.notice.contains("Targets"))
        header.getJSONArray("laps").getJSONObject(0).put("movingTime", -1)
        try {
            splitReview(header, JSONObject())
            fail("Invalid split accepted")
        } catch (_: IllegalArgumentException) {}
    }
}
