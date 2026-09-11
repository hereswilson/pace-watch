package dev.wilson.pacewatch

import android.content.Context
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.platform.AndroidRecordingController

data class AppDependencies(
    val recorder: RecordingController,
    val workouts: WorkoutRepository,
    val connection: ConnectionRepository,
    val readiness: ReadinessController? = null,
)

fun appDependencies(context: Context): AppDependencies {
    val recorder = AndroidRecordingController(context)
    val uploads = UploadProvider.get(context)
    return AppDependencies(
        recorder,
        LocalWorkoutRepository(
            RecordingFiles(context.filesDir),
            LocalSettings(context),
            ArchiveProvider.get(context),
            RunnaSession(context),
            PhoneTransfer(context, ArchiveProvider.get(context)),
            uploads::observe,
            uploads::enqueue,
            uploads::check,
            uploads::delete,
            uploads::resume,
        ),
        RunnaConnectionRepository(context) { recorder.state.value.id == null },
        dev.wilson.pacewatch.platform.WatchReadiness(context),
    )
}
