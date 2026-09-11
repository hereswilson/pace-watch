package dev.wilson.pacewatch

import androidx.health.services.client.HealthServices
import androidx.test.platform.app.InstrumentationRegistry
import dev.wilson.pacewatch.data.LocalSettings
import dev.wilson.pacewatch.platform.WatchReadiness
import kotlinx.coroutines.*
import kotlinx.coroutines.guava.await
import org.junit.*
import org.junit.Assert.*

class ReadinessTest {
    @Test
    fun nativeInspectionAndCancelledCueDoNotStartExerciseOrChangeSettings() =
        runBlocking<Unit> {
            Assume.assumeTrue(android.os.Build.PRODUCT.startsWith("sdk_gwear"))
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val client = HealthServices.getClient(context).exerciseClient
            val before = client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus
            val preferences = LocalSettings(context).read()
            val preflight = WatchReadiness(context)
            val checks = withTimeout(15000) { preflight.inspect() }
            assertTrue(checks.any { it.label == "Connected audio" })
            assertTrue(checks.any { it.label == "Run permissions" })
            val job = launch { preflight.testCue() }
            delay(100)
            job.cancelAndJoin()
            assertEquals(before, client.getCurrentExerciseInfoAsync().await().exerciseTrackedStatus)
            assertEquals(preferences, LocalSettings(context).read())
            assertNull(dev.wilson.pacewatch.platform.RunService.current)
        }
}
