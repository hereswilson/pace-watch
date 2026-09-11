package dev.wilson.pacewatch

import android.content.Context
import androidx.work.*
import dev.wilson.pacewatch.contracts.UploadStatus
import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.platform.RecordingBus
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.guava.await

internal object UploadProvider {
    @Volatile private var instance: RunUploads? = null

    fun get(context: Context): RunUploads =
        instance
            ?: synchronized(this) {
                instance ?: RunUploads(context.applicationContext).also { instance = it }
            }
}

internal class RunUploads(context: Context) {
    private val database = openRunUploadDatabase(context, "run-uploads.db")
    private val queue =
        RunUploadQueue(
            UploadFiles(context.filesDir),
            ArchiveProvider.get(context),
            database.uploads(),
            RunnaSession(context),
        )
    private val work = WorkManager.getInstance(context)

    private fun name(id: String): String {
        require(UUID.fromString(id).toString() == id)
        return "runna-upload-$id"
    }

    private suspend fun schedule(id: String) {
        val request =
            OneTimeWorkRequestBuilder<RunUploadWorker>()
                .setInputData(workDataOf("id" to id))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        work.enqueueUniqueWork(name(id), ExistingWorkPolicy.KEEP, request).result.await()
    }

    fun observe(id: String): Flow<UploadStatus> =
        queue.observe(id).map { it.toStatus() }.flowOn(Dispatchers.IO)

    suspend fun enqueue(id: String) {
        val row = queue.enqueue(id)
        if (row.phase in setOf("queued", "uploading", "checking")) schedule(id)
    }

    suspend fun check(id: String) {
        queue.retry(id)
        val row = queue.status(id)
        if (row?.phase in setOf("queued", "uploading", "checking")) schedule(id)
    }

    suspend fun delete(id: String) {
        // Legacy unreadable filenames were accepted before the upload contract required canonical
        // UUIDs.
        val workName = runCatching { name(id) }.getOrNull() ?: return
        work.cancelUniqueWork(workName).result.await()
        queue.cancel(id)
    }

    suspend fun resume() {
        var after = ""
        do {
            val ids = queue.pending(after)
            for (id in ids) {
                val row = queue.status(id) ?: continue
                if (row.attempts < 10 && row.checks < 12 && row.problem != "RESPONSE") schedule(id)
            }
            after = ids.lastOrNull() ?: break
        } while (ids.size == 64)
    }

    suspend fun process(id: String) = queue.process(id)
}

internal fun RunUploadRow?.toStatus(): UploadStatus {
    if (this == null) return UploadStatus()
    if (phase == "confirmed")
        return UploadStatus(
            "Received by Runna",
            "The matching activity is present. Check Pace Insights in Runna.",
            false,
        )
    if (phase == "cancelled")
        return UploadStatus(
            "Upload cancelled",
            "An activity already sent may still appear in Runna.",
            false,
        )
    if (phase == "failed")
        return UploadStatus(
            "Upload needs review",
            when (problem) {
                "CONFLICT" ->
                    "Runna reports different data for this recording. Automatic sending is stopped."
                "REJECTED" -> "Runna rejected the upload. Your recording is retained."
                else ->
                    "The recording or server response could not be verified. Your recording is retained."
            },
            false,
        )
    if (problem == "AUTH")
        return UploadStatus(
            "Runna sign-in needed",
            "Link the same Runna account, then check again. Your recording is retained.",
            false,
            true,
        )
    if (phase == "uploading")
        return UploadStatus(
            "Sending to Runna",
            "Your original recording stays on this watch.",
            false,
        )
    if (phase == "checking")
        return UploadStatus(
            "Awaiting Runna",
            if (problem == "UNCONFIRMED" || checks >= 12)
                "Delivery is unconfirmed. Check again; the app will not resend an uncertain upload."
            else
                "Waiting for the matching activity. Delivery and Pace Insights are not yet verified.",
            false,
            true,
        )
    return UploadStatus(
        "Queued for Runna",
        if (problem.isNotBlank()) "Upload paused. Check your connection, then retry."
        else "Uploads when connected, with enough battery, and while no run is recording.",
        false,
        true,
    )
}

class RunUploadWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("id") ?: return Result.failure()
        if (runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false).not())
            return Result.failure()
        if (RecordingBus.mutable.value.id != null) return Result.retry()
        return try {
            val retry =
                uploadWhileIdle(RecordingBus.mutable) {
                    UploadProvider.get(applicationContext).process(id)
                }
            if (retry) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 10) Result.retry() else Result.failure()
        }
    }
}

/** Cancel upload I/O as soon as recording starts; WorkManager can retry after the run. */
internal suspend fun uploadWhileIdle(
    state: StateFlow<dev.wilson.pacewatch.contracts.RecordingSnapshot>,
    process: suspend () -> Boolean,
): Boolean = coroutineScope {
    if (state.value.id != null) return@coroutineScope true
    val upload = async { process() }
    val guard = launch {
        state.first { it.id != null }
        upload.cancel()
    }
    try {
        upload.await()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        true
    } finally {
        guard.cancel()
    }
}
