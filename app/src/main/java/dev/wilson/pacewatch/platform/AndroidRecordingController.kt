package dev.wilson.pacewatch.platform

import android.content.Context
import android.content.Intent
import androidx.health.services.client.HealthServices
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object RecordingBus {
    val mutable = MutableStateFlow(RecordingSnapshot())
}

class AndroidRecordingController(context: Context) : RecordingController {
    private val app = context.applicationContext
    override val state = RecordingBus.mutable.asStateFlow()

    override fun startReviewed(target: Int, revision: String) {
        launch(false, target, revision)
    }

    override fun start(prepare: Boolean, target: Int) {
        launch(prepare, target, null)
    }

    private fun launch(prepare: Boolean, target: Int, revision: String?) {
        if (state.value.id != null) return
        try {
            app.startForegroundService(
                Intent(app, RunService::class.java)
                    .setAction(if (prepare) "prepare" else "start")
                    .putExtra("target", target)
                    .putExtra("planRevision", revision)
            )
        } catch (_: Exception) {
            RecordingBus.mutable.value =
                state.value.copy(
                    status = "Could not start recording. Check permissions.",
                    busy = false,
                )
        }
    }

    override fun command(action: String) {
        RunService.current?.command(action)
    }

    override suspend fun releaseInterrupted() {
        check(state.value.id == null && !state.value.busy) { "A recording is active" }
        RunService.current?.awaitPreparationCancelled()
        releaseOwnedExercise(HealthServices.getClient(app).exerciseClient)
    }

    override suspend fun awaitPreparationCancelled() {
        RunService.current?.awaitPreparationCancelled()
    }

    override fun cancelPreparation() {
        RunService.current?.cancelPreparation()
    }
}
