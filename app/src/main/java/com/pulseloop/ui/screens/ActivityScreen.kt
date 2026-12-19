package com.pulseloop.ui.screens

import com.pulseloop.R
import com.pulseloop.util.L10n
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pulseloop.data.entity.ActivitySessionEntity
import com.pulseloop.settings.ApiKeyStore
import com.pulseloop.settings.UnitConverter
import com.pulseloop.settings.UnitSystem
import com.pulseloop.settings.StepSourcePrefs
import com.pulseloop.ui.components.ActivityMeta
import com.pulseloop.ui.components.ActivityRing
import com.pulseloop.ui.components.ActivityRings
import com.pulseloop.service.SleepFormat
import com.pulseloop.ui.theme.PulseColors
import com.pulseloop.ui.viewmodels.ActivityViewModel
import com.pulseloop.util.Formats
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar

private val weekLabels get() = java.time.DayOfWeek.entries.map {
    it.getDisplayName(java.time.format.TextStyle.NARROW_STANDALONE, java.util.Locale.getDefault()).uppercase()
}

/**
 * Activity dashboard — ported from ActivityView.swift: the daily summary card (colored stats +
 * concentric rings), "+ Record Activity" + history button, the TODAY workout list, and the
 * weekly-goal widget (progress ring + M–S day pills + tap-to-edit-goals).
 */
