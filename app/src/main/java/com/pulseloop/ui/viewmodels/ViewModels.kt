package com.pulseloop.ui.viewmodels

import com.pulseloop.util.L10n
import com.pulseloop.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.pulseloop.data.ActivityBucketDeletion
import com.pulseloop.data.DemoDataPolicy
import com.pulseloop.data.PulseLoopDatabase
import com.pulseloop.data.dao.Bucket
import com.pulseloop.data.dao.MeasurementDeletionDao
import com.pulseloop.data.entity.*
import com.pulseloop.ring.*
import com.pulseloop.coach.summaries.CoachSummaryKind
import com.pulseloop.service.DailyCalorieEstimator
import com.pulseloop.service.DerivedStress
import com.pulseloop.service.EstimatedSpo2
import com.pulseloop.service.HeartRateZones
import com.pulseloop.service.SleepCoach
import com.pulseloop.service.SleepInsights
import com.pulseloop.service.SleepRangeKey
import com.pulseloop.service.SleepScore
import com.pulseloop.service.SleepScoreResult
import com.pulseloop.service.UserPhysiologyProfile
import com.pulseloop.service.VitalSample
import com.pulseloop.settings.ApiKeyStore
import com.pulseloop.settings.StepSourcePrefs
import com.pulseloop.settings.UnitConverter
import com.pulseloop.settings.UnitSystem
import com.pulseloop.ui.components.MetricThresholds
import com.pulseloop.ui.components.MetricThresholdTable
import com.pulseloop.ui.components.toColor
import com.pulseloop.util.TimeUtil
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * TodayViewModel — reads Room data for the Today dashboard.
 * Ported from MetricsService.buildTodaySummary in PulseServices.swift.
 * Uses reactive Flow queries so live ring data appears immediately.
 */
class TodayViewModel(
    db: PulseLoopDatabase,
    private val apiKeyStore: ApiKeyStore? = null,
    private val stepSourcePrefs: StepSourcePrefs,
) : ViewModel() {
    // Local midnight, not UTC — the Today dashboard rolls over at the device's local
    // midnight so daily stats line up with how the rest of the app keys per-day rows.
    private val todayStart = MutableStateFlow(TimeUtil.startOfTodayLocal())
    private val todayDate = MutableStateFlow(java.time.LocalDate.now().toString())

    data class TodayState(
        val steps: Int? = null,
        val calories: Double? = null,
        val distanceMeters: Double? = null,
        val activeMinutes: Int? = null,
        val heartRate: Int? = null,
        val spo2: Int? = null,
        val restingHR: Double? = null,
        val bloodPressureSystolic: Int? = null,
        val bloodPressureDiastolic: Int? = null,
        val bloodSugar: Double? = null,
        val supportsBP: Boolean = false,
        val supportsGlucose: Boolean = false,
        val batteryPercent: Int = 0,
        val deviceState: String = "idle",
        val isConnected: Boolean = false,
        val sleepMinutes: Int? = null,
        val sleepScore: Int? = null,
        val lastUpdated: Long = 0L,
        // Daily activity-ring goals, read reactively from the stored [UserGoalEntity]
        // (distance/calorie columns added with iOS #48; defaults match iOS UserGoal).
        val stepGoal: Int = UserGoalEntity.DEFAULT_STEPS,
        val distanceGoalMeters: Double = UserGoalEntity.DEFAULT_DISTANCE_METERS,
        val caloriesGoal: Int = UserGoalEntity.DEFAULT_CALORIES,
        /** Last 7 days of step totals (oldest→newest) for the hero delta (iOS trends.steps7d). */
        val steps7d: List<Int> = emptyList(),
        /** Latest "today" coach summary card, when the coach has generated one. */
        val coachSummary: CoachSummaryEntity? = null,
    )

    private val _state = MutableStateFlow(TodayState())
    val state: StateFlow<TodayState> = _state.asStateFlow()

    fun refreshCurrentDay() {
        todayStart.value = TimeUtil.startOfTodayLocal()
        todayDate.value = java.time.LocalDate.now().toString()
    }

    init {
        viewModelScope.launch {
            combine(
                currentDayValues(todayStart, db.activityDailyDao()::byDayFlow),
                stepSourcePrefs.preferPhoneFlow(),
            ) { activity, preferPhone -> activity to preferPhone }.collect { (activity, preferPhone) ->
                // iOS #98: the ring's own calorie figure wins when it reported one; otherwise show
                // the on-device estimate (BMR accrued so far + net active). Reading `calories`
                // straight off the row would show 0 all day for rings that report none — which is
                // the whole reason the estimator exists.
                val profile = db.userProfileDao().get()?.let {
                    DailyCalorieEstimator.Profile(it.sex, it.age, it.weightKg, it.heightCm)
                }
                val calories = activity?.let { row ->
                    profile?.let { DailyCalorieEstimator.effectiveCalories(row, it) }
                        ?: DailyCalorieEstimator.deviceReportedCalories(row)
                }
                _state.update { it.copy(
                    steps = com.pulseloop.data.DisplaySteps.count(activity, preferPhone),
                    calories = calories,
                    distanceMeters = activity?.distanceMeters,
                    activeMinutes = activity?.activeMinutes,
                ) }
            }
        }
        viewModelScope.launch {
            try {
                db.userGoalDao().getFlow().collect { goal ->
                    if (goal != null) {
                        _state.update { it.copy(
                            stepGoal = goal.steps,
                            distanceGoalMeters = goal.distanceMeters,
                            caloriesGoal = goal.calories,
                        ) }
                    }
                }
            } catch (_: Exception) {}
        }
        // 7-day step series for the hero delta (oldest→newest; DAO returns newest-first).
        viewModelScope.launch {
            combine(
                db.activityDailyDao().recentFlow(7),
                stepSourcePrefs.preferPhoneFlow(),
            ) { days, preferPhone -> days to preferPhone }.collect { (days, preferPhone) ->
                _state.update { it.copy(steps7d = com.pulseloop.data.DisplaySteps.counts(days.reversed(), preferPhone)) }
            }
        }
        // Today's coach summary card (kind="today", scopeKey=local date).
        viewModelScope.launch {
            currentDayValues(todayDate) { date ->
                db.coachSummaryDao()
                    .getFlow(com.pulseloop.coach.summaries.CoachSummaryKind.TODAY.rawValue, date)
            }.collect { summary -> _state.update { it.copy(coachSummary = summary) } }
        }
        viewModelScope.launch {
            db.deviceDao().currentFlow().collect { device ->
                _state.update { it.copy(
                    batteryPercent = device?.batteryPercent ?: 0,
                    deviceState = device?.stateRaw ?: "idle",
                    isConnected = device?.stateRaw == "CONNECTED",
                    supportsBP = device?.capabilities?.contains(WearableCapability.BLOOD_PRESSURE) ?: false,
                    supportsGlucose = device?.capabilities?.contains(WearableCapability.BLOOD_SUGAR) ?: false,
                ) }
            }
        }
        // Reactive HR — poll latest every 2s, resilient to DB errors.
        // Also derive resting HR from the last 24h of samples (low-percentile estimate).
        viewModelScope.launch {
            while (true) {
                try {
                    val nowMs = System.currentTimeMillis()
                    val hr = db.measurementDao().latest(MeasurementKind.HEART_RATE.name)
                    val samples = db.measurementDao()
                        .range(MeasurementKind.HEART_RATE.name, nowMs - 24 * 3600_000L, nowMs)
                        .map { it.value }
                    val resting = com.pulseloop.service.HeartRateZones.restingHeartRate(samples)
                    _state.update { it.copy(heartRate = hr?.toInt(), restingHR = resting, lastUpdated = nowMs) }
                } catch (_: Exception) {}
                kotlinx.coroutines.delay(2000)
            }
        }
        // Reactive SpO2 — poll latest every 2s
        viewModelScope.launch {
            while (true) {
                try {
                    val spo2 = db.measurementDao().latest(MeasurementKind.SPO2.name)
                    _state.update { it.copy(spo2 = spo2?.toInt(), lastUpdated = System.currentTimeMillis()) }
                } catch (_: Exception) {}
                kotlinx.coroutines.delay(2000)
            }
        }
        // Reactive BP — poll latest every 5s
        viewModelScope.launch {
            while (true) {
                try {
                    val sys = db.measurementDao().latest(MeasurementKind.BLOOD_PRESSURE_SYSTOLIC.name)
                    val dia = db.measurementDao().latest(MeasurementKind.BLOOD_PRESSURE_DIASTOLIC.name)
                    _state.update { it.copy(
                        bloodPressureSystolic = sys?.toInt()?.plus(apiKeyStore?.bpAdjustSystolic ?: 0),
                        bloodPressureDiastolic = dia?.toInt()?.plus(apiKeyStore?.bpAdjustDiastolic ?: 0),
                        lastUpdated = System.currentTimeMillis()
                    ) }
                } catch (_: Exception) {}
                kotlinx.coroutines.delay(5000)
            }
        }
        // Reactive Glucose — poll latest every 5s
        viewModelScope.launch {
            while (true) {
                try {
                    // Raw ring glucose + app-side calibration offset (see ApiKeyStore.glucoseOffsetMgdl).
                    val glucose = db.measurementDao().latest(MeasurementKind.BLOOD_SUGAR.name)
                        ?.plus(apiKeyStore?.glucoseOffsetMgdl ?: 0.0)
                    _state.update { it.copy(bloodSugar = glucose, lastUpdated = System.currentTimeMillis()) }
                } catch (_: Exception) {}
                kotlinx.coroutines.delay(5000)
            }
        }
    }
}

/**
 * SleepViewModel — reads Room data for the Sleep screen, ported from
 * SleepService.sleepRange (PulseServices.swift) + SleepView.swift range handling.
 * Day view anchors on the *reference night* (before 4 AM local = yesterday's night);
 * Week/Month/Year anchor on the last recorded session so history still surfaces.
 */
