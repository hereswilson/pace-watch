package dev.wilson.pacewatch.data

import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*

internal class HttpFailure(val status: Int) : IOException("Request failed ($status)")

/** Cancellation closes the live call, including a stalled response body. */
internal suspend fun Call.awaitText(maxBytes: Long = 1024 * 1024): String =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    continuation.resumeWith(Result.failure(error))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw HttpFailure(it.code)
                            val body = requireNotNull(it.body)
                            require(body.contentLength() <= maxBytes) { "Response too large" }
                            val source = body.source()
                            require(!source.request(maxBytes + 1)) { "Response too large" }
                            source.readUtf8()
                        }
                    }
                    continuation.resumeWith(result)
                }
            }
        )
    }
