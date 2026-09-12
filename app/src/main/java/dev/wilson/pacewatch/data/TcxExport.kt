package dev.wilson.pacewatch.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.Xml
import java.io.Closeable
import java.io.File
import java.io.Writer
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/** Blocking, streaming export of a sealed canonical recording. Never changes the source. */
internal object TcxExport {
    private const val NS = "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
    private const val EXT = "http://www.garmin.com/xmlschemas/ActivityExtension/v2"

    private fun number(value: Double): Double {
        require(value.isFinite() && value >= 0)
        return value
    }

    private fun time(value: Long) = Instant.ofEpochMilli(value).toString()

    private fun JsonReader.field(name: String): Boolean {
        beginObject()
        while (hasNext()) {
            if (nextName() == name) return true
            skipValue()
        }
        endObject()
        return false
    }

    private fun JsonReader.value(depth: Int = 0): Any {
        require(depth <= 16) { "Recording structure is too deep" }
        return when (peek()) {
            JsonToken.BEGIN_OBJECT -> {
                beginObject()
                val result = JSONObject()
                while (hasNext()) {
                    require(result.length() < 20000)
                    result.put(nextName(), value(depth + 1))
                }
                endObject()
                result
            }
            JsonToken.BEGIN_ARRAY -> {
                beginArray()
                val result = JSONArray()
                while (hasNext()) {
                    require(result.length() < 20000)
                    result.put(value(depth + 1))
                }
                endArray()
                result
            }
            JsonToken.NUMBER -> nextString().let { it.toLongOrNull() ?: it.toDouble() }
            JsonToken.STRING -> nextString().also { require(it.length <= 16384) }
            JsonToken.BOOLEAN -> nextBoolean()
            JsonToken.NULL -> {
                nextNull()
                JSONObject.NULL
            }
            else -> error("Invalid recording value")
        }
    }

    internal fun header(
        file: File,
        checkCancelled: () -> Unit = {},
        countRoute: Boolean = false,
    ): JSONObject {
        require(file.length() in 1..134217728) { "Recording exceeds review/export limit" }
        return JsonReader(file.bufferedReader()).use { r ->
            require(r.field("workout")) { "Missing workout" }
            r.beginObject()
            val header = JSONObject()
            while (r.hasNext()) {
                checkCancelled()
                val key = r.nextName()
                if (key == "waypoints" && countRoute) {
                    var count = 0
                    r.beginArray()
                    while (r.hasNext()) {
                        checkCancelled()
                        require(++count <= 1_000_000)
                        r.skipValue()
                    }
                    r.endArray()
                    header.put("routeCount", count)
                } else if (key in setOf("summary", "laps", "events", "name", "id"))
                    header.put(key, r.value())
                else r.skipValue()
            }
            r.endObject()
            header
        }
    }

    /**
     * Two independently closed forward cursors merge exact GPS/HR timestamps, with no resampling.
     */
    private class Samples(file: File, field: String, private val route: Boolean) : Closeable {
        private val reader = JsonReader(file.bufferedReader())
        private var previous = -1L
        var next: Any? = null
            private set

        var at = Long.MAX_VALUE
            private set

        init {
            try {
                require(reader.field("workout") && reader.field(field)) {
                    "Missing recording samples"
                }
                reader.beginArray()
                advance()
            } catch (e: Exception) {
                reader.close()
                throw e
            }
        }

        fun advance() {
            if (!reader.hasNext()) {
                next = null
                at = Long.MAX_VALUE
                return
            }
            next = reader.value()
            at =
                if (route) (next as JSONObject).getLong("timestamp")
                else (next as JSONArray).getLong(0)
            require(at > previous) { "Recording samples are not ordered" }
            previous = at
        }

        override fun close() = reader.close()
    }

