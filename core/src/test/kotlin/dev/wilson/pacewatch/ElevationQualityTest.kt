package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.RunSession
import org.junit.Assert.*
import org.junit.Test

class ElevationQualityTest {
    private fun fix(s: RunSession, second: Int, height: Double, error: Double? = 1.0) {
        s.location(1000L + second * 1000, 40.0 + second * .000001, -88.0, height, 5.0, error)
    }

    @Test
    fun briefConfidenceLossDoesNotLetTheNextSpikePoisonTheReference() {
        val s = RunSession(1000, "synthetic")
        fix(s, 1, 100.0)
        fix(s, 2, 101.0, null)
        fix(s, 3, 1000.0)
        assertFalse(s.points.getJSONObject(2).has("elevation"))
        assertEquals(100.0, s.maxElevation, 0.0)
        fix(s, 4, 101.0)
        assertEquals(101.0, s.points.getJSONObject(3).getDouble("elevation"), 0.0)
        assertEquals(0.0, s.climb, 0.0)
    }

    @Test
    fun invalidAltitudeNeverRemovesAnOtherwiseUsableHorizontalFix() {
        val s = RunSession(1000, "synthetic")
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE)
            .forEachIndexed { index, height -> fix(s, index + 1, height) }
        assertEquals(4, s.points.length())
        for (i in 0 until 4) assertFalse(s.points.getJSONObject(i).has("elevation"))
        assertFalse(s.minElevation.isFinite())
    }

    @Test
    fun rateAndConfidenceBoundariesAreInclusiveAndSupportBelowSeaLevel() {
        for ((height, accepted) in
            listOf(105.0 to true, 105.001 to false, 95.0 to true, 94.999 to false)) {
            val s = RunSession(1000, "synthetic")
            fix(s, 1, 100.0)
            fix(s, 2, height)
            assertEquals(accepted, s.points.getJSONObject(1).has("elevation"))
        }
        val s = RunSession(1000, "synthetic")
        fix(s, 1, -10.0, 20.0)
        assertEquals(-10.0, s.minElevation, 0.0)
        assertEquals(-10.0, s.points.getJSONObject(0).getDouble("elevation"), 0.0)
    }

    @Test
    fun verticalAccuracySurvivesPendingDistanceAlignment() {
        val s = RunSession(1000, "synthetic", timestamped = true)
        fix(s, 1, 100.0)
        assertEquals(0, s.points.length())
        s.metricsAt(2000, 3.0, 3.0)
        s.flushLocations()
        assertEquals(100.0, s.points.getJSONObject(0).getDouble("elevation"), 0.0)
        assertEquals(3.0, s.points.getJSONObject(0).getDouble("distance"), 0.0)
    }

    @Test
    fun missingOrUnusableVerticalAccuracyKeepsHorizontalFixesButNotHeights() {
        val s = RunSession(1000, "synthetic")
        s.metrics(30.0, 3.0)
        listOf(null, Double.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY, -1.0, 20.01)
            .forEachIndexed { index, error -> fix(s, index + 1, 100.0, error) }
        assertEquals(6, s.points.length())
        for (i in 0 until s.points.length()) assertFalse(s.points.getJSONObject(i).has("elevation"))
        assertFalse(s.minElevation.isFinite())
        assertEquals(30.0, s.distance, 0.0)
        assertEquals(3.0, s.speed, 0.0)
    }

    @Test
    fun flatRouteNoiseDoesNotAccumulateAscentAndSlowClimbStillRegisters() {
        val s = RunSession(1000, "synthetic")
        for (second in 1..120) fix(s, second, if (second % 2 == 0) 101.0 else 99.0)
        assertEquals(0.0, s.climb, 0.0)
        for (second in 121..140) fix(s, second, 100.0 + (second - 120))
        assertTrue("Deadband may retain a small uncounted tail", s.climb in 18.0..21.0)
    }

    @Test
    fun isolatedVerticalSpikeDoesNotPoisonExtremaRouteOrSubsequentFixes() {
        val s = RunSession(1000, "synthetic")
        fix(s, 1, 100.0)
        fix(s, 2, 1000.0)
        fix(s, 3, 101.0)
        assertEquals(3, s.points.length())
        assertFalse(s.points.getJSONObject(1).has("elevation"))
        assertEquals(101.0, s.maxElevation, 0.0)
        assertEquals(101.0, s.points.getJSONObject(2).getDouble("elevation"), 0.0)
        assertEquals(0.0, s.climb, 0.0)
    }
}
