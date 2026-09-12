package dev.wilson.pacewatch

import android.os.Debug
import android.util.JsonReader
import android.util.Xml
import dev.wilson.pacewatch.data.*
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.xmlpull.v1.XmlPullParser

/** Runs on IO, using only the caller's private replay database and cache directory. */
internal fun archivePerformance(
    archive: RecordingArchive,
    db: RecordingDatabase,
    root: File,
    run: RecordedRun,
): JSONObject {
    fun id(index: Int) = UUID.nameUUIDFromBytes("SYNTHETIC HISTORY $index".toByteArray()).toString()
    db.runInTransaction {
        repeat(10000) { index ->
            db.recordings()
                .insert(
                    run.copy(
                        id = id(index),
                        updatedAt = run.start + index,
                        title = "SYNTHETIC HISTORY $index",
                        pointCount = 0,
                        heartCount = 0,
                        cadenceCount = 0,
                    )
                )
        }
    }
    val pages = JSONArray()
    for (offset in listOf(0, 5000, 9951)) {
        repeat(5) {
            val start = System.nanoTime()
            val page = archive.history(offset, 50)
            val ms = (System.nanoTime() - start) / 1e6
            assertEquals(50, page.size)
            val expected =
                (offset until offset + 50).map { position ->
                    if (position == 0) run.id else id(10000 - position)
                }
            assertEquals("History ordering at offset $offset", expected, page.map { it.id })
            pages.put(JSONObject().put("offset", offset).put("milliseconds", ms))
        }
    }
    assertTrue(archive.history(10001, 50).isEmpty())
    fun allocated() = requireNotNull(Debug.getRuntimeStat("art.gc.bytes-allocated")).toLong()
    val jsonAllocationStart = allocated()
    val jsonStart = System.nanoTime()
    archive.recover(
        run.id
    ) // Rebuilds the real atomic JSON/metrics export from its saved database row.
    val jsonMs = (System.nanoTime() - jsonStart) / 1e6
    val jsonAllocated = allocated() - jsonAllocationStart
    val json = File(root, "outbox/${run.id}.json")
    val counts = mutableMapOf<String, Int>()
    JsonReader(json.bufferedReader()).use { reader ->
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() != "workout") reader.skipValue()
            else {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (key in setOf("waypoints", "hkHeartRate")) {
                        var count = 0
                        reader.beginArray()
                        while (reader.hasNext()) {
                            reader.skipValue()
                            count++
                        }
                        reader.endArray()
                        counts[key] = count
                    } else reader.skipValue()
                }
                reader.endObject()
            }
        }
        reader.endObject()
    }
    assertEquals(run.pointCount, counts["waypoints"])
    assertEquals(run.heartCount, counts["hkHeartRate"])
    val tcxAllocationStart = allocated()
    val tcxStart = System.nanoTime()
    val tcx = archive.exportTcx(run.id)
    val tcxMs = (System.nanoTime() - tcxStart) / 1e6
    val tcxAllocated = allocated() - tcxAllocationStart
    var trackpoints = 0
    tcx.reader().use { input ->
        val parser = Xml.newPullParser().apply { setInput(input) }
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "Trackpoint")
                trackpoints++
        }
    }
    assertEquals(run.pointCount, trackpoints)
    return JSONObject()
        .put("catalogRows", 10001)
        .put("historyPages", pages)
        .put("jsonMilliseconds", jsonMs)
        .put("jsonAllocatedBytes", jsonAllocated)
        .put("jsonBytes", json.length())
        .put("tcxMilliseconds", tcxMs)
        .put("tcxAllocatedBytes", tcxAllocated)
        .put("tcxBytes", tcx.length())
        .put("jsonWaypoints", counts["waypoints"])
        .put("jsonHeartSamples", counts["hkHeartRate"])
        .put("tcxTrackpoints", trackpoints)
}
