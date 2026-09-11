package dev.wilson.pacewatch

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.presentation.RunText
import org.junit.Assert.*
import org.junit.Test

class RunTextTest {
    @Test
    fun preservesMetricUnitsAndStalePlaceholders() {
        assertEquals("9:14", RunText.pace(2.9, Preferences()))
        assertEquals("5:44", RunText.pace(2.9, Preferences(miles = false)))
        assertEquals("--:--", RunText.pace(null, Preferences()))
        assertEquals("1:01:01", RunText.duration(3661000))
    }

    @Test
    fun currentCueDoesNotReplaceSectionAverageJudgment() {
        val s = RecordingSnapshot(averageSpeed = 2.0, currentSpeed = 2.9, slow = 2.8, fast = 3.0)
        assertTrue(RunText.outside(s))
        assertEquals("On pace", RunText.cue(s))
        assertEquals("Waiting for speed", RunText.cue(s.copy(currentSpeed = null)))
    }
}
