package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.RunnaPlanCatalog
import kotlinx.coroutines.runBlocking
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class RunnaPlanCatalogTest {
    private fun step() =
        JSONObject(
            """{"id":"s","stepOrder":0,"description":"Easy","durationType":"DISTANCE","durationValue":1,"durationValueType":"MILE","targetType":"PACE","paceType":"NON_CONVERSATIONAL","paces":{"slow":{"mps":2.5},"fast":{"mps":3.0}}}"""
        )

    private fun day(id: String = "run", s: JSONObject = step()) =
        JSONObject()
            .put("__typename", "Day")
            .put("id", id)
            .put("runTitle", "Easy run")
            .put("watchScheduleDate", "2026-09-12")
            .put("outdoor", JSONObject().put("stepsV2", JSONArray().put(s)))

    private fun response(vararg days: JSONObject) =
        JSONObject()
            .put(
                "data",
                JSONObject()
                    .put(
                        "getActiveOrderForAppleWatch",
                        JSONObject()
                            .put("id", "order")
                            .put(
                                "plan",
                                JSONObject()
                                    .put(
                                        "weeks",
                                        JSONArray()
                                            .put(
                                                JSONObject().put("days", JSONArray(days.toList()))
                                            ),
                                    ),
                            ),
                    ),
            )

    @Test
    fun convertsScheduledTargetsWithoutChangingIdentity() {
        val result = RunnaPlanCatalog.convert(response(day()), 1234)
        assertEquals(1234L, result.getLong("fetchedAt"))
        val row = result.getJSONArray("workouts").getJSONObject(0)
        assertEquals("run", row.getString("id"))
        assertEquals("2026-09-12", row.getString("scheduleDate"))
        val plan = row.getJSONObject("plan")
        assertEquals("run", plan.getString("workoutId"))
        val s = plan.getJSONArray("steps").getJSONObject(0)
        assertEquals(1609.344, s.getDouble("meters"), .000001)
        assertEquals(2.5, s.getDouble("minSpeed"), 0.0)
        assertFalse(plan.has("plannedWorkoutMetadata"))
    }

    @Test
    fun unsupportedOrLockedWorkoutsRemainVisibleButUnavailable() {
        val bad = day("bad", step().put("durationValueType", "FURLONG"))
        val good = day("good")
        val result =
            RunnaPlanCatalog.convert(
                response(bad, good, JSONObject().put("__typename", "Rest").put("id", "rest")),
                1,
            )
        val rows = result.getJSONArray("workouts")
        assertEquals(2, rows.length())
        assertFalse(rows.getJSONObject(0).getBoolean("available"))
        assertTrue(rows.getJSONObject(1).getBoolean("available"))
        val locked = response(day())
        locked
            .getJSONObject("data")
            .getJSONObject("getActiveOrderForAppleWatch")
            .getJSONObject("plan")
            .getJSONArray("weeks")
            .getJSONObject(0)
            .put("lockedV3", JSONObject().put("isLocked", true))
        assertFalse(
            RunnaPlanCatalog.convert(locked, 1)
                .getJSONArray("workouts")
                .getJSONObject(0)
                .getBoolean("available")
        )
    }

    @Test
    fun conversationalCapAndRepeatedTimeStagesPreserveSemantics() {
        val easy =
            step().put("paceType", "CONVERSATIONAL").put("additionalText", "No faster than 9:50/mi")
        val rep =
            JSONObject()
                .put("id", "rep")
                .put("repeatValue", 2)
                .put("stepOrder", 0)
                .put(
                    "steps",
                    JSONArray()
                        .put(
                            easy
                                .put("durationType", "TIME")
                                .put("durationValueType", JSONObject.NULL)
                                .put("durationValue", 90)
                        ),
                )
        val plan =
            RunnaPlanCatalog.convert(response(day(s = rep)), 1)
                .getJSONArray("workouts")
                .getJSONObject(0)
                .getJSONObject("plan")
        val s = plan.getJSONArray("steps").getJSONObject(0).getJSONArray("steps").getJSONObject(0)
        assertEquals(90.0, s.getDouble("seconds"), 0.0)
        assertFalse(s.has("minSpeed"))
        assertEquals(1609.344 / 590, s.getDouble("maxSpeed"), .000001)
    }

    @Test
    fun errorsAndMissingShapeAreNotTreatedAsEmptyPlan() {
        for (response in
            listOf(
                JSONObject().put("errors", JSONArray().put(JSONObject())),
                JSONObject().put("data", JSONObject()),
                response().apply {
                    getJSONObject("data")
                        .getJSONObject("getActiveOrderForAppleWatch")
                        .remove("plan")
                },
            )) {
            try {
                RunnaPlanCatalog.convert(response, 1)
                fail("Invalid response must retain old catalog")
            } catch (_: IllegalArgumentException) {}
        }
        assertEquals(
            0,
            RunnaPlanCatalog.convert(
                    JSONObject()
                        .put(
                            "data",
                            JSONObject().put("getActiveOrderForAppleWatch", JSONObject.NULL),
                        ),
                    1,
                )
                .getJSONArray("workouts")
                .length(),
        )
    }

    @Test
    fun paginatedDownloadAssemblesEveryWeekAndRejectsMissingOrChangedPages() = runBlocking {
        fun reply(indices: List<Int> = emptyList(), id: String = "order") =
            JSONObject()
                .put(
                    "data",
                    JSONObject()
                        .put(
                            "getActiveOrderDetails",
                            JSONObject()
                                .put("id", id)
                                .put("planV2", JSONObject().put("planLength", 3)),
                        )
                        .put(
                            "getActiveOrderWeeks",
                            JSONObject()
                                .put(
                                    "weeks",
                                    JSONArray(
                                        indices.map {
                                            JSONObject()
                                                .put("weekIndex", it)
                                                .put("days", JSONArray().put(day("run-$it")))
                                        }
                                    ),
                                ),
                        ),
                )
        val queries = mutableListOf<String>()
        var call = 0
        val result =
            RunnaPlanCatalog.download(
                { q ->
                    queries.add(q)
                    when (call++) {
                        0 -> reply()
                        1 -> reply(listOf(1, 2))
                        else -> reply(listOf(3))
                    }
                },
                { 1234 },
            )
        assertEquals(3, result.getJSONArray("workouts").length())
        assertTrue(queries.last().contains("initialWeekIndex:3"))
        for (bad in
            listOf(reply(emptyList()), reply(listOf(3), "different-order"), reply(listOf(2)))) {
            call = 0
            try {
                RunnaPlanCatalog.download(
                    {
                        when (call++) {
                            0 -> reply()
                            1 -> reply(listOf(1, 2))
                            else -> bad
                        }
                    },
                    { 1234 },
                )
                fail("Incomplete or mixed plan must be rejected")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test
    fun malformedIdentityCannotClearDownloadedCatalog() = runBlocking {
        try {
            RunnaPlanCatalog.download(
                { JSONObject().put("data", JSONObject().put("getActiveOrderDetails", "invalid")) },
                { 1234 },
            )
            fail("Only an explicit null identity can represent no active plan")
        } catch (_: IllegalArgumentException) {}
    }
}
