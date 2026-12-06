package com.pulseloop.data

import androidx.room.withTransaction
import com.pulseloop.data.entity.SleepSessionEntity
import com.pulseloop.data.entity.SleepStageBlockEntity
import com.pulseloop.ring.SleepStage
import com.pulseloop.service.SleepGapBridge

/**
 * Deleting one ring sleep record (issue #78) — the sleep sibling of [ActivityBucketDeletion].
 *
 * A night can arrive as several ring records minutes apart, merged into one stored session because
 * the merge is the night (#63). Mostly that merge is right — but the ring opens a record on a still
 * wrist, so an evening on the sofa can land as a full phantom "session" before the wearer is even
 * in bed, and the night's total runs an hour high. The wearer knows which run is wrong; the sensor
 * cannot. This is the escape hatch.
 *
 * Three rules, mirroring the activity deletion's, and all of them live here rather than in any
 * caller:
 *
 *  * **Tombstone the blocks, not the session row.** Sleep's write path never upserts a session by
 *    id — `EventPersistenceSubscriber` re-derives the whole waking day from the raw stage blocks
 *    the ring re-sends, so deleting the row alone would let the next sync of that night rebuild it
 *    exactly. A block is minute-grid RLE over the record's stages, so the same record re-sent
 *    reproduces its blocks with the same `startAt` values; `MeasurementDeletionDao.sleepBlockId`
 *    keys on the waking day plus block start — the same stable-identity role the activity
 *    tombstone's `startEpoch` plays. The re-derive path must consult those tombstones before
 *    writing (it does — see `upsertSleepSessionAtomic`).
 *  * **Re-derive, never hand-patch.** The surviving session's bounds, asleep minutes and score are
 *    recomputed from the blocks that remain — the same numbers `reconcileWakingDay` produces — so
 *    what the UI shows after a delete is what the next sync would agree with. If nothing remains,
 *    the session row goes entirely and the day reads as unslept rather than reverting to the ring's
 *    figure on the next pass.
 *  * **The merge reseals itself.** The survivors are still distinct records with their own gap, so
 *    `sleepRecordRuns` re-splits the remaining blocks and the RECORDS card shows the shorter list
 *    with no stored "these were one record" state to maintain.
 */
object SleepRecordDeletion {

    /**
     * Delete the ring record whose blocks carry [recordStartAt] from session [sessionId], remember
     * the blocks, and restate the session from what remains.
     *
     * Returns true when a record was actually removed.
     */
    suspend fun delete(
        db: PulseLoopDatabase,
        sessionId: String,
        recordStartAt: Long,
        bridge: SleepGapBridge = SleepGapBridge.NONE,
    ): Boolean = db.withTransaction {
        val session = db.sleepSessionDao().byId(sessionId) ?: return@withTransaction false
        val blocks = db.sleepStageBlockDao().forSession(sessionId)
        // The run the user pointed at is the stretch of blocks stamped with that record's declared
        // start (issue #68). `0` means a pre-#68 row with no stamp: fall back to "everything from
        // the run boundary until the next stamped start", the same fallback `sleepRecordRuns` uses
        // to split those nights for display.
        val targets = if (recordStartAt == 0L) {
            emptyList()
        } else {
            blocks.filter { it.recordStartAt > 0L && it.recordStartAt == recordStartAt }.ifEmpty {
                blocks.filter { it.recordStartAt == 0L && it.startAt >= recordStartAt }
                    .takeWhile { it.startAt < nextStampedStart(blocks, recordStartAt) }
            }
        }
        if (targets.isEmpty()) return@withTransaction false

        val targetRecordStart = targets.first().recordStartAt.let { if (it > 0L) it else targets.first().startAt }

        // The waking day the tombstone keys under is this session's own date: every record the day
        // reconciles is assigned that same `date`, so a re-send of the record lands on the same key.
        val day = session.date
        db.measurementDeletionDao().deleteSleepEdit(day, targetRecordStart)
        if (targetRecordStart > 0L) {
            db.measurementDeletionDao().recordSleepRecordDeleted(day, targetRecordStart)
        }
        db.measurementDeletionDao().recordSleepBlocks(day, targets.map { it.startAt })
        targets.forEach { db.sleepStageBlockDao().deleteByStart(sessionId, it.startAt) }

        restateSession(db, session, blocks - targets.toSet(), bridge)
        true
    }

