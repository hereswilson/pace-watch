package dev.wilson.pacewatch.presentation

import dev.wilson.pacewatch.contracts.*
import java.util.Locale

object RunText {
    fun targetChoices(p: Preferences): List<Pair<String, Int>> =
        (if (p.miles) 8..12 else 5..8).map { minute ->
            "$minute:00 /${unit(p)}" to
                (if (p.miles) (minute * 60 / 1.609344).toInt() else minute * 60)
        }

    fun unit(p: Preferences) = if (p.miles) "mi" else "km"

    fun pace(speed: Double?, p: Preferences): String {
        if (speed == null || !speed.isFinite() || speed < .3) return "--:--"
        val sec = ((if (p.miles) 1609.344 else 1000.0) / speed).toInt()
        return "%d:%02d".format(Locale.US, sec / 60, sec % 60)
    }

    fun distance(meters: Double, p: Preferences) =
        String.format(Locale.US, "%.2f %s", meters / (if (p.miles) 1609.344 else 1000.0), unit(p))

    fun duration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(Locale.US, s / 3600, s / 60 % 60, s % 60)
        else "%d:%02d".format(Locale.US, s / 60, s % 60)
    }

    fun number(value: Double?) =
        value?.takeIf { it.isFinite() }?.let { kotlin.math.round(it).toInt().toString() } ?: "--"

    fun target(s: RecordingSnapshot, p: Preferences) =
        when {
            s.slow != null && s.fast != null ->
                "Target ${pace(s.fast,p)} - ${pace(s.slow,p)} /${unit(p)}"
            s.fast != null -> "No faster than ${pace(s.fast,p)} /${unit(p)}"
            s.slow != null -> "No slower than ${pace(s.slow,p)} /${unit(p)}"
            else -> "Easy effort"
        }

    fun cue(s: RecordingSnapshot): String {
        if (s.storageFailed) return "Storage error: not saved"
        val speed = s.currentSpeed ?: return "Waiting for speed"
        val slow = s.slow
        val fast = s.fast
        return when {
            slow != null && speed < slow -> "Speed up"
            fast != null && speed > fast -> "Slow down"
            slow == null && fast == null -> "Easy effort"
            else -> "On pace"
        }
    }

    fun outside(s: RecordingSnapshot): Boolean {
        val speed = s.averageSpeed ?: return false
        return s.slow?.let { speed < it } == true || s.fast?.let { speed > it } == true
    }

    fun remaining(s: RecordingSnapshot, p: Preferences) =
        s.remainingMeters?.let { "${distance(it,p)} left" }
            ?: s.remainingSeconds?.let { "${duration((it*1000).toLong())} left" }
            ?: if (s.hasPlan) "Keep running | Finish when ready"
            else "${distance(s.distance,p)} so far"
}
