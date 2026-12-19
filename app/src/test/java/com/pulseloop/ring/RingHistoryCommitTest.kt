package com.pulseloop.ring

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RingHistoryCommitTest {

    @Test
    fun `resolve delivers outcome once`() {
        val calls = AtomicInteger(0)
        var outcome: Boolean? = null
        val id = RingHistoryCommit.register(timeoutMs = 5_000) {
            calls.incrementAndGet()
            outcome = it
        }
        RingHistoryCommit.resolve(id, committed = true)
        RingHistoryCommit.resolve(id, committed = false)
        assertEquals(1, calls.get())
        assertEquals(true, outcome)
    }

    @Test
    fun `timeout resolves false`() = runBlocking {
        val outcome = CompletableDeferred<Boolean>()
        RingHistoryCommit.register(timeoutMs = 30) {
            outcome.complete(it)
        }
        assertEquals(false, outcome.await())
    }
}
