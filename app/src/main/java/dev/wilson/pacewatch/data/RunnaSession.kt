package dev.wilson.pacewatch.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.wilson.pacewatch.domain.*
import java.io.File
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal class RunnaAuthRequired : Exception("Sign in to the queued Runna account")

internal object RunnaContract {
    const val ISSUER = "https://cognito-idp.eu-west-1.amazonaws.com/eu-west-1_JnmTqFzZt"
    const val CLIENT = "2lfq5ub9movh0sfr47g1dff0nd"
    const val API = "https://graphql.prod.api.therunbuddy.co.uk/graphql"

    fun claims(token: String): JSONObject {
        require(token.length < 32768)
        val parts = token.split('.')
        require(parts.size == 3)
        val value = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8))
        require(
            value.getString("iss") == ISSUER &&
                value.getString("aud") == CLIENT &&
                value.getString("token_use") == "id"
        )
        require(value.getString("sub").isNotBlank() && value.getLong("exp") > value.getLong("iat"))
        return value // Structural guard; the HTTPS service validates the token signature.
    }

    fun validate(session: JSONObject): JSONObject {
        require(session.getString("issuer") == ISSUER && session.getString("clientId") == CLIENT)
        require(session.getString("refreshToken").length in 1..32768)
        claims(session.getString("idToken"))
        return session
    }

    fun needsRefresh(token: String, nowSeconds: Long) =
        claims(token).getLong("exp") <= nowSeconds + 300
}

internal class RunnaSession(context: Context, private val calls: okhttp3.Call.Factory = http) {
    companion object {
        private val sessionLock = Mutex()
        private val http =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }

