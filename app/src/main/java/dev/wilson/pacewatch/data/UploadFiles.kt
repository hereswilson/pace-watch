package dev.wilson.pacewatch.data

import android.util.JsonReader
import android.util.JsonToken
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.json.JSONException
import org.json.JSONObject

internal data class UploadSnapshot(
    val identity: UploadIdentity,
    val size: Long,
    val sha256: String,
    val md5: String,
)

/**
 * Frozen upload JSON bytes; known legacy elevation is normalized before signing. Hashing and
 * copying use bounded buffers and no full-route materialization.
 */
internal class UploadFiles(private val files: File) {
    companion object {
        const val MAX_BYTES = 52428800L
    }

    fun file(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(files, "uploads/$id.json")
    }

    fun inspect(source: File, id: String, checkCancelled: () -> Unit = {}): UploadIdentity =
        inspectRecording(source, id, checkCancelled).first

    private fun inspectRecording(
        source: File,
        id: String,
        checkCancelled: () -> Unit,
    ): Pair<UploadIdentity, Boolean> {
        var legacy = false
        fun invalidHeight(reader: JsonReader, extremum: Boolean = false): Boolean {
            if (reader.peek() != JsonToken.NUMBER) {
                reader.skipValue()
                return false
            }
            return LegacyUploadElevation.invalid(reader.nextDouble(), extremum)
        }
        require(source.length() in 1..MAX_BYTES)
        var rootId: String? = null
        var activityId: String? = null
        var plannedId: String? = null
        var ended: Long? = null
        var start: Long? = null
        var moving: Long? = null
        var distance: Double? = null
        var type: String? = null
        var sync = false
        JsonReader(
                object : java.io.FilterReader(source.reader(Charsets.UTF_8)) {
                    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                        checkCancelled()
                        return super.read(buffer, offset, length)
                    }
                }
            )
            .use { r ->
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "workoutId" -> rootId = r.nextString()
                    "syncStrava" -> {
                        val value = r.nextBoolean()
                        sync = sync || value
                    }
                    "workout" -> {
                        r.beginObject()
                        while (r.hasNext()) when (r.nextName()) {
                            "id" -> activityId = r.nextString()
                            "workoutId" -> plannedId = r.nextString()
                            "type" -> type = r.nextString()
                            "syncStrava" -> {
                                val value = r.nextBoolean()
                                sync = sync || value
                            }
                            "summary" -> {
                                r.beginObject()
                                while (r.hasNext()) when (val field = r.nextName()) {
                                    "startTimestamp" -> start = r.nextLong()
                                    "endTimestamp" -> ended = r.nextLong()
                                    "movingTime" -> moving = r.nextLong()
                                    "distance" -> distance = r.nextDouble()
                                    "minElevation",
                                    "maxElevation",
                                    "totalElevationGain" -> {
                                        val invalid =
                                            invalidHeight(r, field != "totalElevationGain")
                                        legacy = legacy || invalid
                                    }
                                    else -> r.skipValue()
                                }
                                r.endObject()
                            }
                            "waypoints" -> {
                                if (r.peek() == JsonToken.BEGIN_ARRAY) {
                                    r.beginArray()
                                    while (r.hasNext()) {
                                        if (r.peek() == JsonToken.BEGIN_OBJECT) {
                                            r.beginObject()
                                            while (r.hasNext()) {
                                                if (r.nextName() == "elevation") {
                                                    val invalid = invalidHeight(r)
                                                    legacy = legacy || invalid
                                                } else r.skipValue()
                                            }
                                            r.endObject()
                                        } else r.skipValue()
                                    }
                                    r.endArray()
                                } else r.skipValue()
                            }
                            else -> r.skipValue()
                        }
                        r.endObject()
                    }
                    else -> r.skipValue()
                }
                r.endObject()
                require(r.peek() == JsonToken.END_DOCUMENT)
            }
        require(
            activityId == id &&
                rootId != null &&
                rootId == plannedId &&
                rootId!!.length <= 512 &&
                type == "RUN" &&
                !sync
        )
        require(
            start != null &&
                ended != null &&
                start!! > 0 &&
                ended!! >= start!! &&
                moving != null &&
                moving!! in 1..(ended!! - start!!)
        )
        require(distance != null && distance!!.isFinite() && distance!! >= 0)
        return UploadIdentity(id, rootId!!, start!!, moving!!, distance!!) to legacy
    }

    fun snapshot(id: String, checkCancelled: () -> Unit): UploadSnapshot {
        val target = file(id)
        target.parentFile!!.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        val normalized = File(target.parentFile, target.name + ".tmp.normalized")
        val source = File(files, "outbox/$id.json")
        require(source.length() in 1..MAX_BYTES)
        try {
            val md5 = MessageDigest.getInstance("MD5")
            val sha = MessageDigest.getInstance("SHA-256")
            var total = 0L
            source.inputStream().use { input ->
                FileOutputStream(temp).use { out ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        checkCancelled()
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= MAX_BYTES)
                        out.write(buffer, 0, n)
                        md5.update(buffer, 0, n)
                        sha.update(buffer, 0, n)
                    }
                    out.fd.sync()
                }
            }
            val inspected = inspectRecording(temp, id, checkCancelled)
            val identity =
                if (inspected.second) {
                    checkCancelled()
                    val metadata = File(files, "metrics/$id.json")
                    val nativeGain =
                        if (metadata.exists() && metadata.length() <= 4 * 1024 * 1024) {
                            try {
                                (JSONObject(metadata.readText()).opt("nativeElevationGainMeters")
                                        as? Number)
                                    ?.toDouble()
                                    ?.takeIf { it.isFinite() && it >= 0 && it != Double.MAX_VALUE }
                            } catch (_: JSONException) {
                                null
                            } catch (_: java.io.IOException) {
                                null
                            }
                        } else null
                    checkCancelled()
                    LegacyUploadElevation.rewrite(temp, normalized, nativeGain, checkCancelled)
                    val corrected = inspect(normalized, id, checkCancelled)
                    Files.move(
                        normalized.toPath(),
                        temp.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                    md5.reset()
                    sha.reset()
                    total = 0
                    temp.inputStream().use { input ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            checkCancelled()
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= MAX_BYTES)
                            md5.update(buffer, 0, n)
                            sha.update(buffer, 0, n)
                        }
                    }
                    corrected
                } else inspected.first
            checkCancelled()
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            return UploadSnapshot(
                identity,
                total,
                sha.digest().joinToString("") { "%02x".format(it) },
                Base64.getEncoder().encodeToString(md5.digest()),
            )
        } finally {
            Files.deleteIfExists(temp.toPath())
            Files.deleteIfExists(normalized.toPath())
        }
    }

    fun verify(id: String, sha256: String, size: Long, checkCancelled: () -> Unit) {
        val f = file(id)
        require(f.length() == size && size in 1..MAX_BYTES)
        val sha = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                checkCancelled()
                val n = input.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
            }
        }
        require(sha.digest().joinToString("") { "%02x".format(it) } == sha256)
    }

    fun delete(id: String) {
        Files.deleteIfExists(file(id).toPath())
    }
}
