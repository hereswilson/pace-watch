package dev.wilson.pacewatch

import android.content.Context
import android.os.SystemClock
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.data.*
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.wilson.pacewatch.data.ArchiveProvider
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.*

/** Emulator-only fault interception: hold responses, reject requests, or withhold a request. */
internal fun exerciseServicePressure(
    context: Context,
    action: String,
    id: String,
    reject: Boolean = false,
    loseResponse: Boolean = false,
    stallResponse: Boolean = false,
    stallRequest: Boolean = false,
    suppressCallbacks: Boolean = false,
) {
    check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
    require(!suppressCallbacks || (loseResponse && stallResponse))
    require(!stallResponse || loseResponse)
    require(!stallRequest || (!reject && !loseResponse && !stallResponse))
    require(action in setOf("pause", "resume", "finish", "discard"))
    val service = requireNotNull(RunService.current)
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
    fun waitFor(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 30000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) {
                "$label: ${RecordingBus.mutable.value}"
            }
            SystemClock.sleep(100)
        }
    }
    if (action == "resume") {
        service.command("pause")
        waitFor("Initial pause") { RecordingBus.mutable.value.let { it.paused && !it.busy } }
    }
    val delegateField = field("client\$delegate")
    val original = onOwner { delegateField.get(service) as Lazy<*> }
    val client = original.value as ExerciseClient
    val held = SettableFuture.create<Void>()
    val requested = CompletableFuture<ListenableFuture<*>>()
    val ends = AtomicInteger()
    val rejection = CompletableFuture<Unit>()
    val methodToHold =
        when (action) {
            "resume" -> "resumeExerciseAsync"
            "discard" -> "endExerciseAsync"
            "finish" ->
                if (reject || loseResponse || stallRequest) "endExerciseAsync"
                else "pauseExerciseAsync"
            else -> "pauseExerciseAsync"
        }
    val proxy =
        Proxy.newProxyInstance(
            ExerciseClient::class.java.classLoader,
            arrayOf(ExerciseClient::class.java),
        ) { _, method, args ->
            if (stallRequest && method.name == methodToHold) {
                rejection.complete(Unit)
                return@newProxyInstance held
            }
            if (reject && method.name == methodToHold && !rejection.isDone) {
                rejection.complete(Unit)
                return@newProxyInstance SettableFuture.create<Void>().apply {
                    setException(IllegalStateException("Synthetic request rejected"))
                }
            }
            if (method.name == "endExerciseAsync") ends.incrementAndGet()
            val result = method.invoke(client, *(args ?: emptyArray()))
            if (method.name == methodToHold && !requested.isDone) {
                requested.complete(result as ListenableFuture<*>)
                held
            } else result
        } as ExerciseClient
    val callback = field("callback").get(service) as ExerciseUpdateCallback
    val registered = CompletableFuture<Unit>()
    val suppressedUpdates = AtomicInteger()
    val gate =
        object : ExerciseUpdateCallback by callback {
            override fun onRegistered() {
                callback.onRegistered()
                registered.complete(Unit)
            }

            override fun onRegistrationFailed(throwable: Throwable) {
                callback.onRegistrationFailed(throwable)
                registered.completeExceptionally(throwable)
            }

            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                suppressedUpdates.incrementAndGet()
            }
        }
    try {
        if (suppressCallbacks) {
            client.clearUpdateCallbackAsync(callback).get(10, TimeUnit.SECONDS)
            client.setUpdateCallback(owner.executor, gate)
            registered.get(10, TimeUnit.SECONDS)
            assertEquals(
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
                client
                    .getCurrentExerciseInfoAsync()
                    .get(10, TimeUnit.SECONDS)
                    .exerciseTrackedStatus,
            )
        }
        onOwner { delegateField.set(service, lazyOf(proxy)) }
        if (reject || loseResponse || stallRequest) {
            val before = requireNotNull(ArchiveProvider.get(context).database.recordings().run(id))
            val commandAt = SystemClock.elapsedRealtime()
            service.command(action)
            if (loseResponse) {
                requested.get(10, TimeUnit.SECONDS).get(10, TimeUnit.SECONDS)
                if (!stallResponse)
                    held.setException(IllegalStateException("Synthetic request rejected"))
            } else rejection.get(10, TimeUnit.SECONDS)
            waitFor("Rejected command retained") {
                RecordingBus.mutable.value.let {
                    !it.busy &&
                        it.status.contains(
                            if (stallResponse || stallRequest) "Watch sensors did not respond"
                            else "Synthetic request rejected"
                        )
                }
            }
            if (stallResponse || stallRequest) {
                assertTrue(
                    "Command must release within 15 seconds",
                    SystemClock.elapsedRealtime() - commandAt < 15000,
                )
                assertTrue("Timed-out future must be cancelled", held.isCancelled)
            }
            if (loseResponse && !suppressCallbacks)
                waitFor("Confirmed platform state after lost response") {
                    RecordingBus.mutable.value.paused == (action != "resume")
                }
            if (suppressCallbacks)
                assertTrue("Gate must have intercepted native updates", suppressedUpdates.get() > 0)
            val retained = RecordingBus.mutable.value
            assertEquals(id, retained.id)
            assertFalse(retained.ended)
            if (!loseResponse || suppressCallbacks)
                assertEquals(action in setOf("resume", "finish"), retained.paused)
            else
                assertEquals(
                    "Local pause state must follow the completed platform operation",
                    action != "resume",
                    retained.paused,
                )
            val checkpoint =
                requireNotNull(ArchiveProvider.get(context).database.recordings().run(id))
            assertEquals(before.state, checkpoint.state)
            assertTrue(checkpoint.pointCount >= before.pointCount)
            assertTrue(checkpoint.distance >= before.distance)
            assertEquals(
                if (loseResponse && action in setOf("finish", "discard")) 1 else 0,
                ends.get(),
            )
            assertEquals(
                if (loseResponse && action in setOf("finish", "discard"))
                    ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
                else ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
                client
                    .getCurrentExerciseInfoAsync()
                    .get(10, TimeUnit.SECONDS)
                    .exerciseTrackedStatus,
            )
            // Restore real responses for retry; no held-completion or pressure injection here.
            onOwner { delegateField.set(service, original) }
            service.command(action)
            if (action in setOf("pause", "resume")) {
                // After convergence the desired state already matches. Drain the command enqueue
                // before waiting for idle, or the subsequent finish can arrive while retry is busy.
                onOwner { Unit }
                waitFor("Retry updates pause state") {
                    RecordingBus.mutable.value.let { !it.busy && it.paused == (action == "pause") }
                }
                assertEquals(id, RecordingBus.mutable.value.id)
                service.command("finish")
            }
            waitFor("Retry finalizes recording") { RecordingBus.mutable.value.id == null }
            val row = ArchiveProvider.get(context).database.recordings().run(id)
            if (action == "discard") assertNull(row)
            else {
                assertNotNull(row)
                assertEquals("saved", row!!.state)
                assertTrue(row.pointCount >= before.pointCount)
                assertTrue(row.distance >= before.distance)
                assertEquals(id, RecordingBus.mutable.value.savedId)
            }
            assertNotEquals(
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
                client
                    .getCurrentExerciseInfoAsync()
                    .get(10, TimeUnit.SECONDS)
                    .exerciseTrackedStatus,
            )
            File(context.filesDir, "platform-probe")
                .apply { mkdirs() }
                .resolve(
                    "${if (suppressCallbacks) "hidden-completion" else if (stallRequest) "stalled-request" else if (stallResponse) "stalled-response" else if (loseResponse) "lost-response" else "rejection"}-$action.json"
                )
                .writeText(
                    JSONObject()
                        .put("action", action)
                        .put("rejectedMethod", methodToHold)
                        .put("retainedId", true)
                        .put("pausedAfterError", retained.paused)
                        .put("responseLostAfterSuccess", loseResponse)
                        .put("responseStalled", stallResponse)
                        .put("requestNotForwarded", stallRequest)
                        .put("sensorUpdatesSuppressed", suppressCallbacks)
                        .put("suppressedUpdateCount", suppressedUpdates.get())
                        .put("committedSamplesPreserved", true)
                        .put("retryPassed", true)
                        .put("saved", action != "discard")
                        .toString()
                )
            return
        }
        service.command(action)
        requested.get(10, TimeUnit.SECONDS).get(10, TimeUnit.SECONDS)
        val accepted = onOwner {
            assertTrue(RecordingBus.mutable.value.busy)
            val before =
                (field("session").get(service) as dev.wilson.pacewatch.domain.RunSession).distance
            val time = Duration.ofMillis(SystemClock.elapsedRealtime())
            val metrics =
                DataPointContainer(
                    (1..2049).map { SampleDataPoint(DataType.HEART_RATE_BPM, 145.0, time) }
                )
            val update =
                // SDK constructor is Kotlin-internal; this fault hook stays in androidTest.
                ExerciseUpdate::class
                    .java
                    .constructors
                    .single { it.parameterCount == 9 }
                    .newInstance(
                        metrics,
                        emptySet<Any>(),
                        emptySet<Any>(),
                        ExerciseStateInfo(ExerciseState.ACTIVE, 0),
                        null,
                        null,
                        Duration.ZERO,
                        Instant.now(),
                        Duration.ZERO,
                    ) as ExerciseUpdate
            (field("callback").get(service) as ExerciseUpdateCallback).onExerciseUpdateReceived(
                update
            )
            val stopped = RecordingBus.mutable.value
            assertTrue(stopped.busy)
            assertTrue(stopped.ended)
            assertTrue(stopped.paused)
            assertEquals(before, stopped.distance, 0.0)
            val session = field("session").get(service) as dev.wilson.pacewatch.domain.RunSession
            Triple(before, session.totalPointCount, session.totalHeartCount)
        }
        val distance = accepted.first
        held.set(null)
        waitFor("Command and pressure finalization") { RecordingBus.mutable.value.id == null }
        assertEquals("Platform exercise ends exactly once", 1, ends.get())
        val row = ArchiveProvider.get(context).database.recordings().run(id)
        if (action == "discard") {
            assertNull(row)
            assertFalse(File(context.filesDir, "outbox/$id.json").exists())
        } else {
            assertNotNull(row)
            assertEquals("saved", row!!.state)
            assertEquals(distance, row.distance, 0.0)
            assertTrue(row.pointCount > 0)
            assertEquals(accepted.second, row.pointCount)
            assertEquals(accepted.third, row.heartCount)
            assertEquals(id, RecordingBus.mutable.value.savedId)
            assertEquals("sample_buffer_limit", JSONObject(row.biometrics).getString("stopReason"))
        }
        assertNotEquals(
            ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS,
            client.getCurrentExerciseInfoAsync().get(10, TimeUnit.SECONDS).exerciseTrackedStatus,
        )
        File(context.filesDir, "platform-probe")
            .apply { mkdirs() }
            .resolve("pressure-$action.json")
            .writeText(
                JSONObject()
                    .put("action", action)
                    .put("distance", distance)
                    .put("platformEndCalls", ends.get())
                    .put("sealedWhileBusy", true)
                    .put("saved", action != "discard")
                    .toString()
            )
    } finally {
        held.set(null)
        // The old service may already have shut its owner down after successful finalization.
        if (suppressCallbacks) client.clearUpdateCallbackAsync(gate).get(10, TimeUnit.SECONDS)
        if (RunService.current === service) {
            if (suppressCallbacks) client.setUpdateCallback(owner.executor, callback)
            onOwner { delegateField.set(service, original) }
            waitFor("Released held command before outer cleanup") {
                !RecordingBus.mutable.value.busy
            }
        }
        if (
            loseResponse &&
                RunService.current === service &&
                client
                    .getCurrentExerciseInfoAsync()
                    .get(10, TimeUnit.SECONDS)
                    .exerciseTrackedStatus == ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
        ) {
            // Allow the outer fixture to clean up its synthetic row even after a failed retry
            // assertion.
            onOwner { field("platformEnded").setBoolean(service, true) }
        }
    }
}