class SleepViewModel(
    private val db: PulseLoopDatabase,
    /** The night-bridging rule a record delete/edit re-segments with — the sync's own (issue #105). */
    private val gapBridge: () -> com.pulseloop.service.SleepGapBridge = { com.pulseloop.service.SleepGapBridge.NONE },
    private val stepSourcePrefs: StepSourcePrefs,
    private val bedtimeWindows: () -> List<com.pulseloop.settings.ZenWindow>? = { null },
    private val isTailDismissed: (sessionDate: Long, recordStartAt: Long) -> Boolean = { _, _ -> false },
    private val onDismissTail: (sessionDate: Long, recordStartAt: Long) -> Unit = { _, _ -> },
) : ViewModel() {
    data class SleepState(
        val range: SleepRangeKey = SleepRangeKey.DAY,
        // Today sleep tile — ALWAYS the true reference night, independent of Day-view navigation.
        val lastNight: SleepSessionEntity? = null,
        val lastNightBlocks: List<SleepStageBlockEntity> = emptyList(),
        val score: SleepScoreResult? = null,
        // Sleep Day view — the currently *shown* day (may be a past day when navigating). A day can
        // hold several sessions (main night + naps), rendered as a carousel.
        val daySessions: List<SleepSessionEntity> = emptyList(),
        val dayBlocks: Map<String, List<SleepStageBlockEntity>> = emptyMap(),
        val coach: SleepCoach? = null,
        /** Day-view navigation: 0 = today's reference night, N = N days earlier. */
        val dayOffset: Int = 0,
        /** How far back the stepper may page (0 locks to today when there's no history). */
        val maxDayOffset: Int = 0,
        /** Local-midnight key of the shown day; valid even before the first database emission. */
        val shownDayMillis: Long = TimeUtil.referenceNightLocal(),
        val recentSessions: List<SleepSessionEntity> = emptyList(),
        // Aggregate view (week/month/year)
        val rangeSessions: List<SleepSessionEntity> = emptyList(),
        val expectedNights: Int = 7,
        val avgMinutes: Int? = null,
        val avgScore: Int? = null,
        /** Average deep/light/awake minutes across the range's valid nights. */
        val stageAvg: Triple<Int, Int, Int>? = null,
        val bars: List<com.pulseloop.service.SleepBar> = emptyList(),
        val aggregateCoach: SleepCoach? = null,
        val goalMinutes: Int? = null,
        // LLM summaries when present (fallback = the scripted coach above)
        val daySummary: CoachSummaryEntity? = null,
        val rangeSummary: CoachSummaryEntity? = null,
        // Prompt to extend the night's final record to Bedtime's end when morning steps are absent (#148).
        val tailSuggestion: com.pulseloop.service.SleepTailSuggestion? = null,
        val bedtimeEndBySession: Map<String, Long> = emptyMap(),
    )

    private val _state = MutableStateFlow(SleepState())
    val state: StateFlow<SleepState> = _state.asStateFlow()
    private var rebuildJob: kotlinx.coroutines.Job? = null

    private fun scheduleRebuild(range: SleepRangeKey = _state.value.range): kotlinx.coroutines.Job {
        rebuildJob?.cancel()
        val job = viewModelScope.launch {
            try {
                rebuild(range)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
        rebuildJob = job
        return job
    }

    fun setRange(range: SleepRangeKey) {
        // Returning to Day from an aggregate range always lands on today, not a stale offset.
        _state.update { it.copy(range = range, dayOffset = if (range == SleepRangeKey.DAY) 0 else it.dayOffset) }
        scheduleRebuild(range)
    }

    fun refreshReferenceNight() {
        scheduleRebuild(_state.value.range)
    }

    init {
        // Any sleep-table change retriggers a rebuild of the selected range.
        viewModelScope.launch {
            // Combined with stepSourcePrefs (PR #98) and lastFullSyncAt (#148) so a morning sync
            // that logs only step buckets (no new sleep rows) still re-evaluates the sleep coach
            // and the Bedtime tail-extension prompt immediately once sync completes.
            combine(
                db.sleepSessionDao().recentFlow(7),
                stepSourcePrefs.preferPhoneFlow(),
                db.deviceDao().currentFlow().map { it?.lastFullSyncAt }.distinctUntilChanged(),
            ) { sessions, _, _ -> sessions }.collect { sessions ->
                _state.update { it.copy(recentSessions = sessions) }
                scheduleRebuild(_state.value.range)
            }
        }
    }

    private suspend fun rebuild(range: SleepRangeKey) {
        val blocksCache = HashMap<String, List<SleepStageBlockEntity>>()
        suspend fun blocksFor(id: String): List<SleepStageBlockEntity> =
            blocksCache.getOrPut(id) { db.sleepStageBlockDao().forSession(id) }
        // aggregateCoach/averageScore take a synchronous lookup; pre-warm the cache first.
        val goal = try { db.userGoalDao().get()?.sleepMinutes } catch (_: Exception) { null }
        val steps = try {
            com.pulseloop.data.DisplaySteps.count(
                db.activityDailyDao().byDay(TimeUtil.startOfTodayLocal()),
                stepSourcePrefs.preferPhone(),
            )
        } catch (_: Exception) { null }

        // ── Today tile (never moves with Day-view navigation) ──
        val todayReference = TimeUtil.referenceNightLocal()
        val night = db.sleepSessionDao().byDay(todayReference)?.takeIf { it.totalMinutes > 0 }
        val nightBlocks = night?.let { blocksFor(it.id) } ?: emptyList()
        val scoreResult = night?.let { SleepScore.calculate(it, nightBlocks) }

        // ── Day view (the currently shown day; may be a past day when navigating) ──
        val offset = _state.value.dayOffset
        val shownNow = System.currentTimeMillis() - offset * 86_400_000L
        val shownReference = TimeUtil.referenceNightLocal(shownNow)
        // A day can hold BOTH a ring night and a seeded demo one — the seeder's guard only skips
        // days that already have ring data, and since PR #52 a connect no longer purges demo rows
        // afterwards. Real wins (`DemoDataPolicy`).
        val shownAll = db.sleepSessionDao().allByDay(shownReference).filter { it.totalMinutes > 0 }
        val shownRing = shownAll.filterNot { DemoDataPolicy.isDemo(it.sourceRaw) }
        val daySessions = (if (shownRing.isNotEmpty()) shownRing else shownAll).sortedBy { it.startAt }
        val dayBlocks = daySessions.associate { it.id to blocksFor(it.id) }
        // The primary (longest) session drives the scripted day-level coach fallback.
        val primary = daySessions.maxByOrNull { it.totalMinutes }
        val dayCoach = if (primary != null)
            SleepInsights.dayCoach(primary, dayBlocks[primary.id] ?: emptyList(), steps)
        else SleepInsights.dayNoDataCoach
        val earliest = try { db.sleepSessionDao().earliestDay() } catch (_: Exception) { null }
        val maxOffset = maxDayOffset(earliest)

        // ── Aggregate ──
        val expected = when (range) {
            SleepRangeKey.DAY -> 1
            SleepRangeKey.WEEK -> 7
            SleepRangeKey.MONTH -> 30
            SleepRangeKey.YEAR -> 365
        }
        // Once the ring has synced any night, the aggregate is built from ring nights only —
        // averaging seeded nights in alongside them reports a history the user never slept
        // (`DemoDataPolicy`). With no ring data yet, demo nights are the whole picture.
        val sleepHasReal = db.sleepSessionDao().hasReal()
        val anchor = if (range == SleepRangeKey.DAY) shownReference
            else (if (sleepHasReal) db.sleepSessionDao().recentReal(1) else db.sleepSessionDao().recent(1))
                .firstOrNull()?.let { TimeUtil.startOfDayLocal(it.date) }
                ?: TimeUtil.startOfTodayLocal()
        val start = anchor - (expected - 1) * 86_400_000L
        val end = anchor + 86_400_000L - 1
        val sessions = if (sleepHasReal) db.sleepSessionDao().inRangeReal(start, end)
            else db.sleepSessionDao().inRange(start, end)
        sessions.forEach { blocksFor(it.id) }  // warm cache for the collapse lookup below
        val realLookup: (String) -> List<SleepStageBlockEntity> = { blocksCache[it] ?: emptyList() }
        // Collapse each waking day (main night + naps) into one combined summary so a night plus
        // naps counts as ONE tracked night, consistent with the "N of M nights" hero and averages.
        val collapsed = SleepInsights.collapseByDay(sessions, realLookup)
        val collapsedSessions = collapsed.map { it.session }
        val collapsedBlocks = collapsed.associate { it.session.id to it.blocks }
        val lookup: (String) -> List<SleepStageBlockEntity> = { collapsedBlocks[it] ?: emptyList() }
        val valid = SleepInsights.validSessions(collapsedSessions)
        val stageAvg = if (valid.isEmpty()) null else Triple(
            valid.sumOf { s -> lookup(s.id).filter { it.stageRaw == "DEEP" }.sumOf { b -> b.durationMinutes } } / valid.size,
            valid.sumOf { s -> lookup(s.id).filter { it.stageRaw == "LIGHT" }.sumOf { b -> b.durationMinutes } } / valid.size,
            valid.sumOf { s -> com.pulseloop.service.awakeMinutes(lookup(s.id)) } / valid.size,
        )
        val bars = when (range) {
            SleepRangeKey.YEAR -> SleepInsights.buildMonthBuckets(anchor, collapsedSessions, lookup)
            else -> SleepInsights.buildNightAxis(start, end, collapsedSessions, lookup, range)
        }

        // LLM summaries (kind sleep_day / sleep_range_*), newest wins. The day summary describes
        // last night only, so surface it only while viewing today; a past day falls back to the
        // scripted coach computed from that day's own primary session.
        val daySummary = if (offset != 0) null else try {
            db.coachSummaryDao().latest(CoachSummaryKind.SLEEP_DAY.rawValue)
        } catch (_: Exception) { null }
        val rangeSummary = if (range == SleepRangeKey.DAY) null else try {
            db.coachSummaryDao().latest(CoachSummaryKind.sleepRange(range).rawValue)
        } catch (_: Exception) { null }

        val windowsForDay = if (range == SleepRangeKey.DAY && daySessions.isNotEmpty()) bedtimeWindows() else null
        val bedtimeEndBySession = if (windowsForDay.isNullOrEmpty()) {
            emptyMap()
        } else {
            daySessions
                .filterNot { DemoDataPolicy.isDemo(it.sourceRaw) }
                .mapNotNull { s ->
                    val lastRun = com.pulseloop.service.sleepRecordRuns(dayBlocks[s.id].orEmpty()).lastOrNull()
                        ?: return@mapNotNull null
                    val endAt = com.pulseloop.service.bedtimeEndForRecord(lastRun.measuredEndAt, s.startAt, windowsForDay)
                        ?: return@mapNotNull null
                    s.id to endAt
                }
                .toMap()
        }
        val tailSuggestion = if (range == SleepRangeKey.DAY && daySessions.isNotEmpty()) {
            val windows = windowsForDay
            if (windows.isNullOrEmpty()) {
                null
            } else {
                val bucketDays = daySessions.flatMap { s ->
                    listOf(
                        TimeUtil.startOfDayLocal(s.date),
                        TimeUtil.startOfDayLocal(s.endAt),
                        TimeUtil.startOfDayLocal(s.endAt + 2 * 3_600_000L),
                    )
                }.distinct()
                val buckets = bucketDays.flatMap { day ->
                    try { db.activityBucketDao().byDay(day) } catch (_: Exception) { emptyList() }
                }
                val device = try { db.deviceDao().current() } catch (_: Exception) { null }
                val lastFullSyncAt = device?.lastFullSyncAt
                val hasIntradayBuckets =
                    com.pulseloop.service.SleepTailSuggestionDetector.supportsIntradayStepBuckets(device?.deviceType) &&
                        (try { db.activityBucketDao().hasAny() } catch (_: Exception) { false })
                val bucketDurationMs =
                    com.pulseloop.service.SleepTailSuggestionDetector.stepBucketDurationMsFor(device?.deviceType)
                val deletedStartsByDay = daySessions.map { it.date }.distinct().associateWith { day ->
                    try { db.measurementDeletionDao().deletedSleepRecordStarts(day) } catch (_: Exception) { emptyList() }
                }
                val editedRecords = daySessions.mapNotNull { s ->
                    val lastRun = com.pulseloop.service.sleepRecordRuns(dayBlocks[s.id].orEmpty()).lastOrNull()
                        ?: return@mapNotNull null
                    val edited = try {
                        db.measurementDeletionDao().getSleepEdit(s.date, lastRun.recordStartAt) != null
                    } catch (_: Exception) { false }
                    if (edited) s.date to lastRun.recordStartAt else null
                }.toSet()
                val rawSuggestion = com.pulseloop.service.SleepTailSuggestionDetector.detect(
                    daySessions = daySessions,
                    dayBlocks = dayBlocks,
                    bedtimeWindows = windows,
                    stepBuckets = buckets,
                    lastFullSyncAt = lastFullSyncAt,
                    isDismissed = isTailDismissed,
                    isEdited = { date, recordStartAt -> (date to recordStartAt) in editedRecords },
                    hasIntradayStepBuckets = hasIntradayBuckets,
                    stepBucketDurationMs = bucketDurationMs,
                    hasDeletedRecordInGap = { date, gapStart, gapEnd ->
                        deletedStartsByDay[date].orEmpty().any { ts -> ts > gapStart && ts < gapEnd }
                    },
                )
                rawSuggestion?.let { suggestion ->
                    val hrStart = daySessions.firstOrNull { it.id == suggestion.sessionId }?.startAt
                        ?: suggestion.run.startAt
                    val hrSamples = try {
                        db.measurementDao().rangeReal(
                            MeasurementKind.HEART_RATE.name,
                            hrStart,
                            suggestion.suggestedEndAt,
                        )
                    } catch (_: Exception) { emptyList() }
                    com.pulseloop.service.SleepTailSuggestionDetector.withHeartRateContext(
                        suggestion = suggestion,
                        sessionStartAt = hrStart,
                        hrSamples = hrSamples,
                    )
                }
            }
        } else {
            null
        }

        val activeTail = tailSuggestion?.takeUnless { isTailDismissed(it.sessionDate, it.run.recordStartAt) }
        _state.update { current ->
            if (current.range != range || current.dayOffset != offset) current
            else current.copy(
                lastNight = night,
                lastNightBlocks = nightBlocks,
                score = scoreResult,
                daySessions = daySessions,
                dayBlocks = dayBlocks,
                coach = dayCoach,
                maxDayOffset = maxOffset,
                shownDayMillis = shownReference,
                rangeSessions = collapsedSessions,
                expectedNights = expected,
                avgMinutes = SleepInsights.averageDuration(valid),
                avgScore = SleepInsights.averageScore(valid, lookup),
                stageAvg = stageAvg,
                bars = bars,
                aggregateCoach = SleepInsights.aggregateCoach(range, collapsedSessions, expected, goal, lookup),
                goalMinutes = goal,
                daySummary = daySummary,
                rangeSummary = rangeSummary,
                tailSuggestion = activeTail,
                bedtimeEndBySession = bedtimeEndBySession,
            )
        }
    }

    /**
     * How many days back the Day-view stepper may page: up to one week before the earliest recorded
     * night, clamped to a 1-year floor. 0 (locked to today) when there's no data. Mirrors iOS
     * SleepView.maxDayOffset.
     */
    private fun maxDayOffset(earliestDay: Long?): Int {
        if (earliestDay == null) return 0
        val today = TimeUtil.startOfTodayLocal()
        val floor = maxOf(earliestDay - 7 * 86_400_000L, today - 365 * 86_400_000L)
        return ((today - floor) / 86_400_000L).toInt().coerceAtLeast(0)
    }

    // ── Day navigation (iOS #84) ──

    /** Step to an older (older = true) or newer day, clamped to [0, maxDayOffset]. */
    fun stepDay(older: Boolean) = jumpToOffset(_state.value.dayOffset + if (older) 1 else -1)

    /**
     * Delete one ring record (issue #78) and rebuild the day. Returns whether anything was
     * removed, so the UI can only confirm on a real deletion.
     */
    suspend fun deleteSleepRecord(sessionId: String, recordStartAt: Long): Boolean =
        try {
            val removed = com.pulseloop.data.SleepRecordDeletion.delete(db, sessionId, recordStartAt, gapBridge())
            if (removed) scheduleRebuild(_state.value.range).join()
            removed
        } catch (_: Exception) { false }

    /**
     * Edit one ring record's boundaries (issue #82) and rebuild the day.
     */
    suspend fun editSleepRecord(
        sessionId: String,
        recordStartAt: Long,
        newStartAt: Long,
        newEndAt: Long,
    ): Boolean =
        try {
            val updated = com.pulseloop.data.SleepRecordDeletion.edit(
                db = db,
                sessionId = sessionId,
                recordStartAt = recordStartAt,
                newStartAt = newStartAt,
                newEndAt = newEndAt,
                bridge = gapBridge(),
                bedtimeWindows = bedtimeWindows(),
            )
            if (updated) scheduleRebuild(_state.value.range).join()
            updated
        } catch (_: Exception) { false }

    /** Persist dismissal of the Bedtime sleep-tail prompt for this ring record (issue #148). */
    fun dismissTailSuggestion(sessionDate: Long, recordStartAt: Long) {
        onDismissTail(sessionDate, recordStartAt)
        rebuildJob?.cancel()
        _state.update { state ->
            val current = state.tailSuggestion
            if (current != null && current.sessionDate == sessionDate && current.run.recordStartAt == recordStartAt) {
                state.copy(tailSuggestion = null)
            } else {
                state
            }
        }
    }

    /** Jump to the day at [dayMillis] (a local-midnight key), clamped to the valid range. */
    fun jumpToDay(dayMillis: Long) {
        val today = TimeUtil.startOfTodayLocal()
        jumpToOffset(((today - TimeUtil.startOfDayLocal(dayMillis)) / 86_400_000L).toInt())
    }

    /** Return the Day view to today (called when re-entering Day from an aggregate range). */
    fun resetToToday() = jumpToOffset(0)

    private fun jumpToOffset(target: Int) {
        val clamped = target.coerceIn(0, _state.value.maxDayOffset)
        if (clamped == _state.value.dayOffset) return
        _state.update { it.copy(dayOffset = clamped) }
        scheduleRebuild(_state.value.range)
    }
}

/**
 * ActivityViewModel — reads Room data for the Activity screen.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ActivityViewModel(
    db: PulseLoopDatabase,
    private val stepSourcePrefs: StepSourcePrefs,
) : ViewModel() {
    data class ActivityState(
        val recentDays: List<ActivityDailyEntity> = emptyList(),
        /** All finished sessions, newest first (drives Today + the history sheet). */
        val finishedWorkouts: List<ActivitySessionEntity> = emptyList(),
        val today: ActivityDailyEntity? = null,
        // ── Day navigation (issue #76 — mirrors SleepViewModel's, iOS #84) ──
        /** How many days back the shown day is: 0 = today, clamped to [0, maxDayOffset]. */
        val dayOffset: Int = 0,
        /** How far the chevrons may page: a week past the earliest stored day, one-year floor.
        *  0 (locked to today) when nothing is stored yet. */
        val maxDayOffset: Int = 0,
        /** Local-midnight key of the shown day — drives the RECORDS card's day query. */
        val shownDay: Long = 0,
        /** The shown day's totals (the summary card); `today` stays live for the week widget. */
        val daySummary: ActivityDailyEntity? = null,
        /**
         * Effective calories for the shown day: the ring's own figure when it reported one,
         * else [DailyCalorieEstimator.effectiveCalories] (BMR accrued through the day so far
         * plus the net active estimate). Mirrors [TodayViewModel]'s read path so the Today
         * card and the Activity card cannot disagree about what a day's calories are — a
         * `phone`-sourced row would otherwise show its raw `calories` column, which is either
         * the estimator's own fill-in or the stale placeholder written before that path
         * existed.
         *
         * This is the *total* figure (basal + active), which is what the Calories metric text
         * shows. The calorie goal ring reads [effectiveActiveCalories] instead — the stored
         * goal is an active-energy goal ([UserGoalEntity.calories] KDoc), so a ring drawn
         * against this total would sit near-full from the moment the day begins.
         */
        val effectiveCalories: Double? = null,
        /**
         * The active-energy portion of the shown day's calories — the ring's own reported
         * figure when it has one, else [DailyCalorieEstimator.effectiveActiveCalories].
         * Drives the calorie goal ring, whose goal ([UserGoalEntity.calories]) is in the same
         * active-energy units. Null when the row has neither a device figure nor an estimate.
         */
        val effectiveActiveCalories: Double? = null,
        val stepGoal: Int = UserGoalEntity.DEFAULT_STEPS,
        val activeMinutesGoal: Int = 45,
        val distanceGoalMeters: Double = UserGoalEntity.DEFAULT_DISTANCE_METERS,
        val caloriesGoal: Int = UserGoalEntity.DEFAULT_CALORIES,
        val sleepMinutesGoal: Int = 480,
        val workoutsPerWeekGoal: Int = 4,
    )

    private val _state = MutableStateFlow(ActivityState())
    val state: StateFlow<ActivityState> = _state.asStateFlow()
    private val todayStart = MutableStateFlow(TimeUtil.startOfTodayLocal())
    /** The day the dashboard is looking at; [currentDayValues] handles today's own rollover. */
    private val shownDayStart = MutableStateFlow(TimeUtil.startOfTodayLocal())

    private val db = db
    val trendsDays: kotlinx.coroutines.flow.Flow<List<ActivityDailyEntity>> = db.activityDailyDao().recentFlow(366)

    fun refreshCurrentDay() {
        todayStart.value = TimeUtil.startOfTodayLocal()
        // A resume lands the user back on today, where they left the app from.
        jumpToOffset(0)
        // Re-read the pager bound too: it was computed once at init, so days synced (or a
        // midnight rolled) since then would stay out of reach until the ViewModel was rebuilt.
        viewModelScope.launch { refreshMaxDayOffset() }
    }

    init {
        viewModelScope.launch {
            combine(
                db.activityDailyDao().recentFlow(7),
                stepSourcePrefs.preferPhoneFlow(),
            ) { days, preferPhone -> days to preferPhone }.collect { (days, preferPhone) ->
                _state.update { it.copy(recentDays = com.pulseloop.data.DisplaySteps.project(days, preferPhone)) }
            }
        }
        viewModelScope.launch {
            combine(
                currentDayValues(todayStart, db.activityDailyDao()::byDayFlow),
                stepSourcePrefs.preferPhoneFlow(),
            ) { day, preferPhone -> day to preferPhone }.collect { (day, preferPhone) ->
                _state.update { it.copy(today = com.pulseloop.data.DisplaySteps.project(day, preferPhone)) }
            }
        }
        viewModelScope.launch {
            combine(
                shownDayStart.flatMapLatest { day -> db.activityDailyDao().byDayFlow(day) },
                stepSourcePrefs.preferPhoneFlow(),
            ) { day, preferPhone -> day to preferPhone }.collect { (day, preferPhone) ->
                // Effective calories for the shown day — same read path as the Today card
                // (see TodayViewModel's init), so both screens agree. Reading `day.calories`
                // straight off the row would surface the ring's value for ring modes, but
                // for phone-sourced rows it would show the estimator's own fill-in — or, on
                // older rows, the hardcoded `steps * 0.04` placeholder — as if it were a
                // device-reported figure. [DailyCalorieEstimator.effectiveCalories] handles
                // both cases: device figure when there is one, else BMR + active estimate.
                val profile = db.userProfileDao().get()?.let {
                    DailyCalorieEstimator.Profile(it.sex, it.age, it.weightKg, it.heightCm)
                }
                val calories = day?.let { row ->
                    profile?.let { DailyCalorieEstimator.effectiveCalories(row, it) }
                        ?: DailyCalorieEstimator.deviceReportedCalories(row)
                }
                // The active-energy read: no profile needed — this is either the device's own
                // figure or the stored estimate, both already net of BMR. See the state field's
                // KDoc for why the ring uses this and the metric text does not.
                val activeCalories = day?.let { DailyCalorieEstimator.effectiveActiveCalories(it) }
                _state.update {
                    it.copy(
                        daySummary = com.pulseloop.data.DisplaySteps.project(day, preferPhone),
                        effectiveCalories = calories,
                        effectiveActiveCalories = activeCalories,
                    )
                }
            }
        }
        viewModelScope.launch {
            db.activitySessionDao().recentFlow(200).collect { sessions ->
                _state.update { it.copy(finishedWorkouts = sessions.filter { s -> s.statusRaw == "finished" }) }
            }
        }
        viewModelScope.launch { refreshMaxDayOffset() }
        // Reactive: goals saved from onboarding/Settings show up without a manual reload.
        viewModelScope.launch {
            try {
                db.userGoalDao().getFlow().collect { if (it != null) reloadGoals() }
            } catch (_: Exception) {}
        }
    }

    /**
     * The individual buckets behind one day's total, newest first (issue #70).
     *
     * A ring logs activity in intraday blocks, so a day's steps are a couple of dozen rows rather
     * than one figure — which is what makes a single inflated block (the ring carried rather than
     * worn, a rough car journey) removable at all.
     */
    suspend fun bucketsForDay(day: Long): List<ActivityBucketEntity> =
        try { db.activityBucketDao().byDay(day).sortedByDescending { it.startEpoch } }
        catch (_: Exception) { emptyList() }

    /** Most common observed bucket duration (1–60 min) across recent synced buckets, or null if none have endEpoch yet (#152). */
    suspend fun observedBucketDurationMs(): Long? = try {
        com.pulseloop.service.SleepTailSuggestionDetector.observedStepBucketDurationMs(
            db.activityBucketDao().recentWithEndEpoch(60),
        )
    } catch (_: Exception) {
        null
    }

    /** Delete one bucket and restate its day. Returns the day's remaining buckets. */
    suspend fun deleteBucket(startEpoch: Long): List<ActivityBucketEntity> {
        val day = TimeUtil.startOfDayLocal(startEpoch)
        try { ActivityBucketDeletion.delete(db, startEpoch) } catch (_: Exception) {}
        // The daily-total flows are reactive; only the live "today" pointer needs a nudge, and
        // only when the deleted day IS today — a past-day deletion must not yank the dashboard
        // back from the day the user is inspecting (issue #76).
        if (day == TimeUtil.startOfTodayLocal()) todayStart.value = day
        return bucketsForDay(day)
    }

    // ── Day navigation (issue #76 — mirrors SleepViewModel's, iOS #84) ──

    /** Step to an older (older = true) or newer day, clamped to [0, maxDayOffset]. */
    fun stepDay(older: Boolean) = jumpToOffset(_state.value.dayOffset + if (older) 1 else -1)

    /** Jump to the day at [dayMillis] (a local-midnight key), clamped to the valid range. */
    fun jumpToDay(dayMillis: Long) {
        val today = TimeUtil.startOfTodayLocal()
        jumpToOffset(((today - TimeUtil.startOfDayLocal(dayMillis)) / 86_400_000L).toInt())
    }

    /** Return the dashboard to today. */
    fun resetToToday() = jumpToOffset(0)

    private fun jumpToOffset(target: Int) {
        val clamped = target.coerceIn(0, _state.value.maxDayOffset)
        val shown = TimeUtil.startOfTodayLocal() - clamped * 86_400_000L
        shownDayStart.value = shown
        _state.update { it.copy(dayOffset = clamped, shownDay = shown) }
    }

    /** Recompute the pager bound: a week before the earliest stored day, one-year floor.
    *  Mirrors SleepViewModel.maxDayOffset; 0 (locked to today) when nothing is stored. */
    private suspend fun refreshMaxDayOffset() {
        val earliest = try { db.activityDailyDao().earliestDay() } catch (_: Exception) { null }
        val maxOffset = if (earliest == null) 0 else {
            val today = TimeUtil.startOfTodayLocal()
            val floor = maxOf(earliest - 7 * 86_400_000L, today - 365 * 86_400_000L)
            ((today - floor) / 86_400_000L).toInt().coerceAtLeast(0)
        }
        _state.update { it.copy(maxDayOffset = maxOffset) }
    }

    suspend fun reloadGoals() {
        try {
            db.userGoalDao().get()?.let { goal ->
                _state.update { it.copy(
                    stepGoal = goal.steps,
                    activeMinutesGoal = goal.activeMinutes,
                    distanceGoalMeters = goal.distanceMeters,
                    caloriesGoal = goal.calories,
                    sleepMinutesGoal = goal.sleepMinutes,
                    workoutsPerWeekGoal = goal.workoutsPerWeek,
                ) }
            }
        } catch (_: Exception) {}
    }

    suspend fun saveGoals(steps: Int, activeMinutes: Int, sleepMinutes: Int, workoutsPerWeek: Int) {
        val existing = try { db.userGoalDao().get() } catch (_: Exception) { null }
        db.userGoalDao().upsert(
            (existing ?: UserGoalEntity()).copy(
                steps = steps,
                activeMinutes = activeMinutes,
                sleepMinutes = sleepMinutes,
                workoutsPerWeek = workoutsPerWeek,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        reloadGoals()
    }
}

/**
 * VitalsViewModel — reads Room data for the Vitals screen.
 * Ported from MetricsService.metricRange in PulseServices.swift.
 * Uses reactive polling so data appears as soon as the ring syncs.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
class VitalsViewModel(
    private val db: PulseLoopDatabase,
    private val apiKeyStore: ApiKeyStore? = null,
    private val scheduledSpo2Prefs: com.pulseloop.settings.ScheduledSpo2Prefs? = null,
) : ViewModel() {
    data class VitalsState(
        val hrSamples: List<Double> = emptyList(),
        val spo2Samples: List<Double> = emptyList(),
        /** The 24 h SpO₂ series holds hourly readings this ring computed from heart rate rather than
         *  measured (issue #103). Never shown unlabelled. Spot readings never set it. */
        val spo2IsEstimated: Boolean = false,
        val hrvSamples: List<Double> = emptyList(),
        val stressSamples: List<Double> = emptyList(),
        /** The stress series came from HRV, not from the ring (issue #67). Never shown unlabelled. */
        val stressIsDerived: Boolean = false,
        val fatigueSamples: List<Double> = emptyList(),
        val tempSamples: List<Double> = emptyList(),
        val latestHr: Int? = null,
        val restingHr: Double? = null,
        val latestSpo2: Int? = null,
        val latestHrv: Double? = null,
        val latestStress: Double? = null,
        val latestFatigue: Double? = null,
        val latestTemp: Double? = null,
        val bpSystolic: Int? = null,
        val bpDiastolic: Int? = null,
        val bloodSugar: Double? = null,
        val bpSysSamples: List<Double> = emptyList(),
        val bpDiaSamples: List<Double> = emptyList(),
        val glucoseSamples: List<Double> = emptyList(),
        // Timestamped copies of the sample lists above, for VitalsCardFactory (trend/staleness
        // math needs real timestamps). Same rows, same order, same offsets applied.
        val hrSeries: List<VitalSample> = emptyList(),
        val spo2Series: List<VitalSample> = emptyList(),
        val hrvSeries: List<VitalSample> = emptyList(),
        val stressSeries: List<VitalSample> = emptyList(),
        val fatigueSeries: List<VitalSample> = emptyList(),
        val tempSeries: List<VitalSample> = emptyList(),
        val bpSysSeries: List<VitalSample> = emptyList(),
        val bpDiaSeries: List<VitalSample> = emptyList(),
        val glucoseSeries: List<VitalSample> = emptyList(),
        /** 24h max HR, for the HR card's "Peak" subtitle. */
        val peakHr: Double? = null,
        /** Physiology inputs (age/sex) from the stored user profile — shifts reference ranges. */
        val profile: UserPhysiologyProfile = UserPhysiologyProfile.UNKNOWN,
        /** A cuff reference (BP adjust offsets) has been entered in Settings. */
        val hasBPReference: Boolean = false,
        /** A glucose reference/offset has been entered in Settings. */
        val isGlucoseCalibrated: Boolean = false,
        val supportsHrv: Boolean = false,
        val supportsStress: Boolean = false,
        val supportsFatigue: Boolean = false,
        val supportsTemp: Boolean = false,
        val supportsBP: Boolean = false,
        val supportsGlucose: Boolean = false,
        val supportsManualHr: Boolean = false,
        val supportsManualSpo2: Boolean = false,
    )

    private val _state = MutableStateFlow(VitalsState())
    val state: StateFlow<VitalsState> = _state.asStateFlow()

    init {
        // Room is the display source of truth. Rebuild after inserts commit so a manual reading
        // cannot lose a race between the coordinator seeing its event and the persistence
        // subscriber writing it. Debounce coalesces large history batches into one rebuild.
        viewModelScope.launch {
            db.measurementDao().changeFlow().debounce(250).collect {
                try { refresh(db) } catch (_: Exception) {}
            }
        }
        // Poll every 5 seconds so data appears as the ring syncs history
        viewModelScope.launch {
            while (true) {
                try { refresh(db) } catch (_: Exception) {}
                kotlinx.coroutines.delay(5000)
            }
        }
    }

    /** Force an immediate refresh — call right after a spot measurement completes so the
     *  new value appears at once instead of waiting for the next poll tick. */
    fun refreshNow() {
        viewModelScope.launch { try { refresh(db) } catch (_: Exception) {} }
    }

    private suspend fun refresh(db: PulseLoopDatabase) {
        _state.value = buildState(db, apiKeyStore, scheduledSpo2Prefs)
    }

    companion object {

    /**
     * The full Vitals-state assembly, extracted so it is shared verbatim between the screen's
     * polling refresh and the home-screen-widget publisher
     * ([com.pulseloop.widgets.WidgetSnapshotPublisher]) — a widget tile is built from exactly the
     * same series fetches, offsets, and capability gating as its Vitals/Today card.
     */
    suspend fun buildState(
        db: PulseLoopDatabase,
        apiKeyStore: ApiKeyStore? = null,
        scheduledSpo2Prefs: com.pulseloop.settings.ScheduledSpo2Prefs? = null,
    ): VitalsState {
        val now = System.currentTimeMillis()
        val twentyFourHoursAgo = now - 24 * 3600_000L
        val device = db.deviceDao().current()
        val caps = device?.capabilities ?: setOf(
            com.pulseloop.ring.WearableCapability.HEART_RATE,
            com.pulseloop.ring.WearableCapability.SPO2,
            com.pulseloop.ring.WearableCapability.STEPS,
            com.pulseloop.ring.WearableCapability.SLEEP,
            com.pulseloop.ring.WearableCapability.BATTERY,
        )

        // iOS `rangeSamples`: demo mode charts the FULL seeded history (per kind) instead of the
        // 24h window — that's what makes sparse demo series (daily HRV/temp) render as the
        // month-long scatter the Simulator shows. Real ring data keeps the 24h window.
        //
        // Which mode applies is decided by whether the ring has synced THIS kind, not by whether
        // demo rows exist (`DemoDataPolicy`). Keying it off `hasDemo` alone was fine while a
        // connect purged demo rows; since PR #52 it isn't — one reseed would otherwise pin every
        // chart to demo-mode full history, over a demo/real interleaved series, forever.
        suspend fun series(kind: MeasurementKind): List<com.pulseloop.data.entity.MeasurementEntity> = when {
            db.measurementDao().hasReal(kind.name) ->
                db.measurementDao().rangeReal(kind.name, twentyFourHoursAgo, now)
            db.measurementDao().hasDemo(kind.name) ->
                db.measurementDao().range(kind.name, 0, Long.MAX_VALUE)
            else -> emptyList()
        }

        val hr = series(MeasurementKind.HEART_RATE)
        val spo2 = series(MeasurementKind.SPO2)
        val hrv = if (caps.contains(WearableCapability.HRV)) series(MeasurementKind.HRV) else emptyList()
        val stress = if (caps.contains(WearableCapability.STRESS)) series(MeasurementKind.STRESS) else emptyList()
        val fatigue = if (caps.contains(WearableCapability.FATIGUE)) series(MeasurementKind.FATIGUE) else emptyList()
        val temp = if (caps.contains(WearableCapability.TEMPERATURE)) series(MeasurementKind.TEMPERATURE) else emptyList()
        val bpSys = if (caps.contains(WearableCapability.BLOOD_PRESSURE)) series(MeasurementKind.BLOOD_PRESSURE_SYSTOLIC) else emptyList()
        val bpDia = if (caps.contains(WearableCapability.BLOOD_PRESSURE)) series(MeasurementKind.BLOOD_PRESSURE_DIASTOLIC) else emptyList()
        val glucoseOffset = apiKeyStore?.glucoseOffsetMgdl ?: 0.0
        val gluc = if (caps.contains(WearableCapability.BLOOD_SUGAR)) series(MeasurementKind.BLOOD_SUGAR) else emptyList()
        val userProfile = db.userProfileDao().get()

        // Issue #67: a ring whose hardware never answers a stress query (the R100 — 22 sends, 0
        // replies) advertises STRESS anyway, because the capability list is a static per-family
        // constant rather than something that ring confirmed, and the user gets a card that can
        // never fill. Where the ring returns HRV but no stress at all, derive one — labelled as
        // derived everywhere it is shown, because the ring did not measure it.
        //
        // "No stress at all" is a question about the ring, so it is asked of the whole history and
        // not of this 24 h window. An empty window happens for ordinary reasons — the monitor
        // switched off for a day, a ring re-paired this morning, a quiet night — and on a ring that
        // *does* measure stress the card would then show a derived number under the footnote "your
        // ring doesn't measure stress", which is simply false about that ring.
        val hrvValues = hrv.map { it.value }
        val ringEverReportedStress = db.measurementDao().hasReal(MeasurementKind.STRESS.name)
        val derived = if (stress.isEmpty() && !ringEverReportedStress && hrvValues.isNotEmpty())
            DerivedStress.scored(hrvValues) else emptyList()
        // Scores carry the timestamp of the HRV reading each was derived from — the chart, the
        // card's headline value and its gauge all read the series, so a value list on its own left
        // every one of them empty under a footnote saying where the number came from.
        val derivedStressSeries = derived.map { (i, score) -> VitalSample(hrv[i].timestamp, score.toDouble()) }
        val derivedStress = derivedStressSeries.map { it.value }

        // Issue #103: a ring whose hourly SpO₂ is a fixed function of its heart rate presents that
        // as a measurement unless we say otherwise. Judged from this ring's own history (not its
        // family), and only hourly composite rows qualify — a spot reading is a real measurement.
        val spo2Estimated = if (spo2.isEmpty()) emptySet()
            else EstimatedSpo2.estimatedTimestamps(db.measurementDao(), twentyFourHoursAgo, now, now)

        val hideEstimated = scheduledSpo2Prefs?.hideEstimated ?: false
        val displayedSpo2 = if (hideEstimated && spo2Estimated.isNotEmpty()) {
            spo2.filterNot { it.timestamp in spo2Estimated }
        } else {
            spo2
        }

        return VitalsState(
            hrSamples = hr.map { it.value },
            spo2Samples = displayedSpo2.map { it.value },
            spo2IsEstimated = !hideEstimated && displayedSpo2.any { it.timestamp in spo2Estimated },
            hrvSamples = hrv.map { it.value },
            stressSamples = stress.map { it.value }.ifEmpty { derivedStress },
            stressIsDerived = stress.isEmpty() && derivedStress.isNotEmpty(),
            fatigueSamples = fatigue.map { it.value },
            tempSamples = temp.map { it.value },
            latestHr = hr.lastOrNull()?.value?.toInt(),
            restingHr = HeartRateZones.restingHeartRate(hr.map { it.value }),
            latestSpo2 = displayedSpo2.lastOrNull()?.value?.toInt(),
            latestHrv = hrv.lastOrNull()?.value,
            latestStress = stress.lastOrNull()?.value ?: derivedStress.lastOrNull(),
            latestFatigue = fatigue.lastOrNull()?.value,
            latestTemp = temp.lastOrNull()?.value,
            // Latest = the series' last sample (iOS `inputs.systolic.last`) — demo seeds today's
            // fixed-hour readings which a `timestamp <= now` probe would skip. Falls back to the
            // repo's latest row when the window is empty.
            bpSystolic = (bpSys.lastOrNull()?.value ?: db.measurementDao().latest(MeasurementKind.BLOOD_PRESSURE_SYSTOLIC.name))?.toInt()
                ?.plus(apiKeyStore?.bpAdjustSystolic ?: 0),
            bpDiastolic = (bpDia.lastOrNull()?.value ?: db.measurementDao().latest(MeasurementKind.BLOOD_PRESSURE_DIASTOLIC.name))?.toInt()
                ?.plus(apiKeyStore?.bpAdjustDiastolic ?: 0),
            bloodSugar = (gluc.lastOrNull()?.value ?: db.measurementDao().latest(MeasurementKind.BLOOD_SUGAR.name))
                ?.plus(glucoseOffset),
            bpSysSamples = bpSys.map { it.value },
            bpDiaSamples = bpDia.map { it.value },
            glucoseSamples = gluc.map { it.value + glucoseOffset },
            hrSeries = hr.map { VitalSample(it.timestamp, it.value) },
            spo2Series = displayedSpo2.map { VitalSample(it.timestamp, it.value) },
            hrvSeries = hrv.map { VitalSample(it.timestamp, it.value) },
            stressSeries = stress.map { VitalSample(it.timestamp, it.value) }.ifEmpty { derivedStressSeries },
            fatigueSeries = fatigue.map { VitalSample(it.timestamp, it.value) },
            tempSeries = temp.map { VitalSample(it.timestamp, it.value) },
            bpSysSeries = bpSys.map { VitalSample(it.timestamp, it.value) },
            bpDiaSeries = bpDia.map { VitalSample(it.timestamp, it.value) },
            glucoseSeries = gluc.map { VitalSample(it.timestamp, it.value + glucoseOffset) },
            peakHr = hr.maxOfOrNull { it.value },
            profile = apiKeyStore.physiologyProfile(userProfile),
            // "Reference entered" ⇔ a non-zero calibration offset in Settings (0 = not set).
            hasBPReference = (apiKeyStore?.bpAdjustSystolic ?: 0) != 0 || (apiKeyStore?.bpAdjustDiastolic ?: 0) != 0,
            isGlucoseCalibrated = glucoseOffset != 0.0 || (apiKeyStore?.glucoseRefMgdl ?: 0.0) != 0.0,
            supportsHrv = caps.contains(WearableCapability.HRV),
            supportsStress = caps.contains(WearableCapability.STRESS),
            supportsFatigue = caps.contains(WearableCapability.FATIGUE),
            supportsTemp = caps.contains(WearableCapability.TEMPERATURE),
            supportsBP = caps.contains(WearableCapability.BLOOD_PRESSURE),
            supportsGlucose = caps.contains(WearableCapability.BLOOD_SUGAR),
            supportsManualHr = caps.contains(WearableCapability.MANUAL_HEART_RATE),
            supportsManualSpo2 = caps.contains(WearableCapability.MANUAL_SPO2),
        )
    }

    }
}

