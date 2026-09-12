package dev.wilson.pacewatch

import android.content.Intent
import android.os.SystemClock
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.wilson.pacewatch.platform.*
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** Real preparation; only its first end response is intercepted. Never starts a recording. */
@PlatformProbe
class PreparationFailureProbe {
    @Test
    fun cancelledPreparationCanRetryAfterMissingEndResponse() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val awaited = InstrumentationRegistry.getArguments().getString("awaited") == "true"
        val completePlatform =
            InstrumentationRegistry.getArguments().getString("completePlatform") == "true"
        val real = HealthServices.getClient(context).exerciseClient
        check(RunService.current == null && RecordingBus.mutable.value.id == null)
        check(
            real.getCurrentExerciseInfoAsync().get(10, TimeUnit.SECONDS).exerciseTrackedStatus ==
                ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
        )
        fun waitFor(label: String, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 15000
            while (!condition()) {
                check(SystemClock.elapsedRealtime() < deadline) { label }
                SystemClock.sleep(50)
            }
        }
        val held = SettableFuture.create<Void>()
        var restore: (() -> Unit)? = null
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                context.startForegroundService(
                    Intent(context, RunService::class.java).setAction("prepare")
                )
                waitFor("Preparation ready") {
                    RecordingBus.mutable.value.let { it.preparing && !it.busy }
                }
                val service = requireNotNull(RunService.current)
                if (InstrumentationRegistry.getArguments().getString("settled") == "true") {
                    real.endExerciseAsync().get(10, TimeUnit.SECONDS)
                    waitFor("Terminal preparation callback received") {
                        !RecordingBus.mutable.value.preparing
                    }
                    service.cancelPreparation()
                    waitFor("Already-ended preparation closes its idle service") {
                        RunService.current == null
                    }
                    assertEquals("Ready", RecordingBus.mutable.value.status)
                    return
                }
                fun field(name: String) =
                    RunService::class.java.getDeclaredField(name).apply { isAccessible = true }
                val owner = field("owner").get(service) as RecorderThread
                fun <T> onOwner(block: () -> T): T {
                    val result = CompletableFuture<T>()
                    owner.executor.execute {
                        try {
                            result.complete(block())
                        } catch (e: Throwable) {
                            result.completeExceptionally(e)
                        }
                    }
                    return result.get(10, TimeUnit.SECONDS)
                }
                val clientField = field("client\$delegate")
                val original = onOwner { clientField.get(service) as Lazy<*> }
                val requested = CompletableFuture<Unit>()
                val proxy =
                    Proxy.newProxyInstance(
                        ExerciseClient::class.java.classLoader,
                        arrayOf(ExerciseClient::class.java),
                    ) { _, method, args ->
                        if (method.name == "endExerciseAsync" && !requested.isDone) {
                            if (completePlatform)
                                (method.invoke(real, *(args ?: emptyArray()))
                                        as ListenableFuture<*>)
                                    .get(5, TimeUnit.SECONDS)
                            requested.complete(Unit)
                            held
                        } else method.invoke(real, *(args ?: emptyArray()))
                    } as ExerciseClient
                onOwner { clientField.set(service, lazyOf(proxy)) }
                restore = {
                    if (RunService.current === service)
                        onOwner { clientField.set(service, original) }
                }
                val started = SystemClock.elapsedRealtime()
                if (awaited) {
                    val error = runBlocking {
                        withTimeout(15000) {
                            runCatching { service.awaitPreparationCancelled() }.exceptionOrNull()
                        }
                    }
                    if (completePlatform)
                        assertNull("Terminal callback confirms successful cancellation", error)
                    else {
                        assertTrue(error is IllegalStateException)
                        assertEquals("Watch sensors did not respond. Try again.", error?.message)
                    }
                } else {
                    service.cancelPreparation()
                    requested.get(5, TimeUnit.SECONDS)
                    waitFor("Cancellation releases busy state") {
                        held.isCancelled && !RecordingBus.mutable.value.busy
                    }
                }
                assertTrue(SystemClock.elapsedRealtime() - started < 15000)
                assertTrue(held.isCancelled)
                assertNull(RecordingBus.mutable.value.id)
                assertFalse(RecordingBus.mutable.value.busy)
                if (!awaited && completePlatform) {
                    waitFor("Confirmed cancellation stops the idle service") {
                        RunService.current == null
                    }
                    assertEquals("Ready", RecordingBus.mutable.value.status)
                }
                restore?.invoke()
                if (RunService.current === service)
                    runBlocking { withTimeout(15000) { service.awaitPreparationCancelled() } }
                assertFalse(RecordingBus.mutable.value.preparing)
                assertNull(RecordingBus.mutable.value.id)
                assertEquals(
                    ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS,
                    real
                        .getCurrentExerciseInfoAsync()
                        .get(10, TimeUnit.SECONDS)
                        .exerciseTrackedStatus,
                )
            } finally {
                held.setException(IllegalStateException("Synthetic cleanup"))
                restore?.invoke()
                try {
                    real.endExerciseAsync().get(10, TimeUnit.SECONDS)
                } catch (e: java.util.concurrent.ExecutionException) {
                    // An already-ended warmup rejects a duplicate end. Ownership alone cannot
                    // identify an active warmup, so always attempt cleanup before this check.
                    assertEquals(
                        ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS,
                        real
                            .getCurrentExerciseInfoAsync()
                            .get(10, TimeUnit.SECONDS)
                            .exerciseTrackedStatus,
                    )
                }
                context.stopService(Intent(context, RunService::class.java))
                waitFor("Preparation service stops") { RunService.current == null }
            }
        }
    }
}
