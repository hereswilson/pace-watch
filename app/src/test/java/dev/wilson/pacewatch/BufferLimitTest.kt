package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class BufferLimitTest {
    private fun session() =
        RunSession(
            1000,
            "SYNTHETIC BUFFER",
            biometrics = RunBiometrics(setOf("heart", "cadence"), retainHistory = false),
            retainHistory = false,
            timestamped = true,
        )

    @Test
    fun exactCapacityIsAcceptedButOversizedBatchSealsWithoutApplyingIt() {
        val s = session()
        val remaining = RunSession.SAMPLE_ENTRY_LIMIT - s.bufferedSampleEntries
        assertTrue(s.acceptSampleBatch(remaining.toLong(), 1000))
        assertFalse(s.acceptSampleBatch(remaining.toLong() + 1, 2000))
        assertTrue(s.bufferLimitReached)
        assertTrue(s.ended)
        assertTrue(s.paused)
        assertEquals(0.0, s.distance, 0.0)
        assertFalse(s.acceptSampleBatch(0, 3000))
        s.resume(3000)
        assertTrue(s.paused)
        assertEquals(1000L, s.moving(100000))
    }

    @Test
    fun unavailableStorageCannotGrowRetainedSamplesWithoutBound() {
        val s = session()
        var accepted = 0
        for (i in 1..100000) {
            val at = 1000L + i * 1000
            if (s.acceptSampleBatch(7, at)) {
                s.metricsAt(at, i * 3.0, 3.0)
                s.hr(at, 145.0)
                s.biometrics.sample(s.biometrics.cadence, at, 170.0)
                s.location(at, 40.0 + i * .000001, -88.0, 100.0, 5.0)
                s.advanceStep(at)
                s.biometrics.summary(at, s::moving, s.events.length() * 2)
                accepted++
            }
            assertTrue("batch=$i", s.bufferedSampleEntries <= RunSession.SAMPLE_ENTRY_LIMIT)
        }
        assertTrue(accepted in 1..2000)
        assertEquals(accepted, s.totalPointCount)
        assertEquals(accepted * 3.0, s.distance, 0.0)
        assertTrue(s.bufferLimitReached)
    }

    @Test
    fun delayedMatchingEntriesCountAndAcknowledgedHistoryReleasesCapacity() {
        val s = session()
        val initial = s.bufferedSampleEntries
        s.location(2000, 40.0, -88.0, 100.0, 5.0)
        assertEquals(initial + 1, s.bufferedSampleEntries)
        s.metricsAt(2000, 3.0, 3.0)
        s.flushLocations()
        s.hr(2000, 145.0)
        s.biometrics.sample(s.biometrics.cadence, 2000, 170.0)
        val before = s.bufferedSampleEntries
        s.acknowledgeSamples(s.totalPointCount, s.totalHeartCount)
        s.biometrics.acknowledgeCadence(s.biometrics.totalCadenceCount)
        assertEquals(before - 3, s.bufferedSampleEntries)
        assertTrue(s.acceptSampleBatch(7, 3000))
    }
}
