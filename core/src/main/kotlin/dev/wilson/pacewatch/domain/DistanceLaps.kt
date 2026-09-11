package dev.wilson.pacewatch.domain

import kotlin.math.ceil

/**
 * Separate from prescribed sections and manual laps. Boundaries interpolate cumulative distance
 * over moving time; their millisecond timestamps are estimates between sensor measurements.
 */
data class DistanceLap(val start: Long, val end: Long, val distance: Double, val moving: Long)

class DistanceLaps(private val start: Long, val interval: Double) {
    init {
        require(interval == 1000.0 || interval == 1609.344)
    }

    private val records = ArrayList<DistanceLap>()
    val completed: List<DistanceLap>
        get() = records

    private var lastAt = start
    private var lastDistance = 0.0
    private var lastMoving = 0L
    private var boundaryAt = start
    private var boundaryMoving = 0L
    private var boundaryDistance = 0.0

    fun sample(at: Long, distance: Double, moving: (Long) -> Long) {
        if (at <= lastAt || !distance.isFinite() || distance < lastDistance) return
        val active = moving(at)
        if (active < lastMoving) return
        val delta = distance - lastDistance
        if (delta > 0 && active == lastMoving)
            return // No supported moving-time interval for this increment.
        require(distance <= 10000 * interval) {
            "Automatic lap distance exceeds supported recording size"
        }
        // Validate the entire batch before mutation so an invalid jump leaves the prior state
        // intact.
        while (distance >= (records.size + 1) * interval) {
            val meters = (records.size + 1) * interval
            val target =
                lastMoving + ceil((active - lastMoving) * (meters - lastDistance) / delta).toLong()
            var lo = lastAt
            var hi = at
            while (lo < hi) {
                val middle = lo + (hi - lo) / 2
                if (moving(middle) >= target) hi = middle else lo = middle + 1
            }
            records.add(
                DistanceLap(boundaryAt, lo, meters - boundaryDistance, target - boundaryMoving)
            )
            boundaryAt = lo
            boundaryMoving = target
            boundaryDistance = meters
        }
        lastAt = at
        lastDistance = distance
        lastMoving = active
    }

    /** A partial final split is explicit and never counted as a completed automatic lap. */
    fun remainder(at: Long, moving: (Long) -> Long): DistanceLap? {
        if (at < lastAt || lastDistance <= boundaryDistance) return null
        return DistanceLap(
            boundaryAt,
            at,
            lastDistance - boundaryDistance,
            (moving(at) - boundaryMoving).coerceAtLeast(0),
        )
    }
}
