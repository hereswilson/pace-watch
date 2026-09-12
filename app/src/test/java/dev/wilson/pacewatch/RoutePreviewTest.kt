package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.envelope
import dev.wilson.pacewatch.domain.*
import org.junit.Assert.*
import org.junit.Test

class RoutePreviewTest {
    @Test
    fun geographicJumpIsAbsentFromEnvelopeAndPreviewWithoutChangingNativeMetrics() {
        val session = RunSession(1000, "Coordinate policy", timestamped = true)
        val latitudes = listOf(40.0, 41.0, 40.00002)
        latitudes.forEachIndexed { i, lat ->
            val at = 1000L + i * 1000
            session.metricsAt(at, i * 3.0, 3.0)
            session.location(at, lat, -88.0, 100.0, 5.0)
        }
        assertEquals(6.0, session.distance, 0.0)
        assertEquals(3.0, session.speed, 0.0)
        session.finish(3000)
        val workout = session.envelope(3000, 1.0, .9).getJSONObject("workout")
        val samples = workout.getJSONArray("waypoints")
        assertEquals(2, samples.length())
        val reducer = RouteReducer(2, 1000, 3000, emptyList())
        repeat(2) { i ->
            val point = samples.getJSONObject(i)
            assertEquals(latitudes[i * 2], point.getDouble("latitude"), 0.0)
            assertEquals(i * 6.0, point.getDouble("distance"), 0.0)
            assertEquals(3.0, point.getDouble("speed"), 0.0)
            reducer.add(
                point.getLong("timestamp"),
                point.getDouble("latitude"),
                point.getDouble("longitude"),
            )
        }
        val preview = reducer.finish()
        assertEquals(2, preview.recordedPoints)
        assertEquals(0, preview.discardedPoints)
        assertEquals(0, preview.gaps)
        assertEquals(0f, preview.points[1].y, 0f)
        assertEquals(1f, preview.points[0].y, 0f)
    }

    @Test
    fun coordinateAndReportedAccuracyBoundariesRejectInvalidFixes() {
        val cases =
            listOf(
                doubleArrayOf(90.0, 180.0, 0.0, 50.0),
                doubleArrayOf(-90.0, -180.0, 0.0, 0.0),
                doubleArrayOf(90.00001, 0.0, 0.0, 1.0),
                doubleArrayOf(0.0, -180.00001, 0.0, 1.0),
                doubleArrayOf(0.0, 0.0, 0.0, 50.00001),
                doubleArrayOf(Double.NaN, 0.0, 0.0, 1.0),
                doubleArrayOf(0.0, 0.0, Double.POSITIVE_INFINITY, 1.0),
                doubleArrayOf(0.0, 0.0, 0.0, -0.00001),
            )
        cases.forEachIndexed { index, fix ->
            // Coordinate validity is independent of motion between the north and south poles.
            val session = RunSession(1000, "Coordinate boundaries")
            session.metrics(12.0, 3.0)
            session.location(1000, fix[0], fix[1], fix[2], fix[3])
            assertEquals(if (index < 2) 1 else 0, session.totalPointCount)
            assertEquals(12.0, session.distance, 0.0)
            assertEquals(3.0, session.speed, 0.0)
        }
    }

    @Test
    fun zeroMissingSamplesDoNotBreakContinuousRoutes() {
        val reducer = RouteReducer(3, 1000, 5000, emptyList())
        repeat(3) { i ->
            reducer.missing(0)
            reducer.add(1000 + i * 1000L, 40.0 + i * .001, -88.0)
        }
        reducer.missing(0)
        val result = reducer.finish()
        assertEquals("A contiguous source must remain one segment", 0, result.gaps)
        assertTrue("No artificial segment breaks", result.points.none { it.breakBefore })
    }

