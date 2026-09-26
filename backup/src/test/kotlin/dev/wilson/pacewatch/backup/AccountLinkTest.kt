package dev.wilson.pacewatch.backup

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountLinkTest {
    private val nonce = "10000000-0000-0000-0000-000000000001"
    private val request = "20000000-0000-0000-0000-000000000002"

    private fun session() =
        JSONObject()
            .put("issuer", "issuer")
            .put("clientId", "client")
            .put("idToken", "private-id")
            .put("refreshToken", "private-refresh")

    @Test
    fun versionOnePacketsMatchIndependentWireFixtures() {
        // These synthetic packets are the public wire contract, not codec-generated expectations.
        val offer =
            """{"version":1,"nonce":"10000000-0000-0000-0000-000000000001","requestId":"20000000-0000-0000-0000-000000000002","issuedAt":1000,"session":{"issuer":"issuer","clientId":"client","idToken":"private-id","refreshToken":"private-refresh"}}"""
        val hello = """{"version":1,"nonce":"10000000-0000-0000-0000-000000000001"}"""
        val receipt =
            """{"version":1,"status":"stored","requestId":"20000000-0000-0000-0000-000000000002"}"""
        val encoded = AccountLinkWire.offer(session(), nonce, request, 1000)
        assertTrue(
            "Encoding must retain the version-1 schema",
            JSONObject(offer).similar(JSONObject(encoded.toString(Charsets.UTF_8))),
        )
        val packet = AccountLinkWire.readOffer(offer.toByteArray(Charsets.UTF_8), 1001)
        assertEquals(nonce, packet.nonce)
        assertEquals(request, packet.requestId)
        assertTrue(JSONObject(offer).getJSONObject("session").similar(packet.session))
        assertFalse(packet.toString().contains("private"))
        assertEquals(nonce, AccountLinkWire.readHello(hello.toByteArray(Charsets.UTF_8)))
        assertTrue(
            JSONObject(hello)
                .similar(JSONObject(AccountLinkWire.hello(nonce).toString(Charsets.UTF_8)))
        )
        assertTrue(
            JSONObject(receipt)
                .similar(JSONObject(AccountLinkWire.receipt(request).toString(Charsets.UTF_8)))
        )
        AccountLinkWire.confirm(receipt.toByteArray(Charsets.UTF_8), request)
        assertThrows(IllegalArgumentException::class.java) {
            AccountLinkWire.confirm(receipt.toByteArray(Charsets.UTF_8), nonce)
        }
    }

    @Test
    fun staleFutureOversizedAndUnsupportedMessagesAreRejected() {
        val good = AccountLinkWire.offer(session(), nonce, request, 1000)
        val bad =
            listOf(
                ByteArray(96001),
                good.copyOf().also { it[0] = 0 },
                JSONObject(String(good)).put("version", 2).toString().toByteArray(),
                JSONObject(String(good)).put("issuedAt", "1000").toString().toByteArray(),
                AccountLinkWire.offer(session(), nonce, request, 200000),
                JSONObject(String(good)).put("nonce", "not-a-uuid").toString().toByteArray(),
            )
        for (bytes in bad) {
            try {
                AccountLinkWire.readOffer(bytes, 1000)
                fail("Accepted invalid packet")
            } catch (_: Exception) {}
        }
        for (now in listOf(121001L, -119001L)) {
            try {
                AccountLinkWire.readOffer(good, now)
                fail("Accepted expired packet")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test
    fun exactSessionTypesAreRequired() {
        for (value in listOf(JSONObject.NULL, 123, true)) {
            val data = session().put("idToken", value)
            try {
                AccountLinkWire.offer(data, nonce, request, 1000)
                fail("Accepted non-string credential")
            } catch (_: IllegalArgumentException) {}
        }
    }

    @Test
    fun windowBindsOneNodeAndAllowsOneClaimOnly() {
        val gate = AccountLinkWindow(nonce, 100) { 0 }
        assertFalse(gate.claim("phone", nonce))
        assertEquals(nonce, gate.hello("phone"))
        assertNull(gate.hello("other"))
        assertFalse(gate.claim("phone", request))
        assertFalse(gate.claim("other", nonce))
        assertTrue(gate.claim("phone", nonce))
        assertFalse(gate.claim("phone", nonce))
        assertNull(gate.hello("phone"))
        assertTrue(gate.active())
        gate.close()
        assertFalse(gate.active())
    }

    @Test
    fun expiredOrClosedWindowsRejectDelayedRequests() {
        var now = 0L
        val gate = AccountLinkWindow(nonce, 100) { now }
        assertEquals(nonce, gate.hello("phone"))
        now = 100
        assertFalse(gate.active())
        assertFalse(gate.claim("phone", nonce))
        val second = AccountLinkWindow(request, 200) { now }
        second.close()
        assertNull(second.hello("phone"))
        assertFalse(second.claim("phone", request))
    }
}
