package dev.wilson.pacewatch.domain

import kotlin.math.exp

/** Smooth speed, not reciprocal pace. Sensor timestamps make batches behave like live delivery. */
class CurrentPace {
    private var time = 0L
    private var speed = 0.0
    private var candidate = ""
    private var since = 0L
    private var announced = ""
    private var lastCue = 0L
    private var section = -1

    fun resetGuidance() {
        candidate = ""
        announced = ""
        since = 0
        lastCue = 0
        section = -1
    }

    fun reset() {
        time = 0
        speed = 0.0
        resetGuidance()
    }

    fun add(at: Long, value: Double) {
        if (at <= time || !value.isFinite() || value < 0) return
        val gap = at - time
        speed =
            if (time == 0L || gap > 10000) value
            else speed + (1 - exp(-gap / 3000.0)) * (value - speed)
        time = at
    }

    fun speedAt(now: Long): Double? = if (time > 0 && now - time in 0..5000) speed else null

    fun cue(
        now: Long,
        index: Int,
        slow: Double?,
        fast: Double?,
        repeatAfterMs: Long = 30000,
    ): String? {
        require(repeatAfterMs >= 10000)
        val value = speedAt(now)
        if (section != index) {
            candidate = ""
            announced = ""
            since = now
            section = index
        }
        if (value == null || value < 0.3 || slow == null && fast == null) {
            candidate = ""
            since = now
            return null
        }
        val next =
            when {
                slow != null && value < slow -> "slow"
                fast != null && value > fast -> "fast"
                else -> "ok"
            }
        if (next != candidate) {
            candidate = next
            since = now
            return null
        }
        if (now - since < 8000 || now - lastCue < 10000) return null
        if (next == "ok" && announced !in listOf("slow", "fast")) return null
        if (next == announced && now - lastCue < repeatAfterMs) return null
        announced = next
        lastCue = now
        return when (next) {
            "slow" -> "Speed up"
            "fast" -> "Slow down"
            else -> "Back on pace"
        }
    }
}
