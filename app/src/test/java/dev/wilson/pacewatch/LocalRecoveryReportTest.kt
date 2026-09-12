package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.RunSession
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LocalRecoveryReportTest {
    @Test
    fun unconfirmedStopSurvivesLocalMetricsAndSavedSummaryMapping() {
        val run = RunSession(1000, "SYNTHETIC")
        assertFalse(bioReport(run.metricsReport(2000)).sensorStopUnconfirmed)
        run.sensorStopUnconfirmed = true
        run.pause(3000)
        run.finish(3000)
        val serialized = run.metricsReport(3000).toString()
        assertTrue(bioReport(JSONObject(serialized)).sensorStopUnconfirmed)
        assertFalse(bioReport(JSONObject()).sensorStopUnconfirmed)
    }

    @Test
    fun commandRecoveryIsOnlyOfferedForAnActiveRecording() {
        val run = RunSession(1000, "SYNTHETIC")
        assertEquals("pause", recordingSnapshot(run, 2000, failedCommand = "pause").failedCommand)
        assertNull(recordingSnapshot(run, 2000).failedCommand)
        assertNull(recordingSnapshot(null, 2000, failedCommand = "pause").failedCommand)
    }
}
