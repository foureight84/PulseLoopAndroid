package com.pulseloop.service

import com.pulseloop.R
import com.pulseloop.util.L10n
import com.pulseloop.data.PulseLoopDatabase
import com.pulseloop.data.entity.DeviceEntity
import com.pulseloop.data.entity.MeasurementEntity
import com.pulseloop.data.entity.UserGoalEntity
import com.pulseloop.data.entity.UserProfileEntity
import com.pulseloop.ring.*
import com.pulseloop.settings.ApiKeyStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Ported from [RingSyncCoordinator] in RingSyncCoordinator.swift.
 * High-level orchestration of ring command flows. Subscribes to PulseEventBus to
 * track latest measurement values and expose app-facing measurement actions.
 */
class RingSyncCoordinator(
    private val client: RingBLEClient,
    private val db: PulseLoopDatabase,
    private val apiKeyStore: ApiKeyStore? = null,
) {
    enum class MeasureState { IDLE, MEASURING, DONE, FAILED }

    var hrState: MeasureState = MeasureState.IDLE
        private set
    var spo2State: MeasureState = MeasureState.IDLE
        private set
    /** One state per [SpotVital]; HRV's is also [hrvState], which the non-streaming HRV leg drives. */
    private val spotVitalStates = java.util.concurrent.ConcurrentHashMap<SpotVital, MeasureState>()
    var hrvState: MeasureState
        get() = vitalState(SpotVital.HRV)
        private set(value) = setVitalState(SpotVital.HRV, value)
    var bloodPressureState: MeasureState = MeasureState.IDLE
        private set
    var combinedState: MeasureState = MeasureState.IDLE
        private set
    var lastSyncAt: Long? = null
        private set

    /**
     * History-sync progress, 0–100 while records stream in after a connect, null when
     * idle/done. Computed the same way as the official app's "Sync data X%": the newest
     * received record's timestamp mapped onto the [now − N days, now] window, monotonic.
     */
    private val _syncProgress = MutableStateFlow<Int?>(null)
    val syncProgress: StateFlow<Int?> = _syncProgress.asStateFlow()
    private var syncWindowStart = 0L
    private var syncWindowEnd = 0L
    private var syncResetJob: Job? = null
    private var lastAdvanceAt = 0L
    /** Width of the sync-progress window, in days. This sizes the progress bar in
     *  [beginSyncProgress] and nothing else — it is **not** any family's request depth, despite
     *  what this comment used to claim (see `AGENTS.md`; citing it as jring's depth deferred the
     *  #73 fix once already). */
    private val syncWindowDays = 1
    /** How often the stall-watcher checks, and how long without progress before it gives up. */
    private val SYNC_STALL_CHECK_MS = 2_000L
    private val SYNC_STALL_MS = 12_000L

    /** Latest live HR bpm, mirrored for UI without a query. */
    var latestHRValue: Int? = null
        private set
    /** Latest live SpO2 %, mirrored for UI without a query. */
    var latestSpO2Value: Int? = null
        private set
    var latestHrvValue: Int? = null
        private set
    var latestBloodPressure: Pair<Int, Int>? = null
        private set

    var workoutHRActive = false
        private set
    private var hrNoReadingReported = false
    private var spo2NoReadingReported = false
    private var hrvNoReadingReported = false
    private var bloodPressureNoReadingReported = false
    /** The ring told us it isn't on the finger during a spot measure (CRP wear-state push). Read by
     *  the Vitals UI to show "put the ring on" instead of the generic steadiness hint. Set only when
     *  the not-worn signal arrives *before* any reading, so a wear-state drop right after a good
     *  reading (seen on real hardware, issue #29) can't turn a success into "not worn". */
    var measureNotWorn: Boolean = false
        private set
    var measureDisconnected: Boolean = false
        private set
    val crpSpotController: CRPSpotController by lazy {
        CRPSpotController(
            sendWrite = { client.enqueueWrite(it) },
            cancelQueuedWrite = { predicate -> client.cancelQueuedCommand(predicate) },
            isConnected = { isConnected },
            events = PulseEventBus.events,
            publishEvent = { PulseEventBus.publishBlocking(it) },
        )
    }
    val spotCountdownRemaining: StateFlow<Int?>
        get() = crpSpotController.countdownRemaining
    val activeDeviceType: RingDeviceType?
        get() = client.state.value.activeDeviceType
    /** The samples of the HR measurement in flight, and the rule for whether they settled — see
     *  [HRSampleWindow], which owns the warm-up echo and the consistency gate (iOS #66). */
    private val hrWindow = HRSampleWindow()
    /** The SpO2 samples of the measurement in flight, and the rule for settling them — see
     *  [Spo2SampleWindow]. Only consulted for a family that says when it has finished. */
    private val spo2Window = Spo2SampleWindow()
    /** The streamed values of an on-demand HRV/stress/temperature run — see [SpotVitalWindow]. */
    private val spotVitalWindow = SpotVitalWindow()
    /** The ring ended the [SpotVital] run in flight with an error before any value arrived. */
    @Volatile private var spotVitalNoReading: SpotVital? = null
    /** The refusal fast-fail gate for spot measurements (iOS `c8969a4`) — the ring's `03 2f`
     *  verdict can only ever abort the measurement it names, while it is actually running. */
    private val spot = SpotMeasurementGate()
    /** True once the current measurement has produced a real (post-warm-up) bpm; keeps a stale
     *  [latestHRValue] from passing for a fresh reading. */
    val measurementReceivedReading: Boolean get() = hrWindow.receivedReading

    /**
     * While a spot measurement is settling, the live sample stream is working, not reporting, and
     * must not be written to history (issue #60).
     *
     * A spot measurement's output is **one** reading — the settled value the leg returns. The
     * samples it settles *from* are a sensor converging: on the #59 ring the PPG spends its first
     * ~26 s on a plateau tens of bpm below the real rate, and every one of those estimates used to
     * be stored as its own heart-rate row stamped with the moment it arrived. One failed
     * measurement therefore left a whole train of readings that were never the user's heart rate,
     * with no way to remove them, and they drag every average built over that window. SpO₂ is the
     * same story since its leg started collecting the whole run (RC-2): twelve values over ~50 s.
     *
     * So the leg closes the gate on that kind's live samples for its duration, reopens it, and
     * then publishes the settled value once. The gate is a **bus event**, not a flag: the
     * persistence collector runs behind the ring's stream on its own dispatcher, so a flag read at
     * write time still let every sample already queued in the bus through the moment it flipped —
     * the exact rows this rule exists to stop. An event travels in order with the samples it
     * governs. A live *workout* is the opposite case for heart rate — there the stream is the
     * data — so a measurement that runs during one neither closes the gate nor publishes a second
     * row for the reading the stream already stored.
     */
    private fun gateLiveSamples(kind: MeasurementKind, closed: Boolean) {
        if (closed) liveGateReopen.disarm(kind)   // a new leg owns the gate again
        PulseEventBus.publishBlocking(PulseEvent.LiveSampleGate(kind, closed))
    }

    private val liveGateReopen = LiveGateReopen()

    /**
     * Send a spot leg's [stop] and reopen [kind]'s gate once the ring has finished sending: on its
     * acknowledgement, or after a timeout — but only when the engine says one is coming
     * ([RingSyncEngine.stopAwaitsAck]). A family that never acknowledges, or a stop that sent
     * nothing, reopens at once; waiting there would only drop the next ~2 s of a workout's samples.
     * Armed before the stop so the acknowledgement always finds it.
     */
    private fun stopAndReopenGate(kind: MeasurementKind, stop: () -> Unit) {
        val token = liveGateReopen.arm(kind)
        stop()
        if (engine?.stopAwaitsAck(kind) != true) {
            if (liveGateReopen.onStreamStopped(kind)) gateLiveSamples(kind, closed = false)
            return
        }
        scope.launch {
            delay(LiveGateReopen.TIMEOUT_MS)
            if (liveGateReopen.onTimeout(kind, token)) gateLiveSamples(kind, closed = false)
        }
    }

    val connectionState: RingConnectionState get() = client.state.value.connectionState
    val isConnected: Boolean get() = connectionState == RingConnectionState.CONNECTED
    /** Selects the single-packet Jring measurement flow. YCBT advertises manual BP/glucose
     * capabilities but measures each vital with separate AppStartMeasurement modes. */
    val supportsCombinedMeasurement: Boolean get() = engine?.supportsCombinedMeasurement == true

    /** The HR leg's ceiling for the ring that is actually connected (issue #59). */
    private val hrMeasureSeconds: Long get() = (engine?.spotHeartRateSeconds ?: HR_MEASURE_SECONDS).toLong()
    /**
     * Upper bound on the whole sequential sweep for the connected ring — what the Vitals countdown
     * runs against, so it can't finish while a leg is still measuring.
     *
     * Summed over the legs [measureSpot] will *actually* run, gated on the same capabilities, and
     * using this ring's own HR ceiling (issue #59). The flat sum of all four legs told an RC-1
     * tester his measurement would take 188 s when his ring runs two of them; a countdown that
     * overstates by 80 s is worse than no countdown, because the user reads it as a promise.
     */
    val spotMeasureSeconds: Int
        get() {
            val caps = client.state.value.activeCapabilities
            var total = 3
            if (caps.contains(WearableCapability.MANUAL_HEART_RATE)) total += hrMeasureSeconds.toInt()
            if (caps.contains(WearableCapability.MANUAL_SPO2)) total += spo2MeasureSeconds.toInt()
            if (caps.contains(WearableCapability.MANUAL_BLOOD_PRESSURE)) total += BP_MEASURE_SECONDS
            if (caps.contains(WearableCapability.MANUAL_HRV)) total += hrvMeasureSeconds
            if (caps.contains(WearableCapability.MANUAL_STRESS)) total += SPOT_VITAL_MEASURE_SECONDS
            if (caps.contains(WearableCapability.MANUAL_TEMPERATURE)) total += SPOT_VITAL_MEASURE_SECONDS
            return total
        }
    /** The HRV leg's ceiling: a streaming family runs QRing's longer window. */
    private val hrvMeasureSeconds: Int
        get() = if (streamsSpotVitals) SPOT_VITAL_MEASURE_SECONDS else HRV_MEASURE_SECONDS
    /** The SpO₂ leg's ceiling for the ring that is actually connected (issue #59 RC-2). */
    private val spo2MeasureSeconds: Long get() = (engine?.spotSpo2Seconds ?: SPO2_MEASURE_SECONDS).toLong()

    /**
     * The countdown for one leg run on its own (issue #66).
     *
     * The two legs have almost nothing in common on a YCBT ring — heart rate runs to 45 s and the
     * ring self-terminates around 35, blood oxygen runs to 75 s and produces its first sample at
     * t+13 — so a single number for both is a promise the app can't keep either way. Each is this
     * ring's own ceiling plus the same one-off start-up allowance [spotMeasureSeconds] adds.
     */
    val heartRateMeasureSeconds: Int get() = hrMeasureSeconds.toInt() + 3
    val spo2OnlyMeasureSeconds: Int get() = spo2MeasureSeconds.toInt() + 3

    /**
     * True while any spot leg holds the optical sensor.
     *
     * The legs were only ever run in sequence by [measureSpot], so "am I already measuring?" was a
     * per-leg question. With separate controls a user can reach for the second leg while the first
     * is still running, and the two cannot share the sensor — the ring serves one at a time and the
     * live-sample gate is one switch per kind. Each leg still guards its own state; this is what
     * the UI disables against so the answer is visible rather than a silent no-op.
     */
    val spotMeasureInProgress: Boolean
        get() = hrState == MeasureState.MEASURING || spo2State == MeasureState.MEASURING ||
            bloodPressureState == MeasureState.MEASURING ||
            SpotVital.entries.any { vitalState(it) == MeasureState.MEASURING }   // HRV included
    private val combinedMeasureSeconds = COMBINED_MEASURE_SECONDS.toLong()

    companion object {
        /** Duration of a combined spot measurement (0x23→0x24); also drives the UI countdown. */
        const val COMBINED_MEASURE_SECONDS = 45
        /** Default window for the live-HR leg of a spot measurement. A family that ends its own
         *  measurement may raise its own ceiling — see [RingSyncEngine.spotHeartRateSeconds]. */
        const val HR_MEASURE_SECONDS = RingSyncEngine.DEFAULT_SPOT_HEART_RATE_SECONDS
        /** Default window for the live-SpO₂ leg of a spot measurement. A family that ends its
         *  own measurement may raise its own ceiling — see [RingSyncEngine.spotSpo2Seconds]. */
        const val SPO2_MEASURE_SECONDS = RingSyncEngine.DEFAULT_SPOT_SPO2_SECONDS
        const val BP_MEASURE_SECONDS = 40
        const val HRV_MEASURE_SECONDS = 40
        /** Ceiling for a streamed HRV/stress/temperature run — QRing's `CountDownTimer(75000L, …)`.
         *  A run normally ends ~30 s in, once the ring goes quiet ([SpotVitalWindow]). */
        const val SPOT_VITAL_MEASURE_SECONDS = 75
        /** Intentional UX upper bound for sequential HR + SpO₂ + BP + HRV; drives the countdown.
         *  Derived from the legs so the countdown can't desync when one is tuned. Post-#66 the
         *  HR leg samples its full window by design, so this is a real bound, not slack. This is
         *  the bound for a ring with the default HR window; with one connected, prefer the
         *  instance's [spotMeasureSeconds], which uses that ring's own HR ceiling (issue #59). */
        const val SPOT_MEASURE_SECONDS =
            HR_MEASURE_SECONDS + SPO2_MEASURE_SECONDS + BP_MEASURE_SECONDS + HRV_MEASURE_SECONDS + 3
        /** Max time to wait for the pre-factory-reset history sync before resetting anyway. */
        const val SYNC_BEFORE_RESET_TIMEOUT_MS = 30_000L
        /** Floor for treating a ring-completed spot reading (`04 0e`) as delayed by process freeze (#156). */
        const val MIN_LATE_COMPLETION_MS = 75_000L

        /**
         * True when a ring-completed spot measurement (`04 0e` success) arrived long after we
         * started it — indicating Android paused/froze the app mid-measurement and delivered the
         * queued result late (issue #156).
         *
         * Uses wall-clock elapsed time ([System.currentTimeMillis]) intentionally because
         * `System.nanoTime()` pauses during deep CPU sleep on Android. The ring already logged its
         * own copy with the real timestamp; publishing the late arrival stamped with `Instant.now()`
         * would both duplicate the reading and trip [RingClockStall].
         */
        internal fun isLateRingCompletion(
            completedByRing: Boolean,
            elapsedMs: Long,
            windowSeconds: Long,
        ): Boolean {
            if (!completedByRing) return false
            val thresholdMs = maxOf(MIN_LATE_COMPLETION_MS, windowSeconds * 1_000L)
            return elapsedMs > thresholdMs
        }
    }

    private val engine: RingSyncEngine? get() = client.syncEngine
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var streamJob: Job? = null
    private var startupEngine: RingSyncEngine? = null
    private var startupJob: Job? = null

    fun start() {
        streamJob?.cancel()
        streamJob = null
        streamJob = scope.launch {
            PulseEventBus.events.collect { event -> handle(event) }
        }
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
        startupJob?.cancel()
        startupJob = null
        startupEngine = null
    }

    // MARK: - Actions

    /** Canonical startup sequence run on connect. */
    fun runStartupSequence() {
        val targetEngine = engine ?: return
        if (!isConnected || startupEngine === targetEngine) return
        startupEngine = targetEngine
        // Begin progress here (a real sync request), NOT on DeviceStateChanged(CONNECTED):
        // the ring re-emits CONNECTED on every 0x0C status packet, which would otherwise
        // keep resetting the bar to 0%.
        beginSyncProgress()
        startupJob?.cancel()
        startupJob = scope.launch {
            // Push the persisted measurement config + profile into the engine BEFORE
            // runStartup so the connect handshake reflects them (the engine emits the
            // commands itself, so we don't double-send here). iOS #19 parity.
            // No persisted config (null) ⇒ the engine seeds one from the ring's own
            // reported settings; persist that as the device's initial config.
            val persisted = loadMeasurementSettings()
            if (!isConnected || engine !== targetEngine) return@launch
            targetEngine.setMeasurementSettings(persisted)
            if (persisted == null) {
                targetEngine.setOnMeasurementConfigSeeded { seeded ->
                    scope.launch { persistSeededMeasurementConfig(db, seeded) }
                }
            }
            val profile = loadUserProfileValues()
            if (!isConnected || engine !== targetEngine) return@launch
            profile?.let { targetEngine.setUserProfile(it) }
            // Claim the ring for this app FIRST (0x48). The ring binds to the connecting app's
            // id and otherwise can stay mute after another app (e.g. the official one) claimed it.
            apiKeyStore?.ringAppId?.let { targetEngine.setAppId(it) }
            targetEngine.runStartup()
            // Push the user's profile so the ring's blood-sugar (profile-derived) and
            // calorie algorithms run on real inputs. BP is a direct sensor reading and
            // does not depend on user info. Matches the official app, which calls
            // setUserInfo on every connect anyway.
            pushUserSettingsFromStore(targetEngine)
            lastSyncAt = System.currentTimeMillis()
        }
    }

    /** The persisted per-device measurement config, or null when the user never saved one. */
    private suspend fun loadMeasurementSettings(): MeasurementSettings? =
        loadPersistedMeasurementSettings(db)

    private suspend fun loadUserProfileValues(): UserProfileValues? =
        loadPersistedUserProfile(db, apiKeyStore)

    /**
     * Live "Save" from the Measurement settings section: persist nothing here (the view owns
     * the Room write), just push the latest config to the connected ring so it takes effect
     * immediately. No-op when disconnected — applied on the next connect handshake instead.
     */
    fun applyMeasurementSettings() {
        if (!isConnected) return
        scope.launch {
            loadMeasurementSettings()?.let { engine?.applyMeasurementSettings(it) }
        }
    }

    /** Live push of the profile-backed user-preferences command (Colmi 0x02-equivalent). */
    fun applyUserProfileToRing() {
        if (!isConnected) return
        scope.launch {
            loadUserProfileValues()?.let { engine?.applyUserProfile(it) }
        }
    }

    /** Read the stored profile + BP calibration and push them to the ring. */
    private fun pushUserSettingsFromStore(targetEngine: RingSyncEngine) {
        scope.launch {
            val profile = try { db.userProfileDao().get() } catch (_: Exception) { null }
            if (!isConnected || engine !== targetEngine) return@launch
            applyUserSettingsToEngine(
                targetEngine,
                profile,
                apiKeyStore?.bpAdjustSystolic ?: 0,
                apiKeyStore?.bpAdjustDiastolic ?: 0,
            )
        }
    }

    /**
     * Send user info (0x02) and BP calibration (0x33) to the ring. Called on
     * connect and immediately after the user edits their profile in Settings.
     * User info feeds the ring's blood-sugar (profile-derived estimate) and
     * calorie algorithms only; BP is a direct sensor reading. Values must be
     * metric (cm / kg); [makeUserInfoCommand] transmits them with the metric flag.
     */
    fun applyUserSettings(profile: UserProfileEntity?, bpSystolic: Int, bpDiastolic: Int) {
        if (!isConnected) return
        val targetEngine = engine ?: return
        applyUserSettingsToEngine(targetEngine, profile, bpSystolic, bpDiastolic)
    }

    private fun applyUserSettingsToEngine(
        targetEngine: RingSyncEngine,
        profile: UserProfileEntity?,
        bpSystolic: Int,
        bpDiastolic: Int,
    ) {
        profile?.let { p ->
            val age = p.age
            val heightCm = p.heightCm?.toInt()
            val weightKg = p.weightKg?.toInt()
            if (age != null && heightCm != null && weightKg != null) {
                val isMale = p.sex?.equals("male", ignoreCase = true) == true
                targetEngine.setUserInfo(age, isMale, heightCm, weightKg)
            }
        }
        if (bpSystolic in 1..300 && bpDiastolic in 1..300) {
            targetEngine.setBloodPressureAdjust(bpSystolic, bpDiastolic)
        }
    }

    fun syncNow() {
        if (!isConnected) return
        beginSyncProgress()
        engine?.refresh()
        lastSyncAt = System.currentTimeMillis()
    }

    /**
     * On-demand, sleep-only sync (QRing-style): fetch just the sleep record without running the
     * whole history pipeline. Wired to the Sleep screen opening so a user who wants last night's
     * sleep gets a dedicated request instead of depending on the full sync's SLEEP stage
     * surviving four earlier stages. No-op when disconnected, or on rings that fetch sleep in
     * bulk (jring).
     */
    fun syncSleepNow() {
        if (!isConnected) return
        engine?.syncSleepNow()
    }

    /** Pull-to-refresh entry point. */
    suspend fun pullToRefresh() {
        if (isConnected) {
            syncNow()
        } else if (client.state.value.activeDeviceType != null) {
            client.connectLastKnown()
        } else {
            client.startScanning()
        }
        delay(1200)
    }

    // MARK: - Workout HR streaming

    /** The activity type of the workout whose stream is running — what a restart re-sends. */
    private var workoutActivityType: String = "other"

    fun startWorkoutHeartRate(activityType: String = "other") {
        if (!isConnected) return
        workoutActivityType = activityType
        engine?.startWorkoutHeartRate(activityType)
        workoutHRActive = true
    }

    fun stopWorkoutHeartRate() {
        if (!workoutHRActive) return
        engine?.stopWorkoutHeartRate()
        workoutHRActive = false
        engine?.syncVitalsHistory()
    }

    /**
     * Ported from iOS's `restartWorkoutHeartRateIfActive()` (RingSyncCoordinator.swift:418).
     * A spot read's stop also tears down the realtime stream (Colmi stops both 0x69 and 0x1e),
     * so if a workout stream is supposed to be running, bring it straight back — the same shape
     * the SmartHealth vendor app uses (it re-issues the identical enable after every
     * interruption: reconnect, sync-end, resume — no delay, no special opcode). The engine's
     * `startHeartRate()` is idempotent (re-arms the keepalive), so this is safe to call
     * liberally; without it the keepalive only sends the *continue* frame, which can't revive a
     * mode the ring already dropped.
     */
    fun restartWorkoutHeartRateIfActive() {
        if (!workoutHRActive || !isConnected) return
        engine?.startWorkoutHeartRate(workoutActivityType)
    }

    fun querySleep() {
        if (!isConnected) return
        engine?.querySleep()
    }

    /**
     * Turn the ring off so it can be restarted from its charger (#142): a YCBT ring whose clock
     * has stopped keeps connecting and syncing but logs nothing, and setting the time on connect
     * does not restart it — a power cycle does.
     */
    fun restartRing(): RestartResult {
        if (!isConnected) return RestartResult.NOT_CONNECTED
        if (!canPowerOff) return RestartResult.UNSUPPORTED
        return if (engine?.powerOff() == true) RestartResult.SENT else RestartResult.NOT_CONNECTED
    }

    /** The connected ring can be powered off from the app; false while disconnected. */
    val canPowerOff: Boolean
        get() = isConnected && client.state.value.activeCapabilities.contains(WearableCapability.POWER_OFF)

    enum class RestartResult { SENT, NOT_CONNECTED, UNSUPPORTED }

    fun findRing() {
        if (!isConnected) return
        if (!client.state.value.activeCapabilities.contains(WearableCapability.FIND_DEVICE)) return
        engine?.findDevice()
    }

    /**
     * Non-destructive: unbind + disconnect + drop the ring from the app. The ring keeps all
     * of its on-device data, stays powered on, and can be re-paired immediately. Does NOT
     * power off or factory-reset — that would wipe a Colmi ring's unsynced history and leave
     * it dark until charged. For a true wipe use [factoryResetRing].
     *
     * [onCleared] runs on the coordinator's own long-lived scope, so callers can do their
     * cleanup (e.g. clearing the device row) without tying it to a screen's lifecycle.
     */
    fun forgetRing(onCleared: suspend () -> Unit) {
        // client.forgetAndWait() sends the protocol unbind, waits for the ack, removes any
        // OS bond, and clears the stored peripheral. That is the whole forget.
        scope.launch {
            stop()
            client.forgetAndWait()
            try {
                onCleared()
            } finally {
                // The coordinator is process-long; resume its event collector so a ring paired
                // without restarting the app still receives sync and measurement events.
                start()
            }
        }
    }

    /**
     * Destructive: wipe the ring's on-device storage. Because a Colmi ring buffers days of
     * unsynced history, we sync the latest data into the app FIRST, then send the factory
     * reset, then forget. Gate this on the ring's FACTORY_RESET capability at the call site.
     * [onProgress] receives a short status for the UI; [onCleared] fires when fully done and
     * runs on the coordinator's own long-lived scope (see [forgetRing]).
     */
    fun factoryResetRing(onProgress: (String) -> Unit = {}, onCleared: suspend () -> Unit) {
        scope.launch {
            if (isConnected) {
                onProgress(L10n.get(R.string.wearable_syncing_latest))
                syncNow()
                // Wait for the history sync to drain (progress reaches 100 or clears), capped
                // so a stale link can never hang the reset.
                kotlinx.coroutines.withTimeoutOrNull(SYNC_BEFORE_RESET_TIMEOUT_MS) {
                    syncProgress.first { it == null || it >= 100 }
                }
                kotlinx.coroutines.delay(800)  // let the final history writes flush
                onProgress(L10n.get(R.string.wearable_resetting_ring))
                engine?.factoryReset()
                // The reset frame is only ENQUEUED on the GATT op queue; wait until it has
                // actually been written and acked before forget() tears the queue down —
                // otherwise a slow queue silently swallows the wipe the user confirmed.
                client.awaitOpsFlushed()
            }
            stop()
            client.forgetAndWait()
            try {
                onCleared()
            } finally {
                start()
            }
        }
    }

    fun setGoal(steps: Int) {
        if (isConnected) engine?.setGoal(steps)
        scope.launch {
            val goal = db.userGoalDao().get()
            if (goal != null) {
                db.userGoalDao().upsert(goal.copy(steps = steps, updatedAt = System.currentTimeMillis()))
            } else {
                db.userGoalDao().upsert(UserGoalEntity(steps = steps))
            }
        }
    }

    // MARK: - Spot measurements

    /**
     * Manual spot measurement for rings without the combined 0x23 packet (e.g. Colmi):
     * live HR then live SpO₂, each capability-gated, run sequentially through the same
     * paths the Today/Vitals views read. Each leg returns early once it gets a reading.
     *
     * Triggered only by the Vitals "Measure" button. Matching iOS, connecting does NOT
     * auto-measure — the ring does its own low-power periodic monitoring (pulled in via the
     * history sync), so we never pin the optical sensor on just for connecting.
     */
    suspend fun measureSpot() {
        if (!isConnected) return
        val caps = client.state.value.activeCapabilities
        if (caps.contains(WearableCapability.MANUAL_HEART_RATE)) measureHR()
        if (caps.contains(WearableCapability.MANUAL_SPO2)) measureSpO2()
        if (caps.contains(WearableCapability.MANUAL_BLOOD_PRESSURE)) measureBloodPressure()
        if (caps.contains(WearableCapability.MANUAL_HRV)) measureHRV()
        if (caps.contains(WearableCapability.MANUAL_STRESS)) measureVital(SpotVital.STRESS)
        if (caps.contains(WearableCapability.MANUAL_TEMPERATURE)) measureVital(SpotVital.TEMPERATURE)
    }

    /**
     * One leg on its own (issue #66).
     *
     * The Vitals screen ran every capability-gated leg in sequence behind a single button, so a
     * user who wanted a heart rate waited out a minute of blood-oxygen sampling they never asked
     * for — on one tester's ring the sweep started at 123 s and heart rate landed with 85 s still
     * on the clock. These are what the separate controls call. Refused while another leg holds the
     * sensor, because the ring serves one at a time.
     */
    suspend fun measureHeartRateOnly(): Int? {
        if (spotMeasureInProgress) return null
        if (!canMeasureHeartRate) return null
        // A refusal clears the leg's state instead of just returning. The states persist as
        // DONE/FAILED after a run, so leaving one behind had the caller report the *previous*
        // run's verdict as this one's — [measureSpot] refuses the same way when disconnected.
        if (!isConnected) { hrState = MeasureState.IDLE; return null }
        return measureHR()
    }

    suspend fun measureSpO2Only(): Int? {
        if (spotMeasureInProgress) return null
        if (!canMeasureSpO2) return null
        if (!isConnected) { spo2State = MeasureState.IDLE; return null }
        return measureSpO2()
    }

    /**
     * The legs the separate HR and SpO₂ controls don't cover, run in sequence (issue #66).
     *
     * [measureSpot] is the only caller of [measureBloodPressure] and [measureHRV] in the app, so a
     * ring that advertises both manual HR and manual SpO₂ — and therefore gets the separate
     * controls instead of the single "Measure" button — had no way left to run those two at all.
     * A ring advertising neither capability gets no control and this is never called.
     */
    suspend fun measureRemainingLegs() {
        if (spotMeasureInProgress) return
        if (!isConnected) {
            // Same refusal rule as the two legs above, applied to both states this run would set.
            bloodPressureState = MeasureState.IDLE
            hrvState = MeasureState.IDLE
            return
        }
        if (canMeasureBloodPressure) measureBloodPressure()
        // A streaming family's HRV has its own control beside stress and temperature.
        if (canMeasureHrv && !streamsSpotVitals) measureHRV()
    }

    /**
     * One on-demand HRV / stress / temperature measurement on its own control (issue #66's rule:
     * a user after one vital is not held for the others). Refused while another leg holds the
     * sensor, and refused for a vital this ring doesn't offer.
     */
    suspend fun measureVitalOnly(vital: SpotVital): Double? {
        if (spotMeasureInProgress) return null
        if (vital !in measurableSpotVitals) return null
        if (!isConnected) { setVitalState(vital, MeasureState.IDLE); return null }
        return measureVital(vital)
    }

    /** True for a family that measures HRV/stress/temperature by streaming ([RingSyncEngine.streamsSpotVitals]). */
    val streamsSpotVitals: Boolean get() = engine?.streamsSpotVitals == true

    /** The streamed vitals the connected ring offers as their own controls, in display order. */
    val measurableSpotVitals: List<SpotVital>
        get() {
            if (!streamsSpotVitals) return emptyList()
            val caps = client.state.value.activeCapabilities
            return SpotVital.entries.filter { it.capability in caps }
        }

    /** Countdown for one streamed vital on its own. */
    val spotVitalMeasureSeconds: Int get() = SPOT_VITAL_MEASURE_SECONDS + 3

    fun vitalState(vital: SpotVital): MeasureState = spotVitalStates[vital] ?: MeasureState.IDLE

    private fun setVitalState(vital: SpotVital, state: MeasureState) {
        spotVitalStates[vital] = state
    }

    /** Whether each separate control should be offered at all, for the connected ring. */
    val canMeasureHeartRate: Boolean
        get() = client.state.value.activeCapabilities.contains(WearableCapability.MANUAL_HEART_RATE)
    val canMeasureSpO2: Boolean
        get() = client.state.value.activeCapabilities.contains(WearableCapability.MANUAL_SPO2)
    val canMeasureBloodPressure: Boolean
        get() = client.state.value.activeCapabilities.contains(WearableCapability.MANUAL_BLOOD_PRESSURE)
    val canMeasureHrv: Boolean
        get() = client.state.value.activeCapabilities.contains(WearableCapability.MANUAL_HRV)

    /** Countdown for [measureRemainingLegs] — the sum of the legs it will actually run. */
    val remainingLegsMeasureSeconds: Int
        get() {
            var total = 3
            if (canMeasureBloodPressure) total += BP_MEASURE_SECONDS
            if (canMeasureHrv && !streamsSpotVitals) total += HRV_MEASURE_SECONDS
            return total
        }

    suspend fun measureHR(): Int? {
        if (hrState == MeasureState.MEASURING) return null
        // Clear last run's verdict before any path that can return without reaching MEASURING (the
        // workout refusal below), so the caller never reads an old DONE/FAILED as this run's.
        hrState = MeasureState.IDLE
        if (!isConnected) { hrState = MeasureState.FAILED; measureDisconnected = true; return null }
        // A workout owns the bpm stream for its whole duration, and this leg cannot share it: the
        // live-sample gate is one switch per kind, so whichever of the two closed it decides
        // whether the other's samples are stored. Running anyway used to mean the workout's
        // samples were dropped for the length of the leg, or — if the workout started inside it —
        // the leg's converging samples were stored as workout rows and its settled value never
        // published. The workout screen is already showing live bpm, so refusing costs nothing.
        if (workoutHRActive) return null
        hrState = MeasureState.MEASURING
        // Do NOT clear latestHRValue — it's the live value the workout UI shows, so a new
        // measurement keeps the last reading on screen until a fresh one replaces it.
        hrNoReadingReported = false
        measureNotWorn = false
        measureDisconnected = false

        if (client.state.value.activeDeviceType == RingDeviceType.CRP) {
            var result: Int? = null
            try {
                result = crpSpotController.measureHeartRate(heartRateMeasureSeconds)
            } finally {
                if (crpSpotController.measureNotWorn) measureNotWorn = true
                if (crpSpotController.measureDisconnected) measureDisconnected = true
                hrState = if (result != null) MeasureState.DONE else MeasureState.FAILED
            }
            return result
        }

        hrWindow.begin()
        // This leg owns the bpm stream: a workout cannot have been running (refused above), and one
        // that starts mid-leg aborts it rather than taking the gate out from under us.
        gateLiveSamples(MeasurementKind.HEART_RATE, closed = true)

        val spotToken = spot.begin(YCBTMeasurementMode.HEART_RATE)
        val startedAtMs = System.currentTimeMillis()
        engine?.measureHeartRateSpot()
        var result: Int? = null
        // True only when the ring itself called this run a success. That — not the family's
        // ability to do so — is what makes its last sample the reading and its history the owner
        // of the row: a run that hits our ceiling without a `04 0e` is one the ring never finished
        // and never logged, so storing it as "spot" would let the next sync delete it in favour of
        // an unrelated all-day grid sample.
        var completedByRing = false
        var completedAtMs: Long? = null
        try {
            // Sample the full window in 0.5s steps: handle() drops everything inside the 5s warm-up
            // (the ring's cached-echo bpm) and collects the rest. We break out early only where
            // continuing is pointless — and each of those is an abort, not a short-but-usable reading,
            // so none of them report a value (iOS #66).
            var aborted = false
            val steps = (hrMeasureSeconds * 2).toInt()   // 0.5s granularity
            for (i in 0 until steps) {
                // The ring reported "worn incorrectly", or refused the measurement outright.
                if (hrNoReadingReported || spot.isRejected(spotToken)) { aborted = true; break }
                // Ring removed / BLE dropped mid-measure → fail rather than settle a truncated window.
                if (!isConnected) { aborted = true; break }
                // A workout started inside the leg and now owns the stream. Abort: from here the
                // samples arriving are the workout's, and settling them would both publish a
                // reading built from someone else's stream and leave the gate closed against it.
                if (workoutHRActive) { aborted = true; break }
                // The ring ended the measurement itself (YCBT `04 0e`, issue #59). Its own verdict
                // beats our window: on success settle what we have instead of idling out the rest
                // of a window the ring has already stopped streaming into; on failure, abort.
                val completed = spot.completedSuccessfully(spotToken)
                if (completed != null) {
                    completedAtMs = System.currentTimeMillis()
                    aborted = !completed
                    completedByRing = completed
                    break
                }
                // Contact lost after readings began (ring slipped / hand moved).
                if (hrWindow.contactLost()) { aborted = true; break }
                delay(500)
            }
            // Which sample is the reading depends on whether the ring chose one: a ring that
            // ended this run logs the value it displayed last, and ours has to be that same value
            // or the ring's copy will simply replace it on the next sync (issue #59). A run the
            // ring did not end falls back to the consistency gate, whatever the family.
            result = if (aborted) null else hrWindow.settled(ringChoosesLastSample = completedByRing)
        } finally {
            spot.end(spotToken)
            // Always switch the optical sensor off — even if the caller's coroutine is
            // cancelled (e.g. the user navigates away mid-measurement) — or the ring keeps pulsing.
            // Reopen the gate once the ring has finished sending, not when the leg ends — see
            // [LiveGateReopen]. Unconditional: this leg closed the gate, so it owes the reopen even
            // where a workout started underneath it — leaving it closed would silently drop that
            // workout's samples for the rest of the session.
            stopAndReopenGate(MeasurementKind.HEART_RATE) { engine?.stopHeartRate() }
            // The stop also tears down the workout's realtime stream; bring it straight back.
            restartWorkoutHeartRateIfActive()
            hrState = if (result != null) MeasureState.DONE else MeasureState.FAILED
            // The measurement's actual output, stored once. A failed measurement stores
            // nothing — "we couldn't read it" is not a heart rate. An aborted leg has no result,
            // so a workout that interrupted this one publishes nothing here either. It is
            // `spot = true`, which the persistence gate lets through while still closed.
            val elapsedMs = (completedAtMs ?: System.currentTimeMillis()) - startedAtMs
            val lateRingCompletion = isLateRingCompletion(completedByRing, elapsedMs, hrMeasureSeconds)
            result?.let { settled ->
                if (lateRingCompletion) {
                    android.util.Log.w(
                        "RingSyncCoordinator",
                        "Dropping late ring-completed HR ($settled bpm, elapsed=${elapsedMs}ms) — deferring to ring history (#156)",
                    )
                } else {
                    PulseEventBus.publishBlocking(
                        PulseEvent.HeartRateSample(
                            bpm = settled, timestamp = java.time.Instant.now(),
                            spot = true, ringWillLogIt = completedByRing,
                        )
                    )
                }
            }
        }
        return result
    }

    suspend fun measureSpO2(): Int? {
        if (spo2State == MeasureState.MEASURING) return null
        if (!isConnected) { spo2State = MeasureState.FAILED; measureDisconnected = true; return null }
        spo2State = MeasureState.MEASURING
        latestSpO2Value = null
        spo2NoReadingReported = false
        measureNotWorn = false
        measureDisconnected = false

        if (client.state.value.activeDeviceType == RingDeviceType.CRP) {
            var result: Int? = null
            try {
                result = crpSpotController.measureSpO2(spo2OnlyMeasureSeconds)
            } finally {
                if (crpSpotController.measureNotWorn) measureNotWorn = true
                if (crpSpotController.measureDisconnected) measureDisconnected = true
                spo2State = if (result != null) MeasureState.DONE else MeasureState.FAILED
            }
            return result
        }

        spo2Window.begin()
        gateLiveSamples(MeasurementKind.SPO2, closed = true)
        val spotToken = spot.begin(YCBTMeasurementMode.SPO2)
        val startedAtMs = System.currentTimeMillis()
        engine?.startSpO2()
        var result: Int? = null
        var completedByRing = false   // see measureHR — the ring's verdict on THIS run owns the row
        var completedAtMs: Long? = null
        try {
            result = if (engine?.signalsMeasurementCompletion == true) {
                // The ring will say when it is done, so collect the whole run and settle it
                // (issue #59 RC-1). Returning the first plausible sample handed back a reading
                // taken 37 s before the ring finished, with nine better ones still to come.
                settleSpO2(spotToken).also {
                    completedByRing = it.completedByRing
                    completedAtMs = it.completedAtMs
                }.value
            } else {
                // No completion signal: the first plausible value is all we will ever be sure of,
                // and waiting out the window past it buys nothing. Abort early when the ring
                // reports the run ended with an error (finger off, ring not worn) or refused it.
                pollForValue(spo2MeasureSeconds, { latestSpO2Value }, { spo2NoReadingReported || spot.isRejected(spotToken) })
            }
        } finally {
            spot.end(spotToken)
            // Stop the sensor even on cancellation, and reopen the gate after it (see measureHR).
            stopAndReopenGate(MeasurementKind.SPO2) { engine?.stopSpO2() }
            restartWorkoutHeartRateIfActive()   // the stop preempts the workout's HR stream
            spo2State = if (result != null) MeasureState.DONE else MeasureState.FAILED
            // The measurement's actual output, stored once — and what the card then shows, so the
            // settled value is on screen rather than whichever sample happened to arrive last.
            // `spot = true` passes the still-closed gate.
            val elapsedMs = (completedAtMs ?: System.currentTimeMillis()) - startedAtMs
            val lateRingCompletion = isLateRingCompletion(completedByRing, elapsedMs, spo2MeasureSeconds)
            result?.let { settled ->
                if (lateRingCompletion) {
                    android.util.Log.w(
                        "RingSyncCoordinator",
                        "Dropping late ring-completed SpO2 ($settled%, elapsed=${elapsedMs}ms) — deferring to ring history (#156)",
                    )
                } else {
                    PulseEventBus.publishBlocking(
                        PulseEvent.Spo2Result(
                            value = settled, timestamp = java.time.Instant.now(),
                            spot = true, ringWillLogIt = completedByRing,
                        )
                    )
                }
            }
        }
        return result
    }

    suspend fun measureBloodPressure(): Pair<Int, Int>? {
        if (bloodPressureState == MeasureState.MEASURING) return null
        if (!isConnected) { bloodPressureState = MeasureState.FAILED; return null }
        bloodPressureState = MeasureState.MEASURING
        latestBloodPressure = null
        bloodPressureNoReadingReported = false
        val spotToken = spot.begin(YCBTMeasurementMode.BLOOD_PRESSURE)
        engine?.startBloodPressure()
        var result: Pair<Int, Int>? = null
        try {
            result = pollForValue(
                BP_MEASURE_SECONDS.toLong(),
                { latestBloodPressure },
                { bloodPressureNoReadingReported || spot.isRejected(spotToken) || spot.completedSuccessfully(spotToken) == false },
            )
        } finally {
            spot.end(spotToken)
            engine?.stopBloodPressure()
            restartWorkoutHeartRateIfActive()
            bloodPressureState = if (result != null) MeasureState.DONE else MeasureState.FAILED
        }
        return result
    }

    suspend fun measureHRV(): Int? {
        if (streamsSpotVitals) return measureVital(SpotVital.HRV)?.let { kotlin.math.round(it).toInt() }
        if (hrvState == MeasureState.MEASURING) return null
        if (!isConnected) { hrvState = MeasureState.FAILED; return null }
        hrvState = MeasureState.MEASURING
        latestHrvValue = null
        hrvNoReadingReported = false
        val spotToken = spot.begin(YCBTMeasurementMode.HRV)
        engine?.startHRV()
        var result: Int? = null
        try {
            result = pollForValue(
                HRV_MEASURE_SECONDS.toLong(),
                { latestHrvValue },
                { hrvNoReadingReported || spot.isRejected(spotToken) || spot.completedSuccessfully(spotToken) == false },
            )
        } finally {
            spot.end(spotToken)
            engine?.stopHRV()
            restartWorkoutHeartRateIfActive()
            hrvState = if (result != null) MeasureState.DONE else MeasureState.FAILED
        }
        return result
    }

    /**
     * An on-demand HRV / stress / temperature run on a family that streams them (Colmi `0x69`
     * types 10/8/11). Ends on [SpotVitalWindow]'s rule — the ring has gone quiet after streaming —
     * or at the ceiling, taking whatever last value arrived; fails on the ring's not-worn error or
     * a dropped link. The streamed values are never stored (they travel as
     * [PulseEvent.SpotVitalSample]); the one settled reading is published once at the end, so this
     * leg needs no live-sample gate.
     */
    private suspend fun measureVital(vital: SpotVital): Double? {
        if (vitalState(vital) == MeasureState.MEASURING) return null
        setVitalState(vital, MeasureState.IDLE)   // see measureHR: no stale verdict on a refusal
        if (!isConnected) { setVitalState(vital, MeasureState.FAILED); measureDisconnected = true; return null }
        // Refused during a workout, like measureHR: `0x69 <type>` takes over the ring's single
        // realtime engine, so the workout would lose its bpm for the whole run — and on the `0x69 01`
        // fallback stream its keepalive re-arms heart rate ~30 s in, wrecking this run as well.
        if (workoutHRActive) return null
        setVitalState(vital, MeasureState.MEASURING)
        measureNotWorn = false
        measureDisconnected = false
        spotVitalNoReading = null
        spotVitalWindow.begin(vital)
        engine?.startSpotVital(vital)
        var result: Double? = null
        try {
            var aborted = false
            for (i in 0 until SPOT_VITAL_MEASURE_SECONDS * 2) {   // 0.5 s granularity
                if (spotVitalNoReading == vital) { aborted = true; break }
                if (!isConnected) { aborted = true; measureDisconnected = true; break }
                // A workout started inside the run and now owns the realtime engine (see measureHR).
                if (workoutHRActive) { aborted = true; break }
                if (spotVitalWindow.isSettled(System.currentTimeMillis())) break
                delay(500)
            }
            result = if (aborted) null else spotVitalWindow.settled
        } finally {
            // Stop the sensor even on cancellation (see measureHR); the stop hands the ring back
            // the reading, as QRing's does.
            engine?.stopSpotVital(vital, result)
            restartWorkoutHeartRateIfActive()   // `0x6A` preempts the workout's HR stream
            setVitalState(vital, if (result != null) MeasureState.DONE else MeasureState.FAILED)
            result?.let { settled ->
                val now = java.time.Instant.now()
                PulseEventBus.publishBlocking(
                    when (vital) {
                        SpotVital.HRV -> PulseEvent.HrvSample(kotlin.math.round(settled).toInt(), now)
                        SpotVital.STRESS -> PulseEvent.StressSample(kotlin.math.round(settled).toInt(), now)
                        SpotVital.TEMPERATURE -> PulseEvent.TemperatureSample(settled, now)
                    }
                )
            }
        }
        return result
    }

    /**
     * Trigger the combined spot measurement (0x23). The ring replies with 0x24 carrying
     * blood pressure, SpO₂, stress, fatigue and blood sugar in one packet; those decode
     * through the normal event pipeline into Room and onto the Vitals/Today views.
     * Runs for ~45s, matching the official app's combined measurement window.
     */
    suspend fun measureCombined() {
        if (combinedState == MeasureState.MEASURING) return
        if (!isConnected) { combinedState = MeasureState.FAILED; return }
        combinedState = MeasureState.MEASURING
        engine?.startCombinedMeasurement()
        try {
            repeat(combinedMeasureSeconds.toInt()) { delay(1000) }
        } finally {
            engine?.stopCombinedMeasurement()   // stop even on cancellation (see measureHR)
            restartWorkoutHeartRateIfActive()   // the stop preempts the workout's HR stream
            combinedState = MeasureState.DONE
        }
    }

    /**
     * Run the SpO2 leg to its natural end and settle what it collected — the path for a family
     * whose ring reports completion ([RingSyncEngine.signalsMeasurementCompletion]).
     *
     * Mirrors the HR leg's structure: sample the window in 0.5 s steps, break out only where
     * continuing is pointless, and report a value only when the leg was not aborted.
     */
    private suspend fun settleSpO2(spotToken: SpotMeasurementGate.Token): SettledRun {
        var aborted = false
        var completedByRing = false
        var completedAtMs: Long? = null
        val steps = (spo2MeasureSeconds * 2).toInt()   // 0.5s granularity
        for (i in 0 until steps) {
            if (spo2NoReadingReported || spot.isRejected(spotToken)) { aborted = true; break }
            if (!isConnected) { aborted = true; break }
            val completed = spot.completedSuccessfully(spotToken)
            if (completed != null) {
                completedAtMs = System.currentTimeMillis()
                aborted = !completed
                completedByRing = completed
                break
            }
            delay(500)
        }
        return SettledRun(if (aborted) null else spo2Window.settled, completedByRing, completedAtMs)
    }

    /** A leg's outcome: the reading, whether the ring itself ended the run successfully —
     *  which is what decides whether the ring's history will carry its own copy of it —
     *  and when that completion signal was observed (before stop/reopen delays). */
    private data class SettledRun(val value: Int?, val completedByRing: Boolean, val completedAtMs: Long? = null)

    /**
     * Poll for the first value, giving up early when [abort] says continuing is pointless.
     *
     * For the BP and HRV legs a ring's `04 0e` **success** is deliberately not an abort: the leg
     * reads no value out of that push (the vendor re-syncs history instead), and the HRV leg has
     * no live-value frame at all, so treating success as "stop" turned a measurement the ring
     * called successful into a failure. Only the ring's failure verdict ends those legs early;
     * on success they keep their window, as they did before #59.
     */
    private suspend fun <T> pollForValue(
        windowSec: Long,
        value: () -> T?,
        abort: () -> Boolean,
    ): T? {
        val steps = (windowSec * 2).toInt()
        repeat(steps) {
            value()?.let { return it }
            if (abort()) return null
            delay(500)
        }
        return value()
    }

    // MARK: - Event handling

    private fun handle(event: PulseEvent) {
        when (event) {
            is PulseEvent.LiveSampleGate -> Unit   // our own; consumed by EventPersistenceSubscriber
            is PulseEvent.HeartRateSample -> {
                if (event.spot) return   // our own settled reading, not a ring sample
                // During a spot measure the window decides what counts: a sample it rejects is the
                // ring's cached echo (a bpm from hours ago, stamped now), so it must not become the
                // live value either — that echo is exactly the number issue #59 saw on the card
                // next to a "couldn't get a steady reading" error. Outside a measurement there is
                // no window to consult and the workout stream's value passes straight through.
                if (hrState == MeasureState.MEASURING) {
                    if (hrWindow.collect(event.bpm)) latestHRValue = event.bpm
                } else {
                    latestHRValue = event.bpm
                }
            }
            is PulseEvent.HeartRateComplete -> {
                if (hrState == MeasureState.MEASURING && !measurementReceivedReading) {
                    hrNoReadingReported = true
                }
            }
            is PulseEvent.Spo2Result -> {
                // Our own settled reading is already on the card; the window only sees the ring.
                if (event.spot) return
                latestSpO2Value = event.value
                if (spo2State == MeasureState.MEASURING) spo2Window.collect(event.value)
            }
            is PulseEvent.HrvSample -> {
                if (hrvState == MeasureState.MEASURING) latestHrvValue = event.value
            }
            // The ring's stop acknowledgement trails its last streamed frame, so from here the
            // kind's live samples are real again (see LiveGateReopen).
            is PulseEvent.RealtimeStreamStopped -> {
                if (liveGateReopen.onStreamStopped(event.kind)) gateLiveSamples(event.kind, closed = false)
            }
            is PulseEvent.SpotVitalSample -> {
                if (vitalState(event.vital) == MeasureState.MEASURING) {
                    spotVitalWindow.collect(event.vital, event.value, System.currentTimeMillis())
                }
            }
            is PulseEvent.SpotVitalNoReading -> {
                // Only before any value: a late error must not turn a reading into a failure.
                if (vitalState(event.vital) == MeasureState.MEASURING && !spotVitalWindow.receivedReading) {
                    spotVitalNoReading = event.vital
                    measureNotWorn = true
                }
            }
            is PulseEvent.BloodPressureSample -> {
                if (bloodPressureState == MeasureState.MEASURING) {
                    latestBloodPressure = event.systolic to event.diastolic
                }
            }
            is PulseEvent.Spo2Complete -> {
                if (spo2State == MeasureState.MEASURING && latestSpO2Value == null) {
                    spo2NoReadingReported = true
                }
            }
            // The ring ended a spot measurement itself and said how it went (YCBT `04 0e`,
            // issue #59). Ownership is by token inside the gate, so this can only ever end the
            // measurement it names, and only while that measurement is actually running.
            is PulseEvent.MeasurementComplete -> {
                spot.noteCompleted(event.mode, event.success)
            }
            is PulseEvent.MeasurementRejected -> {
                spot.noteRejected(event.mode)
                when (event.mode) {
                    YCBTMeasurementMode.HEART_RATE -> hrNoReadingReported = true
                    YCBTMeasurementMode.SPO2 -> spo2NoReadingReported = true
                    YCBTMeasurementMode.BLOOD_PRESSURE -> bloodPressureNoReadingReported = true
                    YCBTMeasurementMode.HRV -> hrvNoReadingReported = true
                }
            }

            // The CRP ring pushes wear state; `worn == false` means no skin contact, so an optical
            // spot measure can't read (issue #29). Fast-fail the in-flight measure instead of idling
            // out the full window, and flag *why* — but only if no reading landed first (a wear-state
            // drop right after a good reading must not turn a success into a failure). Gated to CRP:
            // other families' wear polarity is unverified (RingDecodedEvent.WearingStatus).
            is PulseEvent.WearState -> {
                if (!event.worn && client.state.value.activeDeviceType == RingDeviceType.CRP) {
                    var flagged = false
                    if (hrState == MeasureState.MEASURING && !measurementReceivedReading) {
                        hrNoReadingReported = true; flagged = true
                    }
                    if (spo2State == MeasureState.MEASURING && latestSpO2Value == null) {
                        spo2NoReadingReported = true; flagged = true
                    }
                    if (flagged) measureNotWorn = true
                }
            }
            is PulseEvent.DeviceStateChanged -> {
                when (event.state) {
                    RingConnectionState.CONNECTED -> lastSyncAt = System.currentTimeMillis()
                    RingConnectionState.DISCONNECTED,
                    RingConnectionState.FAILED,
                    RingConnectionState.IDLE -> {
                        clearSyncProgress()
                        startupEngine = null
                    }
                    else -> {}
                }
            }
            // History records stream in oldest→newest; advance the progress bar by mapping
            // each record's timestamp onto the sync window.
            is PulseEvent.ActivityBucket -> advanceSyncProgress(event.timestamp.toEpochMilli())
            is PulseEvent.ActivityUpdate -> advanceSyncProgress(event.timestamp.toEpochMilli())
            is PulseEvent.SleepTimeline -> advanceSyncProgress(event.timestamp.toEpochMilli())
            is PulseEvent.HistoryMeasurement -> {
                advanceSyncProgress(event.timestamp.toEpochMilli())
            }
            is PulseEvent.SyncProgress -> if (event.stage == "done") finishSyncProgressSoon()
            else -> {}
        }
    }

    // MARK: - Sync progress (mirrors official "Sync data X%")

    private fun beginSyncProgress() {
        syncWindowEnd = System.currentTimeMillis()
        syncWindowStart = syncWindowEnd - syncWindowDays * 86_400_000L
        lastAdvanceAt = syncWindowEnd
        syncResetJob?.cancel()
        _syncProgress.value = 0
        // Never let the indicator stick: if no history record advances it for a while
        // (e.g. a stale link, or the ring has nothing to send), wrap it up / hide it.
        syncResetJob = scope.launch {
            while (isActive) {
                delay(SYNC_STALL_CHECK_MS)
                val v = _syncProgress.value ?: break
                if (v >= 100) break
                if (System.currentTimeMillis() - lastAdvanceAt > SYNC_STALL_MS) {
                    if (v > 0) finishSyncProgressSoon() else _syncProgress.value = null
                    break
                }
            }
        }
    }

    private fun advanceSyncProgress(recordEpochMs: Long) {
        // Only while a sync is active — ignore live measurements arriving after sync.
        val current = _syncProgress.value ?: return
        if (syncWindowEnd <= syncWindowStart) return
        val span = (syncWindowEnd - syncWindowStart).toDouble()
        val pct = (((recordEpochMs - syncWindowStart) * 100.0) / span).toInt().coerceIn(0, 100)
        lastAdvanceAt = System.currentTimeMillis()  // data is flowing — keep the bar alive
        if (pct > current) _syncProgress.value = pct
        if (pct >= 100) finishSyncProgressSoon()
    }

    private fun finishSyncProgressSoon() {
        if (_syncProgress.value == null) return
        syncResetJob?.cancel()
        syncResetJob = scope.launch {
            _syncProgress.value = 100
            delay(1500)
            _syncProgress.value = null
        }
    }

    private fun clearSyncProgress() {
        syncResetJob?.cancel()
        _syncProgress.value = null
    }
}

