package com.pulseloop.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.pulseloop.R
import com.pulseloop.service.ActivityTrendsCalc
import com.pulseloop.service.TrendBucket
import com.pulseloop.service.TrendsPeriod
import com.pulseloop.settings.ApiKeyStore
import com.pulseloop.settings.StepSourcePrefs
import com.pulseloop.settings.UnitConverter
import com.pulseloop.ui.theme.PulseColors
import com.pulseloop.ui.viewmodels.ActivityViewModel
import com.pulseloop.util.Formats
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Tap-through trends screen for the daily activity summary card (ported from iOS PR #79
 * `ActivityTrendsView.swift`). Shows Week / Month / Year histograms for Steps, Distance, and Calories.
 */
@Composable
fun ActivityTrendsScreen(
    navController: NavController,
    viewModel: ActivityViewModel,
    topBarPadding: Dp = 0.dp,
    bottomBarPadding: Dp = 0.dp,
) {
    val state by viewModel.state.collectAsState()
    val rows by viewModel.trendsDays.collectAsState(initial = emptyList())
    val context = LocalContext.current
    val units = remember { ApiKeyStore(context) }.resolvedUnitSystem
    val stepPrefs = remember { StepSourcePrefs(context) }
    val preferPhone by stepPrefs.preferPhoneFlow().collectAsState(initial = stepPrefs.preferPhone())
    var period by remember { mutableStateOf(TrendsPeriod.WEEK) }
    val today = LocalDate.now()

    val distUnit = UnitConverter.distanceUnit(units)
    val stepBuckets = remember(rows, period, preferPhone, today) {
        ActivityTrendsCalc.stepBuckets(rows, period, preferPhone, today)
    }
    val distBucketsMeters = remember(rows, period, today) {
        ActivityTrendsCalc.distanceBuckets(rows, period, today)
    }
    val distBuckets = remember(distBucketsMeters, units) {
        distBucketsMeters.map { it.copy(value = UnitConverter.distance(it.value, units)) }
    }
    val calBuckets = remember(rows, period, today) {
        ActivityTrendsCalc.calorieBuckets(rows, period, today)
    }

    val stepGoal = state.stepGoal.toDouble()
    val distGoal = UnitConverter.distance(state.distanceGoalMeters, units)
    val calGoal = state.caloriesGoal.toDouble()

    Column(
        Modifier
            .fillMaxSize()
            .background(PulseColors.background)
            .padding(top = topBarPadding),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = PulseColors.textPrimary,
                )
            }
            Text(
                stringResource(R.string.activity_trends_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = PulseColors.textPrimary,
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = bottomBarPadding + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val options = listOf(
                    TrendsPeriod.WEEK to stringResource(R.string.trends_period_week),
                    TrendsPeriod.MONTH to stringResource(R.string.trends_period_month),
                    TrendsPeriod.YEAR to stringResource(R.string.trends_period_year),
                )
                options.forEachIndexed { idx, (p, label) ->
                    SegmentedButton(
                        selected = period == p,
                        onClick = { period = p },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size),
                    ) {
                        Text(label)
                    }
                }
            }

            val stepAvg = ActivityTrendsCalc.dailyAverage(stepBuckets)
            TrendHistogramCard(
                title = stringResource(R.string.metric_steps),
                average = stepAvg?.let {
                    stringResource(R.string.trends_steps_per_day, Formats.count(it.roundToInt()))
                } ?: "—",
                color = PulseColors.steps,
                buckets = stepBuckets,
                goal = stepGoal.takeIf { it > 0 },
                goalLabel = if (stepGoal > 0) stringResource(R.string.trends_goal_steps, Formats.count(stepGoal.roundToInt())) else null,
            )

            val distAvg = ActivityTrendsCalc.dailyAverage(distBuckets)
            TrendHistogramCard(
                title = stringResource(R.string.metric_distance),
                average = distAvg?.let {
                    stringResource(R.string.trends_distance_per_day, Formats.distance(it), distUnit)
                } ?: "—",
                color = PulseColors.distance,
                buckets = distBuckets,
                goal = distGoal.takeIf { it > 0 },
                goalLabel = if (distGoal > 0) stringResource(R.string.trends_goal_distance, Formats.distance(distGoal), distUnit) else null,
            )

            val calAvg = ActivityTrendsCalc.dailyAverage(calBuckets)
            TrendHistogramCard(
                title = stringResource(R.string.metric_calories),
                average = calAvg?.let {
                    stringResource(R.string.trends_calories_per_day, Formats.count(it.roundToInt()))
                } ?: "—",
                color = PulseColors.calories,
                buckets = calBuckets,
                goal = calGoal.takeIf { it > 0 },
                goalLabel = if (calGoal > 0) stringResource(R.string.trends_goal_calories, Formats.count(calGoal.roundToInt())) else null,
            )

            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(PulseColors.card)
                    .border(1.dp, PulseColors.borderSubtle, shape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.trends_what_this_means),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    color = PulseColors.textMuted,
                )
                Text(
                    stringResource(R.string.trends_explainer_body),
                    fontSize = 13.sp,
                    color = PulseColors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun TrendHistogramCard(
    title: String,
    average: String,
    color: Color,
    buckets: List<TrendBucket>,
    goal: Double?,
    goalLabel: String?,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary)
                Text(average, fontSize = 13.sp, color = PulseColors.textSecondary)
            }
            if (goalLabel != null) {
                Text(goalLabel, fontSize = 11.sp, color = PulseColors.textMuted)
            }
        }

        val maxVal = max(buckets.maxOfOrNull { it.value } ?: 0.0, goal ?: 0.0).coerceAtLeast(1.0)
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val n = buckets.size.coerceAtLeast(1)
            val gap = (size.width / n) * 0.25f
            val barWidth = ((size.width / n) - gap).coerceAtLeast(2f)
            buckets.forEachIndexed { idx, bucket ->
                val frac = (bucket.value / maxVal).toFloat().coerceIn(0f, 1f)
                val barHeight = max(if (bucket.value > 0) 4f else 0f, size.height * frac)
                val x = idx * (barWidth + gap) + gap / 2f
                val y = size.height - barHeight
                if (barHeight > 0f) {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4f, 4f),
                    )
                }
            }
            if (goal != null && goal > 0.0) {
                val goalY = (size.height * (1f - (goal / maxVal).toFloat().coerceIn(0f, 1f)))
                    .coerceIn(1f, max(1f, size.height - 1f))
                drawLine(
                    color = color.copy(alpha = 0.65f),
                    start = Offset(0f, goalY),
                    end = Offset(size.width, goalY),
                    strokeWidth = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                )
            }
        }
    }
}
