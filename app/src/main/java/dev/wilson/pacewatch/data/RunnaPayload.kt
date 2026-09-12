package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.domain.RunSession
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

fun RunSession.envelope(
    at: Long,
    batteryStart: Double,
    batteryEnd: Double,
    includeSamples: Boolean = true,
): JSONObject {
    check(!includeSamples || pointOffset == 0 && heartOffset == 0) {
        "Stream persisted samples when history has been released"
    }
    val duration = moving(at)
    val total = (endTime ?: at) - start
    fun coordinate(point: JSONObject?): Any =
        point?.let {
            JSONObject()
                .put("latitude", it.getDouble("latitude"))
                .put("longitude", it.getDouble("longitude"))
        } ?: JSONObject.NULL
    val summary =
        JSONObject()
            .put("startTimestamp", start)
            .put("endTimestamp", endTime ?: JSONObject.NULL)
            .put("startCoordinate", coordinate(firstPoint))
            .put("endCoordinate", coordinate(lastPoint))
            .put("movingTime", duration)
            .put("totalTime", total)
            .put("distance", distance)
            .put("averageSpeed", if (duration > 0) distance / (duration / 1000.0) else 0.0)
            .put("maxSpeed", maxSpeed)
            .put("minElevation", if (minElevation.isFinite()) minElevation.toInt() else null)
            .put("maxElevation", if (maxElevation.isFinite()) maxElevation.toInt() else null)
            .put(
                "totalElevationGain",
                if (minElevation.isFinite() || biometrics.nativeElevationGainMeters != null) climb
                else null,
            )
    val workout =
        JSONObject()
            .put("id", id)
            .put("type", "RUN")
            .put("recordType", "PHONE")
            .put("name", plan?.title ?: "Pace Watch run")
            .put("description", "")
            .put("privateNote", "")
            .put("address", "")
            .put("deviceName", device)
            .put("externalId", "")
            .put("workoutId", plan?.workoutId ?: "")
            .put("tzOffset", TimeZone.getDefault().getOffset(start))
            .put("summary", summary)
            .put("waypoints", if (includeSamples) points else JSONArray())
            .put("laps", laps)
            .put("events", events)
            .put("hkHeartRate", if (includeSamples) hearts else JSONArray())
            .put("batteryLevel", JSONObject().put("start", batteryStart).put("end", batteryEnd))
            .put("logs", JSONArray())
            .put(
                "plannedWorkoutMetadata",
                plan?.original?.optJSONObject("plannedWorkoutMetadata") ?: JSONObject.NULL,
            )
            .put("instantWorkoutMetadata", JSONObject.NULL)
            .put("syncStrava", false)
            .put("recordingVersion", "V3 ROD")
            .put("gpsSampleRate", if (total > 0) totalPointCount / (total / 1000.0) else 0.0)
    return JSONObject()
        .put("workoutId", plan?.workoutId ?: "")
        .put("workout", workout)
        .put("syncStrava", false)
}
