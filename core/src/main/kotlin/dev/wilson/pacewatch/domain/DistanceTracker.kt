package dev.wilson.pacewatch.domain

/** Independent totals avoid double-counting when both delta and cumulative data arrive. */
class DistanceTracker {
    private var deltaTotal = 0.0
    private var cumulative = 0.0
    private var lastEnd = Long.MIN_VALUE
    val intervalMeters
        get() = deltaTotal

    val meters
        get() = maxOf(deltaTotal, cumulative)

    var received = false
        private set

    fun interval(start: Long, end: Long, value: Double) {
        if (end <= start || start < lastEnd || !value.isFinite() || value < 0) return
        deltaTotal += value
        lastEnd = end
        received = true
    }

    fun total(value: Double?) {
        if (value != null && value.isFinite() && value >= cumulative) {
            cumulative = value
            received = true
        }
    }
}
