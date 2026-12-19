package com.pulseloop.ring

import kotlinx.coroutines.*
import java.time.Instant

/**
 * Ported from YCBTHistoryTransfer.swift.
 * The YCBT history state machine — protocol-driven, not timer-driven.
 */

class YCBTHistoryTransfer(
    private val writer: RingCommandWriter?,
    private val inactivitySeconds: Double = 10.0,
    private val absoluteCapSeconds: Double = 30.0,
    private val onOutOfBandEvents: (List<RingDecodedEvent>) -> Unit = { events ->
        for (event in events) {
            for (pulseEvent in RingEventBridge.eventsFor(event)) {
                PulseEventBus.publishBlocking(pulseEvent)
            }
        }
    },
    private val commitHistory: ((Boolean) -> Unit) -> Unit = { onCommitted ->
        val id = RingHistoryCommit.register(completion = onCommitted)
        PulseEventBus.publishBlocking(PulseEvent.HistoryCommitBarrier(id))
    },
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private enum class State {
        IDLE, REQUEST_SENT, RECEIVING, AWAITING_COMMIT, DELETING
    }

    private var state = State.IDLE
    private var currentType: YCBTHistoryType? = null
    private var deletingType: YCBTHistoryType? = null
    private var queue: MutableList<YCBTHistoryType> = mutableListOf()
    private var pendingDeletes: MutableList<YCBTHistoryType> = mutableListOf()
    private var capabilityBitmapReceived = false
    private var generation = 0L
    private var buffer: ByteArray = ByteArray(0)
    private var retriedCurrentType = false
    private var unsupported: MutableSet<Int> = mutableSetOf()
    private var silent: MutableSet<Int> = mutableSetOf()
    private var currentTypeAnswered = false
    private var bufferCap = DEFAULT_BUFFER_CAP
    private var watchdogJob: Job? = null
    private var typeDeadline: Long? = null
    private var emitFinishedOnComplete = true

    companion object {
        private const val DEFAULT_BUFFER_CAP = 64 * 1024
        private const val MAX_BUFFER_CAP = 512 * 1024
        private val MAY_GO_SILENT = setOf(
            YCBTHistoryType.SPO2.queryKey,
            YCBTHistoryType.TEMPERATURE.queryKey,
        )
    }

    @get:Synchronized
    val isActive: Boolean get() = state != State.IDLE

    @Synchronized
    fun start(types: List<YCBTHistoryType>, isFullSync: Boolean = true) {
        if (isActive) return
        emitFinishedOnComplete = isFullSync
        queue = types.filter(::isWorthAsking).toMutableList()
        advance()
    }

    private fun isWorthAsking(type: YCBTHistoryType): Boolean =
        type.queryKey !in unsupported && type.queryKey !in silent

    /** Mark that the ring's 02 01 capability bitmap has arrived on this connection. */
    @Synchronized
    fun noteCapabilityBitmap() {
        capabilityBitmapReceived = true
    }

    /** Add newly discovered capability-gated types without disturbing an active block. */
    @Synchronized
    fun append(types: List<YCBTHistoryType>) {
        val additions = types.distinct().filter { type ->
            isWorthAsking(type) && type != currentType && type !in queue
        }
        if (additions.isEmpty()) return
        // Re-queued types lose any pending erase because only the re-run can earn it back.
        pendingDeletes.removeAll(additions)
        if (state == State.IDLE) {
            emitFinishedOnComplete = true
            queue = additions.toMutableList()
            advance()
        } else {
            queue.addAll(additions)
        }
    }

    @Synchronized
    fun cancel() {
        cancelWatchdog()
        state = State.IDLE
        currentType = null
        deletingType = null
        queue.clear()
        pendingDeletes.clear()
        silent.clear()
        capabilityBitmapReceived = false
        generation++
        currentTypeAnswered = false
        buffer = ByteArray(0)
        emitFinishedOnComplete = true
    }

    private fun advance(): List<RingDecodedEvent> {
        cancelWatchdog()
        buffer = ByteArray(0)
        bufferCap = DEFAULT_BUFFER_CAP
        retriedCurrentType = false
        currentTypeAnswered = false
        if (queue.isEmpty()) {
            return beginErasePhase()
        }
        val next = queue.removeAt(0)
        sendQuery(next)
        return emptyList()
    }

    private fun beginErasePhase(): List<RingDecodedEvent> {
        val eligible = pendingDeletes.filter { it.deleteKey != null }
        pendingDeletes.clear()
        if (eligible.isEmpty() || !capabilityBitmapReceived) {
            return finishWalk()
        }
        state = State.AWAITING_COMMIT
        currentType = null
        val gen = generation
        val toDelete = eligible.toMutableList()
        // Defer publishing the commit barrier until after handle() returns so the caller publishes
        // the final type's decoded events onto PulseEventBus *ahead* of HistoryCommitBarrier.
        scope.launch {
            delay(25)
            val stillWaiting = synchronized(this@YCBTHistoryTransfer) {
                generation == gen && state == State.AWAITING_COMMIT
            }
            if (!stillWaiting) return@launch
            commitHistory { committed ->
                val events = synchronized(this@YCBTHistoryTransfer) {
                    if (generation != gen || state != State.AWAITING_COMMIT) return@commitHistory
                    if (!committed) {
                        finishWalk()
                    } else {
                        pendingDeletes.addAll(toDelete)
                        advanceDelete()
                    }
                }
                if (events.isNotEmpty()) publishOutOfBand(events)
            }
        }
        return emptyList()
    }

    private fun advanceDelete(): List<RingDecodedEvent> {
        cancelWatchdog()
        if (pendingDeletes.isEmpty()) {
            deletingType = null
            if (queue.isNotEmpty()) {
                val next = queue.removeAt(0)
                sendQuery(next)
                return emptyList()
            }
            return finishWalk()
        }
        val next = pendingDeletes.removeAt(0)
        val cmd = YCBTHealthCommand.historyDelete(next) ?: return advanceDelete()
        state = State.DELETING
        deletingType = next
        typeDeadline = System.currentTimeMillis() + (inactivitySeconds * 1000).toLong()
        writer?.enqueue(cmd)
        armDeleteWatchdog(next)
        return emptyList()
    }

    private fun finishWalk(): List<RingDecodedEvent> {
        state = State.IDLE
        currentType = null
        deletingType = null
        val shouldEmit = emitFinishedOnComplete
        emitFinishedOnComplete = true
        return if (shouldEmit) listOf(RingDecodedEvent.HistorySyncFinished) else emptyList()
    }

    private fun sendQuery(type: YCBTHistoryType) {
        state = State.REQUEST_SENT
        currentType = type
        typeDeadline = System.currentTimeMillis() + (absoluteCapSeconds * 1000).toLong()
        writer?.enqueue(YCBTHealthCommand.historyRequest(type))
        armWatchdog(type)
    }

    /** Feed every validated Health-group (type == 0x05) frame here. */
    @Synchronized
    fun handle(cmd: Int, payload: ByteArray): List<RingDecodedEvent> {
        if (state == State.IDLE || state == State.AWAITING_COMMIT) return emptyList()
        if (state == State.DELETING) {
            val target = deletingType ?: return emptyList()
            if (cmd == target.deleteKey) {
                return advanceDelete()
            }
            return emptyList()
        }
        val type = currentType ?: return emptyList()

        YCBTFrameError.detect(payload)?.let { error ->
            if (error.isPermanent) unsupported.add(type.queryKey)
            return advance()
        }

        return when (cmd) {
            type.queryKey -> {
                currentTypeAnswered = true
                handleHeader(type, payload)
            }
            type.ackKey -> {
                currentTypeAnswered = true
                appendData(payload)
                armWatchdog(type)
                emptyList()
            }
            YCBTHealth.TERMINAL_BLOCK -> handleTerminal(type, payload)
            else -> emptyList()
        }
    }

    private fun handleHeader(type: YCBTHistoryType, payload: ByteArray): List<RingDecodedEvent> {
        if (payload.size < YCBTHealth.HEADER_PAYLOAD_LENGTH) return advance()
        // The header's totals are an estimate used only to size the buffer; the terminal block is
        // the authority on what actually arrived (issue #69).
        val totalBytes = YCBTBytes.u32(payload, 6)
        buffer = ByteArray(0)
        bufferCap = totalBytes.coerceIn(0, MAX_BUFFER_CAP)
        state = State.RECEIVING
        armWatchdog(type)
        return listOf(RingDecodedEvent.HistorySyncProgress(stage = "Syncing ${type.label}…"))
    }

    private fun appendData(payload: ByteArray) {
        if (buffer.size + payload.size <= bufferCap) {
            buffer += payload
        }
    }

    private fun handleTerminal(type: YCBTHistoryType, payload: ByteArray): List<RingDecodedEvent> {
        if (state == State.REQUEST_SENT && buffer.isEmpty()) return emptyList()
        if (payload.size < YCBTHealth.TERMINAL_PAYLOAD_LENGTH) return advance()
        val bytes = YCBTBytes.u16(payload, 2)
        // The terminal block's own byte count against what we assembled, and then the CRC. The
        // packet count is deliberately NOT checked against the header's (issue #69).
        //
        // The vendor doesn't check it either: at `Sync_Block_Verify` (128) `DataUnpack` reads the
        // two count bytes into locals it never compares, sizes its buffer from the *terminal's*
        // length, and accepts on `crc16_compute(...) == crc` alone. Requiring the header's estimate
        // to match cost a reporter every composite `05 18` record on their ring — the header
        // declared 5 packets for 840 bytes while the ring then sent 6, because it packs whole
        // 20-byte records per frame (7 × 20 = 140) rather than filling each one. Bytes and CRC were
        // both correct every time; we rejected 42 records over an estimate the ring itself
        // contradicts one frame later. It only bit above one packet, which is why the same record
        // imported while the day was young and stopped once it grew.
        val terminalMatchesBuffer = bytes == buffer.size
        if (!terminalMatchesBuffer) {
            writer?.enqueue(YCBTHealthCommand.historyBlockAck(status = YCBTHealth.ACK_CRC_FAILURE))
            return retryOrSkip(type)
        }
        val expected = YCBTBytes.u16(payload, 4)
        val matches = YCBTFrame.crc16(buffer) == expected

        writer?.enqueue(YCBTHealthCommand.historyBlockAck(status = if (matches) YCBTHealth.ACK_ACCEPTED else YCBTHealth.ACK_CRC_FAILURE))

        if (!matches) return retryOrSkip(type)
        val decoded = YCBTHealthRecords.decode(buffer, type)
        if (decoded.isNotEmpty() && type.deleteKey != null && type !in pendingDeletes) {
            pendingDeletes.add(type)
        }
        return decoded + advance()
    }

    private fun retryOrSkip(type: YCBTHistoryType): List<RingDecodedEvent> {
        if (retriedCurrentType) return advance()
        retriedCurrentType = true
        buffer = ByteArray(0)
        sendQuery(type)
        return emptyList()
    }

    // MARK: Stall watchdog (safety net)

    private fun armDeleteWatchdog(type: YCBTHistoryType) {
        watchdogJob?.cancel()
        val gen = generation
        val delayMs = (inactivitySeconds * 1000).toLong().coerceAtLeast(1L)
        watchdogJob = scope.launch {
            delay(delayMs)
            val events = synchronized(this@YCBTHistoryTransfer) {
                if (generation != gen || state != State.DELETING || deletingType != type) return@launch
                advanceDelete()
            }
            if (events.isNotEmpty()) publishOutOfBand(events)
        }
    }

    private fun armWatchdog(type: YCBTHistoryType) {
        watchdogJob?.cancel()
        val deadline = typeDeadline ?: (System.currentTimeMillis() + (absoluteCapSeconds * 1000).toLong())
        val fireAt = minOf(System.currentTimeMillis() + (inactivitySeconds * 1000).toLong(), deadline)
        val delayMs = maxOf(0, fireAt - System.currentTimeMillis())
        watchdogJob = scope.launch {
            delay(delayMs)
            watchdogFired(type)
        }
    }

    private fun watchdogFired(type: YCBTHistoryType) {
        // Advance the state machine under the lock, then publish OUTSIDE it. `onOutOfBandEvents`
        // re-enters the sync engine (which in turn calls back into this transfer's `append`), so
        // holding the transfer monitor while publishing inverts the engine→transfer lock order the
        // GATT-callback path uses and can deadlock. The `handle()` path already returns its events
        // to the caller for exactly this reason; the watchdog path must do the same.
        val events = synchronized(this) {
            if (state == State.IDLE || currentType != type) return
            if (!currentTypeAnswered && type.queryKey in MAY_GO_SILENT) {
                silent.add(type.queryKey)
            }
            advance()
        }
        publishOutOfBand(events)
    }

    private fun cancelWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = null
        typeDeadline = null
    }

    private fun publishOutOfBand(events: List<RingDecodedEvent>) {
        onOutOfBandEvents(events)
    }
}
