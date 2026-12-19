package com.pulseloop.service

import com.pulseloop.data.DisplaySteps
import com.pulseloop.data.entity.ActivityDailyEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class TrendsPeriod { WEEK, MONTH, YEAR }

data class TrendBucket(
    val date: LocalDate,
    val value: Double,
    val label: String = "",
)

/**
 * Pure bucket & range calculation for Activity Trends (ported from iOS PR #79 `ActivityTrendsView.swift`).
 *
 * - `WEEK`: rolling last 7 days ending `today`.
 * - `MONTH`: rolling last 30 days ending `today`.
 * - `YEAR`: rolling last 12 calendar months ending `today`'s month; each bar is that month's
 *   **per-day average** so every bar is comparable to the daily goal line, and the in-progress
 *   current month divides by elapsed days (`today.dayOfMonth`) rather than the full 30/31.
 */
object ActivityTrendsCalc {

    fun stepBuckets(
        rows: List<ActivityDailyEntity>,
        period: TrendsPeriod,
        preferPhone: Boolean,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TrendBucket> = buildBuckets(rows, period, today, zone) { row ->
        (DisplaySteps.count(row, preferPhone) ?: 0).toDouble()
    }

    fun distanceBuckets(
        rows: List<ActivityDailyEntity>,
        period: TrendsPeriod,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TrendBucket> = buildBuckets(rows, period, today, zone) { row ->
        row.distanceMeters
    }

    fun calorieBuckets(
        rows: List<ActivityDailyEntity>,
        period: TrendsPeriod,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<TrendBucket> = buildBuckets(rows, period, today, zone) { row ->
        DailyCalorieEstimator.effectiveActiveCalories(row) ?: 0.0
    }

    fun dailyAverage(buckets: List<TrendBucket>): Double? {
        val nonZero = buckets.filter { it.value > 0.0 }
        if (nonZero.isEmpty()) return null
        return nonZero.sumOf { it.value } / nonZero.size
    }

    private inline fun buildBuckets(
        rows: List<ActivityDailyEntity>,
        period: TrendsPeriod,
        today: LocalDate,
        zone: ZoneId,
        valueOf: (ActivityDailyEntity) -> Double,
    ): List<TrendBucket> {
        val byDay = HashMap<LocalDate, Double>()
        for (row in rows) {
            val day = Instant.ofEpochMilli(row.date).atZone(zone).toLocalDate()
            byDay[day] = (byDay[day] ?: 0.0) + valueOf(row)
        }
        return when (period) {
            TrendsPeriod.WEEK -> (6 downTo 0).map { offset ->
                val d = today.minusDays(offset.toLong())
                TrendBucket(date = d, value = byDay[d] ?: 0.0)
            }
            TrendsPeriod.MONTH -> (29 downTo 0).map { offset ->
                val d = today.minusDays(offset.toLong())
                TrendBucket(date = d, value = byDay[d] ?: 0.0)
            }
            TrendsPeriod.YEAR -> {
                val totalsByMonth = HashMap<YearMonth, Double>()
                for ((day, value) in byDay) {
                    val ym = YearMonth.from(day)
                    totalsByMonth[ym] = (totalsByMonth[ym] ?: 0.0) + value
                }
                val currentMonth = YearMonth.from(today)
                (11 downTo 0).map { offset ->
                    val ym = currentMonth.minusMonths(offset.toLong())
                    val days = if (ym == currentMonth) today.dayOfMonth else ym.lengthOfMonth()
                    val perDay = if (days > 0) (totalsByMonth[ym] ?: 0.0) / days.toDouble() else 0.0
                    TrendBucket(date = ym.atDay(1), value = perDay)
                }
            }
        }
    }
}
