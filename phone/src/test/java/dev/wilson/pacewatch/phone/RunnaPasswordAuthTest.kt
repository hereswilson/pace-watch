package dev.wilson.pacewatch.phone

import dev.wilson.pacewatch.phone.data.*
import java.io.IOException
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RunnaPasswordAuthTest {
    // Pin the observed auth identity independently of production constants.
    private fun token(
        issuer: String = "https://cognito-idp.eu-west-1.amazonaws.com/eu-west-1_JnmTqFzZt",
        expires: Long = 2000,
        use: String = "id",
        client: String = "2lfq5ub9movh0sfr47g1dff0nd",
    ): String {
        val claims =
            JSONObject()
                .put("iss", issuer)
                .put("aud", client)
                .put("token_use", use)
                .put("sub", "synthetic-account")
                .put("iat", 900)
                .put("exp", expires)
        return "header." +
            Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(claims.toString().toByteArray()) +
            ".signature"
    }

    private fun success(id: String = token()) =
        JSONObject()
            .put(
                "AuthenticationResult",
                JSONObject().put("IdToken", id).put("RefreshToken", "synthetic-refresh"),
            )
            .toString()

    private fun client(
        body: String,
        status: Int = 200,
        inspect: (Request) -> Unit = {},
    ): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                inspect(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(status)
                    .message("test")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

    private fun failure(body: String, status: Int = 200): SignInFailure = runBlocking {
        try {
            RunnaPasswordAuth(client(body, status), { 1000 })
                .signIn("me@example.com", "password".toCharArray())
            fail("Accepted failed login")
            error("unreachable")
        } catch (e: SignInFailure) {
            e
        }
    }

    @Test
    fun sendsObservedFlowAndReturnsOnlyValidatedSession() = runBlocking {
        assertEquals(
            "The observed Runna token identity must be accepted",
            "synthetic-account",
            runCatching {
                RunnaPasswordAuth.session(token(), "synthetic-refresh", 1000).subject
            }
                .getOrNull(),
        )
        var calls = 0
        val auth =
            RunnaPasswordAuth(
                client(success()) { request ->
                    calls++
                    assertEquals(
                        "https://cognito-idp.eu-west-1.amazonaws.com/",
                        request.url.toString(),
                    )
                    assertEquals(
                        "AWSCognitoIdentityProviderService.InitiateAuth",
                        request.header("X-Amz-Target"),
                    )
                    assertNull(request.header("Authorization"))
                    val buffer = okio.Buffer()
                    request.body!!.writeTo(buffer)
                    val body = JSONObject(buffer.readUtf8())
                    assertEquals("USER_PASSWORD_AUTH", body.getString("AuthFlow"))
                    assertEquals("2lfq5ub9movh0sfr47g1dff0nd", body.getString("ClientId"))
                    assertEquals(
                        "me@example.com",
                        body.getJSONObject("AuthParameters").getString("USERNAME"),
                    )
                    assertEquals(
                        "  Exact Password  ",
                        body.getJSONObject("AuthParameters").getString("PASSWORD"),
                    )
                },
                { 1000 },
            )
        val result = auth.signIn("  ME@Example.com  ", "  Exact Password  ".toCharArray())
        assertEquals(1, calls)
        assertEquals("synthetic-account", result.subject)
        assertEquals("synthetic-refresh", result.refreshToken)
        assertFalse(result.toString().contains("synthetic"))
        assertFalse(result.toString().contains("header."))
    }

    @Test
    fun challengeNeverBecomesAuthenticatedEvenIfTokensPresent() {
        val body =
            JSONObject(success())
                .put("ChallengeName", "SMS_MFA")
                .put("Session", "private-challenge")
                .toString()
        assertEquals(SignInProblem.ADDITIONAL_STEP, failure(body).problem)
    }

    @Test
    fun errorsAreClassifiedWithoutLeakingResponseDetails() {
        for ((type, expected) in
            listOf(
                "NotAuthorizedException" to SignInProblem.CREDENTIALS,
                "UserNotFoundException" to SignInProblem.CREDENTIALS,
                "TooManyRequestsException" to SignInProblem.TRY_LATER,
                "PasswordResetRequiredException" to SignInProblem.ADDITIONAL_STEP,
                "UserNotConfirmedException" to SignInProblem.ADDITIONAL_STEP,
            )) {
            val error =
                failure(
                    JSONObject()
                        .put("__type", "aws.cognito#$type")
                        .put("message", "private-password")
                        .toString(),
                    400,
                )
            assertEquals(expected, error.problem)
            assertFalse(error.toString().contains("private-password"))
            assertNull(error.cause)
        }
    }

    @Test
    fun rejectsMalformedWrongOrExpiredTokensAndMissingRefresh() {
        for (body in
            listOf(
                "{}",
                "not json",
                success("bad"),
                success(token(issuer = "https://wrong")),
                success(token(client = "wrong")),
                success(token(use = "access")),
                success(token(expires = 1200)),
                JSONObject(success())
                    .apply { getJSONObject("AuthenticationResult").remove("RefreshToken") }
                    .toString(),
            )) {
            assertEquals(SignInProblem.INVALID_RESPONSE, failure(body).problem)
        }
    }

    @Test
    fun rejectsOversizeResponsesAndRedirects() {
        assertEquals(SignInProblem.INVALID_RESPONSE, failure("x".repeat(131073)).problem)
        assertEquals(SignInProblem.SERVICE, failure("sensitive redirect", 302).problem)
    }

    @Test
    fun rejectsEmptyCredentialsWithoutNetwork() = runBlocking {
        var calls = 0
        val auth = RunnaPasswordAuth(client(success()) { calls++ }, { 1000 })
        for ((email, password) in listOf(" " to "p", "a@b.com" to "")) {
            try {
                auth.signIn(email, password.toCharArray())
                fail("Accepted empty credentials")
            } catch (e: SignInFailure) {
                assertEquals(SignInProblem.INPUT, e.problem)
            }
        }
        assertEquals(0, calls)
    }

    @Test
    fun cancellationClosesTheInFlightCall() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val running = AtomicReference<Call>()
        val http =
            OkHttpClient.Builder()
                .addInterceptor {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    throw IOException("private-network-details")
                }
                .build()
        val factory = Call.Factory { request -> http.newCall(request).also { running.set(it) } }
        val task =
            async(start = CoroutineStart.UNDISPATCHED) {
                RunnaPasswordAuth(factory, { 1000 })
                    .signIn("me@example.com", "password".toCharArray())
            }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
            task.cancelAndJoin()
            assertTrue(task.isCancelled)
            assertTrue(running.get().isCanceled())
        } finally {
            release.countDown()
            http.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun networkFailuresDoNotExposeTheirCause() = runBlocking {
        val http =
            OkHttpClient.Builder()
                .addInterceptor { throw IOException("private-request-details") }
                .build()
        try {
            RunnaPasswordAuth(http, { 1000 }).signIn("me@example.com", "password".toCharArray())
            fail("Accepted network failure")
        } catch (e: SignInFailure) {
            assertEquals(SignInProblem.NETWORK, e.problem)
            assertNull(e.cause)
            assertFalse(e.toString().contains("private-request-details"))
        } finally {
            http.dispatcher.executorService.shutdown()
        }
    }

    @Test
    fun unknownLengthResponseIsBoundedAndClosed() = runBlocking {
        var closed = false
        val source =
            object : okio.ForwardingSource(okio.Buffer().writeUtf8("x".repeat(131073))) {
                    override fun close() {
                        closed = true
                        super.close()
                    }
                }
                .buffer()
        val response =
            object : ResponseBody() {
                override fun contentType() = "application/json".toMediaType()

                override fun contentLength() = -1L

                override fun source() = source
            }
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("test")
                        .body(response)
                        .build()
                }
                .build()
        try {
            RunnaPasswordAuth(http, { 1000 }).signIn("me@example.com", "password".toCharArray())
            fail("Accepted oversized streaming response")
        } catch (e: SignInFailure) {
            assertEquals(SignInProblem.INVALID_RESPONSE, e.problem)
        } finally {
            http.dispatcher.executorService.shutdown()
        }
        assertTrue(closed)
    }
}
