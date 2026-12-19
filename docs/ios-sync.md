# iOS → Android Sync Ledger

Tracks which upstream iOS changes (github.com/saksham2001/PulseLoopiOS) have been evaluated
and/or ported to this Android app. The goal is feature and visual parity, minus the
intentional platform differences listed at the bottom.

## How to use this file

1. Find new upstream changes since the last triage:
   `git -C <ios-repo> log --first-parent --oneline <last-triaged-commit>..main`
   (PR merges — not individual commits — are the unit of triage.)
2. For each PR: read the diff (`git diff <merge-sha>^1 <merge-sha>`), decide a verdict,
   and add a row. Judge **behavior**, not code — a Swift fix ports as a Kotlin rule.
3. When a PORT/ADAPT item ships, fill in its **Android commit** column **and** remove it from
   [Outstanding — the single list](#outstanding--the-single-list).
4. Update **Last triaged iOS commit** below.

**Just want to know what to work on?** Read [Outstanding — the single list](#outstanding--the-single-list)
and stop there. The port queue is the per-PR audit trail; the session notes are history. Neither is
the work list, and assembling one from all three is how items get missed.

**Verdicts:** `PORT` (Android needs it) · `ADAPT` (concept ports, implementation differs) ·
`PARTIAL` (some of it applies) · `ALREADY-HAVE` (Android already does this) ·
`SKIP` (iOS-only / docs / CI) · `BLOCKED` (depends on something Android lacks)

## Sync state

| | |
|---|---|
| **Canonical iOS repo** | `github.com/saksham2001/PulseLoopiOS` (always `main`) |
| **Fork baseline (iOS)** | `600c7a8` — Merge PR #6, 2026-06-20 |
| **Last triaged iOS commit** | `66677d1` — Merge PR #146 (coach model catalog refresh, Dec 2026) |
| **Last triage date** | 2026-12-06 — triaged `37e4493` + PRs #139 (`dfd5751`), #122 (`8d8d8b6`), #142 (`c0856c1`), #145 (`ebb3f81`), #146 (`66677d1`) |
| **Last port date** | 2026-12-06 — PR #146 full (coach model catalog, pricing, MiniMax `reasoning_effort`/`reasoning_content` & OpenRouter `reasoning_details` replay); PR #142 (`2923565` YCBT silent SpO2/temp once-per-connection + `0441a3a` `RingHistoryCommit` durable-commit barrier & YCBT post-sync erase); PR #79 `ActivityTrendsScreen` (Week/Month/Year histograms); PR #138 RWfit `0263` function-menu & `051A` today's steps decoding. (`9d4962e` Colmi header page count & `024a6b8` Jring day-by-day sync already present; `1cd4782` CRP watchdog iOS-specific; PR #122 Health Connect 4-metric export `ALREADY-HAVE`.) 2026-10-14 — PR #140 coach model catalog + per-model reasoning levels, plus live per-provider model lists (`52c25e9`). 2026-08-23 — PR #96 nutrition **complete**: barcode scanner + AI meal analysis (`e80c76c`) on top of the OFF client (`a13238d`) and five coach tools (`05d8833`); plus the self-hosted-provider schema fix they exposed (`d3d1371`). 2026-08-22 — #130 RWfit JieLi history (`c9be848`), Workout pause intervals (`71f251e`), PR #94 `CoachNotificationDataTrigger` (`9d43227`), PR #93 hardening (`c95b6e8`) |
| **Range covered** | **2026-12-06:** 6 first-parent items since `8833ee0`: `37e4493` (README/CI, `SKIP`), #139 (Colmi Ring 2 Pro, `ALREADY-HAVE`), #122 (HealthKit 4-metric export completion, `ALREADY-HAVE` in Health Connect), #145 (contributors, `SKIP`), #142 (`2923565` & `0441a3a` YCBT durable-commit erase ported; `9d4962e`/`024a6b8` `ALREADY-HAVE`; `1cd4782` `SKIP`), #146 (full port). Plus outstanding #79 (`ActivityTrendsScreen` ported) and #138 (`0263` function menu & `051A` today's steps ported). **2026-10-14:** 1 first-parent item since `124877f`: PR #140 → ported. **2026-10-07:** 5 first-parent items since `439ca81`: PRs #133, #138, #101 + 2 direct commits (`89024c8` version, `21ff323` docs) → 3 PRs leave Android work, none ported yet (see the Outstanding list). **Previously:** 12 first-parent items since `0d1b965` (2026-07-18): PRs #73, #94–#100, #130, #131, #93 + 1 direct commit (`160c775`) → **all 12 ported** (#130 was backed out as fabricated, then rebuilt from the vendor decompile — see its row below). Verified against a live `git fetch` on 2026-08-23: `origin/main` is `439ca81` and local `main` is 0 commits behind, so upstream is fully triaged and ported |

---

## Outstanding — the single list

Everything upstream that is **not yet on Android `main`**, in one place. This replaces reading the
port queue, the resume block and the session notes to assemble the picture yourself. The port queue
below is the per-PR audit trail; **this table is the work list.**

Ordered by readiness, not size. **As of 2026-10-14, row 1 can be started now** (#138, from the
2026-10-07 triage; #133's follow-up and #101 shipped in `cedb1df`). Rows 2–4 are unchanged from
2026-08-23: two need ring hardware to verify code that is already written, one needs an Android
screen that does not exist yet.

| # | Item | What is actually left | Size | Ready? |
|---|------|----------------------|------|--------|
| 1 | **#138 RWfit reliability (modern `0xAB` protocol)** | The JieLi path's whole session model: ordered init, capabilities from the `0263` function menu, legacy probe-then-fallback framing choice, legacy bind, buffered multi-frame deframer, write-confirmed + reply-matched command gate, paged history with `05 xx 30` deletes and a sleep journal, today's steps `051A`, `0609`-as-status + `02` live keys, one-at-a-time manual readings, sync outcome states. Per-item verdicts and the **vendor conflicts** (temperature, `0609` ACK, `0302` payload) are in the 2026-10-07 triage note — iOS followed the RWFitSDK GitHub SDK here, not the vendor app, so take bytes from `decompiled-rwfit-official/` wherever they differ. Start with the init + function menu (items 1–2) and paged history (item 7). | L | ✅ ready to start; ⛔ needs hardware to validate |
| 2 | **#82 YCBT (TK5 + SmartHealth-Colmi)** | Protocol layer is on `main` (`7a941a5`, `849131d`). **No code known to be missing** — what is missing is a live connect against real hardware. If one fails, re-read `BleHelper.java`'s connect sequence: the vendor's MTU/bonding/pacing timing was deliberately *not* copied (see the 2026-07-19 note). | — | ⛔ needs hardware |
| 3 | **#90 LuckRing / TK18** | Protocol layer is on `main` (`57e1e23`). Same position as #82: no known code gap, and the only hardware report so far is one user's TK18 in Android issue #112. **Deliberate divergence (#112):** Android no longer declares `HRV`/`MANUAL_HRV` for this family, skips history type 42 and drops live type 45 in `LuckRingDriver`. The byte doesn't behave like HRV in ms (107–168), and the vendor app never shows it (`AppUtils.getRomHrv()` displays a random age-band value instead); see `LuckRingCoordinator.capabilities`. iOS still declares `.hrv, .manualHrv` (`LuckRingCoordinator.swift:55`), so it is an upstream candidate. | — | ⛔ needs hardware |
| 4 | **#79 Activity Year trends** | Divide the in-progress current month by elapsed days, not a full 30/31. The `S` is the *iOS* fix; Android has no Activity-trends screen at all, so the real scope is building the screen first. This is the one remaining **feature** gap — it is not blocked on hardware. | S (iOS) / L (Android) | ⛔ blocked — Android has no Activity-trends screen to fix |

### Not on this list, and why

- **#80 Health Connect** — done. Phases 0–6 (all of them) are complete and **merged to `main`** at
  `11abb92`. The `feat/health-connect-foundation` branch the port-queue row names still exists on
  `origin`, but it is fully contained in `main` — read `main`, not the branch.
- **PR #45 review remediation** — done. The 2026-08-09 review's parity bugs in #95/#98/#99/#100 and
  the #94 regression were all fixed in `8df67b1` + `8f81c40`. Only rows 2–4 above survive from it.
- **#130 RWfit rebuild** — done, including the JieLi `0xAB` history bodies (`c9be848`,
  2026-08-22). The rebuild is on `main` (the ledger's `feat/rwfit-vendor-rebuild` is stale).
  **Never hardware-validated** — see the rebuild section's own caveat before shipping it.
- **#96 nutrition subset** — done, all four parts. The OFF client + cache (`a13238d`) and five
  coach tools (`05d8833`) landed 2026-08-22; the barcode scanner + AI meal analysis landed
  2026-08-23 (`e80c76c`). Device-verified end to end — see the session note below.
- Everything else in the port queue is `☑` or `⊘`.

### Branch note

Two different kinds of stale branch reference appear below, and both resolve the same way — the
work is on `main`:

- **Merged and deleted** — `feat/rwfit-vendor-rebuild` (`8d16513`), `iOS_sync_2026-07-16`
  (`0b971ac`), `ios_sync_2026-08-08` (`4434841`). All three are ancestors of `main`; neither the
  local nor the `origin` ref still exists.
- **Merged but still present** — `feat/health-connect-foundation` (`11abb92`),
  `feat/rwfit-ring-family` (`b073dad`). The refs exist on `origin` and are fully contained in
  `main`, so checking one out gains nothing.

**Check `main` before believing a branch reference in a session note below** (verified 2026-08-22).

---

## Port queue (needs Android work)

Ordered roughly by value-for-effort. Status: ☐ open · ☑ done.

| # | iOS PR | Merged | Title | Verdict | Effort | Android commit |
|---|--------|--------|-------|---------|--------|----------------|
| ☑ | [#17](https://github.com/saksham2001/PulseLoopiOS/pull/17) `26a6075` | 06-24 | Colmi HR enable + activity sample idempotency | **PORT** | M | `1a4f007` |
| ☑ | [#15](https://github.com/saksham2001/PulseLoopiOS/pull/15) `eb5a288` | 07-02 | Sleep sessions splitting at midnight | **ADAPT** | M | `1a4f007` |
| ☑ | [#11](https://github.com/saksham2001/PulseLoopiOS/pull/11) `a582f7a` | 07-01 | Dance activity type | **PORT** | S | `4aad39a` |
| ☑ | [#43](https://github.com/saksham2001/PulseLoopiOS/pull/43) `a280388` | 07-04 | Units consistency (temp/glucose/distance/pace) | **PORT** | M | `4075752` (pace/distance) + `d760c24` (§3 glucose dashboard, via #35) + `09e9122` (§2 temp + §3 glucose detail chart) |
| ☑ | [#41](https://github.com/saksham2001/PulseLoopiOS/pull/41) `102aa35` | 07-04 | Status pill: "Disconnected" not endless "Searching…" | **PARTIAL** | S | already-have (`AppChrome.ConnectionStatusPill`) |
| ☑ | [#35](https://github.com/saksham2001/PulseLoopiOS/pull/35) `f0a4aee` | 07-01 | Vitals dashboard redesign (zones, cards, rings, detail screens) | **PORT** | XL | `19aac67`+`c978b32`+`f756010` |
| ☑ | [#19](https://github.com/saksham2001/PulseLoopiOS/pull/19) `445be25` | 06-25 | Settings redesign + measurement frequency control | **ADAPT** | L | `f4bcd47` |
| ☑ | [#9](https://github.com/saksham2001/PulseLoopiOS/pull/9) `cd62903` | 06-26 | Coach: multi-provider (Gemini) | **PORT** | L | `049058d`+`4d81a07` |
| ☑ | [#22](https://github.com/saksham2001/PulseLoopiOS/pull/22) `909c5cd` | 06-26 | Coach: OpenRouter provider (fold in #40 slug fix) | **PORT** | L | `049058d`+`4d81a07` |
| ☑ | [#31](https://github.com/saksham2001/PulseLoopiOS/pull/31) `cbb2487` | 06-29 | Coach: image attachments (multimodal) | **PORT** | M | `049058d`+`4d81a07` |
| ☑ | [#24](https://github.com/saksham2001/PulseLoopiOS/pull/24) `be6274f` | 06-28 | Coach scheduler thread-safety crash | **ADAPT** | S | no-op (no analogous bug — `CoachNotificationWorker` is a CoroutineWorker, no MainActor assert) |
| ☑ | — | 07-06 | **Design-parity sweep**: iOS dashboard design across all tabs (see notes) | **PORT** | XL | `4aad39a` |
| ☑ | [#48](https://github.com/saksham2001/PulseLoopiOS/pull/48) `aff8574` | 07-05 | Pairing redesign: brand tabs, ring product images, onboarding flow, shared profile/goal editors | **PORT** | L | `a38ddf5` |
| ☑ | [#49](https://github.com/saksham2001/PulseLoopiOS/pull/49) `779740b` | 07-06 | Settings rehaul: device hero card, grouped sections, exact-model matching | **PORT** | L | `de60096` |
| ☑ | [#44](https://github.com/saksham2001/PulseLoopiOS/pull/44) `80195a6` | 07-06 | Home-screen widgets (3 widgets + snapshot pipeline) | **ADAPT** | XL | `c8efccd` |
| ☑ | [#71](https://github.com/saksham2001/PulseLoopiOS/pull/71) `4fd008a` | 07-10 | Colmi R08 ring support (catalog entry) | **PORT** | S | `be74a19` |
| ☑ | [#77](https://github.com/saksham2001/PulseLoopiOS/pull/77) `4241d54` | 07-10 | jring protocol-parity fixes (RingBLEClient + JringSyncEngine + JringClock) | **ADAPT** (partial — see 2026-07-18 note) | L | `160430a` |
| — | [#57](https://github.com/saksham2001/PulseLoopiOS/pull/57) `8182d8d` | 07-08 | ~~Activity-recording redesign + post-workout vitals backfill + realtime-HR keepalive rework~~ **RE-TRIAGED** into #57a–g below (was mis-billed a single "L"; PR is 3676 ins/42 files across finish-time aggregates, route distance, edit/log-past UI, vitals backfill, and an HR-stream bug) | — | — | see sub-rows |
| ☑ | #57a | 07-18 | **Finish-time aggregates + daily rollup credit** (calories via Keytel HR model / MET fallback, avg/max/min HR, avg/latest SpO2, `ActivityDaily.activeMinutes`/`distanceMeters` credited once at finish, reversed on delete) | **PORT** | M | `<pending commit>` — `WorkoutMetricsEngine.kt` (pure, 5 oracle tests ported from `WorkoutMetricsEngineTests.swift`) + `ActivityRollup.kt` (credit/reverse, shared by `LiveWorkoutManager.finish()` and both delete sites — UI trash icon + coach `delete_activity_session`) + `LiveWorkoutManager.recomputeSummary()` querying the shared `measurements` table by `[startedAt, endedAt]` window (Android has no per-session `ActivitySample` link table like iOS, so no `backfillSamples`/`linkSample` port was needed for this slice). Runtime-verified on `emulator-5554`: a real gym workout start→finish showed **Calories: 4** (previously permanent "—") with Active Min correctly floored to 0 for a 48s session, and delete correctly ran the reversal path with no crash. |
| ☑ | #57f | 07-18 | **Fix workout HR realtime-stream self-kill bug** (newly discovered, not in the original ledger estimate — the ~60s HR spot-poll loop's cleanup unconditionally disabled *any* active HR sensor mode, including the workout's own realtime stream, killing it almost immediately every workout) + Colmi realtime-HR decode dual-layout fix | **PORT** | S | `<pending commit>` — `WorkoutSensorPollingService` now skips its HR spot-poll entirely while `coordinator.workoutHRActive`, since a continuous stream already feeds `latestHRValue`; `ColmiDecoder`'s `0x1e` branch now accepts both the documented errCode+bpm layout and the original legacy bpm-only layout (mirrors iOS's defensive fix, since the real hardware layout was never confirmed) — 4 new test cases ported from `ColmiDecoderTests.swift`. **Bundled, unrelated crash fix found while runtime-verifying**: Android declared `FOREGROUND_SERVICE_HEALTH` but never `ACTIVITY_RECOGNITION`/`BODY_SENSORS`/`HIGH_SAMPLING_RATE_SENSORS`, so *every* workout start crashed outright on API 34+ (confirmed on the `emulator-5554` API-35 image) — added the manifest permission + a runtime `ACTIVITY_RECOGNITION` request gate in `ActivityScreen.kt` before `LiveWorkoutManager.start()`, mirroring the existing BLE-permission request pattern in `OnboardingScreen.kt`. |
| ☑ | #57b | 07-18 | **RouteDistanceEngine consolidation** (gap + GPS-jump-speed filtered distance/splits, replacing two independent unfiltered haversine implementations) | **ADAPT** | M | `933edc5` — `RouteDistanceEngine`+`ActivityTrackingProfile` (pure, 12 oracle tests ported from `RouteDistanceEngineTests.swift`) shared by the live tile, finish summary, and splits table. **Real bug found and fixed along the way**: nothing ever inserted into `activity_gps_points` — the Room entity/DAO existed but `GpsRouteRecorder` only tracked an in-memory unfiltered `Pair<lat,lon>` list, so `WorkoutMapView` and the splits table were always empty for every workout. Ported `GpsRouteRecorder.swift`'s per-fix accuracy/speed/stationary/course-delta accept-reject gate, persists every fix (accepted or rejected), and drives the live distance off `RouteDistanceEngine.Accumulator`. `LiveWorkoutManager.recomputeSummary` now derives `distanceMeters` + the previously-dead `gpsPointCount`/`rejectedGpsPointCount`/`lastGpsPointAt` fields from the persisted route at finish. Runtime-verified on `emulator-5554`: a real recorded walk (13 simulated fixes via `adb emu geo fix`) showed the live tile and finish summary agreeing exactly (0.09 mi) — matching an independently hand-computed gap/speed-filtered distance — the map rendered a real route for the first time, and `gpsPointCount`/`distanceMeters`/`calories` all populated correctly in the DB. |
| ☑ | #57c | 07-19 | **Edit-workout: recompute-aware + UI** (re-slice samples to a new time window, recompute aggregates/rollup, small edit sheet) | **ADAPT** | M | `f526fce` — `ActivityAggregates.applyEdit`/`recompute` (shared with `LiveWorkoutManager.finish()`, killing the prior duplicated recompute) reverses the old day's rollup, updates type/start/end, and re-derives calories/HR/SpO2/GPS distance windowed to the new span. Coach `update_activity_session` (`PendingActionExecutor.applyUpdates`, both the same-day and queued-confirmation paths) now routes type/time changes through the same service instead of a stale field-copy; pure branching split out as `resolveUpdates` for unit tests. New Edit button + bottom sheet (type dropdown, two-step date/time pickers, iOS's validation messaging) on `WorkoutSummaryScreen`. Runtime-verified on `emulator-5554`: edited a real finished workout's type and moved its window to the previous day — calories/duration recomputed for the new type, GPS distance correctly dropped to 0 (route now outside the window), daily rollup moved cleanly (today debited, new day credited) with no drift. **Real bug found and fixed along the way**: `WorkoutSummaryScreen`'s GPS point query wasn't windowed to `[startedAt, endedAt]`, so the map/splits kept showing a workout's full route even after an edit shrank or moved its window — now windowed to match the aggregate recompute (iOS's `RecordSummaryComponents.swift` comment calls this out explicitly). |
| ☑ | #57d | 07-19 | **Log Past Activity screen** (net-new UI; backend logic already exists via the `create_activity_session_from_description` coach tool) | **PORT** | S | `4bbfa7f` — new `ManualActivityService.create` (shared by the screen and the coach tool: validate type/duration/future-end → `ActivityAggregates.recompute` → upsert → `ActivityRollup.credit`, mirroring `LiveWorkoutManager.finish()`) + `LogPastActivityScreen` (type grid, past-only `DateTimeButton` start picker reused from #57c's edit sheet, +/-5min duration stepper + 15/30/45/60/90 chips) + new entry card on `ActivityScreen` below Record/History. **Real bug found and fixed along the way**: the existing coach tool did a raw entity insert and never called `ActivityRollup.credit`, so coach-logged manual sessions silently never counted toward the daily rollup — now routes through the shared service (also ports iOS's future-clamp guard so an unspecified start time can't default past "now"). Runtime-verified on `emulator-5554`: logged a past 45-min run through the new screen — calories (514) and active minutes (45) computed from the MET/HR engine, the TODAY list and weekly-goal ring credited correctly, and the coach tool's fix was exercised implicitly since it now shares the identical code path.
| ☑ | #57e | 07-18 | **Post-workout vitals backfill/reconcile** (ring-log HR/SpO2 samples arriving after finish should still attach to the just-finished session) | **ADAPT** | M | `31d5835` — every completed sync (`SyncProgress("done")`) now calls `EventPersistenceSubscriber.reconcileRecentlyFinishedWorkouts()`, which re-runs `ActivityAggregates.recompute` (never touches the rollup, so idempotent) for sessions finished within `ActivityAggregates.backfillWindowMillis` (15 min, mirrors iOS `backfillLinkWindowSeconds`). Android has no per-sample `ActivitySample` link table like iOS, so `linkSample`/`backfillSamples`/the live-vs-history gap-fill dedup weren't ported — `recompute` already windows the shared `measurements` table by `[startedAt, endedAt]` regardless of source, so a late "history" row is picked up for free once reconcile re-triggers it (same architectural note as #57a). New DAO query `ActivitySessionDao.finishedSince(cutoff)` + pure `ActivityAggregates.isWithinBackfillWindow` (3 unit tests mirroring iOS `WorkoutReconcileTests.swift`'s window-eligibility oracles). Runtime-verified on `emulator-5554` via `sqlite3` injection (no ring hardware in this environment to fire a real `SyncProgress("done")`): `finishedSince` correctly matched a session ended 5 min ago and excluded one ended 20 min ago, and the windowed HR query picked up a late "history" sample alongside the original "live" one (130→120 avg) exactly as `recompute` would compute it — the live BLE trigger itself wasn't exercised, consistent with every other hardware-gated item in this ledger. |
| ☑ | #57g | 07-19 | **Finished-workout notification card + Colmi decode robustness polish** | **PORT** | S | `bcfde92` — decode-robustness half already shipped inside #57f (`851b276`). This pass: `WorkoutForegroundService` swaps the ongoing tracker notification for a dismissible "`<type>` complete" summary (duration/distance/calories/avg HR) on finish, `stopForeground(STOP_FOREGROUND_DETACH)` keeps it posted, and a `WorkoutCompleteDismissWorker` one-off (10 min delay) cancels it — mirrors iOS Live Activity's `.after(.now + 10*60)` dismissal vs. `.immediate` on cancel/discard (which still calls the old immediate `stopService` path, no summary). **Real bug found and fixed along the way**: `LiveWorkoutManager.refreshNotification()` sent live elapsed/distance/HR as intent extras every 5 ticks, but `onStartCommand` never read them — the ongoing notification had been frozen at its initial "0:00 / -- bpm" state for every workout ever recorded; now reads and applies them. **Runtime-verified on `emulator-5554`**: recorded a real indoor Gym workout (`dumpsys notification` confirmed the live extras fix — elapsed advanced to "0:25" mid-workout instead of staying at 0:00), tapped Finish, confirmed the notification flipped to "gym complete" / "1:18 · 7 cal" with `flags=0` (no longer `ONGOING_EVENT`/`FOREGROUND_SERVICE`), then force-ran the scheduled JobScheduler job for the dismiss worker (`cmd jobscheduler run -f`) and confirmed the notification was cancelled. **#57 is now fully cleared.** |
| ☑ | [#54](https://github.com/saksham2001/PulseLoopiOS/pull/54) `cda2e9c` | 07-07 | Coach: MiniMax provider | **PORT** | M | `22d1ecc` |
| ☑ | [#64](https://github.com/saksham2001/PulseLoopiOS/pull/64) `338226a` | 07-09 | Long-press to reorder & hide cards (Today/Vitals) | **PORT** | M | `8f51349` (stage 1) + `1075586` (stages 2–3). Android uses a discrete edit-mode (Customize button → hide badge + move up/down + Hidden tray) instead of free-form drag |
| — | [#65](https://github.com/saksham2001/PulseLoopiOS/pull/65) `4a60cfe` | 07-09 | ~~Coach transparency/context rehaul~~ **RE-TRIAGED** into #65a–f below (was mis-billed "M"; PR is 2058 ins/47 files, and unlike iOS — where conversation persistence already existed — Android's coach chat was 100% in-memory, so "port the persisted usage/trace fields" first required wiring real persistence at all) | — | — | see sub-rows |
| ☑ | #65a | 07-17 | **Wire real chat persistence** (bring the dormant `CoachConversation/Message/ToolCall` Room entities+DAOs to life — they existed, fully defined, since an earlier port session, but nothing wrote to them) | **PORT** | M | `daed897` — `CoachViewModel` now loads the most recent conversation's messages on init (or starts a fresh persisted thread), persists every user/assistant turn + tool-call trace via the existing DAOs, and "+" starts a new persisted conversation without deleting the old one's rows. No schema change — uses the tables exactly as they already existed. Runtime-verified on `emulator-5554` (API 35): send → force-stop → relaunch reloads the same thread; "+" → force-stop → relaunch loads the new (not old) thread; old conversation's rows confirmed intact via on-device `sqlite3`. Error bubbles were initially left unpersisted (no schema support yet) — #65b closes that gap |
| ☑ | #65b | 07-18 | **Token/cost usage tracking** (`CoachTokenUsage`/`CoachModelPricing`, `CoachOrchestrator.TurnResult.usage`, provider clients parse real usage, `MIGRATION_9_10` adds token/cost/model/provider columns to `coach_conversations`/`coach_messages`, `CoachUsageSheet`-equivalent screen) | **PORT** | M | `3b1808c` — plus an out-of-scope bugfix bundled in: `OpenAIResponse.parse` decoded `output` via automatic kotlinx.serialization polymorphism, but `ResponseOutputItem` was a bare marker interface (not `sealed`/`@Serializable`) — any real API response with non-empty `output` threw a decode exception (confirmed via a probe test; user approved fixing it in the same pass since it's the exact class #65b needed to touch). Replaced with manual JSON parsing (matches iOS's own manual `[String: Any]` walk) that also fixed a missing `call_id`->`callId` mapping and now skips unrecognized item types (e.g. `reasoning`) instead of failing the turn. `CoachTokenUsage`/`CoachModelPricing` ported with iOS's exact July-2026 pricing table (not approximated); all 4 provider clients (OpenAI/Gemini/OpenRouter/MiniMax) parse real usage per their own JSON shape; error turns now persist too (role `"error"`, not skipped) with usage stamped, closing the gap #65a left open. `CoachUsageSheet` (Compose `ModalBottomSheet`) reachable via a new header button. Runtime-verified on a real v9->v10 upgrade over existing app data (schema confirmed via `.schema`, old rows survived); usage-sheet rendering (provider label, comma-formatted tokens, `$0.0089`-style cost, per-message breakdown expand/collapse) verified by injecting realistic values via on-device `sqlite3` (no real API key available in this environment to generate live usage) |
| ☑ | #65c | 07-18 | **Tool-call trace persistence + UI** (`MIGRATION_10_11` adds `label`/`statusRaw`/`sequence` to `coach_tool_calls`; a `CoachToolTraceDisclosure`-equivalent Composable) | **PORT** | S | `34d0494` — `MIGRATION_10_11` (v10→v11) adds the 3 columns + a `messageId` index; `CoachOrchestrator.CoachToolCallTrace` already computed `label`/`status` per call, just wasn't threaded into the entity — the write site now does `forEachIndexed` for `sequence`. `ChatMessage` gained an `id` field (threaded from `CoachMessageEntity.id` on load / `assistantMessageId` on send) since Room has no SwiftData-style live `@Query` from within a Composable — `CoachToolTraceDisclosure` collects a `Flow<List<CoachToolCallEntity>>` keyed by messageId instead. UI mirrors iOS: collapsed "Used N tools" (or ≤2 friendly labels joined by " → "), expands to per-row success/error glyph + label + one-line summary, ~180ms ease animation. Runtime-verified on `emulator-5554`: real v10→v11 upgrade over existing data (schema + index landed, all 4 prior messages survived), then synthetic tool-call rows (2 success + 1 error) confirmed both collapsed and expanded rendering before cleanup |
| ☑ | #65d | 07-18 | **Environment/weather context** (Open-Meteo + existing `FusedLocationProviderClient` dep for coarse city/region, cached in SharedPreferences/DataStore; feeds coach context + `NotificationContextBuilder`) | **ADAPT** | L | `d46e121` — new `WeatherContextService` (coarse one-shot `FusedLocationProviderClient` fix, foreground+authorized gated; on-device `Geocoder` reverse-geocode to city/region only, raw coords never leave the device; Open-Meteo HTTP fetch via the existing OkHttp dep, WMO `weather_code` mapped to a condition string) + `WeatherContextStore` (SharedPreferences JSON cache, modeled on `MetricPrefsStore`) mirror `CoachEnvironmentContextService`'s TTLs (30min weather / 6h location / 3h stale window / 5min retry cooldown) and never-throws degrade logic exactly. `environment` field added to both `CoachContextPacket` and `NotificationContextPacket`, threaded through `CoachViewModel.sendMessage` and `CoachNotificationWorker`, plus system-prompt guidance sentences. New opt-in "Use location & weather" toggle (default off, `ApiKeyStore.enableEnvironmentContext`) in AI Coach settings requests `ACCESS_COARSE_LOCATION` only when turned on. Runtime-verified on `emulator-5554`: toggle persists + requests permission; with a real fix (`PRIORITY_HIGH_ACCURACY` temporarily substituted to route around the emulator's simulated network-location provider having no real fix, then reverted to the production `PRIORITY_BALANCED_POWER_ACCURACY`) the full geocode→Open-Meteo→cache pipeline resolved correctly end-to-end (San Francisco, CA; real current/high/low/precip/sunrise/sunset); a timed-out fix under the production priority degrades gracefully with no crash, confirming the never-throws design. |
| ⊘ | #65e | — | Context budget (`.compact` mode) | **SKIP** | — | iOS's compact budget only triggers for the Apple on-device provider, which has no Android equivalent — revisit only if Android gains a constrained/offline provider |
| ☑ | #65f | 07-18 | **Variety hints + notification sleep-gating** (FNV-1a "coaching angle" rotation + recent-check-in anti-repeat + sleep-data-synced gate for morning check-ins, reusing `DeviceEntity.lastFullSyncAt` from #61c) | **PORT** (re-scoped S→M: real iOS diff spans both notification check-ins AND Today/Sleep summary cards, not just notifications) | M | `a46882f` |
| ⊘ | [#56](https://github.com/saksham2001/PulseLoopiOS/pull/56) `440aaf4` | 07-10 | TK5 ring support (SmartHealth protocol; own sleep decode + multi-record periodic history) | **SUPERSEDED by #82** | — | — |
| — | [#61](https://github.com/saksham2001/PulseLoopiOS/pull/61) `39b611f` | 07-08 | ~~Activity UI sync-alerts bugfix~~ **RE-TRIAGED** into #61a–f below (was mis-billed "S"; PR is ~1188 ins/34 files) | — | — | see sub-rows |
| ☑ | #61a | 07-08 | **Battery low/critical alerts** (`BatteryAlertMonitor`: pure latched per-day crossing engine @20%/10% + re-arm bands + notification) | **PORT** | M | `e5b68f6` — `BatteryAlertEngine`+`BatteryAlertMonitor`+`BatteryNotifications` (own channel) + `ApiKeyStore.batteryAlertsEnabled` (default ON) + Check-Ins toggle; 8 iOS oracle tests ported green |
| ☑ | #61b | 07-08 | **Battery history + drainage graph** (persist battery samples + chart in Wearable settings) | **PORT** | M | `b5fcbf4` — `BatterySampleEntity`+DAO (`MIGRATION_7_8`, v7→v8) + throttled write in `EventPersistenceSubscriber` + `BatteryHistorySection` (24h/7d `ZoneLineChart`, fixed 0–100, critical/low/good zones) in Wearable settings; migration + chart runtime-verified on a real v7 upgrade |
| ☑ | #61c | 07-08 | **Coach notification improvements** (`CoachNotificationService` +73, `NotificationsSettingsView` +39, prompt/orchestrator/settings) | **ADAPT** | M | `ce15582` — `DeviceEntity.lastFullSyncAt` (`MIGRATION_8_9`, v8→v9) stamped on `SyncProgress("done")`; `NotificationContextBuilder` staleness gate switched to it; `CoachNotificationWorker.ensureFreshData` (bounded 15s connect+wait, reuses `RingSyncWorker`'s pattern) before context build. Migration runtime-verified on a real v8→v9 upgrade; BLE path not exercised (no hardware) |
| ☑ | #61d | 07-08 | **Workout-history day grouping** (TODAY/YESTERDAY/date headers in the history sheet) | **PORT** | S | `9c7fecb` — grouped `WorkoutHistoryDialog` by `LocalDate`. (Card style polish is iOS-specific `activityValueStyle`; N/A) |
| ☑ | #61e | 07-08 | **Sleep-page coach card → bottom** | **ALREADY-HAVE** | S | Android `SleepScreen` already renders the coach card at the bottom of both Day and aggregate views (hero opens, coach closes) — no change needed |
| ☑ | #61f | 07-08 | **Sync-event plumbing + misc bugfixes** (`PulseEventBus`/`RingEventBridge`/`RingSyncCoordinator`/`ActivityMigrations` + `SleepInsights`/`TodayTiles`/`ActivityRings`/`RingProtocol` fixes) | **RESOLVED** | M | no standalone work — the 2 worth-porting survivors (`lastFullSyncAt` + an await-completion primitive) both landed inside #61c (`ce15582`) |
| ☑ | [#63](https://github.com/saksham2001/PulseLoopiOS/pull/63) `748e79f` | 07-08 | Label jring HR capability as "HR" | **PORT** | S | `be74a19` |
| ☑ | [#42](https://github.com/saksham2001/PulseLoopiOS/pull/42) `9633fe3` | 07-08 | Coach summary owns top card, no Today duplicate | **PARTIAL** | S | `3e14fef` |
| ☑ | [#74](https://github.com/saksham2001/PulseLoopiOS/pull/74) `ea3e22d` | 07-10 | Move Measurement Frequency into General → Physiology | **ADAPT** | S | `368a3f2` |
| ☐ | [#82](https://github.com/saksham2001/PulseLoopiOS/pull/82) `902c449` | 07-11 | YCBT (Yucheng) protocol rebuild: TK5 + **SmartHealth-app Colmi rings** + pairing app-variant picker (**supersedes #56**) | **PORT** | XL | `7a941a5` (protocol-layer subset, see 2026-07-19 session note) |
| ☐ | [#79](https://github.com/saksham2001/PulseLoopiOS/pull/79) `952cf4f` | 07-12 | Activity Year trends: divide in-progress current month by elapsed days, not full 30/31 | **PORT-when-built** | S | |
| ☑ | [#70](https://github.com/saksham2001/PulseLoopiOS/pull/70) `ac2b81a` | 07-12 | Today/Vitals apply Settings visibility + chart-detail changes immediately | **BLOCKED (behind #64)** | S | subsumed by #64 — Today/Vitals read the prefs StateFlow directly, so a visibility/order change recomposes immediately (no signature needed). Chart-detail resolution N/A on Android |
| ☑ | [#66](https://github.com/saksham2001/PulseLoopiOS/pull/66) `4dae095` | 07-16 | Measure HR/SpO₂ countdown redesign + **robust measurement** (warm-up echo discard, contact-gap, median/majority gate) | **PORT** | L | `36da8f2` (robustness; modal chrome deferred) |
| ☑ | [#83](https://github.com/saksham2001/PulseLoopiOS/pull/83) `2367d23` | 07-15 | Split same-day sleep into sessions (night + naps, 60-min gap) + Day carousel | **ADAPT** | L | `0d7212c` — `SleepSegmentation` + `EventPersistenceSubscriber.reconcileWakingDay` (overlap-matched stable ids) + `SleepInsights.collapseByDay` + `byDay` longest-session + `HorizontalPager` carousel. iOS's `DerivedUpdateRow` no-op signal + `migrateSleepSessionSegmentsIfNeeded` migration both dropped — Room Flows already drive reactivity and sleep rebuilds from the ring on every connect (see DataRepairs note) |
| ☑ | [#84](https://github.com/saksham2001/PulseLoopiOS/pull/84) `8b86e5c` | 07-15 | Sleep › Day navigation (page between days) | **PORT** | M | `0d7212c` — `SleepViewModel` dayOffset + `stepDay`/`jumpToDay`/`resetToToday`, chevron header + bounded Material3 `DatePicker` (UTC↔local day-key conversion). Day view isolated from the Today tile (lastNight stays on the true reference night) |
| ☑ | [#85](https://github.com/saksham2001/PulseLoopiOS/pull/85) `9093e9b` | 07-15 | Multi-session sleep days in demo seed | **PORT-with-#83** | S | `0d7212c` — `DemoDataSeeder.napsForDay`/`napStageBlocks` — demo nap sessions keyed `demo-sleep-<day>-<napStart>` (sourceRaw demo); days 0/1 get 2 naps, day 2 one, day 5 one |
| ☐ | [#90](https://github.com/saksham2001/PulseLoopiOS/pull/90) `9d05481` | 07-15 | LuckRing/TK18 ring support (Coolwear "K6" / 0xFF64 `f618` protocol) | **PORT** | XL | `57e1e23` (protocol-layer subset, see 2026-07-19 session note) |
| ☑ | [#88](https://github.com/saksham2001/PulseLoopiOS/pull/88) `e937a39` | 07-15 | Refresh stale screens after data changes (coach edit → aggregates, goal-edit rings, metric-detail on-sync) | **ADAPT** | S | already-have (Room Flows cover b/c/d; a is an architecture-specific non-gap) |
| ☑ | [#75](https://github.com/saksham2001/PulseLoopiOS/pull/75) `5390a95` | 07-16 | Onboarding fit-to-viewport + copy polish + celebratory finale | **PORT** (fit-to-viewport N/A) | S | `ad2cc5b` — finale medallion + "Setup complete" eyebrow + refreshed copy (You're all set / Today·First sync·Days 3–7 / Start using PulseLoop) + welcome subtitle. Fit-to-viewport N/A (Compose sizes natively) |
| ☑ | [#35](https://github.com/saksham2001/PulseLoopiOS/pull/35) `78ca593` | 07-01 | **Physiology settings screen** (athlete mode, altitude, beta-blockers, lung condition, glucose unit → tune `VitalsThresholdEngine`) — sub-surface of #35 that the XL dashboard port dropped | **PORT** | S–M | `d760c24` |

`0d1b965` (2026-07-18, direct commit, not a PR) — "seed: month of demo workouts + 30-day vitals
series", dev-only `PulseLoop/Persistence/SeedData.swift` change (denser demo data for iOS's own
seeded-data mode). **SKIP** — no portable behavior, Android has its own independent seed data.

--- NEW (2026-08-08 triage, 11 items since `0d1b965`) ---

| # | iOS PR | Merged | Title | Verdict | Effort | Android commit |
|---|--------|--------|-------|---------|--------|----------------|
| ☑ | [#73](https://github.com/saksham2001/PulseLoopiOS/pull/73) `7a30014` | ~07-20 | Privacy & Data Reset (Unpair Ring / Reset App Data / Unpair+Reset) | **PORT** | S–M | `802789d` |
| ☑ | [#94](https://github.com/saksham2001/PulseLoopiOS/pull/94) `459f7f1` | ~07-21 | Background syncs + `StaleDataPolicy` + data-gated coach notifications | **ADAPT** | M | `0ca53a1` + `c4aab74` (CR fix: wire STALE_DATA_WINDOW_MS) + **`9d43227`** (the data-trigger feature itself — the bus subscriber + (dateKey,slotRaw) dedupe + stale-skip — was the one part of #94 never ported) |
| ☑ | [#95](https://github.com/saksham2001/PulseLoopiOS/pull/95) `dae95ab` | ~07-22 | HR zone colors/thresholds (evidence-based defaults + Standard/Auto/Custom modes + resting-HR baseline learning) | **PORT** | M–L | `0ca53a1` |
| ☑ | [#97](https://github.com/saksham2001/PulseLoopiOS/pull/97) `cb8e1cd` | ~07-23 | LittleMeatball R10M YCBT support + 9 shared YCBT bugfixes | **ALREADY-HAVE** | — | iOS PR is itself a port of PulseLoopAndroid#31 |
| ☑ | [#96](https://github.com/saksham2001/PulseLoopiOS/pull/96) `c0def0f` | ~07-24 | Calorie + macro nutrition tracking (meal logging, barcode scan, OFF search, AI photo analysis, coach `log_meal` tool, intake goals, provenance tags) | **ADAPT — complete 2026-08-23.** Manual meal logging + goals (`4084671`+`c4aab74`), OFF client + 500-row cache (`a13238d`), five coach tools (`05d8833`), and finally both camera features (`e80c76c`): ML Kit + CameraX barcode scanner restricted to OFF's four symbologies, and the four-phase AI meal-analysis sheet running one structured single-shot call through the existing coach provider stack. Two divergences, both deliberate: the photo is **not persisted** (`MealEntryEntity` has no photo-ref column and this port ships no migration), and the entry buttons gate on the coach master toggle alone (Android has neither iOS's photo-analysis sub-toggle nor an on-device provider mode). Landing it also exposed and fixed a self-hosted-provider bug (`d3d1371`) — see the session note. | XL | `4084671` + `c4aab74` + `a13238d` + `05d8833` + `e80c76c` |
| ☑ | [#99](https://github.com/saksham2001/PulseLoopiOS/pull/99) `f06be51` | ~07-25 | Full-data JSON export/import (all models → single JSON file, atomic wipe-and-restore on import) | **PORT** | M | `802789d` + `c4aab74` (CR fix: atomic transaction, wearableLogs roundtrip, BuildConfig appVersion) |
| ☑ | [#100](https://github.com/saksham2001/PulseLoopiOS/pull/100) `4947628` | ~07-26 | Strava OAuth connect + TCX upload (GPS-HR merge, auto-dedup, token refresh) + shareable PNG stat cards | **ADAPT** | L | `4ce34dc` + `c4aab74` (CR fix: mobile endpoint, intent-filter, redirect handler, pollUntilDone, BuildConfig secrets, shared OkHttpClient) |
| ☑ | — `160c775` | ~07-26 | Set version to 2.5.0 + read About version from bundle | **ALREADY-HAVE** | — | `68c9788` (versionName → 2.5.0 to match iOS MARKETING_VERSION) |
| ☑ | [#98](https://github.com/saksham2001/PulseLoopiOS/pull/98) `ac01555` | ~07-27 | On-device daily calorie estimation (Mifflin-St Jeor BMR + Keytel/MET active energy, HR-gated) for rings that don't report calories | **PORT** | M | `0ca53a1` |
| ☑ | [#130](https://github.com/saksham2001/PulseLoopiOS/pull/130) `cf5c0f4` | ~08-04 | RWfit ring family (dual 0x7E/0xAB protocol, full metric set, service-UUID recognition) | **ADAPT** | L–XL | Backed out of PR #45, then **rebuilt from `decompiled-rwfit-official/`** on `feat/rwfit-vendor-rebuild`. Legacy `0x7E` path complete; JieLi `0xAB` framing complete but its history bodies are not decoded yet. **No hardware validation.** See below. |
| ☑ | [#131](https://github.com/saksham2001/PulseLoopiOS/pull/131) `88c0f6b` | ~08-08 | Sleep hypnogram label alignment + press-and-hold stage scrubber (+ sync spinner rewrite, iOS-only) | **ADAPT** | S–M | `802789d` |
| ☑ | [#80](https://github.com/saksham2001/PulseLoopiOS/pull/80) `c1275ad` | 07-11 | **Apple Health sync → Health Connect** (per-type toggles, vitals/sleep/activity/workout export, backfill choice, remove-all). Re-triaged 2026-08-09 from SKIP: the *behaviour* ports even though HealthKit doesn't. Write-only; profile import can't port (Health Connect has no DOB/sex type). Design + 7-phase plan in [`health-connect-integration.md`](health-connect-integration.md); reference implementation is `Gadgetbridge/` at the parent repo root, not iOS. Not blocked by the Play Store — the declaration form is a publishing gate, and Gadgetbridge ships this sideload-only. | **ADAPT** | XL | **Phases 0–6 complete** on `feat/health-connect-foundation` (write-only, 16 `WRITE_*` / 0 `READ_*`; lifecycle, removal, grant/revocation resets, archive-restore stamp, docs). Runtime-verified API 35. See `health-connect-integration.md` §8 |
| ☑ | [#93](https://github.com/saksham2001/PulseLoopiOS/pull/93) `439ca81` | 08-09 | **Colmi R11 CRP driver** — the iOS port *of Android's own* CRP work, so the driver itself is ALREADY-HAVE. The **adversarial-review hardening** iOS added on top in `4d65b60` (5 gaps, 2026-08-22 triage note below) is now ported. | **PARTIAL** (hardening only) | S–M | `c95b6e8` (2026-08-22) — fdd3 connect gate, firmware once-per-connection, day-keyed follow-up guard, validated + narrow-trim firmware string (items 4+5). See [`crp-r11-hardening-plan.md`](crp-r11-hardening-plan.md) |
| ☑ | [#133](https://github.com/saksham2001/PulseLoopiOS/pull/133) `83850e1` | 08-31 | Local / self-hosted LLM coach provider — the iOS port *of Android's own* PR #51 (`c6167b8`), so the provider is ALREADY-HAVE. Its follow-up fix `6d006ec` carries three general coach bugs Android still has. | **PARTIAL** (`6d006ec` only) | S×3 | `cedb1df` (follow-up `6d006ec`; provider already Android PR #51) |
| ☐ | [#138](https://github.com/saksham2001/PulseLoopiOS/pull/138) `e16c05c` | 09-06 | RWfit initialization, paged history sync, manual readings (32 files, +2.4k) | **ADAPT** (vendor bytes win; see note) | L | Outstanding row 3 |
| ☑ | [#101](https://github.com/saksham2001/PulseLoopiOS/pull/101) `124877f` | 10-02 | Simulator launch-arg hardening + usable missing-workout fallback screen | **PARTIAL** (fallback screen only) | S | `cedb1df` (fallback screen) |
| ☑ | [#140](https://github.com/saksham2001/PulseLoopiOS/pull/140) `8833ee0` | 10-14 | Coach model catalog for GPT-6, Claude 5.5, Gemini 4 + per-model reasoning levels | **ADAPT** (Gemini keeps the `-latest` aliases; Android adds live model lists) | M | `52c25e9` |

## Port priority — open items (as of 2026-08-08)

> **STATUS: 10 of 11 ported; #130 backed out.** PR #45 (`ios_sync_2026-08-08`) ported all
> 11 items across Tiers 1–3 in 5 plan commits, then a cross-platform review against the iOS
> sources found #130 (RWfit) to be a fabricated protocol rather than a port — it was backed
> out so the other 10 items can land. Version bumped to 2.5.0 (`68c9788`) to match iOS
> MARKETING_VERSION.

> **▶ RESUME HERE:** see [**Outstanding — the single list**](#outstanding--the-single-list) above.
> It consolidates every open thread that used to be split across this block, the port queue and the
> session notes. **As of 2026-08-23 the port queue is empty** — a live `git fetch` puts
> `origin/main` at `439ca81` with local `main` 0 commits behind, and every first-parent item since
> `0d1b965` is ported. The three remaining rows are all blocked: #82 and #90 need ring hardware to
> validate code that is already written, #79 needs an Android Activity-trends screen that does not
> exist. **Do not start a port from this block — there is none to start.**
>
> Next triage after those: `git -C <ios-repo> log --first-parent --oneline 439ca81..main`.
>
> **Newly queued, independent of the two above:** **#80 → Health Connect** (re-triaged
> 2026-08-09 from SKIP to ADAPT/XL). Design and a 7-phase implementation plan are written up in
> [`health-connect-integration.md`](health-connect-integration.md). **Phases 0–6 are complete** on
> `feat/health-connect-foundation` (see the port-queue row and §8 of that doc).
> Unlike every other row in this ledger, the reference implementation is **not** iOS — it's
> `Gadgetbridge/` at the parent repo root, which ships this sideload-only and solves the Android
> -specific problems (record identity, series bucketing, rate limits, the 1 MB record cap) that
> HealthKit doesn't have.

> **▶ RESUME HERE (next session):** Tier 1 and Tier 2 both fully clear — **#65 is DONE**, re-triaged
> into #65a–f, all landed 2026-07-17/18: **#65a** persistence (`daed897`), **#65b** usage tracking
> (`3b1808c`), **#65c** tool-call trace (`34d0494`), **#65d** environment/weather (`d46e121`), **#65f**
> variety hints + sleep gating (`a46882f`) — every one runtime-verified on `emulator-5554`. #65e
> (context-budget compact mode) stays SKIPped by design — no Android equivalent of the Apple
> on-device provider it gates. **#65f turned out bigger than its "S, notification-only" original
> scope**: the real iOS diff (`CoachVarietyHints` + the sleep-sync gates) touches BOTH the daily
> notification check-in AND the Today/Sleep `CoachSummaryService` cards, so the port covers both
> surfaces — new `CoachVarietyHints`/`CoachSleepSyncGate` (pure, shared), a new
> `coach_notification_records` table (`MIGRATION_11_12`, v11→v12) for the notification anti-repeat
> hint, `CoachSummaryDao.recent()` for the card anti-repeat hint, and `CoachSummaryService`'s old
> "once per night" one-shot sleep-card gate replaced with iOS's two-part timing gate (30min-after-
> wake floor, then full-sync-after-end or a 2h fallback) plus signature-based one-corrective-pass
> regeneration. `CoachSummaryCoordinator` also now re-checks on a completed sync
> (`PulseEvent.SyncProgress("done")`), not just on data events, so a night that arrives too early to
> pass the gate isn't stranded until an unrelated event happens to fire later. Runtime-verified via a
> real v11→v12 upgrade over existing app data (36 pre-existing demo sleep sessions + the device row
> survived; new table's schema confirmed via `sqlite_master`) plus a clean post-migration launch (no
> crash, Today screen rendered). The gate math itself is covered by ported unit tests
> (`CoachVarietyHintsTest`, `CoachSleepSyncGateTest`, mirroring iOS's `CoachWS3Tests.swift` oracles) —
> the actual worker short-circuit (skip + `scheduleSleepRetry`) wasn't exercised live because reaching
> it requires a non-blank API key, which this environment doesn't have (same limitation noted for
> #65b/#65d).
>
> **▶ RESUME HERE (2026-07-18 session):** **#77 jring protocol-parity DONE (protocol-layer subset)**
> `160430a`, `:app:assembleDebug` + `:app:testDebugUnitTest` green (68 new/changed test assertions
> across `RingDecoderTest`/`RingEventBridgeTest`/new `JringClockTest`), no real jring hardware in
> this environment so verification stopped at build+test, not a live connect. Recon found real bugs
> beyond what the ledger's rough "+120 lines on the engine" estimate implied — ported: `JringClock`
> (the jring's RTC holds local wall-clock seconds, not true UTC — `RingEncoder.makeTimeSyncCommand`
> and `RingDecoder` now share one offset per connection; `RingDecoder` went from a singleton
> `object` to an instantiable `class` to carry it); the SpO₂ spot-measurement fix (was silently
> sending `0x23` mode 1 = **blood pressure** via an unrelated, vendor-unused `0x3E` toggle — now
> correctly mode 2 via the same command combined-measurement already used, matching the vendor);
> arming the ring's background sensor logging on connect (`0x19` was never sent in `runStartup` at
> all — likely why jring users previously needed the vendor app to initialize first); the `0x19`
> trailing-byte fix (`0x02`→`0x01`, a misread of an unrelated app arg); a history-timestamp
> plausibility gate generalized from sleep-only to all `HistoryMeasurement` kinds (safety net for
> the clock fix); and history-row dedup on `(kind, timestamp)` so a jring's full-log replay on every
> re-sync doesn't pile up duplicate measurement rows. **Deliberately deferred** (additive product
> features, not bug fixes, so left out of this pass): a dedicated blood-pressure measurement action
> and `MANUAL_BLOOD_PRESSURE`/`COMBINED_VITALS_MEASUREMENT` capabilities (Android's existing
> `measureCombined()` already surfaces BP/stress/fatigue/blood-sugar through the normal event
> pipeline, so there's no missing user-facing capability, just no *dedicated* BP button); and
> auto-`resyncTime()` on phone timezone/DST change (the `resyncTime()` method + jring override
> exist and are called by nothing yet — every reconnect already re-syncs the clock, bounding the
> real-world staleness window). Full recon detail in the port-priority memory
> (`ios-sync-port-priority`) from earlier in this session, not duplicated here.
>
> **▶ RESUME HERE (2026-07-18 session, cont'd):** **#57 re-triaged into #57a–g** (mirroring the
> #61/#65 pattern — see the port-queue row and the 2026-07-18 #57 session note below). **#57a**
> (finish-time calories/HR/SpO2 aggregates + daily rollup credit) and **#57f** (a newly-discovered,
> currently-shipping bug: the workout HR spot-poll loop was unconditionally disabling the workout's
> own realtime HR stream within ~60s of every workout start) are both **DONE**, runtime-verified on
> `emulator-5554` via a real start→finish→delete cycle (a genuine, separate, blocking crash was hit
> and fixed along the way — see the session note). **#57b** (RouteDistanceEngine consolidation) is
> also **DONE** (`933edc5`, 2026-07-18) — see the port-queue row for what shipped (a real dormant-
> persistence bug fixed along the way).
>
> **▶ RESUME HERE (2026-07-19 session, cont'd):** **#57g finished-workout notification card DONE**
> (`bcfde92`) — see the port-queue row for full detail. The Colmi decode-robustness half had already
> landed inside #57f; this pass covered the notification-card half (`WorkoutForegroundService`
> swaps to a dismissible "complete" summary on finish, auto-cancelled after 10 min via a
> `WorkoutCompleteDismissWorker` one-off) plus a real, previously-invisible bug found along the way
> (the ongoing tracker notification never read its own live-update intent extras, so it was frozen
> at "0:00" for every workout ever recorded). **#57 Activity-recording redesign is now fully
> cleared (#57a–g all done).** Next: move to **Tier 4** (#82 YCBT/TK5+SmartHealth ring rebuild or
> #90 LuckRing/TK18, both XL — pick one via AskUserQuestion, matching the #77-vs-#57 precedent) or
> the smaller blocked/deferred items (#79 blocked on no Activity-trends screen, #74 revisit-after-#35
> is now unblocked since #35 shipped, #61f has no standalone work left).
>
> **▶ RESUME HERE (2026-07-19 session, cont'd again):** **#74 Measurement-Frequency relocation
> DONE** `368a3f2`. User picked this (via AskUserQuestion) over jumping straight into Tier 4's XL
> items. Straightforward cosmetic ADAPT once unblocked by #35's Physiology screen: in
> `SettingsScreen.kt`, folded the ring-only "Device" section (which held only the capability-gated
> Measurement Frequency row) into "General", positioned right after "Physiology" — same
> `WearableCapability.MEASUREMENT_INTERVAL` gate and route, just relocated, so `generalRows` went
> from a fixed `listOf` to a `buildList`. The old "Device" section is deleted outright (it had no
> other members once the row moved, matching what iOS's own diff did). Android's "AI Coach" section
> stays a separate top-level section before "General" (pre-existing structural divergence from iOS,
> where AI Coach nests inside General — out of scope for #74, which only ever moved Measurement
> Frequency upstream too). `:app:assembleDebug` + `:app:testDebugUnitTest` green. **Runtime-verified
> on `emulator-5554`**: confirmed the "Device" section is gone and General shows only User
> Profile/Physiology when the seeded demo device's capabilities lack `measurementInterval`; then
> temporarily patched `devices.capabilitiesRaw` via on-device `sqlite3` to add it, relaunched, and
> confirmed the row renders correctly between Physiology and Metrics, tapped into General fine, then
> reverted the DB patch before finishing (device never actually has this capability in the seed
> data). Next: **Tier 4** (#82 YCBT/TK5+SmartHealth ring rebuild or #90 LuckRing/TK18, both XL — pick
> via AskUserQuestion) or #79 (still blocked on no Activity-trends screen).
>
> **▶ RESUME HERE (2026-07-19 session, cont'd again):** **#82 YCBT/TK5+SmartHealth-Colmi — DONE
> (protocol-layer subset)** `7a941a5` + docs `853d4a4`, on `iOS_sync_2026-07-16` directly and
> **pushed to origin**. (Briefly landed on its own branch `ios_82_ycbt_tk5_smarthealth` per Tier 4's
> "own branch" convention, but the user asked for everything consolidated onto
> `iOS_sync_2026-07-16` instead — fast-forward merged since the branch was a clean 2-commit ahead
> of it, then the feature branch was deleted both locally and on origin.) User picked #82 over #90
> via AskUserQuestion, with explicit guidance: for a BLE protocol rebuild,
> reference the **official vendor Android app's actual behavior**, not iOS's CoreBluetooth calls,
> since Android's BLE stack differs (pairing/bonding, MTU, connection sequencing) and past
> iOS-sequencing ports caused real pairing/data bugs. Decompiled the SmartHealth APK
> (`com.zhuoting.healthyucheng`, user-provided, already in `apk/`) with jadx into
> `decompiled-smarthealth/` at the PulseLoop repo root — confirmed it contains the exact
> `com.yucheng.ycbtsdk` v4.0.10 package iOS's own `docs/YCBT-Protocol.md` cites as ground truth, so
> the byte-level protocol (frame format, CRC16, command catalog, record layouts) ported directly
> from iOS's Swift is trustworthy — it was already built from decompiling this same Android SDK, not
> derived from CoreBluetooth. Ported: `YCBTProtocol.kt` (UUIDs/frame/CRC/byte-epoch helpers/groups/
> commands/history-type table/measurement modes/frame-assembler/SupportFunction bitmap parser),
> `YCBTSettingsEncoder.kt`/`YCBTEncoder.kt` (connect handshake), `YCBTDecoder.kt`, `YCBTHealthRecords.kt`
> (all 9 history record types incl. the variable-length sleep-session walk with tag-masking + start-time
> dedup), `YCBTHistoryTransfer.kt` (request→header→data→terminal-CRC→ACK state machine with stall
> watchdog + one-retry-then-skip), `YCBTDriver.kt`/`YCBTSyncEngine.kt` (`WearableDriver`/`RingSyncEngine`
> impls), `TK5Coordinator`/`ColmiSmartHealthCoordinator` in new `YCBTCoordinators.kt`. New
> `WearableModel.TK5`/`COLMI_SMARTHEALTH` catalog entries (the existing pairing carousel + `resolve()`
> already *is* the "which app came with your ring?" disambiguation iOS built dedicated UI for — no new
> pairing UI needed). Extended `WearableCoordinator` with an additive-only `bitmapGatedCapabilities`
> (mirrors iOS's baseline-vs-bitmap-refined split — TK5 keeps HRV baseline since it was *observed
> working* on real hardware, SmartHealth-Colmi gates HRV since its one known unit, an R99, denied it
> four independent ways) and wired `RingBLEClient` to refine `activeCapabilities` on a decoded
> `SupportFunctions` event (intersect-then-union, so a device can only ever gain a capability its
> family already offers as gate-able, never lose a baseline one).
>
> **Two real, verified-against-the-decompiled-SDK BLE bugs fixed in the shared `RingBLEClient`** (not
> ported from iOS, found by cross-checking the vendor's own `gatt/BleHelper.java`): (1) every CCCD
> write hardcoded `ENABLE_NOTIFICATION_VALUE` — YCBT's stream characteristic (`be940003`) requires
> `ENABLE_INDICATION_VALUE` per the vendor SDK, and the standard Blood Pressure/Glucose Measurement
> characteristics are indicate-only too (BLE SIG spec) — fixed generically via the characteristic's
> own `PROPERTY_INDICATE` flag, not a YCBT-specific special case. (2) the characteristic-discovery
> loop used a `when` with mutually exclusive branches, so a characteristic matching both `writeUUID`
> and `notifyUUIDs` (YCBT's `be940001`, simultaneously the write target and a notify source) would
> get only the first match — silently dropping its CCCD subscription. No prior driver's write/notify
> characteristics ever overlapped, so this never surfaced before.
>
> **Deliberately NOT changed**: `RingBLEClient`'s GATT connect/MTU/bonding *sequencing and timing*
> (requestMtu-before-vs-after-discoverServices ordering, a ~200ms post-disconnect cooldown, ~5ms
> pre-write pacing, 500ms chunk-write retry backoff — all observed in the vendor SDK's
> `BleHelper.java`/`YCBTClientImpl.java`). These looked like they could be JieLi-chipset or
> legacy-Android-stack-specific workarounds rather than universal requirements, and this shared code
> path is what jring/Colmi already connect through successfully — changing it blind, with no real
> YCBT ring to validate against, risked a regression to two working protocols to fix an unconfirmed
> one. Flagging explicitly rather than silently deciding: **if a real TK5/SmartHealth-Colmi still
> fails to connect/stream reliably**, re-read `BleHelper.java`'s connect sequence (this session's
> recon of it is preserved in the `ios-sync-port-priority` memory) and consider whether any of this
> timing needs to move from "vendor workaround" to "actually required."
>
> `:app:assembleDebug` + `:app:testDebugUnitTest` green (new `YCBTProtocolTest`/`YCBTHistoryTransferTest`/
> `YCBTHealthRecordsTest` plus `PairingMatchingTest` additions for the two new coordinators/catalog
> entries). **No TK5/SmartHealth-Colmi hardware in this environment** — verification stopped at a
> clean app run on `emulator-5554` (no crash, existing seeded device/pairing flow unaffected), not a
> live connect (same gap as #61c/#65b/#65d/#77). **Pushed to origin/iOS_sync_2026-07-16** (confirmed
> with the user first — they wanted everything consolidated on this branch rather than left on a
> separate Tier-4 feature branch).
>
> **▶ RESUME HERE (2026-07-19 session, cont'd yet again):** **#90 LuckRing/TK18 — DONE
> (protocol-layer subset)** `57e1e23`, on `iOS_sync_2026-07-16` (not yet pushed to origin). Only Tier-4
> item left after #82, so no AskUserQuestion pick was needed this time. Ground-truthed directly
> against the decompiled vendor app already in this repo (`decompiled-coolring/`,
> `com.kewo.coolring` / package `ce.com.cenewbluesdk`, internal family "K6") rather than transcribed
> blind from iOS: `queue/b.java`'s `getSendData`/`Analysis` confirmed the exact 20-byte head/
> continuation framing and app-ACK bytes byte-for-byte against the iOS port, and `CEBC.java`
> confirmed every cmdType/dataType/sleep-status constant used. Ported: `LuckRingProtocol.kt`
> (UUIDs/cmdType/dataType table/LE byte helpers/frame/packetizer/frame-assembler/MixInfo TLV),
> `LuckRingEncoder.kt` (connect bundle + toggles + requests), `LuckRingDecoder.kt` (battery/firmware/
> sport/sleep-session-segmentation/HR/SpO2/BP/HRV/temp/stress), `LuckRingHistorySync.kt` (the
> time-settled history pager — this protocol has no transfer cursor or terminal marker, unlike YCBT,
> so completion is inferred from a settle/stall timeout instead of a CRC'd terminal block),
> `LuckRingDriver.kt` (ACK-before-decode) and `LuckRingSyncEngine.kt`. New
> `RingDeviceType.LUCK_RING` + `WearableModel.LUCK_RING_TK18` catalog entry (no dedicated product art
> yet, falls back to the generic ring like TK5) + `LuckRingCoordinator` registered ahead of
> `TK5Coordinator` in `RingBLEClient.coordinators` (defensive ordering — LuckRing's signals are
> family-exclusive and don't actually collide with TK5's today).
>
> **One real, verified-against-the-decompiled-SDK BLE bug fixed in the shared `RingBLEClient`**
> (found by cross-checking the vendor's own `CEBlueTooth_5.java`/`queue/b.java`, and independently
> confirmed by iOS's own equivalent fix on real TK18 hardware): `pumpOps()`'s `CommandWrite` branch
> never set `BluetoothGattCharacteristic.writeType`, so every write went out as the framework default
> `WRITE_TYPE_DEFAULT` (write-with-response) regardless of what the target characteristic actually
> supports. The LuckRing/TK18's write characteristic (`B002`) is write-without-response only — a
> write-with-response request against it has no `PROPERTY_WRITE` to answer over GATT, so it fails or
> times out instead of ever reaching the ring. Fixed generically off the characteristic's own
> `PROPERTY_WRITE` flag (mirrors the existing `cccdEnableValue` fix from #82, which did the same for
> notify-vs-indicate) — a no-op for every other ring, whose write characteristics all advertise
> `PROPERTY_WRITE`. Deliberately did **not** port LuckRing's "first pair" pairing-animation trigger
> (`K6_DATA_TYPE_PAIR_FINISH`'s leading byte) — the ring/driver layer is intentionally Context-free
> (no persisted-flag seam exists there, unlike `UserProfileValues`/`MeasurementSettings` which the
> app layer seeds before `runStartup`), and the cosmetic cost of never showing the ring's one-time
> pairing flash is far smaller than replaying it on every reconnect; see `LuckRingEncoder.
> startupBundle`'s doc comment.
>
> `:app:assembleDebug` + `:app:testDebugUnitTest` green (612 tests; new `LuckRingProtocolTest`/
> `LuckRingEncoderTest`/`LuckRingDecoderTest`/`LuckRingDriverTest`/`LuckRingHistorySyncTest` plus
> `PairingMatchingTest` additions for the new coordinator/catalog entry — one pre-existing
> `PairingMatchingTest` assertion enumerating registered coordinators needed updating for the new
> family, same as every prior ring addition). **No TK18/LuckRing hardware in this environment** —
> verification stopped at a clean app run on `emulator-5554` (no crash, existing seeded device/
> pairing flow unaffected, `Settings → Wearable` screen for the already-paired demo Colmi ring still
> renders fine), not a live connect — same gap as every other hardware-gated item in this ledger.
>
> **Prior (2026-07-19 session):** **#57d Log Past Activity screen DONE** (`4bbfa7f`) — see
> the port-queue row for full detail (new `ManualActivityService.create` shared by the screen and
> the `create_activity_session_from_description` coach tool, fixing a real gap where the coach tool
> never credited the daily rollup). **#57e post-workout vitals backfill/reconcile DONE** (`31d5835`)
> — see the port-queue row for full detail (sync-triggered `ActivityAggregates.recompute` re-run for
> recently-finished sessions; no per-sample link table needed on Android, unlike iOS).
>
> **#57c edit-workout DONE** (`f526fce`, 2026-07-19) — see the port-queue row for full detail
> (`ActivityAggregates.applyEdit`/`recompute` shared with `LiveWorkoutManager.finish()`, the coach
> executor's `applyUpdates`/`resolveUpdates` split, the new edit sheet UI, and a real
> GPS-map-windowing bug found and fixed while runtime-verifying).
>
> **Prior state (still accurate below):** Tier 1 clear; **#61a** battery alerts DONE (`e5b68f6`), **#61b**
> battery history + graph DONE (`b5fcbf4`), **#61c** coach-notification freshness DONE (`ce15582` +
> `44351a4` dead-code cleanup) — all three runtime-verified on API-35 (each install exercised a real
> schema-version upgrade over existing data, not a fresh create: v7→v8 for #61b, v8→v9 for #61c). All
> landed as sequential commits on `iOS_sync_2026-07-16` — no separate branches, matching every prior
> Tier-1 item — and **pushed to `origin/iOS_sync_2026-07-16`** (9 commits, `32379b1..9f24637`).
> **#61f folded into #61c with no separate work** — turned out **Android already had a
> background-BLE-sync worker** (`RingSyncWorker`, shipping since before this session) that #61c's
> `ensureFreshData` could directly reuse the connect/`runStartup` pattern from, so the "background sync
> is unreliable on Android" risk flagged during recon didn't fully materialize — it reuses proven,
> already-shipped code. The await primitive also didn't need to live on `RingSyncCoordinator` as
> originally planned: `CoachNotificationWorker` owns a private `RingBLEClient`, not the foreground
> coordinator, so it awaits `PulseEvent.SyncProgress("done")` directly off `PulseEventBus` with a bounded
> `withTimeoutOrNull`. **Only #65 remains in Tier 2** — coach transparency, re-scoped **L→XL** (Android
> coach chat is in-memory, iOS persists to SwiftData; WeatherKit has no Android SDK) — needs a scope
> decision (session-scoped usage/trace vs. a Room migration) before starting. Read the 2026-07-17 #61c
> recon note below first.

**Tier 1 — small, high-value (land on the current sync branch):**

1. ~~**#35 Physiology settings screen**~~ ✅ **DONE** (2026-07-17, uncommitted). Screen + ApiKeyStore
   persistence + `fromProfile` wiring + widget refresh. Glucose-unit picker also lands **#43 §3**.
2. ~~**#43 §2 temp detail-chart unit conversion**~~ ✅ **DONE** (2026-07-17, uncommitted). Plus §3
   glucose end-to-end on both dashboard card and detail chart.
3. ~~**#75 Onboarding copy + finale**~~ ✅ **DONE** `ad2cc5b` — finale medallion + refreshed copy;
   fit-to-viewport N/A.
4. ~~**#61d Workout-history day grouping**~~ ✅ **DONE** `9c7fecb`. ~~**#61e sleep coach-card
   position**~~ ✅ **ALREADY-HAVE** (Android renders it at the bottom already).

**Tier 1 is now clear.** Next up is Tier 2 (below).

**~~#61~~ RE-TRIAGED** (was a mis-scoped "S"): split into #61a–f (see port-queue rows). Battery
alerts (#61a) + battery graph (#61b) + coach-notif (#61c) + sync-event/bugfix bundle (#61f) are each
their own M-sized item and drop to Tier 2/3; only #61d/#61e are Tier-1-sized.

**Tier 2 — medium features:**

5. ~~**#65 Coach transparency/context rehaul**~~ ✅ **DONE**, re-triaged into #65a–f (see the ledger
   rows and the port-priority memory for full detail on each). Landed 2026-07-17/18: #65a `daed897`,
   #65b `3b1808c`, #65c `34d0494`, #65d `d46e121`, #65f `a46882f`. #65e stays SKIPped (no Android
   equivalent of the Apple on-device provider it gates).
6. ~~**#61a Battery low/critical alerts**~~ ✅ **DONE** `e5b68f6`. `BatteryAlertEngine`
   (pure, 8 iOS oracle tests ported green) + `BatteryAlertMonitor` (bus collector, per-day latch in
   SharedPreferences) + `BatteryNotifications` (own "Ring Battery" channel, one-shot, POST_NOTIFICATIONS
   guarded) + `ApiKeyStore.batteryAlertsEnabled` (default ON, coach-independent) + a Check-Ins toggle.
7. ~~**#61b Battery history + drainage graph**~~ ✅ **DONE** `b5fcbf4`. `BatterySampleEntity`+DAO
   (`MIGRATION_7_8`), throttled write in `EventPersistenceSubscriber`, 24h/7d `ZoneLineChart` in
   `WearableSettingsScreen`. Migration + chart runtime-verified on a real v7→v8 upgrade.
8. ~~**#61c Coach notification improvements**~~ ✅ **DONE** `ce15582` (+`44351a4` dead-code cleanup).
   `DeviceEntity.lastFullSyncAt` (`MIGRATION_8_9`, v8→v9) stamped only on `SyncProgress("done")` in
   `EventPersistenceSubscriber`; `NotificationContextBuilder`'s >12h staleness warning switched to it
   from the looser `lastSyncAt`. `CoachNotificationWorker.ensureFreshData`: skips if the last completed
   sync is <10 min old, else connects and waits up to 15s for `SyncProgress("done")` before proceeding
   regardless (stale beats missed) — **reused `RingSyncWorker`'s existing connect/`runStartup` pattern**
   rather than building new background-BLE infra, since Android already had one. Migration
   runtime-verified on a real v8→v9 upgrade (schema + all data survived); the worker itself ran clean
   via forced JobScheduler executions (zero crashes across multiple runs) but the BLE connect attempt
   has no observable effect on the hardware-less emulator — needs a real ring to verify end-to-end.
9. ~~**#61f Sync-event plumbing + misc bugfixes**~~ ✅ **RESOLVED, no standalone work.** Recon found
   Android's Room-Flow + bucket-sum recompute + in-place self-heal already cover 7 of 10 items (done
   signal, inflated/garbage migrations, formatter caching, tile autosize, future-ts). The two
   worth-porting pieces — `lastFullSyncAt` and an await-completion primitive — both landed as part of
   #61c above (the primitive lives inline in the worker, not as a `RingSyncCoordinator` method, since
   the worker owns its own private `RingBLEClient` rather than using the foreground coordinator).
   (Optional nits never addressed: source-side activity ceilings for indep. distance/calorie guards;
   Compose value autosize — neither is an active bug.)

**Tier 3 — large, focused work (own commits):**

10. ~~**#57 Activity-recording redesign**~~ — **RE-TRIAGED into #57a–g, ALL DONE, fully cleared**
    (see port-queue rows above and the 2026-07-18/19 session notes below). ~~**#57a**~~ finish
    aggregates + rollup ✅ **DONE**. ~~**#57f**~~ HR-stream self-kill bug + decode robustness ✅
    **DONE**. ~~**#57b**~~ RouteDistanceEngine ✅ **DONE**. ~~**#57c**~~ edit-workout ✅ **DONE**.
    ~~**#57d**~~ Log Past Activity screen ✅ **DONE** `4bbfa7f`. ~~**#57e**~~ vitals backfill ✅
    **DONE** `31d5835`. ~~**#57g**~~ finished-notification card ✅ **DONE** `bcfde92`.
11. ~~**#77 jring protocol-parity**~~ ✅ **DONE (protocol-layer subset)** `160430a` — see the
    2026-07-18 note below for what shipped vs. what's deferred.

**Tier 4 — XL, dedicated branch each:**

12. ~~**#82 YCBT (Yucheng) protocol rebuild**~~ — TK5 + SmartHealth-app Colmi rings + pairing app-variant picker (XL, PORT). **Protocol-layer subset DONE** `7a941a5`, pushed to `iOS_sync_2026-07-16` — no real hardware to verify a live connect; see the 2026-07-19 session note.
13. ~~**#90 LuckRing/TK18**~~ — Coolwear "K6" / `0xFF64` protocol (XL, PORT). **Protocol-layer subset DONE** `57e1e23`, on `iOS_sync_2026-07-16` — no real TK18/LuckRing hardware to verify a live connect; see the 2026-07-19 session note.

**Blocked / deferred:**

- **#79 Activity Year-trends** (S) — blocked: no Activity-trends screen on Android yet (not created by #57's redesign either).
- ~~**#74 Measurement-Frequency relocation**~~ ✅ **DONE** `368a3f2` (2026-07-19) — see the session note below.

### 2026-10-14 triage (since `124877f` → `8833ee0`, 1 first-parent)

| Item | Verdict | Outcome |
|------|---------|---------|
| PR #140 `8833ee0` coach model catalog | ADAPT | Ported in `52c25e9`. Presets (GPT-6 Luna/Sol/Astra; OpenRouter Claude 5.5, GPT-6, Gemini 4 Argon / 3.8 Flash, DeepSeek V4.1; MiniMax without M2.5/M2.7), `ReasoningEffort` with per-model levels and the drop-unsupported rule (`ReasoningEfforts.resolve`, applied in `CoachClientResolver.coachSettings` and meal analysis), Gemini `thinkingConfig.thinkingLevel`, prices. **Differences:** Gemini keeps Android's rolling `-latest` presets (issue #22) instead of iOS's versioned slugs; Gemini `thoughtSignature` echo was already on Android. **Android-only:** `CoachModelCatalog` reads each provider's own model list (OpenAI, Gemini, OpenRouter, MiniMax), flags a stored model the provider no longer lists or is retiring (OpenRouter `expiration_date`), and takes OpenRouter's live `reasoning.supported_efforts` for non-preset models. iOS could adopt the same. |

### 2026-10-07 triage (since `439ca81` → `124877f`, 5 first-parent)

iOS `main` fast-forwarded from `439ca81`; local iOS `main` still carries its one non-upstream
demo-seed commit, now rebased as `a7e4101` (was `f6eb177`) — still not something to port.

| Item | Verdict | Outcome |
|------|---------|---------|
| PR #133 `83850e1` local LLM coach | PARTIAL | Provider = Android PR #51, already here (probe, endpoint + no-redirects, catalog, OpenAI-compat client, optional key in `CoachProviderSettingsStore`, settings, `network_security_config.xml`). Only `6d006ec` is new → Outstanding row 1. Missing `notes`/`confidence`/`source` defaults: already lenient on Android (`ToolImplementations.kt:801`, `NutritionTools.kt:486-498`). |
| `89024c8`, `21ff323` | SKIP | Version bump; docs |
| PR #138 `e16c05c` RWfit reliability | ADAPT | Breakdown below → Outstanding row 3 |
| PR #101 `124877f` launch-arg hardening | PARTIAL | Launch-arg guard is iOS DEBUG tooling; the missing-session fallback applies → Outstanding row 2 |

**#138 breakdown.** Android's RWfit code last changed in `c9be848` and has none of this. "Vendor"
below is `decompiled-rwfit-official/sources/`.

| # | Change | Verdict | Size | iOS / Android |
|---|--------|---------|------|---------------|
| 1 | Modern ordered init: `0302` session → `0202` timezone (quarter-hours + platform byte) → `0201` clock → `0263` function menu → `0304` auth "0000" if the menu asks; history and manual readings blocked until it succeeds | ADAPT | M | `RWfitSyncEngine.swift` `initializeModern`, `RWfitEncoder.swift:21-37` / `RWfitSyncEngine.kt:63-73` sends info, time, battery only |
| 2 | Capabilities parsed from the `0263` menu (offsets 0x53–0x5e); coordinator baseline drops to battery | ADAPT | M | `RWfitProtocol.swift` `RWfitFunctionMenu` / `RWfitCoordinator.kt:26-50` |
| 3 | OTA services only *hint* the framing: send a legacy identity probe, fall back to modern | PORT | S | `initialize()` / `RWfitDriver.kt:50` |
| 4 | Legacy: read bind status, bind only if unbound, verify; feature bitmap byte 0 gates streams + capabilities | PORT | S–M | `initializeLegacy` / never binds; bitmap not decoded |
| 5 | Buffered deframer: resync on `AB`, coalesced frames, flags `01`/`11`/`21`, 8 KiB cap | PORT | S | `RWfitJLCodec.swift` `decode` / `RWfitJLCodec.kt:84-127` |
| 6 | A command completes on GATT write confirmation **and** its matching reply; modern 5 s × 3; deletes never retried | ADAPT | M | `RWfitCommandGate.swift`, `RingTransportDelivery.swift` / `RingBLEClient.kt` exposes no per-write completion |
| 7 | Page each stream until empty, validate the page, persist, then `05 xx 30` delete; sleep pages journalled per device first (sleep is deleted page by page) | ADAPT | L | `RWfitHistorySync.swift` `modern()`, `RWfitHistoryPersistence.swift` / `RWfitSyncEngine.kt:85-91` one-shot |
| 8 | Today's steps `051A` (day total + hourly) with a max-ratchet on persist | PORT | S–M | `decodeJieliTodaySteps` / absent |
| 9 | `0609` is measurement *status*, not a value (was +10); live values from `02` keys `24/4E/69/31/4F/6C/30` | PORT | S | `decodeJieliLive` / `RWfitJLCodec.kt:72-78` |
| 10 | Manual readings one at a time, wait for start, pause history at a page boundary | ADAPT | M | `RingSyncCoordinator.swift` / `RWfitSyncEngine.kt:141-170` fire-and-forget |
| 11 | Sync outcome success / partial / failed / cancelled; `lastSyncAt` only on success; error surfaced | ADAPT | S–M | `RWfitSessionTypes.swift` / absent |
| 12 | Modern history temperature as integer °C byte + hundredths | **SKIP** | — | Contradicts vendor, below |
| 13 | Diagnostic events | PARTIAL | S | `PulseEventBus.swift` |

Vendor spot-checks. **Hold:** `{3,2,32}` (`service/e.java:395`); `{2,2,0}` quarter-hours +
platform byte (`service/h1.java:165-184`) — vendor sends **2** (Android) / 3 (Samsung), iOS's `01`
is the iOS value, don't copy it; `{2,99,16}` (`h1.java:369`) with menu offsets 83–92 matching
`x5/b.java j()` (0x5e temperature and 0x2c password are SDK-only); `02` live records
`[ts][value][pad]` (`x5/b.java E()`); legacy bitmap = `x5/b.java i()`; `05 xx 30` deletes are sent
(see the correction under #130 above). **Conflict — vendor wins:** temperature is u16 BE ÷ 10
(`x5/b.java:1261` via `y5/b.java d()`; iOS's formula reads 36.5 °C as 2.0 — keep Android's);
the `0609` ACK carries a 4th `0x00` byte and the vendor ACKs every flag except `0x11`, `0x21`
included (`r5/b.java:439-445`; iOS drops both); `0302` is the bare triple, iOS appends
`00 00 00 01`. **Unverifiable from the vendor:** `0304` auth and `{2,48,0}` live temperature are
not in its triple table (`y5/c.java`) — port behind the menu's own flags or leave out.

### 2026-08-23 session — #96 camera features, on a real device

Closes #96. Both camera features landed in `e80c76c`, plus a coach-provider fix in `d3d1371`
that finishing them exposed.

**Runtime-verified on a Pixel 10 Pro (API 37, arm64), debug build, against the user's own
vLLM server** — not emulated, not inferred from tests:

- **Barcode → OFF → prefill → save.** A real packaged-food scan resolved through Open Food
  Facts and persisted: `sourceRaw=off_barcode`, `offProductCode=0010878850577`. Read back out
  of `pulseloop.db`, not just off the screen.
- **Describe → LLM → review → save.** Text-only path: 317 kcal / P18 C29 F15, persisted with
  `sourceRaw=llm_estimate`, `confidenceRaw=partial` (medium→partial), `notes` = the assumptions
  string, meal type inferred `lunch` at 13:00.
- **Photo → vision → review → save.** *Needed human hands — the phone was handed back for
  this one.* A photographed plate came back as "Spaghetti with Meatballs, Basil & Parmesan",
  880 kcal, with assumptions describing detail only visible in the image ("5 medium pan-fried
  meatballs… ~20g shaved parmesan"). That text is the proof the `CoachAttachmentStore`
  downscale → base64 `input_image` pipeline actually reached the model. Row persisted correctly.
- **Failed phase + retry** rendered correctly — observed for real, before the fix below.
- ML Kit initialized on device (its prefs file exists); empty crash buffer, no app-level
  error or warning lines throughout.

**The bug this exposed — worth reading before touching the local provider.**
`LocalOpenAICompatClient` ignored the caller's `text.format` entirely and substituted the coach
chat's own `coach_response` schema, in `response_format` *and* in the system prompt via
`CoachResponseSchema.promptInstruction`. On a guided-decoding backend that is not degradation,
it is impossibility: the model was constrained to one shape and instructed to produce that same
wrong shape, so `MealAnalysisLogic.decode` could never parse it. The meal estimator failed
**every** call with "The AI didn't return a usable estimate" until fixed. Every other adapter
already translated that field (`OpenRouterClient.chatResponseFormat`), so the local client was
the outlier — and `CoachSummaryGenerator` sends `text.format` the same way and had the same
latent bug. `Response format = OFF` still sends no `response_format`: that setting means the
backend rejects the field, and a caller does not get to override the user's compatibility choice.

**Two deliberate divergences from iOS**, both as instructed:

- The photo is **not persisted**. `MealEntryEntity` genuinely has no photo-ref column
  (`NutritionEntities.kt:6-36`), and this port ships no schema migration, so the image feeds
  the analysis call and is then discarded. iOS stores it via `CoachAttachmentStore` into
  `photoRefJSON` (`MealAnalysisSheet.swift:296-307`).
- The entry buttons gate on **coach-enabled alone**. iOS gates on coach + cloud provider + a
  nutrition photo-analysis sub-toggle (`NutritionView.swift:36-48`); Android has neither that
  pref nor an on-device provider mode, so the three-part gate collapses to one.

**Meal confidence now matches iOS** (`0765b37`, DB v22 → v23). `MealEntryEntity.confidenceRaw`
defaulted to `"medium"`, which is not a value in the known/partial/unknown vocabulary anything
else uses — every deliberate writer maps onto those three
(`NutritionTools.decodeConfidenceRaw`, `MealAnalysisLogic.confidenceRaw`, `MeasurementModal`,
`MetricsService`), and every other entity in the schema already defaults to `"known"`. A stored
`"medium"` was therefore never anyone's intent, only the default leaking through. iOS has no
such value at all: `MealEntry.init` defaults to `.known` (`NutritionModels.swift:99`) and its
reader falls back to `.known` for an unrecognized raw (:147). Entity + `DataArchive` DTO now
default to `"known"`, and `MIGRATION_22_23` rewrites the rows that already carry `"medium"`
(unconditional — no legitimate row can hold it). This also let the `MealLogSave.confidenceRaw`
plumbing go: with the default correct there is nothing to override, which is exactly iOS's
arrangement.

Verified in place on the Pixel: `user_version` 23, no crash on upgrade, the existing
`off_barcode` row moved `medium` → `known` while both `llm_estimate` rows kept `partial`.
**No migration unit test** — this module sets `exportSchema = false`, so there is no
`MigrationTestHelper` harness to hang one on. Worth knowing before you try to add one.

Suite 1191 → 1211, 0 failures.

**Carry-forward rules from this session** (the durable bits, so they survive without a memory
store):

1. **A new structured, non-chat caller on the coach provider stack must be tried against the
   *local* provider, not just OpenAI/Gemini.** That is where `text.format` was being silently
   discarded, and the failure mode is total, not partial. `d3d1371` fixed the client; it did not
   make the class of bug impossible.
2. **`Response format = OFF` is a user compatibility choice, not a capability hint.** It means
   the backend rejects `response_format` outright. A caller's schema never overrides it — the
   schema goes in the prompt, and every structured caller decodes fence-tolerantly.
3. **Three ring families are shipped-but-unvalidated**: YCBT (#82), LuckRing/TK18 (#90) and
   RWfit (#130). #130 in particular was rebuilt entirely from the vendor decompile with no
   hardware. Blind-porting *from the decompiled vendor app* is the normal practice here;
   porting from iOS parity or guesswork is what got PR #45 backed out. Say "no hardware
   validation" on the PR.
4. **#79 is the one remaining feature gap and its `S` is misleading** — that sizes the iOS fix.
   Android has no Activity-trends screen at all, so the real work is building the screen.
5. **Upstream is fully triaged as of 2026-08-23** (live `git fetch`: `origin/main` = `439ca81`,
   local `main` 0 behind). Local `main` carries one extra commit, `f6eb177`, a demo-seed that is
   not upstream — do not try to "port" it.

### 2026-08-22 triage (since `88c0f6b` → `439ca81`, 12 commits / 1 first-parent)

Exactly **one** untriaged first-parent item: **PR #93, the Colmi R11 CRP driver** (25 files,
2876 ins). It is not a normal upstream item — it is the *iOS port of this repo's own Android CRP
work* (`5427dc0 fix(crp): port the R11 opcode corrections and read-backs from Android`), so the
driver, the pairing card and the wear-state UX are all ALREADY-HAVE here. Verified present on
Android before writing this: `CRPDriver/CRPDecoder/CRPProtocol/CRPSyncEngine/CRPCoordinator`,
`WearableModel.colmiR11CRP` ("Colmi R11 (Da Rings app)", `forcedFamilyScanMatches`), and the
not-worn measurement hint (`RingSyncCoordinator.measureNotWorn` → `Screens.kt:320`).

**What Android does NOT have** is the hardening iOS added afterwards in `4d65b60` ("reset the
frame assembler across reconnects, gate connect on fdd3"), an adversarial review of that branch.
Five of its eight findings apply here; three do not, for reasons worth recording so nobody
re-ports them.

**Port these five (☑ done 2026-08-22, `c95b6e8`).** Step-by-step instructions, with the Kotlin and
the tests, are in [`crp-r11-hardening-plan.md`](crp-r11-hardening-plan.md); this list is the summary.

1. **`CONNECTED` fires before the reply channel is live.** `CRPDriver` doesn't override
   `requiredSubscriptionsBeforeConnected` (only `YCBTDriver` does), so the connection counts as up
   on the first successful CCCD write — which is `fdd1` (steps), never `fdd3`, which carries every
   command reply. `RingBLEClient.kt:903` already threads the driver's list through, so this is a
   one-property override. Consequence today: `runStartup` writes its whole handshake (~26 frames)
   into a channel we may not be listening to yet, and a lost reply is indistinguishable from a slow
   one — the exact signature of the opcode bug this driver just fixed. **Highest value of the five.**
2. **Firmware is re-queried on every poll pass.** `CRPSyncEngine.runStartup` sends
   `queryFirmwareVersion()` outside the `readBacksSent` gate, while the six read-backs beside it are
   gated. A firmware string is exactly as immutable as a sensor roster, and this ring funnels the
   handshake, timing config, history pull *and* on-demand measures through the single `fdd2`
   channel (a spot SpO2 alone needs ~48 s of it). Fold it into `sendConnectionReadBacks()`.
3. **The timing-history follow-up guard ignores the day.** `requestedTimingFrames` is keyed
   `cmd * 100 + frameIndex`. Every timing query is day 0 today, but this engine already issues
   multi-day sleep requests (`SLEEP_BACKFILL_DAYS = 6`), so the moment vitals get the same backfill
   the key silently swallows day 1's frame-1 follow-up. Key on `day` as well as `cmd`.
4. **The firmware string is coerced, not validated.** `CRPDecoder.decodeFirmwareVersion` does
   `String(payload, Charsets.UTF_8)`, which substitutes U+FFFD rather than failing — a binary
   payload renders as replacement characters and is presented as a firmware version. Do strict
   UTF-8, then trim padding, then reject any remaining control byte to an ack.
5. **The trim is the vendor's, and it is too wide.** The same function uses `trim { it <= ' ' }`,
   which strips a binary payload's leading junk and passes whatever follows — `01 02 03 41` → `"A"`.
   iOS deliberately narrowed this. Ports together with (4).

**Do NOT port these three — they don't apply to Android:**

- **Frame-assembler reset across reconnects.** This was iOS's headline bug: auto-reconnect there
  re-dialled with a bare `central.connect` and kept the driver instance, so a half-assembled frame
  from the dropped link was completed with bytes from the new one and decoded as a genuine (but
  fabricated) vital sample. **Android is already safe by construction** — it connects with
  `autoConnect = false` (`RingBLEClient.kt:804`, matching the official QRing app) and *every*
  reconnect path funnels through `beginConnect`, which calls `installDriver` (`:787`) and builds a
  fresh `CRPDriver` with a fresh `CRPFrameAssembler`. Adding a `reset()` hook here would be dead
  code. `CRPDriver`'s KDoc already states this invariant correctly; keep it accurate if the
  reconnect path is ever changed to reuse a driver, because that is what would reintroduce the bug.
- **Half-open sleep-backfill loop.** iOS used `1...0`, which traps if the tuning knob is turned
  down to today-only. Kotlin's `1..0` is simply an empty range — `for (daysAgo in
  1..SLEEP_BACKFILL_DAYS)` is already safe at `SLEEP_BACKFILL_DAYS = 0`.
- **"Once per connection" comment corrections.** Android's comments already say the right thing
  (`readBacksSent` is documented as per-engine-instance, and a fresh engine is built per connect).

**Effort:** S–M in total; (1) is a one-line override, (2)–(3) are small engine edits, (4)–(5) are
one decoder function plus tests. No schema change, no UI. Existing `CRPDecoderTest` /
`CRPSyncEngineTest` / `CRPProtocolTest` are the natural homes for the oracles — iOS added 63 lines
to `CRPDecoderTests.swift` and 33 to `CRPSyncEngineTests.swift` in the same commit, so port those.

**Also noted:** the iOS-side R11 branch (`feat/colmi-r11-crp-driver`, `4d65b60`) is fully merged
into iOS `main`; nothing is outstanding on that branch.

### 2026-07-20 PR #28 review + fix pass (branch `iOS_sync_2026-07-16`)

Full code review of the sync batch (two passes, 10 parallel agents total, cross-referenced
against iOS `main` and the decompiled vendor apps) — findings live in
`docs/pr28-review-findings.md` (52 items). All High-severity items plus the mechanical
Mediums were fixed in 8 commits (`c93c687`..`eb803f4`), `:app:assembleDebug` +
`:app:testDebugUnitTest` green (613 tests, incl. 8 ported `SpotMeasurementGateTests` oracles
and 4 new `resolveDistanceMeters` cases). Headlines: Colmi never emitted
`SyncProgress("done")` (dead-lettered #61c/#65f/#57e for the flagship family — now published
in `ColmiSyncEngine.finishSync`); `restartWorkoutHeartRateIfActive()` ported + called from
every spot-measurement cleanup (the #57f bug class fully closed, shape validated against the
decompiled SmartHealth app); `SpotMeasurementGate` refusal fast-fail ported (iOS `c8969a4`
riding #82); SpO2 window 40→60s; `ActivityAggregates.recompute` keeps manually-entered
distance (`?? session.distanceMeters` restored); weather coords coarsened to ~1km on the wire;
`ensureFreshData` BLE lifecycle/foreground-coordination/`hasRecentData` fixes; pause-accounting
rework (one deliberate divergence — see upstream candidates); workout-notification actions
routed through a new `WorkoutCommandBus`; per-type `ActivityMetricSet` (cycle = speed) ported.
Still open (documented in the findings file): LuckRing first-pair byte, coach-card chat
seeding, sleep-carousel a11y, workout-screen recovery/analytics sections (backlog), and the
remaining Low items.

### 2026-07-18 Tier 3 session — #57 re-triage + #57a/#57f (branch `iOS_sync_2026-07-16`)

Pulled the real iOS diff for `8182d8d` (7 commits, 3676 ins/42 files across `PulseServices.swift`,
new `WorkoutMetricsEngine.swift`/`RouteDistanceEngine.swift`/`WorkoutVitalsPlan.swift`, `RecordViews.swift`,
new `LogPastActivityView.swift`, `ColmiDecoder.swift`, `RingSyncCoordinator.swift`, etc.) and re-triaged
into **#57a–g**, same pattern as #61/#65. Ported the top two by value-for-effort.

**#57a Finish-time aggregates + daily rollup credit — DONE.** New `WorkoutMetricsEngine.kt` (pure
object: Keytel et al. 2005 HR-based kcal when profile complete + HR coverage ≥60% of workout
minutes, else a per-type/speed-tiered MET table — ported 1:1 from the iOS engine, 5 oracle tests
from `WorkoutMetricsEngineTests.swift` all green). `LiveWorkoutManager.finish()` now calls a new
`recomputeSummary()` that queries the shared `measurements` table by `[startedAt, endedAt]` window
for HR/SpO2 (kind `HEART_RATE`/`SPO2`, filtered `value > 0`) and populates
`avgHeartRate`/`maxHeartRate`/`minHeartRate`/`avgSpO2`/`latestSpO2`/`calories` — previously every
field but `distanceMeters` stayed permanently null, so `WorkoutSummaryScreen` showed "—" for
calories on every single workout. **Deliberately did not port iOS's `ActivitySample`/`backfillSamples`/
`linkSample` session-linking machinery** — Android has no per-session sample-link table and doesn't
need one for this slice; a direct time-windowed query against the existing `measurements` table is
simpler and sufficient (the session-linking complexity is what iOS needs for post-workout backfill
reconciliation — that's #57e, not #57a). New `ActivityRollup.kt` (`credit`/`reverse`, mirroring
`creditDailyRollup`/`reverseDailyRollup`) increments/decrements `ActivityDaily.activeMinutes` (and
`distanceMeters` for GPS workouts) exactly once at finish, reversed at both delete sites (the
`WorkoutSummaryScreen` trash-icon UI path and the coach `delete_activity_session` →
`PendingActionExecutor` path — previously duplicated dead-end deletes with no rollup awareness at
all, since Android had never credited anything to reverse before). **Runtime-verified on
`emulator-5554`**: started a real "Gym" workout (no GPS) via the UI, waited ~48s, tapped Finish —
summary screen showed **Calories: 4** (previously permanent "—") and **Active Min: 0** (correctly
floored — 48s doesn't reach a full minute), confirmed via on-device `sqlite3`
(`calories=4.6666...`, `statusRaw=finished`). AVG/MAX/MIN HR and SpO2 correctly stayed "—" (no ring
connected in this environment, so no measurement rows existed in the window — expected, not a bug).
Deleted the session afterward via the trash icon to exercise the reversal path — no crash. `distanceMeters`
double-credit risk noted for future reference: `EventPersistenceSubscriber`'s ring-history bucket
recompute (`applyActivityBucket`) only *overwrites* `distanceMeters` for **non-today** days; for
today it ratchets (`maxOf`), so a workout's credited GPS distance survives same-day ring syncs. A
workout that credits on one day and gets bucket-recomputed after midnight on a *later* sync could in
principle have its credit overwritten — a narrow, pre-existing class of risk (the same ratchet-vs-
overwrite split already exists for the live vs. history paths generally), not something this pass
introduced or attempted to fully close.

**#57f Fix workout HR realtime-stream self-kill bug — DONE**, plus a **newly-discovered, unrelated,
currently-shipping crash fixed along the way** since it blocked runtime verification entirely.
Tracing the workout HR data path (prompted by the ledger's stale "realtime-HR keepalive" framing —
confirmed ALREADY-HAVE, landed independently via `c910942`) surfaced a real, live bug not in the
original recon: `WorkoutSensorPollingService`'s ~60s HR spot-poll loop calls
`RingSyncCoordinator.measureHR()`, whose `finally` block unconditionally calls
`engine.stopHeartRate()` — which, per both `ColmiSyncEngine` and `JringDriver`, disables *any*
active HR sensor mode, including the continuous realtime stream `LiveWorkoutManager.start()` had
just enabled via `coordinator.startWorkoutHeartRate()`. Net effect: the workout's own live HR
stream was silently torn down by its first spot-poll cycle, within about a minute of every workout,
and nothing ever restarted it — this was shipping, undetected, on every recorded workout. Fixed by
having `WorkoutSensorPollingService` skip its HR spot-poll entirely while
`coordinator.workoutHRActive` is true (a continuous stream already feeds `latestHRValue`; no
need to redundantly and destructively spot-poll on top of it). Also ported iOS's defensive
`ColmiDecoder` fix for the `0x1e` realtime-HR reply: the real hardware layout was never confirmed,
so the decoder now accepts either the documented errCode+bpm shape or the original legacy bpm-only
shape (4 new test cases ported from `ColmiDecoderTests.swift`, all green). **Deliberately did not
port** the full `WorkoutVitalsPlan` capability-driven stream/spot/ring-log abstraction (iOS's
broader fix) — the narrow bug fix above is S-effort and directly addresses the actual defect;
`WorkoutVitalsPlan` is a larger, separate abstraction whose value is unclear until this fix is
observed stable, so it stays deferred.

**Bundled crash fix, discovered while runtime-verifying #57a/#57f, not part of either's original
scope:** starting *any* workout on the API-35 emulator crashed immediately with
`SecurityException: Starting FGS with type health ... requires ... ACTIVITY_RECOGNITION,
BODY_SENSORS, HIGH_SAMPLING_RATE_SENSORS`. `WorkoutForegroundService` has declared
`foregroundServiceType="health"` since Phase 6, but the manifest only ever requested
`FOREGROUND_SERVICE_HEALTH` — Android 14+ additionally requires holding one of those three sensor
permissions for a "health" foreground service, and none were declared, so this has apparently
crashed on every API 34+ workout start since the type was added, unrelated to anything in this PR.
Added `<uses-permission android:name="android.permission.ACTIVITY_RECOGNITION" />` to the manifest
plus a runtime permission-request gate in `ActivityScreen.kt` (mirrors the existing BLE-permission
request pattern in `OnboardingScreen.kt`) before `LiveWorkoutManager.start()`. Confirmed fixed on
`emulator-5554`: the system permission dialog now appears and, on Allow, the workout starts and
records cleanly with zero crashes.

`:app:assembleDebug` + `:app:testDebugUnitTest` green throughout (487 tests, 9 new: 5
`WorkoutMetricsEngineTest` + 4 `ColmiDecoderTest` additions).

### 2026-07-18 session (cont'd) — #57b RouteDistanceEngine (branch `iOS_sync_2026-07-16`)

**#57b RouteDistanceEngine consolidation — DONE**, commit `933edc5`. Ported `RouteDistanceEngine` +
`ActivityTrackingProfile` 1:1 from `RouteDistanceEngine.swift`: gap/speed-filtered segment distance,
splits (moving-time-across-gap semantics), and an incremental `Accumulator` for O(1) live updates —
one engine shared by the live tile, finish summary, and splits table so they can never disagree. 12
oracle tests ported from `RouteDistanceEngineTests.swift` (straight-km, rejected-points-excluded,
pause-teleport, speed-spike, unsorted-input, splits-across-gap, profile-fallback, 3×
accumulator-matches-batch, out-of-order-skip, seed-matches-incremental), all green.

**Real, previously-shipping bug found and fixed while wiring the engine in, not part of the
original recon:** `activity_gps_points` had a fully-defined Room entity + DAO (`insert`/`forSession`)
that **nothing ever called** — `GpsRouteRecorder` only tracked an in-memory unfiltered
`List<Pair<lat,lon>>` (via a `DistanceUtils.totalDistance` helper, now deleted as dead code) and
never persisted a single fix. `WorkoutSummaryScreen`'s GPS route map and splits table both read from
that DAO, so they had been silently rendering empty for every GPS workout ever recorded on Android.
Ported `GpsRouteRecorder.swift`'s per-fix `rejectionReason` gate (accuracy/staleness, then
speed/minMove/course-delta/minInterval once a prior accepted fix exists) onto Android's
`android.location.Location` (bearing instead of course, `distanceTo` instead of `CLLocation.distance`),
persisting every fix — accepted or rejected, with its reason — via the existing DAO, and switched the
live tile to `RouteDistanceEngine.Accumulator` fed only accepted fixes instead of the raw haversine
sum. Also wired `LocationRequest.Builder.setMinUpdateDistanceMeters(profile.distanceFilterMeters)`,
which the profile always had but nothing read. `LiveWorkoutManager.recomputeSummary` (from #57a) now
re-derives `distanceMeters` from the persisted route via `RouteDistanceEngine.distanceMeters` at
finish (instead of trusting the live accumulator's last value) and populates
`gpsPointCount`/`rejectedGpsPointCount`/`lastGpsPointAt` — three more fields that existed on
`ActivitySessionEntity` since it was first modeled but were never written. `WorkoutSummaryScreen`'s
own local unfiltered `haversineMeters`/`kmSplitSeconds` (the "two independent implementations" the
ledger row named) is replaced with `RouteDistanceEngine.splitSeconds`.

**Runtime-verified on `emulator-5554`** via a real recorded walk, not synthetic DB rows: fed 13 GPS
fixes through `adb emu geo fix` (northbound, ~15m/~4s apart) while a "Walking" session recorded live.
All 13 persisted (`activity_gps_points` — previously always empty, confirmed via on-device
`sqlite3`). The live tile settled at **0.09 mi**; independently hand-computing the same gap
(30s)/speed(5 m/s) filter over the actual persisted lat/lon/timestamps in Python confirmed
149.17 m = 0.0927 mi — the engine correctly dropped one genuine gap segment (a 36s pause from slow
manual UI navigation before the loop started) and one borderline speed segment (15.08 m in 3.01 s =
5.01 m/s, just over the walk profile's 5 m/s ceiling), exactly as designed. After Finish, the summary
screen showed the **identical 0.09 mi** (live/finish agreement — the core invariant), the map
rendered the real 13-point route for the first time ("15 m · 13 pts" scale label), and the session
row confirmed `distanceMeters=149.17`, `gpsPointCount=13`, `rejectedGpsPointCount=0`,
`lastGpsPointAt` matching the last fix, `calories=14.5` (from #57a's engine, now fed a real
distance). Zero crashes/exceptions in logcat throughout. `:app:assembleDebug` +
`:app:testDebugUnitTest` green (499 tests).

**Deliberately out of scope, left for later items:** the "GPS coverage %" / "Dropped GPS points"
data-quality rows from iOS's new `RecordSummaryViews.swift` are a separate, larger UI section not
itemized in the #57a–g breakdown — `gpsPointCount`/`rejectedGpsPointCount` are now correctly
populated and ready for it, but no summary-screen row was added this pass.

**To resume:** continue Tier 3 at **#57c Edit-workout** (re-slice samples to a new time window,
recompute aggregates/rollup via #57a's `recomputeSummary` + #57b's `RouteDistanceEngine`, small edit
sheet UI) — M effort, depends on #57a+#57b (both done). Then #57d (Log Past Activity UI), #57e
(vitals backfill), #57g (notification polish). Full detail in the port-queue rows above.

### 2026-07-19 Tier 3 session — #57d (branch `iOS_sync_2026-07-16`)

Ported iOS's `LogPastActivityView.swift` (net-new full-page form) and, along with it, the
`ManualActivityService.swift` shared creation path it and the coach's
`create_activity_session_from_description` tool both go through on iOS. Android had no equivalent
service — its coach tool did a raw `ActivitySessionEntity` insert inline. Building the shared
`ManualActivityService.create` (validate type/duration/future-end → `ActivityAggregates.recompute`
→ upsert → `ActivityRollup.credit`, mirroring `LiveWorkoutManager.finish()`'s existing sequence) and
switching the coach tool onto it surfaced a real, previously-invisible gap: **coach-logged manual
sessions never credited the daily rollup** — `active minutes`/`distance` silently dropped for any
workout the coach recorded from a description. Also ported iOS's future-clamp guard (an
unspecified start time defaulting to same-day noon can land in the future for an early-morning
"log today's run"; pull it back so it still ends by now instead of throwing).

New `LogPastActivityScreen` (`ui/screens/LogPastActivityScreen.kt`): 2-column `ActivityMeta.ORDER`
type grid, a past-only `DateTimeButton` for the start time (the exact same date-restricted picker
#57c's edit sheet already built — widened from `private` to `internal` and reused as-is, along with
`EditFieldRow`/`CircleIconButton`/`formatDateTime`/the UTC-midnight helpers), a computed read-only
"Ends" row, and a +/-5min duration stepper with 15/30/45/60/90 quick chips — same shape as iOS's
form. New entry card on `ActivityScreen` below the Record/History row (`clock.arrow.circlepath` →
`Icons.Filled.History`), new `"log_past_activity"` nav route that replaces itself with
`activity_detail/{id}` on save (mirrors iOS's `path.removeLast(); path.append(.activityDetail)`).

`ManualActivityService.validate` pulled out pure (mirrors `ActivityAggregates.isValidEdit`'s
existing pattern) for a real unit test (`ManualActivityServiceTest`, 4 cases ported from
`ManualActivityServiceTests.swift`) — the DB-side recompute/credit half has no Android
Room-in-memory test harness (same documented gap as #57a/#57c), so runtime verification covers it.

Runtime-verified on `emulator-5554`: opened the new screen from the Activity tab, picked Running,
kept the default 1hr-ago start, stepped duration to 45m via the quick chip (Ends label recomputed
live to match), saved — landed on the workout summary showing Duration 45:00 / Active Min 45 /
Calories 514 (MET engine, no HR samples in that historical window). Back on the Activity tab, the
weekly-goal ring filled to 45 MIN and the TODAY list showed the new "Running · 45m" row, confirming
`ActivityRollup.credit` ran (the fix the coach tool's refactor also gets for free, since it now
shares this exact code path). `:app:assembleDebug` + `:app:testDebugUnitTest` green.

**To resume:** continue Tier 3 at **#57e** (post-workout vitals backfill/reconcile — ring-log HR/
SpO2 samples arriving after finish should still attach to the just-finished session's aggregates),
then **#57g** (finished-workout notification card + Colmi decode robustness polish). Full detail in
the port-queue rows above.

### 2026-07-17 Tier 2 session — recon + #61a (branch `iOS_sync_2026-07-16`)

Recon'd all five Tier 2 items against the real iOS diffs, then ported the cleanest (#61a). Re-scoped
verdicts recorded in the tier list above: **#61f is mostly already-have** (Room Flows cover it; only
`lastFullSyncAt`/`awaitSyncCompletion` survive, and both fold into #61c); **#61c** carries a
background-BLE-sync risk; **#65 is L→XL**, not M (in-memory chat vs SwiftData; no WeatherKit on Android).

**#61a Battery low/critical alerts — DONE `e5b68f6`.** Pure `BatteryAlertEngine` (thresholds 20/10,
re-arm 25/15, most-severe latch, per-day `yyyy-MM-dd` reset, `1..100` guard) ported 1:1 from the Swift
engine; all **8 iOS oracle tests** ported to `BatteryAlertEngineTest` and green. `BatteryAlertMonitor`
collects `PulseEvent.BatteryLevel` off `PulseEventBus`, threads per-day latch state through
SharedPreferences (`pulseloop.batteryalerts`), gated on `ApiKeyStore.batteryAlertsEnabled` (default ON,
coach-independent — matches iOS "absent = enabled"). `BatteryNotifications` is a one-shot local
notification on its own "Ring Battery" channel (id 2002, shared across severities so critical replaces a
pending low), POST_NOTIFICATIONS-guarded (no-ops silently if ungranted — a background monitor can't
prompt). Started from `PulseLoopApp` next to `persistence.start()`; channel created in `MainActivity`.
Settings toggle added to `CheckInsSettingsScreen` as an independent card. `:app:assembleDebug` +
`:app:testDebugUnitTest` green. **Runtime-verified on API-35 emulator:** app starts clean with the
monitor wired (no crash/exception), the `ring_battery` notification channel is registered, and the
"Ring battery alerts" card renders in Settings → Coach Check-Ins with its toggle **ON by default**
(independent of the Daily-Check-in toggle, which was Off). Only unverified surface is the actual
notification *delivery*, which needs a live ring `BatteryLevel` event. Files: `service/BatteryAlertEngine.kt`,
`service/BatteryAlertMonitor.kt`, `notifications/BatteryNotifications.kt`, `settings/ApiKeyStore.kt`,
`MainActivity.kt`, `ui/PulseLoopApp.kt`, `ui/screens/SettingsSubScreens.kt`,
`test/.../service/BatteryAlertEngineTest.kt`.

**#61b Battery history + drainage graph — DONE `b5fcbf4`.** `BatterySampleEntity` (id/percent/timestamp/
createdAt, indexed on timestamp) + `BatterySampleDao.samplesBetween(start, end, limit)`; Room bumped
v7→v8 with `MIGRATION_7_8` creating the table + index. `EventPersistenceSubscriber.recordBatterySample`
throttles off the same `BatteryLevel` event that already updates `DeviceEntity` — in-memory
`lastBatteryPercent`/`lastBatteryLogAt`, logs on change or a 30-min floor (first reading after each
launch always logs, matching iOS). `BatteryHistorySection` composable in `WearableSettingsScreen`: a
`SingleChoiceSegmentedButtonRow` 24h/7d picker over a fixed-`0.0..100.0` `ZoneLineChart`, zone-colored
≤20 critical (red) / ≤50 low (amber) / else good (mint) — mirrors iOS `colorForValue` via `MetricZone`
boundaries (`ZoneLineChart` matches `lower <= value < upper`, so cuts sit at 21/51). "Not enough data
yet" text under 2 samples, matching `ZoneLineChart`'s own <2-sample no-op.
**Runtime-verified on API-35, exercising the real migration path** (not just a fresh v8 create):
installed the new build directly over an already-running v7 app/database (no uninstall), confirmed no
crash and `PRAGMA user_version` = 8 with `battery_samples` present at the exact expected schema, and
that pre-existing rows survived (`devices`=1, `measurements`=772 both intact). Seeded 8 synthetic
`battery_samples` rows via on-device `sqlite3` (`run-as` + stdin, since `adb shell` re-parses quoted
argv on the remote shell — piping the whole `run-as ... sqlite3` invocation as one `adb shell` string
argument was what worked) spanning 82%→9%; the Wearable-settings chart rendered with correct zone
coloring (mint dots >50, amber 21–50, a connected red segment for the last two <21 points within the
90-min gap window) and the 24h/7d toggle switched without error. Files: `data/entity/CoreEntities.kt`,
`data/dao/Daos.kt`, `data/PulseLoopDatabase.kt`, `service/EventPersistenceSubscriber.kt`,
`ui/screens/SettingsSubScreens.kt`.

**#61c Coach notification freshness — DONE `ce15582` (+`44351a4` dead-code cleanup).** Investigated
`RingSyncCoordinator.kt` first: it already exposes a `syncProgress: StateFlow<Int?>` and the exact
"await completion, bounded" pattern (`syncProgress.first { it == null || it >= 100 }` inside
`withTimeoutOrNull`) is already used by `factoryResetRing`. But `CoachNotificationWorker` runs in a
background `CoroutineWorker`, which doesn't share the foreground `RingSyncCoordinator` instance (that's
`remember`-scoped to `PulseLoopApp`/Compose) — so the coordinator's `syncProgress` isn't reachable from
a worker. Checked whether Android already had a *background* BLE-sync mechanism and found
**`RingSyncWorker`** (`service/RingSyncWorker.kt`), a pre-existing periodic (30 min) WorkManager job that
connects to the last-known ring and runs `engine.runStartup()` — exactly the primitive #61c needed,
already shipped. `ensureFreshData()` in `CoachNotificationWorker` reuses that same connect/`runStartup`
pattern directly (own private `RingBLEClient`, `bleClient.hasPermissions()` guard, `onConnected` callback
wiring measurement settings + profile) and awaits `PulseEvent.SyncProgress(stage="done")` off the global
`PulseEventBus` with `withTimeoutOrNull(15_000)` — 15s matching iOS's `syncWaitTimeout`. Skips the sync
attempt entirely if `DeviceEntity.lastFullSyncAt` is under 10 min old (iOS `hasFreshFullSync`). Always
proceeds to build+send afterward regardless of whether the sync completed — iOS's default
`StaleDataPolicy.sendWithLastKnown`. **Deliberately did not port** iOS's hard "skip entirely if the store
has zero measurements ever" guard: added a `MeasurementDao.hasAny()` for it, then decided Android's
existing "always send a friendly fallback" behavior is arguably better UX than suppressing the
first-run notification outright — removed the now-dead-code query in a follow-up commit rather than
leave it unwired.

The actual bug fix: `DeviceEntity.lastFullSyncAt` (`MIGRATION_8_9`, v8→v9), stamped **only** on
`SyncProgress("done")` in `EventPersistenceSubscriber` (previously a no-op branch) — unlike `lastSyncAt`,
which `RingSyncCoordinator` re-stamps on every bare `CONNECT` before any data streams (confirmed Android
had the identical latent bug iOS fixed). `NotificationContextBuilder`'s >12h staleness warning switched
from `lastSyncAt` to `lastFullSyncAt`.

**Runtime-verified on API-35, real v8→v9 upgrade**: installed over the already-running v8 app (not a
fresh install) — confirmed `PRAGMA user_version`=9, `devices` table has the new `lastFullSyncAt INTEGER`
column via `.schema`, and every prior table's data survived (`devices`=1, `measurements`=772,
`battery_samples`=8, including #61b's synthetic seed rows from the prior migration test). Exercised the
worker itself by enabling the Check-Ins toggle (→ `CoachNotifications.schedule()`) and force-firing the
underlying JobScheduler job via `adb shell cmd jobscheduler run -f com.pulseloop.debug <jobId>` — first
with no API key (took the early scripted-fallback branch, posted successfully), then again after saving
a dummy key via the AI Coach settings screen (routes through `ensureFreshData` + `NotificationContextBuilder`
+ the failed-AI-call → `scripted()` fallback). Zero crashes across 4 total forced executions. Confirmed
`connectLastKnown()`'s `lastKnownIdentifier ?: return` guard explains the lack of observable BLE log
output on this hardware-less emulator (safe no-op, not a bug) — the connect/timeout/disconnect sequence
itself was not independently observed executing; needs a real ring to verify end-to-end. Files:
`data/entity/CoreEntities.kt`, `data/dao/Daos.kt`, `data/PulseLoopDatabase.kt`,
`service/EventPersistenceSubscriber.kt`, `notifications/NotificationContextBuilder.kt`,
`notifications/CoachNotifications.kt`.

**Adb/sqlite3 gotcha confirmed again this session:** `adb shell run-as ... sqlite3 dbfile "SQL"` still
needs the whole invocation as one string passed to `adb shell "..."` — passing it as separate local
double-quoted args (even correctly locally-quoted) gets re-split by the remote shell and fails with
`syntax error: unexpected '('` or `Error: in prepare, incomplete input`.

### 2026-07-17 port session (branch `iOS_sync_2026-07-16`)

Worked Tier 1 high-value-first. Both landed items build clean (`:app:compileDebugKotlin`) and the
full unit suite is green; 3 new tests added. Committed as `d760c24` (#35) and `09e9122` (#43).

- **#35 Physiology settings screen — DONE** (`d760c24`). New `PhysiologySettingsScreen` (Settings → General →
  Physiology): athlete-mode toggle, unit-aware altitude field, beta-blocker + lung-condition
  tri-state segmented rows, glucose-unit picker. Persisted to **`ApiKeyStore`** (not Room) — matches
  where `unitSystem` + calibration already live, so no migration. `UserPhysiologyProfile.fromProfile`
  extended with the five inputs (defaulted → existing callers unaffected); a private
  `ApiKeyStore?.physiologyProfile(age, sex)` extension wires the three build sites (Vitals/widget
  `buildState`, `VitalDetailViewModel` init + refresh). Save republishes the widget snapshot.
  Files: `ApiKeyStore.kt`, `service/VitalsZoneModel.kt`, `ui/viewmodels/ViewModels.kt`,
  `ui/screens/SettingsSubScreens.kt`, `ui/screens/SettingsScreen.kt`, `ui/PulseLoopApp.kt`.
- **#43 §2 + §3 — DONE** (`09e9122`). §3 dashboard glucose card was already unit-aware; #35's glucose-unit
  wiring makes it live. Detail chart: `VitalDetailViewModel.convert()` now applies the mg/dL→mmol/L
  unit (was offset-only); new `displayThresholds()` in Screens.kt converts the chart's zone
  bands + y-axis for **temp (°F) and glucose (mmol/L)** so they match the plotted line (was the §2
  bug: °F points on a °C axis); `zoneRangeText`/`formatStat` extended to glucose units. Shared
  `GlucoseUnit.fromMgdl()` added. Tests: `VitalsZoneModelTest` (fromProfile passthrough + defaults,
  glucose conversion).

**⚠️ Triage correction — #61 is not a small item.** Pulling the diff for the "Activity UI
sync-alerts bugfix" row revealed the PR (`39b611f`) is ~1188 insertions across 34 files bundling
several unrelated features: a new **BatteryAlertMonitor** (+172 + 3 test files), a **battery-drainage
history + graph**, a **sleep-page coach-card reposition**, coach-notification changes, and assorted
bugfixes — the activity sync-alert fix is one slice. The ledger's "S / activity sync-alerts bugfix"
under-describes it badly. **Re-triaged into #61a–f** (see port-queue rows): #61a battery alerts (M),
#61b battery history + graph (M), #61c coach-notification improvements (M), #61d workout-history day
grouping (S), #61e sleep coach-card position (S), #61f sync-event plumbing + misc bugfixes (M).
Android has **no battery alerts/history at all** (#61a/#61b are net-new), its workout history isn't
day-grouped yet (#61d), and its `SleepScreen` already has a coach card (#61e is a position check).
Nothing from #61 ported yet — the M-sized pieces moved to Tier 2, the two S slices stay Tier 1.

### 2026-07-16 triage (since `b3697c0` → `4dae095`, 48 commits / 9 first-parent)

Nine PR merges. One new ring family (#90, XL), two sleep features (#83/#84 + #85 seed), a
measurement robustness rework (#66), a reactivity bundle (#88), an onboarding polish (#75),
plus iOS-26 glass (#89, skip) and one fix Android already shipped (#87). None depend on the
sleep-sync reliability work; sequence them behind it as before.

**Relevant → port:**

- **#66 Measure HR/SpO₂ robust measurement** (`4dae095`, L) — the headline behavioral fix. iOS added
  `HRSampleWindow`, which owns two rules a spot HR reading must pass: **(1) warm-up echo discard** —
  the ring replies with its *last stored* bpm the instant the manual-HR command is sent, so everything
  in the first **5 s** is dropped (else a measurement "succeeds" in two seconds on an hours-old number);
  **(2) a consistency gate** — need ≥6 samples, and ≥60% must sit within ±8 bpm of the median, else it
  reports **nothing** and asks for a retry (a plausible-but-untrustworthy HR is worse than an honest
  retry). Plus a **contact-gap** abort (>3 s between samples = ring slipped) and `measurementReceivedReading`
  distinguishing a fresh reading from the stale on-screen value. Android's "Measure Vitals" sweep
  (recent `56ff` single-sweep work) almost certainly accepts the cached echo and doesn't gate on scatter
  — **check `RingSyncCoordinator`/measurement path in the android/ repo and port these rules as Kotlin.**
  The countdown-modal UI redesign (`MeasurementModal`/`MeasurementRingView`/`VitalsResultsView`) is the
  ADAPT half — port the robustness first, the modal chrome can follow.
- **#83 Multi-session sleep + Day carousel** (`2367d23`, L, ADAPT) — iOS now splits a *waking day's*
  sleep into distinct sessions (main night vs. daytime naps) wherever there's a **≥60-min gap** between
  stage blocks, then reconciles SwiftData rows with **stable identity** (match each segment to the
  existing row whose prior range overlaps, so a nap syncing before its night doesn't reshuffle ids),
  and pages them in a **Day carousel**. Pure logic lives in `SleepSegmentation.segment()`; the
  SwiftData reconcile (`SleepService.reconcileWakingDay`, idempotent, no-op on unchanged days) is the
  adapt target. **This changes Android's one-session-per-waking-day model** (the #15 port keys a single
  session per waking day) — ADAPT the segmentation as a pure Kotlin function + a Room reconcile that
  preserves session ids, and add the carousel to `SleepScreen` Day view.
- **#84 Sleep Day navigation** (`8b86e5c`, M) — page between days on the Sleep › Day view (prev/next
  day arrows). Android's Day view anchors on the 4 AM reference night but (verify) has no day paging.
  Straightforward once #83's per-day session model is in place; can land independently for the single-
  session case too.
- **#85 Multi-session sleep seed** (`9093e9b`, S) — adds multi-session (night + nap) days to the demo
  seed so the #83 carousel has something to show. Android's `DemoDataSeeder` is 1:1 with `SeedData.swift`,
  so mirror it — but **only after #83** lands the segmentation/reconcile (the seeded blocks must split
  the same way). Watch the demo-id hazard from the 2026-07-06 review (demo nights use `demo-sleep-<day>`
  ids, must not collide with real synced sessions).
- **#90 LuckRing/TK18 ring support** (`9d05481`, XL) — a whole new ring family on the **Coolwear "K6"
  protocol** (company ID `0xFF64`, GATT service `f618`, notify `b001`/write `b002`, fixed **20-byte**
  packets, CRC disabled, no crypto; binding via a MixInfo TLV bundle, dataType 110). New Swift surface:
  `LuckRingProtocol/Decoder/Encoder/Driver/SyncEngine/HistorySync/Coordinator` + `WearableModel`
  `luckring-tk18` (advertises `^TK18([ _-].*)?$`, family `.luckRing`, HR·SpO₂·HRV·Temp·BP·Sleep·Steps)
  + product image + a big test suite. **Only TK18 is hardware-tested** in the whole `0xFF64` family, so
  iOS marks it `.limited` (untested siblings still pair via strong-signal match with generic art) —
  carry that caveat. PORT into Android's `WearableModel` catalog + a new sync engine if we want LuckRing
  on Android; large, lower priority than the sleep/measure work. **Side note relevant to queued #82:**
  this PR also promotes `colmiSmartHealth` from `.limited` → **`.full`** (the YCBT SmartHealth-Colmi is
  now proven on real hardware), so #82's "unconfirmed on hardware" caveat is partly retired.
- **#88 Data reactivity** (`e937a39`, S, ADAPT) — a bundle of "stale screen" fixes: **(a)** coach
  activity edits (`ActionTools.applyUpdatesNow`) now route type/time changes through
  `ActivityService.applyEdit` so duration/distance/calories aggregates + the sample window stay
  consistent instead of the view keeping old values (was setting fields directly); **(b)** `TodayStore`
  folds the **goal targets** into its summary signature so a goal edit refills the rings immediately;
  **(c)** `MetricDetailView` observes `PulseDataChange` to re-fetch when a background sync lands while
  open; **(d)** `GoalsSettingsView` fires `PulseDataChange.notify()` on save. **Verify each against the
  android/ Kotlin** — Android's reactive `TodayViewModel`/Flow model may already cover some (e.g. Room
  Flows auto-refresh the detail screen); the coach-edit-aggregates one (a) is the most likely real gap
  (check Android's `PendingActionExecutor`/coach edit path recomputes aggregates).
- **#75 Onboarding polish** (`5390a95`, S, PARTIAL) — **fit-to-viewport** (`OnboardingFittedBand`
  measures height, scales content 0.80–1.06 so steps 1/2/5 never scroll or clip on SE/mini, falls back
  to a ScrollView at accessibility Dynamic Type sizes) + **copy polish** + a **celebratory finale**.
  The fit-to-viewport is iOS `GeometryReader` layout mechanics — Compose handles responsive sizing
  natively, so that part is largely N/A. Port the **copy tweaks + the finale animation** into Android's
  `OnboardingFlow` (from #48) if we want the polish; low priority.

**Already have / no Android bug (verified):**

- **#87 Colmi quarter-hour activity buckets** (`cfa8109`) — iOS bug: `ColmiDecoder` mapped the
  quarter-of-day slot to `hour = q/4, minute = 0`, collapsing all four quarters of an hour onto `HH:00`
  so three of every four buckets overwrote each other (up to ~75% step undercount). **Android already
  fixed exactly this** — it's the "Activity history slices collapsed to hour granularity" entry in the
  Android-originated fixes below (`hour = idx/4, minute = (idx%4)*15`). iOS has now caught up; nothing to
  port. Validation that Android led here.

**Skip (iOS-only / already-covered):**

- **#89 iOS-26 Liquid Glass rendering** (`0a8ab4e`, +227) — Liquid Glass correctness (glass containers,
  tile-flash-on-re-render fixes) + Dynamic Type accessibility. **SKIP as a visual language** (standing
  policy — Android keeps its own surfaces). Two portable ideas already covered elsewhere: caching heavy
  `buildTodaySummary` off the render path is an iOS SwiftUI `@Query` re-render problem (N/A to Compose,
  which doesn't re-run the whole body on data change), and `ActivityView` now observing `PulseDataChange`
  is the same reactivity theme as **#88** — fold any Activity-refresh gap into the #88 ADAPT.
- **Local `0d1b965`** "seed: month of demo workouts + 30-day vitals series" — an *Android-side* / local
  demo commit sitting on top of the pulled `4dae095`, not an upstream item. Not triaged.

### 2026-07-16 port session (branch `iOS_sync_2026-07-16`)

Worked the queue high-value-first, small/verified units. All commits build; full unit
suite green (402 tests, 0 failures).

- **#66** measure robustness → `36da8f2` (HRSampleWindow: warm-up echo discard, contact-gap
  abort, median/majority gate; pure class + unit tests). Modal chrome redesign deferred.
- **#54** MiniMax coach provider → `22d1ecc` (full provider: client, presets, store, resolver,
  Settings row + tests).
- **#42** Today coach-card dedup → `3e14fef`.
- **#71** Colmi R08 + **#63** jring "HR" label → `be74a19`.
- **#41** status pill, **#24** coach scheduler, **#88** reactivity → verified **no-op / already-have**
  (see rows). **#74** deferred (cosmetic, doesn't map to Android's settings structure).

Value-first second pass:
- **#64 complete** (highest value): `8f51349` (stage 1 — prefs store + pure logic + 24 tests) +
  `1075586` (stages 2–3 — reactive wiring into Today/Vitals + discrete edit-mode UI: a Customize
  button enters edit mode, cards get a hide badge + up/down move controls over a tap-scrim, a
  Hidden tray restores, a Done bar exits). Chose discrete move/hide over free-form drag (Compose
  has no reorderable grid + no drag lib). **#70 subsumed** — the screens read the prefs StateFlow,
  so a visibility/order change recomposes immediately with no summary-signature machinery.
- **#43 partial**: live record pace/distance shipped `4075752`; **§2** temp detail-chart zone/axis
  conversion + **§3** glucose mmol/L end-to-end remain (both narrow; mostly-already-done per triage).

Still open: **#83/#84/#85** sleep now shipped (`0d7212c`). For the current ranked open queue see
**[Port priority — open items](#port-priority--open-items-as-of-2026-07-16)** above (the single
source of truth); this paragraph is retained as the historical end-of-session state.

Note: #64's edit-mode UI was **runtime-verified on an API-35 arm64 emulator** (com.pulseloop.debug):
Today + Vitals render through the new card-dispatch, and the full flow works — Customize enters edit
mode, the "–" badge hides a card into the Hidden tray, "+" restores it to its saved position,
up/down reorder (with correct first/last chevron gating), and Done persists the new order. No crashes.
Also confirmed live: #42 (single top coach card) and #41 ("Disconnected" pill).

### 2026-07-16 gap found: Physiology settings screen (retro-add to #35)

Reviewing the #74 defer, found the **Physiology settings screen was never ported** — it's a
distinct gap, not the cosmetic #74 relocation. Origin: iOS commit `78ca593`, a sub-surface of
the **XL #35 vitals-dashboard redesign** (merged `f0a4aee`, 07-01). Android's #35 port took the
*engine* — `service/VitalsZoneModel.kt#UserPhysiologyProfile` already carries all five inputs
(`athleteMode`, `altitudeMeters`, `usesBetaBlockers`, `hasKnownLungCondition`, `preferredGlucoseUnit`)
and `VitalsThresholdEngine` reads athlete-mode + altitude — but **not the Settings screen that
feeds them**. Result: the fields are wired but permanently defaulted — every construction site is
`UserPhysiologyProfile.fromProfile(age, sex)` (ViewModels.kt:597/792/950), which fills only age+sex,
and `UserProfileEntity` has no columns for the rest. So athlete mode / altitude / beta-blockers /
lung condition are unreachable, and glucose-unit selection is the still-open **#43 §3**.

Why it hid: the ledger triages at PR granularity, and this screen arrived *inside* an XL PR
rather than as its own row — "#35 dashboard = done" was true, but nothing tracked its Physiology
sub-screen. #74's note ("Android has no Physiology route") then mistook the missing route for an
intentional structural difference and deferred, instead of flagging the route itself as unported.
**To port (S–M):** add the physiology columns to `UserProfileEntity` (+ migration), extend
`fromProfile` to read them, and build a `PhysiologyScreen` under Settings → General. Folds in
#43 §3 (glucose unit). Added as its own queue row above. **✅ Resolved 2026-07-17** — the screen
persists to `ApiKeyStore` rather than Room `UserProfileEntity` (matching Android's existing
units/calibration convention), so no migration was needed; see the 2026-07-17 port session.

### 2026-07-14 triage (since `e00c24b` → `b3697c0`, 29 commits / 9 first-parent)

Nine first-parent items: 7 PR merges + 2 direct doc commits. Two are substantial
(#82 YCBT rings, #80 Apple Health); the rest are small fixes, docs, or CI.

**Relevant → port:**

- **#82 YCBT protocol rebuild** (`902c449`, XL) — the headline item. iOS rebuilt TK5 on the
  **Yucheng YCBT** protocol (`be940` GATT service) and, on the same driver, added
  **SmartHealth-app Colmi rings** (new model `colmi-r99`, advertises `R99 <4hex>`,
  family `.colmiSmartHealth`). The design insight to port: **a Colmi ring ships with *either*
  the QRing firmware (the Yawell/GadgetBridge protocol Android already speaks) or the
  SmartHealth firmware (YCBT) — and the BLE name doesn't reliably say which.** So pairing now
  asks the user which app the ring came with (`RingAppVariant` .qring/.smartHealth picker on
  the model card), and a wrong pick surfaces a one-tap "try the other app" retry
  (`RingAppVariant.other` + a targeted error message). New Swift surface: `YCBTProtocol`,
  `YCBTDecoder/Encoder/Driver`, `YCBTHealthRecords`, `YCBTHistoryTransfer`, `YCBTSyncEngine`,
  `YCBTSettingsEncoder`, plus `RingSyncCoordinator` (+244) and `WearableModel` (+213) app-variant
  wiring, and a big test suite (YCBT*Tests replace the deleted `TK5DecoderTests`). **This
  obsoletes queued #56** (the old SmartHealth-only TK5 approach) — port #82's YCBT architecture
  instead of #56. ADAPT to Android's `WearableModel` catalog + `RingSyncCoordinator`; the
  app-variant picker maps to the pairing carousel. Gauge value scales are still unconfirmed on
  real TK5 hardware (iOS labels it "Limited support") — carry that caveat over.
- **#79 Activity Year trends avg** (`952cf4f`, S) — for the in-progress current month, divide the
  month's total by *elapsed* days (`day-of-month`), not the full 30/31, else the current month's
  per-day bar + the headline average read low. Android has **no `ActivityTrends`/Year activity
  view yet** (only Sleep has Day/Week/Month/Year), so there's nothing to fix today — **apply this
  rule when the activity trends screen is built.** Its sibling, `dailyAverage`, is the same
  elapsed-days idea.
- **#70 Settings visibility reactivity** (`ac2b81a`, S) — Today/Vitals refresh signatures must
  fold in the per-metric visibility + chart-resolution prefs so a Settings toggle rebuilds the
  tab immediately instead of waiting for an unrelated sync to bump the signature. **BLOCKED:**
  Android has no `hiddenMetrics`/`MetricPrefs`/per-metric visibility at all (confirmed — the
  symbols don't exist), so this is a no-op until **#64 (long-press reorder/hide)** lands the
  visibility store. Port #70's signature change *as part of* #64.

**Already have / no Android bug (verified against the Kotlin source):**

- **#68 coach weekly avg steps** (`8353227`) — iOS bug: `steps7d` is a zero-filled 7-slot
  scaffold, so averaging over `.count` (always 7) understates; fix divides by `daysAvailable`.
  Android's `CoachContextBuilder.build()` uses `activityDailyDao().recent(7)` — **only real rows,
  not zero-filled** — and passes the raw `steps7d` list plus `daysAvailable` (days with steps>0)
  to the packet rather than pre-averaging. The specific bug is absent. Nit to keep in mind: if a
  downstream consumer ever averages `steps7d`, divide by `daysAvailable`, not `size`.
- **#69 coach history recency** (`8837f8a`) — iOS bug: a `fetchLimit=40` ascending SwiftData
  query capped replayed context at the *oldest* 40 messages, freezing the coach past message 40;
  fix fetches newest-40 descending then re-sorts. Android's live `CoachViewModel.sendMessage`
  builds `prior` from the **in-memory** `_state.value.messages` (full thread, no limit, already
  chronological), so the bug can't occur on the send path. Note: Android *has since added*
  persisted `coach_conversations`/`coach_messages` tables (`CoachMessageDao`, memory
  "threads in-memory only" is now stale) — **if** a persisted-history browser ever replays via
  `forConversation` with a `LIMIT`, sort **DESC then reverse**, per #69.

**Skip (iOS-only / docs / CI):**

- **#80 Apple Health sync** (`c1275ad`, +1,887) — HealthKit read/write with per-type toggles,
  workout export, and profile import. Originally triaged **SKIP** (HealthKit-adjacent, iOS-only),
  then re-triaged 2026-08-09 to **ADAPT** → Health Connect (the *behaviour* ports even though
  HealthKit doesn't). **Now complete** on `feat/health-connect-foundation` — see the port-queue
  row and the Skipped table below; only profile *import* stays iOS-only (Health Connect has no
  DOB/sex type).
- **#81 contributors automation** (`32dfbe3`) — GitHub Action + `update_contributors.py` +
  README/docs. Repo governance; the Android repo has its own. SKIP.
- **`b3697c0`** (move YCBT spec out of docs site, add Discord to About) and **`0f500fc`**
  (jring firmware URLs, drop stale TK5 protocol notes) — docs. SKIP.

### 2026-07-10 triage (since #44 / `80195a6` → `e00c24b`, 99 commits / 15 first-parent)

> **Port order: do these AFTER the Colmi sleep-sync fix lands.** The sleep issue
> (see `colmi-sleep-sync-diagnosis.md`) is the priority; these ports queue behind it.
> None of them depend on sleep, but we're sequencing deliberately so the sleep fix
> isn't destabilised by unrelated BLE/activity churn landing at the same time.

**Sleep status check (the reason this triage was run):** iOS has **NOT** addressed the
Colmi sleep-sync reliability problem. The only Colmi `ColmiSyncEngine` change in this range
(PR #57's `isVitalsBackfill`) adds a post-workout fast-path that *skips* sleep — sleep is
still stage 5 of the chained pipeline, still watchdog-force-skipped when a write is dropped.
No merged or open iOS PR decouples sleep into an independent request or fixes the
write-queue drop. So there is nothing to port for sleep; Android leads here. See
`colmi-sleep-sync-diagnosis.md` for the fix plan.

**Relevant → port (queued behind the sleep fix), highest value first:**

- **#71 Colmi R08 support** (`4fd008a`) — add R08 to the wearables catalog. Small, safe,
  our catalog is the direct analogue of iOS's. Verify advertised-name pattern.
- **#77 jring protocol-parity fixes** (`4241d54`) — RingBLEClient + JringSyncEngine +
  new JringClock (+120 lines on the engine). Behavioural BLE fixes for jring; read the diff
  carefully and port as Kotlin rules. **Do not** let this touch the Colmi path mid-sleep-fix.
- **#57 activity-recording redesign** (`8182d8d`) — activity tracking rehaul + post-workout
  vitals backfill (HR+SpO2 only, skips sleep) + wall-clock realtime-HR keepalive (replaces
  the packet-count keepalive that starved when frames failed to parse — Android has the same
  packet-count keepalive in `ColmiSyncEngine.observedRealtimeHeartRate`, worth adopting).
- **#54 MiniMax coach provider** (`cda2e9c`) — another provider in the multi-provider coach;
  mechanical PORT.
- **#64 long-press reorder/hide cards** (`338226a`) — Today/Vitals card management. PORT.
- **#65 coach transparency/context rehaul** (`4a60cfe`) — ADAPT into the Android coach.
- **#56 TK5 ring support** (`440aaf4`) — whole new ring family (SmartHealth protocol) with
  its own decoder/encoder/sync engine + multi-record periodic history. Large; only if we
  want TK5 on Android. Its "periodic multi-record history" is a different sync shape worth
  studying regardless.
- **#61 activity UI sync-alerts** (`39b611f`), **#63 jring "HR" label** (`748e79f`),
  **#42 coach card de-dupe** (`9633fe3`), **#74 measurement-frequency relocation** (`ea3e22d`)
  — small UI/label ADAPTs.

**Skip (iOS-only or non-portable):**

- **#62 Liquid Glass UI** (`1c3808e`) + **`e00c24b` glass fixups** — iOS 26 material; Android
  keeps its own surfaces. SKIP as a visual language (cherry-pick spacing tweaks only if a
  specific screen regressed).
- **#76 default coach to Apple on-device model** (`5c452c8`) — Apple Intelligence, iOS-only
  (a standing intentional divergence). SKIP.
- `6fdfb99` "Remove tasks folder" — repo chore. SKIP.

### 2026-07-06 design-parity sweep (screen audit → port)

A full-screen audit against the iOS `screenshots/` folder found the Android tabs far behind the
iOS #35-era design language. Ported from Swift source (not screenshots) in one sweep:

- **Design system**: `PulseColors.kt` (full AppTheme.swift token set), neutral near-black
  card/background palette in `Theme.kt` (was purple-washed), shared `AppHeader` (PULSELOOP
  eyebrow + greeting + connection/battery status pill on every tab, RootViews.swift), tab order
  Today/Vitals/**Activity/Sleep**/Coach with iOS icons (target, waveform), `CardEyebrow`.
- **Today** (`TodayScreen.kt`, `TodayTiles.kt`): hero insight card, 2-col tile grid (activity
  rings tile, sleep tile w/ stage bar + score, HR/SpO₂/HRV/temp zone-chart tiles, stress/
  fatigue/glucose gauge tiles, dual BP gauge tile — all capability-gated, reusing
  VitalsCardFactory like iOS TodayStore), coach message card. Old redundant stat tiles removed.
- **Sleep** (`SleepScreen.kt`, SleepViewModel range rebuild): Day/Week/Month/Year selector,
  LAST SLEEP hero (duration + big score + rating word), stage-architecture **hypnogram**
  (lanes, glow segments, dashed transitions, time ticks), stage-duration cards, duration
  histogram w/ goal line for aggregate ranges, coach card w/ chips. Day view anchors on the
  4 AM reference night (PulseServices.swift). The old "Recent Nights" list is superseded by
  the Week/Month views.
- **Activity** (`ActivityScreen.kt`, `ActivityMeta.kt`): daily summary card (colored stats +
  rings), "+ Record Activity" pill + history button, TODAY workout rows, weekly-goal widget
  (progress ring + M–S day pills + goal editor dialog). **Record flow fixed**: a type picker
  now actually calls `LiveWorkoutManager.start()` (previously nothing did).
- **Workout summary** (`WorkoutSummaryScreen.kt`, new `activity_detail/{id}` route, wired from
  rows + record-finish): hero header, 3-col hero band (distance/duration/pace or indoor
  variant), stat tile grid, GPS route via the Canvas `WorkoutMapView` (**divergence: no map
  SDK — polyline sketch, no tiles**), per-km splits with relative pace bars (iOS #43 pace
  rounding honored). Not ported yet: HR/SpO₂ charts + zones, elevation, recording-quality card.
- **Coach** (`CoachScreen.kt`): avatar sub-header + new-chat button, suggestion chips,
  iOS bubble styling, markdown-lite (bold/bullets/headings), pill composer with circular
  attach ("+") and send ("↑") buttons. Not ported yet: chat history browser (Android threads
  are in-memory only), inline chart attachments in assistant replies.
- **Vitals cards**: `ZoneLineChart.kt` — zone-split line (via ZoneLineSplitter), reference
  bands, dashed rules, quiet right/bottom axes; replaces the per-card ThresholdBar +
  green SimpleLineChart. **PR #5 interactive detail screens untouched** per the standing
  constraint. BP kept the dual sys/dia line at this point (divergence retired later the same
  day — see the vitals parity pass below).
- **iOS #11 dance** folded in: `ActivityMeta` type order/label/icon + coach tool enums +
  PendingActionExecutor label.

Follow-ups: workout summary HR/SpO₂/elevation/quality sections; coach history + inline
charts; Today per-metric visibility settings (iOS `MetricsService.isVisible` scopes);
goal entity lacks distance/calories columns (rings use iOS defaults).

### 2026-07-06 (later) vitals parity pass — detail screens, BP gauges, demo-data 1:1

Owner request: metric detail pages, the Vitals BP card, and Vitals card order must match iOS;
Today panels must render identically to the iPhone Simulator on the same demo data.

- **Demo data 1:1** (`DemoDataSeeder.kt`): full rewrite to the exact SeedData.swift formulas —
  deterministic sinusoids + fixed extreme days, no RNG (HR 2-hourly/30d + dense hourly 24h with
  152/138 spikes; SpO₂ 6-hourly + 2-hourly 24h with 88/91 dips; daily stress×3 / fatigue / HRV /
  BP / glucose / temperature at iOS clock hours, **including later-today rows** which iOS also
  seeds). Activity dailies use the iOS 90-day formula; sleep nights use the iOS duration formula
  + reference hypnogram pattern, scored through `SleepScore`. Demo device is now CONNECTED at
  82% like iOS (data-display caps only, no BLE ids). Profile matches iOS demo physiology
  (age 25, "not set").
- **Demo full-history windows** (`VitalsViewModel`, `MeasurementDao.hasDemo`): mirrors iOS
  `rangeSamples` — when a kind has demo rows, cards chart the whole seeded history instead of
  24h. With the card charts' fixed 90-min gap rule (`ZoneLineChart.maxGapMs`, iOS
  `maxGap(for: .twentyFourHours)`), sparse daily series (HRV/temp) render as the month-long
  scatter of dots the Simulator shows. Line width 3dp + dot sizes matched to iOS; x labels
  switch to day/month past 48h spans. BP/glucose "latest" now reads the series tail (demo
  seeds future-today rows a `<= now` probe would skip).
- **Vitals screen** (`Screens.kt`): card order now iOS's (HR, SpO₂, **BP, HRV**, Stress,
  Fatigue, Glucose, Temp). BP card replaced the dual sys/dia line (previous divergence,
  retired) with iOS's two 130dp `VitalRingGauge`s + SYSTOLIC/DIASTOLIC captions, zone-colored
  value arcs. Stress/fatigue/glucose cards are now 190dp ring gauges with the
  "subtitle · trend" footer (`VitalGaugeCardItem`), not line charts — `VitalRingGauge` is now
  placed on screens (closes the "not yet placed" note above).
- **Metric detail screens** (`Screens.kt` `VitalDetailScreen`, `VitalDetailViewModel`):
  restyled to iOS MetricDetailView — centered inline title (sentence case), iOS-style
  Today/Week/Month segmented control, chart card (24dp, unit label), LATEST/AVERAGE/MIN/MAX
  single-row stats strip with dividers, REFERENCE ZONES card (engine zones w/ ≥/< range text,
  new `DetailState.engineZones`, HRV baseline-aware), WHAT-THIS-MEANS card (iOS copy verbatim),
  amber warning disclaimer for BP/glucose only. **PR #5 interactivity preserved**: the
  interactive `TrendChart` (scrub/zoom/pan) and the day-paging arrows stay, tucked into the
  chart card header. "Latest" stat is now the window's last reading (iOS semantics).
  Removed: 2×2 stat tiles, trend-read row, ThresholdBar legend, generic disclaimer.
- Verified on-device (`com.pulseloop.debug`) against a fresh iOS Simulator build: Today grid,
  Vitals cards, HR + SpO₂ details show the same values/zones/scatter. Remaining nit: iOS's
  seed fires HR workout spikes only when seeded at an even local hour (2-hour grid hits 18:00)
  — same formula on both platforms, so this matches by construction.

### Porting notes per item

**#17 — Colmi HR enable + activity samples (highest-value bug fix).**
iOS added `ColmiEncoder.autoHeartRate(enabled:intervalMinutes:)` (`0x16 0x02 [0x01|0x02] <interval>`)
and enqueues it at sync startup — without it the ring never records all-day HR history.
Android's `ColmiEncoder.kt` had no such command and `ColmiSyncEngine.runStartup()` never enabled
all-day HR: **same bug confirmed**. Second half: iOS now upserts quarter-hour activity
buckets by unique `startEpoch` and recomputes daily totals from distinct buckets, so re-syncs
can't inflate step counts; includes a one-time migration deleting inflated rows. Android's
`EventPersistenceSubscriber` routed buckets through the live `max()` ratchet with no per-bucket
storage — a *worse* variant: a history day's total collapsed to its single largest bucket.
Ported in `1a4f007`: `autoHeartRate` enqueued at startup, `activity_buckets` table (Room v2→v3
additive migration), sum-of-buckets recompute, and a one-time prefs-gated repair (`DataRepairs`).
Post-review the repair was made non-destructive: it recomputes past days that have synced
buckets instead of deleting all past ring rows (the ring only re-serves ~7 days, so a delete
would permanently destroy older history; an undercounted total beats no total), and the bucket
path now max()-ratchets TODAY's row so a history re-sync can't visibly drop the live count.

**#15 — Sleep midnight splitting.**
iOS keys sleep sessions to the *waking day* with a 7 PM boundary (start ≥ 19:00 → next
calendar day) instead of `startOfDay`, plus a one-time migration merging/deduping already-split
rows (tie-break: totalMinutes, then blockCount, then updatedAt). Android's
`EventPersistenceSubscriber.upsertSleepSession()` used `TimeUtil.startOfDayLocal(ts)` —
**same bug**. Ported as `TimeUtil.wakingDayLocal()` + upsert-key switch (`1a4f007`). The iOS
one-time merge migration was intentionally NOT ported: Android clears `sleep_sessions` on every
connect and rebuilds from the ring, so old split rows disappear on the first sync.

**#11 — Dance activity.**
Add `dance` between `yoga` and `hike` in the activity order; label "Dance", helper
"Studio, cardio, or freestyle", not GPS-capable. iOS icon is SF Symbol `figure.dance` —
pick a Material equivalent. Also add to coach tool activity enums if present.

**#43 — Units consistency.**
iOS made temperature, glucose, distance, and pace honor the imperial/metric preference
everywhere including charts and zone bands (converted to display units before render), and
fixed pace rounding (round seconds *before* min/sec split — 299.85 s must show 5:00, not 4:00).
Android's `UnitSystem.kt` handles distance/temperature basics but glucose is hardcoded mg/dL and
vitals charts don't convert samples or zones to display units. Live Activity portion is iOS-only.

**#41 — Status pill.**
When idle-scanning with no ring linked, show "Disconnected" in danger red (no pulse animation)
instead of a perpetual "Searching…". Applies only if Android's connection state exposes a
scanning/idle-reconnect state distinct from connecting — verify against `RingConnectionState`
before porting; may be a no-op.

**#35 — Vitals dashboard redesign (largest UI item).**
Zone-based color system (8-color palette), `VitalsThresholdEngine` + `VitalsZoneModel` services,
reusable `VitalCard`, concentric `ActivityRingsView`, `VitalRingGauge`, zone-split line charts,
new metric-detail and activity-trends screens, Today screen re-laid-out as tiles.
Android's `VitalsScreen` has simple cards and a 6-color palette; none of the zone engine exists.
This is the main *visual parity* item. Consider splitting into: (a) zone engine + palette,
(b) VitalCard + Today tiles, (c) detail screens.
**Constraint (owner, 2026-07-05): preserve the chart *interactivity* from
[PulseLoopAndroid #5](https://github.com/foureight84/PulseLoopAndroid/pull/5) (merged contributor
work) while adopting the new iOS visuals.** The interaction machinery stays functionally intact —
raw-sample plotting, rolling-24h + day paging, X/Y axis labels, drag-to-scrub hover tooltip,
pinch-zoom + pan-when-zoomed — but its rendering is restyled to the iOS #35 look (zone-split line
colors, reference bands, palette, typography, tooltip/axis skins). Reskin the interaction layer,
don't replace it.
*Ported 2026-07-05 in three commits: `19aac67` (zone engine w/ exact iOS thresholds, 8-color
palette, VitalCard/ActivityRings/VitalRingGauge components, 38 ported tests), `c978b32` (chart
reskin per the constraint above — zone-split gap-broken line via ZoneLineSplitter, 8% reference
bands, quiet trailing axes; PR #5 gesture code untouched), `f756010` (VitalsScreen cards →
VitalCard chrome + iOS metric accents, Today activity rings). Deliberately NOT ported: iOS's
metric-detail/activity-trends screen rebuilds (Android's interactive detail screen is the
divergence we keep, now restyled), the Today tile re-layout beyond the rings, and the
settings screen split. `VitalRingGauge` was not yet placed on a screen at this point (it is
now — Today gauge/BP tiles and the Vitals gauge/BP cards use it). Distance/
calorie ring goals are fixed at iOS defaults until `UserGoalEntity` grows those columns.*

**#19 — Settings redesign + measurement frequency.**
iOS split the monolithic settings view into detail screens and added a per-device
`DeviceMeasurementConfig` (HR interval 5–60 min in 5-min steps; SpO2/stress/HRV/temperature
toggles) that syncs to the ring via `applyMeasurementSettings()`. Android's `SettingsScreen.kt`
is a single ~1,300-line screen with no measurement-frequency UI, though `WearableDriver.kt`
already declares the `.measurementInterval` capability. Port the config entity + ring sync +
measurement screen first; the cosmetic screen-split can ride along with #35. Gate on device
capability. Note: Android's existing personal-info settings (blood sugar calibration) stay —
see intentional divergences.
*Ported 2026-07-05 (`f4bcd47`): config entity + ring sync + Measurement settings card, gated on
the new MEASUREMENT_INTERVAL capability. Deliberately NOT ported: the cosmetic split of Settings
into detail screens (Android keeps its single scroll screen), and profile UI stays hidden for
Colmi (Android divergence — the connect handshake still sends the stored profile when present).*

**#9 / #22 / #31 — Coach provider expansion + images.**
Android's coach is hardcoded to `OpenAIResponsesClient` (`CoachOrchestrator.kt`). iOS now has a
`CoachClientResolver` with OpenAI / Gemini / OpenRouter / Apple-on-device. Port order:
(1) provider abstraction + resolver, (2) GeminiClient (`generateContent`, `functionDeclarations`,
`inlineData` images, `google_search` tool), (3) OpenRouterClient (Chat Completions, `:online`
suffix for web search, `cache_control` prompt caching, privacy routing + provider sort, custom
slug field; DeepSeek preset slug is `deepseek/deepseek-v4-flash` per iOS #40), (4) image
attachments (file-based store, ≤1024 px JPEG @ 70%, `attachmentsJson` on the message entity,
camera/gallery pickers, per-provider payload converters, replay images only on latest user turn).
*Ported 2026-07-05 (`049058d` backend, `4d81a07` UI). Adaptations: no Apple-on-device mode;
per-provider model prefs instead of iOS's shared string; orchestrator takes a per-turn client
factory. Follow-ups: `notifications/CoachNotifications.kt` still hardcodes the OpenAI client
(should adopt `CoachClientResolver`); chat attach is gallery-only (camera + EXIF rotation TBD).*

**#48 — Pairing redesign + onboarding flow.**
iOS replaced the pairing carousel's procedural ring art with real product photos (h59, jring,
yawell-r05/r10/r11 + existing colmi-r02…r12 assets), added brand filter tabs ("All", "Colmi",
"H59", "jring", "Yawell"), capability chips (blurb split on " · "), signal-strength dots
(≥-65 dBm strong/success, ≥-80 medium/warning, else weak/danger) replacing raw dBm, and a
connected-state success animation (ring halo + checkmark spring). It also introduced a 5-step
onboarding flow (welcome → ring → profile → goals → baseline) with persisted progress
(`onboarding.route.v2`, path must start at welcome else reset), skippable ring/profile steps,
and extracted reusable `ProfileDraft`/`GoalDraft` + `ProfileEditorView`/`GoalEditorView` shared
between onboarding and Settings. New model: Colmi R11 (pattern `^R11C_[0-9A-F]{4}$`, reuses the
yawell-r11 image). Android baseline: 2-step OnboardingScreen, flat scan-list PairingScreen,
procedural RingArtView, profile/goals edited inline in Settings. Port: copy PNGs to
drawable-nodpi, add brand/imageRes to `WearableModel`, rebuild PairingScreen (tabs + carousel +
dots + chips + signal dots), OnboardingFlow with DataStore-persisted step path, ProfileDraft/
GoalDraft with unit conversions (in↔cm ×2.54, lb↔kg ÷2.2046226, locale-default units) and the
iOS recommended goal defaults (10k steps / 8 km / 500 kcal / 45 min / 8 h / 4 workouts).

**#49 — Settings rehaul + exact-model identification.**
UI: hero device card on top (ring image 72pt, name, status line + tint, battery pill, relative
"Synced X ago", context action: Connect / Set up a ring / Connecting…, none when connected)
above five grouped sections (DEVICE, AI COACH, GENERAL, METRICS, RESOURCES) of icon+title+
trailing-value+chevron rows with hairline dividers; "Notifications" renamed "Coach Check-Ins"
and gated on coach enabled; developer row unlocked by 7 taps on the version row (2 s window,
escalating haptics, toast). Logic: `advertisedNamePatterns` regexes per catalog model,
`model(advertisedName:)` + `resolve(advertised, selected, family)` priority (BLE name > carousel
selection > family default, jring-only default), `wearableModelID`/`advertisedName` persisted on
Device and carried on `deviceIdentified`; new `deviceForgotten` event clears them. Weight input
became decimal with comma/period-agnostic parsing (`LocalizedDecimalInput`). Family display name
became "Colmi / Yawell ring". Android adaptation: keep content on sub-screens reachable from
grouped rows where iOS does (Android previously kept one long scroll — that divergence is
retired by this port); `DeviceHeroStatus` pure logic + tests port 1:1; UNUserNotificationCenter
prompt maps to POST_NOTIFICATIONS runtime permission.

**#44 — Home-screen widgets.**
Three WidgetKit widgets fed by a JSON snapshot (`widget-snapshot.json` in the app group):
(1) medium fixed Daily Activity (labels/values left, concentric rings right), (2) small
configurable single-metric tile (10 metrics; tile styles rings/sleep/chart/gauge/BP), (3) medium
configurable dual-metric tile. Snapshot: `WidgetSnapshotPublisher` rebuilds on data change
(2 s debounce) + scene-phase edges, ≤48 downsampled chart points, colors as hex + token strings,
hash-skip on unchanged content, background reloads throttled to 1/20 min. Staleness stamp after
45 min; day-rollover shows "No data yet today". ADAPT for Android: Glance widgets + WorkManager/
sync-triggered refresh, snapshot JSON in app files dir (no app-group needed — same process),
config via Glance state/preferences instead of AppIntents. Reuse TodayViewModel/VitalCardFactory
equivalents to build payloads.

**#24 — Coach scheduler crash.**
The iOS bug was `MainActor.assumeIsolated` on a background BGTask queue. No direct equivalent,
but audit `CoachNotificationWorker` / WorkManager paths for the same pattern: UI-state or
main-thread access from a background worker, and Room calls on the right dispatcher.

---

## Already have (Android led or matches — no action)

| iOS PR | Title | Note |
|--------|-------|------|
| [#20](https://github.com/saksham2001/PulseLoopiOS/pull/20) `6fe428f` | Perf re-architecture (event bus, decoupled persistence, memoized today-summary) | Android already built this way: `PulseEventBus` (SharedFlow), `EventPersistenceSubscriber`, `RingSyncCoordinator`, reactive `TodayViewModel` |
| [#32](https://github.com/saksham2001/PulseLoopiOS/pull/32) `3e855ac` | 56ff low-level protocol (user profile, BP calibration, bind handshake, combined measurement, keepalive/watchdog) | This was iOS porting **Android's** work upstream — Android is the origin |
| [#87](https://github.com/saksham2001/PulseLoopiOS/pull/87) `cfa8109` | Colmi quarter-hour activity-bucket offset (up to ~75% step undercount) | iOS adopting **Android's** fix — Android decoded true 15-min slice starts first (see Android-originated fixes) |

## Skipped (iOS-only / docs / CI / release)

| iOS PR / commit | Title | Reason |
|--------|-------|--------|
| [#30](https://github.com/saksham2001/PulseLoopiOS/pull/30) `c42ec85` | Apple on-device coach (FoundationModels) | iOS 26 Apple Intelligence only. Revisit if Android adopts on-device LLM (AI Edge / ML Kit). The anomaly-detection notifications inside this PR could port separately if ever wanted |
| [#38](https://github.com/saksham2001/PulseLoopiOS/pull/38) `cc9a058` | TestFlight release config | iOS release metadata |
| [#47](https://github.com/saksham2001/PulseLoopiOS/pull/47) [#46](https://github.com/saksham2001/PulseLoopiOS/pull/46) [#39](https://github.com/saksham2001/PulseLoopiOS/pull/39) | Release-IPA CI workflow + fixes | iOS CI |
| [#45](https://github.com/saksham2001/PulseLoopiOS/pull/45) [#37](https://github.com/saksham2001/PulseLoopiOS/pull/37) [#28](https://github.com/saksham2001/PulseLoopiOS/pull/28) [#23](https://github.com/saksham2001/PulseLoopiOS/pull/23) | Sideloading guide, iOS-vs-Android refresh, MkDocs site, README updates | Docs |
| [#7](https://github.com/saksham2001/PulseLoopiOS/pull/7) `c9897c9` | OSS setup (templates, SwiftLint, CI) | Repo governance; Android repo has its own |
| [#80](https://github.com/saksham2001/PulseLoopiOS/pull/80) `c1275ad` | Apple Health sync (per-type toggles, workout export, profile import) | HealthKit itself is iOS-only, but the **behaviour now has an Android home**: re-triaged 2026-08-09 as **ADAPT** → Health Connect and **complete** on `feat/health-connect-foundation` (Phases 0–6). Design + phase plan in [`health-connect-integration.md`](health-connect-integration.md); tracked in the port queue above. This row stays here only for the HealthKit-specific parts (profile import can't fully port — Health Connect has no date-of-birth or biological-sex data type) |
| [#81](https://github.com/saksham2001/PulseLoopiOS/pull/81) `32dfbe3` | Automated contributor recognition (Action + script + README) | Repo governance; Android repo has its own |
| [#89](https://github.com/saksham2001/PulseLoopiOS/pull/89) `0a8ab4e` | iOS-26 Liquid Glass rendering correctness + Dynamic Type a11y | Glass is an iOS visual language (standing SKIP); portable reactivity bit folds into #88 |
| `89024c8` `21ff323` | Version 2.6.0 bump; local-LLM docs trim | iOS release metadata / docs (Android has its own `docs/local-llm-coach.md`) |
| `25e49fd` `577c5f3` `35d1aa7` `ee42b10` `b3697c0` `0f500fc` | Direct commits: docs/screenshots/tagline/YCBT-spec/Discord/jring-URLs | Docs |

---

## Session notes — 2026-08-08 CR remediation

Code review of PR #45 (`ios_sync_2026-08-08`) against the official Strava Android OAuth
documentation + runtime-correctness checks. 14 findings, 11 fixed:

### Showstoppers fixed
- **Strava: wrong auth endpoint** → switched from `/oauth/authorize` to `/oauth/mobile/authorize`
  (per Strava Android docs — mobile and web endpoints are explicitly different)
- **Strava: no OAuth redirect capture** → added intent-filter for `pulseloop://` in
  AndroidManifest, `onNewIntent()` handler + cold-start handler in `MainActivity` calling
  `exchangeCode()`, LaunchedEffect polling in `StravaSettingsScreen` to pick up stored tokens
- **Strava: hardcoded secrets burned** → moved `CLIENT_ID`/`CLIENT_SECRET` to `local.properties`
  → `BuildConfig` (gitignored, matching iOS `StravaSecrets.plist` pattern), added `isConfigured` gate
- **Data import not atomic** → wrapped entire nuke+insert flow in single `beginTransaction()/
  setTransactionSuccessful()/endTransaction()` block
- **`pollUntilDone` no-op** → implemented with retry loop polling `GET /api/v3/uploads/{id}`

### High issues fixed
- **Stacked AlertDialogs** (PrivacySettingsScreen) → 5 independent `if` blocks converted to
  single `when` chain, preventing simultaneous dialog stacking
- **WearableLogs roundtrip data loss** → added `categoryRaw`/`levelRaw` to `WearableLogDTO`;
  import uses DTO fields instead of hardcoded "CONNECTION"/"INFO"
- **`appVersion` hardcoded** → changed from `"android-unknown"` to `BuildConfig.VERSION_NAME`
- **Nutrition toggle creates fresh entity** → added `goalLoaded` guard; Switch disabled until
  goal loads from DB, `copy()` preserves existing fields for non-null case
- **Dead "Open Nutrition Log" button** → wired `onNavigateToNutrition` callback through
  `PulseLoopApp` routing

### Medium issues fixed
- **Dead imports** (`SleepScreen.kt`) → removed `SimpleDateFormat`, `Date`, `Locale`, `abs`
- **`STALE_DATA_WINDOW_MS` unused** → wired into `ensureFreshData()`: when data is older than
  1h, force connect+sync even if app is foregrounded (the `isAppForeground()` early-return is
  now `!dataIsStale && isAppForeground()`)
- **Redundant `deviceDao().clear()`** in `performUnpairAndReset` → removed (already covered
  by `nukeAllTables()`)
- **New `OkHttpClient` per call** → shared singleton with 30s timeouts in `StravaAuth`

### Not fixed (deferred)
- **RWfitDecoder checksum/CRC validation** — needs protocol-level verification against vendor
  app captures; not fixable without hardware or reference data
- **Nutrition toggle comment in review (#9)** — the review claimed `copy()` creates fresh entity
  with all defaults, but Kotlin `copy()` preserves existing fields. The null-goal guard added
  above is sufficient.

### Strava integration — architecture validation

Validated against official Strava docs at developers.strava.com/docs/authentication:

| Element | Android spec | Before fix | After fix |
|---------|-------------|------------|-----------|
| Auth endpoint | `/oauth/mobile/authorize` | `/oauth/authorize` | `/oauth/mobile/authorize` |
| Redirect URI | `pulseloop://` + intent-filter | `pulseloop://` no filter | `pulseloop://` + intent-filter |
| Token exchange | `POST /oauth/token` | `POST /oauth/token` | same (was correct) |
| Credentials | Per-developer `local.properties` | Hardcoded in source | `BuildConfig` from `local.properties` |
| State param | Optional, echoed back | Generated, never validated | Generated + validated (`b073dad`) |
| OkHttpClient | Shared singleton | New instance per call | Shared singleton |

---

## Session notes — 2026-08-09 cross-platform review

A second review pass on PR #45, this time diffing each ported item against the iOS source it came
from and validating Strava against the official Android OAuth docs. Everything below is fixed
(`8df67b1`, `8f81c40`); #130 was backed out separately.

### The recurring failure mode: wired-up-but-inert

Three items shipped as code with **no caller**, so they passed review and tests while doing nothing:

- **#98** `effectiveCalories` / `effectiveActiveCalories` — zero callers. The estimator computed and
  stored `estimatedActiveCalories` every sync and no screen ever read it. Now read by
  `TodayViewModel`.
- **#95** `RestingHRBaselineService` — zero callers, so `hrRestingBaseline` stayed null forever and
  the default `"auto"` HR-zone mode always took the no-baseline branch. The net effect of the port
  was to move everyone's "normal" band from 60–100 to 50–90 *without* the personalisation that
  justified moving it. Now called on sync completion.
- **#96** `food_products` / `FoodProductDao` / `CachedFoodProductEntity` — zero callers outside
  their own definitions. No Open Food Facts client and no barcode scanner were ported, so the table
  can never be populated. Left in place (the archive now round-trips it) but the ledger row is
  corrected: #96 is **ADAPT (subset)**, not PORT.

Worth adding to the port checklist: *grep for a caller before marking an item done.*

### Correctness bugs

| Item | Bug |
|---|---|
| #99 | `importFile` opened a raw framework transaction on `Dispatchers.Default`, then called suspend Room DAOs that hop to Room's query dispatcher — deadlocking on the write connection the suspended thread held. `db.withTransaction { }` fixes it, and is also what fires the invalidation tracker. |
| #98 | `deviceReportedCalories` was **inverted**: it returned the row's calories only for `source == "ring_history"` (the one case iOS excludes) and ignored real device values everywhere else. |
| #98 | Missing the workout term, the overlap accounting and the residual-steps term — so HR-covered minutes were paid for twice, and live-only days scored zero. |
| #98 | `recompute` inserted an `activity_daily` row when none existed, fabricating up to 7 phantom zero-step days per sync. |
| #94 | `STALE_DATA_WINDOW_MS` (1h) was evaluated only after the 3h early-return, so `dataIsStale` was always true — silently deleting the foreground guard and letting the coach worker open a second GATT client while the app held the link. |
| #99 | `wearableLogs` packed `"CATEGORY/LEVEL: message"` into `event` and the importer assigned it back to `message`, re-prefixing on every round-trip. |
| #99/#96 | `ActivityDailyDTO.estimatedActiveCalories` declared but never populated; `UserGoalDTO` dropped all five intake fields; `meal_entries`/`food_products` wiped on import but never restored. |
| #100 | OAuth state held in memory across a browser round-trip that can outlive the process; no `error=access_denied` handling; no granted-scope check; refresh "single-flight" that still burned the rotated token; no deauthorize on disconnect; `Reset App Data` left the Strava tokens on device. |
| #100 | TCX `<Id>` was epoch seconds (schema wants `xsd:dateTime`), no `<TriggerMethod>`, wall-clock `TotalTimeSeconds`, and an empty `<Track>` uploaded for workouts with no GPS and no HR instead of the manual-activity fallback. |
| #100 | `uploadAuto` had one caller (the manual button) while the UI claimed automatic upload, and would back-fill 20 historical workouts to a public feed on first connect. |
| #131 | Scrub indicator drawn inside the per-block loop (later bars painted over it) via an O(n²) `indexOf`; pill unclamped at the right edge; labels stacked for one frame. |

### Strava — validated against developers.strava.com/docs/authentication

| Element | Android spec | Status |
|---------|-------------|--------|
| Auth endpoint | `GET /oauth/mobile/authorize` via implicit `ACTION_VIEW` | correct |
| Redirect URI | custom scheme + intent-filter, `localhost` whitelisted | correct |
| Token exchange / refresh | `POST /oauth/token` | correct |
| `state` | optional, always echoed back | **was generated then dropped on process death** → persisted |
| `error=access_denied` | returned on decline | **was ignored** → handled |
| Granted `scope` | echoed; `activity:write` is optional for the user | **was unchecked** → verified |
| Refresh-token rotation | every exchange rotates it | **concurrent refreshes burned it** → re-read under lock |
| Deauthorize | `POST /oauth/deauthorize` (docs now prefer `/oauth/revoke`) | **was never called** → called on disconnect |

### Test coverage

iOS shipped ~1,400 lines of tests with #99/#98/#100; the Android port added none. This pass adds
`StravaTCXBuilderTest` (12) and `StravaAuthTest` (6) — every assertion in the TCX file fails against
the pre-fix builder. Suite: 794 → 812.

### Still open

- ~~**#94's actual feature**~~ **now ported in `9d43227`** (`CoachNotificationDataTrigger`
  bus subscriber + (dateKey,slotRaw) dedupe + stale-skip). It was an event-bus subscriber, not the
  window constant that had been mistaken for it.
- **#96 subset**: no OFF search, no barcode scan, no AI photo analysis, no coach `log_meal` tool.
- ~~**Pause intervals**~~ **now ported in `71f251e`**: `LiveWorkoutManager.pause/resume`
  write the `paused`/`resumed` (+ `gps_stopped`/`gps_started`) `activity_events` and
  `StravaUploader` reads them into `StravaTCXBuilder.pauseIntervals()`, so paused trackpoints drop.
  `totalPauseSeconds` was already honoured.

---

## RWfit (#130) — backed out of PR #45, 2026-08-09

**The Android port did not come from the vendor app.** Every wire-level constant was invented,
so none of it could ever have talked to a real ring. iOS `RWfitProtocol.swift` cites its source
file-by-file (`com.rw.revivalfit`, paths relative to `rwfit-official/sources/`); the same
decompile is at this repo's root as **`decompiled-rwfit-official/`** — use it, not iOS and not
guesswork (root `AGENTS.md` rule).

| | iOS / vendor app | Backed-out Android port |
|---|---|---|
| Service | `0000a00a-…` | `0000a00a-…` ✅ |
| **Write characteristic** | `0000b002-…` (`y5/a.java f19995b`) | `0000a002-…` ❌ |
| **Notify characteristic** | `0000b003-…` (`f19996c`) | `0000a003-…` ❌ |
| Legacy `0x7E` frame | `7E 01 cmd flags dataLen serHi serLo xor <payload>` (`x5/d.java`) | `7E len cmd <payload> xor` ❌ |
| deviceInfo / battery / setTime | `0x00` / `0x01` / `0x21` | `0x01` / `0x02` / `0x03` ❌ |
| History | `0xA0` manifest + `0xA1`–`0xA7` per-stream | invented `0x10` / `0x11` ❌ |
| Unbind | `0x44` (`h0.java:319`) | `0xFF` ❌ |
| `0xFE`/`0xFF` ACK handshake | mandatory | absent ❌ |
| JieLi addressing | `{cmd, key, keyFlag}` triples (`y5/c.java`) | always `key=0, keyFlag=0` ❌ |
| Framing selection | post-connect, from sibling `AE00` / Telink OTA / PixArt `FF00` services (`r5/b.java:703-727`) | hardcoded legacy; `useAbProtocol` never set true ❌ |
| Recognition | `A00A` advertisement + manufacturer prefixes `d6050200`/`d6054154`/`d6060200`; **no name matching, on purpose** | `name.startsWith("RW")` ❌ |
| Capabilities | baseline set + `bitmapGatedCapabilities` (no manual-measure on a legacy link) | all 13 granted unconditionally ❌ |

Logic bugs found in the same pass, independent of the vendor mismatch:

- `decodeStress`: `p[0].toInt() and 0xFF.coerceIn(0, 100)` — precedence makes this `p[0] and 0x64`,
  a garbage bitmask rather than a clamp.
- `decodeSleep`: computes `totalMin`/`deep`, discards both, returns `stages = emptyList()`.
- `decodeRaw`'s `else` branch emits a bogus `Status` event for every unknown frame.
- `RWfitSyncEngine`: no time sync, never calls `requestHistory()`, empty `handle()` — nothing
  would ever pull history.
- `0xAB` deframing treats the whole buffer as exactly one frame (`payloadLen = buffer.size - 6`,
  then `buffer.clear()`), with no length field.
- `RWfitDriver` holds an encoder whose `setProtocol()` result is discarded; `RWfitSyncEngine`
  builds a second, independent one.

**What was removed** (`ios_sync_2026-08-08`): the six `RWfit*.kt` files, `RingDeviceType.RWFIT`,
`WearableModel.RWFIT` + its catalog entry, the `RWfitCoordinator` registration in `RingBLEClient`,
the `DeviceHeroCard` fallback arm, and the `PairingMatchingTest` registered-type entry. The
gratuitously-deleted CRP ordering comment in `RingBLEClient` was restored.

**Where the work lives:** `feat/rwfit-ring-family` (bookmarked at `b073dad`) is the archive of the
backed-out code. The rebuild is `feat/rwfit-vendor-rebuild`, described next.

---

## RWfit (#130) — rebuilt from the vendor app, 2026-08-09

Branch `feat/rwfit-vendor-rebuild`, on top of the remediated `ios_sync_2026-08-08`. Every constant
is cited to the vendor file it came from. **Every claim iOS's `RWfitProtocol.swift` makes was
re-derived from the decompile rather than trusted** — and it checks out, with one exception noted
below.

### What was verified, and what iOS's summary didn't carry

| Source | Fact |
|---|---|
| `y5/a.java` | service `a00a`, write `b002`, notify `b003`; discriminators `ae00` / `ff00` / Telink `…1912` |
| `r5/b.java:700-727` | framing chosen **post-connect** from sibling services — never from the advertisement |
| `x5/d.java` | legacy header `7E 01 cmd flags dataLen serHi serLo xor`; XOR over payload only; serials 1…65535 wrapping; 12-byte multi-packet variant; **ack-before-parse** ordering |
| `x5/c.java`, `r5/b.java:386-476` | JieLi header `AB flag lenHi lenLo crcHi crcLo`; CRC-16/ARC **big-endian**; length *and* CRC cover the `{cmd,key,keyFlag}` triple opening the body; flag `0x11` = ACK; the `06/09` ACK carries a trailing `0x00` |
| `y5/c.java` | the full triple table and `05`-group data types |
| `x5/b.java` + senders | command ids — and **battery percent is payload byte 2**, not byte 0 |
| `p.java u()` vs `v()` | legacy `setTime` sends the full 4-digit year BE; JieLi sends `year − 2000`. Not a shared encoder. |
| `x5/b.java w0/r0/s0/u0` | HR/SpO2/BP/temp share `[dayTs u32][itemCount u16]` + fixed items; temperature is offset-encoded, **°C = (raw + 200) / 10** |
| `x5/b.java C0/A0` | steps has a 15-byte day header, sleep a 16-byte one with 2-byte `[minutes][stage]` runs |
| `s1.java:1636-1645` | sleep stage types **0 awake, 1 light, 2 deep, 3 REM**, from the vendor's own aggregation |
| `r5/d.java c()` | four raw-advertisement signatures; a non-empty name is required but **never matched on** |

### One iOS error found

iOS records the JieLi unbind triple as `{0x03, 0x01, 0x30}`. The vendor's table (`y5/c.java`) has no
such entry — the only other group-3 `0x20` triple is `{0x03, 0x02, 0x20}`. Left as
`JieLi.UNBIND_UNCONFIRMED` and **not sent**: guessing inside the bind group risks re-binding or
factory-resetting someone's ring. Worth an upstream issue on PulseLoopiOS.

### Deliberate quirk replication

The ring stamps history timestamps as local wall-clock pretending to be UTC, and the vendor corrects
them by subtracting the zone's raw offset **plus a flat hour whenever the zone observes DST at all**
— `useDaylightTime()`, not `inDaylightTime(date)`. That is an hour out for half the year, and it is
replicated exactly: matching it keeps our decode aligned with what the ring and the vendor app agree
on, whereas "fixing" it would put us an hour off theirs.

### Scope

- **Legacy `0x7E`: complete.** Framing, serials, XOR, the `0xFE`/`0xFF` handshake, multi-packet
  reassembly, all six history streams, battery, manifest-gated cascade.
- **JieLi `0xAB`: framing and history payloads complete (updated 2026-08-22).** Handshake,
  battery, time sync and the ACK discipline work; the `05`-group history bodies are now decoded
  per-type from the vendor parsers (`RWfitJLHistory.kt`; layouts in `x5/b.java`
  `a0`/`V`/`T`/`Z`/`U`/`S`/`W`/`Y`/`R`, each cited), and `RWfitSyncEngine` fires the whole ported
  catalog once per connection as bare `{5, type, 0x10}` triples — no payload, the vendor's own
  request shape (`y.java:345-537`, `TRingHeartRateStatisticsActivity.java:545`). Remaining gaps:
  sport `{5,14,16}` (`Q`), Muslim count `{5,23,16}` (`X`) and the other non-metric `05` keys (the
  driver still logs those), and the `{5,x,0x30}` delete variants — which have **no vendor parser**
  in `x5/b.java` at all and are never sent here. **Correction (2026-10-07):** "no parser" is not
  "not sent" — the vendor *does* send a delete after every non-empty result, sleep included
  (`com/example/test/presenter/main/i.java:45` sends `{5, 9, 48}` after blood-oxygen; also
  `blesdk/service/t.java:63`, `w.java:98`). It has no parser because the ring's reply carries
  nothing to read. A one-shot `0x10` per stream with no delete therefore likely only ever sees the
  first page. See the 2026-10-07 triage, item 7.
- **Feature bitmap not decoded** (`x5/b.java i()` → `SupportMenuBean`), so `bitmapGatedCapabilities`
  is declared but nothing grants from it yet. Manual/realtime measurement and the per-SKU sensors
  stay ungranted rather than being handed out unconditionally — the vendor has no legacy on-demand
  measurement command at all, so a Measure button on a `0x7E` link could only time out.
- **Step intraday buckets not emitted**: the per-item `index` doesn't pin a wall-clock bucket
  without the ring's bucket width, which the vendor never states. Day totals only.

### Testing

Unit tests across `RWfitCodecTest` (20), `RWfitDecoderTest` (17), `RWfitJLHistoryTest` (17) and
`RWfitDriverTest` (21), asserting vendor byte layouts rather than the implementation. The 2026-08-22
JieLi payload port added `RWfitJLHistoryTest` and replaced the old "JieLi does not request history"
driver test with the burst/once-per-connection/reply-decode set; parent re-ran the full suite after
landing: **1191 tests, 0 failures** (was 1170).

**No hardware validation.** Nothing here has talked to a real RWfit ring. Say so on the PR.

---

## Android-originated fixes (2026-07-06 review pass) — upstream candidates for iOS

A post-port code review of the sync-triage branch found and fixed the issues below on
Android. Several trace back to logic ported 1:1 from iOS, so the same bugs likely exist
upstream — each entry says what changed here and whether iOS should look at it.

**Likely applies to iOS — please check:**

- **Demo seed can destroy real data.** Seeded sleep nights reused the sync engine's
  `"sleep-<wakingDay>"` session ids (ported from SeedData.swift), so a reseed silently
  overwrote up to 30 days of real synced sleep, and the demo clear wiped the sleep tables
  wholesale. Android now keys demo nights under their own `"demo-sleep-<day>"` ids with a new
  `sourceRaw` column on sleep sessions ("ring"/"demo", Room v6→v7), skips days that hold a
  synced session, and seeds/clears only demo-tagged rows. If SeedData.swift shares session
  ids with SleepService's, the Simulator/demo path has the same hazard.
- **Demo device row absorbed a real ring's identity.** All device writes went through
  `current()` (newest `updatedAt` wins), so after a seed the demo device row was the write
  target for a real ring's connect/battery/identity events — and "Clear Demo Data" then
  deleted the paired ring's only row. Android now ranks a real ring above the demo row in
  `current()` and routes ring event handlers through a `currentReal()` that excludes the demo
  row. Worth checking how the iOS demo device interacts with SwiftData's device fetch.
- **Stale sleep stage blocks corrupt re-keyed sessions.** The waking-day re-keying (iOS #15)
  collides with blocks stored under the old start-of-day ids: a rebuilt session's id can match
  a *different* night's legacy blocks, and the stitch-by-startAt merge then produces ~25-hour
  sessions with garbage scores. Android clears `sleep_stage_blocks` together with
  `sleep_sessions` on every connect. If iOS's #15 migration didn't also migrate/purge stage
  blocks keyed by the old grouping, the same corruption can appear there.
- **Activity history slices were collapsed to hour granularity.** The 0x43 decoder mapped the
  quarter-of-day slot index to `hour = idx/4, minute 0`, so up to four 15-minute slices shared
  one bucket key and vanished from day totals (permanent undercount for past days, which have
  no live-total ratchet). Android now decodes true 15-minute slice starts
  (`hour = idx/4, minute = (idx%4)*15`). Check whether ActivityService's bucket keying (iOS
  #17) does the same collapse.
- **Connect handshake overrode ring-side measurement settings.** With no saved measurement
  config (every fresh install/upgrade), the startup wrote ALL-ON defaults — 5-minute all-day
  HR and temperature ON — over whatever the user had configured in the official Colmi app.
  Android now *reads* the ring's auto-HR (`0x16`) and temperature prefs on first connect,
  seeds the persisted config from the replies, and only writes when the ring reports all-day
  HR disabled (keeping the #17 fix: HR history needs it on) — using the ring's own interval.
  iOS #19 pushes its defaults the same way and could adopt the read-then-seed handshake.
- **`reasoning.effort` was sent unconditionally → OpenAI 400s.** The provider store's
  null-means-omit contract was lost at the settings boundary (null coalesced to "medium"),
  so non-reasoning models (gpt-4o, gpt-4o-mini — both in the preset list) rejected every
  coach turn. Android made the setting nullable end to end, added a "Model decides (default)"
  option, and omits the `reasoning` key when unset; summaries now send the user's effort too
  (they silently dropped it, diverging from CoachSummaryGenerator.swift). Check what iOS's
  default effort is for the OpenAI provider with non-reasoning presets.
- **A failed model resolve erased the stored exact model.** `DeviceIdentified` with a null
  `wearableModelID` (re-pair with the carousel on the wrong family) overwrote a previously
  stamped exact model, and the last-model pref was cleared with it — Settings reverted to the
  generic family label. Android now falls back to the stored value on null (DB side) and
  retains the pref when the previous model's family matches the connected device (BLE side).
  iOS #49's resolve has the same null path; check its persistence behavior.
- **Finishing a paused workout counts the trailing pause as active time (fixed on Android
  2026-07-20, `dc1513b`).** iOS's `totalPauseSeconds` only advances at *resume*
  (`ActivityRecorderService.resume`), so finishing from a paused state leaves the pause→finish
  span in the active duration, inflating duration/active-minutes/calories. Android's `finish()`
  now banks that span (`pauseCarry`) before recomputing — deliberate divergence from iOS.
- **An OpenRouter slug can leak into MiniMax requests (spotted in the PR #28 review, unfixed on
  both).** iOS's `CoachSettings.minimaxModel` is computed over the single shared `model` string
  (`CoachSettings.swift:202-205`), so a slug set for another provider reaches MiniMax. Android
  persists a dedicated per-provider field and is not affected; no Android change needed.

**Android-only (platform-specific, no iOS action expected):**

- `referenceNightLocal` computed "last night" as a fixed −24 h instead of calendar-aware
  `minusDays(1)`, missing the stored day key for up to 4 hours after each DST transition
  (iOS uses `Calendar`, which is already DST-correct).
- Gauge renderers recovered readings by parsing the locale-formatted display string
  (`toDoubleOrNull()` fails on comma-decimal locales the moment mmol/L glucose becomes
  settable); the raw value now travels as `latestValue` on the card state and widget payload.
  iOS passes numerics natively, but the widget-snapshot payload gained a field — mirror it if
  the snapshot schema is ever shared.
- Cleanups: orphaned `SimpleDualLineChart`/`ThresholdBar`/`MetricTile` composables removed;
  zone/accent hexes single-sourced into `PulseColors` (they were triplicated across
  `ZonePalette`/`MetricColors`/`PulseColors`, mirroring their AppTheme.swift home).

---

## Intentional divergences (do not "fix")

**Android-only — keep:**
- Debug/diagnostics export (DiagnosticsExporter, logcat capture, redaction)
- Personal info settings for blood-sugar calculation
- BLE handling differences (Android BLE stack requires different connection/retry strategy)

**iOS-only — not expected on Android:**
- Live Activities (lock-screen workout UI)
- Apple on-device coach (Apple Intelligence)

> HealthKit-adjacent export is **no longer** an iOS-only divergence: its behaviour is ported to
> Android via Health Connect (the #80 port-queue row; `health-connect-integration.md`). HealthKit
> itself (and profile *import* — Health Connect has no DOB/sex type) remains iOS-only.