@Composable
fun ActivityScreen(
    navController: androidx.navigation.NavController? = null,
    viewModel: ActivityViewModel? = null,
    liveWorkout: com.pulseloop.service.LiveWorkoutManager? = null,
    // Heights of the glass top/bottom bars this screen scrolls under (0 when standalone).
    topBarPadding: androidx.compose.ui.unit.Dp = 0.dp,
    bottomBarPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val state by (viewModel?.state?.collectAsState() ?: remember { mutableStateOf(ActivityViewModel.ActivityState()) })
    val context = LocalContext.current
    // remember{}: the ApiKeyStore constructor does Keystore + encrypted-prefs I/O — far
    // too expensive to repeat on every recomposition of this state-collecting screen.
    val units = remember { ApiKeyStore(context) }.resolvedUnitSystem
    // Read the step-source preference once per composition. Cheap enough to read
    // unconditionally (plain SharedPreferences, no crypto), and re-read on every entry to
    // the screen so a toggle made in Settings is reflected on return.
    val stepSourcePrefs = remember { StepSourcePrefs(context) }
    val scope = rememberCoroutineScope()
    var pickerOpen by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var goalsOpen by remember { mutableStateOf(false) }

    // The workout foreground service is typed "health" (Android 14+), which requires holding
    // ACTIVITY_RECOGNITION or startForeground() throws — request it right before starting rather
    // than at app launch, since it's only needed for this one action.
    var pendingStart by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val activityRecognitionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingStart
        pendingStart = null
        if (granted && pending != null) {
            val (type, useGps) = pending
            scope.launch {
                liveWorkout?.start(type, useGps)
                navController?.navigate("record")
            }
        }
    }
    fun startWorkout(type: String, useGps: Boolean) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            scope.launch {
                liveWorkout?.start(type, useGps)
                navController?.navigate("record")
            }
        } else {
            pendingStart = type to useGps
            activityRecognitionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        }
    }

    val todayStart = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val todayWorkouts = state.finishedWorkouts.filter { it.startedAt >= todayStart }
    val todayIdx = ((Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1) + 6) % 7
    // recentDays is newest-first; index 0..6 = Monday..Sunday of this week's steps.
    val stepsByWeekday = weeklySteps(state, todayIdx)
    val days = weekLabels.mapIndexed { i, label ->
        WeeklyDay(label, completed = (stepsByWeekday[i] ?: 0) >= state.stepGoal, isToday = i == todayIdx)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = 16.dp + topBarPadding, bottom = 16.dp + bottomBarPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Day navigation (issue #76): the summary + RECORDS cards follow the shown day, so a
        // past day's steps/distance/calories are reachable the way Sleep already allows.
        item { ActivityDayNavHeader(state, viewModel) }

        item { DailyActivitySummaryCard(state, units) { navController?.navigate("activityTrends") { launchSingleTop = true } } }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.activity_record),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .clip(CircleShape)
                        .background(PulseColors.accent)
                        .clickable { pickerOpen = true }
                        .wrapContentHeight(),
                )
                Box(
                    Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(PulseColors.card)
                        .border(1.dp, PulseColors.borderSubtle, CircleShape)
                        .clickable { historyOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.CalendarMonth, stringResource(R.string.activity_workout_history), tint = PulseColors.textSecondary)
                }
            }
        }

        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(PulseColors.card)
                    .border(1.dp, PulseColors.borderSubtle, RoundedCornerShape(20.dp))
                    .clickable { navController?.navigate("log_past_activity") }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(PulseColors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.History, null, tint = PulseColors.accent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.activity_log_past), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary)
                    Text(stringResource(R.string.activity_log_past_desc), fontSize = 12.sp, color = PulseColors.textMuted)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = PulseColors.textMuted)
            }
        }

        item {
            Text(
                stringResource(R.string.header_today),
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 1.4.sp, color = PulseColors.textMuted,
            )
        }
        if (todayWorkouts.isEmpty()) {
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseColors.card)
                        .border(1.dp, PulseColors.borderSubtle, RoundedCornerShape(20.dp))
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.activity_no_workouts_today), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PulseColors.textPrimary)
                    Text(stringResource(R.string.activity_no_workouts_hint), fontSize = 12.sp, color = PulseColors.textMuted)
                }
            }
        } else {
            items(todayWorkouts.size) { i ->
                ActivityWorkoutRow(todayWorkouts[i], units) {
                    navController?.navigate("activity_detail/${todayWorkouts[i].id}")
                }
            }
        }

        item { WeeklyGoalCard(state, days, onTap = { goalsOpen = true }) }
        // The blocks behind today's total, each removable (issue #70). Under the summary rather
        // than beside it: it answers "why is that number wrong", which is a question you only ask
        // after reading the number.
        //
        // Hidden only when the phone is *actually supplying the shown day's steps* (review
        // item 9, PR #98). The old guard keyed on the user's preference alone, which hid the
        // card even on days whose `phoneSteps` is null — those days display the ring's total,
        // so the ring's own buckets are the right records for the number above them, and a
        // bad bucket in that total needs to be deletable. `phoneOwnsShownDay` asks the two
        // questions that actually determine it: the preference is Phone, AND the phone wrote
        // a value for this day. `state.daySummary` is already projected by the ViewModel, so
        // its `phoneSteps` field is the raw column — untouched by projection.
        //
        // On a phone-owned day the records legitimately do not sum to the header (ring
        // buckets vs. phone total), which reads as a bug rather than a detail view — hide it
        // for that case. Toggling back to Ring, or landing on a day the phone never
        // backfilled, restores the card.
        val phoneOwnsShownDay = stepSourcePrefs.preferPhone() && state.daySummary?.phoneSteps != null
        if (!phoneOwnsShownDay) {
            item {
                ActivityRecordsCard(
                    viewModel = viewModel,
                    units = units,
                    dayStart = shownDayStart(state),
                    dayLabel = shownDayLabel(state),
                )
            }
        }
        item { Spacer(Modifier.height(64.dp)) }
    }

    if (pickerOpen) {
        RecordTypePickerDialog(
            onDismiss = { pickerOpen = false },
            onStart = { type, useGps ->
                pickerOpen = false
                startWorkout(type, useGps)
            },
        )
    }
    if (historyOpen) {
        WorkoutHistoryDialog(
            sessions = state.finishedWorkouts,
            units = units,
            onDismiss = { historyOpen = false },
            onSelect = { id ->
                historyOpen = false
                navController?.navigate("activity_detail/$id")
            },
        )
    }
    if (goalsOpen && viewModel != null) {
        GoalEditorDialog(
            state = state,
            onDismiss = { goalsOpen = false },
            onSave = { steps, active, sleepMin, workouts ->
                goalsOpen = false
                scope.launch { viewModel.saveGoals(steps, active, sleepMin, workouts) }
            },
        )
    }
}

/** recentDays keyed to this week's Monday..Sunday slots (nulls before tracking started). */
private fun weeklySteps(state: ActivityViewModel.ActivityState, todayIdx: Int): Map<Int, Int> {
    val dayMs = 86_400_000L
    val todayStart = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val byDate = state.recentDays.associate { it.date to it.steps }
    return (0..todayIdx).associateWith { i ->
        byDate[todayStart - (todayIdx - i) * dayMs] ?: 0
    }
}