    /**
     * Move the bounds of the ring record whose blocks carry [recordStartAt] to
     * [newStartAt]..[newEndAt] (issue #82) — shorter, longer, or one side each (issue #106).
     *
     * Stages outside the new range are removed and drop from session totals. Time inside it that
     * the ring didn't measure becomes [SleepStage.ADDED] minutes: asleep, unstaged, unscored. The
     * blocks come from [com.pulseloop.service.editedRecordBlocks], the function the import uses to
     * re-apply the stored edit, so the next sync of the night writes back exactly these blocks.
     *
     * The bounds are held to [com.pulseloop.service.recordEditLimits] (the dialog's limits: the
     * neighbouring record, two hours outward, the night's turnover) and clear of records in the
     * day's other sessions, which the dialog doesn't see. Returns false when nothing changed or the
     * new range keeps none of the ring's own minutes.
     */
    suspend fun edit(
        db: PulseLoopDatabase,
        sessionId: String,
        recordStartAt: Long,
        newStartAt: Long,
        newEndAt: Long,
        bridge: SleepGapBridge = SleepGapBridge.NONE,
        bedtimeWindows: List<com.pulseloop.settings.ZenWindow>? = null,
    ): Boolean = db.withTransaction {
        if (newStartAt >= newEndAt) return@withTransaction false
        val session = db.sleepSessionDao().byId(sessionId) ?: return@withTransaction false
        val blocks = db.sleepStageBlockDao().forSession(sessionId)

        val targets = if (recordStartAt == 0L) {
            emptyList()
        } else {
            blocks.filter { it.recordStartAt > 0L && it.recordStartAt == recordStartAt }.ifEmpty {
                blocks.filter { it.recordStartAt == 0L && it.startAt >= recordStartAt }
                    .takeWhile { it.startAt < nextStampedStart(blocks, recordStartAt) }
            }
        }
        if (targets.isEmpty()) return@withTransaction false

        val targetRecordStart = targets.first().recordStartAt.let { if (it > 0L) it else targets.first().startAt }
        val day = session.date

        val (start, end) = clampEdit(db, session, blocks, targets, newStartAt, newEndAt, bedtimeWindows)
        val edited = com.pulseloop.service.editedRecordBlocks(targets, targetRecordStart, start, end)
            ?: return@withTransaction false

        db.measurementDeletionDao().recordSleepEdit(day, targetRecordStart, start, end)

        val nonTargets = blocks - targets.toSet()
        restateSession(db, session, nonTargets + edited, bridge)
        true
    }

    /**
     * [newStartAt]..[newEndAt] held to the limits the dialog applies, and clear of every block in
     * the day's other sessions (issue #106). The dialog already clamps; this is the authority, so a
     * stale dialog or another caller can't extend a record over a neighbour.
     */
    private suspend fun clampEdit(
        db: PulseLoopDatabase,
        session: SleepSessionEntity,
        blocks: List<SleepStageBlockEntity>,
        targets: List<SleepStageBlockEntity>,
        newStartAt: Long,
        newEndAt: Long,
        bedtimeWindows: List<com.pulseloop.settings.ZenWindow>? = null,
    ): Pair<Long, Long> {
        val runs = com.pulseloop.service.sleepRecordRuns(blocks)
        val first = targets.minOf { it.startAt }
        val index = runs.indexOfFirst { run -> run.blocks.any { it.startAt == first } }
        val run = runs.getOrNull(index) ?: com.pulseloop.service.sleepRecordRuns(targets).first()
        val nextRun = runs.getOrNull(index + 1).takeIf { index >= 0 }
        val bedtimeEndAt = if (nextRun == null && !DemoDataPolicy.isDemo(session.sourceRaw)) {
            com.pulseloop.service.bedtimeEndForRecord(run.measuredEndAt, session.startAt, bedtimeWindows)
        } else null
        val limits = com.pulseloop.service.recordEditLimits(
            run = run,
            previous = runs.getOrNull(index - 1).takeIf { index > 0 },
            next = nextRun,
            wakingDay = session.date,
            bedtimeEndAt = bedtimeEndAt,
        )
        val start = newStartAt.coerceAtLeast(limits.earliestStart)
        val end = newEndAt.coerceAtMost(limits.latestEnd)
        val otherSessions = db.sleepSessionDao().ringAllByDay(session.date).filter { it.id != session.id }
        val others = if (otherSessions.isEmpty()) emptyList()
            else db.sleepStageBlockDao().forSessions(otherSessions.map { it.id })
        val (nightStart, nightEnd) = com.pulseloop.service.nightWindow(session.date)
        return com.pulseloop.service.clampEditToNeighbours(
            start, end, limits.measuredStart, limits.measuredEnd, others, nightStart, nightEnd,
        )
    }

    /** The next stamped record boundary after [after], or end-of-night — bounds the legacy fallback. */
    private fun nextStampedStart(blocks: List<SleepStageBlockEntity>, after: Long): Long =
        blocks.map { it.recordStartAt }.filter { it > after }.minOrNull() ?: Long.MAX_VALUE

