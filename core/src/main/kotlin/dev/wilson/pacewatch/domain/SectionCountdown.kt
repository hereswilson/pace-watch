package dev.wilson.pacewatch.domain

import kotlin.math.ceil

/** One optional cue in the final five seconds; distance stages never invent a time estimate. */
class SectionCountdown {
    private var section = -1
    private var announced = false

    fun cue(index: Int, remainingSeconds: Double?, paused: Boolean, enabled: Boolean): Int? {
        if (index != section) {
            section = index
            announced = false
        }
        if (
            !enabled ||
                paused ||
                announced ||
                remainingSeconds == null ||
                !remainingSeconds.isFinite() ||
                remainingSeconds <= 0 ||
                remainingSeconds > 5
        )
            return null
        announced = true
        return ceil(remainingSeconds).toInt()
    }
}
