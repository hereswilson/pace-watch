package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RunnaContractTest {
    private fun token(
        issuer: String = RunnaContract.ISSUER,
        client: String = RunnaContract.CLIENT,
        use: String = "id",
    ): String {
        val claims =
            JSONObject()
                .put("iss", issuer)
                .put("aud", client)
                .put("token_use", use)
                .put("sub", "test-account")
                .put("iat", 1000)
                .put("exp", 2000)
        return "header." +
            Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(claims.toString().toByteArray()) +
            ".signature"
    }

    @Test
    fun renewsBeforeExpiryAndRejectsWrongIssuerClientOrTokenType() {
        assertFalse(RunnaContract.needsRefresh(token(), 1699))
        assertTrue(RunnaContract.needsRefresh(token(), 1700))
        for (bad in
            listOf(
                token(issuer = "https://example.com"),
                token(client = "other"),
                token(use = "access"),
                "bad",
            )) {
            try {
                RunnaContract.claims(bad)
                fail("Unexpected token accepted")
            } catch (_: IllegalArgumentException) {}
        }
    }
}
