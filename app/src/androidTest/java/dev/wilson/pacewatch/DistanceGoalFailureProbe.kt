package dev.wilson.pacewatch

import android.content.Context
import android.os.SystemClock
import androidx.health.services.client.ExerciseClient
import com.google.common.util.concurrent.SettableFuture
import dev.wilson.pacewatch.data.ArchiveProvider
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*

/** The real provider supplies distance; only the new section's milestone request is intercepted. */
internal fun exerciseDistanceGoalFailure(context: Context, id: String, reject: Boolean) {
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
    fun waitFor(label: String, seconds: Long = 30, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) {
                "$label: ${RecordingBus.mutable.value}"
            }
            SystemClock.sleep(100)
        }
    }
    assertTrue(
        "Provider must advertise distance goals",
        onOwner { field("distanceGoalsSupported").getBoolean(service) },
    )
    val delegateField = field("client\$delegate")
    val original = onOwner { delegateField.get(service) as Lazy<*> }
    val client = original.value as ExerciseClient
    val requested = CompletableFuture<Long>()
    val held = SettableFuture.create<Void>()
    val proxy =
        Proxy.newProxyInstance(
            ExerciseClient::class.java.classLoader,
            arrayOf(ExerciseClient::class.java),
        ) { _, method, args ->
            if (method.name == "addGoalToActiveExerciseAsync") {
                requested.complete(SystemClock.elapsedRealtime())
                if (reject) held.setException(IllegalStateException("Synthetic milestone rejected"))
                held
            } else method.invoke(client, *(args ?: emptyArray()))
        } as ExerciseClient
    val before = requireNotNull(ArchiveProvider.get(context).database.recordings().run(id))
    try {
        onOwner { delegateField.set(service, lazyOf(proxy)) }
        // Skip the long middle section. The final 40 m section has no pre-existing native goal.
        service.command("lap")
        val requestAt = requested.get(10, TimeUnit.SECONDS)
        waitFor("Milestone must not keep the command busy", 5) { !RecordingBus.mutable.value.busy }
        if (!reject)
            assertFalse("Recording controls must recover before the goal timeout", held.isDone)
        if (!reject) {
            waitFor("Goal future is cancelled by its timeout", 15) { held.isCancelled }
            assertTrue(SystemClock.elapsedRealtime() - requestAt < 15000)
        }
        // No test-injected metrics or further lap commands: real synthetic-provider distance
        // advances it.
        waitFor("Distance advances past the final section without a registered milestone", 45) {
            RecordingBus.mutable.value.let { it.sectionIndex == 3 && !it.busy }
        }
        val live = RecordingBus.mutable.value
        assertEquals(id, live.id)
        assertFalse(live.paused)
        assertFalse(live.ended)
        assertTrue(live.distance > before.distance)
        onOwner { delegateField.set(service, original) }
        service.command("finish")
        waitFor("Save after milestone failure") { RecordingBus.mutable.value.id == null }
        val saved = requireNotNull(ArchiveProvider.get(context).database.recordings().run(id))
        assertEquals("saved", saved.state)
        assertEquals(id, RecordingBus.mutable.value.savedId)
        assertTrue(saved.pointCount >= before.pointCount)
        assertTrue(saved.distance >= live.distance)
        File(context.filesDir, "platform-probe")
            .apply { mkdirs() }
            .resolve("distance-goal-${if (reject) "rejected" else "stalled"}.json")
            .writeText(
                JSONObject()
                    .put("requestForwarded", false)
                    .put("rejected", reject)
                    .put("futureCancelled", held.isCancelled)
                    .put("controlsRecoveredWithinFiveSeconds", true)
                    .put("automaticSectionIndex", live.sectionIndex)
                    .put("distanceBefore", before.distance)
                    .put("distanceAfter", saved.distance)
                    .put("committedSamplesPreserved", true)
                    .put("saved", true)
                    .toString()
            )
    } finally {
        held.cancel(true)
        if (RunService.current === service) onOwner { delegateField.set(service, original) }
    }
}
