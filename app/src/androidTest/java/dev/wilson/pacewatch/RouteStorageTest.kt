package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import org.junit.*
import org.junit.Assert.*

class RouteStorageTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "route-${UUID.randomUUID()}.db"
    private lateinit var root: File
    private lateinit var files: RecordingFiles
    private lateinit var db: RecordingDatabase
    private lateinit var archive: RecordingArchive

    @Before
    fun setup() {
        root = File(context.cacheDir, name).apply { mkdirs() }
        files = RecordingFiles(root)
        db = openRecordingDatabase(context, name)
        archive = RecordingArchive(files, db)
    }

    @After
    fun cleanup() {
        db.close()
        context.deleteDatabase(name)
        root.deleteRecursively()
    }

    private fun run(): RunSession {
        val run = RunSession(1000, "SYNTHETIC ROUTE", timestamped = true)
        repeat(1000) { i ->
            val at = 1000 + i * 1000L
            run.metricsAt(at, i * 3.0, 3.0)
            run.location(at, 40.0 + i * .00001, -88.0, 200.0, 5.0)
        }
        run.finish(1001000)
        return run
    }

    @Test
    fun nativeAndLegacyRoutesAgreeWithoutChangingOriginals() {
        val run = run()
        archive.finish(RecordingJournal(run).capture(1001000, 1.0, .9))
        val original = File(root, "outbox/${run.id}.json").readBytes()
        db.close()
        db = openRecordingDatabase(context, name)
        archive = RecordingArchive(files, db)
        val native = archive.route(run.id)
        val legacy = files.route(run.id) {}
        assertEquals("Same valid sample count", native.recordedPoints, legacy.recordedPoints)
        assertEquals("Continuous native source must not invent gaps", 0, native.gaps)
        assertEquals("Same gap count", native.gaps, legacy.gaps)
        assertEquals("Same retained point count", native.points.size, legacy.points.size)
        native.points.zip(legacy.points).forEachIndexed { i, (a, b) ->
            assertEquals("Route point $i", a, b)
        }
        assertEquals(1000, native.recordedPoints)
        assertTrue(native.points.size <= 800)
        assertTrue(native.simplified)
        assertArrayEquals(original, File(root, "outbox/${run.id}.json").readBytes())
    }

    @Test
    fun missingDatabaseSamplesCreateGapAndCancellationPreservesRun() {
        val run = run()
        archive.finish(RecordingJournal(run).capture(1001000, 1.0, .9))
        db.openHelper.writableDatabase.execSQL(
            "DELETE FROM recorded_samples WHERE runId=? AND kind=0 AND sequence=500",
            arrayOf(run.id),
        )
        val route = archive.route(run.id)
        assertEquals(1, route.discardedPoints)
        assertEquals(1, route.gaps)
        assertTrue(route.points.any { it.breakBefore })
        var checks = 0
        try {
            archive.route(run.id) { if (++checks == 10) throw CancellationException("test") }
            fail("Route read ignored cancellation")
        } catch (_: CancellationException) {}
        assertTrue(archive.run(run.id).readable)
    }

    @Test
    fun activeRouteRequiresExplicitRecovery() {
        val run = RunSession(1000, "UNFINISHED")
        archive.append(RecordingJournal(run).capture(2000, 1.0, .9))
        try {
            archive.route(run.id)
            fail("Unfinished route accepted")
        } catch (_: IllegalStateException) {}
        archive.recover(run.id)
        assertTrue(archive.route(run.id).points.isEmpty())
    }
}
