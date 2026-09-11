package dev.wilson.pacewatch.backup

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONObject

data class BackupInfo(
    val id: String,
    val title: String,
    val start: Long,
    val distance: Double,
    val moving: Long,
)

/** Shared, versioned backup format; no Android, network, UI, or recorder dependency. */
object BackupBundle {
    const val OFFER = "/pace-backup/v1/offer/"
    const val RECEIPT = "/pace-backup/v1/receipt/"
    const val LIMIT = 256L * 1024 * 1024
    val names = setOf("recording.json", "metrics.json", "activity.tcx")

    fun identity(id: String) {
        require(id.matches(Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))) {
            "Invalid recording identity"
        }
    }

    fun hash(value: String) {
        require(value.matches(Regex("[0-9a-f]{64}"))) { "Invalid backup digest" }
    }

    private fun copy(
        input: InputStream,
        output: OutputStream,
        limit: Long,
        checkCancelled: () -> Unit,
    ): Long {
        val buffer = ByteArray(65536)
        var count = 0L
        while (true) {
            checkCancelled()
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            require(count <= limit) { "Backup exceeds size limit" }
            output.write(buffer, 0, n)
        }
        return count
    }

    fun digest(file: File, checkCancelled: () -> Unit = {}): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            copy(
                input,
                object : OutputStream() {
                    override fun write(b: Int) {
                        md.update(b.toByte())
                    }

                    override fun write(b: ByteArray, off: Int, len: Int) {
                        md.update(b, off, len)
                    }
                },
                LIMIT,
                checkCancelled,
            )
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun info(json: JSONObject): BackupInfo {
        require(json.getInt("version") == 1)
        return BackupInfo(
                json.getString("id"),
                json.getString("title"),
                json.getLong("start"),
                json.getDouble("distance"),
                json.getLong("moving"),
            )
            .also {
                identity(it.id)
                require(
                    it.title.length <= 500 &&
                        it.start >= 0 &&
                        it.distance.isFinite() &&
                        it.distance >= 0 &&
                        it.moving >= 0
                )
            }
    }

    fun create(
        info: BackupInfo,
        files: Map<String, File>,
        target: File,
        checkCancelled: () -> Unit = {},
    ): String {
        require(files.keys == names)
        identity(info.id)
        val manifest =
            JSONObject()
                .put("version", 1)
                .put("id", info.id)
                .put("title", info.title)
                .put("start", info.start)
                .put("distance", info.distance)
                .put("moving", info.moving)
        info(manifest)
        val entries = JSONObject()
        var total = 0L
        for (name in names) {
            val file = files.getValue(name)
            require(file.isFile)
            total += file.length()
            require(total <= LIMIT)
            entries.put(
                name,
                JSONObject().put("size", file.length()).put("sha256", digest(file, checkCancelled)),
            )
        }
        manifest.put("files", entries)
        target.parentFile!!.mkdirs()
        val temp = File(target.path + ".tmp")
        try {
            FileOutputStream(temp).use { stream ->
                val zip =
                    ZipOutputStream(
                        object : FilterOutputStream(stream) {
                            override fun close() {
                                flush()
                            }
                        }
                    )
                try {
                    for (name in listOf("manifest.json") + names) {
                        checkCancelled()
                        zip.putNextEntry(ZipEntry(name).apply { time = 0 })
                        if (name == "manifest.json")
                            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
                        else
                            files.getValue(name).inputStream().use {
                                copy(it, zip, LIMIT, checkCancelled)
                            }
                        zip.closeEntry()
                    }
                    zip.finish()
                    zip.flush()
                } finally {
                    zip.close()
                }
                stream.fd.sync()
            }
            val hash = digest(temp, checkCancelled)
            checkCancelled()
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            return hash
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    fun manifest(directory: File): BackupInfo = info(readManifest(directory))

    private fun readManifest(directory: File): JSONObject {
        val file = File(directory, "manifest.json")
        require(file.length() in 1..32768)
        return try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (e: org.json.JSONException) {
            throw IllegalArgumentException("Malformed backup manifest", e)
        }
    }

    private fun verify(directory: File, id: String, checkCancelled: () -> Unit): BackupInfo {
        val manifest = readManifest(directory)
        val result = info(manifest)
        require(result.id == id)
        val entries = manifest.getJSONObject("files")
        require(entries.keys().asSequence().toSet() == names)
        for (name in names) {
            val item = entries.getJSONObject(name)
            val file = File(directory, name)
            require(
                file.isFile &&
                    file.length() == item.getLong("size") &&
                    digest(file, checkCancelled) == item.getString("sha256")
            ) {
                "Backup file verification failed"
            }
        }
        return result
    }

    fun exportFile(directory: File, name: String, checkCancelled: () -> Unit = {}): File {
        val manifest = readManifest(directory)
        info(manifest)
        require(name in names || name == "backup.zip")
        val file = File(directory, name)
        val expected =
            if (name == "backup.zip") directory.name
            else manifest.getJSONObject("files").getJSONObject(name).getString("sha256")
        hash(expected)
        require(digest(file, checkCancelled) == expected) { "Phone backup failed verification" }
        return file
    }

    /**
     * Receipt may only be sent after this function returns. Immutable versions make retries
     * idempotent.
     */
    @Synchronized
    fun receive(
        root: File,
        id: String,
        digest: String,
        input: InputStream,
        checkCancelled: () -> Unit = {},
    ): BackupInfo {
        identity(id)
        hash(digest)
        val incoming = File(root, "incoming").canonicalFile
        // receive is serialized in the app process; these are abandoned pre-commit files only.
        for (old in incoming.listFiles().orEmpty()) {
            if (runCatching { identity(old.name) }.isSuccess) {
                check(old.canonicalFile.toPath().startsWith(incoming.toPath()))
                check(old.deleteRecursively())
            }
        }
        val target = File(root, "$id/$digest")
        if (target.exists()) {
            try {
                return verify(target, id, checkCancelled)
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (_: Exception) {
                /* Verify a fresh delivery before replacing a damaged copy. */
            }
        }
        val staging = File(root, "incoming/${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val archive = File(staging, "payload.zip")
            FileOutputStream(archive).use {
                copy(input, it, LIMIT, checkCancelled)
                it.fd.sync()
            }
            require(digest(archive, checkCancelled) == digest) { "Backup digest mismatch" }
            ZipFile(archive).use { zip ->
                val entries = zip.entries().asSequence().take(5).toList()
                require(
                    entries.size == 4 && entries.map { it.name }.toSet() == names + "manifest.json"
                ) {
                    "Unexpected backup contents"
                }
                var total = 0L
                for (entry in entries) {
                    require(!entry.isDirectory)
                    val limit = if (entry.name == "manifest.json") 32768L else LIMIT - total
                    FileOutputStream(File(staging, entry.name)).use { out ->
                        zip.getInputStream(entry).use {
                            total += copy(it, out, limit, checkCancelled)
                        }
                        out.fd.sync()
                    }
                    require(total <= LIMIT)
                }
            }
            val result = verify(staging, id, checkCancelled)
            check(archive.renameTo(File(staging, "backup.zip")))
            checkCancelled()
            target.parentFile!!.mkdirs()
            val quarantine = File(root, "damaged/${UUID.randomUUID()}")
            if (target.exists()) {
                quarantine.parentFile!!.mkdirs()
                Files.move(target.toPath(), quarantine.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            try {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: Exception) {
                if (quarantine.exists() && !target.exists())
                    Files.move(quarantine.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                throw e
            }
            return result
        } finally {
            check(
                staging.canonicalFile
                    .toPath()
                    .startsWith(File(root, "incoming").canonicalFile.toPath())
            )
            if (staging.exists()) check(staging.deleteRecursively())
        }
    }
}
