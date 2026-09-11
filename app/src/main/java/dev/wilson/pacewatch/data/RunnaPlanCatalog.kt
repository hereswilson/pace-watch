package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.domain.WorkoutPlan
import org.json.*

/** Maps only observed scheduled-workout fields; unsupported targets are never guessed. */
internal object RunnaPlanCatalog {
    private val fields =
        "id stepOrder repeatValue description primaryText intensity durationType durationValue durationValueType targetType paceType additionalText paces { slow { mps } fast { mps } }"

    private fun selection(depth: Int): String =
        fields + if (depth > 0) " steps { ${selection(depth-1)} }" else " steps { id }"

    const val metadataQuery =
        "query PaceWatchPlanIdentity { getActiveOrderDetails { id planV2 { planLength } } }"

    fun pageQuery(first: Int) =
        "query PaceWatchSchedule { getActiveOrderDetails { id planV2 { planLength } } getActiveOrderWeeks(input:{initialWeekIndex:$first,limit:12,useActiveWeekAsInitial:false,direction:FORWARD}) { weeks { weekIndex lockedV3 { isLocked } days { __typename ... on Day { id runTitle date watchScheduleDate completed skipped outdoor { stepsV2 { ${selection(4)} } } } } } } }"

    suspend fun download(fetch: suspend (String) -> JSONObject, now: () -> Long): JSONObject {
        fun order(response: JSONObject): JSONObject? {
            require(!response.has("errors")) { "Runna did not return a complete plan" }
            val data =
                response.optJSONObject("data")
                    ?: throw IllegalArgumentException("Runna plan response is incomplete")
            require(data.has("getActiveOrderDetails")) { "Runna plan identity is missing" }
            require(
                data.isNull("getActiveOrderDetails") ||
                    data.optJSONObject("getActiveOrderDetails") != null
            ) {
                "Runna plan identity is invalid"
            }
            return data.optJSONObject("getActiveOrderDetails")
        }
        val initial = order(fetch(metadataQuery))
        fun normalized(value: Any) =
            JSONObject().put("data", JSONObject().put("getActiveOrderForAppleWatch", value))
        if (initial == null) return convert(normalized(JSONObject.NULL), now())
        val id = initial.getString("id")
        val length = initial.getJSONObject("planV2").getInt("planLength")
        require(id.isNotBlank() && length in 1..200) { "Unsupported training plan size" }
        val weeks = JSONArray()
        val indices = HashSet<Int>()
        var first = 1
        var totalBytes = 0
        while (first <= length) {
            val response = fetch(pageQuery(first))
            totalBytes += response.toString().toByteArray(Charsets.UTF_8).size
            require(totalBytes <= 4 * 1024 * 1024) { "Runna plan is too large" }
            val current =
                order(response)
                    ?: throw IllegalArgumentException("Runna plan changed during download")
            require(
                current.getString("id") == id &&
                    current.getJSONObject("planV2").getInt("planLength") == length
            ) {
                "Runna plan changed during download"
            }
            val page =
                response
                    .getJSONObject("data")
                    .getJSONObject("getActiveOrderWeeks")
                    .getJSONArray("weeks")
            require(page.length() in 1..12) { "Runna returned an incomplete schedule page" }
            var last = first - 1
            for (i in 0 until page.length()) {
                val week = page.getJSONObject(i)
                val index = week.getInt("weekIndex")
                require(index in first..length && indices.add(index)) {
                    "Runna returned overlapping schedule pages"
                }
                weeks.put(week)
                last = maxOf(last, index)
            }
            first = last + 1
        }
        require(indices.size == length) { "Runna schedule has missing weeks" }
        val assembled = JSONObject().put("id", id).put("plan", JSONObject().put("weeks", weeks))
        return convert(normalized(assembled), now()).put("totalWeeks", length)
    }

