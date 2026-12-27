package com.pulseloop.ring

import org.junit.Assert.*
import org.junit.Test

class YCBTHealthRecordsTest {

    private fun bytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        require(clean.length % 2 == 0)
        return clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun values(kind: MeasurementKind, events: List<RingDecodedEvent>): List<Double> {
        return events.mapNotNull { event ->
            if (event is RingDecodedEvent.HistoryMeasurement && event.kind_field == kind) event.value else null
        }
    }

    private fun timestamps(events: List<RingDecodedEvent>): List<java.time.Instant> {
        return events.mapNotNull { event ->
            if (event is RingDecodedEvent.HistoryMeasurement) event._timestamp else null
        }
    }

    // Fixtures
    private val capturedBodyRecord = bytes("1cf0de3103023e0505030402050530002a0c3700b00484030d000000")
    private val capturedHeartRecords = bytes(
        "1cf0de3100471afede310042260cdf31003f3b1adf31003e4328df3100425136df31003c6444df3100419852df31003a"
    )
    private val capturedAllRecords = bytes(
        "1cf0de31080d47734c620e3404000f00000033de1afede31000042704a610d2b02000f000000d24b260cdf3100003f70" +
        "49610db106000f000000ce273b1adf3100003e6d49600c5f02000f00000077a54328df310000426f49610d2105000f00" +
        "0000474b5136df3100003c6f47600c2104000f00000024f66444df310000416e49610d3d05000f00000015769852df31" +
        "00003a6a465f0c8002000f000000d89d"
    )
    private val capturedNight = bytes(
        "affaa4019fe9de31bd58df31ffff971efb15733af29fe9de313c0500f1dceede312d0100f30af0de31d90100f2e4f1de31c9" +
        "0400f1aef6de31320100f3e1f7de31c10100f2a3f9de31b50400f159fede319b0100f3f5ffde31b00100f2a501df31660200" +
        "f10b04df313d0500f34809df31ae0800f2f611df31cc0100f1c213df31170200f3d915df317d0100f25617df31ef0000f345" +
        "18df31060100f24b19df31670200f1b21bdf31910000f2431cdf31030000f3461cdf314c0000f2921cdf31f70100f3891edf" +
        "31720200f2fb20df31e00000f3db21df31590100f23423df310e0100f34224df31d30100f21526df317a0000f38f26df31c1" +
        "0000f25027df31be0400f10f2cdf312f0100f33f2ddf31aa0100f2ea2edf317a0500f16534df316b0100f3d135df319e0000" +
        "f17036df319e0100f20e38df31450500f1543ddf318b0100f3e03edf31de0100f2bf40df31000500f1c045df315e0100f31f" +
        "47df31730100f29348df31a00000f13449df319c0000f2d049df316d0500f13e4fdf31410100f38050df31d80100f25952df" +
        "31050100f15f53df311e0100f27d54df31400400"
    )

