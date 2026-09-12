package dev.wilson.pacewatch

import android.os.Build
import android.os.Bundle
import androidx.compose.runtime.*
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import dev.wilson.pacewatch.presentation.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** Debug-only emulator fixture wired through the same contracts as production. */
class PreviewActivity : MainActivity() {
    private val scenario
        get() = intent.getStringExtra("scenario") ?: "ready"

    private var musicPlaying by mutableStateOf(true)
    private var musicTrack by mutableStateOf("Evening miles")
    override val previewMusic: MusicState?
        get() =
            if (scenario.startsWith("music"))
                MusicState(
                    access = true,
                    player = "Demo player",
                    title =
                        if (scenario == "music-long" && musicTrack == "Evening miles")
                            "A very long track title that should wrap without pushing controls off the watch"
                        else musicTrack,
                    artist = "Local music preview",
                    playing = musicPlaying,
                    canToggle = true,
                    canPrevious = false,
                    canNext = true,
                )
            else null

    override fun dispatchMusic(action: MusicAction) {
        if (!scenario.startsWith("music")) {
            super.dispatchMusic(action)
            return
        }
        when (action) {
            MusicAction.TOGGLE -> musicPlaying = !musicPlaying
            MusicAction.NEXT -> musicTrack = "Next track"
            else -> Unit
        }
    }

    override fun initialScreen(): Screen? =
        if (scenario.startsWith("design-"))
            Screen.valueOf(scenario.removePrefix("design-").uppercase())
        else if (scenario.startsWith("readiness")) Screen.READINESS
        else if (scenario.startsWith("account")) Screen.CONNECTION
        else if (scenario.startsWith("plans")) Screen.PLANS
        else if (scenario in setOf("history-many", "interrupted")) Screen.HISTORY else null

    override val previewAmbient
        get() = scenario == "ambient"

    override fun dispatch(action: Action) {
        dispatchPreview(action)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (
            !Build.FINGERPRINT.contains("generic") &&
                !Build.MODEL.contains("sdk_gphone") &&
                !Build.HARDWARE.contains("ranchu")
        )
            finish()
    }

