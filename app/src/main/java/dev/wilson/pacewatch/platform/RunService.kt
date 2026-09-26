package dev.wilson.pacewatch.platform

import android.app.*
import android.content.Intent
import android.media.AudioManager
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.*
import androidx.wear.ongoing.OngoingActivity
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.guava.await

class RunService : Service() {
    companion object {
        @Volatile
        var current: RunService? = null
            private set
    }

    private var status = "Ready"
    private var failedCommand: String? = null
    private var commandError: String? = null
    private var session: RunSession? = null
    private val owner = RecorderThread()
    @Volatile private var destroyed = false
    private val files by lazy { RecordingFiles(filesDir) }
    private val settings by lazy { LocalSettings(this) }
    private val archive by lazy { ArchiveProvider.get(this) }
    private val persistence by lazy { JournalPersistence(archive, scope) }
    private var journal: RecordingJournal? = null
    private var savedId: String? = null
    private var bufferFinishPending = false

    private fun finishBufferStopWhenIdle() {
        if (session == null) bufferFinishPending = false
        else if (bufferFinishPending && !busy) command("finish")
    }

    private fun publish() {
        owner.checkOwner()
        if (current !== this && current != null) return
        RecordingBus.mutable.value =
            recordingSnapshot(
                session,
                now(),
                commandError ?: status,
                gps.label(now()),
                gps.accuracy,
                preparing,
                busy,
                savedId,
                persistence.storageFailed,
                failedCommand,
            )
    }

    private val scope = CoroutineScope(SupervisorJob() + owner.dispatcher)
    private val client by lazy { HealthServices.getClient(this).exerciseClient }
    private var batteryStart = 1.0
    private var preparing = false
    private val gps = GpsStatus()
    private var busy = false
    private var preparationJob: Job? = null
    private var speech: TextToSpeech? = null
    private var speechReady = false
    private val cueFocus by lazy {
        CueAudioFocus(getSystemService(AudioManager::class.java), owner.handler) { speech?.stop() }
    }
    private var lastCueKind: CueKind? = null
    private var distanceGoalsSupported = false
    private val timedStepWakeLock by lazy {
        (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "PaceWatch:timed-section",
        )
    }

    private fun updateTimedWakeLock() {
        val s = session
        if (s != null && !s.paused && !s.ended && (s.currentStep?.seconds ?: 0.0) > 0) {
            if (!timedStepWakeLock.isHeld)
                timedStepWakeLock.acquire(
                    ((s.remainingStepSeconds(now()) ?: 0.0) * 1000).toLong() + 10000
                )
        } else if (timedStepWakeLock.isHeld) timedStepWakeLock.release()
    }

    private fun scheduleSection() {
        updateTimedWakeLock()
        val s = session ?: return
        val left = s.remainingStepMeters() ?: return
        if (distanceGoalsSupported && left > 0)
            scope.launch {
                try {
                    client
                        .addGoalToActiveExerciseAsync(
                            ExerciseGoal.createOneTimeGoal(
                                DataTypeCondition(
                                    DataType.DISTANCE_TOTAL,
                                    s.distance + left,
                                    ComparisonType.GREATER_THAN_OR_EQUAL,
                                )
                            )
                        )
                        .awaitSensorResponse()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("PaceWatch", "Distance milestone unavailable: ${e.javaClass.simpleName}")
                }
            }
    }

    private fun advanceSection(force: Boolean = false) {
        val s = session ?: return
        if (s.advanceStep(now(), force)) {
            speech?.stop()
            cueFocus.close()
            s.cuePolicy.section(s, now(), settings.read())?.let { deliver(it) }
            if (timedStepWakeLock.isHeld) timedStepWakeLock.release()
            scheduleSection()
        }
    }

