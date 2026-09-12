package dev.wilson.pacewatch.contracts

import kotlinx.coroutines.flow.StateFlow

enum class AutoLap(val meters: Double?) {
    OFF(null),
    KM(1000.0),
    MILE(1609.344),
}

enum class DistanceCue {
    OFF,
    KM,
    MILE,
}

enum class CueFlag {
    PACE_VOICE,
    PACE_VIBRATION,
    SECTION_VOICE,
    SECTION_VIBRATION,
    DISTANCE_VOICE,
    DISTANCE_VIBRATION,
    TIME_VOICE,
    TIME_VIBRATION,
}

data class CueOptions(
    val paceVoice: Boolean = true,
    val paceVibration: Boolean = true,
    val sectionVoice: Boolean = true,
    val sectionVibration: Boolean = true,
    val distanceVoice: Boolean = true,
    val distanceVibration: Boolean = true,
    val timeVoice: Boolean = true,
    val timeVibration: Boolean = true,
    val distance: DistanceCue = DistanceCue.OFF,
    val timeMinutes: Int = 0,
    val paceRepeatSeconds: Int = 30,
) {
    init {
        require(timeMinutes in listOf(0, 5, 10, 15))
        require(paceRepeatSeconds in listOf(30, 60, 120))
    }

    fun enabled(flag: CueFlag) =
        when (flag) {
            CueFlag.PACE_VOICE -> paceVoice
            CueFlag.PACE_VIBRATION -> paceVibration
            CueFlag.SECTION_VOICE -> sectionVoice
            CueFlag.SECTION_VIBRATION -> sectionVibration
            CueFlag.DISTANCE_VOICE -> distanceVoice
            CueFlag.DISTANCE_VIBRATION -> distanceVibration
            CueFlag.TIME_VOICE -> timeVoice
            CueFlag.TIME_VIBRATION -> timeVibration
        }

    fun toggle(flag: CueFlag) =
        when (flag) {
            CueFlag.PACE_VOICE -> copy(paceVoice = !paceVoice)
            CueFlag.PACE_VIBRATION -> copy(paceVibration = !paceVibration)
            CueFlag.SECTION_VOICE -> copy(sectionVoice = !sectionVoice)
            CueFlag.SECTION_VIBRATION -> copy(sectionVibration = !sectionVibration)
            CueFlag.DISTANCE_VOICE -> copy(distanceVoice = !distanceVoice)
            CueFlag.DISTANCE_VIBRATION -> copy(distanceVibration = !distanceVibration)
            CueFlag.TIME_VOICE -> copy(timeVoice = !timeVoice)
            CueFlag.TIME_VIBRATION -> copy(timeVibration = !timeVibration)
        }
}

data class Preferences(
    val miles: Boolean = true,
    val target: Int = 360,
    val voice: Boolean = true,
    val zones: List<Int> = emptyList(),
    val countdown: Boolean = false,
    val cues: CueOptions = CueOptions(),
    val autoLap: AutoLap = AutoLap.OFF,
)

data class PlanInfo(
    val id: String,
    val title: String,
    val date: String = "",
    val sections: Int = 0,
    val available: Boolean = true,
    val reason: String = "",
)

data class BioReport(
    val supported: Set<String> = emptySet(),
    val heartAverage: Double? = null,
    val heartMax: Double? = null,
    val cadenceAverage: Double? = null,
    val steps: Long? = null,
    val calories: Double? = null,
    val boundaries: List<Int> = emptyList(),
    val zoneTimes: List<Long> = emptyList(),
    val sensorStopUnconfirmed: Boolean = false,
)

data class SavedRun(
    val id: String,
    val title: String,
    val start: Long,
    val distance: Double,
    val moving: Long,
    val averageSpeed: Double,
    val bio: BioReport? = null,
    val readable: Boolean = true,
    val recoveryAvailable: Boolean = false,
)

data class PlanReadiness(
    val title: String = "Free run",
    val revision: String = "",
    val warning: String = "",
    val fetchedAt: Long? = null,
)

data class PlanCatalog(
    val plans: List<PlanInfo> = emptyList(),
    val fetchedAt: Long? = null,
    val canRefresh: Boolean = false,
)

data class Overview(val preferences: Preferences = Preferences(), val selected: PlanInfo? = null)

