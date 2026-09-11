package dev.wilson.pacewatch

import dev.wilson.pacewatch.data.awaitText
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class HttpCallsTest {
    @Test
    fun cancellationClosesAStalledCall() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        val client = OkHttpClient()
        val call = client.newCall(Request.Builder().url(server.url("/test")).build())
        try {
            val task = launch {
                call.awaitText()
                fail("Cancelled request must not deliver success")
            }
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) }
            task.cancelAndJoin()
            assertTrue(call.isCanceled())
            withTimeout(2000) { while (client.dispatcher.runningCallsCount() > 0) delay(10) }
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
            server.shutdown()
        }
    }

    @Test
    fun responseLimitAndSuccessAreEnforced() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("{}"))
        server.enqueue(MockResponse().setBody("12345678"))
        server.start()
        val client = OkHttpClient()
        try {
            assertEquals(
                "{}",
                client.newCall(Request.Builder().url(server.url("/ok")).build()).awaitText(),
            )
            try {
                client.newCall(Request.Builder().url(server.url("/large")).build()).awaitText(4)
                fail("Oversized response")
            } catch (_: IllegalArgumentException) {}
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
            server.shutdown()
        }
    }

    @Test
    fun cancellationAlsoClosesAResponseBodyRead() =
        runBlocking<Unit> {
            val server = MockWebServer()
            server.enqueue(MockResponse().setBody("abcdef").throttleBody(1, 1, TimeUnit.SECONDS))
            server.start()
            val headers = CompletableDeferred<Unit>()
            val client =
                OkHttpClient.Builder()
                    .eventListener(
                        object : EventListener() {
                            override fun responseHeadersEnd(call: Call, response: Response) {
                                headers.complete(Unit)
                            }
                        }
                    )
                    .build()
            val call = client.newCall(Request.Builder().url(server.url("/slow-body")).build())
            try {
                val task = launch {
                    call.awaitText()
                    fail("Cancelled body must not deliver success")
                }
                withTimeout(2000) { headers.await() }
                task.cancelAndJoin()
                assertTrue(call.isCanceled())
                withTimeout(2000) { while (client.dispatcher.runningCallsCount() > 0) delay(10) }
            } finally {
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdownNow()
                server.shutdown()
            }
        }
}
