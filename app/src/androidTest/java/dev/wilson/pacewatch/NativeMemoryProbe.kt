package dev.wilson.pacewatch

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import androidx.health.services.client.data.*
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import dev.wilson.pacewatch.platform.*
import java.io.File
import java.time.Duration
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@Diagnostic
class NativeMemoryProbe {
    private val epoch = 1700000000000L
    private val boot = 10000L

    private fun session() =
        RunSession(
            epoch,
            "SYNTHETIC MEMORY REPLAY",
            biometrics = RunBiometrics(setOf("heart", "cadence"), retainHistory = false),
            retainHistory = false,
            timestamped = true,
        )

    private fun metrics(second: Int): DataPointContainer {
        val time = Duration.ofMillis(boot + second * 1000L)
        return DataPointContainer(
            listOf(
                IntervalDataPoint(DataType.DISTANCE, 3.0, time.minusSeconds(1), time),
                SampleDataPoint(DataType.SPEED, 3.0, time),
                SampleDataPoint(DataType.HEART_RATE_BPM, 145.0, time),
                SampleDataPoint(DataType.STEPS_PER_MINUTE, 170L, time),
                SampleDataPoint(
                    DataType.LOCATION,
                    LocationData(40.0 + second * .000027, -88.0, 100.0, 0.0),
                    time,
                    accuracy = LocationAccuracy(5.0),
                ),
            )
        )
    }

    private fun apply(s: RunSession, second: Int, data: DataPointContainer) =
        ingestExerciseMetrics(s, data, epoch + second * 1000L) { epoch + it.toMillis() - boot }

