package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.recordingSnapshot
import dev.wilson.pacewatch.domain.RunSession
import dev.wilson.pacewatch.presentation.RunText
import org.junit.Assert.*
import org.junit.Test

class StorageStatusTest {
    @Test
    fun sensorAndCommandStatusesCannotHideUncommittedDataWarning() {
        val run = RunSession(1000, "SYNTHETIC")
        for (status in listOf("Recording", "Paused", "Action failed; recording retained")) {
            val snapshot = recordingSnapshot(run, 2000, status = status, storageFailed = true)
            assertTrue(snapshot.status.startsWith(status))
            assertTrue(snapshot.status.contains("recent data is not saved"))
            assertTrue(snapshot.storageFailed)
            assertEquals("Storage error: not saved", RunText.cue(snapshot))
        }
        assertEquals(
            "Recording",
            recordingSnapshot(run, 2000, status = "Recording", storageFailed = false).status,
        )
        assertEquals(
            "Saved on watch",
            recordingSnapshot(null, 2000, status = "Saved on watch", storageFailed = true).status,
        )
    }
}