/**
 * The persisted per-device measurement config, or null when the user never saved one.
 * Shared by the foreground coordinator and the background [RingSyncWorker] so BOTH
 * connect handshakes push the user's saved settings. null tells the engine to seed
 * from the ring's own reported settings instead of force-writing all-on defaults —
 * which would silently override ring-side settings (e.g. a 60-min HR interval or
 * temperature off, configured in the official app) on every fresh install.
 */
internal suspend fun loadPersistedMeasurementSettings(db: PulseLoopDatabase): MeasurementSettings? {
    val device = try { db.deviceDao().current() } catch (_: Exception) { null }
        ?: return null
    val config = try { db.deviceMeasurementConfigDao().byDevice(device.id) } catch (_: Exception) { null }
        ?: return null
    return MeasurementSettings(
        hrEnabled = config.hrEnabled,
        hrIntervalMinutes = config.hrIntervalMinutes,
        spo2Enabled = config.spo2Enabled,
        spo2IntervalMinutes = config.spo2IntervalMinutes,
        stressEnabled = config.stressEnabled,
        hrvEnabled = config.hrvEnabled,
        temperatureEnabled = config.temperatureEnabled,
    )
}

/**
 * Persist the config the engine seeded from the ring's own reported settings as this
 * device's initial DeviceMeasurementConfig. Only fills the gap — a config the user saved
 * (or a concurrent seed) always wins, and no row is written without a current device.
 */