// ─────────────────── Day navigation (issue #76) ───────────────────

/** Local-midnight key of the day the dashboard is showing. */
private fun shownDayStart(state: ActivityViewModel.ActivityState): Long =
    if (state.shownDay != 0L) state.shownDay else com.pulseloop.util.TimeUtil.startOfTodayLocal()

/** Label for the RECORDS card's empty text: "today" as before, else the shown date. */
private fun shownDayLabel(state: ActivityViewModel.ActivityState): String {
    val today = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    return if (shownDayStart(state) == today) L10n.get(R.string.period_today).lowercase()
    else dayHeaderLabel(shownDayStart(state)).lowercase()
}

/** ‹ older · date · newer › stepper above the dashboard — the Sleep header's shape (iOS #84),
 *  minus the swipe/picker: Activity needs only to reach days the store already holds. */
@Composable
private fun ActivityDayNavHeader(state: ActivityViewModel.ActivityState, viewModel: ActivityViewModel?) {
    val shownDay = shownDayStart(state)
    val canOlder = state.dayOffset < state.maxDayOffset
    val canNewer = state.dayOffset > 0
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ActivityNavChevron(Icons.Filled.ChevronLeft, stringResource(R.string.action_previous_day), canOlder) { viewModel?.stepDay(older = true) }
        Column(
            Modifier
                .weight(1f)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                dayHeaderLabel(shownDay),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary,
            )
            val sub = dayHeaderSubLabel(shownDay)
            Text(
                sub.ifEmpty { " " },
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp, color = PulseColors.textSecondary,
            )
        }
        ActivityNavChevron(Icons.Filled.ChevronRight, stringResource(R.string.action_next_day), canNewer) { viewModel?.stepDay(older = false) }
    }
}

@Composable
private fun ActivityNavChevron(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = label,
            tint = if (enabled) PulseColors.textPrimary else PulseColors.textMuted.copy(alpha = 0.4f),
        )
    }
}

/** Same phrasing as Sleep's header: Today / Yesterday / weekday / date. */
private fun dayHeaderLabel(dayMillis: Long): String {
    val today = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val daysAgo = ((today - dayMillis) / 86_400_000L).toInt()
    val date = Instant.ofEpochMilli(dayMillis).atZone(ZoneId.systemDefault())
    return when {
        daysAgo <= 0 -> L10n.get(R.string.period_today)
        daysAgo == 1 -> L10n.get(R.string.day_yesterday)
        daysAgo < 7 -> date.format(DateTimeFormatter.ofPattern("EEEE", java.util.Locale.getDefault())).replaceFirstChar { it.titlecase() }
        date.year == java.time.Year.now().value -> date.format(com.pulseloop.util.LocaleFormats.formatter("EEEMMMd", "EEE, MMM d"))
        else -> date.format(com.pulseloop.util.LocaleFormats.formatter("yMMMd", "MMM d, yyyy"))
    }
}