/**
 * Build the [UserPhysiologyProfile] from the stored profile row plus the app-side physiology prefs
 * (iOS #35). Nullable receiver so the (rare) no-store path still yields a sensible default profile.
 * The tri-state Settings values (`Boolean?`) collapse to the engine's non-null flags: null/false
 * both mean "no adjustment", only true tightens/relaxes a range.
 *
 * Takes the whole [UserProfileEntity] rather than just age/sex so the iOS #95 HR-zone fields travel
 * with it — dropping them here left [VitalsThresholdEngine] with a null baseline and no way to see
 * the user's chosen mode or custom boundaries, so every zone computation took the default branch.
 */
private fun ApiKeyStore?.physiologyProfile(profile: UserProfileEntity?): UserPhysiologyProfile =
    UserPhysiologyProfile.fromProfile(
        profile?.age, profile?.sex,
        athleteMode = this?.athleteMode ?: false,
        altitudeMeters = this?.altitudeMeters,
        usesBetaBlockers = this?.usesBetaBlockers == true,
        hasKnownLungCondition = this?.hasKnownLungCondition == true,
        preferredGlucoseUnit = this?.preferredGlucoseUnit ?: com.pulseloop.service.GlucoseUnit.MGDL,
        hrZoneModeRaw = profile?.hrZoneModeRaw ?: "auto",
        hrRestingBaseline = profile?.hrRestingBaseline,
        hrCustomLowUpper = profile?.hrCustomLowUpper,
        hrCustomAthleticUpper = profile?.hrCustomAthleticUpper,
        hrCustomElevatedStart = profile?.hrCustomElevatedStart,
        hrCustomHighStart = profile?.hrCustomHighStart,
    )

