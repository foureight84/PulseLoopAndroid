package com.pulseloop.ring

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Durable-commit barrier for destructive history consumption (ported from iOS PR #142 `RingHistoryCommit.swift`).
 *
 * A caller registers a barrier id and publishes `PulseEvent.HistoryCommitBarrier(id)` on the
 * ordered `PulseEventBus`. `EventPersistenceSubscriber` resolves the barrier only after every
 * preceding history event has been written to Room. Every failure mode (no subscriber running,
 * persistence error, timeout) resolves `false` so the ring keeps its stored history.
 */
object RingHistoryCommit {
    const val TIMEOUT_MS = 20_000L

    private class Entry(
        val completion: (Boolean) -> Unit,
        @Volatile var timeoutJob: Job? = null,
    )

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val waiters = ConcurrentHashMap<String, Entry>()

    fun register(
        timeoutMs: Long = TIMEOUT_MS,
        completion: (Boolean) -> Unit,
    ): String {
        val id = UUID.randomUUID().toString()
        val entry = Entry(completion)
        waiters[id] = entry
        entry.timeoutJob = scope.launch {
            delay(timeoutMs)
            resolve(id, committed = false)
        }
        return id
    }

    fun resolve(id: String, committed: Boolean) {
        val entry = waiters.remove(id) ?: return
        entry.timeoutJob?.cancel()
        entry.completion(committed)
    }
}
