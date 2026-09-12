package dev.wilson.pacewatch.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseType
import dev.wilson.pacewatch.contracts.*
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.guava.await

/** Explicit, bounded preflight work. It never prepares or starts an exercise. */
class WatchReadiness(context: Context) : ReadinessController {
    private val app = context.applicationContext

    private fun granted(permission: String) =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    @android.annotation.SuppressLint("RestrictedApi")
    override suspend fun inspect(): List<ReadinessCheck> =
        withContext(Dispatchers.IO) {
            val checks = mutableListOf<ReadinessCheck>()
            val location =
                app.getSystemService(LocationManager::class.java)
                    .isProviderEnabled(LocationManager.GPS_PROVIDER)
            checks +=
                ReadinessCheck(
                    "Watch location",
                    if (location) "Enabled; GPS fix is shown separately"
                    else "Enable Location in watch Settings",
                    location,
                )
            val permission =
                granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
                    granted(Manifest.permission.ACTIVITY_RECOGNITION)
            checks +=
                ReadinessCheck(
                    "Run permissions",
                    if (permission) "Location and activity access granted"
                    else "Tap GPS check or Start to grant access",
                    permission,
                )
            try {
                val caps =
                    withTimeoutOrNull(5000) {
                        HealthServices.getClient(app).exerciseClient.getCapabilitiesAsync().await()
                    }
                if (caps == null) checks += ReadinessCheck("Sensors", "Check timed out; try again")
                else if (ExerciseType.RUNNING !in caps.supportedExerciseTypes)
                    checks += ReadinessCheck("Sensors", "Running unavailable", false)
                else {
                    val types =
                        caps.getExerciseTypeCapabilities(ExerciseType.RUNNING).supportedDataTypes
                    val gps =
                        DataType.LOCATION in types &&
                            (DataType.DISTANCE in types || DataType.DISTANCE_TOTAL in types)
                    checks +=
                        ReadinessCheck(
                            "GPS & distance",
                            if (gps) "Supported; wait for a live GPS fix"
                            else "Not supported for running",
                            gps,
                        )
                    val heart = DataType.HEART_RATE_BPM in types
                    val allowed = granted(Manifest.permission.BODY_SENSORS)
                    checks +=
                        ReadinessCheck(
                            "Heart rate",
                            if (!heart) "Not supported"
                            else if (!allowed) "Sensor permission missing; heart rate is optional"
                            else "Available during recording; snug watch fit helps",
                            if (heart) allowed else null,
                        )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                checks += ReadinessCheck("Sensors", "Could not read capabilities; try again")
            }
            val outputs =
                app.getSystemService(AudioManager::class.java)
                    .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .map { it.productName.toString() }
                    .distinct()
            checks +=
                ReadinessCheck(
                    "Connected audio",
                    outputs.joinToString(", ").ifBlank { "No output reported" } +
                        ". Test cues to check what you hear.",
                )
            val vibrator = app.getSystemService(Vibrator::class.java).hasVibrator()
            checks +=
                ReadinessCheck(
                    "Vibration",
                    if (vibrator) "Available; test to check what you feel" else "Not available",
                    vibrator,
                )
            checks
        }

    override suspend fun testCue(): List<ReadinessCheck> =
        withContext(Dispatchers.Main.immediate) {
            val vibrator = app.getSystemService(Vibrator::class.java)
            var speech: TextToSpeech? = null
            val completed = CompletableDeferred<Boolean>()
            val focus =
                CueAudioFocus(
                    app.getSystemService(AudioManager::class.java),
                    Handler(Looper.getMainLooper()),
                ) {
                    speech?.stop()
                    completed.complete(false)
                }
            val haptic = vibrator.hasVibrator()
            try {
                if (haptic)
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                val result =
                    withTimeoutOrNull(10000) {
                        val initialized = CompletableDeferred<Int>()
                        speech = TextToSpeech(app) { initialized.complete(it) }
                        if (initialized.await() != TextToSpeech.SUCCESS)
                            return@withTimeoutOrNull ReadinessCheck(
                                "Voice test",
                                "Speech engine unavailable",
                                false,
                            )
                        val engine = requireNotNull(speech)
                        if (engine.setLanguage(Locale.US) < 0)
                            return@withTimeoutOrNull ReadinessCheck(
                                "Voice test",
                                "English speech data unavailable",
                                false,
                            )
                        engine.setAudioAttributes(focus.attributes)
                        val id =
                            focus.begin()
                                ?: return@withTimeoutOrNull ReadinessCheck(
                                    "Voice test",
                                    "Audio focus unavailable",
                                    false,
                                )
                        engine.setOnUtteranceProgressListener(
                            object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) {}

                                override fun onDone(utteranceId: String?) {
                                    if (utteranceId == id) completed.complete(true)
                                }

                                @Deprecated("Required by TTS")
                                override fun onError(utteranceId: String?) {
                                    if (utteranceId == id) completed.complete(false)
                                }

                                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                                    if (utteranceId == id) completed.complete(false)
                                }
                            }
                        )
                        if (
                            engine.speak(
                                "Pace Watch. You are in the target pace range.",
                                TextToSpeech.QUEUE_FLUSH,
                                null,
                                id,
                            ) != TextToSpeech.SUCCESS
                        )
                            return@withTimeoutOrNull ReadinessCheck(
                                "Voice test",
                                "Speech request failed",
                                false,
                            )
                        if (completed.await())
                            ReadinessCheck("Voice test", "Finished; check you heard it", true)
                        else ReadinessCheck("Voice test", "Speech stopped or failed", false)
                    } ?: ReadinessCheck("Voice test", "Speech test timed out", false)
                listOf(
                    result,
                    ReadinessCheck(
                        "Vibration",
                        if (haptic) "Requested; check you felt it" else "Not available",
                        haptic,
                    ),
                )
            } finally {
                // No suspension between resource creation and ownership; late callbacks only
                // complete deferred values.
                runCatching { speech?.stop() }
                runCatching { speech?.shutdown() }
                runCatching { vibrator.cancel() }
                focus.close()
            }
        }
}
