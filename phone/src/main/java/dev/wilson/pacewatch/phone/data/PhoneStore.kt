package dev.wilson.pacewatch.phone.data

import android.content.Context
import android.net.Uri
import dev.wilson.pacewatch.backup.BackupBundle
import dev.wilson.pacewatch.contracts.*
import java.io.File
import kotlinx.coroutines.*

class PhoneStore(private val context: Context) : PhoneBackupRepository {
    val root = File(context.filesDir, "backups")

    override suspend fun list(offset: Int): List<PhoneBackup> =
        withContext(Dispatchers.IO) {
            require(offset >= 0)
            val versions =
                root
                    .listFiles()
                    .orEmpty()
                    .filter { it.isDirectory && it.name !in setOf("incoming", "damaged") }
                    .flatMap {
                        it.listFiles().orEmpty().filter { version -> version.isDirectory }.toList()
                    }
            versions
                .sortedByDescending { it.lastModified() }
                .drop(offset)
                .take(50)
                .mapNotNull { folder ->
                    runCatching {
                            val info = BackupBundle.manifest(folder)
                            BackupBundle.identity(folder.parentFile!!.name)
                            BackupBundle.hash(folder.name)
                            require(info.id == folder.parentFile!!.name)
                            PhoneBackup(
                                info.id,
                                folder.name,
                                info.title,
                                info.start,
                                info.distance,
                                info.moving,
                            )
                        }
                        .getOrNull()
                }
        }

    override suspend fun save(backup: PhoneBackup, format: BackupFormat, destination: String) =
        withContext(Dispatchers.IO) {
            BackupBundle.identity(backup.id)
            BackupBundle.hash(backup.digest)
            val folder = File(root, "${backup.id}/${backup.digest}")
            require(BackupBundle.manifest(folder).id == backup.id)
            val job = currentCoroutineContext()
            val source =
                BackupBundle.exportFile(
                    folder,
                    if (format == BackupFormat.TCX) "activity.tcx" else "backup.zip",
                ) {
                    job.ensureActive()
                }
            val uri = Uri.parse(destination)
            require(uri.scheme == "content") { "Choose a document destination" }
            val output =
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")) {
                    "Could not open destination"
                }
            output.use { out ->
                source.inputStream().use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
                out.flush()
            }
        }
}
