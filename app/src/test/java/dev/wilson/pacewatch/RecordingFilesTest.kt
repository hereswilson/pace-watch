package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class RecordingFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun failedPartialExportKeepsLastGoodPayloadAndCanRetry() {
        val files = RecordingFiles(temp.root)
        val run = RunSession(1000, "SYNTHETIC")
        run.metrics(100.0, 3.0)
        run.finish(40000)
        files.save(run, 40000, 1.0, .9)
        val output = temp.root.resolve("outbox/${run.id}.json")
        val original = output.readBytes()
        val metrics = files.metricJson(run.id)
        for (cut in listOf(0, 1, 8192, 32768)) {
            try {
                files.export(run.id, metrics) { writer ->
                    writer.write("x".repeat(cut))
                    writer.flush()
                    throw java.io.IOException("Injected storage exhaustion after $cut bytes")
                }
                fail("Partial export published")
            } catch (_: java.io.IOException) {}
            assertArrayEquals("cut=$cut original must survive", original, output.readBytes())
            assertFalse(
                "cut=$cut temporary output cleaned",
                temp.root.resolve("outbox/${run.id}.json.tmp").exists(),
            )
            assertTrue(files.run(run.id).readable)
        }
        files.export(run.id, metrics) { it.write(original.toString(Charsets.UTF_8)) }
        assertArrayEquals(original, output.readBytes())
    }

    @Test
    fun unfinishedSaveIsRejectedWithoutPublishingARecording() {
        val files = RecordingFiles(temp.root)
        val run = RunSession(1000, "UNFINISHED")
        try {
            files.save(run, 2000, 1.0, .9)
            fail("Unfinished save accepted")
        } catch (_: IllegalStateException) {}
        assertTrue("No partial recording may appear in history", files.history().isEmpty())
        assertFalse(
            "Rejected save must not publish metrics",
            temp.root.resolve("metrics/${run.id}.json").exists(),
        )
    }

    @Test
    fun savedRunAndSidecarRoundTrip() {
        val files = RecordingFiles(temp.root)
        val s = RunSession(1000, "Test")
        s.metrics(100.0, 2.0)
        s.hr(2000, 140.0)
        s.finish(11000)
        files.save(s, 11000, 1.0, .9)
        val saved = files.run(s.id)
        assertEquals(100.0, saved.distance, 0.0)
        assertEquals(10000L, saved.moving)
        assertEquals(140.0, saved.bio!!.heartAverage!!, 0.0)
        assertEquals(
            "PHONE",
            JSONObject(temp.root.resolve("outbox/${s.id}.json").readText())
                .getJSONObject("workout")
                .getString("recordType"),
        )
    }

    @Test
    fun readsLegacyWithoutSidecar() {
        val s = RunSession(1000, "Test")
        s.finish(11000)
        val f = temp.root.resolve("outbox/${s.id}.json")
        requireNotNull(f.parentFile).mkdirs()
        f.writeText(s.envelope(11000, 1.0, .9).toString())
        val saved = RecordingFiles(temp.root).run(s.id)
        assertNull(saved.bio)
        assertTrue(saved.readable)
    }

    @Test
    fun deletionCannotEscapeRecordingDirectory() {
        val protected = temp.root.resolve("keep.json")
        protected.writeText("keep")
        try {
            RecordingFiles(temp.root).delete("../keep")
            fail("Path traversal accepted")
        } catch (_: IllegalArgumentException) {}
        assertTrue(protected.exists())
    }

    @Test
    fun deletingRecordingAlsoDeletesSidecar() {
        val s = RunSession(1000, "Test")
        s.finish(2000)
        val files = RecordingFiles(temp.root)
        files.save(s, 2000, 1.0, .9)
        files.delete(s.id)
        assertFalse(temp.root.resolve("outbox/${s.id}.json").exists())
        assertFalse(temp.root.resolve("metrics/${s.id}.json").exists())
    }
}
