package dev.wilson.pacewatch.backup

import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

class BackupBundleTest {
    @get:Rule val temp = TemporaryFolder()
    private val id = "12345678-1234-1234-1234-123456789abc"

    private fun sources() =
        listOf("recording.json", "metrics.json", "activity.tcx").associateWith {
            File(temp.root, it).apply { writeText("content $it") }
        }

    @Test
    fun bundleRoundTripsAndRetryDoesNotReplaceTheVerifiedCopy() {
        val info = BackupInfo(id, "Tempo <run>", 1000, 1234.5, 60000)
        val zip = File(temp.root, "backup.zip")
        val hash = BackupBundle.create(info, sources(), zip)
        val root = File(temp.root, "phone")
        assertEquals(info, zip.inputStream().use { BackupBundle.receive(root, id, hash, it) })
        val copy = File(root, "$id/$hash/activity.tcx")
        val timestamp = copy.lastModified()
        assertEquals("content activity.tcx", copy.readText())
        zip.inputStream().use { BackupBundle.receive(root, id, hash, it) }
        assertEquals(timestamp, copy.lastModified())
        assertTrue(File(temp.root, "recording.json").exists())
    }

    @Test
    fun wrongHashOrIdentityNeverProducesAReceivedBackup() {
        val zip = File(temp.root, "backup.zip")
        val hash = BackupBundle.create(BackupInfo(id, "Run", 1000, 1.0, 1000), sources(), zip)
        val root = File(temp.root, "phone")
        try {
            zip.inputStream().use { BackupBundle.receive(root, id, "0".repeat(64), it) }
            fail()
        } catch (_: IllegalArgumentException) {}
        try {
            zip.inputStream().use { BackupBundle.receive(root, "../escape", hash, it) }
            fail()
        } catch (_: IllegalArgumentException) {}
        assertFalse(File(root, "$id/$hash").exists())
    }

    @Test
    fun unexpectedZipEntriesAndManifestMismatchAreRejected() {
        val zip = File(temp.root, "bad.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(java.util.zip.ZipEntry("../escape"))
            out.write("bad".toByteArray())
            out.closeEntry()
        }
        try {
            zip.inputStream().use {
                BackupBundle.receive(File(temp.root, "phone"), id, BackupBundle.digest(zip), it)
            }
            fail()
        } catch (_: IllegalArgumentException) {}
        assertFalse(File(temp.root, "escape").exists())
        val hash = BackupBundle.create(BackupInfo(id, "Run", 1000, 1.0, 1000), sources(), zip)
        try {
            zip.inputStream().use {
                BackupBundle.receive(
                    File(temp.root, "phone"),
                    "12345678-1234-1234-1234-123456789abd",
                    hash,
                    it,
                )
            }
            fail()
        } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun damagedReceivedFilesAreRepairedOnlyByAVerifiedDelivery() {
        val zip = File(temp.root, "backup.zip")
        val hash = BackupBundle.create(BackupInfo(id, "Run", 1000, 1.0, 1000), sources(), zip)
        val root = File(temp.root, "phone")
        zip.inputStream().use { BackupBundle.receive(root, id, hash, it) }
        File(root, "$id/$hash/activity.tcx").writeText("broken")
        try {
            BackupBundle.exportFile(File(root, "$id/$hash"), "activity.tcx")
            fail()
        } catch (_: IllegalArgumentException) {}
        zip.inputStream().use { BackupBundle.receive(root, id, hash, it) }
        assertEquals("content activity.tcx", File(root, "$id/$hash/activity.tcx").readText())
    }

    @Test
    fun retryCleansAbandonedUncommittedFiles() {
        val root = File(temp.root, "phone")
        val abandoned =
            File(root, "incoming/12345678-1234-1234-1234-123456789abd").apply { mkdirs() }
        File(abandoned, "payload.zip").writeText("interrupted")
        val zip = File(temp.root, "backup.zip")
        val hash = BackupBundle.create(BackupInfo(id, "Run", 1000, 1.0, 1000), sources(), zip)
        zip.inputStream().use { BackupBundle.receive(root, id, hash, it) }
        assertFalse(abandoned.exists())
        assertTrue(File(root, "$id/$hash/manifest.json").exists())
    }

    @Test
    fun cancellationKeepsPriorExportAndCleansTemporaryData() {
        val zip = File(temp.root, "backup.zip")
        zip.writeText("previous")
        try {
            BackupBundle.create(BackupInfo(id, "Run", 1000, 1.0, 1000), sources(), zip) {
                throw java.util.concurrent.CancellationException()
            }
            fail()
        } catch (_: java.util.concurrent.CancellationException) {}
        assertEquals("previous", zip.readText())
        assertFalse(File(zip.path + ".tmp").exists())
    }
}
