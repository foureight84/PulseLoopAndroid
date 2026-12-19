package com.pulseloop.ui.screens

import com.pulseloop.R
import com.pulseloop.util.L10n
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulseloop.data.entity.SleepSessionEntity
import com.pulseloop.data.entity.SleepStageBlockEntity
import com.pulseloop.ring.SleepStage
import androidx.compose.ui.graphics.drawscope.clipRect
import com.pulseloop.service.SleepBar
import com.pulseloop.service.SleepFormat
import com.pulseloop.service.SleepInsights
import com.pulseloop.service.SleepQualityLabel
import com.pulseloop.service.SleepRangeKey
import com.pulseloop.service.spanMinutes
import com.pulseloop.ui.components.CoachMessageCard
import com.pulseloop.ui.theme.PulseColors
import com.pulseloop.ui.viewmodels.SleepViewModel
import kotlin.math.roundToInt

/**
 * Sleep dashboard — ported from SleepView.swift (+ DesignSystem sleep components):
 * Day/Week/Month/Year range selector, LAST SLEEP hero (duration + score + rating word),
 * the stage-architecture hypnogram (Day) or nightly-duration histogram (aggregates),
 * three stage-duration cards, and the coach card with follow-up chips.
 */
@Composable
fun SleepScreen(
    navController: androidx.navigation.NavController? = null,
    viewModel: SleepViewModel? = null,
    // Invoked once when the screen opens: triggers a dedicated on-demand sleep sync (QRing
    // parity) so opening this screen actively pulls last night's sleep instead of relying on
    // the background full-sync's SLEEP stage. No-op when disconnected / unsupported.
    onOpen: () -> Unit = {},
    // Heights of the glass top/bottom bars this screen scrolls under (0 when standalone).
    topBarPadding: androidx.compose.ui.unit.Dp = 0.dp,
    bottomBarPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    LaunchedEffect(Unit) {
        viewModel?.refreshReferenceNight()
        onOpen()
    }
    val state by (viewModel?.state?.collectAsState() ?: remember { mutableStateOf(SleepViewModel.SleepState()) })
    var confirmingTail by remember { mutableStateOf<com.pulseloop.service.SleepTailSuggestion?>(null) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = 16.dp + topBarPadding, bottom = 16.dp + bottomBarPadding,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SleepRangeSelector(state.range) { viewModel?.setRange(it) }
        }
        if (state.range == SleepRangeKey.DAY) dayItems(state, navController, viewModel, onExtendTail = { confirmingTail = it })
        else aggregateItems(state, navController)
        item { Spacer(Modifier.height(64.dp)) }
    }

    confirmingTail?.let { suggestion ->
        SleepRecordEditDialog(
            run = suggestion.run,
            limits = remember(suggestion) {
                com.pulseloop.service.recordEditLimits(
                    run = suggestion.run,
                    previous = suggestion.previousRun,
                    next = null,
                    wakingDay = suggestion.sessionDate,
                )
            },
            initialEndAt = suggestion.suggestedEndAt,
            onDismiss = { confirmingTail = null },
            onSave = { newStart, newEnd ->
                confirmingTail = null
                scope.launch {
                    val updated = viewModel?.editSleepRecord(
                        suggestion.sessionId,
                        suggestion.run.recordStartAt,
                        newStart,
                        newEnd,
                    ) ?: false
                    if (!updated) {
                        android.widget.Toast.makeText(
                            context,
                            context.getString(R.string.sleep_update_failed),
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
    }
}

// ─────────────────────────── Day view ───────────────────────────

private fun androidx.compose.foundation.lazy.LazyListScope.dayItems(
    state: SleepViewModel.SleepState,
    navController: androidx.navigation.NavController?,
    viewModel: SleepViewModel?,
    onExtendTail: (com.pulseloop.service.SleepTailSuggestion) -> Unit = {},
) {
    // Date stepper: ‹ older · date · newer › (iOS #84).
    item { SleepDayNavHeader(state, viewModel) }

    val sessions = state.daySessions
    when {
        sessions.isEmpty() -> {
            val noData = SleepInsights.noDataState(SleepRangeKey.DAY)
            item { SleepHeroCard(label = noData.label, value = noData.value, support = noData.support, score = null, scoreLabel = null, noData = true) }
            item {
                VisualizationCard(eyebrow = stringResource(R.string.sleep_stages), title = stringResource(R.string.sleep_architecture), legend = false) {
                    Column(
                        Modifier.fillMaxWidth().height(180.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.sleep_none_recorded), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PulseColors.textPrimary)
                        Text(
                            stringResource(R.string.sleep_none_recorded_hint),
                            fontSize = 12.sp, color = PulseColors.textMuted,
                        )
                    }
                }
            }
            item { SleepStageSummaryCards(deep = "—", light = "—", awake = "—") }
        }
        // Single session: render exactly as before, no carousel chrome.
        sessions.size == 1 -> sessionPageItems(
            session = sessions[0],
            blocks = state.dayBlocks[sessions[0].id] ?: emptyList(),
            viewModel = viewModel,
            tailSuggestion = state.tailSuggestion,
            bedtimeEndAt = state.bedtimeEndBySession[sessions[0].id],
            onExtendTail = onExtendTail,
        )
        // Multiple sessions (night + naps): horizontal paged carousel with dot indicators.
        else -> item {
            SleepCarousel(
                sessions = sessions,
                blocksBySession = state.dayBlocks,
                viewModel = viewModel,
                tailSuggestion = state.tailSuggestion,
                bedtimeEndBySession = state.bedtimeEndBySession,
                onExtendTail = onExtendTail,
            )
        }
    }

    item {
        val summary = state.daySummary
        val fallback = state.coach
        CoachMessageCard(
            headline = summary?.title ?: fallback?.headline ?: stringResource(R.string.sleep_insights),
            body = summary?.body ?: fallback?.body ?: "",
            chips = summary?.let { parseChipsJson(it.chipsJSON) } ?: fallback?.chips ?: emptyList(),
            onTap = { navController?.navigate("coach") },
        )
    }
}

/** One session's card stack: hero + hypnogram + three stage cards. Emitted as separate LazyColumn
 *  items so a single-session day scrolls identically to the pre-carousel layout. */
private fun androidx.compose.foundation.lazy.LazyListScope.sessionPageItems(
    session: SleepSessionEntity,
    blocks: List<SleepStageBlockEntity>,
    viewModel: SleepViewModel? = null,
    tailSuggestion: com.pulseloop.service.SleepTailSuggestion? = null,
    bedtimeEndAt: Long? = null,
    onExtendTail: (com.pulseloop.service.SleepTailSuggestion) -> Unit = {},
) {
    item { SessionHero(session, blocks) }
    if (tailSuggestion?.sessionId == session.id) {
        item {
            SleepTailSuggestionCard(
                suggestion = tailSuggestion,
                onExtend = { onExtendTail(tailSuggestion) },
                onDismiss = {
                    viewModel?.dismissTailSuggestion(
                        tailSuggestion.sessionDate,
                        tailSuggestion.run.recordStartAt,
                    )
                },
            )
        }
    }
    item {
        VisualizationCard(eyebrow = stringResource(R.string.sleep_stages), title = stringResource(R.string.sleep_architecture), legend = true) {
            SleepHypnogram(blocks = remember(blocks) { com.pulseloop.service.hypnogramBlocks(blocks) }, spanMin = session.spanMinutes, startTs = session.startAt)
        }
    }
    // The individual ring records behind the merged night (issue #68). Rendered whenever
    // runs is not empty so that single-record nights can also be edited or extended over missed
    // sleep (issues #106, #103). The guard is on the `item` rather than inside it: an item that
    // emits nothing still takes its share of the list's 16 dp spacing.
    val runs = com.pulseloop.service.sleepRecordRuns(blocks)
    if (runs.isNotEmpty()) item { SleepRecordsCard(session, runs, viewModel, bedtimeEndAt) }
    item {
        val byStage = blocks.groupBy { it.stageRaw }.mapValues { (_, b) -> b.sumOf { it.durationMinutes } }
        SleepStageSummaryCards(
            deep = SleepFormat.duration(byStage["DEEP"] ?: 0),
            light = SleepFormat.duration(byStage["LIGHT"] ?: 0),
            // Awake counts the between-record gaps too (issue #81) — the same minutes this page's
            // RECORDS card labels "Awake Xm between".
            awake = SleepFormat.duration(com.pulseloop.service.awakeMinutes(blocks)),
        )
    }
}

/** Hero card for one session, with its score computed from that session's own blocks. */
@Composable
private fun SessionHero(session: SleepSessionEntity, blocks: List<SleepStageBlockEntity>) {
    val score = remember(session.id, blocks) { com.pulseloop.service.SleepScore.calculate(session, blocks) }
    SleepHeroCard(
        label = stringResource(R.string.sleep_last),
        value = SleepFormat.duration(session.totalMinutes),
        support = stringResource(R.string.sleep_from_to, clockTime(session.startAt), clockTime(session.endAt)),
        score = score.score,
        scoreLabel = qualityText(score.label),
    )
}

/** Horizontal paged carousel across a day's sleep sessions, with a per-page header and dot row. */
@Composable
private fun SleepCarousel(
    sessions: List<SleepSessionEntity>,
    blocksBySession: Map<String, List<SleepStageBlockEntity>>,
    viewModel: SleepViewModel? = null,
    tailSuggestion: com.pulseloop.service.SleepTailSuggestion? = null,
    bedtimeEndBySession: Map<String, Long> = emptyMap(),
    onExtendTail: (com.pulseloop.service.SleepTailSuggestion) -> Unit = {},
) {
    // Reset to the first page whenever the day's session set changes (a different day / fewer
    // pages): keying the composable recreates the pager state.
    val sessionsKey = sessions.joinToString(",") { it.id }
    androidx.compose.runtime.key(sessionsKey) {
    val pagerState = rememberPagerState { sessions.size }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().wrapContentHeight(),
            verticalAlignment = Alignment.Top,
            pageSpacing = 12.dp,
        ) { page ->
            val s = sessions[page]
            val blocks = blocksBySession[s.id] ?: emptyList()
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(R.string.sleep_carousel_page, page + 1, sessions.size, clockTime(s.startAt), clockTime(s.endAt)).uppercase(),
                    fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 0.8.sp, color = PulseColors.textSecondary,
                )
                SessionHero(s, blocks)
                if (tailSuggestion?.sessionId == s.id) {
                    SleepTailSuggestionCard(
                        suggestion = tailSuggestion,
                        onExtend = { onExtendTail(tailSuggestion) },
                        onDismiss = {
                            viewModel?.dismissTailSuggestion(
                                tailSuggestion.sessionDate,
                                tailSuggestion.run.recordStartAt,
                            )
                        },
                    )
                }
                VisualizationCard(eyebrow = stringResource(R.string.sleep_stages), title = stringResource(R.string.sleep_architecture), legend = true) {
                    SleepHypnogram(blocks = remember(blocks) { com.pulseloop.service.hypnogramBlocks(blocks) }, spanMin = s.spanMinutes, startTs = s.startAt)
                }
                // Unlike the single-session page, shown even for a one-record session: on a
                // multi-session day a phantom (the sofa evening the merge did not join to the
                // night) is its own page, and this card is the only place to delete it (#78).
                val runs = com.pulseloop.service.sleepRecordRuns(blocks)
                if (runs.isNotEmpty()) SleepRecordsCard(s, runs, viewModel, bedtimeEndBySession[s.id])
                val byStage = blocks.groupBy { it.stageRaw }.mapValues { (_, b) -> b.sumOf { it.durationMinutes } }
                SleepStageSummaryCards(
                    deep = SleepFormat.duration(byStage["DEEP"] ?: 0),
                    light = SleepFormat.duration(byStage["LIGHT"] ?: 0),
                    awake = SleepFormat.duration(com.pulseloop.service.awakeMinutes(blocks)),
                )
            }
        }
        // Page indicator dots.
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(sessions.size) { i ->
                Box(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            if (i == pagerState.currentPage) PulseColors.accent
                            else PulseColors.textSecondary.copy(alpha = 0.3f),
                        ),
                )
            }
        }
    }
    }
}