    private fun deliver(cue: CoachingCue) {
        if (!cue.voice) {
            speech?.stop()
            cueFocus.close()
        }
        lastCueKind = cue.kind
        if (cue.vibrate) {
            if (cue.kind == CueKind.SECTION)
                (getSystemService(VIBRATOR_SERVICE) as Vibrator).vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 250, 150, 250), -1)
                )
            else buzz()
        }
        if (cue.voice) speak(cue.text)
    }

    private fun speak(text: String) {
        if (speechReady) {
            val id = cueFocus.begin() ?: return
            val result = speech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            if (result != TextToSpeech.SUCCESS) cueFocus.finish(id)
            Log.d("PaceWatch", "Speech request result=$result")
        } else Log.d("PaceWatch", "Speech skipped: ready=$speechReady")
    }

    private val epochAtBoot = System.currentTimeMillis() - SystemClock.elapsedRealtime()
    private var platformEnded = false

    private fun now() = epochAtBoot + SystemClock.elapsedRealtime()

    private fun battery() =
        (getSystemService(BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .coerceIn(0, 100) / 100.0

    private fun timestamp(boot: java.time.Duration) = epochAtBoot + boot.toMillis()

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        current = this
        scope.launch {
            speech =
                TextToSpeech(this@RunService) { result ->
                    scope.launch {
                        if (result == TextToSpeech.SUCCESS) {
                            speechReady =
                                (speech?.setLanguage(Locale.US)
                                    ?: TextToSpeech.LANG_NOT_SUPPORTED) >= 0
                            speech?.setAudioAttributes(cueFocus.attributes)
                            speech?.setOnUtteranceProgressListener(
                                object : UtteranceProgressListener() {
                                    override fun onStart(utteranceId: String?) {}

                                    override fun onDone(utteranceId: String?) {
                                        scope.launch { cueFocus.finish(utteranceId) }
                                    }

                                    @Deprecated("Required by TTS")
                                    override fun onError(utteranceId: String?) {
                                        scope.launch { cueFocus.finish(utteranceId) }
                                    }

                                    override fun onStop(
                                        utteranceId: String?,
                                        interrupted: Boolean,
                                    ) {
                                        scope.launch { cueFocus.finish(utteranceId) }
                                    }
                                }
                            )
                        }
                    }
                }
        }
        scope.launch {
            while (isActive) {
                delay(1000)
                publish()
                val s = session ?: continue
                if (!s.paused && !s.ended && !busy) {
                    advanceSection()
                    s.cuePolicy.poll(s, now(), settings.read(), speech?.isSpeaking == true)?.let {
                        deliver(it)
                    }
                }
            }
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("run", "Recording", NotificationManager.IMPORTANCE_LOW)
        )
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent()
                    .setClassName(packageName, "dev.wilson.pacewatch.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Pace Watch")
                .setContentText("Run in progress")
                .setContentIntent(open)
                .setCategory("workout")
                .setOngoing(true)
        OngoingActivity.Builder(this, 1, notification)
            .setStaticIcon(android.R.drawable.ic_media_play)
            .setTouchIntent(open)
            .build()
            .apply(this)
        startForeground(1, notification.build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action in listOf("start", "prepare")) {
            val target = intent!!.getIntExtra("target", 360)
            val prepare = intent.action == "prepare"
            val revision = intent.getStringExtra("planRevision")
            scope.launch {
                if (session != null || destroyed) return@launch
                val previous = preparationJob
                busy = true
                publish()
                preparationJob =
                    scope.launch {
                        previous?.join()
                        if (session == null) start(target, prepare, revision)
                    }
            }
        }
        return START_NOT_STICKY
    }

    // These documented constants are exposed through a restricted Kotlin companion in Health
    // Services 1.0.0.
    // https://developer.android.com/health-and-fitness/health-services/active-data
    @android.annotation.SuppressLint("RestrictedApi")
    private suspend fun start(target: Int, prepare: Boolean = false, revision: String? = null) {
        if (prepare && preparing) {
            busy = false
            publish()
            return
        }
        busy = true
        status = "Checking watch sensors..."
        publish()
        try {
            val plan =
                if (prepare) null
                else
                    withContext(Dispatchers.IO) {
                        files.selectedForStart(
                            revision ?: error("Review the workout before starting")
                        )
                    }
            ensureExerciseAvailable(client, preparing)
            platformEnded = false
            val capabilities = client.getCapabilitiesAsync().awaitSensorResponse()
            if (ExerciseType.RUNNING !in capabilities.supportedExerciseTypes)
                error("Running is unavailable on this device")
            val supported =
                capabilities.getExerciseTypeCapabilities(ExerciseType.RUNNING).supportedDataTypes
            distanceGoalsSupported =
                DataType.DISTANCE_TOTAL in
                    capabilities.getExerciseTypeCapabilities(ExerciseType.RUNNING).supportedGoals
            val types =
                recordingDataTypes(
                    supported,
                    checkSelfPermission(android.Manifest.permission.BODY_SENSORS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED,
                )
            if (
                DataType.LOCATION !in types ||
                    (DataType.DISTANCE_TOTAL !in types && DataType.DISTANCE !in types)
            )
                error("GPS/distance recording unavailable")
            if (
                !(getSystemService(LOCATION_SERVICE) as android.location.LocationManager)
                    .isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)
            )
                error("Enable Location in watch Settings")
            client.setUpdateCallback(owner.executor, callback)
            if (prepare) {
                preparing = true
                client
                    .prepareExerciseAsync(
                        WarmUpConfig(ExerciseType.RUNNING, setOf(DataType.LOCATION))
                    )
                    .awaitSensorResponse()
                status = "GPS check active"
                return
            }
            preparing = false
            withContext(Dispatchers.IO) { files.preserveInterrupted() }
            savedId = null
            val optional = mutableSetOf<String>()
            if (DataType.HEART_RATE_BPM in types) optional.add("heart")
            if (DataType.STEPS_PER_MINUTE in types) optional.add("cadence")
            if (DataType.STEPS_TOTAL in types) optional.add("steps")
            if (DataType.CALORIES_TOTAL in types) optional.add("calories")
            if (DataType.ELEVATION_GAIN_TOTAL in types) optional.add("elevation")
            val zones = settings.read().zones
            batteryStart = battery()
            session =
                RunSession(
                    now(),
                    "${Build.MANUFACTURER} ${Build.MODEL}",
                    target,
                    plan,
                    RunBiometrics(optional, zones, retainHistory = false),
                    retainHistory = false,
                    timestamped = true,
                    autoLapMeters = settings.read().autoLap.meters,
                )
            journal = RecordingJournal(requireNotNull(session))
            client
                .startExerciseAsync(
                    ExerciseConfig(
                        ExerciseType.RUNNING,
                        types,
                        isAutoPauseAndResumeEnabled = false,
                        isGpsEnabled = true,
                    )
                )
                .awaitSensorResponse()
            scheduleSection()
            Log.i("PaceWatch", "Requested metrics: ${types.joinToString()}")
            status = "Recording"
            try {
                checkpointNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                publish()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = e.message ?: "Could not start"
            recoverUnconfirmedStart()
        } finally {
            busy = false
            publish()
            finishBufferStopWhenIdle()
        }
    }

    // Same documented ownership constants as ensureExerciseAvailable; Kotlin companion is
    // restricted in 1.0.0.
    @android.annotation.SuppressLint("RestrictedApi")
    private suspend fun recoverUnconfirmedStart() {
        val s = session
        if (s == null) {
            stopSelf()
            return
        }
        val ownership =
            try {
                client.getCurrentExerciseInfoAsync().awaitSensorResponse().exerciseTrackedStatus
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        val noOwnedExercise =
            ownership == ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS ||
                ownership == ExerciseTrackedStatus.OTHER_APP_IN_PROGRESS
        // A new session already contains its zero-distance timestamp anchor.
        if (
            noOwnedExercise &&
                s.bufferedSampleEntries == 1 &&
                s.distance == 0.0 &&
                s.lastSample == 0L
        ) {
            session = null
            stopSelf()
            return
        }
        platformEnded = noOwnedExercise
        if (ownership == ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS) {
            try {
                client.pauseExerciseAsync().awaitSensorResponse()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep accepted data even when the platform state cannot be confirmed.
            }
        }
        s.pause(now())
        speech?.stop()
        cueFocus.close()
        updateTimedWakeLock()
        status = "Start not confirmed; finish or discard"
        try {
            checkpointNow()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // JournalPersistence keeps its storage-failure warning and accepted samples.
        }
    }

    suspend fun awaitPreparationCancelled() =
        withContext(owner.dispatcher) {
            preparationJob?.join()
            if (!preparing || session != null) return@withContext
            busy = true
            publish()
            try {
                client.endExerciseAsync().awaitSensorResponse()
                preparing = false
                status = "Ready"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A terminal callback can confirm the stop even if its response was lost.
                if (preparing) throw e
                status = "Ready"
            } finally {
                busy = false
                publish()
            }
        }

    fun cancelPreparation() {
        scope.launch {
            if (destroyed) return@launch
            val previous = preparationJob
            preparationJob =
                scope.launch {
                    previous?.join()
                    // Only idle preparation is stopped here; replacement awaits cancellation
                    // directly.
                    if (session == null) {
                        busy = true
                        try {
                            if (preparing) client.endExerciseAsync().awaitSensorResponse()
                            preparing = false
                            status = "Ready"
                            stopSelf()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (preparing) status = "Could not stop GPS check"
                            else {
                                status = "Ready"
                                stopSelf()
                            }
                        } finally {
                            busy = false
                            publish()
                        }
                    }
                }
        }
    }

    fun command(action: String) {
        scope.launch {
            if (destroyed || busy || session == null) return@launch
            busy = true
            val s =
                session
                    ?: run {
                        busy = false
                        return@launch
                    }
            publish()
            try {
                when (action) {
                    "pause" -> {
                        client.pauseExerciseAsync().awaitSensorResponse()
                        s.pause(now())
                        speech?.stop()
                        cueFocus.close()
                        updateTimedWakeLock()
                        status = "Paused"
                    }
                    "resume" -> {
                        check(!s.ended) { "Recording has stopped; finish and save it" }
                        client.resumeExerciseAsync().awaitSensorResponse()
                        s.resume(now())
                        updateTimedWakeLock()
                        status = "Recording"
                    }
                    "save_local" -> {
                        check(failedCommand != null) {
                            "Local recovery is only available after a failed command"
                        }
                        bufferFinishPending = false
                        s.sensorStopUnconfirmed = !platformEnded
                        val stoppedAt = now()
                        s.pause(stoppedAt)
                        s.finish(stoppedAt)
                        speech?.stop()
                        cueFocus.close()
                        updateTimedWakeLock()
                        saveFinished()
                        status =
                            if (s.sensorStopUnconfirmed)
                                "Saved locally; sensor stop was not confirmed"
                            else "Saved on watch"
                        failedCommand = null
                        commandError = null
                        session = null
                        stopSelf()
                    }
                    "discard" -> {
                        bufferFinishPending = false
                        if (!platformEnded) releaseOwnedExercise(client)
                        platformEnded = true
                        persistence.discard(s.id)
                        status = "Recording discarded"
                        session = null
                        stopSelf()
                    }
                    "pace_mute" -> {
                        s.paceMuted = !s.paceMuted
                        s.currentPace.resetGuidance()
                        if (lastCueKind == CueKind.PACE) {
                            speech?.stop()
                            cueFocus.close()
                            (getSystemService(VIBRATOR_SERVICE) as Vibrator).cancel()
                        }
                    }
                    "lap" -> {
                        check(!s.ended) { "Recording has stopped; finish and save it" }
                        if (s.currentStep != null) advanceSection(true)
                        else {
                            s.lap(now())
                            buzz()
                        }
                    }
                    "finish" -> {
                        bufferFinishPending = false
                        if (!platformEnded) {
                            if (!s.paused) {
                                client.pauseExerciseAsync().awaitSensorResponse()
                                s.pause(now())
                            }
                            releaseOwnedExercise(client)
                        }
                        platformEnded = true
                        s.finish(now())
                        saveFinished()
                        status =
                            if (s.bufferLimitReached)
                                "Saved on watch; recording stopped to protect unsaved data"
                            else if (s.droppedRouteSamples == 0) "Saved on watch"
                            else
                                "Saved on watch; ${s.droppedRouteSamples} route points lacked matching distance or speed"
                        session = null
                        stopSelf()
                    }
                }
                if (session != null && action != "pace_mute") checkpointNow()
                if (action in setOf("pause", "resume", "finish", "discard")) {
                    failedCommand = null
                    commandError = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status =
                    if (action == "save_local" || (action == "finish" && persistence.storageFailed))
                        "Could not save locally. Your data is retained; try again."
                    else e.message ?: "Action failed; recording retained"
                if (action in setOf("pause", "resume", "finish", "discard", "save_local")) {
                    if (action == "save_local" || !persistence.storageFailed) failedCommand = action
                    commandError = status
                }
            } finally {
                busy = false
                publish()
                finishBufferStopWhenIdle()
            }
        }
    }

    private val callback =
        object : ExerciseUpdateCallback {
            override fun onRegistered() {
                owner.checkOwner()
            }

            override fun onRegistrationFailed(throwable: Throwable) {
                owner.checkOwner()
                if (destroyed) return
                status = "Sensor registration failed"
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) {}

            @android.annotation.SuppressLint("RestrictedApi")
            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) {
                owner.checkOwner()
                if (destroyed) return
                if (dataType == DataType.LOCATION) {
                    gps.off = availability == LocationAvailability.NO_GNSS
                    gps.acquired =
                        availability == LocationAvailability.ACQUIRED_TETHERED ||
                            availability == LocationAvailability.ACQUIRED_UNTETHERED
                }
            }

            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                owner.checkOwner()
                if (destroyed) return
                val metrics = update.latestMetrics
                metrics.getData(DataType.LOCATION).forEach {
                    gps.fix(
                        timestamp(it.timeDurationFromBoot),
                        (it.accuracy as? LocationAccuracy)?.horizontalPositionErrorMeters,
                    )
                }
                val s =
                    session
                        ?: run {
                            // Preparation is not an owned active exercise. Its terminal callback is
                            // authoritative even if the end request's response is lost.
                            if (preparing && update.exerciseStateInfo.state.isEnded) {
                                preparing = false
                                status = "GPS check ended"
                                publish()
                            }
                            return
                        }
                if (s.ended) return
                if (!ingestExerciseMetrics(s, metrics, now(), ::timestamp)) {
                    bufferFinishPending = true
                    speech?.stop()
                    cueFocus.close()
                    buzz()
                    updateTimedWakeLock()
                    publish()
                    finishBufferStopWhenIdle()
                    return
                }
                val state = update.exerciseStateInfo.state
                val wasPaused = s.paused
                // A command response can fail after the platform has already changed state.
                // Consume terminal state callbacks even while that command is still busy.
                when {
                    state.isEnded -> {
                        platformEnded = true
                        s.pause(now())
                    }
                    state == ExerciseState.USER_PAUSED || state == ExerciseState.AUTO_PAUSED ->
                        s.pause(now())
                    state == ExerciseState.ACTIVE -> s.resume(now())
                }
                if (s.paused != wasPaused) {
                    if (s.paused) {
                        speech?.stop()
                        cueFocus.close()
                    }
                    updateTimedWakeLock()
                }
                if (!s.paused && s.lastSample > 0) status = "Recording"
                advanceSection()
                if (state.isEnded && !busy) {
                    status = "Recording interrupted; finish to keep file"
                }
                try {
                    checkpoint()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    publish()
                }
            }
        }

    private fun buzz() {
        (getSystemService(VIBRATOR_SERVICE) as Vibrator).vibrate(
            VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE)
        )
    }

    private fun checkpoint() {
        if (busy) return
        journal?.let { j ->
            val at = now()
            persistence.checkpoint(
                at,
                { j.capture(at, batteryStart, battery()) },
                j::acknowledge,
                { publish() },
            )
        }
    }

    private suspend fun checkpointNow() {
        journal?.let { j ->
            persistence.checkpointNow({ j.capture(now(), batteryStart, battery()) }, j::acknowledge)
        }
    }

    private suspend fun saveFinished() {
        val s = session ?: return
        val j = journal ?: error("Recording journal missing")
        persistence.finish({ j.capture(now(), batteryStart, battery()) }, j::acknowledge)
        savedId = s.id
    }

    override fun onDestroy() {
        destroyed = true
        if (current === this) current = null
        // Cancellation is delivered on the owner; queued callbacks cannot mutate after destroy.
        owner.shutdown(requireNotNull(scope.coroutineContext[Job])) {
            try {
                if (session != null) {
                    session = null
                    commandError = null
                    failedCommand = null
                    status = "Recording interrupted; open Saved runs to recover"
                }
                preparing = false
                busy = false
                publish()
                if (timedStepWakeLock.isHeld) timedStepWakeLock.release()
                speech?.stop()
                cueFocus.close()
                speech?.shutdown()
                try {
                    withTimeout(5000) { client.clearUpdateCallbackAsync(callback).await() }
                } catch (_: TimeoutCancellationException) {
                    Log.w("PaceWatch", "Sensor callback cleanup timed out")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("PaceWatch", "Recorder cleanup failed: ${e.javaClass.simpleName}")
            }
        }
        super.onDestroy()
    }
}
