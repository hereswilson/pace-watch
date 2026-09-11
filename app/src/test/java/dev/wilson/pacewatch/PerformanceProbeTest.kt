package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.io.File
import kotlin.system.measureNanoTime
import org.junit.Test

/** Comparative desktop diagnostic, deliberately no device timing pass/fail threshold. */
class PerformanceProbeTest {
    @Test
    fun longRunCosts() {
        val output = File("../performance").apply { mkdirs() }
        val rows =
            mutableListOf("minutes,samples,snapshot_ms,envelope_ms,envelope_bytes,checkpoint_ms")
        for (minutes in listOf(15, 60, 180)) {
            val count = minutes * 60
            val s =
                RunSession(
                    1000,
                    "PERFORMANCE FIXTURE",
                    biometrics =
                        RunBiometrics(setOf("heart", "cadence"), listOf(120, 140, 160, 180)),
                )
            for (i in 0..count) {
                val t = 1000L + i * 1000
                if (i > 0 && i % 300 == 0) s.pause(t)
                if (i % 300 == 10) s.resume(t)
                s.metrics(i * 2.9, 2.9)
                s.hr(t, 140.0 + i % 25)
                s.biometrics.sample(s.biometrics.cadence, t, 172.0)
                s.location(t, 40.0 + i * .000001, -88.0, 200.0, 5.0)
            }
            val at = 1000L + count * 1000
            fun median(n: Int, block: () -> Unit): Double {
                repeat(5) { block() }
                return List(n) { measureNanoTime(block) / 1e6 }.sorted()[n / 2]
            }
            val snapshot = median(21) { recordingSnapshot(s, at) }
            var bytes = 0
            val envelope =
                median(11) { bytes = s.envelope(at, 1.0, .9).toString().toByteArray().size }
            val dir = kotlin.io.path.createTempDirectory("pace-performance").toFile()
            val checkpoint =
                try {
                    median(5) { RecordingFiles(dir).checkpoint(s, at, 1.0, .9) }
                } finally {
                    dir.deleteRecursively()
                }
            rows.add("$minutes,$count,$snapshot,$envelope,$bytes,$checkpoint")
        }
        output.resolve("latest.csv").writeText(rows.joinToString("\n"))
        println(rows.joinToString("\n"))
    }
}