    override fun dependencies(): AppDependencies {
        val at = 1800000000000L
        val plan =
            WorkoutPlan(
                JSONObject(
                        """{"version":1,"title":"Tempo run","steps":[{"id":"warm","title":"Warm up","meters":1609.344},{"id":"tempo","title":"Tempo","meters":1609.344,"minSpeed":2.82,"maxSpeed":2.98},{"id":"cool","title":"Cool down","meters":1609.344}]}"""
                    )
                    .apply {
                        if (scenario == "ready-long")
                            put(
                                "title",
                                "Long progression run with warm up, controlled intervals and a relaxed cool down",
                            )
                    }
            )
        val files = RecordingFiles(filesDir)
        val settings = LocalSettings(this)
        var selected: WorkoutPlan? = plan
        var interrupted: RunSession? = null
        var phoneSent = false
        val upload =
            MutableStateFlow(
                when (scenario) {
                    "upload-auth" ->
                        UploadStatus(
                            "Runna sign-in needed",
                            "Link the same Runna account, then check again. Your recording is retained.",
                            false,
                            true,
                        )
                    "upload-uncertain" ->
                        UploadStatus(
                            "Awaiting Runna",
                            "Delivery is unconfirmed. Check again; the app will not resend an uncertain upload.",
                            false,
                            true,
                        )
                    else -> UploadStatus()
                }
            )
        val repository =
            object : WorkoutRepository {
                private var detailAttempts = 0

                private suspend fun checkDetailRead() {
                    if (scenario == "finished-detail-loading")
                        kotlinx.coroutines.awaitCancellation()
                    check(scenario != "finished-detail-retry" || detailAttempts++ > 0) {
                        "Could not load details. Try again."
                    }
                }

                override suspend fun route(id: String): RoutePreview {
                    checkDetailRead()
                    if (scenario == "finished-old")
                        return RoutePreview(notice = "No usable GPS points were saved.")
                    val route = RouteReducer(100, 1000, 200000, emptyList())
                    repeat(100) { i ->
                        route.add(
                            1000 + i * 1000L + (if (i > 49) 30000 else 0),
                            40.0 + kotlin.math.sin(i / 15.0) * .01,
                            -88.0 + i * .0002,
                        )
                    }
                    return route.finish()
                }

                override suspend fun review(id: String): RunReview {
                    checkDetailRead()
                    if (scenario == "finished-long-review")
                        return RunReview(
                            (1..24).map {
                                RunSplit("Section %02d".format(it), 200.0, 60000, 3.0, 4.0)
                            },
                            (1..12).map { RunSplit("Auto lap %02d".format(it), 1000.0, 300000) },
                        )
                    return if (scenario == "finished-old")
                        RunReview(
                            listOf(RunSplit("Lap 1", 2500.0, 900000)),
                            notice = "Targets were not saved with this recording.",
                        )
                    else
                        RunReview(
                            listOf(
                                RunSplit("Warm up", 1000.0, 400000),
                                RunSplit("Fast", 1000.0, 300000, 3.0, 4.0),
                                RunSplit("Recovery", 500.0, 240000),
                                RunSplit("Fast", 1000.0, 400000, 3.0, 4.0),
                                RunSplit("Finish", 1000.0, 220000, 3.0, 4.0),
                            ),
                            listOf(
                                RunSplit("Auto lap 1", 1609.344, 550000),
                                RunSplit("Final remainder", 890.656, 300000),
                            ),
                        )
                }

                override suspend fun readiness() =
                    PlanReadiness(
                        selected?.title ?: "Free run",
                        if (selected != null) "demo" else "",
                        if (scenario == "readiness-stale")
                            "Workout changed. Start uses the saved version. Choose workout to update it."
                        else "",
                        System.currentTimeMillis(),
                    )

                override suspend fun previewPlan(id: String?): WorkoutPreview {
                    if (id == "locked")
                        return WorkoutPreview(
                            id,
                            "Long run",
                            emptyList(),
                            reason = "Workout is locked in Runna",
                        )
                    return WorkoutPreview(
                        id,
                        "Tempo run",
                        listOf(
                            PreviewStage("Warm up", 1000.0, 0.0, null, null),
                            PreviewStage("Fast", 400.0, 0.0, 3.0, 4.0),
                            PreviewStage("Recover", 0.0, 60.0, null, null),
                            PreviewStage("Fast", 400.0, 0.0, 3.0, 4.0),
                            PreviewStage("Recover", 0.0, 60.0, null, null),
                        ),
                    )
                }

                override suspend fun selectPreview(preview: WorkoutPreview) {
                    selected = plan
                }

                override fun uploadStatus(id: String) = upload

                override suspend fun uploadRun(id: String) {
                    upload.value =
                        UploadStatus(
                            "Queued for Runna",
                            "Uploads when connected, with enough battery, and while no run is recording.",
                            false,
                            true,
                        )
                }

                override suspend fun checkUpload(id: String) {
                    upload.value =
                        UploadStatus(
                            "Received by Runna",
                            "The matching activity is present. Check Pace Insights in Runna.",
                            false,
                        )
                }

                override suspend fun sendToPhone(id: String): String {
                    kotlinx.coroutines.delay(600)
                    phoneSent = true
                    return "Queued for phone. Check receipt after transfer."
                }

                override suspend fun phoneBackupStatus(id: String) =
                    if (phoneSent) "Phone received this backup" else "Not sent to phone"

                private var overviewAttempts = 0

                override suspend fun overview(): Overview {
                    if (scenario == "ready-loading") kotlinx.coroutines.awaitCancellation()
                    if (scenario == "ready-retry" && overviewAttempts++ == 0)
                        error("Could not load saved workout. Try again.")
                    return Overview(
                        settings.read(),
                        selected?.let { PlanInfo("demo", it.title, sections = it.steps.size) },
                    )
                }

                override suspend fun plans() =
                    if (scenario.startsWith("plans"))
                        listOf(
                            PlanInfo("demo", "Tempo run", "Sep 12", 3),
                            PlanInfo(
                                "locked",
                                "Long run",
                                "Sep 14",
                                available = false,
                                reason = "Workout is locked in Runna",
                            ),
                        )
                    else listOf(PlanInfo("demo", "Tempo run", sections = 3))

                override suspend fun catalog() =
                    PlanCatalog(plans(), System.currentTimeMillis(), scenario.startsWith("plans"))

                override suspend fun refreshPlans(): PlanCatalog {
                    kotlinx.coroutines.delay(1500)
                    if (scenario == "plans-offline") error("Offline")
                    return catalog()
                }

                override suspend fun selectPlan(id: String?) {
                    selected = if (id == null) null else plan
                }

                private var historyAttempts = 0
                private var pageAttempts = 0

                override suspend fun historyPage(offset: Int, limit: Int): List<SavedRun> {
                    if (scenario != "ready-history-pages") return history().drop(offset).take(limit)
                    check(offset != 50 || pageAttempts++ > 0) {
                        "Could not load more runs. Try again."
                    }
                    return (offset until minOf(offset + limit, 75)).map {
                        SavedRun("page-$it", "Run $it", at - it * 86400000L, 2650.0, 900000, 2.9)
                    }
                }

                override suspend fun history(): List<SavedRun> =
                    if (scenario == "ready-history-retry") {
                        check(historyAttempts++ > 0) { "Saved runs unavailable. Try again." }
                        emptyList()
                    } else
                        when {
                            scenario == "history-many" ->
                                (0 until 250).map {
                                    SavedRun(
                                        "preview-$it",
                                        "Run $it",
                                        at - it * 86400000L,
                                        2650.0,
                                        900000,
                                        2.9,
                                    )
                                }
                            interrupted != null ->
                                listOf(
                                    SavedRun(
                                        interrupted!!.id,
                                        "Interrupted tempo",
                                        at - 900000,
                                        2650.0,
                                        900000,
                                        2.9,
                                        recoveryAvailable = true,
                                    )
                                )
                            else -> files.history()
                        }

                override suspend fun recover(id: String): SavedRun {
                    val s = interrupted ?: error("No interrupted fixture")
                    check(s.id == id)
                    s.finish(at)
                    files.save(s, at, 1.0, .9)
                    interrupted = null
                    return files.run(id)
                }

                override suspend fun run(id: String) =
                    if (scenario == "history-many" || interrupted?.id == id)
                        history().first { it.id == id }
                    else files.run(id)

                override suspend fun delete(id: String) = files.delete(id)

                override suspend fun preferences(value: Preferences) = settings.write(value)
            }
        val controller =
            object : RecordingController {
                var sample: RunSession? = null
                var currentTime = at
                var message = "Ready"
                var saved: String? = null
                override val state =
                    MutableStateFlow(
                        RecordingSnapshot(
                            gps = if (scenario == "readiness-unavailable") "GPS off" else "GPS good"
                        )
                    )

                fun publish() {
                    state.value =
                        recordingSnapshot(
                            sample,
                            currentTime,
                            message,
                            if (scenario == "gps-low") "GPS weak" else "GPS good",
                            5.0,
                            savedId = saved,
                            storageFailed = scenario == "storage-error" && sample != null,
                        )
                }

                fun makeRun() {
                    sample =
                        RunSession(
                                at - 900000,
                                "LOCAL UI TEST",
                                360,
                                selected,
                                RunBiometrics(
                                    if (scenario == "unsupported") emptySet()
                                    else setOf("heart", "cadence", "steps", "calories"),
                                    listOf(120, 140, 160, 180),
                                ),
                                autoLapMeters = if (scenario == "auto-laps") 1000.0 else null,
                            )
                            .apply {
                                metrics(1609.344, 2.9)
                                advanceStep(at - 360000, true)
                                metrics(2650.0, 2.9)
                                speedSample(
                                    at,
                                    if (scenario == "fast") 3.4
                                    else if (scenario == "slow") 2.5 else 2.9,
                                )
                                if (scenario == "auto-laps") metricsAt(at, 2650.0, 2.9)
                                for (i in 0..900) {
                                    val t = at - 900000 + i * 1000
                                    hr(t, 148.0)
                                    biometrics.sample(biometrics.cadence, t, 172.0)
                                }
                                biometrics.totals(2580, 215.0)
                            }
                    message = "Recording"
                    saved = null
                }

                init {
                    if (
                        !scenario.startsWith("design-") &&
                            !scenario.startsWith("readiness") &&
                            !scenario.startsWith("account") &&
                            !scenario.startsWith("plans") &&
                            !scenario.startsWith("ready") &&
                            scenario != "history-many"
                    ) {
                        makeRun()
                        if (scenario == "last-section") sample!!.advanceStep(at, true)
                        if (scenario == "paused") sample!!.pause(at)
                        if (scenario == "buffer-limit")
                            sample!!.acceptSampleBatch(Long.MAX_VALUE, at)
                        if (scenario == "stale") currentTime += 20000
                        if (scenario == "gps-low") sample!!.currentPace.reset()
                        if (scenario == "complete") {
                            sample!!.advanceStep(at, true)
                            sample!!.advanceStep(at, true)
                        }
                        if (scenario == "interrupted") {
                            interrupted = sample
                            sample = null
                            message = "Ready"
                        }
                        if (scenario.startsWith("finished") || scenario.startsWith("upload-")) {
                            val s = sample!!
                            s.finish(at)
                            files.save(s, at, 1.0, .9)
                            saved = s.id
                            sample = null
                            message = "Saved on watch"
                        }
                    }
                    publish()
                }

                override fun start(prepare: Boolean, target: Int) {
                    if (!prepare) makeRun()
                    publish()
                }

                override fun cancelPreparation() {}

                override fun command(action: String) {
                    val s = sample ?: return
                    when (action) {
                        "pause" -> {
                            s.pause(currentTime)
                            message = "Paused"
                        }
                        "resume" -> {
                            s.resume(currentTime)
                            s.speedSample(currentTime, 2.9)
                            message = "Recording"
                        }
                        "pace_mute" -> {
                            s.paceMuted = !s.paceMuted
                            s.currentPace.resetGuidance()
                        }
                        "lap" -> s.advanceStep(currentTime, true)
                        "discard" -> {
                            sample = null
                            message = "Recording discarded"
                        }
                        "finish" -> {
                            s.finish(currentTime)
                            files.save(s, currentTime, 1.0, .9)
                            saved = s.id
                            sample = null
                            message = "Saved on watch"
                        }
                    }
                    publish()
                }
            }
        val account =
            object : ConnectionRepository {
                override suspend fun status() =
                    "Open Runna account in Pace Watch on your phone, then receive the account here."

                override suspend fun connect(): String {
                    if (scenario == "account-wait") kotlinx.coroutines.awaitCancellation()
                    return "Connected to Runna. Open Training plan to download your runs."
                }

                override suspend fun check() = connect()

                override suspend fun signOut() = "Preview: signed out"
            }
        return AppDependencies(
            controller,
            repository,
            account,
            object : ReadinessController {
                private var inspections = 0
                private var cueAttempts = 0

                override suspend fun inspect(): List<ReadinessCheck> {
                    if (scenario == "readiness-unavailable")
                        return listOf(
                            ReadinessCheck(
                                "Watch location",
                                "Enable Location in watch Settings",
                                false,
                            ),
                            ReadinessCheck(
                                "Run permissions",
                                "Tap GPS check or Start to grant access",
                                false,
                            ),
                            ReadinessCheck("GPS & distance", "Not supported for running", false),
                            ReadinessCheck("Heart rate", "Not supported"),
                            ReadinessCheck("Vibration", "Not available", false),
                        )
                    if (scenario == "ready-readiness-loading")
                        kotlinx.coroutines.awaitCancellation()
                    if (scenario == "ready-readiness-retry" && inspections++ == 0)
                        error("Unable to check watch readiness. Try again.")
                    if (scenario == "readiness-retry" && inspections++ == 1)
                        error("Unable to refresh checks. Try again.")
                    return listOf(
                        ReadinessCheck(
                            "Watch location",
                            "Enabled; GPS fix is shown separately",
                            true,
                        ),
                        ReadinessCheck(
                            "Heart rate",
                            "Available during recording; snug watch fit helps",
                            true,
                        ),
                        ReadinessCheck(
                            "Connected audio",
                            "Watch speaker, Bluetooth headphones. Test cues to check what you hear.",
                        ),
                        ReadinessCheck("Vibration", "Available; test to check what you feel", true),
                    )
                }

                override suspend fun testCue(): List<ReadinessCheck> {
                    if (scenario == "readiness-unavailable" && cueAttempts++ == 0)
                        error("Synthetic cue failure")
                    kotlinx.coroutines.delay(1200)
                    // Production wording with synthetic completion; no device cues are requested
                    // here.
                    return listOf(
                        ReadinessCheck("Voice test", "Finished; check you heard it", true),
                        ReadinessCheck("Vibration", "Requested; check you felt it", true),
                    )
                }
            },
        )
    }
}