/** Secondary line: an absolute date when the primary line is relative, else empty (matches SleepDayNavHeader, #152). */
internal fun dayHeaderSubLabel(
    dayMillis: Long,
    todayMillis: Long = com.pulseloop.util.TimeUtil.startOfTodayLocal(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val daysAgo = ((todayMillis - dayMillis) / 86_400_000L).toInt()
    if (daysAgo >= 7) return ""
    val date = Instant.ofEpochMilli(dayMillis).atZone(zone)
    return date.format(com.pulseloop.util.LocaleFormats.formatter("EEEMMMd", "EEE, MMM d")).uppercase(java.util.Locale.getDefault())
}

// ─────────────────── Daily summary card (stats + rings) ───────────────────

@Composable
private fun DailyActivitySummaryCard(
    state: ActivityViewModel.ActivityState,
    units: UnitSystem,
    onClick: () -> Unit = {},
) {
    val shape = RoundedCornerShape(20.dp)
    // The shown day's totals, not always-today: day navigation must move this card (issue #76).
    // No fallback to today: a day with no stored row is a day with no data, not today's (issue #101).
    // WeeklyGoalCard keeps reading state.today — a week widget is about the live week.
    val today = state.daySummary
    val distValue = today?.distanceMeters?.let { Formats.distance(UnitConverter.distance(it, units)) }
    // Read the effective calories from the ViewModel rather than the row's raw `calories`
    // column: the estimator's figure is what the Today card shows, and reading the column
    // here would surface a phone row's stale hardcoded placeholder (or a ring's pre-toggle
    // value) as if it were a real total. Same read path as TodayViewModel's, so the two
    // screens cannot disagree.
    //
    // `calories` is the day's *total* (basal + active) — what the Calories metric shows, same
    // as Today. The goal ring reads the active-only figure instead: UserGoal.calories is an
    // active-energy goal, so a ring drawn against the total would sit near full from midnight.
    val calories = state.effectiveCalories
    val activeCalories = state.effectiveActiveCalories
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row {
                SummaryMetric(stringResource(R.string.metric_steps), today?.steps?.let { Formats.count(it) } ?: "—", null, PulseColors.steps, Modifier.weight(1f))
                SummaryMetric(stringResource(R.string.metric_distance), distValue ?: "—", if (distValue != null) UnitConverter.distanceUnit(units) else null, PulseColors.distance, Modifier.weight(1f))
            }
            // The same figure the Today screen shows, not the row's raw `calories` (issue #101).
            SummaryMetric(stringResource(R.string.metric_calories), calories?.let { Formats.count(it.toInt()) } ?: "—", if (calories != null) stringResource(R.string.unit_cal) else null, PulseColors.calories)
        }
        ActivityRings(
            rings = listOf(
                ActivityRing(today?.steps?.toDouble(), state.stepGoal.toDouble(), PulseColors.steps),
                ActivityRing(today?.distanceMeters, state.distanceGoalMeters, PulseColors.distance),
                ActivityRing(activeCalories, state.caloriesGoal.toDouble(), PulseColors.calories),
            ),
            size = 112.dp,
            strokeWidth = 11.dp,
            ringSpacing = 5.dp,
        )
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, unit: String?, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            label.uppercase(),
            fontSize = 15.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp, color = color, maxLines = 1,
        )
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                value, fontSize = 32.sp, fontWeight = FontWeight.SemiBold,
                color = PulseColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (unit != null) {
                Text(unit, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PulseColors.textMuted, modifier = Modifier.padding(bottom = 5.dp))
            }
        }
    }
}

// ─────────────────── Workout row ───────────────────

