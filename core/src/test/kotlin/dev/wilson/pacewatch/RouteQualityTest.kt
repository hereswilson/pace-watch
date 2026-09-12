package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.RunSession
import org.junit.Assert.*
import org.junit.Test

class RouteQualityTest {
    @Test
    fun legacyUnavailableAltitudeDoesNotBecomeAnEnormousMeasuredHeight() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 40.0, -88.0, Double.MAX_VALUE, 5.0, 1.0)
        assertEquals(1, s.points.length())
        assertFalse(s.points.getJSONObject(0).has("elevation"))
        assertFalse(s.minElevation.isFinite())
        assertFalse(s.maxElevation.isFinite())
        s.location(3000, 40.00001, -88.0, 100.0, 5.0, 1.0)
        assertEquals(100.0, s.minElevation, 0.0)
        assertEquals(100.0, s.maxElevation, 0.0)
        assertEquals(0.0, s.climb, 0.0)
    }

    @Test
    fun missingAltitudeKeepsCoordinatesWithoutInventingHeightOrBridgingAscent() {
        val s = RunSession(1000, "synthetic")
        s.metrics(12.0, 3.0)
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.location(3000, 40.00001, -88.0, Double.NaN, 5.0, 1.0)
        assertEquals(2, s.points.length())
        assertFalse(s.points.getJSONObject(1).has("elevation"))
        assertTrue(s.points.getJSONObject(1).isNull("elevation"))
        s.location(4000, 40.00002, -88.0, 104.0, 5.0, 1.0)
        assertEquals(0.0, s.climb, 0.0)
        s.location(5000, 40.00003, -88.0, 108.0, 5.0, 1.0)
        assertEquals(4.0, s.climb, 0.0)
        assertEquals(100.0, s.minElevation, 0.0)
        assertEquals(108.0, s.maxElevation, 0.0)
        assertEquals(12.0, s.distance, 0.0)
        assertEquals(3.0, s.speed, 0.0)
    }

    @Test
    fun elevationDoesNotBridgePauseButResumesAccumulatingActiveAscent() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.location(3000, 40.00001, -88.0, 104.0, 5.0, 1.0)
        s.pause(3000)
        s.resume(5000)
        s.location(6000, 40.00002, -88.0, 150.0, 5.0, 1.0)
        assertEquals(4.0, s.climb, 0.0)
        s.location(7000, 40.00003, -88.0, 154.0, 5.0, 1.0)
        assertEquals(8.0, s.climb, 0.0)
        assertEquals(4, s.points.length())
    }

    @Test
    fun elevationDoesNotBridgeMissingFixesAndKeepsNativeTotalsAuthoritative() {
        val s = RunSession(1000, "synthetic")
        s.metrics(90.0, 3.0)
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.location(17000, 40.00001, -88.0, 104.0, 5.0, 1.0)
        assertEquals(4.0, s.climb, 0.0)
        s.location(33000, 40.00002, -88.0, 150.0, 5.0, 1.0)
        assertEquals(4.0, s.climb, 0.0)
        s.location(34000, 40.00003, -88.0, 154.0, 5.0, 1.0)
        assertEquals(8.0, s.climb, 0.0)
        assertEquals(90.0, s.distance, 0.0)
        assertEquals(3.0, s.speed, 0.0)
        s.biometrics.totals(null, null, 12.0)
        s.location(51000, 40.00004, -88.0, 200.0, 5.0, 1.0)
        assertEquals(12.0, s.climb, 0.0)
    }

    @Test
    fun jumpIsRejectedWithoutChangingNativeMetricsAndNextFixRecovers() {
        val s = RunSession(1000, "synthetic")
        s.metrics(3.0, 3.0)
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.metrics(6.0, 3.0)
        s.location(3000, 41.0, -88.0, 9999.0, 5.0, 1.0)
        assertEquals(1, s.points.length())
        assertEquals(6.0, s.distance, 0.0)
        assertEquals(0.0, s.climb, 0.0)
        assertEquals(3.0, s.speed, 0.0)
        s.metrics(9.0, 3.0)
        s.location(4000, 40.000054, -88.0, 100.0, 5.0, 1.0)
        assertEquals(2, s.points.length())
        assertEquals(9.0, s.points.getJSONObject(1).getDouble("distance"), 0.0)
    }

    @Test
    fun uncertaintyAllowsOrdinaryJitterButNotHundredsOfMetersPerSecond() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 40.0, -88.0, 100.0, 20.0, 1.0)
        s.location(3000, 40.0004, -88.0, 100.0, 20.0, 1.0)
        assertEquals(2, s.points.length())
        s.location(4000, 40.004, -88.0, 100.0, 20.0, 1.0)
        assertEquals(2, s.points.length())
    }

    @Test
    fun longGapReacquiresInsteadOfPermanentlyRejectingNewLocation() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.location(18000, 41.0, -88.0, 100.0, 5.0, 1.0)
        assertEquals(2, s.points.length())
    }

    @Test
    fun antimeridianCrossingUsesShortGeodesicDistance() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 0.0, 179.99999, 100.0, 5.0, 1.0)
        s.location(3000, 0.0, -179.99999, 100.0, 5.0, 1.0)
        assertEquals(2, s.points.length())
    }

    @Test
    fun pauseBreaksTheGeographicComparison() {
        val s = RunSession(1000, "synthetic")
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.pause(2000)
        s.resume(3000)
        s.location(4000, 41.0, -88.0, 100.0, 5.0, 1.0)
        assertEquals(2, s.points.length())
    }

    @Test
    fun unknownAndInvalidAccuracyNeverBecomeInventedRouteValues() {
        val s = RunSession(1000, "synthetic")
        s.metrics(12.0, 3.0)
        listOf(null, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 51.0).forEachIndexed { i, accuracy
            ->
            s.location(2000L + i * 1000, 40.0, -88.0, 100.0, accuracy, 1.0)
        }
        assertEquals(0, s.points.length())
        assertEquals(12.0, s.distance, 0.0)
        s.location(8000, 40.0, -88.0, 100.0, 50.0, 1.0)
        assertEquals(50.0, s.points.getJSONObject(0).getDouble("accuracy"), 0.0)
    }
}
