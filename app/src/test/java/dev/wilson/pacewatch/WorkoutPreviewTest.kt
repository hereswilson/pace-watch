package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.RecordingFiles
import java.nio.file.Files
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class WorkoutPreviewTest {
    private fun catalog(seconds: Int = 60) =
        JSONObject(
            """{"version":1,"workouts":[{"id":"run","available":true,"runTitle":"Intervals","plan":{"version":1,"workoutId":"run","title":"Intervals","steps":[{"title":"Warm up","meters":1000},{"id":"reps","repeat":2,"steps":[{"title":"Fast","meters":400,"minSpeed":3,"maxSpeed":4},{"title":"Recover","seconds":$seconds}]}]}}]}"""
        )

    @Test
    fun previewExpandsRepeatsAndDoesNotInventMixedTotals() {
        val dir = Files.createTempDirectory("preview").toFile()
        try {
            val files = RecordingFiles(dir)
            files.replaceTrainingPlan(catalog())
            val p = files.previewPlan("run")
            assertEquals(
                listOf("Warm up", "Fast", "Recover", "Fast", "Recover"),
                p.stages.map { it.title },
            )
            assertEquals(1800.0, p.knownMeters, 0.0)
            assertEquals(120.0, p.knownSeconds, 0.0)
            assertNull(p.totalMeters)
            assertNull(p.totalSeconds)
            assertNull(files.selectedPlan())
            assertEquals(3.0, p.stages[1].slow!!, 0.0)
            assertEquals(4.0, p.stages[1].fast!!, 0.0)
            files.selectPreview(p)
            assertEquals("run", files.selectedPlan()!!.workoutId)
            files.replaceTrainingPlan(catalog(90))
            assertEquals(120.0, files.previewPlan(null).knownSeconds, 0.0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stalePreviewCannotSilentlyChooseChangedWorkout() {
        val dir = Files.createTempDirectory("preview").toFile()
        try {
            val files = RecordingFiles(dir)
            files.replaceTrainingPlan(catalog())
            val old = files.previewPlan("run")
            files.replaceTrainingPlan(catalog(90))
            try {
                files.selectPreview(old)
                fail("Changed workout must require review")
            } catch (_: IllegalStateException) {}
            assertNull(files.selectedPlan())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pureDistanceAndTimePlansOnlyExposeKnownTotal() {
        val distance =
            dev.wilson.pacewatch.contracts.WorkoutPreview(
                "a",
                "Distance",
                listOf(dev.wilson.pacewatch.contracts.PreviewStage("Run", 1000.0, 0.0, null, null)),
            )
        assertEquals(1000.0, distance.totalMeters!!, 0.0)
        assertNull(distance.totalSeconds)
        val timed =
            distance.copy(
                stages =
                    listOf(
                        dev.wilson.pacewatch.contracts.PreviewStage("Run", 0.0, 90.0, null, null)
                    )
            )
        assertNull(timed.totalMeters)
        assertEquals(90.0, timed.totalSeconds!!, 0.0)
    }

    @Test
    fun unavailablePreviewExplainsMissingDetails() {
        val dir = Files.createTempDirectory("preview").toFile()
        try {
            val files = RecordingFiles(dir)
            files.replaceTrainingPlan(
                JSONObject(
                    """{"version":1,"workouts":[{"id":"locked","available":false,"runTitle":"Long run","reason":"Locked in Runna"}]}"""
                )
            )
            val p = files.previewPlan("locked")
            assertEquals("Locked in Runna", p.reason)
            assertTrue(p.stages.isEmpty())
            assertNull(p.totalMeters)
            try {
                files.selectPreview(p)
                fail("Unavailable workout cannot be selected")
            } catch (_: IllegalStateException) {}
            files.replaceTrainingPlan(
                JSONObject(
                    """{"version":1,"workouts":[{"id":"empty","available":false,"runTitle":"Unknown","reason":""}]}"""
                )
            )
            assertTrue(files.previewPlan("empty").reason.isNotBlank())
        } finally {
            dir.deleteRecursively()
        }
    }
}