    fun write(
        source: File,
        output: Writer,
        checkCancelled: () -> Unit = {},
        automaticReport: JSONObject? = null,
    ) {
        checkCancelled()
        require(source.length() in 1..134217728) { "Recording exceeds export limit" }
        val header = header(source)
        val summary = header.getJSONObject("summary")
        require(!summary.isNull("endTimestamp")) {
            "Finish or recover the recording before exporting"
        }
        val start = summary.getLong("startTimestamp")
        val end = summary.getLong("endTimestamp")
        val moving = summary.getLong("movingTime")
        val distance = number(summary.getDouble("distance"))
        require(start >= 0 && end >= start && moving in 0..(end - start))
        val sourceLaps = automaticTcxLaps(summary, automaticReport) ?: header.getJSONArray("laps")
        val laps =
            if (sourceLaps.length() == 0)
                listOf(
                    JSONObject()
                        .put("startTimestamp", start)
                        .put("totalTime", end - start)
                        .put("movingTime", moving)
                        .put("distance", distance)
                )
            else (0 until sourceLaps.length()).map { sourceLaps.getJSONObject(it) }
        var lapEnd = start
        var totalMoving = 0L
        var totalDistance = 0.0
        for (lap in laps) {
            val from = lap.getLong("startTimestamp")
            val elapsed = lap.getLong("totalTime")
            val active = lap.getLong("movingTime")
            require(
                from == lapEnd && elapsed >= 0 && elapsed <= end - from && active in 0..elapsed
            ) {
                "Invalid lap boundaries"
            }
            lapEnd = from + elapsed
            totalMoving += active
            totalDistance += number(lap.getDouble("distance"))
        }
        require(totalMoving == moving && kotlin.math.abs(totalDistance - distance) < .01) {
            "Lap totals do not match recording"
        }
        val events = header.getJSONArray("events")
        var previous = start
        var active = true
        for (i in 0 until events.length()) {
            val event = events.getJSONArray(i)
            val at = event.getLong(0)
            val state = event.getInt(1)
            require(at in previous..end && state == if (active) 0 else 1) {
                "Invalid pause timeline"
            }
            previous = at
            active = !active
        }
        val xml = Xml.newSerializer()
        xml.setOutput(output)
        xml.startDocument("UTF-8", true)
        xml.setPrefix("", NS)
        xml.setPrefix("ae", EXT)
        fun open(name: String) {
            xml.startTag(NS, name)
        }
        fun close(name: String) {
            xml.endTag(NS, name)
        }
        fun text(name: String, value: Any) {
            open(name)
            xml.text(value.toString())
            close(name)
        }
        open("TrainingCenterDatabase")
        open("Activities")
        open("Activity")
        xml.attribute(null, "Sport", "Running")
        text("Id", time(start))
        Samples(source, "waypoints", true).use { gps ->
            Samples(source, "hkHeartRate", false).use { hr ->
                var eventIndex = 0
                var lastGps: Long? = null
                var lastDistance = 0.0
                for ((index, lap) in laps.withIndex()) {
                    val from = lap.getLong("startTimestamp")
                    val until =
                        if (index < laps.lastIndex) laps[index + 1].getLong("startTimestamp")
                        else end
                    open("Lap")
                    xml.attribute(null, "StartTime", time(from))
                    text("TotalTimeSeconds", lap.getLong("movingTime") / 1000.0)
                    text("DistanceMeters", lap.getDouble("distance"))
                    // TCX requires calories and trigger even though the old recording contract has
                    // neither per lap.
                    text("Calories", 0)
                    text("Intensity", "Active")
                    text("TriggerMethod", lap.optString("trigger", "Manual"))
                    var track = false
                    while (gps.next != null || hr.next != null) {
                        checkCancelled()
                        val at = minOf(gps.at, hr.at)
                        require(at in start..end) { "Sample outside recording" }
                        if (index < laps.lastIndex && at >= until) break
                        val point = (gps.next as? JSONObject)?.takeIf { gps.at == at }
                        val heart = (hr.next as? JSONArray)?.takeIf { hr.at == at }
                        val priorEvent = eventIndex
                        while (
                            eventIndex < events.length() &&
                                events.getJSONArray(eventIndex).getLong(0) <= at
                        ) eventIndex++
                        val gap = point != null && lastGps?.let { at - it > 15000 } == true
                        if (track && (priorEvent != eventIndex || gap)) {
                            close("Track")
                            track = false
                        }
                        if (!track) {
                            open("Track")
                            track = true
                        }
                        open("Trackpoint")
                        text("Time", time(at))
                        if (point != null) {
                            val lat = point.getDouble("latitude")
                            val lon = point.getDouble("longitude")
                            val elevation =
                                if (point.isNull("elevation")) null
                                else
                                    point.getDouble("elevation").takeUnless {
                                        it == Double.MAX_VALUE
                                    }
                            require(
                                lat.isFinite() &&
                                    lat in -90.0..90.0 &&
                                    lon.isFinite() &&
                                    lon in -180.0..180.0 &&
                                    (elevation == null || elevation.isFinite())
                            )
                            val meters = number(point.getDouble("distance"))
                            require(meters >= lastDistance && meters <= distance + .01)
                            lastDistance = meters
                            open("Position")
                            text("LatitudeDegrees", lat)
                            text("LongitudeDegrees", if (lon == 180.0) -180.0 else lon)
                            close("Position")
                            elevation?.let { text("AltitudeMeters", it) }
                            text("DistanceMeters", meters)
                            lastGps = at
                        }
                        if (heart != null) {
                            val bpm = heart.getInt(1)
                            require(bpm in 25..250)
                            open("HeartRateBpm")
                            text("Value", bpm)
                            close("HeartRateBpm")
                        }
                        if (point != null) {
                            open("Extensions")
                            xml.startTag(EXT, "TPX")
                            xml.startTag(EXT, "Speed")
                            xml.text(number(point.getDouble("speed")).toString())
                            xml.endTag(EXT, "Speed")
                            xml.endTag(EXT, "TPX")
                            close("Extensions")
                        }
                        close("Trackpoint")
                        if (point != null) gps.advance()
                        if (heart != null) hr.advance()
                    }
                    if (track) close("Track")
                    text(
                        "Notes",
                        if (automaticReport != null)
                            "Automatic distance split or explicit final remainder. Lap elapsed ${lap.getLong("totalTime")/1000.0}s; moving ${lap.getLong("movingTime")/1000.0}s. Crossing times interpolate recorded distance over moving time. Calories unavailable (required TCX value 0)."
                        else
                            "Calories unavailable (required TCX value 0). Trigger method not recorded (TCX Manual placeholder).",
                    )
                    close("Lap")
                }
                require(gps.next == null && hr.next == null)
            }
        }
        text(
            "Notes",
            "${header.optString("name","Run")} | Pace Watch ${header.optString("id")} | Elapsed ${(end-start)/1000.0}s; moving ${moving/1000.0}s. Tracks split at pause/resume and GPS gaps over 15s. ${if(automaticReport!=null)"TCX laps are automatic distance splits with a final remainder when needed. Original recording.json retains section/manual laps; metrics.json retains the automatic split report." else "Original JSON retains the full recording contract."}",
        )
        close("Activity")
        close("Activities")
        close("TrainingCenterDatabase")
        xml.endDocument()
        xml.flush()
    }
}