data class RecordingSnapshot(
    val id: String? = null,
    val paused: Boolean = false,
    val preparing: Boolean = false,
    val busy: Boolean = false,
    val status: String = "Ready",
    val gps: String = "GPS not checked",
    val gpsAccuracy: Double? = null,
    val savedId: String? = null,
    val sectionIndex: Int = 0,
    val sectionCount: Int = 0,
    val sectionTitle: String = "Free run",
    val hasStep: Boolean = false,
    val hasPlan: Boolean = false,
    val distance: Double = 0.0,
    val moving: Long = 0,
    val sectionDistance: Double = 0.0,
    val averageSpeed: Double? = null,
    val currentSpeed: Double? = null,
    val slow: Double? = null,
    val fast: Double? = null,
    val remainingMeters: Double? = null,
    val remainingSeconds: Double? = null,
    val heart: Double? = null,
    val cadence: Double? = null,
    val zone: Int? = null,
    val laps: Int = 0,
    val bio: BioReport = BioReport(),
    val nextStage: PreviewStage? = null,
    val paceMuted: Boolean = false,
    val automaticLapCount: Int = 0,
    val storageFailed: Boolean = false,
    val ended: Boolean = false,
    val failedCommand: String? = null,
)

interface RecordingController {
    val state: StateFlow<RecordingSnapshot>

    fun startReviewed(target: Int, revision: String) {
        start(false, target)
    }

    fun start(prepare: Boolean, target: Int)

    fun command(action: String)

    fun cancelPreparation()

    suspend fun awaitPreparationCancelled() {
        cancelPreparation()
    }

    suspend fun releaseInterrupted() {}
}

data class UploadStatus(
    val message: String = "Saved on watch",
    val detail: String = "Not queued for Runna",
    val canSend: Boolean = true,
    val canCheck: Boolean = false,
)

data class PreviewStage(
    val title: String,
    val meters: Double,
    val seconds: Double,
    val slow: Double?,
    val fast: Double?,
)

data class WorkoutPreview(
    val id: String?,
    val title: String,
    val stages: List<PreviewStage>,
    val revision: String = "",
    val reason: String = "",
) {
    val knownMeters
        get() = stages.sumOf { it.meters }

    val knownSeconds
        get() = stages.sumOf { it.seconds }

    val totalMeters
        get() = knownMeters.takeIf { stages.isNotEmpty() && stages.all { it.meters > 0 } }

    val totalSeconds
        get() = knownSeconds.takeIf { stages.isNotEmpty() && stages.all { it.seconds > 0 } }
}

data class RunSplit(
    val title: String,
    val distance: Double,
    val moving: Long,
    val slow: Double? = null,
    val fast: Double? = null,
)

data class RunReview(
    val splits: List<RunSplit> = emptyList(),
    val automatic: List<RunSplit> = emptyList(),
    val notice: String = "",
)

data class RoutePoint(val x: Float, val y: Float, val breakBefore: Boolean = false)

data class RoutePreview(
    val points: List<RoutePoint> = emptyList(),
    val recordedPoints: Int = 0,
    val discardedPoints: Int = 0,
    val gaps: Int = 0,
    val simplified: Boolean = false,
    val notice: String = "",
)

interface WorkoutRepository {
    suspend fun route(id: String): RoutePreview = error("Route review unavailable")

    suspend fun review(id: String): RunReview = error("Split review unavailable")

    suspend fun readiness(): PlanReadiness = PlanReadiness()

    suspend fun previewPlan(id: String?): WorkoutPreview = error("Preview unavailable")

    suspend fun selectPreview(preview: WorkoutPreview): Unit =
        error("Preview selection unavailable")

    fun uploadStatus(id: String): kotlinx.coroutines.flow.Flow<UploadStatus> =
        kotlinx.coroutines.flow.flowOf(UploadStatus())

    suspend fun uploadRun(id: String): Unit = error("Upload unavailable")

    suspend fun checkUpload(id: String): Unit = error("Upload unavailable")

    suspend fun resumeUploads() {}

    suspend fun overview(): Overview

    suspend fun plans(): List<PlanInfo>

    suspend fun catalog(): PlanCatalog = PlanCatalog(plans())

    suspend fun refreshPlans(): PlanCatalog = error("Connect Runna to download workouts")

    suspend fun selectPlan(id: String?)

    suspend fun history(): List<SavedRun>

    suspend fun historyPage(offset: Int, limit: Int): List<SavedRun> =
        history().drop(offset).take(limit)

    suspend fun recover(id: String): SavedRun = error("Recovery unavailable")

    suspend fun run(id: String): SavedRun

    suspend fun sendToPhone(id: String): String = error("Phone transfer unavailable")

    suspend fun phoneBackupStatus(id: String): String = "Not sent to phone"

    suspend fun delete(id: String)

    suspend fun preferences(value: Preferences)
}

interface ConnectionRepository {
    suspend fun status(): String

    suspend fun connect(): String

    suspend fun check(): String

    suspend fun signOut(): String
}

data class ReadinessCheck(val label: String, val detail: String, val ready: Boolean? = null)

interface ReadinessController {
    suspend fun inspect(): List<ReadinessCheck>

    suspend fun testCue(): List<ReadinessCheck>
}
