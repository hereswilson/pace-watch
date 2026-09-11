package dev.wilson.pacewatch.data

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okio.BufferedSink

internal enum class UploadPost {
    ACCEPTED,
    SAFE_RETRY,
    REJECTED,
    UNKNOWN,
}

internal class RunUploadTransport(private val calls: Call.Factory = http) {
    companion object {
        private val http =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
    }

    suspend fun post(form: SignedRunForm, id: String, file: File): UploadPost =
        suspendCancellableCoroutine { continuation ->
            val multipart =
                MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .apply {
                        form.fields.forEach { (key, value) -> addFormDataPart(key, value) }
                        addFormDataPart(
                            "file",
                            "$id.json",
                            file.asRequestBody("application/json".toMediaType()),
                        )
                    }
                    .build()
            val started = AtomicBoolean(false)
            val body =
                object : RequestBody() {
                    override fun contentType() = multipart.contentType()

                    override fun contentLength() = multipart.contentLength()

                    override fun writeTo(sink: BufferedSink) {
                        started.set(true)
                        multipart.writeTo(sink)
                    }
                }
            val call = calls.newCall(Request.Builder().url(form.url).post(body).build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWith(
                            Result.success(
                                if (started.get()) UploadPost.UNKNOWN else UploadPost.SAFE_RETRY
                            )
                        )
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result =
                            response.use {
                                when {
                                    it.isSuccessful -> UploadPost.ACCEPTED
                                    it.code in setOf(401, 403, 429) -> UploadPost.SAFE_RETRY
                                    it.code in 400..499 -> UploadPost.REJECTED
                                    else -> UploadPost.UNKNOWN
                                }
                            }
                        continuation.resumeWith(Result.success(result))
                    }
                }
            )
        }
}
