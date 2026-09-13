package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.RunSession
import java.io.File
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Opt-in data setup only; performance must be measured later on the optimized release. */
@UpgradeProbe
class LargeArchiveReleaseProbe {
    @Test
    fun prepareOrCleanArchive() = runBlocking {
        check(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val phase = InstrumentationRegistry.getArguments().getString("archivePhase")
        check(phase in setOf("prepare", "cleanup"))
        val marker = File(context.filesDir, "large-archive-fixture.json")
        val db = openRecordingDatabase(context, "recordings.db")
        val archive = RecordingArchive(RecordingFiles(context.filesDir), db)
        try {
            withContext(Dispatchers.IO) {
                if (phase == "prepare") {
                    check(!marker.exists()) { "Existing fixture must be cleaned first" }
                    val start = System.currentTimeMillis() - 21600000L
                    val run = RunSession(start, "SYNTHETIC ARCHIVE", retainHistory = false)
                    val token = UUID.randomUUID().toString()
                    val original = db.recordings().identities().map { it.id }.sorted()
                    marker.writeText(
                        JSONObject()
                            .put("token", token)
                            .put("routeId", run.id)
                            .put("originalIds", JSONArray(original))
                            .toString()
                    )
                    val journal = RecordingJournal(run)
                    for (second in 1..21600) {
                        val at = start + second * 1000L
                        run.metrics(second * 3.0, 3.0)
                        run.location(
                            at,
                            40 + .01 * sin(second / 400.0),
                            -88 + .01 * cos(second / 400.0),
                            100.0,
                            5.0,
                            1.0,
                        )
                        run.hr(at, 145.0)
                        if (second % 250 == 0) {
                            val batch = journal.capture(at, 1.0, .9)
                            archive.append(batch)
                            journal.acknowledge(batch)
                        }
                    }
                    run.finish(start + 21600000L)
                    val batch = journal.capture(start + 21600000L, 1.0, .9)
                    archive.finish(batch)
                    journal.acknowledge(batch)
                    val row = requireNotNull(db.recordings().run(run.id))
                    assertEquals(21600, row.pointCount)
                    assertEquals(21600, row.heartCount)
                    assertEquals(21600000L, row.moving)
                    val now = System.currentTimeMillis()
                    db.runInTransaction {
                        repeat(10000) { index ->
                            val id =
                                UUID.nameUUIDFromBytes("$token:$index".toByteArray()).toString()
                            check(db.recordings().run(id) == null)
                            db.recordings()
                                .insert(
                                    row.copy(
                                        id = id,
                                        title = "SYNTHETIC HISTORY $index",
                                        updatedAt = now + index,
                                        pointCount = 0,
                                        heartCount = 0,
                                        cadenceCount = 0,
                                    )
                                )
                        }
                        db.recordings()
                            .update(
                                row.copy(
                                    title = "SYNTHETIC SIX HOUR ROUTE",
                                    updatedAt = now + 10001,
                                )
                            )
                    }
                    assertEquals(original.size + 10001, db.recordings().identities().size)
                    assertEquals(run.id, archive.history(0, 50).first().id)
                } else {
                    val state = JSONObject(marker.readText())
                    val token = UUID.fromString(state.getString("token")).toString()
                    db.runInTransaction {
                        repeat(10000) { index ->
                            val id =
                                UUID.nameUUIDFromBytes("$token:$index".toByteArray()).toString()
                            db.recordings().run(id)?.let {
                                check(it.title == "SYNTHETIC HISTORY $index")
                                db.recordings().delete(id)
                            }
                        }
                    }
                    archive.delete(UUID.fromString(state.getString("routeId")).toString())
                    val ids = state.getJSONArray("originalIds")
                    assertEquals(
                        (0 until ids.length()).map { ids.getString(it) },
                        db.recordings().identities().map { it.id }.sorted(),
                    )
                    check(marker.delete())
                }
            }
        } finally {
            db.close()
        }
    }
}
