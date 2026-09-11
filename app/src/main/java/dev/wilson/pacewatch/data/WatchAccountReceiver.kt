package dev.wilson.pacewatch.data

import android.content.Context
import android.os.SystemClock
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.*
import dev.wilson.pacewatch.backup.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

/**
 * Listener exists only during an explicit watch receive operation; credentials are never DataItems.
 */
internal class WatchAccountReceiver(context: Context) {
    private val messages = Wearable.getMessageClient(context.applicationContext)
    private val capabilities = Wearable.getCapabilityClient(context.applicationContext)

    suspend fun receive(accept: suspend (JSONObject, () -> Boolean) -> Unit): String =
        coroutineScope {
            val window =
                AccountLinkWindow(
                    UUID.randomUUID().toString(),
                    SystemClock.elapsedRealtime() + 120000,
                    SystemClock::elapsedRealtime,
                )
            val finished = CompletableDeferred<Unit>()
            val handler = WatchAccountHandler(window, finished, accept)
            val service =
                object : MessageClient.RpcService {
                    override fun onRequest(
                        nodeId: String,
                        path: String,
                        request: ByteArray,
                    ): Task<ByteArray>? {
                        if (path != AccountLinkWire.HELLO && path != AccountLinkWire.OFFER)
                            return null
                        val answer = TaskCompletionSource<ByteArray>()
                        launch {
                                try {
                                    val reply = handler.reply(nodeId, path, request)
                                    answer.trySetResult(reply)
                                    if (path == AccountLinkWire.OFFER) finished.complete(Unit)
                                } catch (e: CancellationException) {
                                    answer.trySetResult(AccountLinkWire.failure())
                                    throw e
                                } catch (_: Exception) {
                                    answer.trySetResult(AccountLinkWire.failure())
                                } finally {
                                    request.fill(0)
                                }
                            }
                            .invokeOnCompletion { answer.trySetResult(AccountLinkWire.failure()) }
                        return answer.task
                    }
                }
            try {
                withTimeout(120000) {
                    messages
                        .addRpcService(service, AccountLinkWire.PATH)
                        .also { task ->
                            task.addOnCompleteListener {
                                if (!window.active()) messages.removeRpcService(service)
                            }
                        }
                        .await()
                    capabilities
                        .addLocalCapability(AccountLinkWire.CAPABILITY)
                        .also { task ->
                            task.addOnCompleteListener {
                                if (!window.active())
                                    capabilities.removeLocalCapability(AccountLinkWire.CAPABILITY)
                            }
                        }
                        .await()
                    finished.await()
                }
                "Connected to Runna. Open Training plan to download your runs."
            } catch (e: TimeoutCancellationException) {
                throw IllegalStateException(
                    "No confirmed link. Retry Receive from phone, then Find watch on your phone."
                )
            } finally {
                window.close()
                withContext(NonCancellable) {
                    // Removal is attempted even if cancellation raced registration.
                    try {
                        withTimeout(5000) {
                            capabilities.removeLocalCapability(AccountLinkWire.CAPABILITY).await()
                        }
                    } catch (_: Exception) {}
                    try {
                        withTimeout(5000) { messages.removeRpcService(service).await() }
                    } catch (_: Exception) {}
                }
            }
        }
}

/** Protocol and commit ordering are testable without pretending an emulator has a radio peer. */
internal class WatchAccountHandler(
    private val window: AccountLinkWindow,
    private val finished: CompletableDeferred<Unit>,
    private val accept: suspend (JSONObject, () -> Boolean) -> Unit,
) {
    suspend fun reply(nodeId: String, path: String, request: ByteArray): ByteArray {
        if (path == AccountLinkWire.HELLO) {
            val nonce = if (request.isEmpty()) window.hello(nodeId) else null
            return nonce?.let { AccountLinkWire.hello(it) } ?: AccountLinkWire.failure()
        }
        require(path == AccountLinkWire.OFFER)
        val offer = AccountLinkWire.readOffer(request, System.currentTimeMillis())
        check(window.claim(nodeId, offer.nonce))
        try {
            accept(offer.session, window::active)
            currentCoroutineContext().ensureActive()
            check(window.active())
            val receipt = AccountLinkWire.receipt(offer.requestId)
            return receipt
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val error =
                IllegalStateException(
                    "Could not verify and save the account. Retry Receive from phone."
                )
            finished.completeExceptionally(error)
            throw error
        }
    }
}