    fun convert(response: JSONObject, at: Long): JSONObject {
        try {
            require(at > 0 && !response.has("errors")) { "Runna did not return a complete plan" }
            val data = response.getJSONObject("data")
            require(data.has("getActiveOrderForAppleWatch")) { "Runna plan response is incomplete" }
            val result =
                JSONObject()
                    .put("version", 1)
                    .put("source", "Runna scheduled workouts")
                    .put("fetchedAt", at)
            val rows = JSONArray()
            result.put("workouts", rows)
            if (data.isNull("getActiveOrderForAppleWatch")) return result
            val order = data.getJSONObject("getActiveOrderForAppleWatch")
            result.put("orderId", order.getString("id"))
            val weeks = order.getJSONObject("plan").getJSONArray("weeks")
            require(weeks.length() <= 200) { "Runna plan is too large" }
            val ids = HashSet<String>()
            for (w in 0 until weeks.length()) {
                val week = weeks.getJSONObject(w)
                val days = week.getJSONArray("days")
                require(days.length() <= 100) { "Runna week is too large" }
                for (d in 0 until days.length()) {
                    val day = days.getJSONObject(d)
                    if (day.optString("__typename") != "Day") continue
                    val id = day.getString("id")
                    require(id.isNotBlank() && id.length <= 512 && ids.add(id)) {
                        "Runna returned ambiguous workout identities"
                    }
                    val row =
                        JSONObject()
                            .put("id", id)
                            .put("runTitle", day.text("runTitle").ifBlank { "Runna workout" })
                            .put("date", day.text("date"))
                            .put(
                                "scheduleDate",
                                day.text("watchScheduleDate").ifBlank { day.text("date") },
                            )
                            .put("completed", day.optBoolean("completed"))
                            .put("skipped", day.optBoolean("skipped"))
                            .put("available", false)
                    try {
                        require(week.optJSONObject("lockedV3")?.optBoolean("isLocked") != true) {
                            "Workout is locked in Runna"
                        }
                        val outdoor =
                            day.optJSONObject("outdoor")
                                ?: throw IllegalArgumentException("Workout details are unavailable")
                        val plan =
                            JSONObject()
                                .put("version", 1)
                                .put("title", row.getString("runTitle"))
                                .put("workoutId", id)
                                .put("steps", steps(outdoor.getJSONArray("stepsV2"), 0))
                                .put("source", "Runna scheduled workouts")
                                .put("sourceOutdoor", outdoor)
                        WorkoutPlan(plan)
                        row.put("available", true).put("plan", plan)
                    } catch (e: IllegalArgumentException) {
                        row.put("reason", e.message ?: "Unsupported workout details")
                    } catch (_: JSONException) {
                        row.put("reason", "Workout details are incomplete")
                    }
                    rows.put(row)
                    require(rows.length() <= 1000) { "Runna plan is too large" }
                }
            }
            return result
        } catch (_: JSONException) {
            throw IllegalArgumentException("Runna plan response is incomplete")
        }
    }

    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key)

    private fun steps(array: JSONArray, depth: Int): JSONArray {
        require(depth <= 4 && array.length() in 1..100) { "Unsupported workout structure" }
        val items = (0 until array.length()).map { array.getJSONObject(it) }
        val orders = HashSet<Int>()
        for (item in items) {
            val order = item.getDouble("stepOrder")
            require(
                order.isFinite() &&
                    order >= 0 &&
                    order <= 1000 &&
                    order == order.toInt().toDouble() &&
                    orders.add(order.toInt())
            ) {
                "Ambiguous section order"
            }
        }
        return JSONArray(
            items
                .sortedBy { it.getInt("stepOrder") }
                .map { source ->
                    val target =
                        JSONObject()
                            .put("id", source.getString("id"))
                            .put(
                                "title",
                                source
                                    .text("description")
                                    .ifBlank { source.text("primaryText") }
                                    .ifBlank { source.text("intensity") }
                                    .ifBlank { "Run" },
                            )
                    val children = source.optJSONArray("steps")
                    if (children != null && children.length() > 0) {
                        val count = source.getDouble("repeatValue")
                        require(count in 1.0..30.0 && count == count.toInt().toDouble()) {
                            "Unsupported repeat count"
                        }
                        target.put("repeat", count.toInt()).put("steps", steps(children, depth + 1))
                    } else {
                        val value = source.getDouble("durationValue")
                        require(value.isFinite() && value > 0) {
                            "Open-ended sections are not supported yet"
                        }
                        val unit = source.text("durationValueType")
                        when (source.text("durationType")) {
                            "DISTANCE" ->
                                target.put(
                                    "meters",
                                    value *
                                        when (unit) {
                                            "MILE" -> 1609.344
                                            "KILOMETER" -> 1000.0
                                            "METER" -> 1.0
                                            else ->
                                                throw IllegalArgumentException(
                                                    "Unsupported distance unit"
                                                )
                                        },
                                )
                            "TIME" -> {
                                require(unit in setOf("", "SECOND")) { "Unsupported time unit" }
                                target.put("seconds", value)
                            }
                            else -> throw IllegalArgumentException("Unsupported section duration")
                        }
                        require(source.text("targetType") in setOf("", "PACE")) {
                            "This workout target is not supported yet"
                        }
                        if (source.text("paceType") == "CONVERSATIONAL") {
                            val cap =
                                Regex(
                                        "No faster than (\\d+):(\\d{2})/(mi|km)",
                                        RegexOption.IGNORE_CASE,
                                    )
                                    .find(source.text("additionalText"))
                            if (cap != null) {
                                val minute = cap.groupValues[1].toInt()
                                val second = cap.groupValues[2].toInt()
                                require(second < 60 && minute * 60 + second > 0) {
                                    "Invalid conversational pace cap"
                                }
                                target.put(
                                    "maxSpeed",
                                    (if (cap.groupValues[3].equals("mi", true)) 1609.344
                                    else 1000.0) / (minute * 60 + second),
                                )
                            }
                        } else {
                            for ((field, key) in
                                listOf("slow" to "minSpeed", "fast" to "maxSpeed")) {
                                val pace = source.optJSONObject("paces")?.optJSONObject(field)
                                if (pace != null && !pace.isNull("mps")) {
                                    val speed = pace.getDouble("mps")
                                    require(speed.isFinite() && speed > 0) { "Invalid pace target" }
                                    target.put(key, speed)
                                }
                            }
                        }
                        target
                    }
                }
        )
    }
}
