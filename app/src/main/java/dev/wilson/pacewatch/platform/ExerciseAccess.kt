package dev.wilson.pacewatch.platform

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.data.*
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.guava.await

/** Bound Binder responses; preserve caller cancellation rather than presenting it as failure. */
suspend fun <T> ListenableFuture<T>.awaitSensorResponse(): T =
    try {
        withTimeout(10_000) { await() }
    } catch (e: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        throw IllegalStateException("Watch sensors did not respond. Try again.", e)
    }

@android.annotation.SuppressLint("RestrictedApi")
private suspend fun knownOwnership(client: ExerciseClient): Int {
    val value = client.getCurrentExerciseInfoAsync().awaitSensorResponse().exerciseTrackedStatus
    check(
        value == ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS ||
            value == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS ||
            value == ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS
    ) {
        "Watch exercise ownership is unknown. Try again."
    }
    return value
}

/** Resolves only this app's orphan exercise; no saved-row precondition. */
@android.annotation.SuppressLint("RestrictedApi")
suspend fun ensureExerciseAvailable(client: ExerciseClient, preparing: Boolean) {
    val ownership = knownOwnership(client)
    check(ownership != ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS) {
        "Another app has a workout active. End it there first."
    }
    if (ownership == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS && !preparing)
        client.endExerciseAsync().awaitSensorResponse()
}

/** Cleanup must not repeat an already-completed end or stop another app's exercise. */
@android.annotation.SuppressLint("RestrictedApi")
suspend fun releaseOwnedExercise(client: ExerciseClient) {
    if (knownOwnership(client) == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS)
        client.endExerciseAsync().awaitSensorResponse()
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
            DataType.ELEVATION_GAIN_TOTAL,
        )
        .filter { it in supported && (it != DataType.HEART_RATE_BPM || heartGranted) }
        .toSet()

fun heartRatePermission(apiLevel: Int = android.os.Build.VERSION.SDK_INT): String =
    if (apiLevel >= 36) "android.permission.health.READ_HEART_RATE"
    else android.Manifest.permission.BODY_SENSORS
