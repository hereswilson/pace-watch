package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class BiometricsPerformanceTest {
    @Test
    fun cachedResultsMatchFullScanAcrossBatchesPausesGapsAndTimeRewind() {
        val b = RunBiometrics(setOf("heart", "cadence"), listOf(120, 140, 160, 180))
        val s = RunSession(1000, "Test", biometrics = b)
        fun verify(at: Long) {
            val expected = b.summary(at, s::moving)
            val actual = b.summary(at, s::moving, s.events.length() * 2 + if (s.ended) 1 else 0)
            assertTrue(
                "at=$at expected=$expected actual=$actual",
                expected.toString() == actual.toString(),
            )
        }
        for (i in 1..300) {
            val at = i * 1000L
            if (i == 90) s.pause(at)
            if (i == 110) s.resume(at)
            if (i !in 40..65) {
                s.hr(at, 130.0 + i % 50)
                b.sample(b.cadence, at, 160.0 + i % 25)
            }
            verify(at)
            verify(at + 100)
            verify(at + 900)
        }
        verify(50000)
        verify(300000)
        s.finish(301000)
        verify(350000)
    }

    @Test
    fun delayedSamplesTruncateTheProvisionalTail() {
        val b = RunBiometrics()
        b.sample(b.heart, 1000, 140.0)
        val before = b.summary(20000, { it }, 0)
        assertEquals(15000L, before.getLong("heartCoverageMs"))
        assertEquals(140.0, before.getDouble("heartAverage"), 0.0)
        b.sample(b.heart, 5000, 180.0)
        val corrected = b.summary(20000, { it }, 0)
        // Four seconds at 140 BPM plus fifteen at 180; the late sample replaces the tail.
        // Use hand-calculated expectations, not the full-scan branch of the same function.
        assertEquals(19000L, corrected.getLong("heartCoverageMs"))
        assertEquals(171.57894736842104, corrected.getDouble("heartAverage"), 1e-9)
        assertEquals(180.0, corrected.getDouble("heartMax"), 0.0)
        val later = b.summary(21000, { it }, 0)
        assertEquals("Expired tail must not add coverage", 19000L, later.getLong("heartCoverageMs"))
        assertEquals(171.57894736842104, later.getDouble("heartAverage"), 1e-9)
    }

    @Test
    fun repeatedSummaryVisitsOnlyTheUnfinishedTail() {
        val b = RunBiometrics()
        for (i in 1..10000) b.sample(b.heart, i * 1000L, 145.0)
        var calls = 0
        val moving: (Long) -> Long = {
            calls++
            it
        }
        b.summary(10000000, moving, 0)
        calls = 0
        b.summary(10000100, moving, 0)
        assertTrue("Historical samples rescanned: $calls moving-time calls", calls < 20)
        b.sample(b.heart, 10001000, 146.0)
        calls = 0
        b.summary(10001000, moving, 0)
        assertTrue("Append caused full rescan: $calls", calls < 30)
    }
}
