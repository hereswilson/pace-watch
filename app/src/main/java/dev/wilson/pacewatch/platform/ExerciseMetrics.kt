package dev.wilson.pacewatch.platform

import androidx.health.services.client.data.*
import dev.wilson.pacewatch.domain.RunSession
import java.time.Duration

/** Production Health Services conversion; caller owns the recorder and handles cues/lifecycle. */
@android.annotation.SuppressLint("RestrictedApi")
internal fun ingestExerciseMetrics(
    s: RunSession,
    metrics: DataPointContainer,
    at: Long,
    timestamp: (Duration) -> Long,
): Boolean {
    if (s.ended) return false
    val entries =
        metrics.getData(DataType.DISTANCE).size.toLong() +
            (if (metrics.getData(DataType.DISTANCE_TOTAL) != null) 1 else 0) +
            metrics.getData(DataType.SPEED).size +
            2L * metrics.getData(DataType.HEART_RATE_BPM).size +
            2L * metrics.getData(DataType.STEPS_PER_MINUTE).size +
            metrics.getData(DataType.LOCATION).size
    if (!s.acceptSampleBatch(entries, at)) return false
    val intervals = metrics.getData(DataType.DISTANCE).sortedBy { it.endDurationFromBoot }
    intervals.forEach {
        s.distanceTracker.interval(
            it.startDurationFromBoot.toMillis(),
            it.endDurationFromBoot.toMillis(),
            it.value,
        )
        s.metricsAt(timestamp(it.endDurationFromBoot), s.distanceTracker.intervalMeters, null)
    }
    val total = metrics.getData(DataType.DISTANCE_TOTAL)?.total
    s.distanceTracker.total(total)
    metrics.getData(DataType.DISTANCE_TOTAL)?.let {
        s.metricsAt(it.end.toEpochMilli(), it.total, null)
    }
    metrics
        .getData(DataType.SPEED)
        .sortedBy { it.timeDurationFromBoot }
        .forEach {
            s.metricsAt(timestamp(it.timeDurationFromBoot), null, it.value)
            s.speedSample(timestamp(it.timeDurationFromBoot), it.value)
        }
    metrics
        .getData(DataType.HEART_RATE_BPM)
        .sortedBy { it.timeDurationFromBoot }
        .forEach { s.hr(timestamp(it.timeDurationFromBoot), it.value) }
    metrics
        .getData(DataType.STEPS_PER_MINUTE)
        .sortedBy { it.timeDurationFromBoot }
        .forEach {
            val at = timestamp(it.timeDurationFromBoot)
            if (at >= s.start) s.biometrics.sample(s.biometrics.cadence, at, it.value.toDouble())
        }
    s.biometrics.totals(
        metrics.getData(DataType.STEPS_TOTAL)?.total,
        metrics.getData(DataType.CALORIES_TOTAL)?.total,
        metrics.getData(DataType.ELEVATION_GAIN_TOTAL)?.total,
    )
    metrics
        .getData(DataType.LOCATION)
        .sortedBy { it.timeDurationFromBoot }
        .forEach { point ->
            val loc = point.value
            s.location(
                timestamp(point.timeDurationFromBoot),
                loc.latitude,
                loc.longitude,
                loc.altitude,
                (point.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters,
                (point.accuracy as? LocationAccuracy)?.verticalPositionErrorMeters,
            )
        }
    s.flushLocations()
    return true
}
