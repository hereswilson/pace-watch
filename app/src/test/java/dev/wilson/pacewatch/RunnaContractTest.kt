package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.*
import dev.wilson.pacewatch.domain.*
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RunnaContractTest {
    // Pin the observed auth identity independently of production constants.
    private fun token(
        issuer: String = "https://cognito-idp.eu-west-1.amazonaws.com/eu-west-1_JnmTqFzZt",
        client: String = "2lfq5ub9movh0sfr47g1dff0nd",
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
        assertEquals(
            "The observed Runna token identity must be accepted",
            "test-account",
            runCatching { RunnaContract.claims(token()).getString("sub") }.getOrNull(),
        )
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
