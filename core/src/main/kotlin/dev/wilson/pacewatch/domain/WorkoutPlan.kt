package dev.wilson.pacewatch.domain

import org.json.JSONArray
import org.json.JSONObject

/** A local interchange file, not a claim about Runna's API schema. */
class WorkoutPlan(val original: JSONObject) {
    data class Step(
        val id: String,
        val title: String,
        val meters: Double,
        val seconds: Double,
        val slow: Double?,
        val fast: Double?,
    )

    val title = original.getString("title")
    val workoutId = original.optString("workoutId", "")
    val steps = mutableListOf<Step>()

    init {
        require(original.getInt("version") == 1)
        fun expand(array: JSONArray, prefix: String, depth: Int) {
            require(depth <= 4 && array.length() <= 100)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val id = prefix + o.optString("id", "$i")
                if (o.has("repeat")) {
                    val count = o.getInt("repeat")
                    require(count in 1..30)
                    for (rep in 1..count) expand(o.getJSONArray("steps"), "$id/$rep/", depth + 1)
                } else {
                    val meters = o.optDouble("meters", 0.0)
                    val seconds = o.optDouble("seconds", 0.0)
                    require(
                        meters.isFinite() &&
                            seconds.isFinite() &&
                            meters >= 0 &&
                            seconds >= 0 &&
                            (meters > 0).xor(seconds > 0)
                    )
                    val slow = if (o.has("minSpeed")) o.getDouble("minSpeed") else null
                    val fast = if (o.has("maxSpeed")) o.getDouble("maxSpeed") else null
                    require(slow == null || slow.isFinite() && slow > 0)
                    require(fast == null || fast.isFinite() && fast > 0)
                    require(slow == null || fast == null || slow <= fast)
                    steps.add(Step(id, o.getString("title"), meters, seconds, slow, fast))
                    require(steps.size <= 300)
                }
            }
        }
        expand(original.getJSONArray("steps"), "", 0)
        require(steps.isNotEmpty())
    }
}
