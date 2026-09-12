package dev.wilson.pacewatch

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.data.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import dev.wilson.pacewatch.platform.*
import java.lang.reflect.Proxy
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@android.annotation.SuppressLint("RestrictedApi")
class ExerciseAccessTest {
    private fun client(
        status: Int,
        info: com.google.common.util.concurrent.ListenableFuture<ExerciseInfo> =
            Futures.immediateFuture(ExerciseInfo(status, ExerciseType.RUNNING)),
        ended: () -> com.google.common.util.concurrent.ListenableFuture<Void>,
    ): ExerciseClient =
        Proxy.newProxyInstance(
            ExerciseClient::class.java.classLoader,
            arrayOf(ExerciseClient::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentExerciseInfoAsync" -> info
                "endExerciseAsync" -> ended()
                else -> error("Unexpected exercise operation: ${method.name}")
            }
        } as ExerciseClient

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun unresponsiveOwnershipAndOrphanCleanupFailWithinTenSeconds() = runTest {
        for (orphan in listOf(false, true)) {
            val info = SettableFuture.create<ExerciseInfo>()
            val end = SettableFuture.create<Void>()
            if (orphan)
                info.set(
                    ExerciseInfo(
                        ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
                        ExerciseType.RUNNING,
                    )
                )
            val c = client(ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS, info) { end }
            val result = async { runCatching { ensureExerciseAvailable(c, false) } }
            try {
                runCurrent()
                advanceTimeBy(9999)
                runCurrent()
                assertFalse(result.isCompleted)
                advanceTimeBy(1)
                runCurrent()
                assertTrue("Unresponsive Health Services must release startup", result.isCompleted)
                val failure = result.await().exceptionOrNull()
                assertTrue(failure is IllegalStateException)
                assertEquals("Watch sensors did not respond. Try again.", failure?.message)
                assertTrue(if (orphan) end.isCancelled else info.isCancelled)
            } finally {
                result.cancelAndJoin()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun sensorResponsePreservesSuccessServiceFailureAndCallerCancellation() = runTest {
        assertEquals("ready", Futures.immediateFuture("ready").awaitSensorResponse())
        val serviceError = IllegalArgumentException("Service refused")
        val failure = runCatching {
            Futures.immediateFailedFuture<String>(serviceError).awaitSensorResponse()
        }
        assertSame(serviceError, failure.exceptionOrNull())
        val pending = SettableFuture.create<String>()
        val result = async { runCatching { withTimeout(100) { pending.awaitSensorResponse() } } }
        advanceUntilIdle()
        assertTrue(result.await().exceptionOrNull() is TimeoutCancellationException)
        assertTrue(pending.isCancelled)
    }

    @Test
    fun orphanCleanupWaitsAndNeedsNoRecordingRow() = runBlocking {
        val end = SettableFuture.create<Void>()
        var calls = 0
        val c =
            client(ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
                calls++
                end
            }
        val resolved =
            async(start = CoroutineStart.UNDISPATCHED) { ensureExerciseAvailable(c, false) }
        assertEquals(1, calls)
        assertFalse(resolved.isCompleted)
        end.set(null)
        resolved.await()
    }

    @Test
    fun anotherAppsExerciseIsNeverEnded() = runBlocking {
        var calls = 0
        val c =
            client(ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS) {
                calls++
                Futures.immediateFuture(null)
            }
        try {
            ensureExerciseAvailable(c, false)
            fail("Must block start")
        } catch (_: IllegalStateException) {}
        assertEquals(0, calls)
    }

    @Test
    fun ownLivePreparationIsNotTreatedAsOrphan() = runBlocking {
        val c =
            client(ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
                error("Preparation must stay active")
            }
        ensureExerciseAvailable(c, true)
    }

    @Test
    fun unknownOwnershipCannotAuthorizeStartOrRecovery() = runBlocking {
        for (status in listOf(ExerciseTrackedStatus.UNKNOWN, Int.MIN_VALUE)) {
            val c = client(status) { error("Unknown ownership must never end an exercise") }
            for (cleanup in listOf(false, true)) {
                val failure =
                    runCatching {
                            if (cleanup) releaseOwnedExercise(c)
                            else ensureExerciseAvailable(c, false)
                        }
                        .exceptionOrNull()
                assertTrue("Unknown ownership must be rejected", failure is IllegalStateException)
                assertEquals("Watch exercise ownership is unknown. Try again.", failure?.message)
            }
        }
    }

    @Test
    fun cleanupOnlyEndsAnOwnedExercise() = runBlocking {
        for (status in
            listOf(
                ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS,
                ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS,
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
            )) {
            var calls = 0
            releaseOwnedExercise(
                client(status) {
                    calls++
                    Futures.immediateFuture(null)
                }
            )
            assertEquals(
                if (status == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) 1 else 0,
                calls,
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun cleanupPreservesFailureAndCancellationAndBoundsBothRequests() = runTest {
        for (holdInfo in listOf(true, false)) {
            val info = SettableFuture.create<ExerciseInfo>()
            val end = SettableFuture.create<Void>()
            if (!holdInfo)
                info.set(
                    ExerciseInfo(
                        ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
                        ExerciseType.RUNNING,
                    )
                )
            val c = client(ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS, info) { end }
            val result = async { runCatching { releaseOwnedExercise(c) } }
            runCurrent()
            advanceTimeBy(9999)
            runCurrent()
            assertFalse(result.isCompleted)
            advanceTimeBy(1)
            runCurrent()
            assertTrue(result.await().exceptionOrNull() is IllegalStateException)
            assertTrue(if (holdInfo) info.isCancelled else end.isCancelled)
        }
        val pending = SettableFuture.create<ExerciseInfo>()
        val c =
            client(ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS, pending) {
                error("Must not end unknown ownership")
            }
        val cancelled = async { runCatching { withTimeout(100) { releaseOwnedExercise(c) } } }
        advanceUntilIdle()
        assertTrue(cancelled.await().exceptionOrNull() is TimeoutCancellationException)
        assertTrue(pending.isCancelled)
        val failure = IllegalArgumentException("Service refused cleanup")
        val failed =
            client(ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
                Futures.immediateFailedFuture(failure)
            }
        assertSame(failure, runCatching { releaseOwnedExercise(failed) }.exceptionOrNull())
    }

    @Test
    fun deniedHeartPermissionStillRequestsRouteMetrics() {
        val supported =
            setOf<DataType<*, *>>(
                DataType.LOCATION,
                DataType.DISTANCE_TOTAL,
                DataType.SPEED,
                DataType.HEART_RATE_BPM,
            )
        val denied = recordingDataTypes(supported, false)
        assertFalse(DataType.HEART_RATE_BPM in denied)
        assertTrue(DataType.LOCATION in denied)
        assertTrue(DataType.DISTANCE_TOTAL in denied)
        assertTrue(DataType.HEART_RATE_BPM in recordingDataTypes(supported, true))
        assertFalse(
            DataType.HEART_RATE_BPM in recordingDataTypes(supported - DataType.HEART_RATE_BPM, true)
        )
    }
}
