package com.github.gafiatulin.parakeetflow.llm

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Lets another thread stop one blocking native call, which ignores coroutine cancellation. */
class StopSwitch {
    private var action: (() -> Unit)? = null
    private var stopped = false

    /** False when the job was already given up on; the call must then not start. */
    @Synchronized
    fun arm(stop: () -> Unit): Boolean {
        if (stopped) return false
        action = stop
        return true
    }

    /** Call before freeing whatever the armed action touches. */
    @Synchronized
    fun disarm() {
        action = null
    }

    @Synchronized
    fun stop() {
        stopped = true
        runCatching { action?.invoke() }
    }
}

/** One native job at a time, and the engine is never loaded or freed while one runs. */
class NativeJobSlot {
    private companion object {
        const val STOP_RETRY_MILLIS = 100L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    /**
     * Returns null after [timeoutMillis], without waiting for the native call to end.
     * Timing out or cancelling the caller stops this job's call and no one else's.
     */
    suspend fun <T> run(timeoutMillis: Long, job: (StopSwitch) -> T): T? {
        val switch = StopSwitch()
        val reply = scope.async { lock.withLock { job(switch) } }
        try {
            return withTimeoutOrNull(timeoutMillis) { reply.await() }
        } finally {
            if (!reply.isCompleted) {
                reply.cancel()
                switch.stop()
                // A stop that lands just before the native call begins is lost, so it repeats.
                scope.launch {
                    while (!reply.isCompleted) {
                        delay(STOP_RETRY_MILLIS)
                        switch.stop()
                    }
                }
            }
        }
    }

    suspend fun <T> exclusive(block: () -> T): T = lock.withLock { block() }

    /**
     * Runs [close] now, or once the running job has ended. It queues before returning,
     * so a later [exclusive] load cannot overtake it.
     */
    fun closeWhenIdle(close: () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { lock.withLock { close() } }
    }
}
