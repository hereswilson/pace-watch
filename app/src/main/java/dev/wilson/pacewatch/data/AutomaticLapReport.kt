package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.domain.*
import org.json.JSONArray
import org.json.JSONObject

/** Local metrics/backup extension. Never changes the observed Runna workout contract. */
fun RunSession.metricsReport(at: Long): JSONObject {
    val result = biometrics.summary(at, ::moving, events.length() * 2 + if (ended) 1 else 0)
    if (bufferLimitReached) result.put("stopReason", "sample_buffer_limit")
    if (sensorStopUnconfirmed) result.put("sensorStopUnconfirmed", true)
    result.put(
        "reviewPlan",
        JSONObject()
            .put("version", 1)
            .put(
                "sections",
                JSONArray().apply {
                    plan?.steps?.forEach {
                        put(
                            JSONObject()
                                .put("title", it.title)
                                .put("meters", it.meters)
                                .put("seconds", it.seconds)
                                .put("slow", it.slow ?: JSONObject.NULL)
                                .put("fast", it.fast ?: JSONObject.NULL)
                        )
                    }
                },
            ),
    )
    automaticLaps?.let { laps ->
        fun row(lap: DistanceLap) =
            JSONObject()
                .put("startTimestamp", lap.start)
                .put("endTimestamp", lap.end)
                .put("distance", lap.distance)
                .put("movingTime", lap.moving)
        result.put(
            "automaticLaps",
            JSONObject()
                .put("version", 1)
                .put("intervalMeters", laps.interval)
                .put("completed", JSONArray().apply { laps.completed.forEach { put(row(it)) } })
                .put(
                    "partial",
                    laps.remainder(endTime ?: at, ::moving)?.let { row(it) } ?: JSONObject.NULL,
                )
                .put("error", automaticLapError ?: JSONObject.NULL),
        )
    }
    return result
}
