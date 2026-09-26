package dev.wilson.pacewatch.data

import android.content.Context
import dev.wilson.pacewatch.contracts.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LocalSettings(context: Context) {
    private val main = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE)
    private val coaching = context.getSharedPreferences("coaching", Context.MODE_PRIVATE)

    fun claimNotificationPrompt(): Boolean {
        if (coaching.getBoolean("notificationAsked", false)) return false
        coaching.edit().putBoolean("notificationAsked", true).apply()
        return true
    }

    fun read() =
        Preferences(
            main.getBoolean("miles", true),
            main.getInt("target", 360),
            coaching.getBoolean("voice", true),
            coaching.getString("zones", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() },
            coaching.getBoolean("countdown", false),
            readCues(),
            runCatching { AutoLap.valueOf(coaching.getString("auto_lap", "OFF")!!) }
                .getOrDefault(AutoLap.OFF),
        )

    private fun readCues(): CueOptions {
        fun flag(value: CueFlag) = coaching.getBoolean("cue_" + value.name.lowercase(), true)
        return CueOptions(
            flag(CueFlag.PACE_VOICE),
            flag(CueFlag.PACE_VIBRATION),
            flag(CueFlag.SECTION_VOICE),
            flag(CueFlag.SECTION_VIBRATION),
            flag(CueFlag.DISTANCE_VOICE),
            flag(CueFlag.DISTANCE_VIBRATION),
            flag(CueFlag.TIME_VOICE),
            flag(CueFlag.TIME_VIBRATION),
            runCatching { DistanceCue.valueOf(coaching.getString("cue_distance", "OFF")!!) }
                .getOrDefault(DistanceCue.OFF),
            coaching.getInt("cue_time", 0).takeIf { it in listOf(0, 5, 10, 15) } ?: 0,
            coaching.getInt("cue_repeat", 30).takeIf { it in listOf(30, 60, 120) } ?: 30,
        )
    }

    fun write(value: Preferences) {
        require(value.target in 120..1200)
        require(
            value.zones.isEmpty() ||
                value.zones.size == 4 &&
                    value.zones.all { it in 25..250 } &&
                    value.zones.zipWithNext().all { it.first < it.second }
        )
        check(main.edit().putBoolean("miles", value.miles).putInt("target", value.target).commit())
        val editor =
            coaching
                .edit()
                .putString("auto_lap", value.autoLap.name)
                .putBoolean("countdown", value.countdown)
                .putBoolean("voice", value.voice)
                .putString("zones", value.zones.joinToString(","))
                .putString("cue_distance", value.cues.distance.name)
                .putInt("cue_time", value.cues.timeMinutes)
                .putInt("cue_repeat", value.cues.paceRepeatSeconds)
        CueFlag.entries.forEach {
            editor.putBoolean("cue_" + it.name.lowercase(), value.cues.enabled(it))
        }
        check(editor.commit())
    }
}

