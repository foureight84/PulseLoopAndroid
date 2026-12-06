package com.pulseloop.ring

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class YCBTHistoryTransferTest {

    private class FakeWriter : RingCommandWriter {
        val sent = mutableListOf<ByteArray>()
        override fun enqueue(command: ByteArray) { sent.add(command.copyOf()) }
    }

    private val heartQuery = byteArrayOf(0x05, 0x06)
    private val allQuery = byteArrayOf(0x05, 0x09)
    private val ackAccepted = byteArrayOf(0x05, 0x80.toByte(), 0x00)
    private val ackCrcFailure = byteArrayOf(0x05, 0x80.toByte(), 0x04)

    private fun header(records: Int, packets: Int, bytes: Int): ByteArray {
        return byteArrayOf(
            (records and 0xFF).toByte(), (records shr 8).toByte(),
            (packets and 0xFF).toByte(), (packets shr 8).toByte(), 0, 0,
            (bytes and 0xFF).toByte(), (bytes shr 8).toByte(), 0, 0,
        )
    }

    private fun terminal(
        packets: Int,
        buffer: ByteArray,
        crc: Int? = null,
        reportedBytes: Int = buffer.size,
    ): ByteArray {
        val checksum = crc ?: YCBTFrame.crc16(buffer)
        return byteArrayOf(
            (packets and 0xFF).toByte(), (packets shr 8).toByte(),
            (reportedBytes and 0xFF).toByte(), ((reportedBytes shr 8) and 0xFF).toByte(),
            (checksum and 0xFF).toByte(), ((checksum shr 8) and 0xFF).toByte(),
        )
    }

    private val heartBuffer = byteArrayOf(
        0x1c, 0xf0.toByte(), 0xde.toByte(), 0x31, 0x00, 0x47,
        0x1a, 0xfe.toByte(), 0xde.toByte(), 0x31, 0x00, 0x42,
    )

    private fun heartRates(events: List<RingDecodedEvent>): List<Double> {
        return events.mapNotNull { event ->
            if (event is RingDecodedEvent.HistoryMeasurement && event.kind_field == MeasurementKind.HEART_RATE) event.value else null
        }
    }

    private fun drainNoData(writer: FakeWriter, transfer: YCBTHistoryTransfer): List<Int> {
        val requested = mutableListOf<Int>()
        while (true) {
            val query = writer.sent.firstOrNull {
                it.size == 2 && it[0] == YCBTGroup.HEALTH.toByte()
            } ?: break
            writer.sent.clear()
            val key = query[1].toInt() and 0xFF
            requested += key
            transfer.handle(cmd = key, payload = byteArrayOf(0x00))
        }
        return requested
    }

    @Test
    fun `full cycle acks and advances to next type`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)

        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        assertEquals(1, writer.sent.size)
        assertArrayEquals(heartQuery, writer.sent[0])

        val progress = transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        assertTrue(progress.first() is RingDecodedEvent.HistorySyncProgress)
        assertEquals("Syncing heart rate…", (progress.first() as RingDecodedEvent.HistorySyncProgress).stage)

        assertTrue(transfer.handle(cmd = 0x15, payload = heartBuffer).isEmpty())

        writer.sent.clear()
        val done = transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer))

        assertEquals(listOf(71.0, 66.0), heartRates(done))
        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackAccepted, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
    }

    @Test
    fun `record straddling two data frames survives`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART))

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 2, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer.copyOfRange(0, 9))
        transfer.handle(cmd = 0x15, payload = heartBuffer.copyOfRange(9, heartBuffer.size))
        val done = transfer.handle(cmd = 0x80, payload = terminal(packets = 2, buffer = heartBuffer))

        assertEquals(listOf(71.0, 66.0), heartRates(done))
    }

    /**
     * Issue #69: the header's packet count is an estimate the ring contradicts one frame later, and
     * requiring the two to agree threw away every composite record on a reporter's ring.
     *
     * Their `05 09` header declared **5** packets for 840 bytes; the ring then sent **6**, because it
     * packs whole 20-byte records into each frame (7 × 20 = 140) instead of filling it. Bytes and CRC
     * were correct on every transfer. The vendor ignores the count too — at `Sync_Block_Verify`
     * `DataUnpack` reads the two bytes into locals it never compares, sizes its buffer from the
     * terminal's own length, and accepts on the CRC alone.
     */
    @Test
    fun `a header packet count the ring contradicts does not fail the transfer`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART))

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 5, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)

        writer.sent.clear()
        val done = transfer.handle(cmd = 0x80, payload = terminal(packets = 6, buffer = heartBuffer))

        assertEquals("the records are kept", listOf(71.0, 66.0), heartRates(done))
        assertArrayEquals("and the block is accepted", ackAccepted, writer.sent[0])
    }

    /** The byte count the terminal itself reports must still match what arrived — that is the check
     *  that catches a genuinely short transfer, and it is independent of the packet estimate. */
    @Test
    fun `a terminal reporting more bytes than arrived still nacks`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART))

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer.copyOfRange(0, 6))

        writer.sent.clear()
        val out = transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer))

        assertTrue("nothing is decoded from a short buffer", heartRates(out).isEmpty())
        assertArrayEquals(ackCrcFailure, writer.sent[0])
    }

    @Test
    fun `CRC mismatch nacks and retries the type once`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)

        writer.sent.clear()
        val first = transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer, crc = 0xdead))
        assertTrue(heartRates(first).isEmpty())
        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackCrcFailure, writer.sent[0])
        assertArrayEquals(heartQuery, writer.sent[1])

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)
        writer.sent.clear()
        transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer, crc = 0xdead))
        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackCrcFailure, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
    }

    @Test
    fun `missing data frame nacks and retries the type once`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val firstFrame = heartBuffer.copyOfRange(0, 6)
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 2, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = firstFrame)
        writer.sent.clear()

        transfer.handle(
            cmd = 0x80,
            payload = terminal(packets = 2, buffer = firstFrame, reportedBytes = heartBuffer.size),
        )

        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackCrcFailure, writer.sent[0])
        assertArrayEquals(heartQuery, writer.sent[1])

        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 2, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = firstFrame)
        writer.sent.clear()
        transfer.handle(
            cmd = 0x80,
            payload = terminal(packets = 2, buffer = firstFrame, reportedBytes = heartBuffer.size),
        )

        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackCrcFailure, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
    }

    @Test
    fun `no data header advances without acking`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))

        writer.sent.clear()
        transfer.handle(cmd = 0x06, payload = byteArrayOf(0x00))
        assertEquals(1, writer.sent.size)
        assertArrayEquals(allQuery, writer.sent[0])
    }

    @Test
    fun `error frame advances and unsupported type is not requested again`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))

        writer.sent.clear()
        transfer.handle(cmd = 0x06, payload = byteArrayOf(0xfc.toByte()))
        assertEquals(1, writer.sent.size)
        assertArrayEquals(allQuery, writer.sent[0])

        transfer.handle(cmd = 0x09, payload = byteArrayOf(0xfc.toByte()))
        writer.sent.clear()
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        assertTrue(writer.sent.isEmpty())
    }

    @Test
    fun `late terminal from skipped type causes only a bounded retry`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val allBuffer = ByteArray(20) { it.toByte() }

        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        transfer.handle(cmd = 0x06, payload = byteArrayOf(0xfc.toByte()))
        transfer.handle(cmd = 0x09, payload = header(records = 1, packets = 2, bytes = allBuffer.size))
        transfer.handle(cmd = 0x18, payload = allBuffer)
        writer.sent.clear()

        val events = transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer))

        assertTrue(events.isEmpty())
        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackCrcFailure, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
        assertTrue(transfer.isActive)
    }

    @Test
    fun `startup requests only baseline history until capabilities arrive`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val engine = YCBTSyncEngine(writer = writer, transfer = transfer)
        engine.runStartup()

        val requested = mutableListOf<Int>()
        repeat(4) {
            val query = writer.sent.lastOrNull { it.size == 2 && it[0] == 0x05.toByte() }
            if (query == null) return@repeat
            requested.add(query[1].toInt() and 0xFF)
            transfer.handle(cmd = query[1].toInt() and 0xFF, payload = byteArrayOf(0x00))
        }
        assertEquals(listOf(0x02, 0x04, 0x06, 0x09), requested)
    }

    @Test
    fun `sync vitals history uses heart and combined records`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val engine = YCBTSyncEngine(writer = writer, transfer = transfer)
        engine.syncVitalsHistory()

        val requested = mutableListOf<Int>()
        while (true) {
            val query = writer.sent.lastOrNull { it.size == 2 && it[0] == 0x05.toByte() } ?: break
            requested.add(query[1].toInt() and 0xFF)
            writer.sent.clear()
            transfer.handle(cmd = query[1].toInt() and 0xFF, payload = byteArrayOf(0x00))
        }
        assertEquals(listOf(0x06, 0x09), requested)
    }

    @Test
    fun `sync history reruns the full catalog`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val engine = YCBTSyncEngine(writer = writer, transfer = transfer)
        engine.refresh()

        assertEquals(2, writer.sent.size)
        assertArrayEquals(byteArrayOf(0x03, 0x09, 0x01, 0x00, 0x02), writer.sent[0])
        assertArrayEquals(byteArrayOf(0x05, 0x02), writer.sent[1])
    }

    @Test
    fun `start is ignored while a transfer is in flight`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        assertTrue(transfer.isActive)

        writer.sent.clear()
        transfer.start(types = listOf(YCBTHistoryType.SLEEP))
        assertTrue(writer.sent.isEmpty())

        transfer.handle(cmd = 0x15, payload = heartBuffer)
        val done = transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer))
        assertEquals(listOf(71.0, 66.0), heartRates(done))
        assertEquals(2, writer.sent.size)
        assertArrayEquals(ackAccepted, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
    }

    @Test
    fun `append preserves the active transfer and adds new types once`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)

        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        writer.sent.clear()
        transfer.append(
            listOf(
                YCBTHistoryType.HEART,
                YCBTHistoryType.ALL,
                YCBTHistoryType.SLEEP,
                YCBTHistoryType.SLEEP,
            ),
        )
        assertTrue(writer.sent.isEmpty())

        transfer.handle(cmd = 0x06, payload = byteArrayOf(0x00))
        assertEquals(listOf(0x09, 0x04), drainNoData(writer, transfer))
    }

    @Test
    fun `append while idle starts the added history`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)

        transfer.append(listOf(YCBTHistoryType.SLEEP))

        assertArrayEquals(byteArrayOf(0x05, 0x04), writer.sent.single())
        assertTrue(transfer.isActive)
    }

    @Test
    fun `frames while idle are ignored`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        assertTrue(transfer.handle(cmd = 0x15, payload = heartBuffer).isEmpty())
        assertTrue(transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = byteArrayOf())).isEmpty())
        assertTrue(writer.sent.isEmpty())
    }

    @Test
    fun `duplicate final terminal after completion is ignored`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)
        val done = terminal(packets = 1, buffer = heartBuffer)

        transfer.start(types = listOf(YCBTHistoryType.HEART))
        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)
        transfer.handle(cmd = 0x80, payload = done)

        writer.sent.clear()
        assertTrue(transfer.handle(cmd = 0x80, payload = done).isEmpty())
        assertTrue(writer.sent.isEmpty())
        assertFalse(transfer.isActive)
    }

    @Test
    fun `terminal after cancel is ignored`() {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer)

        transfer.start(types = listOf(YCBTHistoryType.HEART))
        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)
        transfer.cancel()

        writer.sent.clear()
        assertTrue(transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer)).isEmpty())
        assertTrue(writer.sent.isEmpty())
        assertFalse(transfer.isActive)
    }

    @Test
    fun `watchdog skips a stalled type and never acks`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)

        delay(300)

        assertEquals(2, writer.sent.size)
        assertArrayEquals(heartQuery, writer.sent[0])
        assertArrayEquals(allQuery, writer.sent[1])
        assertFalse(writer.sent.any { it.size >= 2 && it[0] == 0x05.toByte() && it[1] == 0x80.toByte() })
    }

    @Test
    fun `watchdog is not armed after completion`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(types = listOf(YCBTHistoryType.HEART))
        transfer.handle(cmd = 0x06, payload = header(records = 2, packets = 1, bytes = heartBuffer.size))
        transfer.handle(cmd = 0x15, payload = heartBuffer)
        transfer.handle(cmd = 0x80, payload = terminal(packets = 1, buffer = heartBuffer))

        writer.sent.clear()
        delay(300)
        assertTrue(writer.sent.isEmpty())
    }

    @Test
    fun `cancel stops the watchdog from walking the queue`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(types = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL))
        transfer.cancel()
        writer.sent.clear()

        delay(300)
        assertTrue(writer.sent.isEmpty())
        assertFalse(transfer.isActive)
    }

    @Test
    fun `final watchdog completion is emitted through the out of band event sink`() = runBlocking {
        val writer = FakeWriter()
        val emitted = mutableListOf<RingDecodedEvent>()
        val transfer = YCBTHistoryTransfer(
            writer = writer,
            inactivitySeconds = 0.05,
            absoluteCapSeconds = 0.1,
            onOutOfBandEvents = { emitted.addAll(it) },
        )

        transfer.start(types = listOf(YCBTHistoryType.HEART))
        delay(200)

        assertEquals(listOf(RingDecodedEvent.HistorySyncFinished), emitted)
        assertFalse(transfer.isActive)
    }

    @Test
    fun `syncSleepNow querySleep and syncVitalsHistory do not emit HistorySyncFinished`() = runBlocking {
        val emitted = mutableListOf<RingDecodedEvent>()
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(
            writer = writer,
            inactivitySeconds = 0.05,
            absoluteCapSeconds = 0.1,
            onOutOfBandEvents = { emitted.addAll(it) },
        )
        val engine = YCBTSyncEngine(writer = writer, transfer = transfer)

        // Sleep-only sync draining normally via no-data header must not stamp lastFullSyncAt.
        engine.syncSleepNow()
        val drainEvents = mutableListOf<RingDecodedEvent>()
        while (true) {
            val query = writer.sent.lastOrNull { it.size == 2 && it[0] == 0x05.toByte() } ?: break
            writer.sent.clear()
            drainEvents += transfer.handle(cmd = query[1].toInt() and 0xFF, payload = byteArrayOf(0x00))
        }
        assertTrue(drainEvents.none { it is RingDecodedEvent.HistorySyncFinished })
        assertTrue(emitted.none { it is RingDecodedEvent.HistorySyncFinished })

        // querySleep timing out via watchdog must also not emit HistorySyncFinished.
        engine.querySleep()
        delay(200)
        assertFalse(transfer.isActive)
        assertTrue(emitted.none { it is RingDecodedEvent.HistorySyncFinished })

        // syncVitalsHistory draining normally must not emit HistorySyncFinished.
        engine.syncVitalsHistory()
        while (true) {
            val query = writer.sent.lastOrNull { it.size == 2 && it[0] == 0x05.toByte() } ?: break
            writer.sent.clear()
            drainEvents += transfer.handle(cmd = query[1].toInt() and 0xFF, payload = byteArrayOf(0x00))
        }
        assertTrue(drainEvents.none { it is RingDecodedEvent.HistorySyncFinished })

        // Full sync (refresh) restores HistorySyncFinished emission.
        engine.refresh()
        while (true) {
            val query = writer.sent.lastOrNull { it.size == 2 && it[0] == 0x05.toByte() } ?: break
            writer.sent.clear()
            drainEvents += transfer.handle(cmd = query[1].toInt() and 0xFF, payload = byteArrayOf(0x00))
        }
        assertEquals(listOf(RingDecodedEvent.HistorySyncFinished), drainEvents)
    }

    @Test
    fun `unanswered spo2 and temperature are skipped on later syncs until cancel`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(listOf(YCBTHistoryType.SPO2, YCBTHistoryType.TEMPERATURE))
        // Let both watchdog timeouts fire with zero replies.
        delay(250)
        assertFalse(transfer.isActive)

        writer.sent.clear()
        transfer.start(listOf(YCBTHistoryType.SPO2, YCBTHistoryType.TEMPERATURE, YCBTHistoryType.HEART))
        // Only HEART should be queried; SPO2 and TEMPERATURE were remembered as silent.
        assertEquals(1, writer.sent.size)
        assertEquals(YCBTHistoryType.HEART.queryKey, writer.sent[0][1].toInt() and 0xFF)

        // Cancel (disconnect) clears silent memory so a new link asks again.
        transfer.cancel()
        writer.sent.clear()
        transfer.start(listOf(YCBTHistoryType.SPO2))
        assertEquals(1, writer.sent.size)
        assertEquals(YCBTHistoryType.SPO2.queryKey, writer.sent[0][1].toInt() and 0xFF)
    }

    @Test
    fun `unanswered core history type is retried on next sync`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(listOf(YCBTHistoryType.HEART))
        delay(120)
        assertFalse(transfer.isActive)

        writer.sent.clear()
        transfer.start(listOf(YCBTHistoryType.HEART))
        assertEquals(1, writer.sent.size)
        assertEquals(YCBTHistoryType.HEART.queryKey, writer.sent[0][1].toInt() and 0xFF)
    }

    @Test
    fun `answered spo2 that later stalls is not marked silent`() = runBlocking {
        val writer = FakeWriter()
        val transfer = YCBTHistoryTransfer(writer = writer, inactivitySeconds = 0.05, absoluteCapSeconds = 0.2)

        transfer.start(listOf(YCBTHistoryType.SPO2))
        // Ring answers with a valid header, then stalls before terminal.
        transfer.handle(cmd = YCBTHistoryType.SPO2.queryKey, payload = header(records = 1, packets = 1, bytes = 20))
        delay(120)
        assertFalse(transfer.isActive)

        // Because it answered, SPO2 must be retried on the next sync.
        writer.sent.clear()
        transfer.start(listOf(YCBTHistoryType.SPO2))
        assertEquals(1, writer.sent.size)
        assertEquals(YCBTHistoryType.SPO2.queryKey, writer.sent[0][1].toInt() and 0xFF)
    }

    @Test
    fun `crc accepted non-empty transfer erases only after bitmap and true commit`() = runBlocking {
        val writer = FakeWriter()
        val outOfBand = mutableListOf<RingDecodedEvent>()
        val commitReady = kotlinx.coroutines.CompletableDeferred<(Boolean) -> Unit>()
        val transfer = YCBTHistoryTransfer(
            writer = writer,
            onOutOfBandEvents = { outOfBand += it },
            commitHistory = { cb -> commitReady.complete(cb) },
        )
        transfer.noteCapabilityBitmap()
        transfer.start(listOf(YCBTHistoryType.HEART))

        // Valid 6-byte HR record (ts > 0, hr = 72)
        val record = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x00, 72)
        transfer.handle(YCBTHistoryType.HEART.queryKey, header(records = 1, packets = 1, bytes = 6))
        transfer.handle(YCBTHistoryType.HEART.ackKey, record)
        transfer.handle(YCBTHealth.TERMINAL_BLOCK, terminal(packets = 1, buffer = record))

        val pendingCommit = commitReady.await()
        assertTrue(writer.sent.none { it.size >= 2 && it[1].toInt() and 0xFF == YCBTHistoryType.HEART.deleteKey })
        assertTrue(outOfBand.none { it is RingDecodedEvent.HistorySyncFinished })

        // Commit succeeds -> erase command 05 42 02 is sent.
        pendingCommit.invoke(true)
        val deleteCmd = writer.sent.lastOrNull()
        assertNotNull(deleteCmd)
        assertEquals(0x05, deleteCmd!![0].toInt() and 0xFF)
        assertEquals(YCBTHistoryType.HEART.deleteKey, deleteCmd[1].toInt() and 0xFF)
        assertEquals(0x02, deleteCmd[2].toInt() and 0xFF)

        // Ring ACKs delete -> HistorySyncFinished returned by handle().
        val finished = transfer.handle(YCBTHistoryType.HEART.deleteKey!!, byteArrayOf(0x00))
        assertFalse(transfer.isActive)
        assertTrue(finished.any { it is RingDecodedEvent.HistorySyncFinished })
    }

    @Test
    fun `failed commit never sends delete`() = runBlocking {
        val writer = FakeWriter()
        val commitReady = kotlinx.coroutines.CompletableDeferred<(Boolean) -> Unit>()
        val transfer = YCBTHistoryTransfer(
            writer = writer,
            onOutOfBandEvents = {},
            commitHistory = { cb -> commitReady.complete(cb) },
        )
        transfer.noteCapabilityBitmap()
        transfer.start(listOf(YCBTHistoryType.HEART))

        val record = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x00, 72)
        transfer.handle(YCBTHistoryType.HEART.queryKey, header(records = 1, packets = 1, bytes = 6))
        transfer.handle(YCBTHistoryType.HEART.ackKey, record)
        transfer.handle(YCBTHealth.TERMINAL_BLOCK, terminal(packets = 1, buffer = record))

        commitReady.await().invoke(false)
        assertFalse(transfer.isActive)
        assertTrue(writer.sent.none { it.size >= 2 && it[1].toInt() and 0xFF == YCBTHistoryType.HEART.deleteKey })
    }

    @Test
    fun `missing capability bitmap prevents delete`() = runBlocking {
        val writer = FakeWriter()
        var commitCalled = false
        val transfer = YCBTHistoryTransfer(
            writer = writer,
            onOutOfBandEvents = {},
            commitHistory = { commitCalled = true },
        )
        transfer.start(listOf(YCBTHistoryType.HEART))

        val record = byteArrayOf(0x10, 0x20, 0x30, 0x40, 0x00, 72)
        transfer.handle(YCBTHistoryType.HEART.queryKey, header(records = 1, packets = 1, bytes = 6))
        transfer.handle(YCBTHistoryType.HEART.ackKey, record)
        transfer.handle(YCBTHealth.TERMINAL_BLOCK, terminal(packets = 1, buffer = record))

        delay(60)
        assertFalse(commitCalled)
        assertFalse(transfer.isActive)
        assertTrue(writer.sent.none { it.size >= 2 && it[1].toInt() and 0xFF == YCBTHistoryType.HEART.deleteKey })
    }
}
