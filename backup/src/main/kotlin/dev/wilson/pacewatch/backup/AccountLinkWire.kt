package dev.wilson.pacewatch.backup

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import org.json.JSONObject

/** Shared transport codec; never used by presentation or recording calculations. */
object AccountLinkWire {
    const val CAPABILITY = "pace_watch_account_link_v1"
    const val PATH = "/pace-account/v1/"
    const val HELLO = PATH + "hello"
    const val OFFER = PATH + "offer"

    private fun uuid(value: String): String {
        require(UUID.fromString(value).toString() == value)
        return value
    }

    private fun read(bytes: ByteArray): JSONObject {
        require(bytes.size in 1..96000)
        val text =
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        return JSONObject(text).also { require(it.get("version") == 1) }
    }

    private fun bytes(data: JSONObject) =
        data.toString().toByteArray(Charsets.UTF_8).also { require(it.size <= 96000) }

    private fun session(data: JSONObject): JSONObject {
        require(data.keySet() == setOf("issuer", "clientId", "idToken", "refreshToken"))
        for (key in data.keySet()) require(
            data.get(key) is String && data.getString(key).length in 1..32768
        )
        return data
    }

    fun hello(nonce: String) = bytes(JSONObject().put("version", 1).put("nonce", uuid(nonce)))

    fun readHello(bytes: ByteArray) = uuid(read(bytes).getString("nonce"))

    fun offer(session: JSONObject, nonce: String, requestId: String, issuedAt: Long) =
        bytes(
            JSONObject()
                .put("version", 1)
                .put("nonce", uuid(nonce))
                .put("requestId", uuid(requestId))
                .put("issuedAt", issuedAt)
                .put("session", session(session))
        )

    class Offer(val nonce: String, val requestId: String, val session: JSONObject) {
        override fun toString() = "AccountLinkOffer(redacted)"
    }

    fun readOffer(bytes: ByteArray, now: Long): Offer {
        val value = read(bytes)
        val stamp = value.get("issuedAt")
        require(stamp is Int || stamp is Long)
        val issued = (stamp as Number).toLong()
        require(issued >= 0 && now >= 0 && issued >= now - 120000 && issued <= now + 120000)
        return Offer(
            uuid(value.getString("nonce")),
            uuid(value.getString("requestId")),
            session(value.getJSONObject("session")),
        )
    }

    fun receipt(requestId: String) =
        bytes(
            JSONObject().put("version", 1).put("status", "stored").put("requestId", uuid(requestId))
        )

    fun failure() = bytes(JSONObject().put("version", 1).put("status", "rejected"))

    fun confirm(bytes: ByteArray, requestId: String) {
        val data = read(bytes)
        require(
            data.optString("status") == "stored" && data.optString("requestId") == uuid(requestId)
        )
    }
}

/** One foreground receive attempt, using monotonic time and a fresh challenge. */
class AccountLinkWindow(
    private val nonce: String,
    private val deadline: Long,
    private val now: () -> Long,
) {
    private var closed = false
    private var claimed = false
    private var node: String? = null

    @Synchronized fun active() = !closed && now() < deadline

    @Synchronized
    fun hello(source: String): String? {
        if (
            !active() ||
                claimed ||
                source.isBlank() ||
                source.length > 128 ||
                (node != null && node != source)
        )
            return null
        node = source
        return nonce
    }

    @Synchronized
    fun claim(source: String, challenge: String): Boolean {
        if (!active() || claimed || source != node || challenge != nonce) return false
        claimed = true
        return true
    }

    @Synchronized
    fun close() {
        closed = true
    }
}