    /**
     * Rewrite [session] from the blocks it still has — bounds, asleep minutes and score, the same
     * formulas `reconcileWakingDay` applies (blocks re-keyed to the new bounds the same way). Empty
     * means gone: the row is deleted and the day reads as unslept.
     *
     * The survivors are re-segmented by [com.pulseloop.service.SleepSegmentation] first, exactly as
     * the next sync would do it. Deleting a *middle* record can leave an hour-plus hole — which the
     * write path reads as two sessions, not one night with a long waking. Restating it as a single
     * row would both disagree with the next sync and let `awakeMinutes` count the hole as a
     * between-record waking (issue #81), turning a deleted 00:25–03:19 into three hours awake.
     *
     * [bridge] must be the one the sync uses ([SleepGapBridge.fromSettings]): a hole inside the
     * wearer's Bedtime window stays one night there (issue #105), so it has to here too, or the
     * next sync would merge back what this split.
     */
    internal suspend fun restateSession(
        db: PulseLoopDatabase,
        session: SleepSessionEntity,
        remaining: List<SleepStageBlockEntity>,
        bridge: SleepGapBridge = SleepGapBridge.NONE,
    ) {
        // A gap the night already held stays held, whatever the bridge says today: the Bedtime
        // window that bridged it may have aged out of the 30-day log, or the settings changed, and
        // no re-sync can re-merge a night the ring no longer has (issue #116 review).
        val before = db.sleepStageBlockDao().forSession(session.id)
        val plan = planRestate(session, remaining, bridge.keepingGapsOf(before))
        if (plan.isEmpty()) {
            db.sleepSessionDao().deleteById(session.id)
            return
        }
        db.sleepStageBlockDao().deleteBySession(session.id)
        val now = System.currentTimeMillis()
        for (row in plan) {
            val totalMin = com.pulseloop.service.asleepMinutes(row.blocks)
            val deepMin = row.blocks.filter { it.stageRaw == SleepStage.DEEP.name }
                .sumOf { it.durationMinutes }
            // Scored on the ring's own minutes, as `reconcileWakingDay` does (issue #106).
            val measuredMin = com.pulseloop.service.measuredAsleepMinutes(row.blocks)
            // Parent session BEFORE its blocks (FK sleep_stage_blocks -> sleep_sessions.id).
            db.sleepSessionDao().upsert(
                session.copy(
                    id = row.id,
                    startAt = row.startAt,
                    endAt = row.endAt,
                    totalMinutes = totalMin,
                    score = com.pulseloop.service.sleepStageScore(deepMin, measuredMin),
                    updatedAt = now,
                ),
            )
            // Re-key the surviving blocks to the restated bounds: `startMinute` is relative to the
            // session start, so it moves with the new first block.
            row.blocks.forEach {
                db.sleepStageBlockDao().insert(
                    it.copy(
                        id = java.util.UUID.randomUUID().toString(),
                        sessionId = row.id,
                        startMinute = ((it.startAt - row.startAt) / 60_000L).toInt().coerceAtLeast(0),
                    ),
                )
            }
        }
    }

    /** One session row the restate writes: its id, bounds and blocks (sorted). */
    internal data class RestatedRow(
        val id: String,
        val startAt: Long,
        val endAt: Long,
        val blocks: List<SleepStageBlockEntity>,
    )

    /**
     * Split [remaining] the way `reconcileWakingDay` would and assign row ids: the segment that
     * overlaps [session]'s old bounds most keeps its id (so the Day view stays on the same row);
     * any other segment gets the id the write path mints for a new segment, `sleep-<day>-<start>`,
     * so the next sync matches it rather than inserting a twin. Empty in → empty out.
     */
    internal fun planRestate(
        session: SleepSessionEntity,
        remaining: List<SleepStageBlockEntity>,
        bridge: SleepGapBridge = SleepGapBridge.NONE,
    ): List<RestatedRow> {
        val segments = com.pulseloop.service.SleepSegmentation.segment(remaining, bridge).map { g ->
            val sorted = g.sortedBy { it.startAt }
            RestatedRow(
                id = "",
                startAt = sorted.first().startAt,
                endAt = sorted.maxOf { it.startAt + it.durationMinutes * 60_000L },
                blocks = sorted,
            )
        }
        if (segments.isEmpty()) return emptyList()
        fun overlap(r: RestatedRow) =
            maxOf(0L, minOf(r.endAt, session.endAt) - maxOf(r.startAt, session.startAt))
        val keeper = segments.maxBy { overlap(it) }
        return segments.map {
            it.copy(id = if (it === keeper) session.id else "sleep-${session.date}-${it.startAt}")
        }
    }
}