// ─────────────────────────── Aggregate view ───────────────────────────

private fun androidx.compose.foundation.lazy.LazyListScope.aggregateItems(
    state: SleepViewModel.SleepState,
    navController: androidx.navigation.NavController?,
) {
    val valid = SleepInsights.validSessions(state.rangeSessions)
    val enough = valid.size >= 2
    val noData = SleepInsights.noDataState(state.range)
    item {
        SleepHeroCard(
            label = SleepInsights.rangeHeroLabel[state.range] ?: stringResource(R.string.metric_sleep),
            value = if (enough) SleepFormat.duration(state.avgMinutes ?: 0) else noData.value,
            support = if (state.range == SleepRangeKey.YEAR)
                pluralStringResource(R.plurals.sleep_tracked_year, valid.size, valid.size)
            else
                stringResource(R.string.sleep_tracked_of, valid.size, state.expectedNights),
            score = if (enough) state.avgScore else null,
            scoreLabel = if (enough) state.avgScore?.let { qualityText(com.pulseloop.service.SleepScore.qualityLabel(it)) } else null,
            noData = !enough,
        )
    }
    item {
        VisualizationCard(
            eyebrow = stringResource(R.string.sleep_duration),
            title = if (state.range == SleepRangeKey.YEAR) stringResource(R.string.sleep_monthly_average) else stringResource(R.string.sleep_nightly),
            legend = false,
        ) {
            SleepDurationHistogram(
                bars = state.bars,
                goalMin = state.goalMinutes,
                slim = state.range == SleepRangeKey.MONTH,
            )
        }
    }
    item {
        SleepStageSummaryCards(
            average = true,
            deep = state.stageAvg?.let { SleepFormat.duration(it.first) } ?: "—",
            light = state.stageAvg?.let { SleepFormat.duration(it.second) } ?: "—",
            awake = state.stageAvg?.let { SleepFormat.duration(it.third) } ?: "—",
        )
    }
    item {
        val summary = state.rangeSummary
        val fallback = state.aggregateCoach
        CoachMessageCard(
            headline = summary?.title ?: fallback?.headline ?: stringResource(R.string.sleep_insights),
            body = summary?.body ?: fallback?.body ?: "",
            chips = summary?.let { parseChipsJson(it.chipsJSON) } ?: fallback?.chips ?: emptyList(),
            onTap = { navController?.navigate("coach") },
        )
    }
}

