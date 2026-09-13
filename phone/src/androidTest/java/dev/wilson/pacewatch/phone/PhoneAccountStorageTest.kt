package dev.wilson.pacewatch.phone

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.contracts.*
import dev.wilson.pacewatch.phone.data.*
import java.io.File
import java.util.Base64
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneAccountStorageTest {
    @org.junit.Before
    fun emulatorOnly() {
        org.junit.Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gphone"))
    }

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val file
        get() = File(context.noBackupFilesDir, "runna-account.enc")

    private fun token(subject: String = "synthetic-account"): String {
        val now = System.currentTimeMillis() / 1000
        val value =
            JSONObject()
                .put("iss", RunnaPasswordAuth.ISSUER)
                .put("aud", RunnaPasswordAuth.CLIENT)
                .put("token_use", "id")
                .put("sub", subject)
                .put("iat", now)
                .put("exp", now + 3600)
        return "header." +
            Base64.getUrlEncoder().withoutPadding().encodeToString(value.toString().toByteArray()) +
            ".signature"
    }

    private fun http(block: (Request) -> Pair<Int, String>) =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val (code, body) = block(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("test")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    private val verified = """{"data":{"userProfile":{"id":"synthetic-account"}}}"""

    private fun login(id: String = token()) =
        JSONObject()
            .put(
                "AuthenticationResult",
                JSONObject().put("IdToken", id).put("RefreshToken", "private-synthetic-refresh"),
            )
            .toString()

    @Test
    fun verifiesBeforeEncryptingRestoresAfterRecreationAndDeletesOnSignOut() = runBlocking {
        var calls = 0
        val id = token()
        val client = http { request ->
            calls++
            if (request.url.host.startsWith("cognito")) 200 to login(id)
            else {
                assertEquals(id, request.header("Authorization"))
                200 to verified
            }
        }
        val repository = PhoneAccountStore(context, RunnaPasswordAuth(client))
        repository.signOut()
        try {
            val result =
                repository.signIn("synthetic@example.com", "synthetic-password".toCharArray())
            assertTrue(result.connected)
            assertEquals(2, calls)
            assertTrue(file.exists())
            val bytes = file.readBytes()
            val text = String(bytes, Charsets.UTF_8)
            for (secret in
                listOf(
                    id,
                    "private-synthetic-refresh",
                    "synthetic-password",
                    "synthetic@example.com",
                )) assertFalse(text.contains(secret))
            assertEquals(result, PhoneAccountStore(context).current())
            repository.signOut()
            assertFalse(file.exists())
            assertFalse(repository.current().connected)
        } finally {
            repository.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun failedVerificationNeverReplacesThePreviousSavedSession() = runBlocking {
        var reject = false
        val client = http { request ->
            if (request.url.host.startsWith("cognito")) 200 to login()
            else if (reject) 200 to """{"errors":[{"message":"private-error"}]}"""
            else 200 to verified
        }
        val repository = PhoneAccountStore(context, RunnaPasswordAuth(client))
        repository.signOut()
        try {
            reject = true
            try {
                repository.signIn("a@b.com", "p".toCharArray())
                fail("Saved unverified login")
            } catch (e: PhoneAccountFailure) {
                assertEquals(PhoneAccountProblem.INVALID_RESPONSE, e.problem)
            }
            assertFalse(file.exists())
            reject = false
            repository.signIn("a@b.com", "p".toCharArray())
            val before = file.readBytes()
            reject = true
            try {
                repository.signIn("a@b.com", "p".toCharArray())
                fail("Replaced valid account")
            } catch (_: PhoneAccountFailure) {}
            assertArrayEquals(before, file.readBytes())
            assertTrue(repository.current().connected)
        } finally {
            repository.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun refreshPreservesMissingRefreshTokenRejectsIdentitySwitchAndKeepsRevokedSessionRemovable() =
        runBlocking {
            var mode = "login"
            var renewals = 0
            val client = http { request ->
                if (!request.url.host.startsWith("cognito")) 200 to verified
                else {
                    val buffer = okio.Buffer()
                    request.body!!.writeTo(buffer)
                    val body = JSONObject(buffer.readUtf8())
                    if (body.getString("AuthFlow") == "REFRESH_TOKEN_AUTH") {
                        renewals++
                        assertEquals(
                            "private-synthetic-refresh",
                            body.getJSONObject("AuthParameters").getString("REFRESH_TOKEN"),
                        )
                        if (mode == "revoked")
                            400 to
                                """{"__type":"NotAuthorizedException","message":"private-session"}"""
                        else
                            200 to
                                JSONObject()
                                    .put(
                                        "AuthenticationResult",
                                        JSONObject()
                                            .put(
                                                "IdToken",
                                                token(
                                                    if (mode == "switch") "other-account"
                                                    else "synthetic-account"
                                                ),
                                            ),
                                    )
                                    .toString()
                    } else 200 to login()
                }
            }
            val repository = PhoneAccountStore(context, RunnaPasswordAuth(client))
            repository.signOut()
            try {
                repository.signIn("a@b.com", "p".toCharArray())
                repository.check()
                repository.check()
                assertEquals(2, renewals)
                val before = file.readBytes()
                mode = "switch"
                try {
                    repository.check()
                    fail("Accepted a different account")
                } catch (e: PhoneAccountFailure) {
                    assertEquals(PhoneAccountProblem.INVALID_RESPONSE, e.problem)
                }
                assertArrayEquals(before, file.readBytes())
                mode = "revoked"
                try {
                    repository.check()
                    fail("Accepted revoked refresh token")
                } catch (e: PhoneAccountFailure) {
                    assertEquals(PhoneAccountProblem.CREDENTIALS, e.problem)
                    assertNull(e.cause)
                }
                assertArrayEquals(before, file.readBytes())
                repository.signOut()
                assertFalse(file.exists())
            } finally {
                repository.signOut()
                client.dispatcher.executorService.shutdown()
            }
        }

    @Test
    fun replacementSurvivesRecreationAndSignOutDestroysItsKey() = runBlocking {
        var id = token()
        var calls = 0
        val client = http { request ->
            calls++
            if (request.url.host.startsWith("cognito")) 200 to login(id)
            else {
                assertEquals(id, request.header("Authorization"))
                200 to verified
            }
        }
        val repository = PhoneAccountStore(context, RunnaPasswordAuth(client))
        val keys = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "pacewatch.phone.runna.v1"
        repository.signOut()
        try {
            repository.signIn("a@b.com", "p".toCharArray())
            id = token("replacement-account")
            repository.signIn("c@d.com", "p".toCharArray())
            // Renewal rejects identity changes: this succeeds only if replacement persisted.
            assertTrue(PhoneAccountStore(context, RunnaPasswordAuth(client)).check().connected)
            val retained = file.readBytes()
            assertTrue(keys.containsAlias(alias))
            repository.signOut()
            assertFalse(file.exists())
            assertFalse(keys.containsAlias(alias))
            file.writeBytes(retained)
            try {
                PhoneAccountStore(context).current()
                fail("Restored signed-out credentials")
            } catch (e: PhoneAccountFailure) {
                assertEquals(PhoneAccountProblem.STORAGE, e.problem)
            }
            assertEquals(6, calls)
            assertFalse("Read must not recreate the destroyed key", keys.containsAlias(alias))
            repository.signOut()
            assertTrue(repository.signIn("c@d.com", "p".toCharArray()).connected)
        } finally {
            repository.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun tamperedCiphertextFailsClosedAndCanBeRemoved() = runBlocking {
        val client = http { request ->
            200 to if (request.url.host.startsWith("cognito")) login() else verified
        }
        val repository = PhoneAccountStore(context, RunnaPasswordAuth(client))
        repository.signOut()
        try {
            repository.signIn("a@b.com", "p".toCharArray())
            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
            file.writeBytes(bytes)
            try {
                repository.current()
                fail("Opened modified ciphertext")
            } catch (e: PhoneAccountFailure) {
                assertEquals(PhoneAccountProblem.STORAGE, e.problem)
                assertNull(e.cause)
            }
            repository.signOut()
            assertFalse(file.exists())
        } finally {
            repository.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }
}