    private val directory = context.noBackupFilesDir
    private val pending = File(context.filesDir, "runna-session-import.json")
    private val storage = AtomicFile(File(directory, "runna-session.enc"))
    private val alias = "pacewatch.runna.session.v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let {
            return it
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            alias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }
            .generateKey()
    }

    private fun save(session: JSONObject) {
        RunnaContract.validate(session)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(alias.toByteArray())
        val bytes = cipher.iv + cipher.doFinal(session.toString().toByteArray(Charsets.UTF_8))
        val stream = storage.startWrite()
        try {
            stream.write(bytes)
            storage.finishWrite(stream)
        } catch (error: Exception) {
            storage.failWrite(stream)
            throw error
        }
    }

    private fun load(): JSONObject {
        val bytes = storage.readFully()
        require(bytes.size in 29..131072)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        cipher.updateAAD(alias.toByteArray())
        return RunnaContract.validate(
            JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        )
    }

    fun hasSession() = storage.baseFile.exists()

    fun hasPendingImport() = pending.exists()

    suspend fun importPhoneSession() =
        sessionLock.withLock {
            require(pending.length() in 1..131072)
            val imported = RunnaContract.validate(JSONObject(pending.readText()))
            currentCoroutineContext().ensureActive()
            save(imported)
            check(pending.delete()) { "Could not remove setup file" }
        }

    suspend fun acceptPhoneSession(incoming: JSONObject, allowed: () -> Boolean) =
        sessionLock.withLock {
            val value = RunnaContract.validate(incoming)
            require(
                RunnaContract.claims(value.getString("idToken")).getLong("exp") >
                    System.currentTimeMillis() / 1000 + 300
            )
            check(allowed())
            val response =
                post(
                    RunnaContract.API,
                    JSONObject()
                        .put("query", "query PaceWatchLinkCheck { userProfile { id } }")
                        .put("variables", JSONObject()),
                    mapOf(
                        "Content-Type" to "application/json",
                        "Authorization" to value.getString("idToken"),
                    ),
                )
            check(
                !response.has("errors") &&
                    (response.optJSONObject("data")?.optJSONObject("userProfile")?.opt("id")
                            as? String)
                        ?.isNotBlank() == true
            )
            currentCoroutineContext().ensureActive()
            check(allowed())
            save(value)
        }

    suspend fun signOut() =
        sessionLock.withLock {
            if (pending.exists()) check(pending.delete())
            storage.delete()
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null)
                deleteEntry(alias)
            }
        }

    private suspend fun post(
        url: String,
        payload: JSONObject,
        headers: Map<String, String>,
        maxBytes: Long = 1024 * 1024,
    ): JSONObject {
        require(url.startsWith("https://"))
        val body =
            payload
                .toString()
                .toRequestBody((headers["Content-Type"] ?: "application/json").toMediaType())
        val request =
            Request.Builder()
                .url(url)
                .post(body)
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
        return JSONObject(calls.newCall(request).awaitText(maxBytes))
    }

    private suspend fun idToken(forceRefresh: Boolean = false): String {
        val session = load()
        val old = RunnaContract.claims(session.getString("idToken"))
        if (
            forceRefresh ||
                RunnaContract.needsRefresh(
                    session.getString("idToken"),
                    System.currentTimeMillis() / 1000,
                )
        ) {
            val response =
                post(
                    "https://cognito-idp.eu-west-1.amazonaws.com/",
                    JSONObject()
                        .put("AuthFlow", "REFRESH_TOKEN_AUTH")
                        .put("ClientId", RunnaContract.CLIENT)
                        .put(
                            "AuthParameters",
                            JSONObject().put("REFRESH_TOKEN", session.getString("refreshToken")),
                        ),
                    mapOf(
                        "Content-Type" to "application/x-amz-json-1.1",
                        "X-Amz-Target" to "AWSCognitoIdentityProviderService.InitiateAuth",
                    ),
                )
            val auth = response.getJSONObject("AuthenticationResult")
            val token = auth.getString("IdToken")
            val fresh = RunnaContract.claims(token)
            require(fresh.getString("sub") == old.getString("sub"))
            require(fresh.getLong("exp") > System.currentTimeMillis() / 1000 + 300)
            session.put("idToken", token)
            if (auth.has("RefreshToken"))
                session.put("refreshToken", auth.getString("RefreshToken"))
            currentCoroutineContext().ensureActive()
            save(session)
        }
        return session.getString("idToken")
    }

    suspend fun uploadOwner(): String =
        sessionLock.withLock {
            if (!hasSession()) throw RunnaAuthRequired()
            try {
                RunnaContract.claims(load().getString("idToken")).getString("sub")
            } catch (_: Exception) {
                throw RunnaAuthRequired()
            }
        }

    suspend fun uploadApi(subject: String, query: String, variables: JSONObject): JSONObject =
        sessionLock.withLock {
            if (!hasSession()) throw RunnaAuthRequired()
            var tokenReady = false
            try {
                val token = idToken()
                tokenReady = true
                if (RunnaContract.claims(token).getString("sub") != subject)
                    throw RunnaAuthRequired()
                val result =
                    post(
                        RunnaContract.API,
                        JSONObject().put("query", query).put("variables", variables),
                        mapOf("Authorization" to token, "Content-Type" to "application/json"),
                    )
                val errors = result.optJSONArray("errors")
                if (
                    (0 until (errors?.length() ?: 0)).any {
                        errors!!.optJSONObject(it)?.optString("errorType") in
                            setOf("UnauthorizedException", "Unauthorized")
                    }
                )
                    throw RunnaAuthRequired()
                result
            } catch (e: HttpFailure) {
                if (e.status in setOf(401, 403) || (!tokenReady && e.status == 400))
                    throw RunnaAuthRequired()
                throw e
            }
        }

    suspend fun downloadPlans(): JSONObject =
        sessionLock.withLock {
            val token = idToken()
            RunnaPlanCatalog.download(
                { query ->
                    post(
                        RunnaContract.API,
                        JSONObject().put("query", query).put("variables", JSONObject()),
                        mapOf("Content-Type" to "application/json", "Authorization" to token),
                        4 * 1024 * 1024,
                    )
                },
                System::currentTimeMillis,
            )
        }

    suspend fun checkConnection(): String =
        sessionLock.withLock {
            val token = idToken(forceRefresh = true)
            val response =
                post(
                    RunnaContract.API,
                    JSONObject()
                        .put(
                            "query",
                            "query WatchSessionCheck { userProfile { id } getActiveOrderForAppleWatch { id } }",
                        )
                        .put("variables", JSONObject()),
                    mapOf("Content-Type" to "application/json", "Authorization" to token),
                )
            check(!response.has("errors"))
            val data = response.getJSONObject("data")
            check(data.optJSONObject("userProfile")?.optString("id")?.isNotBlank() == true)
            if (data.optJSONObject("getActiveOrderForAppleWatch") != null)
                "Connected to Runna\nSession renewed\nActive plan available"
            else "Connected to Runna\nSession renewed\nNo active plan found"
        }
}