/**
 * The one [VitalsCardFactory.Inputs] construction from a [VitalsViewModel.VitalsState], shared by
 * the Today grid, the Vitals screen, and the widget snapshot publisher so all three feed the
 * factory identically (iOS TodayStore parity).
 */
fun VitalsViewModel.VitalsState.toCardInputs(units: UnitSystem): VitalsCardFactory.Inputs =
    VitalsCardFactory.Inputs(
        hr = hrSeries,
        spo2 = spo2Series,
        hrv = hrvSeries,
        stress = stressSeries,
        fatigue = fatigueSeries,
        temperature = tempSeries,
        systolic = bpSysSeries,
        diastolic = bpDiaSeries,
        glucose = glucoseSeries,
        latestHr = latestHr?.toDouble(),
        latestSpo2 = latestSpo2?.toDouble(),
        spo2Estimated = spo2IsEstimated,
        restingHr = restingHr,
        peakHr = peakHr,
        unitSystem = units,
        hasBPReference = hasBPReference,
        isGlucoseCalibrated = isGlucoseCalibrated,
    )

/**
 * CoachViewModel — wires the coach orchestrator to the UI.
 */
class CoachViewModel(
    private val db: PulseLoopDatabase,
    private val orchestrator: com.pulseloop.coach.orchestration.CoachOrchestrator,
    /**
     * Resolves the current step-source preference (review item 5, PR #98). Injected as a lambda
     * rather than a `StepSourcePrefs` so the VM stays context-free like [attachmentPayloads];
     * the lambda is called per turn so a toggle made mid-session is reflected on the next turn.
     */
    private val preferPhone: () -> Boolean = { false },
    /** Resolves staged attachment refs to wire payloads (injected so the VM stays context-free). */
    private val attachmentPayloads: (List<com.pulseloop.coach.attachments.CoachAttachmentRef>) -> List<com.pulseloop.coach.attachments.CoachImagePayload> = { emptyList() },
    /** Opt-in city + weather (iOS #65d), injected so the VM stays context-free like [attachmentPayloads]. */
    private val environmentSnapshot: suspend () -> com.pulseloop.coach.context.EnvironmentContext? = { null },
    /** Deletes the image files behind attachment refs, when their conversation is deleted (issue #131). */
    private val deleteAttachments: (List<com.pulseloop.coach.attachments.CoachAttachmentRef>) -> Unit = {},
) : ViewModel() {
    data class CoachState(
        val messages: List<ChatMessage> = emptyList(),
        val isThinking: Boolean = false,
        val error: String? = null,
        /** The thread on screen, so the history sheet can mark it (issue #131). */
        val conversationId: String? = null,
    )

    data class ChatMessage(
        val role: String,
        val text: String,
        /** Image attachments on a user turn (iOS #31); thumbnails render from the stored files. */
        val attachments: List<com.pulseloop.coach.attachments.CoachAttachmentRef> = emptyList(),
        /** A failed turn — render as a distinct error bubble showing the real provider error
         *  (code + reason) instead of the generic fallback. See [sendMessage]. */
        val isError: Boolean = false,
        /** The persisted row's id, null for the client-side-only greeting. Lets
         *  [CoachToolTraceDisclosure] (iOS #65c) query `coach_tool_calls` by messageId. */
        val id: String? = null,
    )

    private val greeting get() = ChatMessage("assistant", L10n.get(R.string.coach_greeting))

    private val _state = MutableStateFlow(CoachState(messages = listOf(greeting)))
    val state: StateFlow<CoachState> = _state.asStateFlow()

    /** The thread every persisted message/tool-call is written under. Holds the full row (not just
     *  the id) so bumping `updatedAt` in [sendMessage] can `.copy(...)` it without clobbering
     *  `createdAt`/`title` back to their defaults. Populated by [loadOrCreateConversation]. */
    private var currentConversation: CoachConversationEntity = CoachConversationEntity()

    /** [sendMessage] joins this before writing anything, so a message insert can never race ahead
     *  of its parent conversation row landing (the `coach_messages.conversationId` foreign key
     *  would otherwise throw if the row isn't there yet). Reassigned by [newConversation] too. */
    private var conversationReady: kotlinx.coroutines.Job =
        viewModelScope.launch { loadOrCreateConversation() }

    /** Resume the most recent conversation's persisted messages (iOS/SwiftData parity — chat
     *  history now survives process death), or start a fresh persisted thread if there is none
     *  yet / the most recent one is empty. The canned greeting is never persisted (client-side
     *  placeholder only, mirrors iOS), so an existing-but-empty conversation still shows it. */
    private suspend fun loadOrCreateConversation() {
        val existing = db.coachConversationDao().recent(limit = 1).firstOrNull()
        if (existing != null) {
            show(existing)
            return
        }
        currentConversation = CoachConversationEntity()
        db.coachConversationDao().upsert(currentConversation)
        _state.update { it.copy(conversationId = currentConversation.id) }
    }

    /** Make [conversation] the active thread and show its persisted messages (or the greeting). */
    private suspend fun show(conversation: CoachConversationEntity) {
        currentConversation = conversation
        val messages = db.coachMessageDao().forConversation(conversation.id)
        _state.value = CoachState(
            messages = if (messages.isEmpty()) listOf(greeting) else messages.map { m -> m.toChatMessage() },
            conversationId = conversation.id,
        )
    }

    /** Past conversations for the history sheet (issue #131), newest first, empty ones left out. */
    val history: Flow<List<com.pulseloop.data.dao.CoachConversationSummary>> =
        db.coachConversationDao().historyFlow()

    /**
     * Reopen a past conversation (issue #131). A turn still in flight on the old thread keeps
     * going and is stored under it; it just no longer lands on screen (see [sendMessage]).
     */
    fun openConversation(id: String) {
        if (id == currentConversation.id) return
        conversationReady = viewModelScope.launch {
            val conversation = db.coachConversationDao().byId(id) ?: return@launch
            show(conversation)
        }
    }

    /** Delete one conversation with its messages, tool-call trace and attached images (issue #131).
     *  Deleting the one on screen starts a new thread in its place. */
    fun deleteConversation(id: String) {
        val wasCurrent = id == currentConversation.id
        if (wasCurrent) newConversation()
        viewModelScope.launch {
            val attachments = db.coachMessageDao().attachmentsJsonFor(id)
            db.withTransaction {
                db.coachToolCallDao().deleteForConversation(id)
                db.coachMessageDao().deleteForConversation(id)
                db.coachConversationDao().deleteById(id)
            }
            deleteAttachments(attachments.flatMap { com.pulseloop.coach.attachments.CoachAttachmentRef.decode(it) })
        }
    }

    /** Delete every conversation (issue #131) and start a new one. */
    fun deleteAllConversations() {
        viewModelScope.launch {
            conversationReady.join()
            val attachments = db.coachMessageDao().allAttachmentsJson()
            db.withTransaction {
                db.coachToolCallDao().deleteAll()
                db.coachMessageDao().deleteAll()
                db.coachConversationDao().deleteAll()
            }
            deleteAttachments(attachments.flatMap { com.pulseloop.coach.attachments.CoachAttachmentRef.decode(it) })
            newConversation()
        }
    }

    /** The active thread's id, for the usage sheet — a one-shot fetch when the sheet opens rather
     *  than a live Flow, since "usage so far" doesn't need to update while the sheet is open. */
    fun currentConversationId(): String = currentConversation.id

    /** Tool-call trace for one assistant/error bubble (iOS #65c CoachToolTraceDisclosure), ordered
     *  by turn sequence. A live Flow (not one-shot) since the bubble can render before the trace
     *  insert lands. */
    fun toolCallsForMessage(messageId: String): Flow<List<CoachToolCallEntity>> =
        db.coachToolCallDao().forMessageFlow(messageId)

    /** Conversation + message rows for the usage sheet. [currentConversation] is always kept
     *  fresh by [sendMessage]'s touch, so no extra DAO round-trip is needed for it. */
    suspend fun usageSnapshot(): Pair<CoachConversationEntity, List<CoachMessageEntity>> =
        currentConversation to db.coachMessageDao().forConversation(currentConversation.id)

    private fun CoachMessageEntity.toChatMessage() = ChatMessage(
        // Persisted role is "error" (not "assistant") for a failed turn (see sendMessage) —
        // map back to an assistant bubble with isError set, matching the in-memory shape.
        role = if (role == "error") "assistant" else role, text = body,
        attachments = com.pulseloop.coach.attachments.CoachAttachmentRef.decode(attachmentsJson),
        isError = role == "error",
        id = id,
    )

    /** Reset to a fresh thread (iOS CoachView "+" button). Starts a NEW persisted conversation —
     *  the old one's rows are left in Room untouched, not deleted. */
    fun newConversation() {
        currentConversation = CoachConversationEntity()
        _state.value = CoachState(messages = listOf(greeting), conversationId = currentConversation.id)
        conversationReady = viewModelScope.launch { db.coachConversationDao().upsert(currentConversation) }
    }

    fun sendMessage(
        userText: String,
        attachments: List<com.pulseloop.coach.attachments.CoachAttachmentRef> = emptyList(),
    ) {
        _state.update { it.copy(
            messages = it.messages + ChatMessage("user", userText, attachments),
            isThinking = true, error = null,
        ) }
        viewModelScope.launch {
            conversationReady.join()
            // Captured once here: if the user starts a new thread ("+") while this turn is still
            // in flight, the reply must still land on the conversation it was asked in, not
            // whichever one is active by the time the provider responds.
            val conversation = currentConversation
            val conversationId = conversation.id
            db.coachMessageDao().insert(CoachMessageEntity(
                conversationId = conversationId, role = "user", body = userText,
                attachmentsJson = com.pulseloop.coach.attachments.CoachAttachmentRef.encode(attachments),
            ))
            try {
                val packet = com.pulseloop.coach.context.CoachContextBuilder.build(
                    db,
                    preferPhone = preferPhone(),
                    environment = environmentSnapshot(),
                )
                // Drop error bubbles: they're app-generated diagnostics (a provider HTTP error),
                // not real assistant turns. Replaying them as assistant history would feed the
                // model garbage like "Coach error · HTTP 404 …" as if it had said it.
                val prior = _state.value.messages.dropLast(1).filter { !it.isError }
                // Replay images only on the most recent prior user turn that has attachments,
                // keeping context coherent without ballooning payloads with old base64.
                val lastAttached = prior.indexOfLast { it.role == "user" && it.attachments.isNotEmpty() }
                val priorMessages = prior.mapIndexed { i, m ->
                    com.pulseloop.coach.orchestration.CoachOrchestrator.PriorMessage(
                        m.role, m.text,
                        images = if (i == lastAttached) attachmentPayloads(m.attachments) else emptyList(),
                    )
                }
                val result = orchestrator.runTurn(
                    userText, packet, priorMessages,
                    userImages = attachmentPayloads(attachments),
                )
                // A failed turn returns a FIXED fallback string in `result.assistant`; showing
                // only that made every failing question look like "the same answer every time"
                // and hid the real cause (e.g. a model the key can't access, or a `reasoning`
                // field a non-reasoning model rejects). Surface `result.error` instead so the
                // user sees the actual provider code + reason and can act on it.
                val turnError = result.error
                val assistantMessageId = java.util.UUID.randomUUID().toString()
                val reply = if (turnError != null) {
                    ChatMessage("assistant", turnError.plainText, isError = true, id = assistantMessageId)
                } else {
                    ChatMessage("assistant", result.assistant.plainText, id = assistantMessageId)
                }
                // The red error bubble (above) already carries the code + reason; don't also set
                // `error`, or CoachScreen renders a duplicate "Error: <code>" footer for the same
                // failure. `error` stays null here and is reserved for the catch-block path below,
                // which shows a plain (non-error-bubble) apology and needs the footer.
                // Only onto the thread it was asked in: after "+" or opening another conversation
                // mid-turn, the reply is stored under its own thread but not shown on this one.
                if (currentConversation.id == conversationId) {
                    _state.update { it.copy(
                        messages = it.messages + reply,
                        isThinking = false,
                    ) }
                }
                // A failed turn still burned tokens, so it's persisted too (role "error", not
                // "assistant") — the context-replay filter above keys off isError, not the
                // persisted role, so this doesn't leak into future prompts.
                // Deleted while the provider was answering (issue #131): storing the reply and
                // touching the row below would bring the conversation back with half its turn.
                if (db.coachConversationDao().byId(conversationId) == null) return@launch
                val persistedRole = if (reply.isError) "error" else "assistant"
                val usage = result.usage
                // Cost prefers the provider-reported figure (OpenRouter); else the catalog
                // estimate. Both are null when the model is unknown/on-device/no usage reported —
                // the usage sheet shows "cost unavailable" rather than a wrong number.
                val cost = usage?.reportedCostUSD
                    ?: usage?.let {
                        com.pulseloop.coach.usage.CoachPricingCatalog.cost(
                            result.modelUsed, it, result.providerUsed)
                    }
                db.coachMessageDao().insert(CoachMessageEntity(
                    id = assistantMessageId, conversationId = conversationId,
                    role = persistedRole, body = reply.text,
                    inputTokens = usage?.inputTokens, outputTokens = usage?.outputTokens,
                    costUSD = cost,
                    modelUsed = result.modelUsed.ifEmpty { null },
                    providerUsed = result.providerUsed.ifEmpty { null },
                ))
                result.trace.forEachIndexed { index, call ->
                    db.coachToolCallDao().insert(CoachToolCallEntity(
                        conversationId = conversationId, messageId = assistantMessageId,
                        toolName = call.toolName, outputJSON = call.resultSummary,
                        label = call.label, statusRaw = call.status, sequence = index,
                    ))
                }
                val touched = conversation.copy(
                    updatedAt = System.currentTimeMillis(),
                    totalInputTokens = conversation.totalInputTokens + (usage?.inputTokens ?: 0),
                    totalOutputTokens = conversation.totalOutputTokens + (usage?.outputTokens ?: 0),
                    totalCostUSD = conversation.totalCostUSD + (cost ?: 0.0),
                )
                db.coachConversationDao().upsert(touched)
                // Only refresh the in-memory cache if this is still the active thread — a
                // "+" tap mid-turn already moved `currentConversation` on to a newer one.
                if (currentConversation.id == conversationId) currentConversation = touched
            } catch (e: Exception) {
                if (currentConversation.id == conversationId) {
                    _state.update { it.copy(
                        messages = it.messages + ChatMessage("assistant", L10n.get(R.string.coach_something_wrong, e.message ?: "")),
                        isThinking = false, error = e.message,
                    ) }
                }
            }
        }
    }
}

