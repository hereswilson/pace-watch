package dev.wilson.pacewatch

import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import java.io.File
import java.security.KeyStore
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Opt-in fixture around release UI account checks; never contacts the service or replaces an
 * account.
 */
@UpgradeProbe
class AccountReleaseProbe {
    @Test
    fun prepareOrVerifyReleaseSignOut() = runBlocking {
        check(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val phase = InstrumentationRegistry.getArguments().getString("accountPhase")
        check(phase in setOf("prepare", "verify", "preserved", "cleanup"))
        val encrypted = File(context.noBackupFilesDir, "runna-session.enc")
        val retained = File(context.noBackupFilesDir, "account-release-retained.enc")
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "pacewatch.runna.session.v1"
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    check(phase == "prepare") { "Verification must not call network" }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("synthetic")
                        .body(
                            """{"data":{"userProfile":{"id":"release-synthetic"}}}"""
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        val store = RunnaSession(context, client)
        try {
            if (phase == "prepare") {
                check(!store.hasSession() && !retained.exists()) {
                    "Refusing to replace existing credentials or fixture"
                }
                val now = System.currentTimeMillis() / 1000
                val claims =
                    JSONObject()
                        .put("iss", RunnaContract.ISSUER)
                        .put("aud", RunnaContract.CLIENT)
                        .put("token_use", "id")
                        .put("sub", "release-synthetic")
                        .put("iat", now)
                        .put("exp", now + 86400)
                val token =
                    "header." +
                        Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(claims.toString().toByteArray()) +
                        ".signature"
                store.acceptPhoneSession(
                    JSONObject()
                        .put("issuer", RunnaContract.ISSUER)
                        .put("clientId", RunnaContract.CLIENT)
                        .put("idToken", token)
                        .put("refreshToken", "synthetic-release-refresh")
                ) {
                    true
                }
                assertEquals("release-synthetic", store.uploadOwner())
                assertTrue(keys.containsAlias(alias))
                retained.writeBytes(encrypted.readBytes())
            } else if (phase == "preserved" || phase == "cleanup") {
                check(retained.isFile) { "Missing prepared fixture" }
                assertEquals("release-synthetic", store.uploadOwner())
                if (phase == "preserved") {
                    assertArrayEquals(
                        "Failed check preserves encrypted session",
                        retained.readBytes(),
                        encrypted.readBytes(),
                    )
                    assertTrue("Failed check preserves Keystore key", keys.containsAlias(alias))
                } else {
                    store.signOut()
                    check(retained.delete())
                }
            } else {
                check(retained.isFile) { "Missing prepared fixture" }
                assertFalse("Release UI must remove stored credentials", encrypted.exists())
                assertFalse("Release UI must destroy Keystore key", keys.containsAlias(alias))
                try {
                    encrypted.writeBytes(retained.readBytes())
                    try {
                        store.uploadOwner()
                        fail("Old ciphertext resurrected signed-out account")
                    } catch (_: RunnaAuthRequired) {}
                } finally {
                    store.signOut()
                    check(retained.delete())
                }
            }
        } finally {
            client.dispatcher.executorService.shutdown()
        }
    }
}
