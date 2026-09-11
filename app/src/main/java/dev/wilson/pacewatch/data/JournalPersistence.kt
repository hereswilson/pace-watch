package dev.wilson.pacewatch.data

import kotlinx.coroutines.*

/** One writer; caller-owned journal advances only after commit, before another capture. */
class JournalPersistence(
    private val archive: RecordingArchive,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private var pending: Job? = null
    private var lastRequested: Long? = null
    private var terminal = false
    private var commandActive = false

    fun checkpoint(
        at: Long,
        capture: () -> RecordingBatch,
        acknowledge: (RecordingBatch) -> Unit,
        onError: (Exception) -> Unit,
    ): Boolean {
        if (
            terminal ||
                commandActive ||
                pending?.isActive == true ||
                lastRequested?.let { at - it < 5000 } == true
        )
            return false
        val batch = capture()
        lastRequested = at
        pending =
            scope.launch {
                try {
                    withContext(io) { archive.append(batch) }
                    acknowledge(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastRequested = null
                    onError(e)
                }
            }
        return true
    }

    suspend fun checkpointNow(
        capture: () -> RecordingBatch,
        acknowledge: (RecordingBatch) -> Unit,
    ) {
        commandActive = true
        try {
            pending?.join()
            val batch = capture()
            withContext(io) { archive.append(batch) }
            acknowledge(batch)
        } finally {
            commandActive = false
        }
    }

    suspend fun finish(capture: () -> RecordingBatch, acknowledge: (RecordingBatch) -> Unit) {
        terminal = true
        pending?.join()
        val batch = capture()
        withContext(io) { archive.finish(batch) }
        acknowledge(batch)
    }

    suspend fun discard(id: String) {
        terminal = true
        pending?.join()
        withContext(io) { archive.delete(id) }
    }
}
