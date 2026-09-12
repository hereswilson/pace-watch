package dev.wilson.pacewatch

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordingDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var name: String
    private lateinit var root: File
    private lateinit var db: RecordingDatabase
    private lateinit var archive: RecordingArchive
    private lateinit var files: RecordingFiles

    @Before
    fun setup() {
        name = "storage-test-${UUID.randomUUID()}.db"
        root = File(context.cacheDir, name).apply { mkdirs() }
        files = RecordingFiles(root)
        open()
    }

    private fun open() {
        db = openRecordingDatabase(context, name)
        archive = RecordingArchive(files, db)
    }

    @After
    fun cleanup() {
        db.close()
        context.deleteDatabase(name)
        root.deleteRecursively()
    }

    private fun session(compact: Boolean = true) =
        RunSession(
            1000,
            "STORAGE TEST",
            biometrics =
                RunBiometrics(
                    setOf("heart", "cadence"),
                    listOf(120, 140, 160, 180),
                    retainHistory = !compact,
                ),
            retainHistory = !compact,
        )

    private fun sample(s: RunSession, i: Int) {
        val at = 1000L + i * 1000
        s.metrics(i * 2.9, 2.9)
        s.hr(at, 140.0 + i % 30)
        s.biometrics.sample(s.biometrics.cadence, at, 170.0 + i % 10)
        s.location(at, 40.0 + i * .000001, -88.0, 200.0 + i % 3, 5.0)
    }

    @Test
    fun unavailableSdkAltitudeSurvivesJournalRecoveryAndTcxExport() {
        val s = session()
        val boot = java.time.Duration.ofSeconds(10)
        val metrics =
            androidx.health.services.client.data.DataPointContainer(
                listOf(
                    androidx.health.services.client.data.SampleDataPoint(
                        androidx.health.services.client.data.DataType.LOCATION,
                        androidx.health.services.client.data.LocationData(40.0, -88.0),
                        boot,
                        accuracy = androidx.health.services.client.data.LocationAccuracy(5.0),
                    )
                )
            )
        s.metrics(3.0, 3.0)
        assertTrue(dev.wilson.pacewatch.platform.ingestExerciseMetrics(s, metrics, 2000) { 2000 })
        archive.append(RecordingJournal(s).capture(2000, 1.0, .9))
        db.close()
        open()
        archive.recover(s.id)
        val json = JSONObject(File(root, "outbox/" + s.id + ".json").readText())
        val summary = json.getJSONObject("workout").getJSONObject("summary")
        assertFalse(summary.has("minElevation"))
        assertFalse(summary.has("maxElevation"))
        assertFalse(summary.has("totalElevationGain"))
        val points = json.getJSONObject("workout").getJSONArray("waypoints")
        assertEquals(1, points.length())
        assertFalse(points.getJSONObject(0).has("elevation"))
        assertTrue(points.getJSONObject(0).isNull("elevation"))
        assertEquals(40.0, points.getJSONObject(0).getDouble("latitude"), 0.0)
        assertEquals(3.0, points.getJSONObject(0).getDouble("distance"), 0.0)
        val xml = files.exportTcx(s.id).readText()
        assertTrue(xml.contains("<Position>"))
        assertFalse(xml.contains("<AltitudeMeters>"))
    }

    @Test
    fun splitReviewRetainsRecordedTargetsAndMarksCheckpointRecovery() {
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Fast","meters":1000,"minSpeed":3.0,"maxSpeed":4.0}]}"""
                )
            )
        val s = RunSession(1000, "REVIEW TEST", plan = plan, timestamped = true)
        s.metricsAt(151000, 500.0, 3.33)
        archive.append(RecordingJournal(s).capture(151000, 1.0, .9))
        try {
            archive.review(s.id)
            fail("Active recording reviewed")
        } catch (_: IllegalStateException) {}
        db.close()
        open()
        archive.recover(s.id)
        File(root, "plan.json").writeText("changed selection must not be consulted")
        val review = archive.review(s.id)
        assertEquals("Fast", review.splits.single().title)
        assertEquals(3.0, review.splits.single().slow!!, 0.0)
        assertTrue(review.notice.contains("checkpoint"))
        assertEquals(500.0, review.splits.single().distance, 0.0)
    }

    @Test
    fun automaticSplitsSurviveRecoveryAndVerifiedBackupWithoutReplacingSections() {
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Tempo","steps":[{"title":"Run","meters":5000}]}"""
                )
            )
        val s =
            RunSession(
                1000,
                "AUTO LAP TEST",
                plan = plan,
                timestamped = true,
                autoLapMeters = 1000.0,
            )
        s.metricsAt(751000, 2500.0, 3.0)
        s.advanceStep(751000)
        archive.append(RecordingJournal(s).capture(751000, 1.0, .9))
        db.close()
        open()
        archive.recover(s.id)
        val native =
            JSONObject(File(root, "outbox/${s.id}.json").readText()).getJSONObject("workout")
        assertEquals(1, native.getJSONArray("laps").length())
        assertEquals(
            2500.0,
            native.getJSONArray("laps").getJSONObject(0).getDouble("distance"),
            0.0,
        )
        val local = JSONObject(files.metricJson(s.id)).getJSONObject("automaticLaps")
        assertEquals(2, local.getJSONArray("completed").length())
        assertEquals(500.0, local.getJSONObject("partial").getDouble("distance"), 0.0)
        val (zip, digest) = archive.prepareBackup(s.id) {}
        zip.inputStream().use {
            dev.wilson.pacewatch.backup.BackupBundle.receive(
                File(root, "auto-phone"),
                s.id,
                digest,
                it,
            )
        }
        java.util.zip.ZipFile(zip).use { bundle ->
            val metrics =
                bundle.getInputStream(bundle.getEntry("metrics.json")).bufferedReader().use {
                    it.readText()
                }
            assertEquals(
                local.toString(),
                JSONObject(metrics).getJSONObject("automaticLaps").toString(),
            )
        }
    }

    @Test
    fun retryIsIdempotentAndSamplesAreReleasedOnlyAfterAcknowledgement() {
        val s = session()
        val journal = RecordingJournal(s)
        repeat(6) { sample(s, it) }
        val batch = journal.capture(6000, 1.0, .9)
        assertEquals(6, s.points.length())
        archive.append(batch)
        archive.append(batch)
        assertEquals(18, db.recordings().sampleCount(s.id))
        assertEquals(6, s.points.length())
        journal.acknowledge(batch)
        assertEquals(0, s.points.length())
        sample(s, 6)
        val next = journal.capture(7000, 1.0, .9)
        assertEquals(3, next.samples.size)
        archive.append(next)
        journal.acknowledge(next)
        assertEquals(21, db.recordings().sampleCount(s.id))
    }

    @Test
    fun databaseFullRollsBackSuffixAndRetryCommitsExactlyOnce() {
        val s = session()
        val journal = RecordingJournal(s)
        repeat(10) { sample(s, it) }
        val first = journal.capture(10000, 1.0, .9)
        archive.append(first)
        journal.acknowledge(first)
        val sql = db.openHelper.writableDatabase
        fun pragma(query: String): Long =
            sql.query(query).use {
                it.moveToFirst()
                it.getLong(0)
            }
        val oldLimit = pragma("PRAGMA max_page_count")
        repeat(2000) { sample(s, it + 10) }
        val next = journal.capture(2010000, 1.0, .9)
        var observedFull = false
        try {
            // Pin the PRAGMA and insert to the same pooled Android SQLite connection.
            db.runInTransaction {
                val pages = pragma("PRAGMA page_count")
                assertEquals(pages, pragma("PRAGMA max_page_count=$pages"))
                try {
                    archive.append(next)
                } catch (failure: android.database.sqlite.SQLiteFullException) {
                    observedFull = true
                    throw failure
                }
            }
            fail("Expected SQLiteFullException from the bounded test database")
        } catch (_: android.database.sqlite.SQLiteException) {
            // SQLite auto-rolls back on FULL; Android's outer rollback can replace its exception.
            assertTrue("Must observe SQLITE_FULL, not merely any SQL failure", observedFull)
            assertEquals(first.run, db.recordings().run(s.id))
            assertEquals(first.samples.size, db.recordings().sampleCount(s.id))
            assertEquals("Unacknowledged samples must remain retryable", 2000, s.points.length())
        } finally {
            db.runInTransaction { pragma("PRAGMA max_page_count=$oldLimit") }
        }
        archive.append(next)
        archive.append(next)
        journal.acknowledge(next)
        assertEquals(0, s.points.length())
        db.close()
        open()
        assertEquals(2010 * 3, db.recordings().sampleCount(s.id))
        assertEquals(next.run, db.recordings().run(s.id))
        archive.recover(s.id)
        val exported =
            JSONObject(File(root, "outbox/${s.id}.json").readText()).getJSONObject("workout")
        assertEquals(2010, exported.getJSONArray("waypoints").length())
        assertEquals(s.distance, exported.getJSONObject("summary").getDouble("distance"), 0.0)
    }

    @Test
    fun failedTransactionRollsBackBothMetadataAndSamples() {
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_sample BEFORE INSERT ON recorded_samples WHEN NEW.sequence=3 BEGIN SELECT RAISE(ABORT,'test failure'); END"
        )
        val s = session()
        repeat(5) { sample(s, it) }
        val batch = RecordingJournal(s).capture(5000, 1.0, .9)
        try {
            archive.append(batch)
            fail("Expected transaction failure")
        } catch (_: android.database.sqlite.SQLiteException) {}
        assertNull(db.recordings().run(s.id))
        assertEquals(0, db.recordings().sampleCount(s.id))
        assertEquals(5, s.points.length())
    }

    @Test
    fun reopeningDatabaseRecoversOnlyCommittedData() {
        val s = session()
        val j = RecordingJournal(s)
        repeat(10) { sample(s, it) }
        val batch = j.capture(10000, 1.0, .9)
        archive.append(batch)
        j.acknowledge(batch)
        sample(s, 10) // Deliberately never committed, as if the process died here.
        db.close()
        open()
        assertTrue(archive.history().single().recoveryAvailable)
        val saved = archive.recover(s.id)
        assertFalse(saved.recoveryAvailable)
        val exported =
            JSONObject(File(root, "outbox/${s.id}.json").readText()).getJSONObject("workout")
        assertEquals(10, exported.getJSONArray("waypoints").length())
        assertEquals(10000L, exported.getJSONObject("summary").getLong("endTimestamp"))
        assertEquals(1, exported.getJSONArray("laps").length())
    }

    @Test
    fun preparesVerifiedPhoneBundleWithoutRemovingRun() {
        val start = 1800000000000L
        val plan =
            WorkoutPlan(
                JSONObject(
                    """{"version":1,"title":"Tempo run","steps":[{"id":"tempo","title":"Tempo","meters":5000}]}"""
                )
            )
        val s = RunSession(start, "PHONE BACKUP TEST", plan = plan)
        for (i in 0..600) {
            val at = start + i * 3000L
            s.metrics(i * 5000.0 / 600, 5000.0 / 1800)
            s.location(at, 40.0 + i * .00005, -88.0, 200.0, 5.0)
            s.hr(at, 140.0)
            if (i == 300) s.lap(at)
        }
        s.finish(start + 1800000)
        archive.finish(RecordingJournal(s).capture(start + 1800000, 1.0, .9))
        val (zip, digest) = archive.prepareBackup(s.id) {}
        val received =
            zip.inputStream().use {
                dev.wilson.pacewatch.backup.BackupBundle.receive(
                    File(root, "phone"),
                    s.id,
                    digest,
                    it,
                )
            }
        assertEquals(5000.0, received.distance, 0.0)
        assertEquals(1800000L, received.moving)
        assertTrue(File(root, "outbox/${s.id}.json").exists())
        assertEquals("saved", db.recordings().run(s.id)!!.state)
        zip.copyTo(File(context.filesDir, "phone-transfer-fixture.zip"), overwrite = true)
    }

    @Test
    fun tcxExportRequiresASealedRecordingAndKeepsTheBackup() {
        val s = session()
        sample(s, 0)
        val j = RecordingJournal(s)
        val first = j.capture(1000, 1.0, .9)
        archive.append(first)
        j.acknowledge(first)
        try {
            archive.exportTcx(s.id)
            fail("Active run exported")
        } catch (_: IllegalStateException) {}
        sample(s, 1)
        s.finish(3000)
        archive.finish(j.capture(3000, 1.0, .9))
        val target = archive.exportTcx(s.id)
        assertTrue(target.length() > 0)
        assertTrue(File(root, "outbox/${s.id}.json").exists())
        archive.delete(s.id)
        assertFalse(target.exists())
    }

    @Test
    fun failedExportCanBeRetriedAfterDatabaseReopen() {
        val s = session()
        repeat(5) { sample(s, it) }
        s.finish(6000)
        val batch = RecordingJournal(s).capture(6000, 1.0, .9)
        File(root, "outbox").writeText("blocked directory")
        try {
            archive.finish(batch)
            fail("Expected file error")
        } catch (_: java.io.IOException) {}
        assertEquals("ready", db.recordings().run(s.id)!!.state)
        assertEquals(15, db.recordings().sampleCount(s.id))
        db.close()
        open()
        File(root, "outbox").delete()
        archive.recover(s.id)
        assertEquals("saved", db.recordings().run(s.id)!!.state)
    }

    @Test
    fun streamedPayloadMatchesLegacyFieldForField() {
        val full = session(false)
        val compact = session()
        val journal = RecordingJournal(compact)
        for (i in 0..1000) {
            val at = 1000L + i * 1000
            for (s in listOf(full, compact)) {
                if (i == 90) s.pause(at)
                if (i == 110) s.resume(at)
                sample(s, i)
                if (i % 200 == 0) s.lap(at)
                s.biometrics.summary(at, s::moving, s.events.length() * 2)
            }
            if (i % 20 == 0) {
                val batch = journal.capture(at, 1.0, .9)
                archive.append(batch)
                journal.acknowledge(batch)
            }
        }
        full.finish(1002000)
        compact.finish(1002000)
        archive.finish(journal.capture(1002000, 1.0, .9))
        val expected = full.envelope(1002000, 1.0, .9)
        expected.getJSONObject("workout").put("id", compact.id)
        val actual = JSONObject(File(root, "outbox/${compact.id}.json").readText())
        assertJson(expected, actual, "root")
        val metrics = JSONObject(File(root, "metrics/${compact.id}.json").readText())
        val reviewPlan = metrics.getJSONObject("reviewPlan")
        assertEquals(1, reviewPlan.getInt("version"))
        assertEquals(0, reviewPlan.getJSONArray("sections").length())
        metrics.remove("reviewPlan")
        assertJson(full.biometrics.summary(1002000, full::moving), metrics, "biometrics")
    }

    @Test
    fun indexedHistoryImportsLegacyAndPaginatesWithoutSampleQueries() {
        val s = session(false)
        repeat(5) { sample(s, it) }
        s.finish(6000)
        files.save(s, 6000, 1.0, .9)
        assertEquals(s.id, archive.history().single().id)
        assertTrue(db.recordings().run(s.id)!!.legacy)
        for (i in 0..119) db.recordings()
            .insert(
                RecordedRun(
                    UUID.randomUUID().toString(),
                    i.toLong(),
                    i.toLong(),
                    "Indexed $i",
                    100.0,
                    1000,
                    100.0,
                    "{}",
                    "",
                    null,
                    "saved",
                    0,
                    0,
                    0,
                    0,
                )
            )
        val first = archive.history(0, 50)
        val second = archive.history(50, 50)
        assertEquals(50, first.size)
        assertEquals(50, second.size)
        assertTrue(first.map { it.id }.intersect(second.map { it.id }.toSet()).isEmpty())
        archive.delete(s.id)
        assertNull(db.recordings().run(s.id))
        assertFalse(File(root, "outbox/${s.id}.json").exists())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun bufferStopPreservesCommittedPrefixAndRetriesAcceptedTailAfterStorageRecovery() = runTest {
        val s = session()
        val j = RecordingJournal(s)
        val persistence = JournalPersistence(archive, this, StandardTestDispatcher(testScheduler))
        sample(s, 1)
        persistence.checkpointNow({ j.capture(2000, 1.0, .9) }, j::acknowledge)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_buffer BEFORE INSERT ON recorded_samples BEGIN SELECT RAISE(FAIL, 'synthetic storage outage'); END"
        )
        var accepted = 1
        var stoppedAt = 0L
        for (i in 2..10000) {
            val at = 1000L + i * 1000
            if (s.acceptSampleBatch(7, at)) {
                sample(s, i)
                s.biometrics.summary(at, s::moving, s.events.length() * 2)
                accepted++
            } else if (stoppedAt == 0L) stoppedAt = at
            assertTrue(s.bufferedSampleEntries <= RunSession.SAMPLE_ENTRY_LIMIT)
        }
        assertTrue(s.bufferLimitReached)
        try {
            persistence.finish({ j.capture(stoppedAt, 1.0, .9) }, j::acknowledge)
            fail("Saved despite injected outage")
        } catch (_: android.database.sqlite.SQLiteException) {}
        assertTrue(persistence.storageFailed)
        assertEquals(3, db.recordings().sampleCount(s.id))
        assertEquals(accepted, s.totalPointCount)
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_buffer")
        persistence.finish({ j.capture(stoppedAt, 1.0, .9) }, j::acknowledge)
        assertFalse(persistence.storageFailed)
        assertEquals(accepted * 3, db.recordings().sampleCount(s.id))
        assertEquals(0, s.points.length())
        val row = db.recordings().run(s.id)!!
        assertEquals("saved", row.state)
        assertEquals("sample_buffer_limit", JSONObject(row.biometrics).getString("stopReason"))
        val payload = JSONObject(File(root, "outbox/${s.id}.json").readText())
        assertEquals(accepted, payload.getJSONObject("workout").getJSONArray("waypoints").length())
        assertTrue(
            splitReview(payload.getJSONObject("workout"), JSONObject(row.biometrics))
                .notice
                .contains("protect unsaved data")
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun failedWriteStaysVisibleAndThrottledUntilCommittedRetry() = runTest {
        val s = session()
        val j = RecordingJournal(s)
        val persistence = JournalPersistence(archive, this, StandardTestDispatcher(testScheduler))
        sample(s, 0)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_samples BEFORE INSERT ON recorded_samples BEGIN SELECT RAISE(FAIL, 'synthetic storage failure'); END"
        )
        var failures = 0
        assertTrue(
            persistence.checkpoint(
                1000,
                { j.capture(1000, 1.0, .9) },
                j::acknowledge,
                { failures++ },
            )
        )
        runCurrent()
        assertTrue(persistence.storageFailed)
        assertEquals(1, failures)
        assertNull(db.recordings().run(s.id))
        assertTrue(s.points.length() > 0)
        for (at in listOf(1001L, 2000L, 5999L)) {
            assertFalse(
                persistence.checkpoint(
                    at,
                    { error("Failed writes must remain throttled") },
                    j::acknowledge,
                    { failures++ },
                )
            )
            assertTrue(persistence.storageFailed)
        }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_samples")
        persistence.checkpointNow({ j.capture(6000, 1.0, .9) }, j::acknowledge)
        assertFalse(persistence.storageFailed)
        assertEquals(0, s.points.length())
        assertEquals(3, db.recordings().sampleCount(s.id))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun finishWaitsForPendingCommitBeforeCapturingItsSuffix() = runTest {
        val s = session()
        val j = RecordingJournal(s)
        val persistence = JournalPersistence(archive, this, StandardTestDispatcher(testScheduler))
        repeat(5) { sample(s, it) }
        assertTrue(
            persistence.checkpoint(5000, { j.capture(5000, 1.0, .9) }, j::acknowledge, { throw it })
        )
        assertFalse(
            persistence.checkpoint(
                6000,
                { error("Rejected updates must not encode") },
                j::acknowledge,
                { throw it },
            )
        )
        sample(s, 5)
        s.finish(7000)
        val finish =
            launch(start = CoroutineStart.UNDISPATCHED) {
                persistence.finish({ j.capture(7000, 1.0, .9) }, j::acknowledge)
            }
        assertFalse(finish.isCompleted)
        assertFalse(
            persistence.checkpoint(15000, { error("Terminal") }, j::acknowledge, { throw it })
        )
        runCurrent()
        finish.join()
        assertEquals(18, db.recordings().sampleCount(s.id))
        assertEquals(0, s.points.length())
        assertEquals("saved", db.recordings().run(s.id)!!.state)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun discardWaitsForPendingCommitAndCannotResurrectIt() = runTest {
        val s = session()
        val j = RecordingJournal(s)
        val persistence = JournalPersistence(archive, this, StandardTestDispatcher(testScheduler))
        sample(s, 0)
        persistence.checkpoint(1000, { j.capture(1000, 1.0, .9) }, j::acknowledge, { throw it })
        val discard = launch(start = CoroutineStart.UNDISPATCHED) { persistence.discard(s.id) }
        assertFalse(discard.isCompleted)
        runCurrent()
        discard.join()
        assertNull(db.recordings().run(s.id))
        assertEquals(0, db.recordings().sampleCount(s.id))
    }

    @Test
    fun interruptedDeleteIsCompletedWithoutReimportingItsExport() {
        val s = session()
        sample(s, 0)
        s.finish(2000)
        archive.finish(RecordingJournal(s).capture(2000, 1.0, .9))
        db.recordings().state(s.id, "deleting")
        db.close()
        open()
        assertTrue(archive.history().isEmpty())
        assertFalse(File(root, "outbox/${s.id}.json").exists())
        assertNull(db.recordings().run(s.id))
    }

    @Test
    fun commitsUseFullSynchronousWal() {
        db.runInTransaction {
            db.openHelper.writableDatabase.query("PRAGMA synchronous").use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
            }
            db.openHelper.writableDatabase.query("PRAGMA journal_mode").use {
                assertTrue(it.moveToFirst())
                assertEquals("wal", it.getString(0))
            }
        }
    }

    @Test
    fun delayedLocationsAreExportedWithTheirOwnNumericMetrics() {
        val s = RunSession(1000, "Timestamped", retainHistory = false, timestamped = true)
        val j = RecordingJournal(s)
        for (i in 1..3) s.location(1000L + i * 1000, 40.0 + i * .000001, -88.0, 200.0, 5.0)
        assertEquals(0, s.points.length())
        for (i in 1..3) s.metricsAt(1000L + i * 1000, i * 10.0, i.toDouble())
        s.flushLocations()
        val first = j.capture(4000, 1.0, .9)
        archive.append(first)
        j.acknowledge(first)
        s.finish(5000)
        archive.finish(j.capture(5000, 1.0, .9))
        val points =
            JSONObject(File(root, "outbox/${s.id}.json").readText())
                .getJSONObject("workout")
                .getJSONArray("waypoints")
        assertEquals(3, points.length())
        for (i in 0..2) {
            assertEquals((i + 1) * 10.0, points.getJSONObject(i).getDouble("distance"), 0.0)
            assertEquals((i + 1).toDouble(), points.getJSONObject(i).getDouble("speed"), 0.0)
        }
    }

    @Test
    fun longRunDiagnostic() {
        val rows = JSONArray()
        for (minutes in listOf(15, 60, 180)) {
            val compact = session()
            val full = session(false)
            val j = RecordingJournal(compact)
            val captures = mutableListOf<Double>()
            val commits = mutableListOf<Double>()
            var maxRows = 0
            var maxPending = 0
            for (i in 0..minutes * 60) {
                sample(compact, i)
                sample(full, i)
                maxPending = maxOf(maxPending, compact.points.length())
                if (i % 5 == 0) {
                    lateinit var batch: RecordingBatch
                    captures.add(
                        kotlin.system.measureNanoTime {
                            batch = j.capture(1000L + i * 1000, 1.0, .9)
                        } / 1e6
                    )
                    maxRows = maxOf(maxRows, batch.samples.size)
                    commits.add(kotlin.system.measureNanoTime { archive.append(batch) } / 1e6)
                    j.acknowledge(batch)
                }
            }
            val at = 1000L + minutes * 60000
            repeat(2) { files.capture(full, at, 1.0, .9) }
            val old =
                List(5) { kotlin.system.measureNanoTime { files.capture(full, at, 1.0, .9) } / 1e6 }
                    .sorted()[2]
            compact.finish(at)
            val export =
                kotlin.system.measureNanoTime { archive.finish(j.capture(at, 1.0, .9)) } / 1e6
            assertTrue(maxPending <= 5)
            assertTrue(maxRows <= 15)
            assertTrue(compact.biometrics.heart.size <= 1)
            rows.put(
                JSONObject()
                    .put("minutes", minutes)
                    .put("legacyCaptureMs", old)
                    .put(
                        "incrementalCaptureMedianMs",
                        captures.drop(5).sorted()[captures.drop(5).size / 2],
                    )
                    .put("commitMedianMs", commits.sorted()[commits.size / 2])
                    .put("finalExportMs", export)
                    .put("maxQueuedGps", maxPending)
                    .put("maxBatchRows", maxRows)
            )
        }
        db.runInTransaction {
            repeat(1000) { i ->
                db.recordings()
                    .insert(
                        RecordedRun(
                            UUID.randomUUID().toString(),
                            i.toLong(),
                            i.toLong(),
                            "History $i",
                            100.0,
                            1000,
                            100.0,
                            "{}",
                            "",
                            null,
                            "saved",
                            0,
                            0,
                            0,
                            0,
                        )
                    )
            }
        }
        val historyMs =
            List(5) {
                    kotlin.system.measureNanoTime {
                        assertEquals(50, archive.history(0, 50).size)
                    } / 1e6
                }
                .sorted()[2]
        val report =
            JSONObject()
                .put("device", android.os.Build.MODEL)
                .put("runs", rows)
                .put("history1000MedianMs", historyMs)
        android.util.Log.i("PaceStorageBenchmark", report.toString())
        File(context.filesDir, "storage-performance.json").writeText(report.toString(2))
    }

    private fun assertJson(expected: Any?, actual: Any?, path: String) {
        when (expected) {
            is JSONObject -> {
                assertTrue(path, actual is JSONObject)
                actual as JSONObject
                val keys = expected.keys().asSequence().toSet()
                assertEquals(path, keys, actual.keys().asSequence().toSet())
                for (key in keys) assertJson(expected.get(key), actual.get(key), "$path.$key")
            }
            is JSONArray -> {
                assertTrue(path, actual is JSONArray)
                actual as JSONArray
                assertEquals(path, expected.length(), actual.length())
                for (i in 0 until expected.length()) assertJson(
                    expected.get(i),
                    actual.get(i),
                    "$path[$i]",
                )
            }
            is Number -> {
                assertTrue(path, actual is Number)
                assertEquals(path, expected.toDouble(), (actual as Number).toDouble(), 1e-9)
            }
            else -> assertEquals(path, expected, actual)
        }
    }
}
