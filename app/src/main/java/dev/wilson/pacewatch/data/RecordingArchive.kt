package dev.wilson.pacewatch.data

import android.content.Context
import android.os.Trace
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.wilson.pacewatch.contracts.SavedRun
import java.io.File
import java.io.Writer
import org.json.JSONArray
import org.json.JSONObject

/** Blocking store operations; callers use Dispatchers.IO. */
class RecordingArchive(private val files: RecordingFiles, val database: RecordingDatabase) {
    private val dao = database.recordings()

    // ponytail: one archive lock serializes file/database transitions; split per run if concurrent
    // exports become necessary.
    @Synchronized fun append(batch: RecordingBatch) = dao.append(batch)

    @Synchronized
    fun finish(batch: RecordingBatch) {
        if (dao.run(batch.run.id)?.state !in setOf("ready", "saved")) dao.append(batch)
        export(batch.run.id)
    }

    @Synchronized
    fun recover(id: String): SavedRun {
        val row = dao.run(id) ?: error("Recording not found")
        check(!row.legacy && row.state != "deleting")
        if (row.state == "recording") {
            val header = JSONObject(row.envelope)
            val workout = header.getJSONObject("workout")
            workout.getJSONObject("summary").put("endTimestamp", row.updatedAt)
            row.openLap?.let { workout.getJSONArray("laps").put(JSONObject(it)) }
            dao.update(
                row.copy(
                    envelope = header.toString(),
                    biometrics = JSONObject(row.biometrics).put("recovered", true).toString(),
                    openLap = null,
                    state = "ready",
                )
            )
        }
        export(id)
        return run(id)
    }

    private fun export(id: String) {
        val row = dao.run(id) ?: error("Recording not found")
        check(row.state in setOf("ready", "saved"))
        files.export(id, row.biometrics) { writeEnvelope(row, it) }
        dao.state(id, "saved")
    }