/** One workout in the TODAY list / history sheet (ActivityWorkoutRow in Swift). */
@Composable
fun ActivityWorkoutRow(session: ActivitySessionEntity, units: UnitSystem, onTap: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val durationSec = session.endedAt?.let { ((it - session.startedAt) / 1000 - session.totalPauseSeconds).toInt() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .clickable(onClick = onTap)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(PulseColors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(ActivityMeta.icon(session.type), null, tint = PulseColors.accent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ActivityMeta.label(session.type),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary,
                )
                Spacer(Modifier.weight(1f))
                Text(SleepFormat.clockTime(session.startedAt), fontSize = 11.sp, color = PulseColors.textMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (durationSec != null) {
                    Text(durationLabel(durationSec), fontSize = 12.sp, color = PulseColors.textSecondary)
                }
                session.distanceMeters?.takeIf { it > 0 }?.let {
                    Text(
                        "%.2f %s".format(UnitConverter.distance(it, units), UnitConverter.distanceUnit(units)),
                        fontSize = 12.sp, color = PulseColors.textSecondary,
                    )
                }
                session.avgHeartRate?.let {
                    Text(stringResource(R.string.activity_bpm_avg, it.toInt()), fontSize = 12.sp, color = PulseColors.textSecondary)
                }
                Spacer(Modifier.weight(1f))
                if (session.useGps && session.gpsPointCount > 1) {
                    Icon(Icons.Filled.Map, null, tint = PulseColors.textMuted, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

private fun durationLabel(seconds: Int): String = Formats.durationCompact(seconds / 60)

// ─────────────────── Weekly goal widget ───────────────────

data class WeeklyDay(val label: String, val completed: Boolean, val isToday: Boolean)

@Composable
private fun WeeklyGoalCard(state: ActivityViewModel.ActivityState, days: List<WeeklyDay>, onTap: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val activeMinutes = state.today?.activeMinutes ?: 0
    val activeDayCount = days.count { it.completed }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .clickable(onClick = onTap)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            ProgressRing(
                value = activeMinutes.toDouble(),
                max = state.activeMinutesGoal.toDouble(),
                color = PulseColors.steps,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$activeMinutes", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary)
                    Text(stringResource(R.string.unit_min_caps), fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp, color = PulseColors.textMuted)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.activity_weekly_goal),
                    fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 1.4.sp, color = PulseColors.textMuted,
                )
                Text(stringResource(R.string.activity_active_days, activeDayCount), fontSize = 16.sp, color = PulseColors.textPrimary)
            }
        }
        WeeklyPillCalendar(days)
        Text(
            stringResource(R.string.activity_tap_edit_goals),
            fontSize = 10.sp, fontWeight = FontWeight.Medium,
            letterSpacing = 1.sp, color = PulseColors.textMuted,
        )
    }
}

@Composable
private fun ProgressRing(
    value: Double,
    max: Double,
    color: Color,
    size: androidx.compose.ui.unit.Dp = 84.dp,
    stroke: androidx.compose.ui.unit.Dp = 9.dp,
    center: @Composable () -> Unit,
) {
    val progress = if (max <= 0) 0f else (value / max).coerceIn(0.0, 1.0).toFloat()
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val strokePx = stroke.toPx()
            val inset = strokePx / 2
            drawArc(
                color = PulseColors.elevated,
                startAngle = 0f, sweepAngle = 360f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(this.size.width - strokePx, this.size.height - strokePx),
                style = androidx.compose.ui.graphics.drawscope.Stroke(strokePx),
            )
            drawArc(
                color = color,
                startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(this.size.width - strokePx, this.size.height - strokePx),
                style = androidx.compose.ui.graphics.drawscope.Stroke(strokePx, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
        center()
    }
}

@Composable
private fun WeeklyPillCalendar(days: List<WeeklyDay>) {
    Row(Modifier.fillMaxWidth()) {
        days.forEach { day ->
            Column(
                Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 24.dp, height = 40.dp)
                        .clip(CircleShape)
                        .background(if (day.completed) PulseColors.steps.copy(alpha = 0.22f) else PulseColors.cardSoft)
                        .border(
                            1.dp,
                            when {
                                day.completed -> PulseColors.steps.copy(alpha = 0.5f)
                                day.isToday -> PulseColors.accent.copy(alpha = 0.6f)
                                else -> PulseColors.borderSubtle
                            },
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (day.completed) "✓" else if (day.isToday) "•" else "",
                        fontSize = 10.sp, fontWeight = FontWeight.Medium,
                        color = if (day.completed) PulseColors.steps else PulseColors.textPrimary,
                    )
                }
                Text(
                    day.label,
                    fontSize = 10.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp,
                    color = if (day.isToday) PulseColors.textPrimary else PulseColors.textMuted,
                )
            }
        }
    }
}

// ─────────────────── Dialogs ───────────────────

/** Workout-type picker (RecordSelectView, condensed to a dialog). GPS toggle for outdoor types. */
@Composable
private fun RecordTypePickerDialog(onDismiss: () -> Unit, onStart: (String, Boolean) -> Unit) {
    var selected by remember { mutableStateOf("run") }
    var useGps by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.activity_record_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ActivityMeta.ORDER.forEach { type ->
                    val active = type == selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) PulseColors.accentSoft else Color.Transparent)
                            .clickable { selected = type }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(ActivityMeta.icon(type), null, tint = PulseColors.accent, modifier = Modifier.size(18.dp))
                        Column {
                            Text(ActivityMeta.label(type), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(ActivityMeta.helper(type), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (ActivityMeta.gpsCapable(selected)) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.activity_track_gps), fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(checked = useGps, onCheckedChange = { useGps = it })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(selected, useGps && ActivityMeta.gpsCapable(selected)) }) { Text(stringResource(R.string.action_start)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** All finished workouts (WorkoutHistorySheet), grouped by day with TODAY/YESTERDAY/date headers
 *  (iOS #61 ActivityView day grouping). Sessions arrive newest-first (recentFlow `startedAt DESC`),
 *  so `groupBy` keeps each day's rows newest-first and the day keys sort descending. */
@Composable
private fun WorkoutHistoryDialog(
    sessions: List<ActivitySessionEntity>,
    units: UnitSystem,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val headerFmt = remember { com.pulseloop.util.LocaleFormats.formatter("EEEEMMMd", "EEEE, MMM d") }
    val today = remember { LocalDate.now(zone) }
    val groups = remember(sessions) {
        sessions.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
            .toList().sortedByDescending { it.first }
    }
    fun header(day: LocalDate): String = when (day) {
        today -> L10n.get(R.string.header_today)
        today.minusDays(1) -> L10n.get(R.string.header_yesterday)
        // Locale.ROOT: iOS's uppercased() is locale-insensitive; a Turkish locale would turn
        // month-name i's into dotted İ otherwise.
        else -> headerFmt.format(day).uppercase(java.util.Locale.ROOT)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.activity_workout_history)) },
        text = {
            if (groups.isEmpty()) {
                Text(stringResource(R.string.activity_history_empty))
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 420.dp)) {
                    groups.forEachIndexed { index, (day, daySessions) ->
                        item(key = "header-$day") {
                            Text(
                                header(day),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 1.4.sp,
                                color = PulseColors.textMuted,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = if (index == 0) 0.dp else 8.dp),
                            )
                        }
                        items(daySessions.size, key = { daySessions[it].id }) { i ->
                            ActivityWorkoutRow(daySessions[i], units) { onSelect(daySessions[i].id) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_done)) } },
    )
}

