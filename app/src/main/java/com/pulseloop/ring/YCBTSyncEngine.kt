package com.pulseloop.ring

/**
 * Ported from YCBTSyncEngine.swift.
 * YCBT sync engine. Connect is a parameterized handshake, followed by the history sync.
 */

class YCBTSyncEngine(
    private val writer: RingCommandWriter?,
    private val transfer: YCBTHistoryTransfer,
    private val profile: YCBTFamilyProfile = YCBTFamilyProfile(
        baselineCapabilities = YCBTCoordinator.capabilities,
        bitmapGatedCapabilities = YCBTCoordinator.bitmapGatedCapabilities,
    ),
) : RingSyncEngine {
    private val encoder = YCBTEncoder()

    private var measurementSettings = MeasurementSettings.ALL_ON_DEFAULT
    private var userProfile = UserProfileValues(metric = true, gender = 0x02u, age = 25u, heightCm = 175u, weightKg = 70u)
    private var requestActivityAfterStartupHistory = false
    private var historyCapabilities = profile.baselineCapabilities

    /**
     * 45 s, not the family default (issue #59). A captured YCBT run shows the PPG spending its
     * first ~26 s on a flat pre-converged plateau and the ring ending the measurement itself at
     * ~35 s with `04 0e`; at 30 s the leg was cut off within a few samples of the real reading and
     * reported that it never steadied. The measurement still ends on `04 0e` — this only raises
     * the fallback ceiling far enough that the ring gets to send it.
     */
    override val spotHeartRateSeconds: Int = 45

    /**
     * Five instrumented SpO₂ captures on the #59 ring all ended with `04 0e` at **t+63.1 s**, to
     * the tenth of a second, regardless of when samples arrived or stopped (the RC-1 capture ended
     * at t+50 s, so it is per-session, not a constant). At the 60 s default the leg timed out three
     * seconds before the ring's own verdict and settled on the fallback; this leaves room for it.
     */
    override val spotSpo2Seconds: Int = 75

    /** These rings end a spot measurement with `04 0e` (issue #59), confirmed on hardware for both
     *  heart rate (`{00 01}`) and SpO2 (`{02 01}`). */
    override val signalsMeasurementCompletion: Boolean = true

    companion object {
        private val HISTORY_TYPES: List<YCBTHistoryType> = listOf(
            YCBTHistoryType.SPORT, YCBTHistoryType.SLEEP, YCBTHistoryType.HEART,
            YCBTHistoryType.BLOOD, YCBTHistoryType.ALL,
            YCBTHistoryType.SPO2, YCBTHistoryType.TEMPERATURE,
            YCBTHistoryType.COMPREHENSIVE, YCBTHistoryType.BODY_DATA,
        )
        private val VITALS_TYPES: List<YCBTHistoryType> = listOf(YCBTHistoryType.HEART, YCBTHistoryType.ALL)
    }

    @Synchronized
    override fun runStartup() {
        requestActivityAfterStartupHistory = true
        for (command in encoder.startupSequence(
            measurement = measurementSettings,
            profile = userProfile,
            capabilities = historyCapabilities,
            queryChipScheme = profile.queryChipSchemeAtStartup,
            supportsBloodPressureMonitor = profile.supportsBloodPressureMonitor,
        )) {
            writer?.enqueue(command)
        }
        transfer.start(types = supportedHistoryTypes(HISTORY_TYPES), isFullSync = true)
    }

    @Synchronized
    override fun handle(event: RingDecodedEvent) {
        if (event is RingDecodedEvent.SupportFunctions) {
            transfer.noteCapabilityBitmap()
            val previousTypes = supportedHistoryTypes(HISTORY_TYPES).toSet()
            val previousCapabilities = historyCapabilities
            historyCapabilities = profile.baselineCapabilities +
                event.capabilities.intersect(profile.bitmapGatedCapabilities)
            for (command in encoder.monitorCommands(
                measurementSettings,
                historyCapabilities - previousCapabilities,
                profile.supportsBloodPressureMonitor,
            )) {
                writer?.enqueue(command)
            }
            val addedCapabilities = historyCapabilities - previousCapabilities
            val newlySupported = supportedHistoryTypes(HISTORY_TYPES)
                .filterNot(previousTypes::contains)
                .toMutableList()
            // ALL carries optional fields as well as baseline SpO2. If capability discovery lands
            // after its first pass, fetch it once more so newly accepted values are not lost.
            if (addedCapabilities.any {
                    it == WearableCapability.BLOOD_PRESSURE ||
                        it == WearableCapability.HRV ||
                        it == WearableCapability.TEMPERATURE ||
                        it == WearableCapability.BLOOD_SUGAR
                }) {
                newlySupported.add(YCBTHistoryType.ALL)
            }
            transfer.append(newlySupported)
        }
        // The early startup command enables live status while the ring is still processing its
        // connect handshake. Some R10M firmware acknowledges it without immediately publishing
        // the current cumulative activity. Ask once more after the startup history walk, when the
        // connection is settled, so reconnect updates steps without requiring pull-to-refresh.
        if (event is RingDecodedEvent.HistorySyncFinished && requestActivityAfterStartupHistory) {
            requestActivityAfterStartupHistory = false
            writer?.enqueue(encoder.enableLiveStatus())
        }
    }

    @Synchronized
    override fun refresh() {
        // Ask for current cumulative activity before the slower multi-type history walk. Without
        // this, pull-to-refresh can leave steps stale until an unsolicited live push arrives.
        writer?.enqueue(encoder.enableLiveStatus())
        transfer.start(types = supportedHistoryTypes(HISTORY_TYPES), isFullSync = true)
    }

    @Synchronized
    override fun querySleep() {
        transfer.start(types = supportedHistoryTypes(listOf(YCBTHistoryType.SLEEP)), isFullSync = false)
    }

    @Synchronized
    override fun syncVitalsHistory() {
        transfer.start(types = supportedHistoryTypes(VITALS_TYPES), isFullSync = false)
    }

    @Synchronized
    override fun syncSleepNow() {
        transfer.start(types = supportedHistoryTypes(listOf(YCBTHistoryType.SLEEP)), isFullSync = false)
    }

    private fun supportedHistoryTypes(types: List<YCBTHistoryType>): List<YCBTHistoryType> =
        types.filter { type ->
            when (type) {
                YCBTHistoryType.SPORT -> WearableCapability.STEPS in historyCapabilities
                YCBTHistoryType.SLEEP -> WearableCapability.SLEEP in historyCapabilities
                YCBTHistoryType.HEART -> WearableCapability.HEART_RATE in historyCapabilities
                YCBTHistoryType.BLOOD -> WearableCapability.BLOOD_PRESSURE in historyCapabilities
                YCBTHistoryType.ALL -> true
                YCBTHistoryType.SPO2 -> WearableCapability.SPO2_HISTORY in historyCapabilities
                YCBTHistoryType.TEMPERATURE -> WearableCapability.TEMPERATURE in historyCapabilities
                YCBTHistoryType.COMPREHENSIVE -> WearableCapability.BLOOD_SUGAR in historyCapabilities
                YCBTHistoryType.BODY_DATA ->
                    WearableCapability.HRV in historyCapabilities ||
                        WearableCapability.STRESS in historyCapabilities ||
                        WearableCapability.FATIGUE in historyCapabilities
                else -> false
            }
        }

    override fun setMeasurementSettings(settings: MeasurementSettings?) {
        if (settings != null) measurementSettings = settings
    }

    override fun applyMeasurementSettings(settings: MeasurementSettings) {
        measurementSettings = settings
        for (command in encoder.monitorCommands(
            settings,
            historyCapabilities,
            profile.supportsBloodPressureMonitor,
        )) {
            writer?.enqueue(command)
        }
    }

    override fun setUserProfile(profile: UserProfileValues) {
        userProfile = profile
    }

    override fun applyUserProfile(profile: UserProfileValues) {
        userProfile = profile
        writer?.enqueue(encoder.userInfo(profile))
    }

    override fun startHeartRate() {
        writer?.enqueue(encoder.heartRateStart())
    }

    override fun stopHeartRate() {
        writer?.enqueue(encoder.heartRateStop())
    }

    override fun startSpO2() {
        writer?.enqueue(encoder.spo2Start())
    }

    override fun stopSpO2() {
        writer?.enqueue(encoder.spo2Stop())
    }

    override fun startHRV() {
        writer?.enqueue(encoder.hrvStart())
    }

    override fun stopHRV() {
        writer?.enqueue(encoder.hrvStop())
    }

    override fun startBloodPressure() {
        writer?.enqueue(encoder.bloodPressureStart())
    }

    override fun stopBloodPressure() {
        writer?.enqueue(encoder.bloodPressureStop())
    }

    override fun findDevice() {
        writer?.enqueue(encoder.findDevice())
    }

    override fun setGoal(steps: Int) {
        // Unverified for this ring; goal is persisted app-side.
    }

    override fun powerOff(): Boolean {
        val w = writer ?: return false
        w.enqueue(encoder.shutDown())
        return true
    }
    override fun factoryReset() {}
    override fun startCombinedMeasurement() = startBloodPressure()
    override fun stopCombinedMeasurement() = stopBloodPressure()

    override fun resyncTime() {
        writer?.enqueue(encoder.setTime())
    }
    override fun setUserInfo(ageYears: Int, isMale: Boolean, heightCm: Int, weightKg: Int) {}
    override fun setBloodPressureAdjust(systolic: Int, diastolic: Int) {}
    override fun setAppId(appId: String) {}
    override fun setOnMeasurementConfigSeeded(callback: (MeasurementSettings) -> Unit) {}
    override fun setOnBondRequested(callback: () -> Unit) {}

    override fun handleRawNotify(data: ByteArray) {}
}