internal class LocalWorkoutRepository(
    private val files: RecordingFiles,
    private val settings: LocalSettings,
    private val archive: RecordingArchive,
    private val session: RunnaSession? = null,
    private val phone: PhoneTransfer? = null,
    private val uploads: (String) -> kotlinx.coroutines.flow.Flow<UploadStatus> = {
        kotlinx.coroutines.flow.flowOf(UploadStatus())
    },
    private val enqueueUpload: suspend (String) -> Unit = { error("Upload unavailable") },
    private val checkRunUpload: suspend (String) -> Unit = { error("Upload unavailable") },
    private val cancelUpload: suspend (String) -> Unit = {},
    private val resumeRunUploads: suspend () -> Unit = {},
) : WorkoutRepository {
    companion object {
        private val refreshLock = Mutex()
    }

    override suspend fun catalog() =
        withContext(Dispatchers.IO) {
            files.catalog().copy(canRefresh = session?.hasSession() == true)
        }

    override suspend fun refreshPlans(): PlanCatalog =
        refreshLock.withLock {
            withContext(Dispatchers.IO) {
                val connection = session ?: error("Connect Runna to download workouts")
                check(connection.hasSession()) { "Connect Runna to download workouts" }
                val downloaded = connection.downloadPlans()
                currentCoroutineContext().ensureActive()
                files.replaceTrainingPlan(downloaded)
                files.catalog().copy(canRefresh = true)
            }
        }

    override suspend fun readiness() = withContext(Dispatchers.IO) { files.readiness() }

    override suspend fun overview() =
        withContext(Dispatchers.IO) {
            Overview(
                settings.read(),
                files.selectedPlan()?.let {
                    PlanInfo(it.workoutId, it.title, sections = it.steps.size)
                },
            )
        }

    override suspend fun previewPlan(id: String?) =
        withContext(Dispatchers.IO) { files.previewPlan(id) }

    override suspend fun selectPreview(preview: WorkoutPreview) =
        withContext(Dispatchers.IO) { files.selectPreview(preview) }

    override suspend fun plans() = withContext(Dispatchers.IO) { files.plans() }

    override suspend fun selectPlan(id: String?) =
        withContext(Dispatchers.IO) { files.selectPlan(id) }

    override suspend fun history() = historyPage(0, 50)

    override suspend fun historyPage(offset: Int, limit: Int) =
        withContext(Dispatchers.IO) { archive.history(offset, limit) }

    override suspend fun recover(id: String) = withContext(Dispatchers.IO) { archive.recover(id) }

    override suspend fun route(id: String) =
        withContext(Dispatchers.IO) {
            val context = currentCoroutineContext()
            archive.route(id) { context.ensureActive() }
        }

    override suspend fun review(id: String) = withContext(Dispatchers.IO) { archive.review(id) }

    override suspend fun run(id: String) = withContext(Dispatchers.IO) { archive.run(id) }

    override suspend fun sendToPhone(id: String) =
        phone?.send(id) ?: error("Phone transfer unavailable")

    override suspend fun phoneBackupStatus(id: String) = phone?.status(id) ?: "Not sent to phone"

    override fun uploadStatus(id: String) = uploads(id)

    override suspend fun uploadRun(id: String) = enqueueUpload(id)

    override suspend fun checkUpload(id: String) = checkRunUpload(id)

    override suspend fun resumeUploads() = resumeRunUploads()

    override suspend fun delete(id: String) =
        withContext(Dispatchers.IO) {
            cancelUpload(id)
            archive.delete(id)
        }

    override suspend fun preferences(value: Preferences) =
        withContext(Dispatchers.IO) { settings.write(value) }
}

class RunnaConnectionRepository(
    context: Context,
    private val canChangeAccount: () -> Boolean = { true },
) : ConnectionRepository {
    private val receiver = WatchAccountReceiver(context)
    private val session = RunnaSession(context)

    override suspend fun status() =
        withContext(Dispatchers.IO) {
            session.removeLegacySetup()
            when {
                session.hasSession() -> "Session saved. Check connection to verify."
                else ->
                    "Open Runna account in Pace Watch on your phone, then receive the account here."
            }
        }

    private suspend fun connectionRequest(block: suspend () -> String) =
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (error: java.io.IOException) {
                throw IllegalStateException(
                    "Could not connect to Runna. Check internet or try linking again.",
                    error,
                )
            }
        }

    override suspend fun connect() = connectionRequest {
        check(canChangeAccount()) { "Finish the recording before linking an account" }
        session.removeLegacySetup()
        receiver.receive { value, active ->
            session.acceptPhoneSession(value) { active() && canChangeAccount() }
        }
    }

    override suspend fun check() = connectionRequest { session.checkConnection() }

    override suspend fun signOut() =
        withContext(Dispatchers.IO) {
            check(canChangeAccount()) { "Finish the recording before signing out" }
            session.signOut()
            "Signed out on this watch"
        }
}
