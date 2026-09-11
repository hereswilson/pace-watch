package dev.wilson.pacewatch

import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.RunSession
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@Target(AnnotationTarget.CLASS) @Retention(AnnotationRetention.RUNTIME) annotation class CrashProbe

/** Run only through tools/crash_probe.py, which expects death then starts a fresh verifier. */
@CrashProbe
class CrashRecoveryProbe {
    @Test
    fun processDeathAndRecovery() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish")) { "Emulator only" }
        val args = InstrumentationRegistry.getArguments()
        val scenario = args.getString("crashScenario")
        check(scenario in setOf("inside-transaction", "after-commit", "sealed-before-export"))
        val phase = args.getString("crashPhase")
        check(phase in setOf("crash", "verify"))
        val token = args.getString("crashToken")!!
        java.util.UUID.fromString(token)
        val name = "adversarial-crash-$scenario.db"
        val root = File(context.cacheDir, "adversarial-crash-$scenario")
        val marker = File(root, "expected.json")
        if (phase == "crash") {
            context.deleteDatabase(name)
            root.deleteRecursively()
            check(root.mkdirs())
        }
        val db = openRecordingDatabase(context, name)
        val archive = RecordingArchive(RecordingFiles(root), db)
        if (phase == "crash") {
            val run = RunSession(1000, "SYNTHETIC CRASH", retainHistory = false)
            val journal = RecordingJournal(run)
            fun samples(from: Int, until: Int) {
                for (i in from until until) {
                    run.metrics(i * 3.0, 3.0)
                    run.location(1000L + i * 1000, 40.0 + i * .00001, -88.0, 100.0, 5.0)
                }
            }
            samples(0, 10)
            val first = journal.capture(10000, 1.0, .9)
            archive.append(first)
            journal.acknowledge(first)
            samples(10, 20)
            if (scenario == "sealed-before-export") run.finish(20000)
            val second = journal.capture(20000, 1.0, .9)
            fun die() {
                val expected = if (scenario == "inside-transaction") first.run else second.run
                val value =
                    JSONObject()
                        .put("id", run.id)
                        .put("pid", Process.myPid())
                        .put("token", token)
                        .put("points", expected.pointCount)
                        .put("distance", expected.distance)
                        .put("revision", expected.revision)
                        .put("state", expected.state)
                marker.outputStream().use {
                    it.write(value.toString().toByteArray(Charsets.UTF_8))
                    it.fd.sync()
                }
                // SIGKILL bypasses transaction cleanup, DB close, finally blocks and
                // acknowledgement.
                Process.killProcess(Process.myPid())
                error("Process death did not occur")
            }
            if (scenario == "inside-transaction") {
                db.runInTransaction {
                    archive.append(second)
                    die()
                }
            } else {
                archive.append(second)
                die()
            }
        } else {
            try {
                val expected = JSONObject(marker.readText())
                assertEquals(
                    "Marker belongs to this invocation",
                    token,
                    expected.getString("token"),
                )
                assertNotEquals(
                    "Verifier must be a new process",
                    expected.getInt("pid"),
                    Process.myPid(),
                )
                val id = expected.getString("id")
                val row = db.recordings().run(id)!!
                assertEquals(expected.getLong("revision"), row.revision)
                assertEquals(expected.getString("state"), row.state)
                assertEquals(expected.getInt("points"), db.recordings().sampleCount(id))
                assertEquals(expected.getDouble("distance"), row.distance, 0.0)
                db.openHelper.readableDatabase.query("PRAGMA integrity_check").use {
                    assertTrue(it.moveToFirst())
                    assertEquals("ok", it.getString(0))
                }
                archive.recover(id)
                val output = File(root, "outbox/$id.json")
                val workout = JSONObject(output.readText()).getJSONObject("workout")
                assertEquals(expected.getInt("points"), workout.getJSONArray("waypoints").length())
                assertEquals(
                    expected.getDouble("distance"),
                    workout.getJSONObject("summary").getDouble("distance"),
                    0.0,
                )
                val saved = output.readBytes()
                archive.recover(id)
                assertArrayEquals(
                    "Repeated recovery must preserve the payload",
                    saved,
                    output.readBytes(),
                )
                assertEquals(1, archive.history().size)
                assertEquals("saved", db.recordings().run(id)!!.state)
            } finally {
                db.close()
                context.deleteDatabase(name)
                root.deleteRecursively()
            }
        }
    }
}
