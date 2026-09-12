package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.contracts.PreviewStage
import dev.wilson.pacewatch.contracts.RecordingSnapshot
import dev.wilson.pacewatch.domain.RunSession

fun recordingSnapshot(
    s: RunSession?,
    at: Long,
    status: String = "Ready",
    gps: String = "GPS not checked",
    accuracy: Double? = null,
    preparing: Boolean = false,
    busy: Boolean = false,
    savedId: String? = null,
    storageFailed: Boolean = false,
    failedCommand: String? = null,
): RecordingSnapshot {
    if (s == null)
        return RecordingSnapshot(
            status = status,
            gps = gps,
            gpsAccuracy = accuracy,
            preparing = preparing,
            busy = busy,
            savedId = savedId,
        )
    val step = s.currentStep
    val bio = s.biometrics
    val heart = bio.fresh(bio.heart, at)?.takeIf { "heart" in bio.supported }
    val slow = step?.slow ?: if (s.plan == null) 1000.0 / (s.targetSecondsPerKm + 30) else null
    val fast = step?.fast ?: if (s.plan == null) 1000.0 / (s.targetSecondsPerKm - 30) else null
    return RecordingSnapshot(
        s.id,
        s.paused,
        preparing,
        busy,
        if (s.bufferLimitReached)
            "Recording stopped to protect unsaved data. " +
                if (storageFailed) "Storage error: Finish & save to retry." else "Finish & save."
        else if (storageFailed) "$status\nStorage error: recent data is not saved" else status,
        gps,
        accuracy,
        savedId,
        s.stepIndex,
        s.plan?.steps?.size ?: 0,
        step?.title ?: if (s.plan != null) "Sections complete" else "Free run",
        step != null,
        s.plan != null,
        s.distance,
        s.moving(at),
        s.sectionDistance(),
        if (step != null) s.sectionAverageSpeed(at)
        else if (s.moving(at) >= 5000 && s.distance > 0) s.distance / (s.moving(at) / 1000.0)
        else null,
        if (s.paused) null else s.currentPace.speedAt(at),
        slow,
        fast,
        s.remainingStepMeters(),
        s.remainingStepSeconds(at),
        heart,
        if (s.paused) null else bio.fresh(bio.cadence, at)?.takeIf { "cadence" in bio.supported },
        if (s.paused) null else heart?.let { bio.zone(it) },
        s.laps.length(),
        bioReport(bio.summary(at, s::moving, s.events.length() * 2 + if (s.ended) 1 else 0)),
        s.plan?.steps?.getOrNull(s.stepIndex + 1)?.let {
            PreviewStage(it.title, it.meters, it.seconds, it.slow, it.fast)
        },
        s.paceMuted,
        s.automaticLaps?.completed?.size ?: 0,
        storageFailed,
        s.ended,
        failedCommand,
    )
}
