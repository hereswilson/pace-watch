package dev.wilson.pacewatch.data

import android.util.JsonReader
import dev.wilson.pacewatch.contracts.RoutePreview
import dev.wilson.pacewatch.domain.*
import java.io.File
import org.json.JSONObject

internal object RouteReader {
    fun reducer(header: JSONObject, count: Int): RouteReducer {
        val summary = header.getJSONObject("summary")
        require(!summary.isNull("endTimestamp")) { "Save or recover the recording first" }
        val events = header.getJSONArray("events")
        return RouteReducer(
            count,
            summary.getLong("startTimestamp"),
            summary.getLong("endTimestamp"),
            (0 until events.length()).map {
                val event = events.getJSONArray(it)
                val state = event.getInt(1)
                require(state in 0..1)
                RouteEvent(event.getLong(0), state == 1)
            },
        )
    }

    fun add(reducer: RouteReducer, json: JSONObject) {
        val at =
            if (json.isNull("timestamp")) Long.MIN_VALUE
            else json.optLong("timestamp", Long.MIN_VALUE)
        reducer.add(
            at,
            json.optDouble("latitude", Double.NaN),
            json.optDouble("longitude", Double.NaN),
        )
    }

    fun read(file: File, checkCancelled: () -> Unit): RoutePreview {
        val header = TcxExport.header(file, checkCancelled, true)
        val reducer = reducer(header, header.optInt("routeCount", 0))
        JsonReader(file.bufferedReader()).use { r ->
            r.beginObject()
            while (r.hasNext()) {
                checkCancelled()
                if (r.nextName() != "workout") {
                    r.skipValue()
                    continue
                }
                r.beginObject()
                while (r.hasNext()) {
                    checkCancelled()
                    if (r.nextName() != "waypoints") {
                        r.skipValue()
                        continue
                    }
                    r.beginArray()
                    while (r.hasNext()) {
                        checkCancelled()
                        var at = Long.MIN_VALUE
                        var lat = Double.NaN
                        var lon = Double.NaN
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) {
                            "timestamp" -> at = r.nextLong()
                            "latitude" -> lat = r.nextDouble()
                            "longitude" -> lon = r.nextDouble()
                            else -> r.skipValue()
                        }
                        r.endObject()
                        reducer.add(at, lat, lon)
                    }
                    r.endArray()
                }
                r.endObject()
            }
            r.endObject()
        }
        checkCancelled()
        return reducer.finish()
    }
}
