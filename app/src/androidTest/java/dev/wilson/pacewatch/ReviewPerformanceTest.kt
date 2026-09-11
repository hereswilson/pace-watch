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
class ReviewPerformanceTest {
    @Test
    fun targetSnapshotCaptureIsBoundedOnRecorderOwner() =
        runBlocking<Unit> {
            Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
            val owner = RecorderThread()
            try {
                val report =
                    withContext(owner.dispatcher) {
                        owner.checkOwner()
                        val rows = JSONArray()
                        for (count in listOf(0, 300)) {
                            val plan =
                                if (count == 0) null
                                else
                                    WorkoutPlan(
                                        JSONObject()
                                            .put("version", 1)
                                            .put("title", "Long plan")
                                            .put(
                                                "steps",
                                                JSONArray()
                                                    .put(
                                                        JSONObject()
                                                            .put("repeat", 3)
                                                            .put(
                                                                "steps",
                                                                JSONArray().apply {
                                                                    repeat(100) {
                                                                        put(
                                                                            JSONObject()
                                                                                .put(
                                                                                    "title",
                                                                                    "Section $it",
                                                                                )
                                                                                .put("meters", 1000)
                                                                                .put("minSpeed", 3)
                                                                                .put("maxSpeed", 4)
                                                                        )
                                                                    }
                                                                },
                                                            )
                                                    ),
                                            )
                                    )
                            val s =
                                RunSession(1000, "REVIEW BENCH", plan = plan, retainHistory = false)
                            val times = mutableListOf<Double>()
                            var bytes = 0
                            repeat(4) { round ->
                                val nanos =
                                    kotlin.system.measureNanoTime {
                                        repeat(100) {
                                            bytes =
                                                s.metricsReport(2000).toString().toByteArray().size
                                        }
                                    }
                                if (round > 0) times.add(nanos / 100.0 / 1000.0)
                            }
                            assertEquals(
                                count,
                                s.metricsReport(2000)
                                    .getJSONObject("reviewPlan")
                                    .getJSONArray("sections")
                                    .length(),
                            )
                            rows.put(
                                JSONObject()
                                    .put("sections", count)
                                    .put("medianMicrosecondsPerCapture", times.sorted()[1])
                                    .put("bytes", bytes)
                            )
                        }
                        rows
                    }
                java.io
                    .File(
                        InstrumentationRegistry.getInstrumentation().targetContext.filesDir,
                        "review-capture-benchmark.json",
                    )
                    .writeText(report.toString())
            } finally {
                owner.close()
            }
        }
}
