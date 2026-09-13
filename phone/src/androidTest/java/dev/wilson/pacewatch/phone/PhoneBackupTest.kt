package dev.wilson.pacewatch.phone

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.backup.*
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.data.PhoneStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneBackupTest {
    @Test
    fun receivedBackupListsAndSavesThroughTheDocumentProvider() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "fixture").apply { mkdirs() }
        val archive = File(root, "source.zip")
        InstrumentationRegistry.getInstrumentation().context.assets.open("watch-backup.zip").use {
            input ->
            archive.outputStream().use { input.copyTo(it) }
        }
        val manifest =
            java.util.zip.ZipFile(archive).use { zip ->
                org.json.JSONObject(
                    zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().use {
                        it.readText()
                    }
                )
            }
        val id = manifest.getString("id")
        val digest = BackupBundle.digest(archive)
        val repository = PhoneStore(context)
        archive.inputStream().use { BackupBundle.receive(repository.root, id, digest, it) }
        val backup = repository.list(0).single { it.id == id }
        assertEquals(5000.0, backup.distance, 0.0)
        java.util.zip.ZipFile(archive).use { zip ->
            assertEquals(
                setOf("manifest.json", "recording.json", "metrics.json", "activity.tcx"),
                zip.entries().asSequence().map { it.name }.toSet(),
            )
        }
        val forbidden = File(context.cacheDir, "forbidden-export")
        forbidden.writeText("unchanged")
        try {
            for (destination in
                listOf(forbidden.toURI().toString(), "https://example.invalid/run")) {
                try {
                    repository.save(backup, BackupFormat.ZIP, destination)
                    fail("Accepted a non-document destination")
                } catch (_: IllegalArgumentException) {}
                assertEquals("unchanged", forbidden.readText())
            }
        } finally {
            forbidden.delete()
        }
        for (format in BackupFormat.entries) {
            repository.save(backup, format, "content://dev.wilson.pacewatch.saveprobe/export")
            val saved = File(context.cacheDir, "saved-probe")
            val expected =
                if (format == BackupFormat.ZIP) archive.readBytes()
                else
                    java.util.zip.ZipFile(archive).use { zip ->
                        zip.getInputStream(zip.getEntry("activity.tcx")).use { it.readBytes() }
                    }
            assertArrayEquals(expected, saved.readBytes())
            if (format == BackupFormat.TCX) {
                val xml =
                    javax.xml.parsers.DocumentBuilderFactory.newInstance()
                        .apply { isNamespaceAware = true }
                        .newDocumentBuilder()
                        .parse(saved)
                assertEquals(
                    601,
                    xml.getElementsByTagNameNS(
                            "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2",
                            "Trackpoint",
                        )
                        .length,
                )
                assertEquals(
                    2,
                    xml.getElementsByTagNameNS(
                            "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2",
                            "Lap",
                        )
                        .length,
                )
            }
            assertTrue(File(repository.root, "$id/$digest/recording.json").exists())
        }
    }
}
