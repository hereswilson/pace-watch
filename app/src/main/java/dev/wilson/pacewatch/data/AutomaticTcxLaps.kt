package dev.wilson.pacewatch.data

import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * Convert the independently recorded auto-lap report; never infer crossings from total distance.
 */
fun automaticTcxLaps(summary: JSONObject, report: JSONObject?): JSONArray? {
    if (report == null) return null
    require(report.getInt("version") == 1 && report.isNull("error")) {
        "Automatic lap report is incomplete"
    }
    val interval = report.getDouble("intervalMeters")
    require(interval == 1000.0 || interval == 1609.344)
    val start = summary.getLong("startTimestamp")
    val end = summary.getLong("endTimestamp")
    val distance = summary.getDouble("distance")
    val moving = summary.getLong("movingTime")
    require(
        start >= 0 &&
            end >= start &&
            distance.isFinite() &&
            distance >= 0 &&
            moving in 0..end - start
    )
    val complete = report.getJSONArray("completed")
    require(complete.length() <= 10000)
    val result = JSONArray()
    var until = start
    var meters = 0.0
    var active = 0L
    fun add(row: JSONObject, full: Boolean) {
        val from = row.getLong("startTimestamp")
        val to = row.getLong("endTimestamp")
        val d = row.getDouble("distance")
        val m = row.getLong("movingTime")
        require(from == until && to in from..end && d.isFinite() && d >= 0 && m in 0..to - from) {
            "Invalid automatic lap boundary"
        }
        require(if (full) abs(d - interval) < .00001 && m > 0 else d < interval + .00001) {
            "Invalid automatic lap distance"
        }
        result.put(
            JSONObject()
                .put("startTimestamp", from)
                .put("totalTime", to - from)
                .put("movingTime", m)
                .put("distance", d)
                .put("trigger", if (full) "Distance" else "Manual")
        )
        until = to
        meters += d
        active += m
    }
    for (i in 0 until complete.length()) add(complete.getJSONObject(i), true)
    val partial = report.optJSONObject("partial")
    if (partial != null) {
        require(partial.getLong("endTimestamp") == end) { "Stale automatic partial lap" }
        add(partial, false)
    }
    require(abs(meters - distance) < .01 && active <= moving) {
        "Automatic lap totals do not match recording"
    }
    if (until < end || result.length() == 0) {
        require(partial == null && moving - active in 0..end - until) {
            "Invalid automatic lap tail"
        }
        add(
            JSONObject()
                .put("startTimestamp", until)
                .put("endTimestamp", end)
                .put("distance", 0.0)
                .put("movingTime", moving - active),
            false,
        )
    }
    require(until == end && active == moving) { "Automatic lap times do not match recording" }
    return result
}
