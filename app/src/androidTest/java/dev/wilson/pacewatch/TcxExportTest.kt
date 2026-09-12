package dev.wilson.pacewatch

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.io.File
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TcxExportTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var root: File

    @Before
    fun setup() {
        root = File(context.cacheDir, "tcx-test").apply { mkdirs() }
    }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    private fun export(s: RunSession): String {
        val source = File(root, "source.json")
        source.writeText(s.envelope(s.endTime!!, 1.0, .9).toString())
        return StringWriter().also { TcxExport.write(source, it) }.toString()
    }

    private fun parse(xml: String) =
        DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(xml.byteInputStream())

    @Test
    fun missingAndLegacyUnavailableAltitudePreservePositionAndSourceBytes() {
        val s = RunSession(1000, "SYNTHETIC")
        s.metrics(3.0, 3.0)
        s.location(2000, 40.0, -88.0, 100.0, 5.0, 1.0)
        s.metrics(6.0, 3.0)
        s.location(3000, 40.00001, -88.0, 102.0, 5.0, 1.0)
        s.finish(3000)
        for (missing in listOf(JSONObject.NULL, Double.MAX_VALUE)) {
            val json = s.envelope(3000, 1.0, .9)
            json
                .getJSONObject("workout")
                .getJSONArray("waypoints")
                .getJSONObject(0)
                .put("elevation", missing)
            val source = File(root, "missing-altitude.json")
            source.writeText(json.toString())
            val original = source.readBytes()
            val xml = StringWriter().also { TcxExport.write(source, it) }.toString()
            assertArrayEquals(original, source.readBytes())
            val doc = parse(xml)
            assertEquals(2, doc.getElementsByTagName("Position").length)
            assertEquals(1, doc.getElementsByTagName("AltitudeMeters").length)
            assertEquals("102.0", doc.getElementsByTagName("AltitudeMeters").item(0).textContent)
            val trackpoints = doc.getElementsByTagName("Trackpoint")
            assertEquals(2, trackpoints.length)
            for (index in 0..1) {
                val point = trackpoints.item(index) as org.w3c.dom.Element
                assertEquals(1, point.getElementsByTagName("Position").length)
                assertEquals(index, point.getElementsByTagName("AltitudeMeters").length)
                assertEquals(
                    (3.0 * (index + 1)).toString(),
                    point.getElementsByTagName("DistanceMeters").item(0).textContent,
                )
            }
        }
    }

    @Test
    fun rejectedGpsStillSavesSummarySplitsAndHeartRateWithoutInventingCoordinates() {
        val start = 1000000L
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"SYNTHETIC no accuracy","steps":[{"title":"First","seconds":3,"minSpeed":2.5,"maxSpeed":3.5},{"title":"Second","seconds":3,"minSpeed":2.5,"maxSpeed":3.5}]}"""
                )
            )
        val s = RunSession(start, "SYNTHETIC", plan = plan, timestamped = true)
        for (second in 1..6) {
            val boot = java.time.Duration.ofMillis(10000L + second * 1000L)
            val points =
                listOf(
                    androidx.health.services.client.data.IntervalDataPoint(
                        androidx.health.services.client.data.DataType.DISTANCE,
                        3.0,
                        boot.minusSeconds(1),
                        boot,
                    ),
                    androidx.health.services.client.data.SampleDataPoint(
                        androidx.health.services.client.data.DataType.SPEED,
                        3.0,
                        boot,
                    ),
                    androidx.health.services.client.data.SampleDataPoint(
                        androidx.health.services.client.data.DataType.HEART_RATE_BPM,
                        140.0,
                        boot,
                    ),
                    androidx.health.services.client.data.SampleDataPoint(
                        androidx.health.services.client.data.DataType.LOCATION,
                        androidx.health.services.client.data.LocationData(40.0, -88.0, 100.0, 0.0),
                        boot,
                    ),
                )
            assertTrue(
                dev.wilson.pacewatch.platform.ingestExerciseMetrics(
                    s,
                    androidx.health.services.client.data.DataPointContainer(points),
                    start + second * 1000L,
                ) {
                    start + it.toMillis() - 10000L
                }
            )
            s.advanceStep(start + second * 1000L)
        }
        s.finish(start + 6000L)
        val files = RecordingFiles(root)
        files.save(s, start + 6000L, 1.0, .9)
        val saved = files.run(s.id)
        assertEquals(18.0, saved.distance, 0.0)
        assertEquals(6000L, saved.moving)
        assertEquals(3.0, saved.averageSpeed, 0.0)
        val review = files.review(s.id)
        assertEquals(listOf("First", "Second"), review.splits.map { it.title })
        for (split in review.splits) {
            assertEquals(9.0, split.distance, 0.0)
            assertEquals(3000L, split.moving)
            assertEquals(2.5, split.slow!!, 0.0)
            assertEquals(3.5, split.fast!!, 0.0)
        }
        val source = File(root, "outbox/${s.id}.json")
        val original = source.readBytes()
        val workout = JSONObject(source.readText()).getJSONObject("workout")
        assertEquals(0, workout.getJSONArray("waypoints").length())
        assertEquals(6, workout.getJSONArray("hkHeartRate").length())
        assertTrue(workout.getJSONObject("summary").isNull("startCoordinate"))
        assertTrue(workout.getJSONObject("summary").isNull("endCoordinate"))
        val route = files.route(s.id) {}
        assertTrue(route.points.isEmpty())
        assertTrue(route.notice.isNotBlank())
        val doc = parse(files.exportTcx(s.id).readText())
        assertEquals(2, doc.getElementsByTagName("Lap").length)
        assertEquals(6, doc.getElementsByTagName("HeartRateBpm").length)
        assertEquals(0, doc.getElementsByTagName("Position").length)
        assertEquals(
            listOf("9.0", "9.0"),
            (0..1).map {
                (doc.getElementsByTagName("Lap").item(it) as org.w3c.dom.Element)
                    .getElementsByTagName("DistanceMeters")
                    .item(0)
                    .textContent
            },
        )
        assertArrayEquals(original, source.readBytes())
    }

    @Test
    fun automaticBoundariesKeepOriginalGpsAndHeartSamples() {
        val s = RunSession(1000, "Automatic GPS TCX", timestamped = true, autoLapMeters = 1000.0)
        for (i in 0..5) {
            val at = 1000L + i * 150000
            s.metricsAt(at, i * 500.0, 10.0 / 3)
            s.location(at, 40.0 + i * .001, -88.0, 200.0, 5.0)
            s.hr(at, 140.0)
            s.advanceStep(at)
        }
        s.pause(751000)
        s.finish(761000)
        val files = RecordingFiles(root)
        files.save(s, 761000, 1.0, .9)
        val xml = files.exportTcx(s.id).readText()
        val doc = parse(xml)
        assertEquals(3, doc.getElementsByTagName("Lap").length)
        assertEquals(6, doc.getElementsByTagName("Trackpoint").length)
        assertEquals(6, doc.getElementsByTagName("Position").length)
        assertEquals(6, doc.getElementsByTagName("HeartRateBpm").length)
        assertEquals("1970-01-01T00:05:01Z", doc.getElementsByTagName("Time").item(2).textContent)
        File(context.filesDir, "automatic-gps-validation.tcx").writeText(xml)
    }

    @Test
    fun exactAutomaticBoundaryRetainsZeroDistancePausedTailInTcx() {
        val s = RunSession(1000, "Exact boundary TCX", timestamped = true, autoLapMeters = 1000.0)
        s.metricsAt(301000, 1000.0, 3.0)
        s.pause(301000)
        s.finish(311000)
        val files = RecordingFiles(root)
        files.save(s, 311000, 1.0, .9)
        val xml = files.exportTcx(s.id).readText()
        val doc = parse(xml)
        assertEquals(2, doc.getElementsByTagName("Lap").length)
        assertEquals("0.0", doc.getElementsByTagName("DistanceMeters").item(1).textContent)
        assertEquals("0.0", doc.getElementsByTagName("TotalTimeSeconds").item(1).textContent)
        assertTrue(xml.contains("Elapsed 310.0s; moving 300.0s"))
        assertTrue(xml.contains("Lap elapsed 10.0s; moving 0.0s"))
        File(context.filesDir, "automatic-tail-validation.tcx").writeText(xml)
    }

    @Test
    fun automaticDistanceSplitsExportWithoutReplacingOriginalSections() {
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Run","meters":5000}]}"""
                )
            )
        val s =
            RunSession(
                1000,
                "Automatic TCX",
                plan = plan,
                timestamped = true,
                autoLapMeters = 1000.0,
            )
        s.metricsAt(751000, 2500.0, 3.0)
        s.advanceStep(751000)
        s.pause(751000)
        s.finish(761000)
        val files = RecordingFiles(root)
        files.save(s, 761000, 1.0, .9)
        val original = File(root, "outbox/${s.id}.json").readText()
        val xml = files.exportTcx(s.id).readText()
        val doc = parse(xml)
        assertEquals(3, doc.getElementsByTagName("Lap").length)
        assertEquals(
            listOf("1000.0", "1000.0", "500.0"),
            (0..2).map {
                doc.getElementsByTagName("Lap").item(it).let { lap ->
                    (lap as org.w3c.dom.Element)
                        .getElementsByTagName("DistanceMeters")
                        .item(0)
                        .textContent
                }
            },
        )
        assertEquals("Distance", doc.getElementsByTagName("TriggerMethod").item(0).textContent)
        assertEquals("Manual", doc.getElementsByTagName("TriggerMethod").item(2).textContent)
        assertEquals(original, File(root, "outbox/${s.id}.json").readText())
        assertEquals(1, JSONObject(original).getJSONObject("workout").getJSONArray("laps").length())
        File(context.filesDir, "automatic-tcx-validation.tcx").writeText(xml)
        File(root, "metrics/${s.id}.json").writeText("invalid")
        try {
            files.exportTcx(s.id)
            fail("Invalid metrics accepted")
        } catch (_: Exception) {}
        assertEquals(xml, File(root, "exports/${s.id}.tcx").readText())
    }

    @Test
    fun preservesLapTotalsExactSamplesAndSeparatesPausesAndGpsGaps() {
        val s = RunSession(1000, "TCX test")
        fun point(at: Long, d: Double) {
            s.metrics(d, 2.0)
            s.location(at, 40.0, -88.0, 200.0, 5.0)
            s.hr(at, 140.0)
        }
        point(1000, 0.0)
        point(2000, 10.0)
        s.pause(3000)
        s.hr(3500, 145.0)
        s.resume(5000)
        point(6000, 20.0)
        s.lap(7000)
        point(8000, 30.0)
        point(30000, 40.0)
        s.finish(31000)
        val xml = export(s)
        val doc = parse(xml)
        fun nodes(name: String) =
            doc.getElementsByTagNameNS(
                "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2",
                name,
            )
        assertEquals(2, nodes("Lap").length)
        assertEquals("4.0", nodes("TotalTimeSeconds").item(0).textContent)
        assertEquals("24.0", nodes("TotalTimeSeconds").item(1).textContent)
        assertEquals(6, nodes("Trackpoint").length)
        assertEquals(5, nodes("Position").length)
        assertEquals(6, nodes("HeartRateBpm").length)
        assertEquals(5, nodes("Track").length)
        assertEquals("1970-01-01T00:00:03.500Z", nodes("Time").item(2).textContent)
        File(context.filesDir, "tcx-validation.tcx").writeText(xml)
    }

    @Test
    fun indoorAndEmptyRunsNeverInventCoordinates() {
        val s = RunSession(1000, "Indoor")
        s.metrics(100.0, 2.0)
        s.hr(2000, 130.0)
        s.finish(11000)
        val doc = parse(export(s))
        assertEquals(0, doc.getElementsByTagName("Position").length)
        assertEquals(1, doc.getElementsByTagName("HeartRateBpm").length)
        val empty = RunSession(1000, "Empty")
        empty.finish(1000)
        val zero = parse(export(empty))
        assertEquals(1, zero.getElementsByTagName("Lap").length)
        assertEquals(0, zero.getElementsByTagName("Track").length)
    }

    @Test
    fun failedAndCancelledExportsRetainSourceAndLastGoodFile() {
        val s = RunSession(1000, "Atomic")
        s.hr(2000, 140.0)
        s.finish(3000)
        val files = RecordingFiles(root)
        files.save(s, 3000, 1.0, .9)
        val target = files.exportTcx(s.id)
        val original = target.readText()
        try {
            files.exportTcx(s.id) { throw kotlinx.coroutines.CancellationException("test") }
            fail("Cancellation ignored")
        } catch (_: kotlinx.coroutines.CancellationException) {}
        assertEquals(original, target.readText())
        assertFalse(File(target.path + ".tmp").exists())
        File(root, "outbox/${s.id}.json").writeText("malformed")
        try {
            files.exportTcx(s.id)
            fail("Bad source accepted")
        } catch (_: Exception) {}
        assertEquals(original, target.readText())
        assertFalse(File(target.path + ".tmp").exists())
        files.removeExport(s.id)
        assertFalse(target.exists())
        try {
            files.exportTcx("../invalid")
            fail("Path traversal accepted")
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun longRunExportsStreamToDisk() {
        val results = org.json.JSONArray()
        for (minutes in listOf(15, 60, 180)) {
            val source = File(root, "long.json")
            val count = minutes * 60
            val end = 1000L + count * 1000
            android.util.JsonWriter(source.bufferedWriter()).use { w ->
                w.beginObject()
                    .name("workout")
                    .beginObject()
                    .name("id")
                    .value("long-test")
                    .name("name")
                    .value("Long <run> & test")
                w.name("summary")
                    .beginObject()
                    .name("startTimestamp")
                    .value(1000)
                    .name("endTimestamp")
                    .value(end)
                    .name("movingTime")
                    .value(end - 1000)
                    .name("distance")
                    .value(count * 3.0)
                    .endObject()
                w.name("laps").beginArray().endArray().name("events").beginArray().endArray()
                w.name("waypoints").beginArray()
                for (i in 0..count) w.beginObject()
                    .name("timestamp")
                    .value(1000L + i * 1000)
                    .name("latitude")
                    .value(40.0)
                    .name("longitude")
                    .value(-88.0)
                    .name("elevation")
                    .value(200.0)
                    .name("distance")
                    .value(i * 3.0)
                    .name("speed")
                    .value(3.0)
                    .endObject()
                w.endArray().name("hkHeartRate").beginArray()
                for (i in 0..count) w.beginArray().value(1000L + i * 1000).value(140).endArray()
                w.endArray().endObject().endObject()
            }
            val target = File(root, "long.tcx")
            val elapsed =
                kotlin.system.measureNanoTime {
                    target.bufferedWriter().use { TcxExport.write(source, it) }
                } / 1e6
            results.put(
                JSONObject()
                    .put("minutes", minutes)
                    .put("samples", count + 1)
                    .put("inputBytes", source.length())
                    .put("outputBytes", target.length())
                    .put("elapsedMs", elapsed)
            )
            assertTrue(target.length() > source.length())
        }
        File(context.filesDir, "tcx-performance.json").writeText(results.toString(2))
    }

    @Test
    fun refusesUnfinishedOrNonMonotonicRecordings() {
        val s = RunSession(1000, "Invalid")
        val source = File(root, "invalid.json")
        source.writeText(s.envelope(2000, 1.0, .9).toString())
        try {
            TcxExport.write(source, StringWriter())
            fail("Unfinished accepted")
        } catch (_: IllegalArgumentException) {}
        s.hr(2000, 140.0)
        s.hr(3000, 141.0)
        s.finish(4000)
        val json = s.envelope(4000, 1.0, .9)
        json.getJSONObject("workout").getJSONArray("hkHeartRate").getJSONArray(1).put(0, 1500)
        source.writeText(json.toString())
        try {
            TcxExport.write(source, StringWriter())
            fail("Unordered samples accepted")
        } catch (_: IllegalArgumentException) {}
    }
}
