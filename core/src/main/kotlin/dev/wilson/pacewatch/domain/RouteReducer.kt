package dev.wilson.pacewatch.domain

import dev.wilson.pacewatch.contracts.RoutePoint
import dev.wilson.pacewatch.contracts.RoutePreview
import kotlin.math.*

data class RouteEvent(val at: Long, val active: Boolean)

/** Bounded, north-up offline trace. Gaps survive decimation; distances are never inferred. */
class RouteReducer(
    private val expectedPoints: Int,
    private val start: Long,
    private val end: Long,
    private val events: List<RouteEvent>,
    maxPoints: Int = 800,
) {
    init {
        require(
            expectedPoints in 0..1_000_000 && maxPoints in 3..2000 && start >= 0 && end >= start
        )
        var previous = start
        var active = true
        for (event in events) {
            require(event.at in previous..end && event.active != active) {
                "Invalid pause timeline"
            }
            previous = event.at
            active = event.active
        }
    }

    private data class Raw(val lat: Double, val lon: Double, val breakBefore: Boolean)

    private val stride =
        ceil((expectedPoints - 1).coerceAtLeast(0).toDouble() / (maxPoints - 2))
            .toInt()
            .coerceAtLeast(1)
    private val kept = ArrayList<Raw>()
    private var last: Raw? = null
    private var seen = 0
    private var valid = 0
    private var discarded = 0
    private var gaps = 0
    private var eventIndex = 0
    private var active = true
    private var pendingBreak = false
    private var retainedBreak = false
    private var lastSeen = start - 1
    private var lastValid = start - 1
    private var lastLongitude = 0.0
    private var unwrapped = 0.0
    private var minLat = Double.POSITIVE_INFINITY
    private var maxLat = Double.NEGATIVE_INFINITY
    private var minLon = Double.POSITIVE_INFINITY
    private var maxLon = Double.NEGATIVE_INFINITY

    fun missing(count: Int) {
        require(count >= 0 && count <= expectedPoints - seen)
        seen += count
        discarded += count
        if (count > 0) pendingBreak = true
    }

    fun add(at: Long, lat: Double, lon: Double) {
        require(seen < expectedPoints) { "Route sample count exceeds metadata" }
        seen++
        if (at !in start..end || at <= lastSeen) {
            discarded++
            pendingBreak = true
            return
        }
        lastSeen = at
        while (eventIndex < events.size && events[eventIndex].at <= at) {
            active = events[eventIndex++].active
            pendingBreak = true
        }
        if (
            !active ||
                !lat.isFinite() ||
                lat !in -90.0..90.0 ||
                !lon.isFinite() ||
                lon !in -180.0..180.0
        ) {
            discarded++
            pendingBreak = true
            return
        }
        val gap = valid > 0 && (pendingBreak || at - lastValid > 15000)
        if (gap) gaps++
        retainedBreak = retainedBreak || gap
        if (valid == 0) unwrapped = lon
        else {
            var delta = lon - lastLongitude
            if (delta > 180) delta -= 360
            if (delta < -180) delta += 360
            unwrapped += delta
        }
        lastLongitude = lon
        lastValid = at
        pendingBreak = false
        minLat = min(minLat, lat)
        maxLat = max(maxLat, lat)
        minLon = min(minLon, unwrapped)
        maxLon = max(maxLon, unwrapped)
        val point = Raw(lat, unwrapped, retainedBreak)
        valid++
        last = point
        if (valid == 1 || (valid - 1) % stride == 0) {
            kept.add(point)
            retainedBreak = false
        }
    }

    fun finish(): RoutePreview {
        val points = kept.toMutableList()
        last?.let { if (points.lastOrNull() !== it) points.add(it) }
        val scale = cos(Math.toRadians((minLat + maxLat) / 2)).coerceAtLeast(0.0)
        val width = (maxLon - minLon) * scale
        val height = maxLat - minLat
        val span = max(width, height)
        val normalized =
            points.map {
                RoutePoint(
                    if (span > 0)
                        (((it.lon - minLon) * scale + (span - width) / 2) / span).toFloat()
                    else .5f,
                    if (span > 0) ((maxLat - it.lat + (span - height) / 2) / span).toFloat()
                    else .5f,
                    it.breakBefore,
                )
            }
        val absent = discarded + expectedPoints - seen
        val notice =
            listOfNotNull(
                    if (valid == 0) "No usable GPS points were saved." else null,
                    if (absent > 0) "$absent missing or rejected GPS points." else null,
                    if (gaps > 0) "$gaps gaps; disconnected segments are not joined." else null,
                    if (points.size < valid) "Simplified display; original samples are retained."
                    else null,
                )
                .joinToString(" ")
        return RoutePreview(normalized, valid, absent, gaps, points.size < valid, notice)
    }
}
