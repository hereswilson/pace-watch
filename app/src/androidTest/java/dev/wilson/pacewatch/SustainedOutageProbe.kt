package dev.wilson.pacewatch

import android.content.Context
import android.os.SystemClock
import androidx.health.services.client.*
import androidx.health.services.client.data.*
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.wilson.pacewatch.data.ArchiveProvider
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
import org.junit.Assert.*

internal fun exerciseSustainedOutage(
    context: Context,
    id: String,
    failSave: Boolean,
    saveThroughUi: (Boolean) -> Unit,
) {
    check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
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
        val deadline = SystemClock.elapsedRealtime() + 15000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) {
                "$label: ${RecordingBus.mutable.value}"
            }
            SystemClock.sleep(100)
        }
    }
    val delegate = field("client\$delegate")
    val original = onOwner { delegate.get(service) as Lazy<*> }
    val client = original.value as ExerciseClient
    val callback = field("callback").get(service) as ExerciseUpdateCallback
    val registered = CompletableFuture<Unit>()
    val dropped = AtomicInteger()
    val gate =
        object : ExerciseUpdateCallback by callback {
            override fun onRegistered() {
                registered.complete(Unit)
            }

            override fun onRegistrationFailed(throwable: Throwable) {
                registered.completeExceptionally(throwable)
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) {}

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) {}

            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                dropped.incrementAndGet()
            }
        }
    val requests = CopyOnWriteArrayList<Pair<String, SettableFuture<Any>>>()
    val proxy =
        Proxy.newProxyInstance(
            ExerciseClient::class.java.classLoader,
            arrayOf(ExerciseClient::class.java),
        ) { _, method, args ->
            if (ListenableFuture::class.java.isAssignableFrom(method.returnType)) {
                SettableFuture.create<Any>().also { requests.add(method.name to it) }
            } else method.invoke(client, *(args ?: emptyArray()))
        } as ExerciseClient
    val database = ArchiveProvider.get(context).database
    val before = requireNotNull(database.recordings().run(id))
    var triggerCreated = false
    try {
        client.clearUpdateCallbackAsync(callback).get(10, TimeUnit.SECONDS)
        // Dropped callbacks must not target the recorder thread after its shutdown.
        client.setUpdateCallback(java.util.concurrent.Executor { it.run() }, gate)
        registered.get(10, TimeUnit.SECONDS)
        onOwner { delegate.set(service, lazyOf(proxy)) }
        repeat(2) { attempt ->
            service.command("pause")
            waitFor("Unresponsive request started") { onOwner { requests.size > attempt } }
            waitFor("Timeout releases controls") {
                onOwner { requests[attempt].second.isCancelled && !RecordingBus.mutable.value.busy }
            }
            assertEquals(id, RecordingBus.mutable.value.id)
            assertFalse("Unconfirmed pause must not be invented", RecordingBus.mutable.value.paused)
        }
        assertTrue(dropped.get() > 0)
        if (failSave) {
            java.util.UUID.fromString(id)
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER pace_outage_probe_write BEFORE UPDATE ON recorded_runs WHEN OLD.id = '$id' BEGIN SELECT RAISE(ABORT, 'Synthetic local save failure'); END"
            )
            triggerCreated = true
        }
        saveThroughUi(false)
        if (failSave) {
            waitFor("Local write failure remains retryable") {
                RecordingBus.mutable.value.let {
                    !it.busy && it.failedCommand == "save_local" && it.storageFailed
                }
            }
            assertEquals(id, RecordingBus.mutable.value.id)
            assertTrue(RecordingBus.mutable.value.paused)
            assertTrue(RecordingBus.mutable.value.ended)
            assertTrue(RecordingBus.mutable.value.status.contains("Could not save locally"))
            assertFalse(RecordingBus.mutable.value.status.contains("SQLITE"))
            val retained = requireNotNull(database.recordings().run(id))
            assertEquals("recording", retained.state)
            assertTrue(retained.pointCount >= before.pointCount)
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER pace_outage_probe_write")
            triggerCreated = false
            saveThroughUi(true)
        }
        waitFor("Local save without restored sensor responses") {
            RecordingBus.mutable.value.id == null
        }
        val row = requireNotNull(ArchiveProvider.get(context).database.recordings().run(id))
        assertEquals("saved", row.state)
        assertTrue(row.pointCount >= before.pointCount)
        assertTrue(row.distance >= before.distance)
        assertTrue(JSONObject(row.biometrics).getBoolean("sensorStopUnconfirmed"))
        assertEquals(id, RecordingBus.mutable.value.savedId)
        waitFor("Callback cleanup begins after local save") {
            requests.any { it.first == "clearUpdateCallbackAsync" }
        }
        val cleanup = requests.single { it.first == "clearUpdateCallbackAsync" }.second
        assertFalse("Durable save must not await callback cleanup", cleanup.isDone)
        waitFor("Callback cleanup also has a bounded timeout") { cleanup.isCancelled }
        assertEquals(
            listOf("pauseExerciseAsync", "pauseExerciseAsync"),
            requests.filter { it.first != "clearUpdateCallbackAsync" }.map { it.first },
        )
        assertTrue(requests.all { it.second.isCancelled })
        File(context.filesDir, "platform-probe")
            .apply { mkdirs() }
            .resolve(if (failSave) "sustained-outage-write-retry.json" else "sustained-outage.json")
            .writeText(
                JSONObject()
                    .put("savedWhileProviderUnresponsive", true)
                    .put("writeFailureRetried", failSave)
                    .put("sensorStopUnconfirmed", true)
                    .put("suppressedUpdates", dropped.get())
                    .put("committedSamplesPreserved", true)
                    .put("confirmedThroughUi", true)
                    .put("cleanupTimeoutDidNotBlockSave", true)
                    .put("heldFutureRequests", requests.size)
                    .toString()
            )
    } finally {
        if (triggerCreated)
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER pace_outage_probe_write")
        if (RunService.current === service) onOwner { delegate.set(service, original) }
        requests.forEach { it.second.cancel(true) }
        client.clearUpdateCallbackAsync(gate).get(10, TimeUnit.SECONDS)
        if (RunService.current === service) client.setUpdateCallback(owner.executor, callback)
        if (
            client.getCurrentExerciseInfoAsync().get(10, TimeUnit.SECONDS).exerciseTrackedStatus ==
                ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
        )
            client.endExerciseAsync().get(10, TimeUnit.SECONDS)
    }
}
