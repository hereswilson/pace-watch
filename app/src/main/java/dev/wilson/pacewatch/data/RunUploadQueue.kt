package dev.wilson.pacewatch.data

import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Only explicitly enqueued recordings are processed. One transfer at a time bounds watch resources.
 */
internal class RunUploadQueue(
    private val files: UploadFiles,
    private val archive: RecordingArchive,
    private val dao: RunUploadDao,
    private val session: RunnaSession,
    private val transport: RunUploadTransport = RunUploadTransport(),
) {
    companion object {
        private val lock = Mutex()
    }

    fun observe(id: String) = dao.observe(id)

    suspend fun retry(id: String) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val row = dao.get(id) ?: return@withLock
                if (row.phase in setOf("queued", "uploading", "checking"))
                    check(
                        dao.update(
                            row.copy(
                                attempts = 0,
                                checks = 0,
                                problem = "",
                                updatedAt = System.currentTimeMillis(),
                            )
                        ) == 1
                    )
            }
        }

    suspend fun status(id: String) = withContext(Dispatchers.IO) { dao.get(id) }

    suspend fun pending(after: String = "", limit: Int = 64) =
        withContext(Dispatchers.IO) {
            require(limit in 1..128)
            dao.pending(after, limit)
        }

    suspend fun enqueue(id: String): RunUploadRow =
        withContext(Dispatchers.IO) {
            lock.withLock {
                dao.get(id)?.let {
                    return@withLock it
                }
                val subject = session.uploadOwner()
                val context = currentCoroutineContext()
                val snapshot = archive.prepareUpload(id, files) { context.ensureActive() }
                context.ensureActive()
                val now = System.currentTimeMillis()
                val identity = snapshot.identity
                RunUploadRow(
                        id,
                        subject,
                        identity.workoutId,
                        identity.start,
                        identity.moving,
                        identity.distance,
                        snapshot.size,
                        snapshot.sha256,
                        snapshot.md5,
                        createdAt = now,
                        updatedAt = now,
                    )
                    .also { dao.insert(it) }
            }
        }

    suspend fun cancel(id: String) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                dao.get(id)?.let {
                    if (it.phase != "confirmed")
                        check(
                            dao.update(
                                it.copy(phase = "cancelled", updatedAt = System.currentTimeMillis())
                            ) == 1
                        )
                }
                files.delete(id)
            }
        }

    /**
     * Returns true only when background retry/checking is useful. Never automatically resends an
     * uncertain POST.
     */
    suspend fun process(id: String): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                var row = dao.get(id) ?: return@withLock false
                if (row.phase !in setOf("queued", "uploading", "checking")) return@withLock false
                fun save(next: RunUploadRow) {
                    check(dao.update(next.copy(updatedAt = System.currentTimeMillis())) == 1)
                    row = next
                }
                try {
                    if (row.phase == "uploading")
                        save(row.copy(phase = "checking", problem = "UNCONFIRMED"))
                    if (session.uploadOwner() != row.subject) throw RunnaAuthRequired()
                    save(row.copy(attempts = row.attempts + 1, problem = ""))
                    val receipt =
                        session.uploadApi(
                            row.subject,
                            RunUploadContract.RECEIPT,
                            JSONObject().put("id", id),
                        )
                    val present =
                        try {
                            RunUploadContract.receipt(receipt, row.identity())
                        } catch (_: IllegalArgumentException) {
                            save(row.copy(phase = "failed", problem = "CONFLICT"))
                            return@withLock false
                        }
                    if (present) {
                        save(row.copy(phase = "confirmed", problem = ""))
                        try {
                            files.delete(id)
                        } catch (_: IOException) {
                            save(row.copy(problem = "CLEANUP"))
                        }
                        return@withLock false
                    }
                    if (row.phase == "checking") {
                        save(
                            row.copy(
                                checks = row.checks + 1,
                                problem = if (row.checks >= 11) "UNCONFIRMED" else "",
                            )
                        )
                        return@withLock row.checks < 12
                    }
                    val context = currentCoroutineContext()
                    files.verify(id, row.sha256, row.size) { context.ensureActive() }
                    if (row.workoutId.isNotBlank()) {
                        val planned =
                            session.uploadApi(
                                row.subject,
                                "query PaceUploadPlan(\$input:GetWorkoutInput!){getWorkout(input:\$input){... on Day{id}}}",
                                JSONObject()
                                    .put("input", JSONObject().put("workoutId", row.workoutId)),
                            )
                        check(
                            !planned.has("errors") &&
                                planned
                                    .optJSONObject("data")
                                    ?.optJSONObject("getWorkout")
                                    ?.optString("id") == row.workoutId
                        ) {
                            "Planned workout is unavailable"
                        }
                    }
                    val signing =
                        session.uploadApi(
                            row.subject,
                            RunUploadContract.SIGN,
                            JSONObject()
                                .put("input", JSONObject().put("key", id).put("md5Hash", row.md5)),
                        )
                    check(!signing.has("errors"))
                    val form =
                        RunUploadContract.form(
                            signing
                                .getJSONObject("data")
                                .getJSONObject("generateWorkoutSignedUploadUrl"),
                            id,
                            row.subject,
                            row.md5,
                            row.size,
                            System.currentTimeMillis() / 1000,
                        )
                    if (session.uploadOwner() != row.subject) throw RunnaAuthRequired()
                    context.ensureActive()
                    save(row.copy(phase = "uploading"))
                    val outcome = transport.post(form, id, files.file(id))
                    context.ensureActive()
                    when (outcome) {
                        UploadPost.ACCEPTED,
                        UploadPost.UNKNOWN -> {
                            save(
                                row.copy(
                                    phase = "checking",
                                    checks = 0,
                                    problem =
                                        if (outcome == UploadPost.UNKNOWN) "UNCONFIRMED" else "",
                                )
                            )
                            true
                        }
                        UploadPost.SAFE_RETRY -> {
                            save(row.copy(phase = "queued", problem = "NETWORK"))
                            row.attempts < 10
                        }
                        UploadPost.REJECTED -> {
                            save(row.copy(phase = "failed", problem = "REJECTED"))
                            false
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: RunnaAuthRequired) {
                    save(row.copy(problem = "AUTH"))
                    false
                } catch (e: HttpFailure) {
                    save(
                        row.copy(
                            problem =
                                if (e.status == 429 || e.status >= 500) "NETWORK" else "RESPONSE"
                        )
                    )
                    (e.status == 429 || e.status >= 500) && row.attempts < 10
                } catch (_: IOException) {
                    save(row.copy(problem = "NETWORK"))
                    row.attempts < 10
                } catch (_: Exception) {
                    save(row.copy(phase = "failed", problem = "DATA_OR_RESPONSE"))
                    false
                }
            }
        }
}