// ─────────────────────────── Components ───────────────────────────

/** Capsule Day/Week/Month/Year segmented control (SleepRangeSelectorView in Swift). */
@Composable
private fun SleepRangeSelector(selection: SleepRangeKey, onSelect: (SleepRangeKey) -> Unit) {
    val options = listOf(
        SleepRangeKey.DAY to stringResource(R.string.range_day), SleepRangeKey.WEEK to stringResource(R.string.period_week),
        SleepRangeKey.MONTH to stringResource(R.string.period_month), SleepRangeKey.YEAR to stringResource(R.string.range_year),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(PulseColors.cardSoft.copy(alpha = 0.4f))
            .border(1.dp, PulseColors.borderSubtle, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (key, label) ->
            val active = selection == key
            Text(
                label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (active) PulseColors.textPrimary else PulseColors.textMuted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (active) PulseColors.accent.copy(alpha = 0.15f) else Color.Transparent)
                    .border(1.dp, if (active) PulseColors.accent.copy(alpha = 0.4f) else Color.Transparent, CircleShape)
                    .clickable { onSelect(key) }
                    .padding(vertical = 6.dp),
            )
        }
    }
}

/** LAST SLEEP hero: duration left, big purple score + rating word right (SleepHeroCardView). */
@Composable
private fun SleepHeroCard(
    label: String,
    value: String,
    support: String?,
    score: Int?,
    scoreLabel: String?,
    noData: Boolean = false,
) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(PulseColors.sleep.copy(alpha = 0.16f), PulseColors.card),
                ),
            )
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label.uppercase(),
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 1.8.sp, color = PulseColors.textMuted,
            )
            Text(
                value,
                fontSize = if (noData) 24.sp else 40.sp,
                fontWeight = FontWeight.SemiBold,
                color = PulseColors.textPrimary,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (support != null) {
                Text(support, fontSize = 14.sp, color = PulseColors.textSecondary, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                score?.toString() ?: "—",
                fontSize = 40.sp, fontWeight = FontWeight.SemiBold,
                color = PulseColors.sleep,
            )
            if (scoreLabel != null && score != null) {
                Text(scoreLabel, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = PulseColors.textPrimary)
            }
        }
    }
}

/** Card wrapper for sleep visualizations: eyebrow + title + optional stage legend. */
@Composable
private fun VisualizationCard(
    eyebrow: String,
    title: String,
    legend: Boolean,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    eyebrow.uppercase(),
                    fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 1.8.sp, color = PulseColors.textMuted,
                )
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary)
            }
            if (legend) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendItem(stringResource(R.string.stage_deep), PulseColors.stageDeep)
                LegendItem(stringResource(R.string.stage_light), PulseColors.stageLight)
                LegendItem(stringResource(R.string.stage_rem), PulseColors.stageRem)
                LegendItem(stringResource(R.string.stage_awake), PulseColors.stageAwake)
                }
            }
        }
        content()
    }
}

@Composable
private fun LegendItem(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 9.sp, color = PulseColors.textSecondary)
    }
}

/**
 * Step-style hypnogram: AWAKE/REM/LIGHT/DEEP lanes, glowing stage-colored segments,
 * dashed vertical transition connectors, time ticks below (SleepHypnogramView in Swift).
 *
 * iOS #131 port: lane labels now share the same laneFraction math as the Canvas bars
 * (single source of truth), and a press-and-hold gesture shows a stage-readout pill
 * with haptic feedback.
 */