internal suspend fun persistSeededMeasurementConfig(
    db: PulseLoopDatabase,
    settings: MeasurementSettings,
) {
    val device = try { db.deviceDao().current() } catch (_: Exception) { null } ?: return
    val existing = try { db.deviceMeasurementConfigDao().byDevice(device.id) } catch (_: Exception) { null }
    if (existing != null) return
    try {
        db.deviceMeasurementConfigDao().upsert(
            com.pulseloop.data.entity.DeviceMeasurementConfigEntity(
                deviceId = device.id,
                hrIntervalMinutes = settings.hrIntervalMinutes,
                hrEnabled = settings.hrEnabled,
                spo2Enabled = settings.spo2Enabled,
                stressEnabled = settings.stressEnabled,
                hrvEnabled = settings.hrvEnabled,
                temperatureEnabled = settings.temperatureEnabled,
            )
        )
    } catch (_: Exception) {}
}

/** The persisted user profile as ring-protocol values, or null when no profile saved. */
internal suspend fun loadPersistedUserProfile(
    db: PulseLoopDatabase,
    apiKeyStore: ApiKeyStore?,
): UserProfileValues? {
    val profile = try { db.userProfileDao().get() } catch (_: Exception) { null } ?: return null
    return UserProfileValues.from(
        metric = apiKeyStore?.resolvedUnitSystem != com.pulseloop.settings.UnitSystem.IMPERIAL,
        sex = profile.sex, age = profile.age,
        heightCm = profile.heightCm, weightKg = profile.weightKg,
    )
}
