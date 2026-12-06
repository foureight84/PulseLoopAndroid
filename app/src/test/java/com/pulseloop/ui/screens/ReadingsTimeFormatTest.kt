package com.pulseloop.ui.screens

import com.pulseloop.ui.viewmodels.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ReadingsTimeFormatTest {

    private val zone = ZoneId.of("UTC")

    private fun at(hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime.of(2026, 12, 2, hour, minute, second).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `hasSubMinuteReadings detects non-zero seconds or same-minute readings`() {
        assertFalse(hasSubMinuteReadings(listOf(at(15, 30, 0), at(15, 35, 0))))
        assertTrue(hasSubMinuteReadings(listOf(at(15, 30, 0), at(15, 36, 12))))
        assertTrue(hasSubMinuteReadings(listOf(at(15, 36, 0), at(15, 36, 0))))
    }

    @Test
    fun `readingTime includes seconds when enabled across Day Week and Month`() {
        val ts = at(15, 36, 42)
        assertEquals("3:36 PM", readingTime(ts, Period.DAY, showSeconds = false, zone = zone))
        assertEquals("3:36:42 PM", readingTime(ts, Period.DAY, showSeconds = true, zone = zone))
        assertEquals("Wed 2, 3:36:42 PM", readingTime(ts, Period.WEEK, showSeconds = true, zone = zone))
        assertEquals("Dec 2, 3:36:42 PM", readingTime(ts, Period.MONTH, showSeconds = true, zone = zone))
    }

    @Test
    fun `formatBucketTimeRange formats range when endEpoch is valid and falls back to start otherwise`() {
        val start = at(7, 0)
        val end = at(7, 30)
        assertEquals("7:00 AM – 7:30 AM", formatBucketTimeRange(start, end, zone))
        assertEquals("7:00 AM", formatBucketTimeRange(start, null, zone))
        assertEquals("7:00 AM", formatBucketTimeRange(start, start, zone))
        assertEquals("7:00 AM", formatBucketTimeRange(start, at(6, 30), zone))
    }
}
