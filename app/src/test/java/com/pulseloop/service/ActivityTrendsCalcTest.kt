package com.pulseloop.service

import com.pulseloop.data.entity.ActivityDailyEntity
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ActivityTrendsCalcTest {

    private fun row(day: LocalDate, steps: Int, phoneSteps: Int? = null, distanceMeters: Double = 0.0): ActivityDailyEntity =
        ActivityDailyEntity(
            date = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            steps = steps,
            phoneSteps = phoneSteps,
            distanceMeters = distanceMeters,
        )

    @Test
    fun `year period divides current in-progress month by elapsed days instead of full month`() {
        val today = LocalDate.of(2026, 12, 6) // 6 elapsed days in Dec 2026
        val rows = listOf(
            row(LocalDate.of(2026, 12, 1), steps = 6000),
            row(LocalDate.of(2026, 12, 2), steps = 6000),
            // 12,000 total / 6 elapsed days = 2,000/day (not 12,000 / 31 = 387)
            row(LocalDate.of(2026, 11, 1), steps = 30000),
            // 30,000 / 30 days in Nov = 1,000/day
        )

        val buckets = ActivityTrendsCalc.stepBuckets(rows, TrendsPeriod.YEAR, preferPhone = false, today = today, zone = ZoneOffset.UTC)
        assertEquals(12, buckets.size)
        assertEquals(1000.0, buckets[10].value, 0.01) // Nov 2026
        assertEquals(2000.0, buckets[11].value, 0.01) // Dec 2026
    }

    @Test
    fun `week and month scaffolds respect DisplaySteps phone preference`() {
        val today = LocalDate.of(2026, 12, 6)
        val rows = listOf(row(today, steps = 3000, phoneSteps = 7500))

        val ringWeek = ActivityTrendsCalc.stepBuckets(rows, TrendsPeriod.WEEK, preferPhone = false, today = today, zone = ZoneOffset.UTC)
        assertEquals(7, ringWeek.size)
        assertEquals(3000.0, ringWeek.last().value, 0.01)

        val phoneMonth = ActivityTrendsCalc.stepBuckets(rows, TrendsPeriod.MONTH, preferPhone = true, today = today, zone = ZoneOffset.UTC)
        assertEquals(30, phoneMonth.size)
        assertEquals(7500.0, phoneMonth.last().value, 0.01)
    }

    @Test
    fun `calorieBuckets uses effectiveActiveCalories and dailyAverage ignores zeros`() {
        val today = LocalDate.of(2026, 12, 6)
        val ms = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val ringHistoryWithPlaceholder = ActivityDailyEntity(
            date = ms,
            steps = 5000,
            calories = 200.0,
            source = "ring_history",
            estimatedActiveCalories = 320.0,
        )
        val phoneNoEstimate = ActivityDailyEntity(
            date = today.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            steps = 4000,
            calories = 160.0,
            source = "phone",
            estimatedActiveCalories = null,
        )
        val deviceReported = ActivityDailyEntity(
            date = today.minusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            steps = 6000,
            calories = 450.0,
            source = "live",
            estimatedActiveCalories = 300.0,
        )

        val buckets = ActivityTrendsCalc.calorieBuckets(
            listOf(ringHistoryWithPlaceholder, phoneNoEstimate, deviceReported),
            TrendsPeriod.WEEK,
            today = today,
            zone = ZoneOffset.UTC,
        )
        assertEquals(450.0, buckets[4].value, 0.01)
        assertEquals(0.0, buckets[5].value, 0.01)
        assertEquals(320.0, buckets[6].value, 0.01)
        assertEquals(385.0, ActivityTrendsCalc.dailyAverage(buckets)!!, 0.01)
        assertNull(ActivityTrendsCalc.dailyAverage(listOf(TrendBucket(today, 0.0))))
    }
}
