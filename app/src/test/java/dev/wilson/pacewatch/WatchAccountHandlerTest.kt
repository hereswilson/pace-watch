package dev.wilson.pacewatch

import dev.wilson.pacewatch.backup.*
import dev.wilson.pacewatch.data.WatchAccountHandler
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WatchAccountHandlerTest {
    private val nonce = "10000000-0000-0000-0000-000000000001"
    private val id = "20000000-0000-0000-0000-000000000002"

    private fun packet() =
        AccountLinkWire.offer(
            JSONObject()
                .put("issuer", "issuer")
                .put("clientId", "client")
                .put("idToken", "private-id")
                .put("refreshToken", "private-refresh"),
            nonce,
            id,
            System.currentTimeMillis(),
        )

    @Test
    fun receiptWaitsForTheVerifiedDurableCommit() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var committed = false
        val handler =
            WatchAccountHandler(AccountLinkWindow(nonce, 100) { 0 }, CompletableDeferred()) {
                _,
                allowed ->
                gate.await()
                check(allowed())
                committed = true
            }
        AccountLinkWire.readHello(handler.reply("phone", AccountLinkWire.HELLO, byteArrayOf()))
        val result =
            async(start = CoroutineStart.UNDISPATCHED) {
                handler.reply("phone", AccountLinkWire.OFFER, packet())
            }
        assertFalse(result.isCompleted)
        assertFalse(committed)
        gate.complete(Unit)
        AccountLinkWire.confirm(result.await(), id)
        assertTrue(committed)
    }

    @Test
    fun wrongNodeAndReplayedOfferNeverReachStorage() = runBlocking {
        var commits = 0
        val handler =
            WatchAccountHandler(AccountLinkWindow(nonce, 100) { 0 }, CompletableDeferred()) { _, _
                ->
                commits++
            }
        handler.reply("phone", AccountLinkWire.HELLO, byteArrayOf())
        try {
            handler.reply("other", AccountLinkWire.OFFER, packet())
            fail("Accepted other node")
        } catch (_: IllegalStateException) {}
        handler.reply("phone", AccountLinkWire.OFFER, packet())
        try {
            handler.reply("phone", AccountLinkWire.OFFER, packet())
            fail("Accepted replay")
        } catch (_: IllegalStateException) {}
        assertEquals(1, commits)
    }

    @Test
    fun closingWindowDuringVerificationPreventsCommit() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var committed = false
        val window = AccountLinkWindow(nonce, 100) { 0 }
        val handler =
            WatchAccountHandler(window, CompletableDeferred()) { _, allowed ->
                gate.await()
                check(allowed())
                committed = true
            }
        handler.reply("phone", AccountLinkWire.HELLO, byteArrayOf())
        val result =
            async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { handler.reply("phone", AccountLinkWire.OFFER, packet()) }
            }
        window.close()
        gate.complete(Unit)
        assertTrue(result.await().isFailure)
        assertFalse(committed)
    }
}
