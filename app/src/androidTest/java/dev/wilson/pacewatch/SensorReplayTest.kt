package dev.wilson.pacewatch

import androidx.health.services.client.data.*
import dev.wilson.pacewatch.domain.*
import dev.wilson.pacewatch.platform.ingestExerciseMetrics
import java.time.Duration
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SensorReplayTest {
    private val epoch = 1700000000000L
    private val boot = 10000L

    private fun time(second: Int) = Duration.ofMillis(boot + second * 1000L)

    private fun session(plan: WorkoutPlan? = null) =
        RunSession(
            epoch,
            "SYNTHETIC NATIVE REPLAY",
            plan = plan,
            biometrics = RunBiometrics(setOf("heart", "cadence"), retainHistory = false),
            retainHistory = false,
            timestamped = true,
        )

    private fun delta(second: Int) =
        IntervalDataPoint(DataType.DISTANCE, 3.0, time(second - 1), time(second))

    private fun speed(second: Int) = SampleDataPoint(DataType.SPEED, 3.0, time(second))

    private fun location(second: Int, accuracy: Double = 5.0) =
        SampleDataPoint(
            DataType.LOCATION,
            LocationData(40.0 + second * .00001, -88.0, 100.0, 0.0),
            time(second),
            accuracy = LocationAccuracy(accuracy),
        )

    private fun total(second: Int, meters: Double) =
        CumulativeDataPoint(
            DataType.DISTANCE_TOTAL,
            meters,
            Instant.ofEpochMilli(epoch),
            Instant.ofEpochMilli(epoch + second * 1000L),
        )

    private fun apply(s: RunSession, second: Int, points: List<DataPoint<*>>): Boolean =
        ingestExerciseMetrics(s, DataPointContainer(points), epoch + second * 1000L) {
            epoch + it.toMillis() - boot
        }

    @Test
    fun verticalAccuracyAndSpikesAreHandledThroughTheSdkAdapterAndSave() {
        val s = session()
        val heights = listOf(100.0, 101.0, 1000.0, 100.0, 101.0)
        heights.forEachIndexed { index, height ->
            val second = index + 1
            val error = if (second == 2) Double.MAX_VALUE else 1.0
            val fix =
                SampleDataPoint(
                    DataType.LOCATION,
                    LocationData(40.0 + second * .00001, -88.0, height, 0.0),
                    time(second),
                    accuracy = LocationAccuracy(5.0, error),
                )
            assertTrue(apply(s, second, listOf(delta(second), speed(second), fix)))
        }
        assertEquals(15.0, s.distance, 0.0)
        assertEquals(3.0, s.speed, 0.0)
        assertEquals(5, s.points.length())
        s.finish(epoch + 5000)
        val folder =
            java.io.File(
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                    .targetContext
                    .cacheDir,
                "vertical-quality-" + java.util.UUID.randomUUID(),
            )
        try {
            dev.wilson.pacewatch.data.RecordingFiles(folder).save(s, epoch + 5000, 1.0, .9)
            val workout =
                JSONObject(java.io.File(folder, "outbox/" + s.id + ".json").readText())
                    .getJSONObject("workout")
            val points = workout.getJSONArray("waypoints")
            for (i in 0..4) assertEquals(i != 1 && i != 2, points.getJSONObject(i).has("elevation"))
            assertEquals(101.0, workout.getJSONObject("summary").getDouble("maxElevation"), 0.0)
            assertEquals(0.0, workout.getJSONObject("summary").getDouble("totalElevationGain"), 0.0)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun nativeElevationGainIsRequestedAndReplacesGpsNoiseWithoutDoubleCounting() {
        val supported = setOf<DataType<*, *>>(DataType.ELEVATION_GAIN_TOTAL)
        assertEquals(supported, dev.wilson.pacewatch.platform.recordingDataTypes(supported, false))
        assertFalse(
            DataType.ELEVATION_GAIN_TOTAL in
                dev.wilson.pacewatch.platform.recordingDataTypes(emptySet(), true)
        )
        val s = session()
        fun gain(second: Int, value: Double) =
            CumulativeDataPoint(
                DataType.ELEVATION_GAIN_TOTAL,
                value,
                Instant.ofEpochMilli(epoch),
                Instant.ofEpochMilli(epoch + second * 1000L),
            )
        assertTrue(apply(s, 1, listOf(delta(1), speed(1), location(1), gain(1, 12.0))))
        assertEquals(12.0, s.climb, 0.0)
        val noisyAltitude =
            SampleDataPoint(
                DataType.LOCATION,
                LocationData(40.00002, -88.0, 150.0, 0.0),
                time(2),
                accuracy = LocationAccuracy(5.0),
            )
        assertTrue(apply(s, 2, listOf(delta(2), speed(2), noisyAltitude, gain(2, 12.0))))
        assertTrue(apply(s, 3, listOf(gain(3, 9.0))))
        assertEquals(12.0, s.climb, 0.0)
        assertTrue(apply(s, 4, listOf(gain(4, 15.0))))
        assertEquals(15.0, s.climb, 0.0)
        s.pause(epoch + 4000)
        s.finish(epoch + 4000)
        val folder =
            java.io.File(
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                    .targetContext
                    .cacheDir,
                "elevation-" + java.util.UUID.randomUUID(),
            )
        try {
            dev.wilson.pacewatch.data.RecordingFiles(folder).save(s, epoch + 4000, 1.0, .9)
            val metrics = JSONObject(java.io.File(folder, "metrics/" + s.id + ".json").readText())
            assertEquals(15.0, metrics.getDouble("nativeElevationGainMeters"), 0.0)
            val recorded = JSONObject(java.io.File(folder, "outbox/" + s.id + ".json").readText())
            assertEquals(
                15.0,
                recorded
                    .getJSONObject("workout")
                    .getJSONObject("summary")
                    .getDouble("totalElevationGain"),
                0.0,
            )
        } finally {
            folder.deleteRecursively()
        }
        assertFalse(apply(s, 5, listOf(gain(5, 99.0))))
        assertEquals(15.0, s.climb, 0.0)
    }

    @Test
    fun outOfOrderNativeBatchesHaveIndependentDistancePaceAndEpochExpectations() {
        val s = session()
        val points =
            (1..3).flatMap { listOf(delta(it), speed(it), location(it)) }.reversed() + total(3, 9.0)
        assertTrue(apply(s, 3, points))
        assertEquals(9.0, s.distance, 0.0)
        assertEquals(3.0, s.currentPace.speedAt(epoch + 3000)!!, 0.0)
        assertEquals(3, s.points.length())
        for (i in 0..2) {
            val p = s.points.getJSONObject(i)
            assertEquals(epoch + (i + 1) * 1000L, p.getLong("timestamp"))
            assertEquals((i + 1) * 3.0, p.getDouble("distance"), 0.0)
            assertEquals(3.0, p.getDouble("speed"), 0.0)
        }
    }

    @Test
    fun missingLocationAccuracyKeepsDistanceAndPaceWithoutInventingRouteQuality() {
        val s = session()
        val unknown =
            (1..3).flatMap { second ->
                listOf(
                    delta(second),
                    speed(second),
                    SampleDataPoint(
                        DataType.LOCATION,
                        LocationData(40.0 + second * .00001, -88.0, 100.0, 0.0),
                        time(second),
                    ),
                )
            }
        assertTrue(apply(s, 3, unknown))
        assertEquals("Unknown accuracy must not be fabricated", 0, s.points.length())
        assertEquals(9.0, s.distance, 0.0)
        assertEquals(3.0, s.currentPace.speedAt(epoch + 3000)!!, 0.0)
        assertTrue(apply(s, 4, listOf(delta(4), speed(4), location(4))))
        assertEquals("A later qualified fix is still accepted", 1, s.points.length())
        val point = s.points.getJSONObject(0)
        assertEquals(epoch + 4000, point.getLong("timestamp"))
        assertEquals(12.0, point.getDouble("distance"), 0.0)
        assertEquals(5.0, point.getDouble("accuracy"), 0.0)
    }

    @Test
    fun delayedGpsAndDuplicateBatchesDoNotInventOrDuplicateSamples() {
        val s = session()
        assertTrue(apply(s, 3, (1..3).map { location(it) } + location(4, 99.0)))
        assertEquals(0, s.points.length())
        val metrics =
            (1..3).flatMap { listOf(delta(it), speed(it)) } +
                listOf(
                    SampleDataPoint(DataType.HEART_RATE_BPM, 145.0, time(3)),
                    SampleDataPoint(DataType.STEPS_PER_MINUTE, 170L, time(3)),
                    SampleDataPoint(DataType.HEART_RATE_BPM, Double.NaN, time(4)),
                )
        assertTrue(apply(s, 3, metrics))
        assertTrue(apply(s, 4, metrics))
        assertEquals(3, s.points.length())
        assertEquals(1, s.hearts.length())
        assertEquals(1, s.biometrics.totalCadenceCount)
        assertEquals(9.0, s.distance, 0.0)
        assertEquals(3.0, s.currentPace.speedAt(epoch + 8000)!!, 0.0)
        assertNull(s.currentPace.speedAt(epoch + 8001))
    }

    @Test
    fun mixedSectionsExcludeTheExplicitPauseAcrossNativeTimestampConversion() {
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Replay","steps":[{"title":"Timed","seconds":2},{"title":"Distance","meters":6}]}"""
                )
            )
        val s = session(plan)
        assertTrue(apply(s, 2, (1..2).flatMap { listOf(delta(it), speed(it), location(it)) }))
        s.advanceStep(epoch + 2000)
        assertEquals(1, s.stepIndex)
        s.pause(epoch + 2000)
        s.resume(epoch + 12000)
        assertTrue(
            apply(
                s,
                14,
                (13..14).flatMap { listOf(delta(it), speed(it), location(it)) } + total(14, 12.0),
            )
        )
        s.advanceStep(epoch + 14000)
        assertEquals(2, s.stepIndex)
        assertEquals(4000L, s.moving(epoch + 14000))
        assertEquals(12.0, s.distance, 0.0)
        assertEquals(2, s.laps.length())
        for (i in 0..1) {
            assertEquals(2000L, s.laps.getJSONObject(i).getLong("movingTime"))
            assertEquals(6.0, s.laps.getJSONObject(i).getDouble("distance"), 0.0)
        }
    }

    @Test
    fun wideMetricGapDropsUnmatchedGpsWithoutInventingPaceOrBlockingRecovery() {
        val s = session()
        assertTrue(apply(s, 1, listOf(delta(1), speed(1), location(1))))
        assertTrue(apply(s, 30, listOf(location(30))))
        assertNull(s.currentPace.speedAt(epoch + 30000))
        assertEquals(1, s.points.length())
        assertTrue(apply(s, 60, listOf(total(60, 180.0), speed(60), location(60))))
        assertEquals(2, s.points.length())
        assertEquals(1, s.droppedRouteSamples)
        assertEquals(180.0, s.distance, 0.0)
        assertEquals(3.0, s.currentPace.speedAt(epoch + 60000)!!, 0.0)
        assertEquals(epoch + 60000, s.points.getJSONObject(1).getLong("timestamp"))
        assertEquals(180.0, s.points.getJSONObject(1).getDouble("distance"), 0.0)
    }

    @Test
    fun geographicJumpDoesNotBecomeNativeDistanceOrPace() {
        val s = session()
        assertTrue(apply(s, 1, listOf(delta(1), speed(1), location(1))))
        val jumped =
            SampleDataPoint(
                DataType.LOCATION,
                LocationData(41.0, -88.0, 100.0, 0.0),
                time(2),
                accuracy = LocationAccuracy(5.0),
            )
        assertTrue(apply(s, 2, listOf(delta(2), speed(2), jumped)))
        assertEquals(6.0, s.distance, 0.0)
        assertEquals(3.0, s.currentPace.speedAt(epoch + 2000)!!, 0.0)
        assertEquals(1, s.points.length())
        assertEquals(1, s.droppedRouteSamples)
        assertTrue(apply(s, 3, listOf(delta(3), speed(3), location(3))))
        assertEquals(2, s.points.length())
        assertEquals(9.0, s.points.getJSONObject(1).getDouble("distance"), 0.0)
    }

    @Test
    fun oversizedNativeBatchStopsBeforeApplyingItsCumulativeDistance() {
        val s = session()
        val points =
            (1..2048).map { SampleDataPoint(DataType.HEART_RATE_BPM, 145.0, time(it)) } +
                total(2048, 9000.0)
        assertFalse(apply(s, 2048, points))
        assertTrue(s.bufferLimitReached)
        assertTrue(s.ended)
        assertEquals(0.0, s.distance, 0.0)
        assertEquals(0, s.hearts.length())
        assertFalse(apply(s, 2049, listOf(total(2049, 9999.0))))
        assertEquals(0.0, s.distance, 0.0)
    }
}
