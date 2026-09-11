package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.RecordingFiles
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanReadinessTest {
    private val now = 1800000000000L

    private fun catalog(meters: Int = 1000, at: Long = now) =
        JSONObject(
            """{"version":1,"fetchedAt":$at,"workouts":[{"id":"run","available":true,"runTitle":"Tempo","plan":{"version":1,"title":"Tempo","workoutId":"run","steps":[{"title":"Run","meters":$meters}]}}]}"""
        )

    @Test
    fun freshSelectionIsOfflineReadyButChangedOrOldCatalogWarns() {
        val dir = Files.createTempDirectory("readiness").toFile()
        try {
            val f = RecordingFiles(dir)
            assertEquals("", f.readiness(now).revision)
            assertNull(f.selectedForStart(""))
            f.replaceTrainingPlan(catalog())
            f.selectPlan("run")
            val original = f.readiness(now)
            assertTrue(original.warning.isBlank())
            assertEquals(now, original.fetchedAt)
            assertEquals("Tempo", original.title)
            f.replaceTrainingPlan(catalog(2000))
            assertTrue(f.readiness(now).warning.contains("changed"))
            assertEquals(1000.0, f.selectedForStart(original.revision)!!.steps.single().meters, 0.0)
            f.replaceTrainingPlan(catalog(at = now - 2 * 86400000L))
            assertTrue(f.readiness(now).warning.contains("day"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun startBindsTheReviewedSelectionIncludingFreeRun() {
        val dir = Files.createTempDirectory("readiness").toFile()
        try {
            val f = RecordingFiles(dir)
            f.replaceTrainingPlan(catalog())
            f.selectPlan("run")
            val revision = f.readiness(now).revision
            try {
                f.selectedForStart("")
                fail("A new selection must not replace reviewed free run")
            } catch (_: IllegalStateException) {}
            f.selectPlan(null)
            try {
                f.selectedForStart(revision)
                fail("Clearing the selection must invalidate review")
            } catch (_: IllegalStateException) {}
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun completedAndUnknownAgeWarnAndCorruptSelectionCannotBecomeFreeRun() {
        val dir = Files.createTempDirectory("readiness").toFile()
        try {
            val f = RecordingFiles(dir)
            f.replaceTrainingPlan(catalog())
            f.selectPlan("run")
            val completed = catalog()
            completed.getJSONArray("workouts").getJSONObject(0).put("completed", true)
            f.replaceTrainingPlan(completed)
            assertTrue(f.readiness(now).warning.contains("available"))
            f.replaceTrainingPlan(catalog(at = now + 1000))
            assertNull(f.readiness(now).fetchedAt)
            assertTrue(f.readiness(now).warning.contains("unknown"))
            java.io.File(dir, "plan.json").writeText("invalid")
            try {
                f.readiness(now)
                fail("Corrupt selection must fail")
            } catch (_: org.json.JSONException) {}
            try {
                f.selectedForStart("")
                fail("Corrupt selection must fail")
            } catch (_: org.json.JSONException) {}
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingCatalogWarnsWithoutDeletingTheSelectedWorkout() {
        val dir = Files.createTempDirectory("readiness").toFile()
        try {
            val f = RecordingFiles(dir)
            f.replaceTrainingPlan(catalog())
            f.selectPlan("run")
            java.io.File(dir, "training-plan.json").delete()
            assertTrue(f.readiness(now).warning.isNotBlank())
            assertEquals("run", f.selectedPlan()!!.workoutId)
            f.replaceTrainingPlan(JSONObject("""{"version":1,"fetchedAt":$now,"workouts":[]} """))
            assertTrue(f.readiness(now).warning.contains("available"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
