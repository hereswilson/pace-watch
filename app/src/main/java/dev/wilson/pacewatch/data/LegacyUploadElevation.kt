package dev.wilson.pacewatch.data

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.File
import java.io.FileOutputStream
import java.io.FilterReader
import java.io.OutputStream
import java.math.BigDecimal

/** Only rewrites a new upload snapshot, never the original recording or a queued snapshot. */
internal object LegacyUploadElevation {
    fun invalid(value: Double, extremum: Boolean = false): Boolean =
        !value.isFinite() ||
            value == Double.MAX_VALUE ||
            extremum && value == Int.MAX_VALUE.toDouble()

    fun rewrite(source: File, target: File, nativeGain: Double?, checkCancelled: () -> Unit) {
        FileOutputStream(target).use { stream ->
            var bytes = 0L
            val bounded =
                object : OutputStream() {
                    override fun write(value: Int) {
                        checkCancelled()
                        require(++bytes <= UploadFiles.MAX_BYTES)
                        stream.write(value)
                    }

                    override fun write(buffer: ByteArray, offset: Int, length: Int) {
                        checkCancelled()
                        bytes += length
                        require(bytes <= UploadFiles.MAX_BYTES)
                        stream.write(buffer, offset, length)
                    }
                }
            JsonWriter(bounded.writer(Charsets.UTF_8).buffered()).use { writer ->
                JsonReader(
                        object : FilterReader(source.reader(Charsets.UTF_8)) {
                            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                                checkCancelled()
                                return super.read(buffer, offset, length)
                            }
                        }
                    )
                    .use { reader ->
                        val path = mutableListOf<String?>()
                        fun number(): BigDecimal {
                            val raw = reader.nextString()
                            require(raw.length <= 1024) { "Number exceeds normalization limit" }
                            return BigDecimal(raw)
                        }
                        fun copy(depth: Int) {
                            checkCancelled()
                            require(depth <= 16) { "Recording structure is too deep" }
                            when (reader.peek()) {
                                JsonToken.BEGIN_OBJECT -> {
                                    reader.beginObject()
                                    writer.beginObject()
                                    while (reader.hasNext()) {
                                        val name = reader.nextName()
                                        require(name.length <= 512) {
                                            "Field name exceeds normalization limit"
                                        }
                                        path.add(name)
                                        val summary =
                                            path.size == 3 &&
                                                path[0] == "workout" &&
                                                path[1] == "summary"
                                        val height =
                                            path.size == 4 &&
                                                path[0] == "workout" &&
                                                path[1] == "waypoints" &&
                                                path[2] == null &&
                                                name == "elevation"
                                        val extremum =
                                            summary && name in setOf("minElevation", "maxElevation")
                                        if (summary && name == "totalElevationGain") {
                                            if (reader.peek() == JsonToken.NUMBER) {
                                                val value = number()
                                                if (
                                                    nativeGain != null &&
                                                        value.compareTo(
                                                            BigDecimal.valueOf(nativeGain)
                                                        ) == 0
                                                ) {
                                                    writer.name(name)
                                                    writer.value(value)
                                                }
                                            } else reader.skipValue()
                                        } else if (
                                            (height || extremum) &&
                                                reader.peek() == JsonToken.NUMBER
                                        ) {
                                            val value = number()
                                            if (!invalid(value.toDouble(), extremum)) {
                                                writer.name(name)
                                                writer.value(value)
                                            }
                                        } else {
                                            writer.name(name)
                                            copy(depth + 1)
                                        }
                                        path.removeAt(path.lastIndex)
                                    }
                                    reader.endObject()
                                    writer.endObject()
                                }
                                JsonToken.BEGIN_ARRAY -> {
                                    reader.beginArray()
                                    writer.beginArray()
                                    while (reader.hasNext()) {
                                        path.add(null)
                                        copy(depth + 1)
                                        path.removeAt(path.lastIndex)
                                    }
                                    reader.endArray()
                                    writer.endArray()
                                }
                                JsonToken.NUMBER -> writer.value(number())
                                JsonToken.STRING -> {
                                    val value = reader.nextString()
                                    require(value.length <= 16384) {
                                        "String exceeds normalization limit"
                                    }
                                    writer.value(value)
                                }
                                JsonToken.BOOLEAN -> writer.value(reader.nextBoolean())
                                JsonToken.NULL -> {
                                    reader.nextNull()
                                    writer.nullValue()
                                }
                                else -> error("Invalid recording value")
                            }
                        }
                        copy(0)
                        require(reader.peek() == JsonToken.END_DOCUMENT)
                    }
                writer.flush()
                stream.fd.sync()
            }
        }
    }
}
