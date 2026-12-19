package com.pulseloop.ui.screens

import com.pulseloop.data.entity.ActivityBucketEntity
import com.pulseloop.service.SleepTailSuggestionDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ActivityBucketFormatTest {
    private val utc = ZoneOffset.UTC

    private fun epoch(hour: Int, minute: Int, day: Int = 2): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, utc).toInstant().toEpochMilli()

    @Test
    fun formatBucketTimeRange_usesExplicitEndOverFallback() {
        val start = epoch(7, 0)
        val explicitEnd = epoch(7, 30)
        val formatted = formatBucketTimeRange(
            startEpoch = start,
            endEpoch = explicitEnd,
            fallbackDurationMs = 15 * 60_000L,
            zone = utc,
        )
        assertTrue("Expected range with separator, got: $formatted", formatted.contains("–"))
        val startOnly = formatBucketTimeRange(start, null, utc)
        val endOnly = formatBucketTimeRange(explicitEnd, null, utc)
        assertEquals("$startOnly – $endOnly", formatted)
    }

    @Test
    fun formatBucketTimeRange_usesFallbackWhenEndEpochMissing() {
        val start = epoch(7, 0)
        val formatted = formatBucketTimeRange(
            startEpoch = start,
            endEpoch = null,
            fallbackDurationMs = 30 * 60_000L,
            zone = utc,
        )
        val startOnly = formatBucketTimeRange(start, null, utc)
        val expectedEnd = formatBucketTimeRange(epoch(7, 30), null, utc)
        assertEquals("$startOnly – $expectedEnd", formatted)
    }

    @Test
    fun formatBucketTimeRange_returnsStartOnlyWhenBothEndAndFallbackMissing() {
        val start = epoch(7, 0)
        val formatted = formatBucketTimeRange(
            startEpoch = start,
            endEpoch = null,
            fallbackDurationMs = null,
            zone = utc,
        )
        assertTrue("Expected single timestamp without range separator, got: $formatted", !formatted.contains("–"))
    }

    @Test
    fun observedStepBucketDurationMs_picksModeWithDeterministicTieBreakAndFiltersInvalid() {
        val day = epoch(0, 0)
        val buckets = listOf(
            ActivityBucketEntity(startEpoch = epoch(1, 0), date = day, endEpoch = epoch(1, 15)),
            ActivityBucketEntity(startEpoch = epoch(2, 0), date = day, endEpoch = epoch(2, 30)),
            ActivityBucketEntity(startEpoch = epoch(3, 0), date = day, endEpoch = epoch(3, 30)),
            ActivityBucketEntity(startEpoch = epoch(4, 0), date = day, endEpoch = null),
            // > 60 min ignored
            ActivityBucketEntity(startEpoch = epoch(5, 0), date = day, endEpoch = epoch(6, 30)),
            // <= 0 ignored
            ActivityBucketEntity(startEpoch = epoch(7, 0), date = day, endEpoch = epoch(7, 0)),
        )
        assertEquals(30 * 60_000L, SleepTailSuggestionDetector.observedStepBucketDurationMs(buckets))

        // Tie between 15m and 30m picks shorter (15m)
        val tied = listOf(
            ActivityBucketEntity(startEpoch = epoch(1, 0), date = day, endEpoch = epoch(1, 30)),
            ActivityBucketEntity(startEpoch = epoch(2, 0), date = day, endEpoch = epoch(2, 15)),
        )
        assertEquals(15 * 60_000L, SleepTailSuggestionDetector.observedStepBucketDurationMs(tied))

        // None with valid endEpoch returns null
        val legacyOnly = listOf(
            ActivityBucketEntity(startEpoch = epoch(8, 0), date = day, endEpoch = null),
        )
        assertNull(SleepTailSuggestionDetector.observedStepBucketDurationMs(legacyOnly))
    }

    @Test
    fun dayHeaderSubLabel_showsDateForRecentDaysAndEmptyAtSevenDays() {
        val today = epoch(0, 0, day = 10)
        val dayMs = 86_400_000L
        assertTrue(dayHeaderSubLabel(today, todayMillis = today, zone = utc).isNotEmpty())
        assertTrue(dayHeaderSubLabel(today - dayMs, todayMillis = today, zone = utc).isNotEmpty())
        assertTrue(dayHeaderSubLabel(today - 4 * dayMs, todayMillis = today, zone = utc).isNotEmpty())
        assertEquals("", dayHeaderSubLabel(today - 7 * dayMs, todayMillis = today, zone = utc))
    }
}
