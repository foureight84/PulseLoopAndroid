package com.pulseloop.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jring measurement-frequency parity with iOS: the 0x19 background-monitoring command's
 * byte [6] is the all-day HR cadence, driven by the user's MeasurementSettings instead of
 * the previously hard-coded 30 minutes. Pure — a recording writer captures the commands,
 * so no hardware is needed to verify the cadence byte.
 */
class JringMeasurementSettingsTest {

    private class RecordingWriter : RingCommandWriter {
        val commands = mutableListOf<ByteArray>()
        override fun enqueue(command: ByteArray) { commands.add(command) }
    }

    private fun engine(writer: RecordingWriter) =
        JringSyncEngine(writer, historySync = JringHistorySync(writer, settleMs = 10, stallMs = 10))

    private fun autoHr(writer: RecordingWriter) =
        writer.commands.filter { it[0] == 0x19.toByte() }

    @Test
    fun `startup arms background logging at the configured cadence`() {
        val writer = RecordingWriter()
        val engine = engine(writer)
        engine.setMeasurementSettings(MeasurementSettings(
            hrEnabled = true, hrIntervalMinutes = 15,
            spo2Enabled = true, stressEnabled = true, hrvEnabled = true, temperatureEnabled = true,
        ))
        engine.runStartup()

        val cmd = autoHr(writer).single()
        assertEquals(0x01.toByte(), cmd[5])   // enabled
        assertEquals(15.toByte(), cmd[6])     // configured cadence, not the old hard-coded 30
    }

    @Test
    fun `startup with no persisted config keeps the vendor 30-minute default`() {
        val writer = RecordingWriter()
        val engine = engine(writer)
        engine.setMeasurementSettings(null)
        engine.runStartup()

        val cmd = autoHr(writer).single()
        assertEquals(0x01.toByte(), cmd[5])
        assertEquals(30.toByte(), cmd[6])
    }

    @Test
    fun `apply pushes the new cadence immediately, including disabling`() {
        val writer = RecordingWriter()
        val engine = engine(writer)
        engine.applyMeasurementSettings(MeasurementSettings(
            hrEnabled = false, hrIntervalMinutes = 45,
            spo2Enabled = true, stressEnabled = true, hrvEnabled = true, temperatureEnabled = true,
        ))

        val cmd = autoHr(writer).single()
        assertEquals(0x00.toByte(), cmd[5])   // disabled
        assertEquals(45.toByte(), cmd[6])
    }

    @Test
    fun `stopping live HR restores the configured cadence`() {
        val writer = RecordingWriter()
        val engine = engine(writer)
        engine.setMeasurementSettings(MeasurementSettings(
            hrEnabled = true, hrIntervalMinutes = 60,
            spo2Enabled = true, stressEnabled = true, hrvEnabled = true, temperatureEnabled = true,
        ))
        engine.stopHeartRate()

        assertTrue(writer.commands.any { it[0] == 0x15.toByte() })  // HR stop went out first
        val cmd = autoHr(writer).single()
        assertEquals(60.toByte(), cmd[6])
    }
}
