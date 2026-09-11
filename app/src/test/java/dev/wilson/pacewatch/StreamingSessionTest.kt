package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.envelope
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class StreamingSessionTest {
    @Test
    fun committedSamplesLeaveMemoryWhileTotalsAndCoordinatesRemain() {
        val b =
            RunBiometrics(
                setOf("heart", "cadence"),
                listOf(120, 140, 160, 180),
                retainHistory = false,
            )
        val s = RunSession(1000, "Test", biometrics = b, retainHistory = false)
        for (i in 0..1000) {
            val at = 1000L + i * 1000
            s.metrics(i * 3.0, 3.0)
            s.hr(at, 148.0)
            b.sample(b.cadence, at, 172.0)
            s.location(at, 40.0 + i * .00001, -88.0, 200.0, 5.0)
            b.summary(at, s::moving, s.events.length() * 2)
            if (i % 5 == 0) {
                s.acknowledgeSamples(s.totalPointCount, s.totalHeartCount)
                b.acknowledgeCadence(b.totalCadenceCount)
            }
        }
        assertTrue(s.points.length() <= 5)
        assertTrue(s.hearts.length() <= 5)
        assertTrue(b.heart.size <= 1)
        assertTrue(b.cadence.size <= 1)
        assertEquals(1001, s.totalPointCount)
        assertEquals(3000.0, s.distance, 0.0)
        val header = s.envelope(1001000, 1.0, .9, includeSamples = false).getJSONObject("workout")
        assertEquals(
            40.0,
            header.getJSONObject("summary").getJSONObject("startCoordinate").getDouble("latitude"),
            0.0,
        )
        assertEquals(
            40.01,
            header.getJSONObject("summary").getJSONObject("endCoordinate").getDouble("latitude"),
            .0000001,
        )
    }

    @Test
    fun compactBiometricsMatchRetainedReferenceAcrossPauseResumeAndGaps() {
        val full =
            RunSession(1000, "Test", biometrics = RunBiometrics(zones = listOf(120, 140, 160, 180)))
        val compact =
            RunSession(
                1000,
                "Test",
                biometrics =
                    RunBiometrics(zones = listOf(120, 140, 160, 180), retainHistory = false),
                retainHistory = false,
            )
        for (i in 1..400) {
            val at = i * 1000L
            for (s in listOf(full, compact)) {
                if (i == 90) s.pause(at)
                if (i == 110) s.resume(at)
                if (i !in 200..225) {
                    s.hr(at, 130.0 + i % 60)
                    s.biometrics.sample(s.biometrics.cadence, at, 160.0 + i % 20)
                }
            }
            val expected = full.biometrics.summary(at, full::moving).toString()
            val actual =
                compact.biometrics
                    .summary(at, compact::moving, compact.events.length() * 2)
                    .toString()
            assertEquals("t=$at", expected, actual)
        }
    }
}
