package dev.wilson.pacewatch

import dev.wilson.pacewatch.contracts.RecordingSnapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UploadSchedulingTest {
    @Test
    fun activeRunPreventsUploadAndNewRunCancelsInFlightWork() = runTest {
        val state = MutableStateFlow(RecordingSnapshot(id = "running"))
        var calls = 0
        var cancelled = false
        assertTrue(
            uploadWhileIdle(state) {
                calls++
                false
            }
        )
        assertEquals(0, calls)
        state.value = RecordingSnapshot()
        val task = async {
            uploadWhileIdle(state) {
                calls++
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
        }
        runCurrent()
        assertEquals(1, calls)
        state.value = RecordingSnapshot(id = "new-run")
        runCurrent()
        assertTrue(task.await())
        assertTrue(cancelled)
    }

    @Test
    fun schedulerCancellationPropagatesAndFinishedWorkReleasesObserver() = runTest {
        val state = MutableStateFlow(RecordingSnapshot())
        var cancelled = false
        val task = async {
            uploadWhileIdle(state) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
        }
        runCurrent()
        task.cancelAndJoin()
        assertTrue(task.isCancelled)
        assertTrue(cancelled)
        assertFalse(uploadWhileIdle(state) { false })
        assertEquals(0, state.subscriptionCount.value)
    }
}
