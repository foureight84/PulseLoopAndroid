package com.pulseloop.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Offline vitals history (0x55 advanced sensor, 0x40 oxygen), byte layout from the vendor
 * SDK parser in JRing 2.1.4 (`BluetoothLeService` "55"/"40" branches).
 */
class JringOfflineHistoryTest {
    private val decoder = RingDecoder()
    private val base = 1_767_225_600L // 2026-01-01T00:00:00Z

    private fun packet(opcode: Int, fill: (ByteArray) -> Unit): ByteArray {
        val b = ByteArray(20)
        b[0] = opcode.toByte()
        for (i in 0 until 4) b[1 + i] = ((base shr (8 * i)) and 0xFF).toByte()
        fill(b)
        return b
    }

    @Test
    fun `0x55 carries three 15-minute records of BP stress sugar HRV`() {
        val events = decoder.decode(packet(0x55) { b ->
            // rec0: 112/71 stress 30 sugar 5.4 HRV 45; rec1: all zero (unmeasured);
            // rec2: 118/74 stress 0 sugar 0 HRV 52
            listOf(112, 71, 30, 54, 45).forEachIndexed { i, v -> b[5 + i] = v.toByte() }
            listOf(118, 74, 0, 0, 52).forEachIndexed { i, v -> b[15 + i] = v.toByte() }
        }).filterIsInstance<RingDecodedEvent.HistoryMeasurement>()

        assertEquals(8, events.size)
        val sys = events.filter { it.kind_field == MeasurementKind.BLOOD_PRESSURE_SYSTOLIC }
        assertEquals(listOf(112.0, 118.0), sys.map { it.value })
        assertEquals(Instant.ofEpochSecond(base), sys[0]._timestamp)
        assertEquals(Instant.ofEpochSecond(base + 1800), sys[1]._timestamp)
        val sugar = events.single { it.kind_field == MeasurementKind.BLOOD_SUGAR }
        assertEquals(5.4 * 18.016, sugar.value, 0.001)
        assertTrue(events.none { it._timestamp == Instant.ofEpochSecond(base + 900) })
    }

    @Test
    fun `0x40 carries fifteen one-minute SpO2 samples`() {
        val events = decoder.decode(packet(0x40) { b ->
            b[5] = 99; b[6] = 0; b[7] = 97
        }).filterIsInstance<RingDecodedEvent.HistoryMeasurement>()

        assertEquals(2, events.size)
        assertEquals(99.0, events[0].value, 0.0)
        assertEquals(Instant.ofEpochSecond(base + 120), events[1]._timestamp)
    }
}
