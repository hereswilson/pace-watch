package dev.wilson.pacewatch.data

import kotlinx.coroutines.*

/**
 * Legacy persistence reference retained for regression tests; production uses JournalPersistence.
 */
class RecordingPersistence(
    private val files: RecordingFiles,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var pending: Job? = null
    private var lastRequested: Long? = null
    private var terminal = false

    /** Periodic recovery point, at most once per five seconds and one write in flight. */
    fun checkpoint(
        at: Long,
        capture: () -> SerializedRecording,
        onError: (Exception) -> Unit,
    ): Boolean {
        if (terminal || pending?.isActive == true || lastRequested?.let { at - it < 5000 } == true)
            return false
        val value = capture()
        lastRequested = at
        pending =
            scope.launch {
                try {
                    withContext(io) { files.checkpoint(value) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastRequested = null
                    onError(e)
                }
            }
        return true
    }

    /** Commands await durable storage, bypassing the periodic throttle. */
    suspend fun checkpointNow(value: SerializedRecording) {
        pending?.join()
        withContext(io) { files.checkpoint(value) }
    }

    suspend fun save(value: SerializedRecording) = end { files.save(value) }

    suspend fun discard() = end { files.discardCheckpoint() }

    private suspend fun end(write: () -> Unit) {
        terminal = true
        try {
            pending?.join()
            withContext(io) { write() }
        } catch (e: Exception) {
            terminal = false
            throw e
        }
    }
}
