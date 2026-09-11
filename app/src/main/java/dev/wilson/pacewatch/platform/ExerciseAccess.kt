package dev.wilson.pacewatch.platform

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.data.*
import kotlinx.coroutines.guava.await

/** Resolves only this app's orphan exercise; no saved-row precondition. */
@android.annotation.SuppressLint("RestrictedApi")
suspend fun ensureExerciseAvailable(client: ExerciseClient, preparing: Boolean) {
    val ownership = client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus
    check(ownership != ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS) {
        "Another app has a workout active. End it there first."
    }
    if (ownership == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS && !preparing)
        client.endExerciseAsync().await()
}

fun recordingDataTypes(supported: Set<DataType<*, *>>, heartGranted: Boolean): Set<DataType<*, *>> =
    setOf(
            DataType.LOCATION,
            DataType.HEART_RATE_BPM,
            DataType.DISTANCE,
            DataType.DISTANCE_TOTAL,
            DataType.SPEED,
            DataType.STEPS_PER_MINUTE,
            DataType.STEPS_TOTAL,
            DataType.CALORIES_TOTAL,
        )
        .filter { it in supported && (it != DataType.HEART_RATE_BPM || heartGranted) }
        .toSet()
