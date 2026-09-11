package dev.wilson.pacewatch

import dev.wilson.pacewatch.domain.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class AdversarialSessionTest {
    @Test
    fun seededEventSequencesPreserveTimeDistanceAndSealedState() {
        repeat(64) { seed ->
            val random = Random(seed)
            val run = RunSession(1000, "SYNTHETIC")
            var now = 1000L
            var moving = 0L
            var paused = false
            var distance = 0.0
            repeat(500) { event ->
                val elapsed = random.nextLong(1, 5001)
                now += elapsed
                if (!paused) moving += elapsed
                val message = "seed=$seed event=$event"
                when (random.nextInt(7)) {
                    0 -> {
                        run.pause(now)
                        run.pause(now)
                        paused = true
                    }
                    1 -> {
                        run.resume(now)
                        run.resume(now)
                        paused = false
                    }
                    2 -> {
                        distance += random.nextDouble(0.0, 20.0)
                        run.metrics(distance, 3.0)
                    }
                    3 -> {
                        run.metrics(Double.NaN, Double.POSITIVE_INFINITY)
                        run.metrics(-1.0, -1.0)
                        run.metrics(distance - 1, null)
                    }
                    4 -> {
                        run.hr(now, 150.0)
                        run.hr(now - 1, 240.0)
                        run.hr(now, Double.NaN)
                    }
                    5 -> {
                        run.location(now, 40.0, -88.0, 100.0, 5.0)
                        run.location(now - 1, 41.0, -89.0, 100.0, 5.0)
                        run.location(now + 1, Double.NaN, 0.0, 0.0, 1.0)
                    }
                    else -> {
                        run.lap(now)
                        run.lap(now)
                    }
                }
                assertEquals(message, moving, run.moving(now))
                assertEquals(message, distance, run.distance, 0.0)
                assertTrue(message, run.speed.isFinite() && run.speed >= 0)
                assertEquals(message, paused, run.paused)
            }
            run.finish(now)
            val laps = run.laps.toString()
            val points = run.points.toString()
            val hearts = run.hearts.toString()
            run.resume(now + 1)
            run.pause(now + 2)
            run.finish(now + 3)
            run.metrics(distance + 100, 8.0)
            run.hr(now + 4, 160.0)
            run.location(now + 4, 40.0, -88.0, 100.0, 5.0)
            assertEquals("seed=$seed sealed time", moving, run.moving(now + 10000))
            assertEquals("seed=$seed sealed distance", distance, run.distance, 0.0)
            assertEquals(laps, run.laps.toString())
            assertEquals(points, run.points.toString())
            assertEquals(hearts, run.hearts.toString())
            var lapMoving = 0L
            var lapDistance = 0.0
            for (i in 0 until run.laps.length()) {
                val lap = run.laps.getJSONObject(i)
                assertTrue(lap.getLong("totalTime") >= lap.getLong("movingTime"))
                assertTrue(lap.getDouble("distance") >= 0)
                lapMoving += lap.getLong("movingTime")
                lapDistance += lap.getDouble("distance")
            }
            assertEquals("seed=$seed lap time conservation", moving, lapMoving)
            // Distance can arrive during a final pause; it must never be invented by laps.
            assertTrue("seed=$seed lap distance conservation", lapDistance <= distance + 1e-8)
        }
    }

    @Test
    fun staleControlTimestampsCannotCorruptMovingTime() {
        val run = RunSession(1000, "SYNTHETIC")
        run.pause(2000)
        run.resume(1500)
        assertTrue("A stale resume must not rewrite pause history", run.paused)
        run.resume(3000)
        run.pause(2500)
        assertFalse("A stale pause must not rewrite pause history", run.paused)
        run.finish(900)
        assertFalse("A finish before the recording cannot seal it", run.ended)
        run.finish(4000)
        assertEquals(2000L, run.moving(9000))
    }

    @Test
    fun seededRoutesStayBoundedWithInvalidAndDelayedFixes() {
        repeat(64) { seed ->
            val random = Random(seed)
            val budget = random.nextInt(3, 100)
            val route = RouteReducer(2000, 1000, 10000000, emptyList(), budget)
            repeat(2000) { i ->
                val at = 1000L + i * 1000
                when (random.nextInt(5)) {
                    0 -> route.add(at, Double.NaN, 0.0)
                    1 -> route.missing(1)
                    2 -> route.add(at - 10000, 40.0, -179.99)
                    else -> route.add(at, 40 + random.nextDouble() / 100, -179.99)
                }
            }
            val result = route.finish()
            assertTrue("seed=$seed budget", result.points.size <= budget)
            assertTrue(
                "seed=$seed finite projection",
                result.points.all {
                    it.x.isFinite() && it.y.isFinite() && it.x in 0f..1f && it.y in 0f..1f
                },
            )
        }
    }
}
