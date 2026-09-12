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
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.RunSession
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@PlatformProbe
class StartFailureProbe {
    @Test
    fun rejectedOrUnconfirmedStartRemainsRecoverable() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lost = InstrumentationRegistry.getArguments().getString("loseResponse") == "true"
        val realClient = HealthServices.getClient(context).exerciseClient
        check(RunService.current == null && RecordingBus.mutable.value.id == null)
        check(
            realClient
                .getCurrentExerciseInfoAsync()
                .get(10, TimeUnit.SECONDS)
                .exerciseTrackedStatus == ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
        )
        fun waitFor(label: String, condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 30000
            while (!condition()) {
                check(SystemClock.elapsedRealtime() < deadline) {
                    "$label: ${RecordingBus.mutable.value}"
                }
                SystemClock.sleep(100)
            }
        }
        val plan = File(context.filesDir, "plan.json")
        val previousPlan = plan.takeIf { it.exists() }?.readBytes()
        var id: String? = null
        val held = SettableFuture.create<Void>()
        var restore: (() -> Unit)? = null
        try {
            plan.writeText(
                """{"version":1,"title":"SYNTHETIC start failure","steps":[{"title":"Cruise","meters":100000}]}"""
            )
            ActivityScenario.launch(MainActivity::class.java).use {
                context.startForegroundService(Intent(context, RunService::class.java))
                waitFor("Idle recorder created") { RunService.current != null }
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
                val clientField = field("client\$delegate")
                val original = onOwner { clientField.get(service) as Lazy<*> }
                val client = original.value as ExerciseClient
                val requested = CompletableFuture<ListenableFuture<*>?>()
                val proxy =
                    Proxy.newProxyInstance(
                        ExerciseClient::class.java.classLoader,
                        arrayOf(ExerciseClient::class.java),
                    ) { _, method, args ->
                        if (method.name == "startExerciseAsync") {
                            id = (field("session").get(service) as RunSession).id
                            requested.complete(
                                if (lost)
                                    method.invoke(client, *(args ?: emptyArray()))
                                        as ListenableFuture<*>
                                else null
                            )
                            held
                        } else method.invoke(client, *(args ?: emptyArray()))
                    } as ExerciseClient
                onOwner { clientField.set(service, lazyOf(proxy)) }
                restore = {
                    if (RunService.current === service)
                        onOwner { clientField.set(service, original) }
                }
                context.startForegroundService(
                    Intent(context, RunService::class.java)
                        .setAction("start")
                        .putExtra(
                            "planRevision",
                            RecordingFiles(context.filesDir).readiness().revision,
                        )
                )
                requested.get(10, TimeUnit.SECONDS)?.get(10, TimeUnit.SECONDS)
                if (lost)
                    waitFor("Accepted native samples during pending start") {
                        onOwner {
                            (field("session").get(service) as RunSession).totalPointCount > 0
                        }
                    }
                val accepted =
                    if (lost)
                        onOwner {
                            (field("session").get(service) as RunSession).let {
                                it.totalPointCount to it.distance
                            }
                        }
                    else null
                held.setException(IllegalStateException("Synthetic start response failure"))
                waitFor("Start response handled") { !RecordingBus.mutable.value.busy }
                if (lost) {
                    assertEquals(
                        "A started exercise must retain its recording",
                        id,
                        RecordingBus.mutable.value.id,
                    )
                    waitFor("Recoverable uncertain start") {
                        RecordingBus.mutable.value.paused &&
                            ArchiveProvider.get(context)
                                .database
                                .recordings()
                                .run(id!!)
                                ?.pointCount
                                ?.let { it > 0 } == true
                    }
                    restore?.invoke()
                    service.command("finish")
                    waitFor("Recovered run saved") { RecordingBus.mutable.value.id == null }
                    val saved =
                        requireNotNull(ArchiveProvider.get(context).database.recordings().run(id!!))
                    assertEquals("saved", saved.state)
                    assertTrue(saved.pointCount >= requireNotNull(accepted).first)
                    assertTrue(saved.distance >= accepted.second)
                } else {
                    waitFor("Rejected start service stops") { RunService.current == null }
                    assertNull(RecordingBus.mutable.value.id)
                    assertNull(ArchiveProvider.get(context).database.recordings().run(id!!))
                }
                assertEquals(
                    ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS,
                    client
                        .getCurrentExerciseInfoAsync()
                        .get(10, TimeUnit.SECONDS)
                        .exerciseTrackedStatus,
                )
                File(context.filesDir, "platform-probe")
                    .apply { mkdirs() }
                    .resolve("start-${if (lost) "lost" else "rejected"}.json")
                    .writeText(
                        JSONObject()
                            .put("lostResponse", lost)
                            .put("passed", true)
                            .put("saved", lost)
                            .toString()
                    )
            }
        } finally {
            held.setException(IllegalStateException("Synthetic fixture cleanup"))
            restore?.invoke()
            if (id != null && RecordingBus.mutable.value.id == id) {
                RunService.current?.command("discard")
                waitFor("Synthetic recorder cleanup") { RecordingBus.mutable.value.id == null }
            }
            if (
                id != null &&
                    realClient
                        .getCurrentExerciseInfoAsync()
                        .get(10, TimeUnit.SECONDS)
                        .exerciseTrackedStatus == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            )
                realClient.endExerciseAsync().get(10, TimeUnit.SECONDS)
            id?.let { ArchiveProvider.get(context).delete(it) }
            if (id == null) context.stopService(Intent(context, RunService::class.java))
            if (previousPlan == null) plan.delete() else plan.writeBytes(previousPlan)
        }
    }
}
