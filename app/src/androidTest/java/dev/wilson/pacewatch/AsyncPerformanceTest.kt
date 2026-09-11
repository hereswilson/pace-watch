package dev.wilson.pacewatch

import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import dev.wilson.pacewatch.platform.RecorderThread
import kotlin.system.measureNanoTime
import kotlinx.coroutines.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class AsyncPerformanceTest {
    @Diagnostic
    @Test
    fun mainThreadStressDiagnostic() {
        val rows = JSONArray()
        for (count in listOf(5, 300, 1800)) {
            val s =
                RunSession(
                    1000,
                    "ASYNC FIXTURE",
                    biometrics = RunBiometrics(setOf("heart", "cadence"), retainHistory = false),
                    retainHistory = false,
                    timestamped = true,
                )
            var batchMs = 0.0
            var captureMs = 0.0
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                batchMs =
                    measureNanoTime {
                        for (i in 1..count) {
                            val at = 1000L + i * 1000
                            s.metricsAt(at, i * 3.0, 3.0)
                            s.hr(at, 145.0)
                            s.biometrics.sample(s.biometrics.cadence, at, 170.0)
                            s.location(at, 40.0 + i * .000001, -88.0, 200.0, 5.0)
                        }
                        s.advanceStep(1000L + count * 1000)
                    } / 1e6
                captureMs =
                    measureNanoTime { RecordingJournal(s).capture(1000L + count * 1000, 1.0, .9) } /
                        1e6
            }
            rows.put(
                JSONObject()
                    .put("samplesPerMetric", count)
                    .put("mainBatchMs", batchMs)
                    .put("mainCaptureMs", captureMs)
            )
        }
        android.util.Log.i("PaceAsyncBenchmark", rows.toString())
    }

    @Test
    fun recorderOwnerKeepsBacklogWorkOffMainAndCommandsOrdered() =
        runBlocking<Unit> {
            val owner = RecorderThread()
            try {
                val order = mutableListOf<Int>()
                val jobs =
                    (0 until 50).map { i ->
                        launch(owner.dispatcher) {
                            owner.checkOwner()
                            assertNotSame(Looper.getMainLooper(), Looper.myLooper())
                            order.add(i)
                        }
                    }
                jobs.joinAll()
                assertEquals((0 until 50).toList(), order)
                val result =
                    withContext(owner.dispatcher) {
                        owner.checkOwner()
                        val s =
                            RunSession(
                                1000,
                                "OWNER STRESS",
                                biometrics =
                                    RunBiometrics(setOf("heart", "cadence"), retainHistory = false),
                                retainHistory = false,
                                timestamped = true,
                            )
                        val batch =
                            measureNanoTime {
                                for (i in 1..1800) {
                                    val at = 1000L + i * 1000
                                    s.metricsAt(at, i * 3.0, 3.0)
                                    s.hr(at, 145.0)
                                    s.biometrics.sample(s.biometrics.cadence, at, 170.0)
                                    s.location(at, 40.0 + i * .000001, -88.0, 200.0, 5.0)
                                }
                                s.advanceStep(1801000)
                            } / 1e6
                        val capture =
                            measureNanoTime { RecordingJournal(s).capture(1801000, 1.0, .9) } / 1e6
                        JSONObject()
                            .put("ownerBatchMs", batch)
                            .put("ownerCaptureMs", capture)
                            .put("offMain", Looper.myLooper() != Looper.getMainLooper())
                    }
                android.util.Log.i("PaceAsyncOwner", result.toString())
            } finally {
                owner.close()
            }
        }

    @Test
    fun shutdownWaitsForCancelledChildCleanupOnOwner() =
        runBlocking<Unit> {
            val owner = RecorderThread()
            val root = SupervisorJob()
            val scope = CoroutineScope(root + owner.dispatcher)
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val order = mutableListOf<String>()
            scope.launch {
                try {
                    entered.complete(Unit)
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        release.await()
                        owner.checkOwner()
                        order.add("child")
                    }
                }
            }
            entered.await()
            val stopped =
                owner.shutdown(root) {
                    owner.checkOwner()
                    order.add("cleanup")
                }
            assertFalse(stopped.isCompleted)
            release.complete(Unit)
            withTimeout(3000) { stopped.join() }
            assertEquals(listOf("child", "cleanup"), order)
        }
}
