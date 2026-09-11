package dev.wilson.pacewatch.domain

/** Accuracy thresholds are UI choices, not satellite signal strength measurements. */
class GpsStatus {
    var off = false
    var acquired = false
    var lastFix = 0L
        private set

    var accuracy: Double? = null
        private set

    fun fix(at: Long, meters: Double?) {
        if (at <= lastFix) return
        lastFix = at
        accuracy = meters?.takeIf { it.isFinite() && it >= 0 }
        acquired = true
        off = false
    }

    fun label(now: Long): String =
        when {
            off -> "GPS off"
            lastFix == 0L -> if (acquired) "GPS acquired" else "GPS searching"
            now - lastFix !in 0..15000 -> "GPS stale"
            accuracy == null -> "GPS accuracy unknown"
            accuracy!! <= 15 -> "GPS good"
            else -> "GPS low accuracy"
        }
}
