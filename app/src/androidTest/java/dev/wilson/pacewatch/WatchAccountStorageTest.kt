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

    private fun session(
        expires: Long = System.currentTimeMillis() / 1000 + 3600,
        subject: String = "synthetic-account",
    ): JSONObject {
        val claims =
            JSONObject()
                .put("iss", RunnaContract.ISSUER)
                .put("aud", RunnaContract.CLIENT)
                .put("token_use", "id")
                .put("sub", subject)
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
    fun legacySetupIsRemovedWithoutReplacingEncryptedAccount() = runBlocking {
        var calls = 0
        val client = http {
            calls++
            good
        }
        val store = RunnaSession(context, client)
        val legacy = File(context.filesDir, "runna-session-import.json")
        store.signOut()
        try {
            store.acceptPhoneSession(session()) { true }
            val before = file.readBytes()
            // Deliberately not valid JSON: cleanup must never parse/import this file.
            legacy.writeText("obsolete private provisioning material")
            RunnaConnectionRepository(context).status()
            assertFalse("Status removes obsolete plaintext setup", legacy.exists())
            assertArrayEquals("Cleanup preserves the current account", before, file.readBytes())
            assertEquals("Cleanup must not verify or import credentials", 1, calls)
        } finally {
            legacy.delete()
            store.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }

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
    fun replacementChangesUploadOwnerAndSignOutMakesRetainedCiphertextUnusable() = runBlocking {
        var calls = 0
        val client = http {
            calls++
            good
        }
        val store = RunnaSession(context, client)
        val keys = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "pacewatch.runna.session.v1"
        store.signOut()
        try {
            store.acceptPhoneSession(session()) { true }
            assertEquals("synthetic-account", store.uploadOwner())
            store.acceptPhoneSession(session(subject = "replacement-account")) { true }
            assertEquals("replacement-account", RunnaSession(context, client).uploadOwner())
            val retained = file.readBytes()
            assertTrue(keys.containsAlias(alias))
            store.signOut()
            assertFalse(file.exists())
            assertFalse("Sign-out destroys the encryption key", keys.containsAlias(alias))
            // Even a restored old file cannot resurrect credentials after key destruction.
            file.writeBytes(retained)
            try {
                RunnaSession(context, client).uploadOwner()
                fail("Restored signed-out credentials")
            } catch (_: RunnaAuthRequired) {}
            assertEquals("Reading identity must not contact the service", 2, calls)
            store.signOut()
            assertFalse(keys.containsAlias(alias))
            store.acceptPhoneSession(session(subject = "fresh-account")) { true }
            assertEquals("fresh-account", RunnaSession(context, client).uploadOwner())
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

    @Test
    fun rejectedRenewalPreservesAccountAndSignOutClearsLocalMaterial() = runBlocking {
        var refreshToken = session(subject = "different-account").getString("idToken")
        val client = http { request ->
            if (request.url.host.startsWith("cognito"))
                JSONObject()
                    .put("AuthenticationResult", JSONObject().put("IdToken", refreshToken))
                    .toString()
            else good
        }
        val store = RunnaSession(context, client)
        val legacy = File(context.filesDir, "runna-session-import.json")
        store.signOut()
        try {
            store.acceptPhoneSession(session()) { true }
            val before = file.readBytes()
            for (invalid in
                listOf(
                    refreshToken,
                    session(System.currentTimeMillis() / 1000 - 10).getString("idToken"),
                )) {
                refreshToken = invalid
                try {
                    store.checkConnection()
                    fail("Accepted changed identity or expired refresh")
                } catch (_: IllegalArgumentException) {}
                assertArrayEquals(
                    "Rejected refresh preserves encrypted bytes",
                    before,
                    file.readBytes(),
                )
                assertEquals("synthetic-account", store.uploadOwner())
            }
            legacy.writeText("obsolete synthetic credentials")
            store.signOut()
            assertFalse(file.exists())
            assertFalse(legacy.exists())
            assertFalse(RunnaSession(context, client).hasSession())
        } finally {
            legacy.delete()
            store.signOut()
            client.dispatcher.executorService.shutdown()
        }
    }
}
