package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.contracts.*
import org.json.JSONArray
import org.json.JSONObject

fun splitReview(header: JSONObject, metrics: JSONObject): RunReview {
    require(!header.getJSONObject("summary").isNull("endTimestamp")) {
        "Save or recover the recording before reviewing splits"
    }
    val plan = metrics.optJSONObject("reviewPlan")
    require(plan == null || plan.getInt("version") == 1) { "Unsupported review plan" }
    val targets = plan?.getJSONArray("sections") ?: JSONArray()
    require(targets.length() <= 300)
    val source = header.getJSONArray("laps")
    require(source.length() <= 10000)
    fun split(row: JSONObject, title: String, target: JSONObject? = null): RunSplit {
        val meters = row.getDouble("distance")
        val moving = row.getLong("movingTime")
        require(meters.isFinite() && meters >= 0 && moving >= 0) { "Invalid recorded split" }
        fun speed(key: String) =
            target
                ?.takeUnless { it.isNull(key) }
                ?.getDouble(key)
                ?.also { require(it.isFinite() && it > 0) { "Invalid recorded target" } }
        val slow = speed("slow")
        val fast = speed("fast")
        require(slow == null || fast == null || slow <= fast)
        return RunSplit(title, meters, moving, slow, fast)
    }
    val splits =
        (0 until source.length()).map { i ->
            val target = targets.optJSONObject(i)
            split(
                source.getJSONObject(i),
                target?.getString("title")
                    ?: if (targets.length() > 0) "After plan ${i-targets.length()+1}"
                    else "Lap ${i+1}",
                target,
            )
        }
    var autoNotice = ""
    val automatic =
        try {
            automaticTcxLaps(
                header.getJSONObject("summary"),
                metrics.optJSONObject("automaticLaps"),
            )
        } catch (_: Exception) {
            autoNotice = "Automatic splits unavailable; recorded data could not be validated."
            null
        }
    val auto =
        (0 until (automatic?.length() ?: 0)).map { i ->
            val row = automatic!!.getJSONObject(i)
            split(
                row,
                if (row.getString("trigger") == "Distance") "Auto lap ${i+1}"
                else "Final remainder",
            )
        }
    return RunReview(
        splits,
        auto,
        listOf(
                autoNotice,
                if (metrics.optString("stopReason") == "sample_buffer_limit")
                    "Recording stopped to protect unsaved data."
                else "",
                if (plan == null) "Targets were not saved with this recording." else "",
                if (metrics.optBoolean("recovered")) "Recovered through the last saved checkpoint."
                else "",
            )
            .filter { it.isNotBlank() }
            .joinToString(" "),
    )
}
