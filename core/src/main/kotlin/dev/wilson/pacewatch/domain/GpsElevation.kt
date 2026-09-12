package dev.wilson.pacewatch.domain

import kotlin.math.abs
import kotlin.math.max

/** Conservative GPS estimate; native cumulative ascent takes precedence in RunSession. */
internal class GpsElevation {
    var minimum = Double.POSITIVE_INFINITY
        private set

    var maximum = Double.NEGATIVE_INFINITY
        private set

    var gain = 0.0
        private set

    private var lastHeight: Double? = null
    private var lastAt = 0L
    private var lastError = 0.0
    private var anchor: Double? = null
    private var anchorError = 0.0

    fun sample(at: Long, raw: Double, verticalAccuracy: Double?, continuous: Boolean): Double? {
        if (!continuous || at - lastAt > 15000) {
            lastHeight = null
            anchor = null
        }
        val height = raw.takeIf { it.isFinite() && it != Double.MAX_VALUE }
        val error = verticalAccuracy?.takeIf { it.isFinite() && it in 0.0..20.0 }
        if (height == null || error == null) {
            // A brief outage must not disable plausibility checking against the trusted height.
            anchor = null
            return null
        }
        // Local running heuristic, expanded by both vertical error radii; not an accuracy
        // guarantee.
        val previous = lastHeight
        if (
            previous != null &&
                abs(height - previous) > 3.0 * ((at - lastAt) / 1000.0) + lastError + error
        ) {
            anchor = null
            return null
        }
        lastHeight = height
        lastAt = at
        lastError = error
        minimum = minOf(minimum, height)
        maximum = maxOf(maximum, height)
        val baseline = anchor
        // ponytail: bounded hysteresis suppresses small jitter; it can miss short hills
        // and leaves uncounted tails; prefer supported native gain.
        if (baseline == null || abs(height - baseline) > max(3.0, anchorError + error)) {
            if (baseline != null && height > baseline) gain += height - baseline
            anchor = height
            anchorError = error
        }
        return height
    }
}
