package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.RecordingFiles
import java.io.File
import java.nio.file.Files
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlanCatalogTest {
    private fun row(id: String) =
        JSONObject()
            .put("id", id)
            .put("runTitle", id)
            .put("available", true)
            .put(
                "plan",
                JSONObject()
                    .put("version", 1)
                    .put("title", id)
                    .put("workoutId", id)
                    .put(
                        "steps",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("id", "step")
                                    .put("title", "Run")
                                    .put("meters", 1000)
                            ),
                    ),
            )

    private fun catalog(vararg rows: JSONObject) =
        JSONObject().put("version", 1).put("workouts", JSONArray(rows.toList()))

    @Test
    fun refreshedOrderingCannotSelectAnotherWorkout() {
        val directory = Files.createTempDirectory("plan-catalog").toFile()
        try {
            val storage = RecordingFiles(directory)
            val file = File(directory, "training-plan.json")
            file.writeText(catalog(row("a"), row("b")).toString())
            val chosen = storage.plans().first().id
            assertEquals("a", chosen)
            file.writeText(catalog(row("b"), row("a")).toString())
            storage.selectPlan(chosen)
            assertEquals("a", storage.selectedPlan()!!.workoutId)
            file.writeText(catalog(row("b")).toString())
            try {
                storage.selectPlan(chosen)
                fail("A removed workout must not select a different run")
            } catch (_: IllegalStateException) {}
            assertEquals("a", storage.selectedPlan()!!.workoutId)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun ambiguousIdentitiesAreRejected() {
        val directory = Files.createTempDirectory("plan-catalog").toFile()
        try {
            val file = File(directory, "training-plan.json")
            file.writeText(catalog(row("a"), row("a")).toString())
            try {
                RecordingFiles(directory).plans()
                fail("Duplicate IDs must be rejected")
            } catch (_: IllegalArgumentException) {}
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun refreshValidatesBeforeReplacingAndKeepsSelectedSnapshot() {
        val directory = Files.createTempDirectory("plan-catalog").toFile()
        try {
            val storage = RecordingFiles(directory)
            storage.replaceTrainingPlan(catalog(row("a")))
            storage.selectPlan("a")
            val mismatched = row("b").apply { getJSONObject("plan").put("workoutId", "other") }
            try {
                storage.replaceTrainingPlan(catalog(mismatched))
                fail("Mismatched plan must not overwrite catalog")
            } catch (_: IllegalArgumentException) {}
            assertEquals("a", storage.plans().single().id)
            storage.replaceTrainingPlan(catalog(row("b")))
            assertEquals("b", storage.plans().single().id)
            assertEquals("a", storage.selectedPlan()!!.workoutId)
        } finally {
            directory.deleteRecursively()
        }
    }
}