    @Test
    fun `heart rate records decode every record`() {
        val events = YCBTHealthRecords.heartRate(capturedHeartRecords)
        assertEquals(listOf(71.0, 66.0, 63.0, 62.0, 66.0, 60.0, 65.0, 58.0), values(MeasurementKind.HEART_RATE, events))
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `heart rate drops zero samples`() {
        val buffer = bytes("1cf0de310000" + "1afede310042")
        assertEquals(1, YCBTHealthRecords.heartRate(buffer).size)
    }

    @Test
    fun `combined vitals decodes BP SpO2 and HRV without activity`() {
        val events = YCBTHealthRecords.combinedVitals(capturedAllRecords)
        assertEquals(listOf(98.0, 97.0, 97.0, 96.0, 97.0, 96.0, 97.0, 95.0), values(MeasurementKind.SPO2, events))
        assertEquals(listOf(52.0, 43.0, 177.0, 95.0, 33.0, 33.0, 61.0, 128.0), values(MeasurementKind.HRV, events))
        val bloodPressure = events.filterIsInstance<RingDecodedEvent.BloodPressureSample>()
        assertEquals(listOf(115, 112, 112, 109, 111, 111, 110, 106), bloodPressure.map { it.systolic })
        assertEquals(70, bloodPressure.last().diastolic)
        assertTrue(bloodPressure.all { it.isHistory })
        assertFalse(events.any { it is RingDecodedEvent.ActivityUpdate })
    }

    @Test
    fun `combined vitals decodes respiratory rate`() {
        val events = YCBTHealthRecords.combinedVitals(capturedAllRecords)
        assertEquals(listOf(14.0, 13.0, 13.0, 12.0, 13.0, 12.0, 13.0, 12.0), values(MeasurementKind.RESPIRATORY_RATE, events))
    }

    @Test
    fun `combined vitals skips unmeasured temperature and blood sugar`() {
        val events = YCBTHealthRecords.combinedVitals(capturedAllRecords)
        assertTrue(values(MeasurementKind.TEMPERATURE, events).isEmpty())
        assertTrue(values(MeasurementKind.BLOOD_SUGAR, events).isEmpty())
    }

    @Test
    fun `combined vitals decodes temperature and blood sugar when present`() {
        val events = YCBTHealthRecords.combinedVitals(bytes("1cf0de31721046764f610f3a0324061504370000"))
        assertEquals(36.6, values(MeasurementKind.TEMPERATURE, events).firstOrNull() ?: 0.0, 0.001)
        assertEquals(99.088, values(MeasurementKind.BLOOD_SUGAR, events).firstOrNull() ?: 0.0, 0.001)
    }

    @Test
    fun `unworn combined vitals record produces no activity`() {
        val events = YCBTHealthRecords.combinedVitals(bytes("1cf0de31080d4700000000000000000000000000"))
        assertTrue(events.isEmpty())
    }

    @Test
    fun `partial trailing record is dropped`() {
        val events = YCBTHealthRecords.heartRate(bytes("1cf0de310047" + "1afede3100"))
        assertEquals(1, events.size)
    }

    @Test
    fun `sleep decodes a full night matching the app`() {
        val event = YCBTHealthRecords.sleep(capturedNight).first() as RingDecodedEvent.SleepTimeline
        val deep = event.stages.count { it == SleepStage.DEEP }
        val light = event.stages.count { it == SleepStage.LIGHT }
        val rem = event.stages.count { it == SleepStage.REM }
        assertTrue(kotlin.math.abs(93 - deep) <= 3)
        assertTrue(kotlin.math.abs(249 - light) <= 3)
        assertTrue(kotlin.math.abs(130 - rem) <= 3)
        assertFalse(event.stages.contains(SleepStage.AWAKE))
        assertTrue(event.completeSession)
    }

    @Test
    fun `multiple sessions in one buffer`() {
        val timelines = YCBTHealthRecords.sleep(capturedNight + capturedNight).filterIsInstance<RingDecodedEvent.SleepTimeline>()
        assertEquals(2, timelines.size)
    }

    /**
     * Issue #63: the night the ring split in two — the second record must decode as its own
     * session with its own start, not be folded into or lost behind the first.
     */
    @Test
    fun `two adjacent sessions decode as two timelines with their own starts`() {
        val firstStart = 0x31def01c
        val secondStart = firstStart + (3 * 60 + 9) * 60          // 03:21, three minutes after 03:18
        val first = sleepSession(listOf(0xf2 to 124 * 60, 0xf1 to 62 * 60), baseStart = firstStart)
        val second = sleepSession(listOf(0xf2 to 119 * 60, 0xf1 to 124 * 60), baseStart = secondStart)
        val timelines = YCBTHealthRecords.sleep(first + second).filterIsInstance<RingDecodedEvent.SleepTimeline>()

        assertEquals(2, timelines.size)
        assertEquals(186, timelines[0].stages.size)
        assertEquals(243, timelines[1].stages.size)
        assertEquals(YCBTBytes.date(firstStart), timelines[0]._timestamp)
        assertEquals(YCBTBytes.date(secondStart), timelines[1]._timestamp)
    }

    /** A record whose declared length lies must not take the following session down with it:
     *  the parser resynchronises on the next `af fa`. */
    @Test
    fun `a record with a wrong declared length does not swallow the next session`() {
        val bad = sleepSession(listOf(0xf2 to 60 * 60)).also { it[2] = 12 }   // claims 12 bytes: no segments
        val good = sleepSession(listOf(0xf1 to 30 * 60))
        val timelines = YCBTHealthRecords.sleep(bad + good).filterIsInstance<RingDecodedEvent.SleepTimeline>()

        assertEquals(1, timelines.size)
        assertEquals(30, timelines.single().stages.size)
    }

    @Test
    fun `nap segment does not truncate the night`() {
        val session = sleepSession(listOf(
            0xf2 to 60 * 60,
            0xf5 to 20 * 60,
            0xf1 to 30 * 60,
        ))
        val event = YCBTHealthRecords.sleep(session).first() as RingDecodedEvent.SleepTimeline
        assertEquals(60, event.stages.count { it == SleepStage.LIGHT })
        assertEquals(20, event.stages.count { it == SleepStage.UNKNOWN })
        assertEquals(30, event.stages.count { it == SleepStage.DEEP })
    }

    @Test
    fun `segment duration is u24`() {
        val session = sleepSession(listOf(0xf2 to 72_000))
        val event = YCBTHealthRecords.sleep(session).first() as RingDecodedEvent.SleepTimeline
        assertEquals(1200, event.stages.size)
    }

    @Test
    fun `malformed sleep durations are bounded to one day`() {
        val session = sleepSession(listOf(0xf2 to 0xFFFFFF, 0xf1 to 60 * 60))
        val event = YCBTHealthRecords.sleep(session).first() as RingDecodedEvent.SleepTimeline

        assertEquals(24 * 60, event.stages.size)
        assertTrue(event.stages.all { it == SleepStage.LIGHT })
    }

    @Test
    fun `repeated segment is counted once`() {
        var session = sleepSession(listOf(0xf2 to 30 * 60, 0xf1 to 30 * 60, 0xf3 to 30 * 60))
        val deep = session.copyOfRange(20 + 8, 20 + 16)
        session[2] = (20 + 4 * 8).toByte()
        session[3] = 0
        session += deep
        val event = YCBTHealthRecords.sleep(session).first() as RingDecodedEvent.SleepTimeline
        assertEquals(30, event.stages.count { it == SleepStage.DEEP })
        assertEquals(90, event.stages.size)
    }

    @Test
    fun `truncated session is clamped`() {
        var session = sleepSession(listOf(0xf2 to 600, 0xf1 to 600))
        session = session.copyOfRange(0, session.size - 8)
        val event = YCBTHealthRecords.sleep(session).first() as RingDecodedEvent.SleepTimeline
        assertEquals(10, event.stages.size)
        assertFalse(event.completeSession)
    }

    @Test
    fun `header longer than one day falls back instead of expanding the session`() {
        val start = 0x31def01c
        val record = sleepRecordAt(
            start,
            start + 24 * 60 * 60 + 59,
            listOf(Triple(0xf2, start, 30 * 60)),
        )
        val event = YCBTHealthRecords.sleep(record).single() as RingDecodedEvent.SleepTimeline

        assertFalse(event.completeSession)
        assertEquals(30, event.stages.size)
    }

    @Test
    fun `valid full night header on a truncated record does not invent or replace its missing tail`() {
        val start = 0x31def01c
        val complete = sleepRecordAt(
            start,
            start + 8 * 60 * 60,
            listOf(
                Triple(0xf2, start + 30 * 60, 60 * 60),
                Triple(0xf1, start + 90 * 60, 6 * 60 * 60),
            ),
        )
        val event = YCBTHealthRecords.sleep(complete.copyOf(complete.size - 8))
            .single() as RingDecodedEvent.SleepTimeline

        assertFalse(event.completeSession)
        assertEquals(YCBTBytes.date(start + 30 * 60), event._timestamp)
        assertEquals(60, event.stages.size)
        assertTrue(event.stages.all { it == SleepStage.LIGHT })
    }

    @Test
    fun `record with a partial segment width is not authoritative`() {
        val start = 0x31def01c
        val session = sleepRecordAt(
            start,
            start + 60 * 60,
            listOf(Triple(0xf2, start, 60 * 60)),
        ) + byteArrayOf(0)
        session[2] = (session.size and 0xFF).toByte()
        session[3] = ((session.size ushr 8) and 0xFF).toByte()

        val event = YCBTHealthRecords.sleep(session).single() as RingDecodedEvent.SleepTimeline

        assertFalse(event.completeSession)
        assertEquals(60, event.stages.size)
    }

    @Test
    fun `partial-width record advances by its declared length before the next record`() {
        val firstStart = 0x31def01c
        val malformed = (sleepRecordAt(
            firstStart,
            firstStart + 60 * 60,
            listOf(Triple(0xf2, firstStart, 60 * 60)),
        ) + byteArrayOf(0)).also {
            it[2] = (it.size and 0xFF).toByte()
            it[3] = ((it.size ushr 8) and 0xFF).toByte()
        }
        val secondStart = firstStart + 150 * 60
        val valid = sleepRecordAt(
            secondStart,
            secondStart + 120 * 60,
            listOf(Triple(0xf1, secondStart, 120 * 60)),
        )

        val events = YCBTHealthRecords.sleep(malformed + valid)
            .filterIsInstance<RingDecodedEvent.SleepTimeline>()

        assertEquals(2, events.size)
        assertFalse(events[0].completeSession)
        assertEquals(YCBTBytes.date(secondStart), events[1]._timestamp)
        assertTrue(events[1].completeSession)
        assertEquals(120, events[1].stages.size)
    }

    @Test
    fun `truncated record stops at the following record preamble instead of borrowing it`() {
        val firstStart = 0x31def01c
        val truncated = sleepRecordAt(
            firstStart,
            firstStart + 120 * 60,
            listOf(Triple(0xf2, firstStart, 60 * 60)),
        ).also {
            val claimed = it.size + 8
            it[2] = (claimed and 0xFF).toByte()
            it[3] = ((claimed ushr 8) and 0xFF).toByte()
        }
        val secondStart = firstStart + 180 * 60
        val valid = sleepRecordAt(
            secondStart,
            secondStart + 90 * 60,
            listOf(Triple(0xf1, secondStart, 90 * 60)),
        )

        val events = YCBTHealthRecords.sleep(truncated + valid)
            .filterIsInstance<RingDecodedEvent.SleepTimeline>()

        assertEquals(2, events.size)
        assertFalse(events[0].completeSession)
        assertEquals(60, events[0].stages.size)
        assertEquals(YCBTBytes.date(secondStart), events[1]._timestamp)
        assertTrue(events[1].completeSession)
        assertEquals(90, events[1].stages.size)
    }

    @Test
    fun `SpO2 records decode`() {
        val events = YCBTHealthRecords.spo2(bytes("1cf0de3100611afede310100260cdf31005f"))
        assertEquals(listOf(97.0, 95.0), values(MeasurementKind.SPO2, events))
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `blood pressure records decode`() {
        val events = YCBTHealthRecords.bloodPressure(bytes("1cf0de3101764f401afede3100000000"))
        val bloodPressure = events.filterIsInstance<RingDecodedEvent.BloodPressureSample>()
        assertEquals(listOf(118), bloodPressure.map { it.systolic })
        assertEquals(listOf(79), bloodPressure.map { it.diastolic })
        assertEquals(listOf(64.0), values(MeasurementKind.HEART_RATE, events))
        assertTrue(bloodPressure.all { it.isHistory })
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `body data decodes HRV in ms and stress fatigue on apps hundred scale`() {
        val events = YCBTHealthRecords.bodyData(capturedBodyRecord)
        assertEquals(62.5, values(MeasurementKind.HRV, events).firstOrNull() ?: 0.0, 0.001)
        assertEquals(53.0, values(MeasurementKind.STRESS, events).firstOrNull() ?: 0.0, 0.001)
        assertEquals(42.0, values(MeasurementKind.FATIGUE, events).firstOrNull() ?: 0.0, 0.001)
        assertEquals(42.0, values(MeasurementKind.VO2MAX, events).firstOrNull() ?: 0.0, 0.001)
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `stress score is digit concatenated not a decimal composite`() {
        assertEquals(53.0, YCBTHealthRecords.score(5, 3), 0.001)
        assertEquals(70.0, YCBTHealthRecords.score(7, 0), 0.001)
        assertEquals(100.0, YCBTHealthRecords.score(10, 0), 0.001)
        assertEquals(5.3, YCBTHealthRecords.composite(5, 3), 0.001)
    }

    @Test
    fun `short body data record is dropped not misread`() {
        val events = YCBTHealthRecords.bodyData(capturedBodyRecord + capturedBodyRecord.copyOfRange(0, 17))
        assertEquals(1, values(MeasurementKind.HRV, events).size)
        assertEquals(listOf(42.0), values(MeasurementKind.VO2MAX, events))
    }

    @Test
    fun `sport records decode to activity buckets`() {
        val events = YCBTHealthRecords.sport(bytes("1cf0de31a0f3de318002e00119001afede319e01df31000000000000"))
        assertEquals(1, events.size)
        val bucket = events.first() as RingDecodedEvent.ActivityBucket
        assertEquals(YCBTBytes.date(836_694_044), bucket._timestamp)
        assertEquals(640, bucket.steps)
        assertEquals(480, bucket.distanceMeters)
    }

    @Test
    fun `temperature records decode with string concat fraction`() {
        val events = YCBTHealthRecords.temperature(bytes("1cf0de310024051afede31002419260cdf3100000f"))
        val temps = values(MeasurementKind.TEMPERATURE, events)
        assertEquals(2, temps.size)
        assertEquals(36.5, temps[0], 0.001)
        assertEquals(36.25, temps[1], 0.001)
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `temperature filler fraction is dropped even with non zero integer`() {
        val events = YCBTHealthRecords.temperature(bytes("1cf0de3100240f" + "1afede3100000f"))
        assertTrue(values(MeasurementKind.TEMPERATURE, events).isEmpty())
    }

    @Test
    fun `comprehensive decodes blood sugar as mgdl`() {
        val events = YCBTHealthRecords.comprehensive(bytes(
            "1cf0de3101050500000000000000000000000000000000000000000000000000000000000000000000000000" +
            "1afede31010000000000000000000000000000000000000000000000000000000000000000000000000000000000"
        ))
        val sugar = values(MeasurementKind.BLOOD_SUGAR, events)
        assertEquals(1, sugar.size)
        assertEquals(99.088, sugar[0], 0.001)
        assertEquals(YCBTBytes.date(836_694_044), timestamps(events).first())
    }

    @Test
    fun `every catalog type decodes through the type table`() {
        val spo2 = bytes("1cf0de3100611afede310100260cdf31005f")
        val blood = bytes("1cf0de3101764f401afede3100000000")
        val sport = bytes("1cf0de31a0f3de318002e00119001afede319e01df31000000000000")
        val temperature = bytes("1cf0de310024051afede31002419260cdf3100000f")

        assertEquals(2, YCBTHealthRecords.decode(spo2, YCBTHistoryType.SPO2).size)
        assertEquals(2, YCBTHealthRecords.decode(blood, YCBTHistoryType.BLOOD).size)
        assertEquals(1, YCBTHealthRecords.decode(sport, YCBTHistoryType.SPORT).size)
        assertEquals(2, YCBTHealthRecords.decode(temperature, YCBTHistoryType.TEMPERATURE).size)
        assertEquals(4, YCBTHealthRecords.decode(capturedBodyRecord, YCBTHistoryType.BODY_DATA).size)
        assertEquals(8 * 4, YCBTHealthRecords.decode(capturedAllRecords, YCBTHistoryType.ALL).size)
        assertFalse(YCBTHealthRecords.decode(capturedNight, YCBTHistoryType.SLEEP).isEmpty())
        assertFalse(YCBTHealthRecords.decode(capturedHeartRecords, YCBTHistoryType.HEART).isEmpty())
    }

    /**
     * Issue #63: the stored run has to end where the ring says the session ended. Concatenating
     * each segment's rounded minutes drifts — 470 against this record's declared 474 — and
     * `completeSessionSurvivors` grows its retirement run across blocks that abut end-to-start,
     * so a minute of drift in the other direction retires a whole neighbouring session.
     */
    @Test
    fun `a session spans exactly the header's declared start and end`() {
        val event = YCBTHealthRecords.sleep(capturedNight).first() as RingDecodedEvent.SleepTimeline
        val headerStart = 0x31dee99f
        val headerEnd = 0x31df58bd
        assertEquals(YCBTBytes.date(headerStart), event._timestamp)
        assertEquals((headerEnd - headerStart) / 60, event.stages.size)
    }

    /**
     * Issue #63: the night that broke on rc6 — two records a minute apart. The first record's
     * segments round one minute long, which under concatenation put its end exactly on the
     * second's start; the merge rule then read the two as one contiguous run and retired the
     * first. Placed against the header, the minute of gap survives.
     */
    @Test
    fun `a record whose segments round long still ends at its declared end`() {
        val firstStart = 0x31def01c
        val firstEnd = firstStart + 322 * 60
        val secondStart = firstEnd + 60
        // Sub-minute segments: concatenation floors each at a minute and overshoots the record.
        val first = sleepRecord(
            firstStart,
            firstEnd,
            listOf(0xf2 to 320 * 60) + List(4) { 0xf1 to 20 },
        )
        val second = sleepRecord(secondStart, secondStart + 151 * 60, listOf(0xf2 to 151 * 60))
        val timelines = YCBTHealthRecords.sleep(first + second)
            .filterIsInstance<RingDecodedEvent.SleepTimeline>()

        assertEquals(2, timelines.size)
        assertEquals(322, timelines[0].stages.size)
        val firstEndInstant = timelines[0]._timestamp.plusSeconds(322 * 60L)
        assertTrue(firstEndInstant.isBefore(timelines[1]._timestamp))
        assertEquals(60L, timelines[1]._timestamp.epochSecond - firstEndInstant.epochSecond)
    }

    /** A record the ring bounds itself reports wake for the minutes no segment claims. */
    @Test
    fun `minutes no segment claims read as awake`() {
        val start = 0x31def01c
        val record = sleepRecord(start, start + 60 * 60, listOf(0xf2 to 30 * 60))
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline
        assertEquals(60, event.stages.size)
        assertEquals(30, event.stages.count { it == SleepStage.LIGHT })
        assertEquals(30, event.stages.count { it == SleepStage.AWAKE })
        assertTrue(event.stages.take(30).all { it == SleepStage.LIGHT })
    }

    /**
     * Issue #63: the ring emits zero-length segments, and one that shares a start time with a
     * real segment used to take its place in the de-duplication — the real segment was dropped
     * and the minutes it claimed read as wake instead. All four duplicate starts in the
     * reporter's thirteen-record night dump are this shape: a zero-length LIGHT immediately
     * ahead of a real 76–105 s segment.
     */
    @Test
    fun `a zero-length segment does not shadow a real segment sharing its start`() {
        val start = 0x31def01c
        val record = sleepRecord(start, start + 10 * 60, listOf(
            0xf2 to 5 * 60,     // LIGHT, 00:00–05:00
            0xf1 to 0,          // zero-length DEEP at 05:00 — claims no minute
            0xf3 to 5 * 60,     // REM, 05:00–10:00, sharing the zero-length segment's start
        ))
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline

        assertEquals(5, event.stages.count { it == SleepStage.LIGHT })
        assertEquals(5, event.stages.count { it == SleepStage.REM })
        assertFalse(event.stages.contains(SleepStage.AWAKE))
    }

    /** A record whose header carries no bounds keeps the segment-concatenation reading. */
    @Test
    fun `a record with no header bounds falls back to concatenated segments`() {
        val event = YCBTHealthRecords.sleep(sleepSession(listOf(0xf2 to 30 * 60, 0xf1 to 30 * 60)))
            .first() as RingDecodedEvent.SleepTimeline
        assertEquals(60, event.stages.size)
    }

    /** `af fa` record with the vendor header's `startTime` (+4) and `endTime` (+8) filled in. */
    private fun sleepRecord(
        startSeconds: Int,
        endSeconds: Int,
        segments: List<Pair<Int, Int>>,
    ): ByteArray {
        val recordLength = 20 + segments.size * 8
        val out = mutableListOf<Byte>()
        fun u16(value: Int) {
            out.add((value and 0xFF).toByte())
            out.add(((value shr 8) and 0xFF).toByte())
        }
        fun u32(value: Int) {
            u16(value and 0xFFFF)
            u16((value shr 16) and 0xFFFF)
        }
        out.add(0xaf.toByte())
        out.add(0xfa.toByte())
        u16(recordLength)
        u32(startSeconds)
        u32(endSeconds)
        repeat(8) { out.add(0) }
        var at = startSeconds
        for ((tag, seconds) in segments) {
            out.add(tag.toByte())
            u32(at)
            out.add((seconds and 0xFF).toByte())
            out.add(((seconds shr 8) and 0xFF).toByte())
            out.add(((seconds shr 16) and 0xFF).toByte())
            at += seconds
        }
        return out.toByteArray()
    }

    private fun sleepSession(segments: List<Pair<Int, Int>>, baseStart: Int = 0x31def01c): ByteArray {
        val recordLength = 20 + segments.size * 8
        val out = mutableListOf<Byte>()
        out.add(0xaf.toByte())
        out.add(0xfa.toByte())
        out.add((recordLength and 0xFF).toByte())
        out.add((recordLength shr 8).toByte())
        repeat(16) { out.add(0) }
        for ((index, segment) in segments.withIndex()) {
            val start = baseStart + index * 3600
            out.add(segment.first.toByte())
            out.add((start and 0xFF).toByte())
            out.add(((start shr 8) and 0xFF).toByte())
            out.add(((start shr 16) and 0xFF).toByte())
            out.add(((start shr 24) and 0xFF).toByte())
            out.add((segment.second and 0xFF).toByte())
            out.add(((segment.second shr 8) and 0xFF).toByte())
            out.add(((segment.second shr 16) and 0xFF).toByte())
        }
        return out.toByteArray()
    }

    // ── Issue #111: a one-second seam is not a waking ─────────────────────

    /**
     * The reporter's Oct 8–9 night: LIGHT from 04:52:06 for 748 s ends at 05:04:34 and REM starts at
     * 05:04:35. Against the record's start that is minute 315.48 (rounds to 315) and 315.5 (rounds to
     * 316), so minute 315 used to keep the AWAKE filler.
     */
    @Test
    fun `a one-second seam between segments leaves no awake minute`() {
        val start = 0x31def01c
        val lightStart = start + 303 * 60 + 1
        val remStart = lightStart + 748 + 1                 // LIGHT ends at 315.48 min, REM opens at 315.5
        val end = remStart + 30 * 60
        val record = sleepRecordAt(
            start, end,
            listOf(Triple(0xf1, start, 303 * 60 + 1), Triple(0xf2, lightStart, 748), Triple(0xf3, remStart, 30 * 60)),
        )
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline
        assertEquals(0, event.stages.count { it == SleepStage.AWAKE })
    }

    /** The comment on #111: the last stage ends at 06:58:33 and the record at 06:58:34. */
    @Test
    fun `a one-second seam before the record's end leaves no awake minute`() {
        val start = 0x31def01c + 20
        val end = start + 120 * 60 + 31
        val record = sleepRecordAt(start, end, listOf(Triple(0xf2, start, 120 * 60 + 30)))
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline
        assertEquals(0, event.stages.count { it == SleepStage.AWAKE })
    }

    /** A hole the ring really left — a minute or more — still reads as wake. */
    @Test
    fun `a gap of a minute or more between segments stays awake`() {
        val start = 0x31def01c
        val record = sleepRecordAt(
            start, start + 63 * 60,
            listOf(Triple(0xf2, start, 30 * 60), Triple(0xf1, start + 33 * 60, 30 * 60)),
        )
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline
        assertEquals(63, event.stages.size)
        assertEquals(3, event.stages.count { it == SleepStage.AWAKE })
    }

    /** A segment nested inside another must not hide the seam to the one that follows. */
    @Test
    fun `a nested segment does not reopen the seam after its container`() {
        val start = 0x31def01c
        val record = sleepRecordAt(
            start, start + 20 * 60,
            listOf(
                Triple(0xf2, start, 11 * 60 + 29),                  // ends at 11.48 min
                Triple(0xf1, start + 100, 100),                     // nested inside the first
                Triple(0xf3, start + 11 * 60 + 30, 8 * 60 + 30),    // starts at 11.5 min
            ),
        )
        val event = YCBTHealthRecords.sleep(record).first() as RingDecodedEvent.SleepTimeline
        assertEquals(0, event.stages.count { it == SleepStage.AWAKE })
    }

    /** Like [sleepRecord], but each segment carries its own start: `(tag, startSeconds, seconds)`. */
    private fun sleepRecordAt(
        startSeconds: Int,
        endSeconds: Int,
        segments: List<Triple<Int, Int, Int>>,
    ): ByteArray {
        val out = mutableListOf<Byte>()
        fun u16(value: Int) {
            out.add((value and 0xFF).toByte())
            out.add(((value shr 8) and 0xFF).toByte())
        }
        fun u32(value: Int) {
            u16(value and 0xFFFF)
            u16((value shr 16) and 0xFFFF)
        }
        out.add(0xaf.toByte())
        out.add(0xfa.toByte())
        u16(20 + segments.size * 8)
        u32(startSeconds)
        u32(endSeconds)
        repeat(8) { out.add(0) }
        for ((tag, at, seconds) in segments) {
            out.add(tag.toByte())
            u32(at)
            out.add((seconds and 0xFF).toByte())
            out.add(((seconds shr 8) and 0xFF).toByte())
            out.add(((seconds shr 16) and 0xFF).toByte())
        }
        return out.toByteArray()
    }

    @Test
    fun `sport decodes start and end timestamps from 14-byte record`() {
        fun u32le(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 24) and 0xFF).toByte(),
        )
        fun u16le(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())

        val startSec = 836_694_000
        val endSec = startSec + 1800
        val valid = u32le(startSec) + u32le(endSec) + u16le(31) + u16le(24) + u16le(2)
        val degenerate = u32le(startSec) + u32le(startSec) + u16le(12) + u16le(9) + u16le(1)

        val events = YCBTHealthRecords.sport(valid + degenerate).filterIsInstance<RingDecodedEvent.ActivityBucket>()
        assertEquals(2, events.size)
        assertEquals(YCBTBytes.date(startSec), events[0]._timestamp)
        assertEquals(YCBTBytes.date(endSec), events[0].endTimestamp)
        assertEquals(31, events[0].steps)
        assertNull(events[1].endTimestamp)
    }
}
