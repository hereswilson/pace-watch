package dev.wilson.pacewatch

import android.os.SystemClock
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.*
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.domain.RunSession
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Bounded native-provider diagnostic; no persistence, network or real account. */
@PlatformProbe
class LegacyLocationProbe {
    @Test
    fun inspectNativeLocationsThroughProductionAdapter() {
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val client = HealthServices.getClient(context).exerciseClient
        check(RunService.current == null && RecordingBus.mutable.value.id == null)
        check(
            client.getCurrentExerciseInfoAsync().get(10, TimeUnit.SECONDS).exerciseTrackedStatus ==
                ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
        )
        val updates = LinkedBlockingQueue<ExerciseUpdate>(60)
        val executor = Executors.newSingleThreadExecutor()
        val callback =
            object : ExerciseUpdateCallback {
                override fun onRegistered() {}

                override fun onRegistrationFailed(throwable: Throwable) {
                    throw AssertionError(throwable)
                }

                override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                    check(updates.offer(update))
                }

                override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) {}

                override fun onAvailabilityChanged(
                    dataType: DataType<*, *>,
                    availability: Availability,
                ) {}
            }
        var started = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val supported =
                    client
                        .getCapabilitiesAsync()
                        .get(10, TimeUnit.SECONDS)
                        .getExerciseTypeCapabilities(ExerciseType.RUNNING)
                        .supportedDataTypes
                val types = recordingDataTypes(supported, true)
                client.setUpdateCallback(executor, callback)
                val start = System.currentTimeMillis()
                val offset = start - SystemClock.elapsedRealtime()
                val session = RunSession(start, "SYNTHETIC location inspection", timestamped = true)
                client
                    .startExerciseAsync(
                        ExerciseConfig(
                            ExerciseType.RUNNING,
                            types,
                            isAutoPauseAndResumeEnabled = false,
                            isGpsEnabled = true,
                        )
                    )
                    .get(10, TimeUnit.SECONDS)
                started = true
                val samples = JSONArray()
                val deadline = SystemClock.elapsedRealtime() + 20000
                var batches = 0
                while (SystemClock.elapsedRealtime() < deadline) {
                    val update = updates.poll(1, TimeUnit.SECONDS) ?: continue
                    batches++
                    update.latestMetrics.getData(DataType.LOCATION).forEach { point ->
                        val error =
                            (point.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters
                        samples.put(
                            JSONObject()
                                .put("latitudeFinite", point.value.latitude.isFinite())
                                .put("longitudeFinite", point.value.longitude.isFinite())
                                .put("altitudeFinite", point.value.altitude.isFinite())
                                .put(
                                    "accuracyType",
                                    point.accuracy?.javaClass?.simpleName ?: "missing",
                                )
                                .put(
                                    "horizontalError",
                                    error?.takeIf { it.isFinite() } ?: JSONObject.NULL,
                                )
                                .put(
                                    "relativeTimestampMs",
                                    offset + point.timeDurationFromBoot.toMillis() - start,
                                )
                        )
                    }
                    ingestExerciseMetrics(
                        session,
                        update.latestMetrics,
                        System.currentTimeMillis(),
                    ) {
                        offset + it.toMillis()
                    }
                }
                val report =
                    JSONObject()
                        .put("sdk", android.os.Build.VERSION.SDK_INT)
                        .put("requestedLocation", DataType.LOCATION in types)
                        .put("batches", batches)
                        .put("locations", samples)
                        .put("acceptedPoints", session.points.length())
                        .put("distance", session.distance)
                File(context.filesDir, "platform-probe")
                    .apply { mkdirs() }
                    .resolve("location-inspection.json")
                    .writeText(report.toString())
                assertTrue("Native updates must be observed", batches > 0)
                if (InstrumentationRegistry.getArguments().getString("unknownAccuracy") == "true") {
                    assertTrue("Native locations must actually arrive", samples.length() > 0)
                    repeat(samples.length()) { index ->
                        val sample = samples.getJSONObject(index)
                        assertEquals("missing", sample.getString("accuracyType"))
                        assertTrue(sample.isNull("horizontalError"))
                        assertTrue(sample.getBoolean("latitudeFinite"))
                        assertTrue(sample.getBoolean("longitudeFinite"))
                    }
                    assertEquals(
                        "Unknown accuracy cannot invent route quality",
                        0,
                        session.points.length(),
                    )
                    assertTrue("Native distance survives rejected locations", session.distance > 0)
                }
            }
        } finally {
            if (started) client.endExerciseAsync().get(10, TimeUnit.SECONDS)
            client.clearUpdateCallbackAsync(callback).get(10, TimeUnit.SECONDS)
            executor.shutdownNow()
        }
    }
}