@Composable
private fun SleepHypnogram(
    blocks: List<SleepStageBlockEntity>,
    spanMin: Int,
    startTs: Long,
    height: androidx.compose.ui.unit.Dp = 210.dp,
) {
    val lanes = listOf("AWAKE", "REM", "LIGHT", "DEEP")
    val laneFrac = mapOf("AWAKE" to 0.15f, "REM" to 0.38f, "LIGHT" to 0.62f, "DEEP" to 0.85f, "UNKNOWN" to 0.62f)
    fun stageColor(stage: String): Color = when (stage) {
        "DEEP" -> PulseColors.stageDeep
        "LIGHT" -> PulseColors.stageLight
        "REM" -> PulseColors.stageRem
        "AWAKE" -> PulseColors.stageAwake
        else -> PulseColors.stageLight
    }
    val sorted = remember(blocks) {
        blocks.filter { it.durationMinutes > 0 && it.stageRaw != "UNKNOWN" }.sortedBy { it.startMinute }
    }
    // Minutes the wearer added over time the ring missed (issue #106) have no lane — no stage was
    // measured — so they are drawn as a hatched band across the asleep lanes instead of a step, and
    // the step line simply doesn't connect into or out of them.
    fun isAdded(stage: String) = stage == SleepStage.ADDED.name
    // The x axis is wall-clock time, so it is scaled by the session's SPAN, never by its duration.
    // Since issue #63 those are different numbers — `totalMinutes` is time asleep and excludes the
    // awake stretches and the gap between a split night's two records, so scaling by it would
    // compress the plot and mislabel every tick.
    val safeTotal = if (spanMin > 0) spanMin else 1
    val ticks = listOf(0, safeTotal / 3, safeTotal * 2 / 3, safeTotal).map { offset ->
        clockTime(startTs + offset * 60_000L)
    }

    // Shared plot insets — single source of truth for labels and canvas.
    val plotInsets = androidx.compose.ui.unit.DpOffset(64.0.dp, 16.0.dp)
    val plotBottom = 16.0.dp
    val plotTrailing = 16.0.dp

    // Press-and-hold scrub state.
    var scrubBlockIndex by remember { mutableIntStateOf(-1) }
    var scrubMinute by remember { mutableIntStateOf(0) }
    var isScrubbing by remember { mutableStateOf(false) }
    var pillWidth by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current

    fun laneY(stage: String, plotHeightPx: Float) = plotHeightPx * (laneFrac[stage] ?: 0.62f)
    fun xForMinute(minute: Int, plotWidthPx: Float) =
        (minute.toFloat() / safeTotal).coerceIn(0f, 1f) * plotWidthPx

    fun minuteForX(touchX: Float, plotWidthPx: Float): Int {
        if (plotWidthPx <= 0f) return 0
        return ((touchX / plotWidthPx) * safeTotal).roundToInt().coerceIn(0, safeTotal)
    }

    fun blockIndexAtMinute(minute: Int): Int {
        if (sorted.isEmpty()) return -1
        val exact = sorted.indexOfFirst { minute in it.startMinute until (it.startMinute + it.durationMinutes) }
        if (exact >= 0) return exact
        // Snap to nearest block by interval distance.
        var best = 0
        var bestDist = Int.MAX_VALUE
        for (i in sorted.indices) {
            val b = sorted[i]
            val dist = if (minute < b.startMinute) b.startMinute - minute
                       else minute - (b.startMinute + b.durationMinutes)
            if (dist < bestDist) { bestDist = dist; best = i }
        }
        return best.coerceIn(0, sorted.lastIndex)
    }

    fun readoutText(block: SleepStageBlockEntity): String {
        val stage = when (block.stageRaw) {
            SleepStage.ADDED.name -> L10n.get(R.string.stage_added)
            "DEEP" -> L10n.get(R.string.stage_deep)
            "LIGHT" -> L10n.get(R.string.stage_light)
            "REM" -> L10n.get(R.string.stage_rem)
            "AWAKE" -> L10n.get(R.string.stage_awake)
            else -> block.stageRaw.lowercase().replaceFirstChar { it.uppercase() }
        }
        val startTime = clockTime(startTs + block.startMinute * 60_000L)
        val endTime = clockTime(startTs + (block.startMinute + block.durationMinutes) * 60_000L)
        return "$stage · $startTime – $endTime"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height - 22.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0F141F))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp)),
        ) {
            var plotWidthPx by remember { mutableFloatStateOf(0f) }
            var plotHeightPx by remember { mutableFloatStateOf(0f) }

            // Plot area, inset to clear the labels.
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(
                        start = plotInsets.x,
                        end = plotTrailing,
                        top = plotInsets.y,
                        bottom = plotBottom,
                    )
                    .onSizeChanged { size ->
                        plotWidthPx = size.width.toFloat()
                        plotHeightPx = size.height.toFloat()
                    }
                    .pointerInput(sorted, plotWidthPx) {
                        if (plotWidthPx <= 0f) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                val min = minuteForX(offset.x, plotWidthPx)
                                val idx = blockIndexAtMinute(min)
                                scrubBlockIndex = idx
                                scrubMinute = min
                                isScrubbing = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { _, dragAmount ->
                                val currentMin = minuteForX(
                                    (xForMinute(scrubMinute, plotWidthPx) + dragAmount.x),
                                    plotWidthPx,
                                )
                                scrubMinute = currentMin
                                val newIdx = blockIndexAtMinute(currentMin)
                                if (newIdx != scrubBlockIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                scrubBlockIndex = newIdx
                            },
                            onDragEnd = {
                                scrubBlockIndex = -1
                                isScrubbing = false
                            },
                            onDragCancel = {
                                scrubBlockIndex = -1
                                isScrubbing = false
                            },
                        )
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    if (sorted.isEmpty()) return@Canvas

                    // Added-by-you bands first, under everything else (issue #106): muted fill and
                    // diagonal hatching from the REM lane to the DEEP lane.
                    sorted.filter { isAdded(it.stageRaw) }.forEach { block ->
                        val startX = xForMinute(block.startMinute, size.width)
                        val endX = xForMinute(block.startMinute + block.durationMinutes, size.width)
                            .coerceAtLeast(startX + 1f)
                        val top = size.height * (laneFrac["REM"] ?: 0.38f)
                        val bottom = size.height * (laneFrac["DEEP"] ?: 0.85f)
                        drawRect(
                            color = ADDED_BAND_COLOR.copy(alpha = 0.14f),
                            topLeft = Offset(startX, top),
                            size = androidx.compose.ui.geometry.Size(endX - startX, bottom - top),
                        )
                        clipRect(left = startX, top = top, right = endX, bottom = bottom) {
                            val step = 7.dp.toPx()
                            var x = startX - (bottom - top)
                            while (x < endX) {
                                drawLine(
                                    color = ADDED_BAND_COLOR.copy(alpha = 0.45f),
                                    start = Offset(x, bottom), end = Offset(x + (bottom - top), top),
                                    strokeWidth = 1.dp.toPx(),
                                )
                                x += step
                            }
                        }
                    }

                    // Dashed vertical connectors between consecutive blocks.
                    for (i in 1 until sorted.size) {
                        val prev = sorted[i - 1]
                        val cur = sorted[i]
                        if (isAdded(prev.stageRaw) || isAdded(cur.stageRaw)) continue
                        val cx = xForMinute(cur.startMinute, size.width)
                        drawLine(
                            color = Color(0xFFD2CDFF).copy(alpha = 0.46f),
                            start = Offset(cx, laneY(prev.stageRaw, size.height)),
                            end = Offset(cx, laneY(cur.stageRaw, size.height)),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 3.dp.toPx())),
                        )
                    }
                    // Horizontal segment per block: soft halo underlay + solid line.
                    sorted.filterNot { isAdded(it.stageRaw) }.forEach { block ->
                        val y = laneY(block.stageRaw, size.height)
                        val startX = xForMinute(block.startMinute, size.width)
                        val endX = xForMinute(block.startMinute + block.durationMinutes, size.width)
                            .coerceAtLeast(startX)
                        val color = stageColor(block.stageRaw)
                        drawLine(
                            color = color.copy(alpha = 0.16f),
                            start = Offset(startX, y), end = Offset(endX, y),
                            strokeWidth = 12.dp.toPx(), cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = color,
                            start = Offset(startX, y), end = Offset(endX, y),
                            strokeWidth = 6.5.dp.toPx(), cap = StrokeCap.Round,
                        )
                    }

                    // Scrub indicator, drawn after every block so later bars can't paint over it
                    // (it used to live inside the loop, keyed off sorted.indexOf(block) — which is
                    // also O(n²) and resolves duplicate blocks to the same index).
                    if (isScrubbing && scrubBlockIndex in sorted.indices) {
                        val sx = xForMinute(scrubMinute, size.width)
                        drawLine(
                            color = Color.White.copy(alpha = 0.7f),
                            start = Offset(sx, 0f),
                            end = Offset(sx, size.height),
                            strokeWidth = 2.dp.toPx(),
                        )
                    }
                }

                // Lane labels — positioned using the same laneFraction math as the Canvas bars.
                // Held back until the plot has been measured: at plotHeightPx == 0 every label
                // resolves to the same y and they render stacked for a frame.
                if (plotHeightPx > 0f) {
                    Box(Modifier.fillMaxSize()) {
                        lanes.forEach { stage ->
                            val yFrac = laneFrac[stage] ?: 0.62f
                            val labelY = yFrac * plotHeightPx
                            Text(
                                stage,
                                fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.4.sp, color = stageColor(stage),
                                modifier = Modifier.offset {
                                    IntOffset(
                                        x = -LABEL_GUTTER_DP.dp.roundToPx(),
                                        y = (labelY - LABEL_BASELINE_NUDGE_DP.dp.toPx()).roundToInt(),
                                    )
                                },
                            )
                        }
                    }
                }

                // Stage readout pill.
                if (isScrubbing && scrubBlockIndex in sorted.indices && plotWidthPx > 0f) {
                    val block = sorted[scrubBlockIndex]
                    val yFrac = laneFrac[block.stageRaw] ?: 0.62f
                    val pillY = yFrac * plotHeightPx
                    val scrubX = xForMinute(scrubMinute, plotWidthPx)
                    Box(
                        Modifier
                            .offset {
                                // Centre on the scrub line, then clamp to both edges so the pill
                                // stays on screen at the very start and end of the night.
                                val maxX = (plotWidthPx - pillWidth).coerceAtLeast(0f)
                                IntOffset(
                                    x = (scrubX - pillWidth / 2f).coerceIn(0f, maxX).roundToInt(),
                                    y = (pillY - PILL_OFFSET_ABOVE_LANE_DP.dp.toPx()).roundToInt(),
                                )
                            }
                            .onSizeChanged { pillWidth = it.width },
                    ) {
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                readoutText(block),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
        // Time ticks.
        Row(
            Modifier.fillMaxWidth().padding(start = plotInsets.x, end = plotTrailing),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ticks.forEach { Text(it, fontSize = 10.sp, color = PulseColors.textMuted) }
        }
        if (sorted.any { isAdded(it.stageRaw) }) {
            Row(
                Modifier.padding(start = plotInsets.x),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(Modifier.size(width = 10.dp, height = 6.dp).background(ADDED_BAND_COLOR.copy(alpha = 0.45f)))
                Text(
                    stringResource(R.string.sleep_added_legend),
                    fontSize = 10.sp, color = PulseColors.textMuted,
                )
            }
        }
    }
}

