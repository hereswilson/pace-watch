package dev.wilson.pacewatch.phone.platform

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.google.android.gms.wearable.*
import dev.wilson.pacewatch.backup.BackupBundle
import dev.wilson.pacewatch.phone.data.PhoneStore
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await

class BackupListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        if (
            events.any {
                it.type == DataEvent.TYPE_CHANGED &&
                    it.dataItem.uri.path?.startsWith(BackupBundle.OFFER) == true
            }
        )
            schedule(this)
    }

    companion object {
        const val WORK = "receive-watch-backups"

        fun schedule(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(
                    WORK,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    OneTimeWorkRequestBuilder<ReceiveBackupWorker>().build(),
                )
        }
    }
}

class ReceiveBackupWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val client = Wearable.getDataClient(applicationContext)
            var invalid = false
            try {
                val items =
                    withTimeout(30000) {
                        client
                            .getDataItems(
                                Uri.parse("wear://*" + BackupBundle.OFFER),
                                DataClient.FILTER_PREFIX,
                            )
                            .await()
                    }
                try {
                    for (item in items) {
                        currentCoroutineContext().ensureActive()
                        try {
                            val parts =
                                item.uri.path.orEmpty().removePrefix(BackupBundle.OFFER).split("/")
                            require(parts.size == 2)
                            val (id, digest) = parts
                            BackupBundle.identity(id)
                            BackupBundle.hash(digest)
                            val asset =
                                requireNotNull(
                                    DataMapItem.fromDataItem(item).dataMap.getAsset("backup")
                                )
                            val result = withTimeout(120000) { client.getFdForAsset(asset).await() }
                            val job = currentCoroutineContext()
                            result.inputStream.use {
                                BackupBundle.receive(
                                    PhoneStore(applicationContext).root,
                                    id,
                                    digest,
                                    it,
                                ) {
                                    job.ensureActive()
                                }
                            }
                            val receipt =
                                PutDataMapRequest.create(BackupBundle.RECEIPT + id + "/" + digest)
                            receipt.dataMap.putLong("receivedAt", System.currentTimeMillis())
                            withTimeout(30000) {
                                client.putDataItem(receipt.asPutDataRequest().setUrgent()).await()
                            }
                            // Only the Data Layer transport copy is removed. Phone and watch
                            // originals remain.
                            withTimeout(30000) { client.deleteDataItems(item.uri).await() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: IllegalArgumentException) {
                            invalid = true
                        } catch (_: org.json.JSONException) {
                            invalid = true
                        } catch (_: java.util.zip.ZipException) {
                            invalid = true
                        }
                    }
                } finally {
                    items.release()
                }
                if (invalid)
                    Result.failure(
                        workDataOf(
                            "completedAt" to System.currentTimeMillis(),
                            "message" to
                                "A backup could not be verified. Send it again from the watch.",
                        )
                    )
                else
                    Result.success(
                        workDataOf(
                            "completedAt" to System.currentTimeMillis(),
                            "message" to
                                "Transfer check complete. Received backups are listed below.",
                        )
                    )
            } catch (_: TimeoutCancellationException) {
                Result.retry()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Result.retry()
            }
        }
}
