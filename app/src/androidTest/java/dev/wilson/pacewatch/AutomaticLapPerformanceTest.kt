package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import dev.wilson.pacewatch.platform.RecorderThread
import kotlinx.coroutines.*
import org.json.*
import org.junit.*
import org.junit.Assert.*

@Diagnostic
class AutomaticLapPerformanceTest {
    @Test
    fun recordingOwnerDiagnostic() =
        runBlocking<Unit> {
            Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
            val owner = RecorderThread()
            try {
                val rows =
                    withContext(owner.dispatcher) {
                        owner.checkOwner()
                        val rows = JSONArray()
                        for (enabled in listOf(false, true)) for (pauses in listOf(0, 100)) {
                            val measured = mutableListOf<Double>()
                            repeat(4) { round ->
                                val run =
                                    RunSession(
                                        1000,
                                        "AUTO LAP BENCH",
                                        retainHistory = false,
                                        timestamped = true,
                                        autoLapMeters = if (enabled) 1000.0 else null,
                                    )
                                repeat(pauses) { i ->
                                    run.pause(2000 + i * 3000L)
                                    run.resume(3000 + i * 3000L)
                                }
                                val base = 5000 + pauses * 3000L
                                val nanos =
                                    kotlin.system.measureNanoTime {
                                        repeat(3000) { i ->
                                            val at = base + i * 1000L
                                            run.metricsAt(at, i * 3.0, 3.0)
                                            run.advanceStep(at)
                                            if (i % 5 == 0) run.metricsReport(at)
                                        }
                                    }
                                if (enabled) assertEquals(8, run.automaticLaps!!.completed.size)
                                if (round > 0) measured.add(nanos / 3000.0 / 1000.0)
                            }
                            rows.put(
                                JSONObject()
                                    .put("enabled", enabled)
                                    .put("pausePairs", pauses)
                                    .put("medianMicrosecondsPerTick", measured.sorted()[1])
                                    .put("ticks", 3000)
                            )
                        }
                        rows
                    }
                java.io
                    .File(
                        InstrumentationRegistry.getInstrumentation().targetContext.filesDir,
                        "auto-lap-benchmark.json",
                    )
                    .writeText(rows.toString())
            } finally {
                owner.close()
            }
        }
}
