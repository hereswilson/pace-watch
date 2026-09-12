package dev.wilson.pacewatch.data

import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.domain.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject

data class SerializedRecording(
    val id: String,
    val ended: Boolean,
    val workout: String,
    val biometrics: String,
)

class RecordingFiles(private val directory: File) {
    private fun record(folder: String, id: String): File {
        require(id.matches(Regex("[0-9a-fA-F-]{36}"))) { "Invalid recording id" }
        return File(directory, "$folder/$id.json")
    }

    private fun write(file: File, json: JSONObject) = write(file, json.toString())

    private fun write(file: File, contents: String) {
        file.parentFile!!.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use {
            it.write(contents.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
        Files.move(
            temp.toPath(),
            file.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    fun exports(): List<File> =
        File(directory, "outbox").listFiles()?.filter {
            it.isFile && it.name.matches(Regex("[0-9a-fA-F-]{36}\\.json"))
        } ?: emptyList()

    fun route(id: String, checkCancelled: () -> Unit): RoutePreview =
        RouteReader.read(record("outbox", id), checkCancelled)

    fun review(id: String): RunReview {
        val metrics = record("metrics", id)
        require(!metrics.exists() || metrics.length() <= 4 * 1024 * 1024) {
            "Metrics exceed review limit"
        }
        return splitReview(
            TcxExport.header(record("outbox", id)),
            if (metrics.exists()) JSONObject(metrics.readText()) else JSONObject(),
        )
    }

    fun metricJson(id: String) = record("metrics", id).takeIf { it.exists() }?.readText() ?: "{}"

    private fun writeStream(target: File, encode: (java.io.Writer) -> Unit) {
        target.parentFile!!.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            FileOutputStream(temp).use { stream ->
                val writer = stream.bufferedWriter()
                encode(writer)
                writer.flush()
                stream.fd.sync()
            }
            Files.move(
                temp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    fun export(id: String, biometrics: String, encode: (java.io.Writer) -> Unit) {
        write(record("metrics", id), biometrics)
        writeStream(record("outbox", id), encode)
    }

    /** On-demand derived export. The original JSON remains authoritative and is never removed. */
    fun exportTcx(id: String, checkCancelled: () -> Unit = {}): File {
        val source = record("outbox", id)
        val target = File(directory, "exports/$id.tcx")
        val metrics = record("metrics", id)
        val automatic =
            if (metrics.exists()) {
                require(metrics.length() <= 4 * 1024 * 1024) { "Metrics exceed export limit" }
                JSONObject(metrics.readText()).optJSONObject("automaticLaps")
            } else null
        writeStream(target) {
            TcxExport.write(source, it, checkCancelled, automatic)
            checkCancelled()
        }
        return target
    }

    fun prepareBackup(
        info: dev.wilson.pacewatch.backup.BackupInfo,
        checkCancelled: () -> Unit,
    ): Pair<File, String> {
        val id = info.id
        val tcx = exportTcx(id, checkCancelled)
        val metric = record("metrics", id)
        val fallback = File(directory, "backups/$id-metrics.json")
        try {
            if (!metric.exists()) {
                fallback.parentFile!!.mkdirs()
                fallback.writeText("{}")
            }
            val zip = File(directory, "backups/$id.zip")
            val digest =
                dev.wilson.pacewatch.backup.BackupBundle.create(
                    info,
                    mapOf(
                        "recording.json" to record("outbox", id),
                        "metrics.json" to if (metric.exists()) metric else fallback,
                        "activity.tcx" to tcx,
                    ),
                    zip,
                    checkCancelled,
                )
            return zip to digest
        } finally {
            fallback.delete()
        }
    }

    private fun removeTcx(id: String) {
        for (name in listOf("$id.tcx", "$id.tcx.tmp")) {
            val file = File(directory, "exports/$name")
            check(!file.exists() || file.delete()) { "Could not delete export" }
        }
    }

    fun removeExport(id: String) {
        for (folder in listOf("outbox", "metrics")) {
            val file = record(folder, id)
            check(!file.exists() || file.delete()) { "Could not delete recording" }
        }
        removeTcx(id)
        File(directory, "backups/$id.zip").delete()
        File(directory, "transfers/$id.json").delete()
    }

    fun selectedPlan(): WorkoutPlan? =
        File(directory, "plan.json")
            .takeIf { it.exists() }
            ?.let { WorkoutPlan(JSONObject(it.readText())) }

    /** A start consumes the exact offline snapshot reviewed by the runner, including free run. */
    fun selectedForStart(expectedRevision: String): WorkoutPlan? {
        val plan = selectedPlan()
        check((plan?.let { preview(it, null).revision } ?: "") == expectedRevision) {
            "Selected workout changed. Review it before starting."
        }
        return plan
    }

    fun readiness(now: Long = System.currentTimeMillis()): PlanReadiness {
        val plan = selectedPlan() ?: return PlanReadiness()
        val selected = PlanReadiness(plan.title, preview(plan, null).revision)
        if (plan.workoutId.isBlank()) return selected
        return try {
            val file = File(directory, "training-plan.json")
            if (!file.exists())
                return selected.copy(
                    warning = "Catalog unavailable. This run uses your saved workout."
                )
            require(file.length() <= 4 * 1024 * 1024) { "Workout catalog is too large" }
            val json = JSONObject(file.readText())
            val row = validateCatalog(json).firstOrNull { it.getString("id") == plan.workoutId }
            val fetched = json.optLong("fetchedAt", 0).takeIf { it > 0 && it <= now }
            val warning =
                when {
                    row == null ||
                        !row.optBoolean("available") ||
                        row.optBoolean("completed") ||
                        row.optBoolean("skipped") ->
                        "Workout no longer available in the catalog. Start uses your saved version."
                    preview(WorkoutPlan(row.getJSONObject("plan")), null).revision !=
                        selected.revision ->
                        "Workout changed. Start uses the saved version. Choose workout to update it."
                    fetched == null -> "Catalog age is unknown. This run uses your saved workout."
                    now - fetched >= 86400000L ->
                        "Catalog is at least a day old. This run uses your saved workout; refresh Workouts to check for changes."
                    else -> ""
                }
            selected.copy(warning = warning, fetchedAt = fetched)
        } catch (_: Exception) {
            selected.copy(
                warning = "Catalog could not be checked. This run uses your saved workout."
            )
        }
    }

    private fun validateCatalog(json: JSONObject): List<JSONObject> {
        require(json.getInt("version") == 1) { "Unsupported workout catalog" }
        val rows = json.getJSONArray("workouts")
        require(rows.length() <= 1000) { "Workout catalog is too large" }
        val ids = HashSet<String>()
        return (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            val id = row.getString("id")
            require(id.isNotBlank() && id.length <= 512 && ids.add(id)) {
                "Missing or duplicate workout identity"
            }
            if (row.optBoolean("available")) {
                val plan = WorkoutPlan(row.getJSONObject("plan"))
                require(plan.workoutId == id) { "Workout identity does not match its plan" }
            }
            row
        }
    }

    /** A catalog refresh never overwrites the selected recording's plan snapshot. */
    fun replaceTrainingPlan(json: JSONObject) {
        validateCatalog(json)
        val contents = json.toString()
        require(contents.toByteArray(Charsets.UTF_8).size <= 4 * 1024 * 1024) {
            "Workout catalog is too large"
        }
        write(File(directory, "training-plan.json"), contents)
    }

    private fun planRows(): List<JSONObject> {
        val file = File(directory, "training-plan.json")
        if (!file.exists()) return emptyList()
        require(file.length() <= 4 * 1024 * 1024) { "Workout catalog is too large" }
        return validateCatalog(JSONObject(file.readText())).filter {
            !it.optBoolean("completed") && !it.optBoolean("skipped")
        }
    }

    private fun planInfos(rows: List<JSONObject>) =
        rows.map { row ->
            PlanInfo(
                row.getString("id"),
                row.optString("runTitle"),
                row.optString("scheduleDate").takeUnless { it.isBlank() || it == "null" }
                    ?: row.optString("date"),
                row.optJSONObject("plan")?.let {
                    runCatching { WorkoutPlan(it).steps.size }.getOrDefault(0)
                } ?: 0,
                row.optBoolean("available"),
                row.optString("reason", "Workout details need downloading"),
            )
        }

    fun plans() = planInfos(planRows())

    fun catalog(): PlanCatalog {
        val file = File(directory, "training-plan.json")
        if (!file.exists()) return PlanCatalog()
        require(file.length() <= 4 * 1024 * 1024) { "Workout catalog is too large" }
        val json = JSONObject(file.readText())
        val rows =
            validateCatalog(json).filter {
                !it.optBoolean("completed") && !it.optBoolean("skipped")
            }
        return PlanCatalog(planInfos(rows), json.optLong("fetchedAt", 0).takeIf { it > 0 })
    }

    private fun preview(plan: WorkoutPlan, id: String?) =
        WorkoutPreview(
            id,
            plan.title,
            plan.steps.map { PreviewStage(it.title, it.meters, it.seconds, it.slow, it.fast) },
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(plan.original.toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) },
        )

    fun previewPlan(id: String?): WorkoutPreview {
        if (id == null) return preview(selectedPlan() ?: error("No selected workout"), null)
        val row =
            planRows().firstOrNull { it.getString("id") == id }
                ?: return WorkoutPreview(
                    id,
                    "Workout unavailable",
                    emptyList(),
                    reason = "This workout is no longer downloaded. Refresh your plan.",
                )
        if (!row.optBoolean("available"))
            return WorkoutPreview(
                id,
                row.optString("runTitle"),
                emptyList(),
                reason =
                    row.optString("reason", "Workout details are unavailable").ifBlank {
                        "Workout details are unavailable"
                    },
            )
        return preview(WorkoutPlan(row.getJSONObject("plan")), id)
    }

    fun selectPreview(value: WorkoutPreview) {
        val id = value.id ?: error("This is already the selected workout")
        val row =
            planRows().firstOrNull { it.getString("id") == id }
                ?: error("Workout changed. Reopen its preview.")
        check(row.optBoolean("available")) { "Workout is unavailable. Reopen its preview." }
        val plan = WorkoutPlan(row.getJSONObject("plan"))
        check(preview(plan, id).revision == value.revision) {
            "Workout changed. Reopen its preview before selecting."
        }
        write(File(directory, "plan.json"), plan.original)
    }

    fun selectPlan(id: String?) {
        if (id == null) {
            val file = File(directory, "plan.json")
            check(!file.exists() || file.delete())
            return
        }
        val row =
            planRows().firstOrNull { it.getString("id") == id }
                ?: error("Workout is no longer available")
        check(row.optBoolean("available")) { row.optString("reason", "Workout needs downloading") }
        write(File(directory, "plan.json"), WorkoutPlan(row.getJSONObject("plan")).original)
    }

    /** Capture on the recorder owner thread. Only immutable strings cross to the I/O worker. */
    fun capture(s: RunSession, at: Long, startBattery: Double, endBattery: Double) =
        SerializedRecording(
            s.id,
            s.ended,
            s.envelope(at, startBattery, endBattery).toString(),
            s.metricsReport(at).toString(),
        )

    fun save(s: RunSession, at: Long, startBattery: Double, endBattery: Double) =
        save(capture(s, at, startBattery, endBattery))

    fun save(value: SerializedRecording) {
        check(value.ended) { "Recording is not finished" }
        write(record("metrics", value.id), value.biometrics)
        write(record("outbox", value.id), value.workout)
        File(directory, "interrupted.json").delete()
        File(directory, "interrupted-metrics.json").delete()
    }

    fun checkpoint(s: RunSession, at: Long, startBattery: Double, endBattery: Double) =
        checkpoint(capture(s, at, startBattery, endBattery))

    fun checkpoint(value: SerializedRecording) {
        write(File(directory, "interrupted.json"), value.workout)
        write(File(directory, "interrupted-metrics.json"), value.biometrics)
    }

    fun discardCheckpoint() {
        for (name in listOf("interrupted.json", "interrupted-metrics.json")) {
            val f = File(directory, name)
            check(!f.exists() || f.delete()) { "Could not discard local recording" }
        }
    }

    fun preserveInterrupted() {
        val stamp = System.currentTimeMillis()
        val archive = File(directory, "recovery")
        for (name in listOf("interrupted.json", "interrupted-metrics.json")) {
            val f = File(directory, name)
            if (f.exists()) {
                archive.mkdirs()
                check(f.renameTo(File(archive, "$stamp-$name"))) {
                    "Could not preserve interrupted recording"
                }
            }
        }
    }

    fun history(): List<SavedRun> =
        File(directory, "outbox")
            .listFiles()
            ?.filter { it.isFile && it.name.matches(Regex("[0-9a-fA-F-]{36}\\.json")) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                runCatching { run(file.nameWithoutExtension) }
                    .getOrElse {
                        SavedRun(
                            file.nameWithoutExtension,
                            "Unreadable recording",
                            0,
                            0.0,
                            0,
                            0.0,
                            readable = false,
                        )
                    }
            } ?: emptyList()

    fun run(id: String): SavedRun {
        val w = JSONObject(record("outbox", id).readText()).getJSONObject("workout")
        val s = w.getJSONObject("summary")
        val extra =
            record("metrics", id)
                .takeIf { it.exists() }
                ?.let { runCatching { bioReport(JSONObject(it.readText())) }.getOrNull() }
        return SavedRun(
            id,
            w.optString("name", "Run"),
            s.getLong("startTimestamp"),
            s.optDouble("distance", 0.0),
            s.optLong("movingTime"),
            s.optDouble("averageSpeed", 0.0),
            extra,
        )
    }

    fun delete(id: String) {
        val file = record("outbox", id)
        check(file.exists() && file.delete()) { "Could not delete recording" }
        record("metrics", id).delete()
        removeTcx(id)
        File(directory, "backups/$id.zip").delete()
        File(directory, "transfers/$id.json").delete()
    }
}

internal fun bioReport(json: JSONObject): BioReport {
    fun number(key: String) =
        if (json.isNull(key)) null else json.optDouble(key).takeIf { it.isFinite() }
    val supported = json.optJSONArray("supported")
    val boundaries = json.optJSONArray("zoneBoundariesBpm")
    val times = json.optJSONArray("zoneTimeMs")
    return BioReport(
        (0 until (supported?.length() ?: 0)).map { supported!!.getString(it) }.toSet(),
        number("heartAverage"),
        number("heartMax"),
        number("cadenceAverage"),
        number("steps")?.toLong(),
        number("calories"),
        (0 until (boundaries?.length() ?: 0)).map { boundaries!!.getInt(it) },
        (0 until (times?.length() ?: 0)).map { times!!.getLong(it) },
        json.optBoolean("sensorStopUnconfirmed"),
    )
}