    /** Constant page size: never materializes a full route or JSON document. */
    fun writeEnvelope(row: RecordedRun, output: Writer) {
        check(!row.legacy)
        val writer = JsonWriter(output)
        fun writeValue(value: Any?) {
            when (value) {
                null,
                JSONObject.NULL -> writer.nullValue()
                is JSONObject -> {
                    writer.beginObject()
                    val keys = value.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        writer.name(key)
                        writeValue(value.get(key))
                    }
                    writer.endObject()
                }
                is JSONArray -> {
                    writer.beginArray()
                    for (i in 0 until value.length()) writeValue(value.get(i))
                    writer.endArray()
                }
                is Boolean -> writer.value(value)
                is Number -> writer.value(value)
                else -> writer.value(value.toString())
            }
        }
        fun samples(kind: Int) {
            writer.beginArray()
            var after = -1
            var count = 0
            while (true) {
                val page = dao.samples(row.id, kind, after, 128)
                if (page.isEmpty()) break
                for (sample in page) {
                    check(sample.sequence == count) { "Recording sample gap" }
                    if (kind == 0) {
                        val point = JSONObject(sample.json)
                        if (
                            sample.sequence == row.pointCount - 1 &&
                                row.pointCount > 1 &&
                                row.state != "recording"
                        )
                            point.put("event", "end")
                        writeValue(point)
                    } else writeValue(JSONArray(sample.json))
                    after = sample.sequence
                    count++
                }
            }
            check(count == if (kind == 0) row.pointCount else row.heartCount) {
                "Recording sample count mismatch"
            }
            writer.endArray()
        }
        val root = JSONObject(row.envelope)
        writer.beginObject()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            writer.name(key)
            if (key != "workout") writeValue(root.get(key))
            else {
                val workout = root.getJSONObject(key)
                writer.beginObject()
                val names = workout.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    writer.name(name)
                    when (name) {
                        "waypoints" -> samples(0)
                        "hkHeartRate" -> samples(1)
                        else -> writeValue(workout.get(name))
                    }
                }
                writer.endObject()
            }
        }
        writer.endObject()
        writer.flush()
    }

    /**
     * Called on IO by transfer/export operations; cannot export an active or unsealed checkpoint.
     */
    @Synchronized
    fun prepareBackup(id: String, checkCancelled: () -> Unit): Pair<File, String> {
        indexLegacy()
        val row = dao.run(id) ?: error("Recording not found")
        check(row.state == "saved" && row.readable) { "Finish or recover the recording first" }
        return files.prepareBackup(
            dev.wilson.pacewatch.backup.BackupInfo(
                id,
                row.title.take(500),
                row.start,
                row.distance,
                row.moving,
            ),
            checkCancelled,
        )
    }

    @Synchronized
    internal fun prepareUpload(
        id: String,
        uploadFiles: UploadFiles,
        checkCancelled: () -> Unit,
    ): UploadSnapshot {
        indexLegacy()
        val row = dao.run(id) ?: error("Recording not found")
        check(row.state == "saved" && row.readable) { "Finish or recover the recording first" }
        return uploadFiles.snapshot(id, checkCancelled)
    }

    @Synchronized
    fun exportTcx(id: String, checkCancelled: () -> Unit = {}): File {
        indexLegacy()
        val row = dao.run(id) ?: error("Recording not found")
        check(row.state == "saved" && row.readable) {
            "Finish or recover the recording before exporting"
        }
        return files.exportTcx(id, checkCancelled)
    }

    @Synchronized
    fun delete(id: String) {
        dao.run(id)?.let { dao.state(id, "deleting") }
        files.removeExport(id)
        dao.delete(id)
    }

    @Synchronized
    fun history(offset: Int = 0, limit: Int = 50): List<SavedRun> {
        Trace.beginSection("Pace.history")
        try {
            require(offset >= 0 && limit in 1..100)
            indexLegacy()
            return dao.history(offset, limit).map { listing(it) }
        } finally {
            Trace.endSection()
        }
    }

    @Synchronized
    fun route(
        id: String,
        checkCancelled: () -> Unit = {},
    ): dev.wilson.pacewatch.contracts.RoutePreview {
        Trace.beginSection("Pace.route")
        try {
            checkCancelled()
            indexLegacy()
            val row = dao.run(id) ?: error("Recording not found")
            check(row.state == "saved" && row.readable) {
                "Save or recover the run before reviewing its route"
            }
            if (row.legacy) return files.route(id, checkCancelled)
            val reducer =
                RouteReader.reducer(
                    JSONObject(row.envelope).getJSONObject("workout"),
                    row.pointCount,
                )
            var after = -1
            var next = 0
            while (true) {
                checkCancelled()
                val page = dao.samples(id, 0, after, 128)
                if (page.isEmpty()) break
                for (sample in page) {
                    checkCancelled()
                    check(sample.sequence >= next)
                    reducer.missing(sample.sequence - next)
                    RouteReader.add(reducer, JSONObject(sample.json))
                    next = sample.sequence + 1
                    after = sample.sequence
                }
            }
            reducer.missing(row.pointCount - next)
            return reducer.finish()
        } finally {
            Trace.endSection()
        }
    }

    @Synchronized
    fun review(id: String): dev.wilson.pacewatch.contracts.RunReview {
        indexLegacy()
        val row = dao.run(id) ?: error("Recording not found")
        check(row.state == "saved" && row.readable) {
            "Save or recover the run before reviewing splits"
        }
        return if (row.legacy) files.review(id)
        else
            splitReview(
                JSONObject(row.envelope).getJSONObject("workout"),
                JSONObject(row.biometrics),
            )
    }

    @Synchronized
    fun run(id: String): SavedRun {
        var row = dao.run(id)
        if (row == null) {
            indexLegacy()
            row = dao.run(id)
        }
        val r = row ?: error("Recording not found")
        return listing(
            RunListing(
                r.id,
                r.start,
                r.updatedAt,
                r.title,
                r.distance,
                r.moving,
                r.averageSpeed,
                r.biometrics,
                r.state,
                r.readable,
            )
        )
    }

    private fun listing(row: RunListing) =
        SavedRun(
            row.id,
            row.title,
            row.start,
            row.distance,
            row.moving,
            row.averageSpeed,
            runCatching { bioReport(JSONObject(row.biometrics)) }.getOrNull(),
            row.readable,
            recoveryAvailable = row.state in setOf("recording", "ready"),
        )

    private fun legacySummary(file: File): SavedRun {
        var title = "Run"
        var start: Long? = null
        var distance = 0.0
        var moving = 0L
        var average = 0.0
        JsonReader(file.bufferedReader()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() != "workout") {
                    reader.skipValue()
                    continue
                }
                reader.beginObject()
                while (reader.hasNext()) when (reader.nextName()) {
                    "name" ->
                        if (reader.peek() == JsonToken.NULL) reader.nextNull()
                        else title = reader.nextString()
                    "summary" -> {
                        reader.beginObject()
                        while (reader.hasNext()) when (reader.nextName()) {
                            "startTimestamp" -> start = reader.nextLong()
                            "distance" -> distance = reader.nextDouble()
                            "movingTime" -> moving = reader.nextLong()
                            "averageSpeed" -> average = reader.nextDouble()
                            else -> reader.skipValue()
                        }
                        reader.endObject()
                    }
                    else -> reader.skipValue()
                }
                reader.endObject()
            }
            reader.endObject()
        }
        return SavedRun(
            file.nameWithoutExtension,
            title,
            requireNotNull(start),
            distance,
            moving,
            average,
        )
    }

    /**
     * Preserve external JSON import/export compatibility; only new/changed legacy files are parsed.
     */
    private fun indexLegacy() {
        val known = dao.identities().associateBy { it.id }
        known.values.filter { it.state == "deleting" }.forEach { delete(it.id) }
        val exports = files.exports()
        val present = exports.map { it.nameWithoutExtension }.toSet()
        known.values.filter { it.legacy && it.id !in present }.forEach { dao.delete(it.id) }
        for (file in exports) {
            val id = file.nameWithoutExtension
            val old = known[id]
            val signature = "${file.length()}:${file.lastModified()}"
            if (old != null && (!old.legacy || old.signature == signature)) continue
            val saved =
                runCatching { legacySummary(file) }
                    .getOrElse {
                        SavedRun(id, "Unreadable recording", 0, 0.0, 0, 0.0, readable = false)
                    }
            val row =
                RecordedRun(
                    id,
                    saved.start,
                    file.lastModified(),
                    saved.title,
                    saved.distance,
                    saved.moving,
                    saved.averageSpeed,
                    runCatching { files.metricJson(id) }.getOrDefault("{}"),
                    "",
                    null,
                    "saved",
                    0,
                    0,
                    0,
                    0,
                    true,
                    signature,
                    saved.readable,
                )
            if (old == null) dao.insert(row) else dao.update(row)
        }
    }
}

object ArchiveProvider {
    @Volatile private var archive: RecordingArchive? = null

    fun get(context: Context): RecordingArchive =
        archive
            ?: synchronized(this) {
                archive
                    ?: RecordingArchive(
                            RecordingFiles(context.applicationContext.filesDir),
                            openRecordingDatabase(context.applicationContext, "recordings.db"),
                        )
                        .also { archive = it }
            }
}

/** Acknowledged batches use WAL plus FULL sync; no durability relaxation for benchmark speed. */
fun openRecordingDatabase(context: Context, name: String): RecordingDatabase =
    Room.databaseBuilder(context.applicationContext, RecordingDatabase::class.java, name)
        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
        .addCallback(
            object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA synchronous=FULL")
                }
            }
        )
        .build()