    private fun heap(): Long {
        repeat(3) {
            System.gc()
            System.runFinalization()
            SystemClock.sleep(50)
        }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    private fun allocated() =
        requireNotNull(Debug.getRuntimeStat("art.gc.bytes-allocated")).toLong()

    @Test
    fun sustainedNativeReplayAndStoppedRetention() =
        runBlocking<Unit> {
            check(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            assertEquals(
                "Release runtime required",
                0,
                context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE,
            )
            val name = "memory-probe-${UUID.randomUUID()}.db"
            val root = File(context.cacheDir, name).apply { mkdirs() }
            val db = openRecordingDatabase(context, name)
            val archive = RecordingArchive(RecordingFiles(root), db)
            val owner = RecorderThread()
            try {
                val report =
                    withContext(owner.dispatcher) {
                        owner.checkOwner()
                        val s = session()
                        val journal = RecordingJournal(s)
                        val hours = JSONArray()
                        var baselineHeap = 0L
                        var maxGrowth = 0L
                        var maxEntries = 0
                        var nanos = 0L
                        val allocationStart = allocated()
                        for (second in 1..21600) {
                            val data = metrics(second)
                            val start = System.nanoTime()
                            assertTrue(
                                "Native replay stopped at second $second",
                                apply(s, second, data),
                            )
                            nanos += System.nanoTime() - start
                            // RunService advances sections after ingestion; this also prunes metric
                            // history.
                            s.advanceStep(epoch + second * 1000L)
                            maxEntries = maxOf(maxEntries, s.bufferedSampleEntries)
                            if (second % 5 == 0) {
                                val batch = journal.capture(epoch + second * 1000L, 1.0, .9)
                                withContext(Dispatchers.IO) { archive.append(batch) }
                                journal.acknowledge(batch)
                            }
                            if (second % 3600 == 0) {
                                val bytes = heap()
                                if (second == 3600) baselineHeap = bytes
                                maxGrowth = maxOf(maxGrowth, bytes - baselineHeap)
                                hours.put(
                                    JSONObject()
                                        .put("hour", second / 3600)
                                        .put("managedHeapBytes", bytes)
                                )
                            }
                        }
                        val bytesPerSecond = (allocated() - allocationStart) / 21600.0
                        s.finish(epoch + 21600000)
                        val finalBatch = journal.capture(epoch + 21600000, 1.0, .9)
                        withContext(Dispatchers.IO) { archive.finish(finalBatch) }
                        journal.acknowledge(finalBatch)
                        val row =
                            withContext(Dispatchers.IO) {
                                requireNotNull(db.recordings().run(s.id))
                            }
                        assertEquals(64800.0, row.distance, 0.0)
                        assertEquals(21600, row.pointCount)
                        assertEquals(21600, row.heartCount)
                        assertEquals(21600, row.cadenceCount)
                        assertEquals(21600000L, row.moving)
                        withContext(Dispatchers.IO) {
                            db.openHelper.readableDatabase
                                .query(
                                    "SELECT kind, COUNT(*) FROM recorded_samples WHERE runId=? GROUP BY kind ORDER BY kind",
                                    arrayOf(s.id),
                                )
                                .use { cursor ->
                                    repeat(3) { kind ->
                                        assertTrue("Stored sample kind $kind", cursor.moveToNext())
                                        assertEquals(kind, cursor.getInt(0))
                                        assertEquals(21600, cursor.getInt(1))
                                    }
                                    assertFalse(cursor.moveToNext())
                                }
                        }
                        val archiveReport =
                            withContext(Dispatchers.IO) {
                                archivePerformance(archive, db, root, row)
                            }
                        val stalled = session()
                        val emptyBufferHeap = heap()
                        var stoppedAt = 0
                        for (second in 1..5000) {
                            if (!apply(stalled, second, metrics(second))) {
                                stoppedAt = second
                                break
                            }
                            stalled.advanceStep(epoch + second * 1000L)
                        }
                        assertTrue(stoppedAt > 0)
                        assertTrue(stalled.ended && stalled.bufferLimitReached)
                        val sealed =
                            Triple(
                                stalled.distance,
                                stalled.totalPointCount,
                                stalled.totalHeartCount,
                            )
                        val stoppedHeap = heap()
                        val stoppedEntries = stalled.bufferedSampleEntries
                        val filledBufferGrowth = stoppedHeap - emptyBufferHeap
                        val stalledJournal = RecordingJournal(stalled)
                        val captureAllocationStart = allocated()
                        // The first capture compacts biometric summary history. Measure its
                        // allocation cost, then isolate detached retention against the compacted
                        // session baseline so freed history cannot hide checkpoint memory.
                        val materializedRows =
                            stalledJournal.capture(epoch + stoppedAt * 1000L, 1.0, .9).samples.size
                        val captureAllocatedBytes = allocated() - captureAllocationStart
                        val compactedHeap = heap()
                        val detached = stalledJournal.capture(epoch + stoppedAt * 1000L, 1.0, .9)
                        val detachedHeapGrowth = heap() - compactedHeap
                        assertEquals(materializedRows, detached.samples.size)
                        // Keep both representations live across the post-GC observation.
                        assertEquals(stalled.id, detached.run.id)
                        assertEquals(
                            stalled.totalPointCount +
                                stalled.totalHeartCount +
                                stalled.biometrics.totalCadenceCount,
                            detached.samples.size,
                        )
                        val stoppedWithBatchHeap = heap()
                        val rejected = metrics(stoppedAt + 1)
                        repeat(100000) { assertFalse(apply(stalled, stoppedAt + 1, rejected)) }
                        val stoppedGrowth = heap() - stoppedWithBatchHeap
                        assertEquals(stalled.totalPointCount, detached.run.pointCount)
                        assertEquals(
                            sealed,
                            Triple(
                                stalled.distance,
                                stalled.totalPointCount,
                                stalled.totalHeartCount,
                            ),
                        )
                        JSONObject()
                            .put("releaseDebuggable", false)
                            .put("archive", archiveReport)
                            .put("simulatedSeconds", 21600)
                            .put("hours", hours)
                            .put("maxPostWarmupHeapGrowthBytes", maxGrowth)
                            .put("allocationBytesPerSimulatedSecond", bytesPerSecond)
                            .put("meanAdapterMicroseconds", nanos / 21600.0 / 1000)
                            .put("maxBufferedEntries", maxEntries)
                            .put("stoppedAtSecond", stoppedAt)
                            .put("stoppedEntries", stoppedEntries)
                            .put("compactedEntries", stalled.bufferedSampleEntries)
                            .put("compactedSessionHeapChangeBytes", compactedHeap - stoppedHeap)
                            .put("filledBufferHeapGrowthBytes", filledBufferGrowth)
                            .put("detachedBatchHeapGrowthBytes", detachedHeapGrowth)
                            .put("checkpointCaptureAllocatedBytes", captureAllocatedBytes)
                            .put("detachedSampleRows", detached.samples.size)
                            .put("postStopAttempts", 100000)
                            .put("postStopHeapGrowthBytes", stoppedGrowth)
                    }
                instrumentation.sendStatus(
                    2,
                    Bundle().apply { putString("memoryReport", report.toString()) },
                )
                assertTrue(
                    "Managed heap growth: $report",
                    report.getLong("maxPostWarmupHeapGrowthBytes") <= 8 * 1024 * 1024,
                )
                assertTrue(
                    "Post-stop heap growth: $report",
                    report.getLong("postStopHeapGrowthBytes") <= 8 * 1024 * 1024,
                )
                assertTrue(
                    "Native adapter time: $report",
                    report.getDouble("meanAdapterMicroseconds") < 1000,
                )
                assertTrue(
                    "Allocation rate: $report",
                    report.getDouble("allocationBytesPerSimulatedSecond") < 64 * 1024,
                )
                assertTrue(report.getInt("maxBufferedEntries") <= RunSession.SAMPLE_ENTRY_LIMIT)
                assertTrue(report.getInt("stoppedEntries") <= RunSession.SAMPLE_ENTRY_LIMIT)
                val archiveResult = report.getJSONObject("archive")
                val pageTimings = archiveResult.getJSONArray("historyPages")
                for (i in 0 until pageTimings.length()) assertTrue(
                    "History page time: $archiveResult",
                    pageTimings.getJSONObject(i).getDouble("milliseconds") <= 250,
                )
                for (format in listOf("json", "tcx")) {
                    assertTrue(
                        "Export time: $archiveResult",
                        archiveResult.getDouble("${format}Milliseconds") <= 5000,
                    )
                    assertTrue(
                        "Export allocation: $archiveResult",
                        archiveResult.getLong("${format}AllocatedBytes") <= 256L * 1024 * 1024,
                    )
                }
                assertTrue(
                    "Filled buffer retention: $report",
                    report.getLong("filledBufferHeapGrowthBytes") <= 8 * 1024 * 1024,
                )
                assertTrue(
                    "Detached checkpoint retention: $report",
                    report.getLong("detachedBatchHeapGrowthBytes") <= 8 * 1024 * 1024,
                )
                assertTrue(
                    "Checkpoint allocation cost: $report",
                    report.getLong("checkpointCaptureAllocatedBytes") <= 16 * 1024 * 1024,
                )
            } finally {
                owner.close()
                db.close()
                context.deleteDatabase(name)
                root.deleteRecursively()
            }
        }
}
