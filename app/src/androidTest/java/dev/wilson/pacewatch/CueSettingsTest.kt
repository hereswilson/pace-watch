package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.data.LocalSettings
import org.junit.*
import org.junit.Assert.*

class CueSettingsTest {
    @Test
    fun automaticLapPreferenceSurvivesRecreationAndInvalidValuesDefaultOff() {
        Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = LocalSettings(context)
        val previous = settings.read()
        try {
            for (mode in AutoLap.entries) {
                settings.write(previous.copy(autoLap = mode))
                assertEquals(mode, LocalSettings(context).read().autoLap)
            }
            context
                .getSharedPreferences("coaching", 0)
                .edit()
                .putString("auto_lap", "unknown")
                .commit()
            assertEquals(AutoLap.OFF, settings.read().autoLap)
        } finally {
            settings.write(previous)
        }
    }

    @Test
    fun cuePolicyOwnerTimingDiagnostic() =
        kotlinx.coroutines.runBlocking<Unit> {
            Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
            val owner = dev.wilson.pacewatch.platform.RecorderThread()
            try {
                val rows =
                    kotlinx.coroutines.withContext(owner.dispatcher) {
                        owner.checkOwner()
                        assertNotSame(
                            android.os.Looper.getMainLooper(),
                            android.os.Looper.myLooper(),
                        )
                        val rows = org.json.JSONArray()
                        for (pauses in listOf(0, 100)) {
                            val micros = mutableListOf<Double>()
                            repeat(4) { round ->
                                val run =
                                    dev.wilson.pacewatch.domain.RunSession(
                                        1000,
                                        "CUE BENCHMARK",
                                        retainHistory = false,
                                    )
                                repeat(pauses) { i ->
                                    run.pause(2000 + i * 3000L)
                                    run.resume(3000 + i * 3000L)
                                }
                                val preferences =
                                    Preferences(
                                        cues =
                                            CueOptions(distance = DistanceCue.KM, timeMinutes = 5)
                                    )
                                val base = 5000 + pauses * 3000L
                                val elapsed =
                                    kotlin.system.measureNanoTime {
                                        repeat(3000) { i ->
                                            val at = base + i * 1000L
                                            run.metrics(i * 3.0, 3.0)
                                            run.currentPace.add(at, 3.0)
                                            run.cuePolicy.poll(run, at, preferences, false)
                                        }
                                    }
                                if (round > 0) micros.add(elapsed / 3000.0 / 1000.0)
                            }
                            rows.put(
                                org.json
                                    .JSONObject()
                                    .put("pausePairs", pauses)
                                    .put("ticksPerRound", 3000)
                                    .put("medianMicrosecondsPerTick", micros.sorted()[1])
                                    .put("offMain", true)
                            )
                        }
                        rows
                    }
                java.io
                    .File(
                        InstrumentationRegistry.getInstrumentation().targetContext.filesDir,
                        "cue-policy-benchmark.json",
                    )
                    .writeText(rows.toString())
            } finally {
                owner.close()
            }
        }

    @Test
    fun channelsAndIntervalsSurviveRecreationWithoutResettingOtherPreferences() {
        Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalSettings(context)
        val before = store.read()
        try {
            val changed =
                before.copy(
                    voice = false,
                    countdown = true,
                    cues =
                        CueOptions(
                            paceVoice = false,
                            sectionVibration = false,
                            distanceVoice = false,
                            timeVibration = false,
                            distance = DistanceCue.MILE,
                            timeMinutes = 10,
                            paceRepeatSeconds = 120,
                        ),
                )
            store.write(changed)
            assertEquals(changed, LocalSettings(context).read())
        } finally {
            store.write(before)
        }
    }

    @Test
    fun legacySettingsUseCompatibleCueDefaults() {
        Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = LocalSettings(context)
        val before = store.read()
        try {
            val edit = context.getSharedPreferences("coaching", 0).edit()
            CueFlag.entries.forEach { edit.remove("cue_" + it.name.lowercase()) }
            assertTrue(edit.remove("cue_distance").remove("cue_time").remove("cue_repeat").commit())
            val actual = LocalSettings(context).read()
            assertEquals(CueOptions(), actual.cues)
            assertEquals(before.copy(cues = CueOptions()), actual)
        } finally {
            store.write(before)
        }
    }
}