/** The hatched band for minutes the wearer added over time the ring missed (issue #106): a
 *  neutral grey-violet, so it never reads as one of the four measured stage colours. */
private val ADDED_BAND_COLOR = Color(0xFF9A97B5)

/** Three side-by-side stage duration cards (SleepStageSummaryCardsView in Swift). */
@Composable
private fun SleepStageSummaryCards(average: Boolean = false, deep: String, light: String, awake: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StageStat(if (average) stringResource(R.string.stage_avg_deep) else stringResource(R.string.stage_deep), deep, PulseColors.stageDeep, Modifier.weight(1f))
        StageStat(if (average) stringResource(R.string.stage_avg_light) else stringResource(R.string.stage_light), light, PulseColors.stageLight, Modifier.weight(1f))
        StageStat(if (average) stringResource(R.string.stage_avg_awake) else stringResource(R.string.stage_awake), awake, PulseColors.stageAwake, Modifier.weight(1f))
    }
}

@Composable
private fun StageStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Text(
                label.uppercase(),
                fontSize = 10.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp, color = PulseColors.textMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            value,
            fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
            color = PulseColors.textPrimary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/**
 * Nightly-duration histogram with gradient bars, faint placeholders for untracked nights,
 * and a dashed goal line (SleepDurationHistogramChart in Swift).
 */
@Composable
private fun SleepDurationHistogram(
    bars: List<SleepBar>,
    goalMin: Int?,
    slim: Boolean,
    height: androidx.compose.ui.unit.Dp = 210.dp,
) {
    if (bars.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.sleep_no_nights_range), fontSize = 12.sp, color = PulseColors.textMuted)
        }
        return
    }
    val yMax = maxOf(bars.mapNotNull { it.durationMin }.maxOrNull() ?: 0, goalMin ?: 0)
        .let { if (it > 0) it * 1.15f else 600f }
    val labelInterval = if (bars.size > 14) maxOf(1, bars.size / 6) else 1

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(height - 24.dp)) {
            val slotW = size.width / bars.size
            val barW = if (slim) 7.dp.toPx() else (slotW * 0.7f).coerceAtMost(30.dp.toPx())
            val r = if (slim) 3.dp.toPx() else 6.dp.toPx()
            bars.forEachIndexed { i, bar ->
                val cx = slotW * i + slotW / 2
                val duration = if (bar.present) bar.durationMin else null
                val h = if (duration != null) (duration / yMax) * size.height else size.height
                val top = size.height - h
                val brush = if (duration != null) {
                    Brush.verticalGradient(listOf(Color(0xFF8B7CFF), Color(0xFF3F2DD8)), startY = top)
                } else {
                    Brush.verticalGradient(listOf(PulseColors.accent.copy(alpha = 0.05f), PulseColors.accent.copy(alpha = 0.05f)))
                }
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(cx - barW / 2, top),
                    size = androidx.compose.ui.geometry.Size(barW, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                )
            }
            if (goalMin != null && goalMin > 0) {
                val gy = size.height - (goalMin / yMax) * size.height
                drawLine(
                    color = PulseColors.textMuted.copy(alpha = 0.5f),
                    start = Offset(0f, gy), end = Offset(size.width, gy),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            bars.forEachIndexed { i, bar ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (i % labelInterval == 0) {
                        Text(bar.label, fontSize = 9.sp, color = PulseColors.textMuted, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ─────────────────────────── Day navigation (iOS #84) ───────────────────────────

/** ‹ older · [Today ▾] · newer › date stepper above the Day content. Horizontal swipe is owned by
 *  the session carousel, so days move only via the chevrons or the date picker. */
@Composable
private fun SleepDayNavHeader(state: SleepViewModel.SleepState, viewModel: SleepViewModel?) {
    var showPicker by remember { mutableStateOf(false) }
    val shownDayMillis = resolvedSleepDayMillis(state.shownDayMillis)
    val canOlder = state.dayOffset < state.maxDayOffset
    val canNewer = state.dayOffset > 0

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        NavChevron(Icons.Filled.ChevronLeft, stringResource(R.string.action_previous_day), canOlder) { viewModel?.stepDay(older = true) }
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable { showPicker = true }
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                dayLabel(shownDayMillis),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PulseColors.textPrimary,
            )
            val sub = daySubLabel(shownDayMillis)
            Text(
                sub.ifEmpty { " " },
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp, color = PulseColors.textSecondary,
            )
        }
        NavChevron(Icons.Filled.ChevronRight, stringResource(R.string.action_next_day), canNewer) { viewModel?.stepDay(older = false) }
    }

    if (showPicker) {
        SleepDayPickerDialog(
            shownDayMillis = shownDayMillis,
            maxDayOffset = state.maxDayOffset,
            onDismiss = { showPicker = false },
            onPick = { viewModel?.jumpToDay(it); showPicker = false },
        )
    }
}

/** Missing day keys must never reach the header or date picker as Unix-epoch dates. */
internal fun resolvedSleepDayMillis(
    dayMillis: Long,
    nowMs: Long = System.currentTimeMillis(),
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): Long = if (dayMillis > 0L) dayMillis else com.pulseloop.util.TimeUtil.referenceNightLocal(nowMs, zone)

@Composable
private fun NavChevron(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepDayPickerDialog(
    shownDayMillis: Long,
    maxDayOffset: Int,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val today = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val floor = today - maxDayOffset * 86_400_000L
    // Material's DatePicker keys everything to UTC midnight, so the initial selection must be the
    // shown day's calendar date expressed at UTC midnight (not its local-midnight epoch, which can
    // fall on the previous UTC day west of Greenwich).
    val state = rememberDatePickerState(
        initialSelectedDateMillis = localDayKeyToUtcMillis(shownDayMillis),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                // Read the picker's UTC calendar date, map to that same date's local midnight, bound.
                val local = utcMillisToLocalDayKey(utcTimeMillis)
                return local in floor..today
            }
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(utcMillisToLocalDayKey(it)) } ?: onDismiss()
            }) { Text(stringResource(R.string.action_done)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = state, title = null)
    }
}

/** The calendar date of a local-midnight key, expressed at UTC midnight (what DatePicker wants). */
private fun localDayKeyToUtcMillis(localDayMillis: Long): Long {
    val date = java.time.Instant.ofEpochMilli(localDayMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
}

/** The local-midnight key for the calendar date a DatePicker reports as UTC-midnight millis. */
private fun utcMillisToLocalDayKey(utcMillis: Long): Long {
    val date = java.time.Instant.ofEpochMilli(utcMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
    return date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/** Primary header label: Today / Yesterday / weekday (< 7d) / abbreviated date. */
private fun dayLabel(dayMillis: Long): String {
    val today = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val daysAgo = ((today - dayMillis) / 86_400_000L).toInt()
    val date = java.time.Instant.ofEpochMilli(dayMillis).atZone(java.time.ZoneId.systemDefault())
    return when {
        daysAgo <= 0 -> L10n.get(R.string.period_today)
        daysAgo == 1 -> L10n.get(R.string.day_yesterday)
        daysAgo < 7 -> date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", java.util.Locale.getDefault())).replaceFirstChar { it.titlecase() }
        date.year == java.time.Year.now().value -> date.format(com.pulseloop.util.LocaleFormats.formatter("EEEMMMd", "EEE, MMM d"))
        else -> date.format(com.pulseloop.util.LocaleFormats.formatter("yMMMd", "MMM d, yyyy"))
    }
}

/** Secondary line: an absolute date when the primary line is relative, else empty. */
private fun daySubLabel(dayMillis: Long): String {
    val today = com.pulseloop.util.TimeUtil.startOfTodayLocal()
    val daysAgo = ((today - dayMillis) / 86_400_000L).toInt()
    if (daysAgo >= 7) return ""
    val date = java.time.Instant.ofEpochMilli(dayMillis).atZone(java.time.ZoneId.systemDefault())
    return date.format(com.pulseloop.util.LocaleFormats.formatter("EEEMMMd", "EEE, MMM d")).uppercase(java.util.Locale.getDefault())
}

// ─────────────────────────── Helpers ───────────────────────────

private fun clockTime(ts: Long): String = SleepFormat.clockTime(ts)

private fun qualityText(label: SleepQualityLabel): String = when (label) {
    SleepQualityLabel.EXCELLENT -> L10n.get(R.string.quality_excellent)
    SleepQualityLabel.GOOD -> L10n.get(R.string.quality_good)
    SleepQualityLabel.FAIR -> L10n.get(R.string.quality_fair)
    SleepQualityLabel.NEEDS_WORK -> L10n.get(R.string.quality_needs_work)
}

internal fun parseChipsJson(json: String?): List<String> {
    if (json.isNullOrBlank()) return emptyList()
    return try {
        kotlinx.serialization.json.Json.parseToJsonElement(json)
            .let { it as? kotlinx.serialization.json.JsonArray ?: return emptyList() }
            .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
    } catch (_: Exception) {
        emptyList()
    }
}

// Hypnogram layout constants (iOS #131). The plot Box is inset by `plotInsets.x` (64dp) from the
// card edge; the lane labels sit in that gutter, so they offset back by LABEL_GUTTER_DP.
private const val LABEL_GUTTER_DP = 32f
/** Half the label's line height, so the text centres on its lane rather than hanging below it. */
private const val LABEL_BASELINE_NUDGE_DP = 7f
/** Clearance between the scrubbed lane and the readout pill. */
private const val PILL_OFFSET_ABOVE_LANE_DP = 30f

/**
 * The ring's own sleep records behind a merged night (issue #68).
 *
 * A ring closes a session when the wearer gets up and opens a new one when they settle, so one
 * night can arrive as two or three records minutes apart. Merging them is right — that is the night,
 * and the headline stays the merged figure — but the records are real information the merge hides,
 * and the vendor app keeps each as its own row. Shown underneath rather than instead.
 */
@Composable
private fun SleepRecordsCard(
    session: SleepSessionEntity,
    runs: List<com.pulseloop.service.SleepRecordRun>,
    viewModel: SleepViewModel?,
    bedtimeEndAt: Long? = null,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    // Two-step delete (the vitals/activity pattern): a row's trash icon arms the confirm dialog.
    var pendingRun by remember { mutableStateOf<com.pulseloop.service.SleepRecordRun?>(null) }
    var editingRun by remember { mutableStateOf<com.pulseloop.service.SleepRecordRun?>(null) }
    VisualizationCard(
        eyebrow = stringResource(R.string.sleep_records),
        // One run only happens on a carousel page, which may be a nap rather than a night.
        title = if (runs.size == 1) stringResource(R.string.sleep_records_one)
            else pluralStringResource(R.plurals.sleep_records_parts, runs.size, runs.size),
        legend = false,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            runs.forEachIndexed { index, run ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${index + 1}",
                        fontSize = 11.sp,
                        color = PulseColors.textMuted,
                        modifier = Modifier.width(18.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${SleepFormat.clockTime(run.startAt)} – ${SleepFormat.clockTime(run.endAt)}",
                            fontSize = 14.sp,
                            color = PulseColors.textPrimary,
                        )
                        Text(
                            stringResource(R.string.sleep_asleep_duration, SleepFormat.duration(run.asleepMinutes)),
                            fontSize = 12.sp,
                            color = PulseColors.textMuted,
                        )
                        // Minutes the wearer added over time the ring missed (issue #106).
                        if (run.addedMinutes > 0) {
                            Text(
                                stringResource(R.string.sleep_includes_added, SleepFormat.duration(run.addedMinutes)),
                                fontSize = 12.sp,
                                color = PulseColors.textMuted,
                            )
                        }
                    }
                    // Edit start/end boundaries (issue #82).
                    IconButton(onClick = { editingRun = run }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.sleep_edit_record_times),
                            tint = PulseColors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    // The escape hatch (issue #78): the ring opened a record on a still wrist —
                    // say, the evening before the wearer got into bed — and the night runs an
                    // hour high. The wearer knows which run is wrong; the sensor cannot.
                    IconButton(onClick = { pendingRun = run }) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.sleep_delete_record),
                            tint = PulseColors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                // Only a gap the Awake card also counts (issue #81): the one-minute seam between
                // two records is not a waking, so it gets no "Awake" line here either.
                val gapMinutes = if (index < runs.lastIndex) {
                    com.pulseloop.service.betweenRecordAwakeMinutes(run, runs[index + 1])
                } else 0
                if (gapMinutes > 0) {
                    Text(
                        stringResource(R.string.sleep_awake_between, SleepFormat.duration(gapMinutes)),
                        fontSize = 12.sp,
                        color = PulseColors.textMuted,
                        modifier = Modifier.padding(start = 18.dp),
                    )
                }
            }
        }
    }

    editingRun?.let { run ->
        val index = runs.indexOf(run)
        SleepRecordEditDialog(
            run = run,
            limits = remember(run, runs, session.date, bedtimeEndAt) {
                com.pulseloop.service.recordEditLimits(
                    run = run,
                    previous = runs.getOrNull(index - 1),
                    next = runs.getOrNull(index + 1),
                    wakingDay = session.date,
                    bedtimeEndAt = if (index == runs.lastIndex) bedtimeEndAt else null,
                )
            },
            onDismiss = { editingRun = null },
            onSave = { newStart, newEnd ->
                editingRun = null
                scope.launch {
                    val updated = viewModel?.editSleepRecord(session.id, run.recordStartAt, newStart, newEnd) ?: false
                    if (!updated) {
                        android.widget.Toast.makeText(
                            context, context.getString(R.string.sleep_update_failed), android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
    }

    pendingRun?.let { run ->
        AlertDialog(
            onDismissRequest = { pendingRun = null },
            title = { Text(stringResource(R.string.sleep_delete_record_title)) },
            text = {
                Text(
                    stringResource(R.string.sleep_delete_record_body, SleepFormat.clockTime(run.startAt), SleepFormat.clockTime(run.endAt)),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRun = null
                    scope.launch {
                        val removed = viewModel?.deleteSleepRecord(session.id, run.recordStartAt) ?: false
                        if (!removed) {
                            android.widget.Toast.makeText(
                                context, context.getString(R.string.sleep_delete_failed), android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }) { Text(stringResource(R.string.action_delete), color = PulseColors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRun = null }) { Text(stringResource(R.string.action_keep)) }
            },
        )
    }
}

/**
 * Suggests extending the night's final ring record forward to Bedtime's end when morning steps are
 * absent (issue #148). Hands off to [SleepRecordEditDialog] pre-filled with the suggested end time
 * rather than mutating the record silently.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepTailSuggestionCard(
    suggestion: com.pulseloop.service.SleepTailSuggestion,
    onExtend: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val endLabel = SleepFormat.clockTime(suggestion.suggestedEndAt)
    val bedtimeEndLabel = SleepFormat.clockTime(suggestion.bedtimeEndedAt)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PulseColors.card)
            .border(1.dp, PulseColors.borderSubtle, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.sleep_tail_title),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = PulseColors.textPrimary,
        )
        Text(
            stringResource(
                R.string.sleep_tail_body,
                SleepFormat.clockTime(suggestion.ringEndedAt),
                bedtimeEndLabel,
            ),
            fontSize = 13.sp,
            color = PulseColors.textSecondary,
        )
        if (suggestion.gapHeartRates.isNotEmpty()) {
            val hrSummary = when (suggestion.gapHeartRates.size) {
                1 -> {
                    val r = suggestion.gapHeartRates.first()
                    stringResource(R.string.sleep_tail_hr_single, SleepFormat.clockTime(r.timestamp), r.bpm)
                }
                in 2..3 -> {
                    val items = suggestion.gapHeartRates.map { r ->
                        stringResource(R.string.sleep_tail_hr_item, r.bpm, SleepFormat.clockTime(r.timestamp))
                    }.joinToString(", ")
                    stringResource(R.string.sleep_tail_hr_list, items)
                }
                else -> {
                    val bpms = suggestion.gapHeartRates.map { it.bpm }
                    val avg = bpms.average().roundToInt()
                    val min = bpms.min()
                    val max = bpms.max()
                    if (min == max) stringResource(R.string.sleep_tail_hr_summary_flat, avg)
                    else stringResource(R.string.sleep_tail_hr_summary, avg, min, max)
                }
            }
            val hrLine = suggestion.nightAvgHeartRate?.let { nightAvg ->
                "$hrSummary · ${stringResource(R.string.sleep_tail_hr_night_avg, nightAvg)}"
            } ?: hrSummary
            Text(
                hrLine,
                fontSize = 12.sp,
                color = PulseColors.textMuted,
            )
        }
        FlowRow(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Button(onClick = onExtend) {
                Text(stringResource(R.string.sleep_tail_extend, endLabel))
            }
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_no))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepRecordEditDialog(
    run: com.pulseloop.service.SleepRecordRun,
    limits: com.pulseloop.service.RecordEditLimits,
    initialEndAt: Long = run.endAt,
    onDismiss: () -> Unit,
    onSave: (newStartAt: Long, newEndAt: Long) -> Unit,
) {
    val zone = remember { java.time.ZoneId.systemDefault() }
    var currentStart by remember(run.recordStartAt, initialEndAt) { mutableStateOf(run.startAt) }
    var currentEnd by remember(run.recordStartAt, initialEndAt) { mutableStateOf(initialEndAt) }
    var pickingTime by remember { mutableStateOf<String?>(null) } // "start" or "end"
    // The limit the last pick ran past, named rather than silently snapped back to (issue #106).
    var limitMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_edit_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.sleep_edit_desc),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = PulseColors.textMuted,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { pickingTime = "start" },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.sleep_edit_start, SleepFormat.clockTime(currentStart)))
                    }
                    OutlinedButton(
                        onClick = { pickingTime = "end" },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.sleep_edit_end, SleepFormat.clockTime(currentEnd)))
                    }
                }
                limitMessage?.let {
                    Text(it, color = PulseColors.danger, fontSize = 12.sp)
                }
                if (currentStart >= currentEnd) {
                    Text(
                        stringResource(R.string.sleep_edit_order_error),
                        color = PulseColors.danger,
                        fontSize = 12.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(currentStart, currentEnd) },
                enabled = currentStart < currentEnd && (currentStart != run.startAt || currentEnd != run.endAt),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )

    pickingTime?.let { which ->
        val targetTs = if (which == "start") currentStart else currentEnd
        val zdt = java.time.Instant.ofEpochMilli(targetTs).atZone(zone)
        val timeState = rememberTimePickerState(
            initialHour = zdt.hour,
            initialMinute = zdt.minute,
            is24Hour = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current),
        )

        AlertDialog(
            onDismissRequest = { pickingTime = null },
            title = { Text(if (which == "start") stringResource(R.string.sleep_adjust_start) else stringResource(R.string.sleep_adjust_end)) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    // Resolve the date against the whole span the record may cover, so 11:30 PM
                    // picked for a record starting 12:51 AM lands the evening before.
                    val picked = resolveAdjustedTime(
                        targetTs, limits.earliestStart, limits.latestEnd, timeState.hour, timeState.minute, zone,
                    )
                    val clamped = if (which == "start") {
                        com.pulseloop.service.clampStartPick(picked, limits)
                    } else {
                        com.pulseloop.service.clampEndPick(picked, limits)
                    }
                    limitMessage = clamped.limit?.let { editLimitMessage(it, which == "start", clamped.at, limits) }
                    if (which == "start") {
                        currentStart = clamped.at
                    } else {
                        currentEnd = clamped.at
                    }
                    pickingTime = null
                }) { Text(stringResource(R.string.action_done)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingTime = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/**
 * The dialog's line for a pick that ran past [limit], naming the limit (issue #106). [at] is where
 * the pick was held — the previous record's end, the earliest start the cap allows, and so on.
 */
internal fun editLimitMessage(
    limit: com.pulseloop.service.RecordEditLimit,
    isStart: Boolean,
    at: Long,
    limits: com.pulseloop.service.RecordEditLimits,
): String {
    val time = SleepFormat.clockTime(at)
    return when (limit) {
        com.pulseloop.service.RecordEditLimit.PREVIOUS_RECORD -> L10n.get(R.string.edit_limit_previous, time)
        com.pulseloop.service.RecordEditLimit.NEXT_RECORD -> L10n.get(R.string.edit_limit_next, time)
        com.pulseloop.service.RecordEditLimit.OUTWARD_CAP -> {
            val hours = com.pulseloop.service.MAX_OUTWARD_EXTENSION_MINUTES / 60
            if (isStart) L10n.plural(R.plurals.edit_limit_outward_start, hours, hours, time)
            else L10n.plural(R.plurals.edit_limit_outward_end, hours, hours, time)
        }
        com.pulseloop.service.RecordEditLimit.BEDTIME_BOUNDARY ->
            L10n.get(R.string.edit_limit_bedtime_end, time)
        com.pulseloop.service.RecordEditLimit.NIGHT_BOUNDARY ->
            if (isStart) L10n.get(R.string.edit_limit_night_start, time) else L10n.get(R.string.edit_limit_night_end, time)
        com.pulseloop.service.RecordEditLimit.RING_MINUTES ->
            L10n.get(R.string.edit_limit_ring_minutes, SleepFormat.clockTime(limits.measuredStart), SleepFormat.clockTime(limits.measuredEnd))
    }
}

/**
 * Resolves the epoch millis for an adjusted time within/near a sleep record [recordStart]..[recordEnd].
 * Evaluates candidate calendar dates and selects the one that places the time within or closest to
 * [recordStart]..[recordEnd], breaking ties with proximity to [targetTs].
 */
internal fun resolveAdjustedTime(
    targetTs: Long,
    recordStart: Long,
    recordEnd: Long,
    hour: Int,
    minute: Int,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): Long {
    val startZdt = java.time.Instant.ofEpochMilli(recordStart).atZone(zone)
    val endZdt = java.time.Instant.ofEpochMilli(recordEnd).atZone(zone)

    val startDate = startZdt.toLocalDate()
    val endDate = endZdt.toLocalDate()
    val candidates = listOf(
        startDate.minusDays(1),
        startDate,
        endDate,
        endDate.plusDays(1),
    ).distinct().map { date ->
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    fun distanceToRecord(c: Long): Long = when {
        c < recordStart -> recordStart - c
        c > recordEnd -> c - recordEnd
        else -> 0L
    }

    return candidates.minWith(
        compareBy<Long> { distanceToRecord(it) }
            .thenBy { kotlin.math.abs(it - targetTs) }
    )
}