/** Goal steppers for the fields the Android goal entity has (GoalEditorSheet, adapted). */
@Composable
private fun GoalEditorDialog(
    state: ActivityViewModel.ActivityState,
    onDismiss: () -> Unit,
    onSave: (Int, Int, Int, Int) -> Unit,
) {
    var steps by remember { mutableStateOf(state.stepGoal.toFloat()) }
    var active by remember { mutableStateOf(state.activeMinutesGoal.toFloat()) }
    var sleepH by remember { mutableStateOf(state.sleepMinutesGoal / 60f) }
    var workouts by remember { mutableStateOf(state.workoutsPerWeekGoal.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.activity_edit_goals)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalSlider(stringResource(R.string.metric_steps), Formats.count((steps / 500).toInt() * 500), steps, 2000f..20000f) { steps = it }
                GoalSlider(stringResource(R.string.goal_active_minutes), stringResource(R.string.value_min, active.toInt()), active, 10f..180f) { active = it }
                GoalSlider(stringResource(R.string.metric_sleep), stringResource(R.string.value_hours_decimal, "%.1f".format((sleepH * 2).toInt() / 2f)), sleepH, 5f..10f) { sleepH = it }
                GoalSlider(stringResource(R.string.goal_workouts_week), "${workouts.toInt()}", workouts, 1f..7f) { workouts = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave((steps / 500).toInt() * 500, active.toInt(), ((sleepH * 2).toInt() * 30), workouts.toInt())
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun GoalSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(valueText, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

/**
 * The individual activity records behind a day's total, each deletable (issue #70).
 *
 * The counterpart to the vitals READINGS list from #60, and asked for by the same reporter for the
 * same reason: a ring logs activity in intraday blocks, so a day's steps are a couple of dozen rows
 * rather than one figure, and a single block inflated by carrying the ring rather than wearing it
 * is otherwise stuck in the total for good. Deletion only, like #60 — a recorded value can be
 * removed, never edited into a different one.
 *
 * Collapsed by default and paged, because a day is a couple of dozen rows and a week is not.
 */
@Composable
private fun ActivityRecordsCard(
    viewModel: ActivityViewModel?,
    units: UnitSystem,
    dayStart: Long,
    dayLabel: String,
) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var buckets by remember(dayStart) { mutableStateOf<List<com.pulseloop.data.entity.ActivityBucketEntity>?>(null) }
    var fallbackDurationMs by remember(dayStart) { mutableStateOf<Long?>(null) }
    var pending by remember { mutableStateOf<com.pulseloop.data.entity.ActivityBucketEntity?>(null) }
    var visibleCount by remember(dayStart) { mutableStateOf(ACTIVITY_RECORDS_PAGE_SIZE) }
    val shape = RoundedCornerShape(20.dp)

    // Loaded only when opened: the list is a query per day and most visits never expand it.
    LaunchedEffect(expanded, dayStart) {
        if (expanded && buckets == null) {
            val loaded = viewModel?.bucketsForDay(dayStart) ?: emptyList()
            buckets = loaded
            if (loaded.any { it.endEpoch == null }) {
                fallbackDurationMs =
                    com.pulseloop.service.SleepTailSuggestionDetector.observedStepBucketDurationMs(loaded)
                        ?: viewModel?.observedBucketDurationMs()
            }
        }
    }

    fun timeOf(bucket: com.pulseloop.data.entity.ActivityBucketEntity): String =
        formatBucketTimeRange(bucket.startEpoch, bucket.endEpoch, fallbackDurationMs = fallbackDurationMs)

    Column(
        Modifier.fillMaxWidth().clip(shape).background(PulseColors.card).border(1.dp, PulseColors.borderSubtle, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.activity_records),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp, color = PulseColors.textMuted,
            )
            Spacer(Modifier.weight(1f))
            buckets?.let {
                Text(it.size.toString(), fontSize = 12.sp, color = PulseColors.textMuted, modifier = Modifier.padding(end = 6.dp))
            }
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) stringResource(R.string.activity_records_hide) else stringResource(R.string.activity_records_show),
                tint = PulseColors.textMuted,
                modifier = Modifier.size(20.dp),
            )
        }

        if (expanded) {
            val rows = buckets
            when {
                rows == null -> Text(
                    stringResource(R.string.status_loading),
                    fontSize = 13.sp, color = PulseColors.textMuted,
                    modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
                )
                rows.isEmpty() -> Text(
                    stringResource(R.string.activity_records_empty, dayLabel),
                    fontSize = 13.sp, color = PulseColors.textMuted,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
                else -> {
                    // Not a nested LazyColumn — this card already sits inside one.
                    rows.take(visibleCount).forEach { bucket ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                timeOf(bucket),
                                fontSize = 13.sp, color = PulseColors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                pluralStringResource(R.plurals.steps_count, bucket.steps, Formats.count(bucket.steps)),
                                fontSize = 13.sp, fontWeight = FontWeight.Medium, color = PulseColors.textPrimary,
                            )
                            if (bucket.distanceMeters > 0) {
                                Text(
                                    " · %.2f %s".format(UnitConverter.distance(bucket.distanceMeters, units), UnitConverter.distanceUnit(units)),
                                    fontSize = 11.sp, color = PulseColors.textMuted,
                                )
                            }
                            IconButton(onClick = { pending = bucket }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.activity_record_delete),
                                    tint = PulseColors.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    if (rows.size > visibleCount) {
                        TextButton(
                            onClick = { visibleCount += ACTIVITY_RECORDS_PAGE_SIZE },
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            val more = minOf(ACTIVITY_RECORDS_PAGE_SIZE, rows.size - visibleCount)
                    Text(pluralStringResource(R.plurals.detail_show_more, more, more), fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    pending?.let { bucket ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.activity_record_delete_title)) },
            text = {
                Text(
                    stringResource(R.string.activity_record_delete_body, pluralStringResource(R.plurals.steps_count, bucket.steps, Formats.count(bucket.steps)), timeOf(bucket)),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = bucket
                    pending = null
                    scope.launch { buckets = viewModel?.deleteBucket(target.startEpoch) ?: buckets }
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * Format a step bucket as `"start – end"` when the ring supplied a valid end time (issue #152)
 * or when [fallbackDurationMs] is known from other buckets on the same ring, or just `"start"`
 * when neither is available.
 */
internal fun formatBucketTimeRange(
    startEpoch: Long,
    endEpoch: Long?,
    zone: ZoneId = ZoneId.systemDefault(),
    fallbackDurationMs: Long? = null,
): String {
    val fmt = com.pulseloop.util.LocaleFormats.time()
    val start = fmt.format(Instant.ofEpochMilli(startEpoch).atZone(zone))
    val resolvedEnd = endEpoch?.takeIf { it > startEpoch }
        ?: fallbackDurationMs?.takeIf { it > 0L }?.let { startEpoch + it }
        ?: return start
    val end = fmt.format(Instant.ofEpochMilli(resolvedEnd).atZone(zone))
    return "$start – $end"
}

/** How many activity records the list shows before asking (issue #70). */
private const val ACTIVITY_RECORDS_PAGE_SIZE = 50
