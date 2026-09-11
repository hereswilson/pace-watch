package dev.wilson.pacewatch.platform

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.io.Closeable
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.*
import kotlinx.coroutines.android.asCoroutineDispatcher

/** One owner for sensor callbacks, commands, timer state and journal acknowledgements. */
class RecorderThread : Closeable {
    private val thread = HandlerThread("PaceRecorder").apply { start() }
    internal val handler = Handler(thread.looper)
    val dispatcher = handler.asCoroutineDispatcher("PaceRecorder")
    val executor = Executor { task ->
        if (!handler.post(task)) throw RejectedExecutionException("Recorder stopped")
    }

    fun checkOwner() {
        check(Looper.myLooper() === thread.looper) { "Recording state accessed outside its owner" }
    }

    fun shutdown(job: Job, cleanup: suspend () -> Unit): Job {
        job.cancel()
        return CoroutineScope(dispatcher).launch {
            job.join()
            try {
                cleanup()
            } finally {
                close()
            }
        }
    }

    override fun close() {
        thread.quitSafely()
    }
}
