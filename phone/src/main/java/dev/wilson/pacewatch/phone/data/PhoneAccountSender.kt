package dev.wilson.pacewatch.phone.data

import android.content.Context
import com.google.android.gms.wearable.*
import dev.wilson.pacewatch.backup.AccountLinkWire
import dev.wilson.pacewatch.contracts.*
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

internal class PhoneAccountSender(context: Context) {
    private val messages = Wearable.getMessageClient(context.applicationContext)
    private val capabilities = Wearable.getCapabilityClient(context.applicationContext)

    suspend fun watches(): List<PhoneWatch> =
        try {
            withTimeout(10000) {
                capabilities
                    .getCapability(AccountLinkWire.CAPABILITY, CapabilityClient.FILTER_REACHABLE)
                    .await()
                    .nodes
                    .take(64)
                    .filter { it.id.length in 1..128 }
                    .map { PhoneWatch(it.id, it.displayName.take(80).ifBlank { "Wear OS watch" }) }
                    .sortedBy { it.name }
            }
        } catch (e: TimeoutCancellationException) {
            throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
        }

    suspend fun send(nodeId: String, session: JSONObject): String {
        try {
            val target =
                watches().singleOrNull { it.id == nodeId }
                    ?: throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
            withTimeout(55000) {
                val nonce =
                    AccountLinkWire.readHello(
                        messages.sendRequest(nodeId, AccountLinkWire.HELLO, byteArrayOf()).await()
                    )
                val id = UUID.randomUUID().toString()
                val payload = AccountLinkWire.offer(session, nonce, id, System.currentTimeMillis())
                try {
                    AccountLinkWire.confirm(
                        messages.sendRequest(nodeId, AccountLinkWire.OFFER, payload).await(),
                        id,
                    )
                } finally {
                    payload.fill(0)
                }
            }
            return "Runna linked to ${target.name}. The watch verified and saved the session."
        } catch (e: TimeoutCancellationException) {
            throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw PhoneAccountFailure(PhoneAccountProblem.LINK_UNCONFIRMED)
        }
    }
}
