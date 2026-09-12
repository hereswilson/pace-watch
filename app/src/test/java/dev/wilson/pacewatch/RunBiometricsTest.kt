package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.envelope
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class RunBiometricsTest {
    @Test
    fun elevationTotalsRejectInvalidRegressionsAndDistinguishZeroFromMissing() {
        val b = RunBiometrics()
        assertTrue(b.summary(1000, { it }).isNull("nativeElevationGainMeters"))
        for (invalid in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) b.totals(
            null,
            null,
            invalid,
        )
        assertNull(b.nativeElevationGainMeters)
        b.totals(null, null, 0.0)
        b.totals(null, null, 12.0)
        for (value in listOf(null, 12.0, 9.0, -1.0, Double.NaN)) b.totals(null, null, value)
        assertEquals(12.0, b.summary(2000, { it }).getDouble("nativeElevationGainMeters"), 0.0)
    }

    @Test
    fun nativeZeroAndLaterGainReplaceGpsEstimateInRunnaSummary() {
        val s = RunSession(1000, "Synthetic elevation")
        s.location(1000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.location(2000, 40.00001, -88.0, 104.0, 5.0, 1.0)
        assertEquals(4.0, s.climb, 0.0)
        s.biometrics.totals(null, null, 0.0)
        assertEquals(0.0, s.climb, 0.0)
        s.biometrics.totals(null, null, 12.0)
        s.location(3000, 40.00002, -88.0, 500.0, 5.0, 1.0)
        assertEquals(12.0, s.climb, 0.0)
        assertEquals(
            12.0,
            s.envelope(3000, 1.0, .9)
                .getJSONObject("workout")
                .getJSONObject("summary")
                .getDouble("totalElevationGain"),
            0.0,
        )
    }

    @Test
    fun averagesAndZonesExcludePausesAndStaleGaps() {
        val b = RunBiometrics(setOf("heart", "cadence"), listOf(120, 140, 160, 180))
        val s = RunSession(1000, "Test", biometrics = b)
        s.hr(1000, 130.0)
        s.pause(6000)
        s.hr(8000, 200.0)
        s.resume(16000)
        s.hr(16000, 150.0)
        b.sample(b.cadence, 1000, 160.0)
        b.sample(b.cadence, 16000, 180.0)
        val result = b.summary(51000, s::moving)
        assertEquals(20000L, result.getLong("heartCoverageMs"))
        assertEquals(145.0, result.getDouble("heartAverage"), .001)
        assertEquals(150.0, result.getDouble("heartMax"), .001)
        assertEquals(175.0, result.getDouble("cadenceAverage"), .001)
        assertEquals(5000L, result.getJSONArray("zoneTimeMs").getLong(1))
        assertEquals(15000L, result.getJSONArray("zoneTimeMs").getLong(2))
        assertNull(b.fresh(b.cadence, 51000))
        assertEquals(3, b.zone(140.0))
    }

    @Test
    fun rejectsInvalidSamplesAndRegressingTotals() {
        val b = RunBiometrics()
        b.sample(b.cadence, 1000, Double.NaN)
        b.sample(b.cadence, 1000, 301.0)
        b.sample(b.cadence, 1000, 172.0)
        b.sample(b.cadence, 999, 190.0)
        b.totals(100, 20.0)
        b.totals(90, Double.NaN)
        b.totals(-1, 10.0)
        assertEquals(1, b.cadence.size)
        assertEquals(100L, b.steps)
        assertEquals(20.0, b.calories!!, .001)
        assertNull(b.zone(148.0))
        assertTrue(b.summary(2000, { it }).isNull("heartAverage"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnorderedZones() {
        RunBiometrics(zones = listOf(120, 160, 140, 180))
    }

    @Test
    fun localMetricsDoNotChangeRunnaContract() {
        val s = RunSession(1000, "Test")
        s.biometrics.sample(s.biometrics.cadence, 2000, 172.0)
        val envelope = s.envelope(3000, 1.0, .9)
        assertFalse(envelope.has("biometrics"))
        assertFalse(envelope.getJSONObject("workout").has("cadence"))
    }
}
