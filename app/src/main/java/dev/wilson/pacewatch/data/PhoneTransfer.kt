package dev.wilson.pacewatch.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import com.google.android.gms.wearable.*
import dev.wilson.pacewatch.backup.BackupBundle
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

internal class PhoneTransfer(context: Context, private val archive: RecordingArchive) {
    private val directory = File(context.filesDir, "transfers")
    private val client = Wearable.getDataClient(context)

    companion object {
        private val lock = Mutex()
    }

    private fun file(id: String): AtomicFile {
        BackupBundle.identity(id)
        directory.mkdirs()
        return AtomicFile(File(directory, "$id.json"))
    }

    private fun save(id: String, data: JSONObject) {
        val file = file(id)
        val out = file.startWrite()
        try {
            out.write(data.toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    private suspend fun <T> timed(ms: Long, block: suspend () -> T): T =
        try {
            withTimeout(ms) { block() }
        } catch (e: TimeoutCancellationException) {
            throw java.io.IOException("Phone transfer timed out", e)
        }

    suspend fun send(id: String): String =
        lock.withLock {
            withContext(Dispatchers.IO) {
                val context = currentCoroutineContext()
                val (zip, digest) = archive.prepareBackup(id) { context.ensureActive() }
                val state = JSONObject().put("digest", digest).put("stage", "prepared")
                save(id, state)
                val request = PutDataMapRequest.create(BackupBundle.OFFER + id + "/" + digest)
                request.dataMap.putLong("requestedAt", System.currentTimeMillis())
                android.os.ParcelFileDescriptor.open(
                        zip,
                        android.os.ParcelFileDescriptor.MODE_READ_ONLY,
                    )
                    .use { fd ->
                        request.dataMap.putAsset("backup", Asset.createFromFd(fd))
                        timed(30000) {
                            client.putDataItem(request.asPutDataRequest().setUrgent()).await()
                        }
                    }
                state.put("stage", "queued")
                save(id, state)
                "Queued for phone. Open Pace Watch on your paired phone, then check receipt."
            }
        }

    suspend fun status(id: String): String =
        lock.withLock {
            withContext(Dispatchers.IO) {
                val file = file(id)
                if (!file.baseFile.exists()) return@withContext "Not sent to phone"
                val state = JSONObject(String(file.readFully()))
                val digest = state.getString("digest")
                BackupBundle.hash(digest)
                if (state.optLong("receivedAt") > 0) return@withContext "Phone received this backup"
                val buffer =
                    timed(15000) {
                        client
                            .getDataItems(
                                Uri.parse("wear://*" + BackupBundle.RECEIPT + id + "/" + digest),
                                DataClient.FILTER_LITERAL,
                            )
                            .await()
                    }
                try {
                    for (item in buffer) {
                        val received = DataMapItem.fromDataItem(item).dataMap.getLong("receivedAt")
                        if (received > 0) {
                            state.put("receivedAt", received)
                            save(id, state)
                            return@withContext "Phone received this backup"
                        }
                    }
                } finally {
                    buffer.release()
                }
                if (state.getString("stage") == "queued")
                    "Waiting for phone receipt. Both apps must be installed and paired."
                else "Send interrupted. Send again to retry; recording is safe."
            }
        }
}
