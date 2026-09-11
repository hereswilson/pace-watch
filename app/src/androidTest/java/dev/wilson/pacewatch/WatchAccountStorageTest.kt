package dev.wilson.pacewatch

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.*
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchAccountStorageTest {
    @Before
    fun emulatorOnly() {
        Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
    }

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val file
        get() = File(context.noBackupFilesDir, "runna-session.enc")

    private fun session(expires: Long = System.currentTimeMillis() / 1000 + 3600): JSONObject {
        val claims =
            JSONObject()
                .put("iss", RunnaContract.ISSUER)
                .put("aud", RunnaContract.CLIENT)
                .put("token_use", "id")
                .put("sub", "synthetic-account")
                .put("iat", System.currentTimeMillis() / 1000 - 1000)
                .put("exp", expires)
        val token =
            "header." +
                Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(claims.toString().toByteArray()) +
                ".signature"
        return JSONObject()
            .put("issuer", RunnaContract.ISSUER)
            .put("clientId", RunnaContract.CLIENT)
            .put("idToken", token)
            .put("refreshToken", "private-synthetic-refresh")
    }

    private fun http(block: (Request) -> String) =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("test")
                    .body(block(chain.request()).toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    private val good =
        """{"data":{"userProfile":{"id":"synthetic-account"},"getActiveOrderForAppleWatch":null}}"""

    @Test
    fun verifiesBeforeSavingAndCanRenewStoredPhoneSession() = runBlocking {
        val input = session()
        var calls = 0
        val client = http { request ->
            calls++
            if (request.url.host.startsWith("cognito"))
                JSONObject()
                    .put(
                        "AuthenticationResult",
                        JSONObject().put("IdToken", input.getString("idToken")),
                    )
                    .toString()
            else {
                assertEquals(input.getString("idToken"), request.header("Authorization"))
                good
            }
        }
        val store = RunnaSession(context, client)
        store.signOut()
        try {
            store.acceptPhoneSession(input) { true }
            assertEquals(1, calls)
            assertTrue(file.exists())
            val text = String(file.readBytes(), Charsets.UTF_8)
            assertFalse(text.contains(input.getString("idToken")))
            assertFalse(text.contains("private-synthetic-refresh"))
            assertTrue(RunnaSession(context, client).checkConnection().contains("Session renewed"))
            assertEquals(3, calls)
        } finally {
            store.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun failedVerificationOrClosedWindowPreservesExistingSession() = runBlocking {
        var allowed = true
        var mode = "good"
        val client = http {
            if (mode == "closed") allowed = false
            if (mode == "bad") """{"errors":[{"message":"private-error"}]}""" else good
        }
        val store = RunnaSession(context, client)
        store.signOut()
        try {
            store.acceptPhoneSession(session()) { allowed }
            val before = file.readBytes()
            for (failure in listOf("bad", "closed")) {
                mode = failure
                allowed = true
                try {
                    store.acceptPhoneSession(session()) { allowed }
                    fail("Committed rejected link")
                } catch (_: IllegalStateException) {}
                assertArrayEquals(before, file.readBytes())
            }
        } finally {
            store.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun malformedAndExpiredSessionsCannotReachNetworkOrStorage() = runBlocking {
        var calls = 0
        val client = http {
            calls++
            good
        }
        val store = RunnaSession(context, client)
        store.signOut()
        try {
            for (input in
                listOf(
                    session().put("issuer", "wrong"),
                    session(System.currentTimeMillis() / 1000 - 100),
                )) {
                try {
                    store.acceptPhoneSession(input) { true }
                    fail("Accepted invalid session")
                } catch (_: IllegalArgumentException) {}
            }
            assertEquals(0, calls)
            assertFalse(file.exists())
        } finally {
            store.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }
}