// ──────────────────────── Vital Detail ────────────────────────

enum class Period(@androidx.annotation.StringRes val labelRes: Int) {
    DAY(R.string.period_today), WEEK(R.string.period_week), MONTH(R.string.period_month)
}

/**
 * VitalDetailViewModel — drives a single-metric detail screen with Today/Week/Month
 * aggregation, trend detection, and stats.
 */
class VitalDetailViewModel(
    private val db: PulseLoopDatabase,
    private val metric: String,
    private val apiKeyStore: ApiKeyStore? = null,
    private val unitSystem: UnitSystem = UnitSystem.METRIC,
    private val scheduledSpo2Prefs: com.pulseloop.settings.ScheduledSpo2Prefs? = null,
) : ViewModel() {

    enum class Trend { UP, DOWN, FLAT }

    data class DetailState(
        val period: Period = Period.DAY,
        /** The shown window's start: local midnight, the week's first day, or the 1st (issue #102). */
        val anchor: Long = VitalPeriods.latestAnchor(Period.DAY, System.currentTimeMillis()),
        /** The shown calendar window `[windowStart, windowEnd)` — the chart's x domain, so it spans
         *  the whole period with gaps where the ring wasn't worn rather than first-to-last reading. */
        val windowStart: Long = 0L,
        val windowEnd: Long = 0L,
        val points: List<Double> = emptyList(),
        val secondary: List<Double> = emptyList(),
        val labels: List<String> = emptyList(),
        val timestamps: List<Long> = emptyList(),
        val latest: Double? = null,
        val min: Double? = null,
        val avg: Double? = null,
        val max: Double? = null,
        val resting: Double? = null,   // heart rate only
        val trend: Trend = Trend.FLAT,
        val thresholds: MetricThresholds? = null,
        /** Profile-aware engine zones (unclamped bounds) for the iOS-style REFERENCE ZONES card. */
        val engineZones: List<com.pulseloop.service.MetricZone> = emptyList(),
        val loading: Boolean = true,
        val isBP: Boolean = false,
        /** The window's individual readings, newest first — the list the user deletes from
         *  (issue #60). Demo/seeded rows are included: a user clearing seeded noise out of a
         *  chart is the same gesture as removing a bad measurement. */
        val readings: List<Reading> = emptyList(),
        /** This chart is derived rather than measured (issue #67; hourly SpO₂ computed from heart
         *  rate, issue #103) — carried so the screen says so.
         *  A derived figure shown as a measurement would be worse than the empty chart it replaces,
         *  which is why it travels with the data instead of being re-inferred at the display layer. */
        val isDerived: Boolean = false,
    )

    /**
     * One reading as the detail list shows it (issue #60).
     *
     * [ids] is a list because a blood-pressure reading is stored as two rows sharing a timestamp,
     * and deleting one without the other would leave a systolic charted against no diastolic.
     * [value]/[secondary] are already in display units, so the list agrees with the chart above it.
     */
    data class Reading(
        val ids: List<String>,
        val timestamp: Long,
        val value: Double,
        val secondary: Double? = null,
        /** True when the ring supplied this from its own log, so a re-sync could restore it —
         *  which is why deleting it also writes a tombstone. Shown as provenance in the list. */
        val fromHistory: Boolean = false,
        /** True when this hourly SpO₂ reading was computed from heart rate rather than measured. */
        val isEstimated: Boolean = false,
    )

    private val _state = MutableStateFlow(DetailState())
    val state: StateFlow<DetailState> = _state.asStateFlow()

    // Derived property for the primary kind(s) of this metric
    private val primaryKind: MeasurementKind? get() {
        val t = MetricThresholdTable.forKey(metric) ?: return null
        return MeasurementKind.entries.firstOrNull { MetricThresholdTable.forKind(it) == t }
    }

    init {
        _state.update { it.copy(thresholds = MetricThresholdTable.forKey(metric), isBP = metric == "bp") }
        // Swap in the same profile-aware engine zones the Vitals cards use, so the detail
        // chart's line/band colors match the dashboard exactly. The static table stays as
        // the fallback (and provides the display range the chart is drawn against).
        viewModelScope.launch {
            try {
                val userProfile = db.userProfileDao().get()
                val physiology = apiKeyStore.physiologyProfile(userProfile)
                engineThresholds(metric, physiology)?.let { engine ->
                    _state.update { it.copy(thresholds = engine) }
                }
            } catch (_: Exception) {}
        }
        viewModelScope.launch { refresh() }
        // Poll every 5s so live syncs appear
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(5000)
                try { refresh() } catch (_: Exception) {}
            }
        }
    }

    /**
     * The Vitals-card zone model (VitalsThresholdEngine) converted into the [MetricThresholds]
     * shape the interactive detail chart consumes — the PR #5 chart machinery is untouched;
     * only the zone table it colors from changes. Open-ended engine bounds clamp to the static
     * table's display range so the bar/domain stay finite.
     */
    private fun engineThresholds(metricKey: String, physiology: UserPhysiologyProfile): MetricThresholds? {
        val kind = engineKind(metricKey) ?: return null
        val base = MetricThresholdTable.forKey(metricKey) ?: return null
        val zones = com.pulseloop.service.VitalsThresholdEngine.zones(kind, physiology)
        if (zones.isEmpty()) return null
        return base.copy(
            zones = zones.map { z ->
                com.pulseloop.ui.components.ThresholdZone(
                    label = z.label,
                    start = z.lower ?: base.displayMin,
                    end = z.upper ?: base.displayMax,
                    color = z.colorToken.toColor(),
                )
            },
        )
    }

    /** The zone-engine metric for a detail-route key. */
    private fun engineKind(metricKey: String): com.pulseloop.service.MetricKind? = when (metricKey) {
        "hr" -> com.pulseloop.service.MetricKind.HEART_RATE
        "spo2" -> com.pulseloop.service.MetricKind.SPO2
        "stress" -> com.pulseloop.service.MetricKind.STRESS
        "fatigue" -> com.pulseloop.service.MetricKind.FATIGUE
        "hrv" -> com.pulseloop.service.MetricKind.HRV
        "temp" -> com.pulseloop.service.MetricKind.TEMPERATURE
        "bp" -> com.pulseloop.service.MetricKind.BLOOD_PRESSURE
        "glucose" -> com.pulseloop.service.MetricKind.GLUCOSE
        else -> null
    }

    fun setPeriod(p: Period) {
        _state.update { it.copy(period = p, anchor = VitalPeriods.latestAnchor(p, System.currentTimeMillis())) }
        viewModelScope.launch { refresh() }
    }

    fun prev() {
        val st = _state.value
        _state.update { it.copy(anchor = VitalPeriods.step(st.period, st.anchor, -1)) }
        viewModelScope.launch { refresh() }
    }

    fun next() {
        if (!canGoForward()) return
        val st = _state.value
        // Clamped: a week anchor set yesterday is a day off today's grid, so one step forward
        // after midnight would otherwise land a window six days into the future.
        val latest = VitalPeriods.latestAnchor(st.period, System.currentTimeMillis())
        _state.update { it.copy(anchor = minOf(VitalPeriods.step(st.period, st.anchor, 1), latest)) }
        viewModelScope.launch { refresh() }
    }

    /** Whether forward navigation is allowed (disabled at the present/latest window). */
    fun canGoForward(): Boolean {
        val st = _state.value
        return st.anchor < VitalPeriods.latestAnchor(st.period, System.currentTimeMillis())
    }

    private suspend fun refresh() {
        val st = _state.value
        val period = st.period
        val anchor = st.anchor
        val (windowStart, windowEnd) = VitalPeriods.window(period, anchor)

        // The previous period, for the trend read. While this period is still in progress, only
        // the same elapsed stretch of the previous one counts: today at 08:00 against all of
        // yesterday would read DOWN every morning (night-time HR against a full day's).
        val now = System.currentTimeMillis()
        val prevStart = VitalPeriods.step(period, anchor, -1)
        val prevEnd = if (now < windowEnd) minOf(windowStart, prevStart + (now - windowStart)) else windowStart

        val dao = db.measurementDao()
        // Profile-aware zones for the REFERENCE ZONES card (iOS legend) — HRV gets its
        // baseline-relative zones from the window's samples further below.
        val physiology = try {
            val userProfile = db.userProfileDao().get()
            apiKeyStore.physiologyProfile(userProfile)
        } catch (_: Exception) { UserPhysiologyProfile.UNKNOWN }

        if (metric == "bp") {
            // Every reading, at its real timestamp — no averaging.
            val sysSamples = dao.range(MeasurementKind.BLOOD_PRESSURE_SYSTOLIC.name, windowStart, windowEnd)
            val diaSamples = dao.range(MeasurementKind.BLOOD_PRESSURE_DIASTOLIC.name, windowStart, windowEnd)

            val points = sysSamples.map { it.value }
            val secondary = diaSamples.map { it.value }
            val times = sysSamples.map { it.timestamp }
            val allValues = points + secondary
            val labels = buildLabels(times, period)

            val prevSys = dao.range(MeasurementKind.BLOOD_PRESSURE_SYSTOLIC.name, prevStart, prevEnd)
            val prevAvg = if (prevSys.isNotEmpty()) prevSys.map { it.value }.average() else null
            val thisAvg = if (points.isNotEmpty()) points.average() else null
            val trend = computeTrend(thisAvg, prevAvg, if (allValues.isNotEmpty()) allValues.max() - allValues.min() else 1.0)

            // One list row per reading, pairing each systolic with the diastolic at the same
            // instant so a delete takes the whole reading.
            val diaByTime = diaSamples.associateBy { it.timestamp }
            val bpReadings = sysSamples.map { sys ->
                val dia = diaByTime[sys.timestamp]
                Reading(
                    ids = listOfNotNull(sys.id, dia?.id),
                    timestamp = sys.timestamp,
                    value = sys.value,
                    secondary = dia?.value,
                    fromHistory = sys.id.startsWith(MeasurementDeletionDao.HISTORY_ID_PREFIX),
                )
            }.asReversed()

            _state.update { it.copy(
                anchor = anchor,
                windowStart = windowStart, windowEnd = windowEnd,
                points = points, secondary = secondary, labels = labels,
                timestamps = times,
                readings = bpReadings,
                // iOS uses the window's last reading, not the global latest.
                latest = points.lastOrNull(),
                min = allValues.minOrNull(), avg = thisAvg, max = allValues.maxOrNull(),
                trend = trend,
                engineZones = com.pulseloop.service.VitalsThresholdEngine.zones(
                    com.pulseloop.service.MetricKind.BLOOD_PRESSURE, physiology,
                ),
                loading = false,
            ) }
        } else {
            val kind = primaryKind ?: return
            val kindName = kind.name
            val glucoseOffset = apiKeyStore?.glucoseOffsetMgdl ?: 0.0
            val glucoseUnit = apiKeyStore?.preferredGlucoseUnit ?: com.pulseloop.service.GlucoseUnit.MGDL

            // Convert each reading to its display unit so the chart, stats, and trend all agree:
            // glucose gets the calibration offset then the mg/dL→mmol/L unit (iOS #43 §3); temp
            // gets °C→°F. Reference zones/axis are converted at the display layer (Screens.kt).
            fun convert(v: Double): Double = when (kind) {
                MeasurementKind.BLOOD_SUGAR -> glucoseUnit.fromMgdl(v + glucoseOffset)
                MeasurementKind.TEMPERATURE -> UnitConverter.temperature(v, unitSystem)
                else -> v
            }

            // Every reading, at its real timestamp — no averaging.
            val samples = dao.range(kindName, windowStart, windowEnd)
            // Issue #67: the Vitals card derives stress from HRV for a ring whose hardware reports
            // none, so the detail it opens has to show the same series — a filled card over an
            // empty chart reads as a bug in the card. Same gate as the card: only where the ring
            // has never returned a stress reading at all, never blended with hardware values.
            val derived = if (kind == MeasurementKind.STRESS && samples.isEmpty() && !dao.hasReal(kindName))
                derivedStressIn(windowStart, windowEnd) else emptyList()
            // Issue #103: the hourly SpO₂ the card labels as estimated is charted here too, so the
            // chart carries the same disclaimer. Only hourly rows count; spot readings never do.
            val estimatedSpo2 = if (kind == MeasurementKind.SPO2 && samples.isNotEmpty())
                EstimatedSpo2.estimatedTimestamps(dao, windowStart, windowEnd) else emptySet()
            val hideEstimated = kind == MeasurementKind.SPO2 && scheduledSpo2Prefs?.hideEstimated == true
            val effectiveSamples = if (hideEstimated && estimatedSpo2.isNotEmpty())
                samples.filterNot { it.timestamp in estimatedSpo2 } else samples
            val times = if (derived.isNotEmpty()) derived.map { it.timestampMs } else effectiveSamples.map { it.timestamp }
            val points = if (derived.isNotEmpty()) derived.map { it.value } else effectiveSamples.map { convert(it.value) }
            val labels = buildLabels(times, period)

            val prevSamples = dao.range(kindName, prevStart, prevEnd)
            val prevEffective = if (hideEstimated && estimatedSpo2.isNotEmpty())
                prevSamples.filterNot { it.timestamp in estimatedSpo2 } else prevSamples
            val prevDerived = if (derived.isNotEmpty()) derivedStressIn(prevStart, prevEnd) else emptyList()
            val prevAvg = when {
                prevDerived.isNotEmpty() -> prevDerived.map { it.value }.average()
                prevEffective.isNotEmpty() -> convert(prevEffective.map { it.value }.average())
                else -> null
            }
            val thisAvg = if (points.isNotEmpty()) points.average() else null
            val range = if (points.isNotEmpty()) points.max() - points.min() else 1.0
            val trend = computeTrend(thisAvg, prevAvg, range)

            // Resting HR from the window's raw samples (low-percentile estimate).
            val resting = if (kind == MeasurementKind.HEART_RATE)
                HeartRateZones.restingHeartRate(samples.map { it.value })
            else null

            // HRV zones are baseline-relative; the detail window (Week/Month) carries enough
            // history to establish one (iOS `baselineForChart`).
            // A calendar Day holds only the hours since midnight, too few early on, so Day keeps the
            // last 24 h it used to show (issue #102 review).
            val baselineSamples = if (metric == "hrv" && period == Period.DAY) {
                val end = minOf(now, windowEnd)
                dao.range(kindName, end - 86_400_000L, end)
            } else samples
            val baseline = if (metric == "hrv")
                com.pulseloop.service.BaselineStats.compute(baselineSamples.map { VitalSample(it.timestamp, it.value) })
            else null
            val engineZones = engineKind(metric)?.let { k ->
                com.pulseloop.service.VitalsThresholdEngine.zones(k, physiology, baseline = baseline)
            } ?: emptyList()

            val readings = samples.map {
                Reading(
                    ids = listOf(it.id),
                    timestamp = it.timestamp,
                    value = convert(it.value),
                    fromHistory = it.id.startsWith(MeasurementDeletionDao.HISTORY_ID_PREFIX),
                    isEstimated = it.timestamp in estimatedSpo2,
                )
            }.let { if (hideEstimated) it.filterNot { r -> r.isEstimated } else it }.asReversed()

            _state.update { it.copy(
                anchor = anchor,
                windowStart = windowStart, windowEnd = windowEnd,
                points = points, secondary = emptyList(), labels = labels,
                timestamps = times,
                readings = readings,
                // iOS uses the window's last reading, not the global latest.
                latest = points.lastOrNull(),
                min = points.minOrNull(), avg = thisAvg, max = points.maxOrNull(),
                resting = resting,
                trend = trend,
                engineZones = engineZones,
                isDerived = derived.isNotEmpty() || (!hideEstimated && samples.any { it.timestamp in estimatedSpo2 }),
                loading = false,
            ) }
        }
    }

    /**
     * The derived stress series across one window (issue #67), timestamped by the HRV reading each
     * score came from.
     *
     * These are not rows: nothing stored them and [deleteReading] has nothing to remove, which is
     * why the readings list below stays empty on a derived chart.
     */
    private suspend fun derivedStressIn(from: Long, to: Long): List<VitalSample> {
        val hrv = db.measurementDao().range(MeasurementKind.HRV.name, from, to)
        if (hrv.isEmpty()) return emptyList()
        return com.pulseloop.service.DerivedStress.scored(hrv.map { it.value })
            .map { (i, score) -> VitalSample(hrv[i].timestamp, score.toDouble()) }
    }

    /**
     * Remove one reading from the record (issue #60).
     *
     * Deletion, never editing: a stored health value may be taken out, but never changed into a
     * different number. [com.pulseloop.data.MeasurementDeletion] owns the two rules that make it
     * stick — tombstone anything the ring could re-sync, and take a blood-pressure reading's two
     * rows together — so this only has to refresh the window afterwards.
     */
    fun deleteReading(reading: Reading) {
        viewModelScope.launch {
            try {
                com.pulseloop.data.MeasurementDeletion.deleteByIds(db, reading.ids)
            } catch (_: Exception) {
                // A failed delete must not take the screen down; the row simply stays.
            }
            try { refresh() } catch (_: Exception) {}
        }
    }

    private fun buildLabels(buckets: List<Long>, period: Period): List<String> {
        if (buckets.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        return when (period) {
            Period.DAY -> buckets.map { bucket ->
                "%02d".format(Instant.ofEpochMilli(bucket).atZone(zone).hour)
            }
            Period.WEEK -> buckets.map { bucket ->
                Instant.ofEpochMilli(bucket).atZone(zone).dayOfWeek.name.take(3)
            }
            Period.MONTH -> buckets.map { bucket ->
                Instant.ofEpochMilli(bucket).atZone(zone).dayOfMonth.toString()
            }
        }
    }

    private fun computeTrend(thisAvg: Double?, prevAvg: Double?, range: Double): Trend {
        if (thisAvg == null || prevAvg == null) return Trend.FLAT
        val delta = thisAvg - prevAvg
        val threshold = range * 0.02
        return when {
            delta > threshold  -> Trend.UP
            delta < -threshold -> Trend.DOWN
            else               -> Trend.FLAT
        }
    }
}
