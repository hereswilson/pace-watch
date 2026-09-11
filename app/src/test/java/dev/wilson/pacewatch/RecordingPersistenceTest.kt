package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingPersistenceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun periodicWorkIsBoundedAndDoesNotCaptureRejectedUpdates() = runTest {
        val f = RecordingFiles(temp.root)
        val p = RecordingPersistence(f, this, StandardTestDispatcher(testScheduler))
        val s = RunSession(1000, "Test")
        var captures = 0
        fun offer(at: Long) =
            p.checkpoint(
                at,
                {
                    captures++
                    f.capture(s, at, 1.0, .9)
                },
                { throw it },
            )
        assertTrue(offer(1000))
        assertFalse(offer(2000))
        assertEquals(1, captures)
        assertFalse(temp.root.resolve("interrupted.json").exists())
        runCurrent()
        assertTrue(temp.root.resolve("interrupted.json").exists())
        assertFalse(offer(5999))
        assertTrue(offer(6000))
        assertEquals(2, captures)
    }

    @Test
    fun saveWaitsForCheckpointAndCannotBeFollowedByALateCheckpoint() = runTest {
        val f = RecordingFiles(temp.root)
        val p = RecordingPersistence(f, this, StandardTestDispatcher(testScheduler))
        val s = RunSession(1000, "Test")
        p.checkpoint(2000, { f.capture(s, 2000, 1.0, .9) }, { throw it })
        s.metrics(100.0, 2.0)
        s.finish(10000)
        val saved =
            launch(start = CoroutineStart.UNDISPATCHED) { p.save(f.capture(s, 10000, 1.0, .9)) }
        assertFalse(saved.isCompleted)
        assertFalse(p.checkpoint(20000, { error("Must not capture after finish") }, { throw it }))
        runCurrent()
        saved.join()
        assertEquals(100.0, f.run(s.id).distance, 0.0)
        assertFalse(temp.root.resolve("interrupted.json").exists())
    }

    @Test
    fun discardWaitsForPendingWriteAndLeavesNoCheckpoint() = runTest {
        val f = RecordingFiles(temp.root)
        val p = RecordingPersistence(f, this, StandardTestDispatcher(testScheduler))
        val s = RunSession(1000, "Test")
        p.checkpoint(2000, { f.capture(s, 2000, 1.0, .9) }, { throw it })
        val discarded = launch(start = CoroutineStart.UNDISPATCHED) { p.discard() }
        assertFalse(discarded.isCompleted)
        runCurrent()
        discarded.join()
        assertFalse(temp.root.resolve("interrupted.json").exists())
        assertFalse(temp.root.resolve("interrupted-metrics.json").exists())
    }

    @Test
    fun captureIsDetachedFromLaterMutations() {
        val f = RecordingFiles(temp.root)
        val s = RunSession(1000, "Test")
        s.metrics(10.0, 2.0)
        val captured = f.capture(s, 2000, 1.0, .9)
        s.metrics(100.0, 3.0)
        s.hr(3000, 170.0)
        s.finish(5000)
        assertTrue(captured.workout.contains("\"distance\":10"))
        assertFalse(captured.workout.contains("170"))
        assertFalse(captured.ended)
    }

    @Test
    fun failedFinalSaveKeepsCheckpointAndAllowsRetry() = runTest {
        val f = RecordingFiles(temp.root)
        val p = RecordingPersistence(f, this, StandardTestDispatcher(testScheduler))
        val s = RunSession(1000, "Test")
        p.checkpoint(2000, { f.capture(s, 2000, 1.0, .9) }, { throw it })
        runCurrent()
        temp.root.resolve("outbox").writeText("blocked directory")
        s.finish(3000)
        try {
            p.save(f.capture(s, 3000, 1.0, .9))
            fail("Save should fail")
        } catch (_: java.io.IOException) {}
        assertTrue(temp.root.resolve("interrupted.json").exists())
        temp.root.resolve("outbox").delete()
        p.save(f.capture(s, 3000, 1.0, .9))
        assertTrue(f.run(s.id).readable)
    }
}