    @Test
    fun pointBudgetAndGapPropagationHoldAcrossManyInputSizes() {
        for (count in listOf(0, 1, 2, 3, 19, 20, 21, 799, 800, 801, 10000)) for (budget in
            listOf(3, 20, 800)) {
            val reducer = RouteReducer(count, 1000, 20000000, emptyList(), budget)
            repeat(count) { i ->
                reducer.add(
                    1000 + i * 1000L + (if (i >= count / 2) 30000 else 0),
                    40.0 + i * .00001,
                    -88.0,
                )
            }
            val result = reducer.finish()
            assertTrue(
                "count=$count budget=$budget output=${result.points.size}",
                result.points.size <= budget,
            )
            assertEquals("All valid points accounted for", count, result.recordedPoints)
            assertTrue(
                "Projection remains finite and bounded",
                result.points.all {
                    it.x.isFinite() && it.y.isFinite() && it.x in 0f..1f && it.y in 0f..1f
                },
            )
            if (count >= 2)
                assertEquals("Gap cannot disappear during simplification", 1, result.gaps)
        }
    }

    @Test
    fun boundedSamplingKeepsEndpointsAndDoesNotBridgeHiddenGaps() {
        val route = RouteReducer(10000, 1000, 20000000, emptyList(), 20)
        for (i in 0 until 10000) route.add(
            1000 + i * 1000L + (if (i >= 5000) 30000 else 0),
            40.0 + i * .00001,
            -88.0,
        )
        val result = route.finish()
        assertTrue(result.points.size <= 20)
        assertEquals(10000, result.recordedPoints)
        assertTrue(result.simplified)
        assertEquals(1, result.gaps)
        assertTrue(result.points.drop(1).any { it.breakBefore })
        assertEquals(1f, result.points.first().y, 0.001f)
        assertEquals(0f, result.points.last().y, 0.001f)
    }

    @Test
    fun pausesAndRejectedSamplesCreateBreaks() {
        val route =
            RouteReducer(
                6,
                1000,
                20000,
                listOf(RouteEvent(4000, false), RouteEvent(6000, true)),
                20,
            )
        route.add(1000, 40.0, -88.0)
        route.add(2000, 40.01, -88.0)
        route.add(5000, 40.02, -88.0)
        route.add(7000, 40.03, -88.0)
        route.add(8000, Double.NaN, -88.0)
        route.add(9000, 40.04, -88.0)
        val r = route.finish()
        assertEquals(4, r.recordedPoints)
        assertEquals(2, r.discardedPoints)
        assertEquals(2, r.gaps)
        assertTrue(r.points[2].breakBefore)
        assertTrue(r.points[3].breakBefore)
    }

    @Test
    fun datelineIsUnwrappedAndStationaryOrEmptyRoutesStayFinite() {
        val route = RouteReducer(3, 1000, 10000, emptyList(), 20)
        route.add(1000, 40.0, 179.99)
        route.add(2000, 40.0, -180.0)
        route.add(3000, 40.0, -179.99)
        val points = route.finish().points
        assertEquals(0f, points.first().x, .001f)
        assertEquals(.5f, points[1].x, .001f)
        assertEquals(1f, points.last().x, .001f)
        val still = RouteReducer(1, 1000, 10000, emptyList(), 20)
        still.add(1000, 40.0, -88.0)
        val p = still.finish().points.single()
        assertEquals(.5f, p.x, 0f)
        assertEquals(.5f, p.y, 0f)
        assertTrue(RouteReducer(0, 1000, 10000, emptyList(), 20).finish().points.isEmpty())
    }

    @Test
    fun outOfOrderAndMissingRowsDoNotInventConnections() {
        val route = RouteReducer(5, 1000, 10000, emptyList(), 20)
        route.add(1000, 40.0, -88.0)
        route.add(3000, 40.01, -88.0)
        route.add(2000, 40.02, -88.0)
        route.missing(1)
        route.add(4000, 40.03, -88.0)
        val r = route.finish()
        assertTrue(r.points.last().breakBefore)
        assertTrue(r.notice.isNotBlank())
    }
}
