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
    var storageFailed = false
        private set

    private suspend fun commit(action: suspend () -> Unit) {
        try {
            action()
            storageFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            storageFailed = true
            throw e
        }
    }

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
        lastRequested = at
        val batch =
            try {
                capture()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                storageFailed = true
                throw e
            }
        pending =
            scope.launch {
                try {
                    commit {
                        withContext(io) { archive.append(batch) }
                        acknowledge(batch)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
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
            commit {
                val batch = capture()
                withContext(io) { archive.append(batch) }
                acknowledge(batch)
            }
        } finally {
            commandActive = false
        }
    }

    suspend fun finish(capture: () -> RecordingBatch, acknowledge: (RecordingBatch) -> Unit) {
        terminal = true
        pending?.join()
        commit {
            val batch = capture()
            withContext(io) { archive.finish(batch) }
            acknowledge(batch)
        }
    }

    suspend fun discard(id: String) {
        terminal = true
        pending?.join()
        commit { withContext(io) { archive.delete(id) } }
    }
}
