package dev.wilson.pacewatch.phone.data

import java.io.IOException
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal enum class SignInProblem {
    INPUT,
    CREDENTIALS,
    ADDITIONAL_STEP,
    TRY_LATER,
    NETWORK,
    SERVICE,
    INVALID_RESPONSE,
}

// Provider messages and exception causes can contain credentials; only retain this fixed code.
internal class SignInFailure(val problem: SignInProblem) :
    Exception("Runna sign-in: ${problem.name}")

internal class PhoneRunnaSession(
    val idToken: String,
    val refreshToken: String,
    val subject: String,
) {
    override fun toString() = "PhoneRunnaSession(redacted)"
}

/** Observed Runna email flow. No password persistence, automatic retries or challenge bypass. */
internal class RunnaPasswordAuth(
    private val calls: Call.Factory = http,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    companion object {
        const val ISSUER = "https://cognito-idp.eu-west-1.amazonaws.com/eu-west-1_JnmTqFzZt"
        const val CLIENT = "2lfq5ub9movh0sfr47g1dff0nd"

        // Reused when opening encrypted storage; expiry is allowed there so renewal remains
        // possible.
        fun session(id: String, refresh: String, now: Long? = null): PhoneRunnaSession {
            require(id.length in 1..32767 && refresh.length in 1..32768)
            val parts = id.split('.')
            require(parts.size == 3 && parts.all { it.isNotEmpty() })
            val claims = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8))
            require(
                claims.get("iss") == ISSUER &&
                    claims.get("aud") == CLIENT &&
                    claims.get("token_use") == "id"
            )
            val subject = claims.get("sub") as String
            require(
                subject.isNotBlank() &&
                    subject.length <= 256 &&
                    claims.getLong("exp") > claims.getLong("iat")
            )
            if (now != null)
                require(claims.getLong("iat") <= now + 300 && claims.getLong("exp") > now + 300)
            return PhoneRunnaSession(id, refresh, subject)
        }

        private const val MAX_RESPONSE = 131072L
        private val http =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
    }

    suspend fun signIn(email: String, password: CharArray): PhoneRunnaSession {
        currentCoroutineContext().ensureActive()
        val username = email.trim().lowercase(Locale.ROOT)
        if (
            username.isEmpty() ||
                username.length > 320 ||
                password.isEmpty() ||
                password.size > 4096
        )
            throw SignInFailure(SignInProblem.INPUT)
        // JSON/HTTP libraries require an immutable representation. The caller owns and clears
        // its input array; no claim is made that JVM strings can be erased from memory.
        val payload =
            JSONObject()
                .put("AuthFlow", "USER_PASSWORD_AUTH")
                .put("ClientId", CLIENT)
                .put(
                    "AuthParameters",
                    JSONObject().put("USERNAME", username).put("PASSWORD", String(password)),
                )
        val request =
            Request.Builder()
                .url("https://cognito-idp.eu-west-1.amazonaws.com/")
                .header("X-Amz-Target", "AWSCognitoIdentityProviderService.InitiateAuth")
                .post(payload.toString().toRequestBody("application/x-amz-json-1.1".toMediaType()))
                .build()
        return tokens(execute(request))
    }

    suspend fun renew(session: PhoneRunnaSession): PhoneRunnaSession {
        val payload =
            JSONObject()
                .put("AuthFlow", "REFRESH_TOKEN_AUTH")
                .put("ClientId", CLIENT)
                .put("AuthParameters", JSONObject().put("REFRESH_TOKEN", session.refreshToken))
        val request =
            Request.Builder()
                .url("https://cognito-idp.eu-west-1.amazonaws.com/")
                .header("X-Amz-Target", "AWSCognitoIdentityProviderService.InitiateAuth")
                .post(payload.toString().toRequestBody("application/x-amz-json-1.1".toMediaType()))
                .build()
        val fresh = tokens(execute(request), session.refreshToken)
        if (fresh.subject != session.subject) throw SignInFailure(SignInProblem.INVALID_RESPONSE)
        return fresh
    }

    suspend fun verify(session: PhoneRunnaSession) {
        val request =
            Request.Builder()
                .url("https://graphql.prod.api.therunbuddy.co.uk/graphql")
                .header("Authorization", session.idToken)
                .post(
                    JSONObject()
                        .put("query", "query PacePhoneAccountCheck { userProfile { id } }")
                        .put("variables", JSONObject())
                        .toString()
                        .toRequestBody("application/json".toMediaType())
                )
                .build()
        val body = decoded(execute(request))
        if (
            body.has("errors") ||
                (body.optJSONObject("data")?.optJSONObject("userProfile")?.opt("id") as? String)
                    ?.isNotBlank() != true
        )
            throw SignInFailure(SignInProblem.INVALID_RESPONSE)
    }

    private suspend fun decoded(response: Pair<Int, String>): JSONObject {
        currentCoroutineContext().ensureActive()
        if (response.first in listOf(401, 403)) throw SignInFailure(SignInProblem.CREDENTIALS)
        if (response.first == 429) throw SignInFailure(SignInProblem.TRY_LATER)
        val body =
            try {
                JSONObject(response.second)
            } catch (_: Exception) {
                throw SignInFailure(
                    if (response.first in 200..299) SignInProblem.INVALID_RESPONSE
                    else SignInProblem.SERVICE
                )
            }
        if (response.first !in 200..299) {
            val problem =
                when (body.optString("__type").substringAfterLast('#').substringAfterLast(':')) {
                    "NotAuthorizedException",
                    "UserNotFoundException" -> SignInProblem.CREDENTIALS
                    "PasswordResetRequiredException",
                    "UserNotConfirmedException" -> SignInProblem.ADDITIONAL_STEP
                    "TooManyRequestsException",
                    "LimitExceededException" -> SignInProblem.TRY_LATER
                    else -> SignInProblem.SERVICE
                }
            throw SignInFailure(problem)
        }
        return body
    }

    private suspend fun tokens(
        response: Pair<Int, String>,
        fallbackRefresh: String? = null,
    ): PhoneRunnaSession {
        val body = decoded(response)
        if (!body.isNull("ChallengeName")) throw SignInFailure(SignInProblem.ADDITIONAL_STEP)
        return try {
            val result = body.getJSONObject("AuthenticationResult")
            session(
                result.get("IdToken") as String,
                if (result.has("RefreshToken")) result.get("RefreshToken") as String
                else requireNotNull(fallbackRefresh),
                nowSeconds(),
            )
        } catch (_: Exception) {
            throw SignInFailure(SignInProblem.INVALID_RESPONSE)
        }
    }

    private suspend fun execute(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { continuation ->
            val call = calls.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWith(
                            Result.failure(SignInFailure(SignInProblem.NETWORK))
                        )
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result =
                            runCatching {
                                    response.use {
                                        val body =
                                            it.body
                                                ?: throw SignInFailure(
                                                    SignInProblem.INVALID_RESPONSE
                                                )
                                        if (body.contentLength() > MAX_RESPONSE)
                                            throw SignInFailure(SignInProblem.INVALID_RESPONSE)
                                        val source = body.source()
                                        if (source.request(MAX_RESPONSE + 1))
                                            throw SignInFailure(SignInProblem.INVALID_RESPONSE)
                                        it.code to source.readUtf8()
                                    }
                                }
                                .recoverCatching { e ->
                                    if (e is SignInFailure || e is CancellationException) throw e
                                    throw SignInFailure(SignInProblem.NETWORK)
                                }
                        continuation.resumeWith(result)
                    }
                }
            )
        }
}
