# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7A: TARGETED SECURITY CORRECTIONS

**Audit & Correction Date (UTC):** 2026-12-16T11:30:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY TARGETED SECURITY CORRECTIONS (NO SOURCE CODE, TESTS, RULES, INDEXES, GRADLE, CONFIG, BACKUPS, BILLING, IAM, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Reviewed Baseline:** `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`, `SHA-256: 9deb29b48034aed7a00e8f4fdfc87a34d005fabd6a26b3b77c08e68fbf289764`)  
**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore DB `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*  

---

## Executive Summary & Findings Scorecard

An independent security review of `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` identified **four concrete architectural/operational defects (`FAIL` in Step 7)** across failure recovery bounds, KO dispute vs. disconnect timing precedence, adversarial epoch/concurrency test specificity, and rollback safety — plus tightened the **6-stage Gate A/B/C authorization checklist**. All corrections below supersede conflicting prose in Step 7 while preserving **Option 6B**, zero current-HP inference, fair dispute attribution, the R2/R3 boundary, and the 16-file (+1 optional) backup scope.

| # | Reviewed Area in Step 7 | Step 7 Baseline Verdict | Step 7A Correction Status | Root Security Defect & Mandatory Correction |
|---|---|---|---|---|
| **1** | **Cloud Tasks Failure Recovery & Maximum Delay Bounds** | **`FAIL`** *(Unbounded 5–6+ min fallback; dual-write crash window; misleading `1.2s`/`6s` framing)* | **`PASS` *(Spec Corrected)*** / **`PARTIAL` *(No Native Local Cloud Task Delay Emulator)*** | Separated 4 distinct execution/failure paths; rejected slow Eventarc outbox (`+1–4s` hop) in favor of persisted `matches/{matchId}` deadline state + fast inline enqueue retry + `1-minute` Cloud Scheduler reaper (`aboSweepOverdueDeadlines`); capped worst-case dual-offline failure bound at **`<= 90s`** *(previously `5–6+ min`)* and explicitly forbade claiming guaranteed `1.2s`/`6s` resolution. Added Cloud Monitoring alerting. |
| **2** | **KO Dispute (`6.0s`) vs. Disconnect (`12.5s`/`18.5s`) Precedence** | **`FAIL`** *(CRITICAL Timing Bug in Step 7 `§3A`: `6.0s` dispute expires BEFORE `12.5s` disconnect!)* | **`PASS` *(Fixed & Locked)*** | Fixed fatal timing race where a player crashing/force-quitting right at KO caused `aboResolveKoDisputeTask` at `T + 6.0s` (`6.7s < 12.5s`) to settle `'disputed'` (`0` Elo/rewards) instead of `'disconnect'`. Now `'disputed'` at `6.0s` requires **post-claim opponent activity** (`ALIVE` ack or heartbeat `>= disputeStartedAt + 1.5s`); silent respondents defer deterministically to `effectiveOppSeenMs + 12.5s / 18.5s`. Locked 6-scenario table & TX priority order. |
| **3** | **Session Epoch & Reconnect Race Adversarial Test Matrix** | **`PARTIAL` / `FAIL`** *(Missing formal 7-case concurrency & stale-epoch test matrix)* | **`PASS` *(Matrix Locked)*** | Specified exact preconditions, TX serialization order, Firestore rules rejections, observer gates, and idempotency guarantees for all **7** required adversarial scenarios (simultaneous dual-device reconnect, zombie old-epoch writes, out-of-order frames, reconnect during pending KO, reconnect post-settlement, heartbeat-vs-disconnect race, and KO task-vs-reaper race). |
| **4** | **Safe Rollback Corrections & Backward Compatibility** | **`FAIL`** *(Overstated `"instant"` Rules rollback; omitted `p*Epoch` Stage 4/rollback compatibility trap; omitted index build/Cloud Tasks drain delays)* | **`PASS` *(Safe Procedure Locked)*** | Separated 5 distinct rollback layers (Local Restore, Local Emulator, Firestore Rules, Firestore Indexes, Cloud Functions). Removed `"instant"`/`"automatic"` claims; discovered and fixed `p*Epoch` vs R1 `hasOnly(...)` rule incompatibility via `enforceEpochInSync` rollout toggle; enforced explicit cloud deployment authorization and strict `com.sogo.chatandmeet` isolation. |
| **5** | **Final Gate A Authorization Checklist** | **`PARTIAL`** *(Merged backup/implementation/test sign-offs)* | **`PASS` *(Gated Checklist Locked)*** / **`BLOCKED` *(Next Step Requires Owner Sign-Off)*** | Split cleanly into **6 distinct authorization/verification checkpoints**: (1) Documentation Complete (`PASS`), (2) Backup Creation Authorized (`BLOCKED`), (3) Local Implementation Authorized (`BLOCKED`), (4) Local Tests Passed (`BLOCKED`), (5) Cloud Deployment Authorized (`BLOCKED`), (6) Production Release Authorized (`BLOCKED`). |

---

## 1. Finding 1 — Cloud Tasks Failure Recovery, Outbox Evaluation, Latency Bounds, & Alerting

**Step 7 Audit Verdict:** **`FAIL`** *(in Step 7 `§3A`)* -> **Corrected Specification Verdict:** **`PASS`** *(Architecture)* / **`PARTIAL`** *(Local Emulator Testing Cannot Auto-Dispatch Cloud Task Timers)*

### 1.1 Explicit Separation of the 4 Execution & Failure Regimes
Step 7 `§3A` grouped Cloud Tasks and the 5-minute reaper under `"1.2s / 6s deadlines"` without clearly exposing worst-case recovery latency when tasks fail to enqueue or dispatch. **Never claim a hard `1.2s` or `6.0s` settlement SLA.** Actual latency depends strictly on which regime occurs:

| Regime | Trigger Path | Expected Observed Resolution Delay | Governing Mechanism |
|---|---|---|---|
| **Regime 1: Normal Cloud Tasks Execution** | `aboReportRoundKo` commits `syncDeadlineAt` (`+1.2s`) or `disputeDeadlineAt` (`+6.0s`), enqueues named task, Cloud Tasks dispatches HTTP to `aboResolveKoSyncTask` / `aboResolveKoDisputeTask` | **Target `~1.5s–4.0s`** (KO sync) / **`~6.5s–9.0s`** (dispute) *(includes queue jitter + Node 22 cold start unless `minInstances >= 1`)* | Cloud Tasks HTTP schedule + regional Cloud Run worker (`onTaskDispatched`). **Not guaranteed SLA.** |
| **Regime 2: Post-Commit Task Enqueue Failure** *(Dual-Write Crash / Cloud Tasks 503)* | `db.runTransaction` commits deadline in `matches/{matchId}`, then `.createTask()` fails (`503`, quota, timeout, instance crash) | **If 1 player remains online:** **`~2.5s–10s`** (next `aboHeartbeat` piggyback sweep).<br>**If BOTH players close app:** **Wait up to scheduled reaper bound (`<= 75s–90s`)**. | Inline retry inside `aboReportRoundKo` (1 fast retry at `250ms`), durable `nextDeadlineAt` on `matches/{matchId}`, piggyback sweep, and 1-minute scheduler reaper. |
| **Regime 3: Task Dispatch Failure & Exhausted Retries** | Cloud Task is created, worker returns `5xx` / times out across all retries (`maxAttempts = 5`, `maxRetryDuration = 60s`), task permanently dropped | **If 1 player online:** **`~2.5s–10s`** piggyback.<br>**If BOTH offline:** Up to **`60s` retry window + next reaper sweep (`<= 90s` total)**. | Queue `retryConfig` (`1s -> 2s -> 4s -> 8s -> 10s`, capped `60s`) + persisted `nextDeadlineAt` in Firestore. |
| **Regime 4: Scheduled Reaper Recovery (`aboSweepOverdueDeadlines`)** | Cloud Scheduler cron invokes reaper to sweep `status == 'active' && nextDeadlineAt <= now` | **Step 7 (`5-minute` cron):** Up to **`5–6+ minutes`**.<br>**Step 7A Corrected (`1-minute` cron):** **`~15s` to `<= 75s–90s` max** *(unless >100 backlog pages accumulate)*. | Step 7A tightens scheduler frequency from `*/5` to **`every 1 minutes`** (`limit(100)` loop inside a `45s` budget). |

### 1.2 Why Step 7's `5-Minute` Reaper & Missing Outbox Check Were Unsafe — And Why a Self-Contained Match Deadline Beats an Eventarc Outbox
1. **Why `5-Minute` Cron Was Replaced by `1-Minute` Cron:** Under a 5-minute cron, a single Cloud Tasks API hiccup when both players kill the app leaves `presence/{uid}.status = 'in_battle'` stranded for up to **`6 minutes`**, breaking post-match UX and battle history. Tightening `aboSweepOverdueDeadlines` to **`every 1 minutes`** cuts worst-case orphaned recovery by **~75% (`<= 75s–90s`)** within Cloud Scheduler's free tier (3 jobs/project). *(Note: Do NOT run sub-minute tight polling loops; 1 minute is Cloud Scheduler's native minimum cron interval.)*
2. **Evaluation — Separate Transactional Outbox (`/taskOutbox/{taskId}`) vs. Self-Contained `matches/{matchId}` Deadline State:**
   - **Option A — Separate `/taskOutbox/{id}` Collection + Eventarc `onDocumentCreated`:** Writing to `/taskOutbox` inside the same Firestore TX guarantees atomic persistence even if the HTTP caller dies immediately, and Eventarc triggers enqueueing asynchronously. **HOWEVER, it fails R2 latency needs:** Firebase 2nd Gen Eventarc `onDocumentCreated` has **`1.0s–4.5s` delivery/cold-start overhead** *before* Cloud Tasks is even enqueued — making it slower than the entire `1.2s` KO sync window! And if Eventarc experiences a hiccup, a reaper is *still* mandatory.
   - **Option B — Selected Step 7A Design (`matches/{matchId}` as Self-Contained Durable State + Inline Enqueue + 1-Minute Reaper):**
     1. Inside `aboReportRoundKo` TX: persist `koClaims.syncDeadlineAt` / `disputeDeadlineAt`, `nextDeadlineAt`, and `koClaims.dispatchStatus = 'PENDING_ENQUEUE'`.
     2. Immediately after TX commit: attempt `.enqueue()` once + 1 quick retry (`250ms` backoff on transient gRPC error). On success, best-effort non-TX update `koClaims.dispatchStatus = 'ENQUEUED'` (if this status update fails, harmless). On exhausted inline failure, best-effort set `koClaims.dispatchStatus = 'ENQUEUE_FAILED'` and emit **ERROR** structured log `ABO_TASK_ENQUEUE_FAILED`.
     3. **Why no separate Eventarc outbox is required:** Because **`matches/{matchId}` ITSELF holds `nextDeadlineAt`**, ANY client `aboHeartbeat` (`2.5s`), `aboGetActiveMatch`, `aboAcquireMatchSessionEpoch`, OR the `1-minute` `aboSweepOverdueDeadlines` reaper queries/checks `nextDeadlineAt <= now` directly and settles the match authoritatively—giving atomic outbox durability **without** adding Eventarc's `+1–4.5s` scheduling tax to the `1.2s` critical path!

### 1.3 Retry Policy, Monitoring, & Alerting (Required Gate B Ops Controls)
- **Cloud Tasks Retry Policy (`abo-ko-sync` & `abo-ko-dispute` queues in `<DB_REGION>`):**
  - `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetryDuration: "60s"`, `maxConcurrentDispatches: 50`.
  - Worker returns HTTP `200 OK` on **all non-retryable terminal/stale conditions** (`status !== 'active'`, `koEpoch` mismatch, already cleared) so stale tasks never trigger retry storms.
- **Cloud Logging & Cloud Monitoring Alerts (Scoped to `codebase: "animal-battle"`):**
  1. `ABO_TASK_ENQUEUE_FAILED`: Alert if `>= 1` failure in `5m` (`warning`) or `>= 5` failures in `5m` (`page/critical`).
  2. `ABO_TASK_DISPATCH_EXHAUSTED` *(worker final attempt or HTTP 5xx rate > 2%)*: Alert immediately.
  3. `ABO_REAPER_SETTLED_OVERDUE` *(logged with `overdueLagMs = now - nextDeadlineAt` whenever `aboSweepOverdueDeadlines` resolves a match)*: Alert if `>= 1` match has `overdueLagMs > 30_000` (proves Cloud Tasks degraded silently and reaper caught it!).

---

## 2. Finding 2 — KO Dispute (`6.0s`) vs. Disconnect (`12.5s` / `18.5s`) Precedence Resolution

**Step 7 Audit Verdict:** **`FAIL`** *(CRITICAL Timing Defect in Step 7 `§3A`)* -> **Corrected Specification Verdict:** **`PASS`** *(Unambiguous State Machine Locked)*

### 2.1 The Exact Timing Conflict Found in Step 7
In Step 7 `§3A`:
- Disconnect thresholds are **`12,500ms`** (when opponent was ready, `p1Ready && p2Ready`) and **`18,500ms`** (when `!oppReady` pre-fight).
- Yet `aboReportRoundKo('OPPONENT_KO_CLAIMED')` set `disputeDeadlineAt = disputeStartedAt + 6,000ms` (`6.0s`).
- **Concrete Failure Scenario:** P1 hits a valid KO against P2 at `T = 100.0s` (P2 last seen `T = 99.5s`). P2 **rage-quits / force-closes the app immediately at `T = 100.0s`** without sending `SELF_KO`. P1 submits `OPPONENT_KO_CLAIMED` at `T = 100.2s`. At `T = 106.2s`, `aboResolveKoDisputeTask` runs: `now - p2LastSeenAt = 6.7s < 12.5s`. Because Step 7 only checked `>= 12.5s` disconnect and otherwise settled `'disputed'` at `6.0s`, **every genuine rage-quit / app-kill right at KO resolved as `'disputed'` (`0` coins, `0` XP, `0` Elo)** instead of `'disconnect'`, rewarding crash-quits cleanly!

### 2.2 Step 7A Solution: Connected Proof Before `'disputed'` vs. Silence Escalation to Disconnect Cutoff
A match **MUST NEVER** settle `'disputed'` merely because a `6.0s` clock expired while the respondent was completely silent (`< applicableDisconnectThreshold`). Two distinct cases govern `[T_claim, T_claim + 6.0s]`:

1. **Active Respondent (`POST_CLAIM_ACTIVE`):** Respondent explicitly submits `OPPONENT_KO_CLAIMED` / `ALIVE` after `disputeStartedAt` **OR** sends a post-claim heartbeat (`effectiveOppSeenMs >= disputeStartedAtMs + 1_500ms`, proving respondent is genuinely alive and connected >1.5s *after* the KO was claimed!). At `>= 6.0s`, this is a verified live client divergence -> **`finishReason = 'disputed'`**.
2. **Silent Respondent (`NO_POST_CLAIM_ACTIVITY`):** Respondent sent NO `ALIVE` / `SELF_KO` claim and `effectiveOppSeenMs < disputeStartedAtMs + 1_500ms` when the `6.0s` task runs. At `T + 6.0s`, the server **DOES NOT settle `'disputed'`!** Instead, inside the same transaction, the server transitions `koClaims.phase = 'AWAITING_DISCONNECT_OR_ACK'`, sets `nextDeadlineAt = Timestamp.fromMillis(effectiveOppSeenMs + applicableDisconnectThresholdMs)`, and schedules `aboResolveKoDisputeTask` for that exact `effectiveOppSeenMs + 12.5s` (or `+ 18.5s`) timestamp!
   - If respondent stays silent until `12.5s` / `18.5s` -> **`finishReason = 'disconnect'`, `winnerUid = claimantUid`**!
   - If respondent wakes up/reconnects before `12.5s` / `18.5s` (`aboHeartbeat` / `aboAcquireMatchSessionEpoch` / `aboReportRoundKo`): client observer sees `OPPONENT_KO_CLAIMED` in `koClaims`, automatically checks local fighter HP (`hp <= 0` -> emits `SELF_KO`, converting immediately to decisive KO win; `hp > 0` -> emits `ALIVE`, triggering `disputeDeadlineAt = max(disputeDeadlineAt, now + 1500ms)` -> `'disputed'`).

### 2.3 Unambiguous 6-Scenario KO / Dispute / Disconnect / Timeout Decision Table

Define per-slot **Authoritative Last-Seen Timestamp** (server `Timestamp.now()` clock ONLY):
- `effectiveP1SeenMs = Math.max(match.p1LastSeenAt.toMillis(), match.joinedAt?.toMillis() ?? 0)`
- `effectiveP2SeenMs = Math.max(match.p2LastSeenAt.toMillis(), match.joinedAt?.toMillis() ?? 0)`
- `thresh(slot) = (match.p1Ready && match.p2Ready) ? 12_500 : 18_500`
- `postClaimActive(oppSlot) = (koClaims[oppSlot + 'Claim'] === 'ALIVE') || (effectiveOppSeenMs >= disputeStartedAtMs + 1_500)`

| # | Scenario | Conditions Checked Inside TX (`serverNowMs`) | Exact Server Resolution | Match Score / `winnerUid` / Rewards & Elo |
|---|---|---|---|---|
| **1** | **Opponent genuinely disconnected BEFORE KO claim** | Claimant submits `OPPONENT_KO_CLAIMED` (or any check runs) AND `(serverNowMs - effectiveOppSeenMs) >= thresh(opp)` while claimant is active (`< thresh(caller)`) | Settle **`finishReason = 'disconnect'`** immediately (**Disconnect Priority #4 beats creating a dispute**) | Existing scores preserved or winner `p*RoundWins = 2`; `winnerUid = claimantUid`; standard Ranked Elo + coins/XP *(or `0/0/0` if `< 12_000ms` post-`countdownStartedAt`)* |
| **2** | **Opponent disconnects immediately AFTER KO claim** | At `T_claim`: silence `< thresh(opp)`, `disputeStartedAt` set (`+6s`). At `T + 6s`: `!postClaimActive(opp)` AND `serverNowMs - effectiveOppSeenMs < thresh(opp)`. Defer to `disconnectTargetMs = effectiveOppSeenMs + thresh(opp)`. At `disconnectTargetMs`: still no heartbeat/claim. | **Phase A (`T + 6s`):** Defer (no `'disputed'`), reschedule task to `disconnectTargetMs`.<br>**Phase B (`>= disconnectTargetMs`):** Settle **`finishReason = 'disconnect'`**! | `winnerUid = claimantUid`; standard `disconnect` rewards/Elo *(respecting `< 12s` Ranked guard)*. **Never misclassified as `'disputed'`.** |
| **3** | **Opponent remains connected and disputes KO** | Opponent sends `ALIVE` **OR** heartbeats/syncs `>= disputeStartedAtMs + 1_500ms` (`postClaimActive(opp) == true`), stays active (`< thresh(opp)`), and `serverNowMs >= disputeDeadlineAtMs` (`>= 6.0s`) without `SELF_KO` | Settle **`finishReason = 'disputed'`**, `lastRoundOutcome = null` | `winnerUid = null`; **`0` coins, `0` XP, `0` Elo**; logs forensic `/anticheatFlags/{matchId}` + non-punitive attribution metrics (§3D Step 7). |
| **4** | **Both players report KO** | **4a:** `SELF_KO` + `SELF_KO` (same `roundNumber`)<br>**4b:** `SELF_KO` + `OPPONENT_KO_CLAIMED`<br>**4c:** `OPPONENT_KO_CLAIMED` + `OPPONENT_KO_CLAIMED` | **4a:** Immediate **Double KO** (`Tied Round`, `+0/+0`) via `transitionRoundOrSettleTx`<br>**4b:** Immediate **Decisive KO** (`+1` to `OPPONENT_KO_CLAIMED` player)<br>**4c:** Immediate **`finishReason = 'disputed'`** (`MUTUAL_VICTORY_CLAIM`) | **4a:** Round advances or R3 score/draw rules apply.<br>**4b:** Round advances or match won.<br>**4c:** `winnerUid = null`, `0 C / 0 XP / 0 Elo`, forensic log. |
| **5** | **Both players disconnect** | `(serverNowMs - effectiveP1SeenMs) >= thresh(p1)` **AND** `(serverNowMs - effectiveP2SeenMs) >= thresh(p2)` *(detected by `aboSweepOverdueDeadlines` or late TX)* | Settle **`finishReason = 'draw'`, `lastRoundOutcome = 'dual_disconnect'` (`bothDisconnected = true`)** | `winnerUid = null`, `wins += 0, losses += 0`, **`0` coins, `0` XP, `0` Elo** *(explicit zero-reward override when both abandon/crash)*. |
| **6** | **`time_over` occurs while KO resolution is pending** | `serverNowMs >= roundAnchorMs + roundTimeOverFloorMs` (`305s` R1, `303.05s` R2/R3) while `koClaims != null`:<br>**6a:** `koClaims` has verified `SELF_KO` (single `syncDeadlineAt` expired or mutual)<br>**6b:** `OPPONENT_KO_CLAIMED` open (`disputeStartedAt != null`) | **6a:** **Pending verified `SELF_KO` takes precedence over `time_over`** — settle KO cleanly.<br>**6b:** If `aboClaimTimeOver` arrives while `OPPONENT_KO_CLAIMED` is within its dispute/disconnect window, return `{ status: 'ko_resolution_pending', retryAfterMs }`! Once dispute/disconnect window finishes (`disconnect` vs `disputed`), that terminal result locks match (`time_over` cannot let spoofed HP bypass a live dispute, nor stall forever beyond `18.5s`). | Prevents both losing-HP timeout theft AND `299s` dispute stalls; `OPPONENT_KO_CLAIMED` spamming at `299s` increments claimant's `/anticheatFlags` dispute attribution cleanly. |

### 2.4 Authoritative Timestamp Source & Exact Transaction Evaluation Order
- **Timestamp Authority:** Exclusively **`const serverNow = Timestamp.now()`** computed inside Cloud Functions `db.runTransaction(...)` compared against **server-written** `FieldValue.serverTimestamp()` fields (`joinedAt`, `countdownStartedAt`, `round2StartedAt`, `round3StartedAt`, `p1LastSeenAt`, `p2LastSeenAt`, `koClaims.disputeStartedAt`, `koClaims.syncDeadlineAt`, `koClaims.disputeDeadlineAt`). Client clocks are 100% ignored.
- **Exact Mandatory Evaluation Order Inside Every Lifecycle/Task/Reaper Transaction:**
  1. **Terminal Guard:** If `status !== 'active' || settledAt != null` -> return cleanly (no-op).
  2. **Overdue Single-`SELF_KO` Sync Check:** If `koClaims?.syncDeadlineAt != null && serverNowMs >= syncDeadlineAtMs` (and no opponent `SELF_KO`) -> settle decisive loss for `SELF_KO` submitter (`transitionRoundOrSettleTx`).
  3. **Dual-Disconnect Check:** If BOTH `effectiveP1SeenMs` and `effectiveP2SeenMs` are stale `>= thresh` -> settle dual-disconnect zero-reward `'draw'` (`settleMatchTransaction`).
  4. **Single-Player Disconnect Check:** If opponent is stale `>= thresh(opp)` AND caller/non-disconnected player is `< thresh` -> settle **`finishReason = 'disconnect'`** (`settleMatchTransaction`), taking precedence over any pending KO dispute!
  5. **Mutual KO Agreement Check:** Resolve `SELF_KO + SELF_KO` (`Tied`), `SELF_KO + OPPONENT_KO_CLAIMED` (`KO`), or `OPPONENT_KO_CLAIMED + OPPONENT_KO_CLAIMED` (`'disputed'`).
  6. **Dispute Deadline Evaluation (`koClaims.disputeDeadlineAt != null && serverNowMs >= disputeDeadlineAtMs`):**
     - If `postClaimActive(opp)` -> settle **`finishReason = 'disputed'`**.
     - Else (`!postClaimActive(opp)`) -> update `koClaims.phase = 'AWAITING_DISCONNECT_OR_ACK'`, set `nextDeadlineAt = effectiveOppSeenMs + thresh(opp)` (without ending match prematurely!), and enqueue deferred check task.
  7. **Time-Over Check (`aboClaimTimeOver`):** Only runs when `koClaims == null` (returns `'ko_resolution_pending'` otherwise) and `serverNowMs >= roundAnchorMs + roundTimeOverFloorMs` (`305_000` R1; `303_050` R2/R3).

---

## 3. Finding 3 — Session Epoch & Reconnect Race Adversarial Test Matrix

**Step 7 Audit Verdict:** **`FAIL` / Missing Matrix** -> **Step 7A Specification Verdict:** **`PASS` *(Ready for Stage 1–3 Test Implementation)***

All 7 adversarial concurrency and replay scenarios below MUST be implemented in `functions-animal-battle/test/emulator/` and `firestore.test.js`:

| Test ID | Adversarial / Concurrency Scenario | Pre-Test Setup | Concurrent Operations Executed | Expected TX Outcome & Ordering | Expected `firestore.rules` / Client Result & Idempotency |
|---|---|---|---|---|---|
| **E-01** | **Two devices reconnecting simultaneously** *(Device A & Device B both authed as `p1Uid`)* | Match `active`, `p1Epoch = 1`, `p1Seq = 400`, `p1Hp = 820` | Device A and Device B concurrently invoke `aboAcquireMatchSessionEpoch(matchId)` | Firestore TX serializes: **Winner (e.g., A)** commits `p1Epoch: 1 -> 2` (`minSeq = 401`). **Loser (B)** retries on `ABORTED`, reads `p1Epoch = 2`, commits **`p1Epoch: 2 -> 3` (`minSeq = 401`)**. | Device A's subsequent slot write with `p1Epoch = 2` fails `req.p1Epoch == cur.p1Epoch` (`2 != 3` -> **`PERMISSION_DENIED`**). Only Device B (`epoch = 3`) writes validly. **Zero split-brain state.** |
| **E-02** | **Old session writing after a new epoch is acquired** *(Zombie process)* | `aboAcquireMatchSessionEpoch` already bumped `p1Epoch: 1 -> 2`; `cur.p1Seq = 510` | Stale process tries direct Firestore `update` with `{ p1Epoch: 1, p1Seq: 511, p1Hp: 700, p1LastSeenAt: serverTime, updatedAt: serverTime }` *(or omits `p1Epoch`)* | No TX runs (direct client Firestore write) | `firestore.rules` immediately rejects with **`PERMISSION_DENIED`** (`req.p1Epoch != cur.p1Epoch` OR missing `p1Epoch` when R2 enforcement active). Client drops loop cleanly. |
| **E-03** | **Delayed frame arriving after a newer frame** *(Within same epoch `p1Epoch = 2`)* | Doc already has `p1Epoch = 2, p1Seq = 620, p1Hp = 600` | Delayed network write from earlier tick arrives with `{ p1Epoch: 2, p1Seq: 615, p1Hp: 640 }` | Direct client write | `firestore.rules` rejects **`PERMISSION_DENIED`** on BOTH `req.p1Seq >= cur.p1Seq` (`615 < 620`) and `req.p1Hp <= cur.p1Hp` (`640 > 600`). P2 observer also drops `615 <= lastAppliedOppSeq`. |
| **E-04** | **Reconnect while KO resolution is pending** | **4a:** `koClaims` has expired `syncDeadlineAt` (`t + 1.5s`)<br>**4b:** `koClaims` has active `disputeStartedAt` (`t + 2.0s < 6.0s`) and P2 reconnects | Player calls `aboAcquireMatchSessionEpoch(matchId)` | TX runs **§2.4 Priority Order FIRST**:<br>**4a:** Settles overdue `SELF_KO` inline! If match ends -> returns `{ resumed: false, finishedMatch }`; if R2 starts -> increments `p*Epoch`, returns `roundNumber = 2, hp = maxHp`.<br>**4b:** Keeps `koClaims` open, increments `p2Epoch`, stamps `p2LastSeenAt`, returns `koClaims` snapshot. | **4a:** Zero HP corruption or skipped KO.<br>**4b:** P2 client checks local HP and auto-emits `SELF_KO` or `ALIVE` immediately, preventing silent limbo. |
| **E-05** | **Reconnect after settlement** | `match.status = 'finished'`, `settledAt != null`, `presence/{uid}.currentMatchId = matchId` | Crashed player reopens app -> `aboGetActiveMatch` / `aboAcquireMatchSessionEpoch(matchId)` | TX sees `status === 'finished'`, executes **zero match/reward/epoch writes**, heals `presence/{uid}` to `'online'` only if `currentMatchId == matchId`, returns `{ resumed: false, finishedMatch }`. | Calling `aboAcquireMatchSessionEpoch` 3x returns identical read-only `{ resumed: false }`. Battle history read shows exact 1 settlement record. |
| **E-06** | **Concurrent heartbeat and disconnect claim** *(Right at `12.5s` cutoff)* | `p2LastSeenAt = now - 12_600ms`, `p1Ready && p2Ready` | P2 invokes `aboHeartbeat` simultaneously with P1 invoking `aboClaimOpponentDisconnect` | **Path A (`aboHeartbeat` first):** `p2LastSeenAt = serverNow`; `aboClaimOpponentDisconnect` retries, sees `elapsed < 12_500ms`, returns `{ status: 'still_connected' }`.<br>**Path B (`aboClaimOpponentDisconnect` first):** Transitions `status = 'finished', finishReason = 'disconnect', settledAt = now`; `aboHeartbeat` retries, sees `status !== 'active'`, exits cleanly `{ active: false }`. | Both interleavings produce **1 consistent outcome**, **zero duplicate settlement**, and no fatal crash on either client. |
| **E-07** | **Concurrent KO task and scheduled reaper execution** *(Plus `aboHeartbeat` sweep)* | `syncDeadlineAt` (`or disputeDeadlineAt`) expired (`serverNow >= deadline`), `koEpoch = 1` | `aboResolveKoSyncTask`, `aboSweepOverdueDeadlines`, and `aboHeartbeat` fire concurrently on `matchId` | Exactly **1** TX wins commit (`transitionRoundOrSettleTx` bumps `koEpoch: 1 -> 2` / sets `settledAt`). Remaining 2 TXs retry on `ABORTED`, fail `koEpoch === 1 && status === 'active'`, exit cleanly **no-op**. | Task handler & reaper return `200 OK`; `coins`, `xp`, `rankPoints`, and `battles/{matchId}` written **at most once** (`100%` idempotent). |

---

## 4. Finding 4 — Safe Rollback Corrections, Compatibility Pre-Checks, & Project Isolation

**Step 7 Audit Verdict:** **`FAIL`** *(Overstated `"instant"` cloud rollback; missed `p*Epoch` Rule Compatibility Bug; understated index rebuild delays)* -> **Corrected Rollback Plan:** **`PASS`**

### 4.1 Explicit Prohibitions on Rollback Claims
- **NEVER describe cloud/production rollback (Rules, Indexes, Cloud Functions, or Cloud Tasks) as `"instant"` or `"automatic"`.** Global Firestore Rules propagation takes `~10s–60s`, Cloud Run revision traffic shifts + in-flight request draining take `~15s–120s`, and Composite Index removal/recreation can take **minutes to hours** (`CREATING` state).
- **ALL cloud/deployment rollbacks MUST pass explicit Gate B operator authorization**, execute via authenticated owner/CI credentials outside this container, and remain strictly isolated to `database: "ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462"` and `codebase: "animal-battle"`, leaving **`com.sogo.chatandmeet` and `(default)` Firestore 100% untouched**.

### 4.2 Critical Backward-Compatibility Discovery Fixed Before Rollback (`p1Epoch` / `p2Epoch` Canary Guard)
Cross-checking R1 `firestore.rules:356–360, 377–381` revealed a **real Stage 4 Canary & Rules Rollback Breakage Bug**:
- R1 `firestore.rules` locks `canUpdateActiveMatchAsP1` with `req.diff(cur).affectedKeys().hasOnly(['p1Seq', 'p1Action', 'p1X', 'p1Y', 'p1Hp', 'p1Super', 'p1Ready', 'p1LastSeenAt', 'countdownStartedAt', ...])`.
- **`p1Epoch` and `p2Epoch` are NOT in R1 `hasOnly(...)`!**
- If an R2 APK includes `p1Epoch`/`p2Epoch` in its `pushCombatSlotSync` payload against R1 rules during **Stage 4 Canary** (OR after rolling **Stage 5 R2 Rules back to R1 Rules**), any packet where `p1Epoch` differs from cur (or isn't present in an R1 doc) puts `p1Epoch` in `affectedKeys()` -> **`PERMISSION_DENIED` on every live combat sync frame!**
- **Mandatory Compatibility Fix (`enforceEpochInSync` Feature Flag on Match Doc):**
  - R2 Server writes `enforceEpochInSync: false` on new Stage 4 Canary matches (`schemaVersion: 2`), and Android `GameRepository.pushCombatSlotSync` sends `p1Epoch`/`p2Epoch` **ONLY when `match.enforceEpochInSync == true`**.
  - Once Stage 5 R2 `firestore.rules` (which expects `req.p1Epoch == cur.p1Epoch`) is live and propagated, Stage 5 enables `enforceEpochInSync = true` via server config/deployment.
  - **Safe Pre-Rollback Order:** If you ever need to roll back Stage 5 R2 `firestore.rules` -> R1 `firestore.rules`, **first** set server config `ABO_ENFORCE_EPOCH_IN_SYNC = "false"` (so newly created/resumed matches don't require `p*Epoch` sync), wait for existing 15-min matches to drain (or deploy an intermediate R1-compat rule permitting optional `'p1Epoch', 'p2Epoch'` equality before restoring pure R1), **THEN** roll back `firestore.rules`!

### 4.3 Separated 5-Domain Rollback Architecture & Pre-Conditions

| Rollback Domain | Scope & Authority | Pre-Conditions & Compatibility Verification | Exact Operational Steps | Time / Impact Expectations (No `"Instant"` Claims) |
|---|---|---|---|---|
| **1. Local File Restoration** | Workspace files in `.build-outputs/backup_pre_r2/` (`16` mandatory + optional #17) | Gate A local workspace only (`sha256sum -c SHA256SUMS.txt` passes `OK`). Zero cloud effect. | Restore modified files via `cp` from `.build-outputs/backup_pre_r2/`; remove `functions-animal-battle/` & `Phase3BR2*.kt`; verify `sha256sum` matches `eb2bf555...` (`firestore.rules`). | Local disk operation; followed by full R1 unit/emulator verification. |
| **2. Local Emulator Rollback** | Local Firestore (`8085`), Functions, & Auth Emulators | Local files restored (Domain #1). | Stop running emulators; confirm `firebase.json` points only to R1 `firestore.rules` & `firestore.indexes.json` on `DB_ID`; run `firebase emulators:exec --only firestore --project demo-no-project "node --test firestore.test.js"` (`9/9` pass) & `./gradlew :app:testDebugUnitTest` (`46/46` pass). | Offline only; deterministic verification before re-attempting Gate A. |
| **3. Firebase Rules Rollback** | **Live `DB_ID` ONLY** (`ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`) | **Explicit Owner Gate B Approval.** Check §4.2 backward compatibility (`enforceEpochInSync == false` / R2 APKs won't write unknown keys against R1 rules; check R1 rules vs `DRAW`/`DISPUTED` if client writes existed—note Admin SDK bypasses rules). Never deploy to `(default)`. | Operator runs `firebase deploy --only firestore:rules` (using `firebase.json` pinned to `DB_ID` and restored R1/compat `firestore.rules`) or selects verified prior Rules version in Firebase Console History for `DB_ID`. | **Not instant:** `~10s–60s` edge propagation. Temporarily re-opens R1 bounded client write surface if reverted all the way to R1, so verify R2 Functions stay live to handle active R2 APKs! |
| **4. Firestore Indexes Rollback** | **Live `DB_ID` Indexes ONLY** | **Explicit Owner Gate B Approval.** Audit ALL active Functions revisions + R1/R2 APKs to prove **zero live queries** use an index before deleting it. Retain R1 `(status ASC, mode ASC)` unconditionally! | Restore `firestore.indexes.json` selectively; deploy via authenticated Firebase CLI targeted to `DB_ID`. Re-creating dropped composite indexes requires waiting for GCP **`READY`** state. | **Minutes to hours** for index build/cleanup. Dropping an index still queried by live Cloud Functions (`aboFindOrCreatePublicMatch` or `aboSweepOverdueDeadlines`) causes immediate **`FAILED_PRECONDITION` errors**! |
| **5. Cloud Functions & Cloud Tasks Rollback** | **Live `codebase: "animal-battle"` (`<DB_REGION>`) ONLY** | **Explicit Owner Gate B Approval.** Verify callable request/response schema compatibility between revision `N` and `N-1`; check Cloud Tasks queues (`aboResolveKoSyncTask`, `aboResolveKoDisputeTask`) have zero orphaned incompatible payloads before removing endpoints. | Drain or pause affected Cloud Tasks queue if schema changed; route traffic per Cloud Run service (`gcloud run services update-traffic <abo-service> --to-revisions=<prior>=100 --region=<DB_REGION>`) OR redeploy tagged prior commit via `firebase deploy --only functions:animal-battle` (never non-scoped `firebase deploy`!). Keep App Check rollback independent (`enforceAppCheck: false` redeploy). | **`~15s–120s`** traffic drain + container warm-up; requires operator CLI/Console access (`gcloud` & login absent in container). **`com.sogo.chatandmeet` untouched.** |

---

## 5. Finding 5 — Final Gate A Authorization & Readiness Checklist

All statuses below are strictly grounded in **actual verified workspace state (`2026-12-16`)**.

### 5.1 Stage 1 — Documentation Complete
- **`PASS`** — Design & Threat Models Complete (`Steps 1–6`, `Step 7`, `Step 7A`), subject to adopting Step 7A's 4 technical fixes:
  - **`PASS`** Option 6B locked (`ONLINE_RANKED` = base stats; `ONLINE_CASUAL` & `PRIVATE_ROOM` = immutable server upgrade snapshots; `VS_AI` isolated).
  - **`PASS`** Cloud Tasks durable `1.2s`/`6.0s` deadlines + `1-minute` reaper (`<= 90s` max dual-offline fallback bound; honest no-SLA framing; monitoring alerts).
  - **`PASS`** Precedence table resolving `6.0s` dispute vs `12.5s`/`18.5s` disconnect + dual disconnect + time-over vs pending KO.
  - **`PASS`** Safe zero-current-HP legacy policy (`schemaVersion == 2` queue filtering).
  - **`PASS`** Session epochs (`p*Epoch`) + `<= cur + 900` transport seq bound + `enforceEpochInSync` canary compatibility + 7-row adversarial concurrency test matrix.
  - **`PASS`** Asymmetric distinct-opponent dispute fairness + proportional Ranked-only cooldowns + `aboGetModerationStatus`.
  - **`PASS`** R2 vs R3 boundary & Pre-Season (Beta) Ranked guardrails.
  - **`PASS`** Reconciled 16-file (+1 optional) backup scope & non-instant 5-domain rollback plan.

### 5.2 Stage 2 — Backup Creation Authorized
- **`BLOCKED`** *(Awaiting Explicit Owner Authorization)*:
  - `[ ]` Owner explicitly authorizes creating `.build-outputs/backup_pre_r2/` (plus decision on optional #17 `firebase-blueprint.json`).
  - `[ ]` Copy all **16 mandatory verified files** (`firebase.json`, `firestore.rules` [`eb2bf555...`], `firestore.indexes.json`, `firestore.test.js`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `strings.xml`, `MainActivity.kt`, `AuthManager.kt`, `GameRepository.kt`, `GameModels.kt`, `BattleEngine.kt`, `GameViewModel.kt`, `BattleViewModel.kt`, `LeaderboardAndProfileScreen.kt`, `Phase3BR1SecurityAlignmentTest.kt`) into `.build-outputs/backup_pre_r2/`.
  - `[ ]` Generate `.build-outputs/backup_pre_r2/SHA256SUMS.txt` and verify `sha256sum -c` returns **`16 / 16 OK`** *(or `17 / 17`)* before modifying a single source file.

### 5.3 Stage 3 — Local Implementation Authorized (`Gate A` Workspace Scope)
- **`BLOCKED`** *(Awaiting Explicit `"Proceed with Gate A Local Implementation"` Owner Approval)*:
  - `[ ]` Prerequisite: Stage 2 Backup `SHA256SUMS.txt` verified `100% OK`.
  - `[ ]` Implement isolated `functions-animal-battle/` (Node 22, TS, `DB_ID`-pinned `firebase.ts`, `catalog.ts` w/ Option 6B, `matchmaking.ts` w/ `schemaVersion == 2` filter, `rooms.ts`, `matchLifecycle.ts` w/ `aboAcquireMatchSessionEpoch` & `2.4` TX order, `tasks.ts` w/ `aboResolveKoSyncTask` + `aboResolveKoDisputeTask` + 1-min `aboSweepOverdueDeadlines`, `settlement.ts`, `anticheat.ts` w/ distinct-opponent attribution & `aboGetModerationStatus`, `accountDeletion.ts`).
  - `[ ]` Update `firebase.json` (`codebase: "animal-battle"`), R2 `firestore.rules` (`p*Epoch == cur.p*Epoch`, `p*Seq <= cur + 900`, `p*Hp <= cur.p*Hp && <= p*MaxHp`, write lockouts, default-deny admin collections), `firestore.indexes.json` (`nextDeadlineAt` reaper index included), and `firestore.test.js`.
  - `[ ]` Update Android files (`app/build.gradle.kts`, `libs.versions.toml`, `MainActivity.kt` App Check, `AuthManager.kt`, `GameRepository.kt`, `GameModels.kt`, `BattleEngine.kt`, `GameViewModel.kt`, `BattleViewModel.kt`, `LeaderboardAndProfileScreen.kt`, `strings.xml`, `Phase3BR1SecurityAlignmentTest.kt` + new R2 tests) while keeping **all Category D "NEVER CHANGE" files (`google-services.json`, `debug.keystore*`, `signingConfigs`, `firebase_applet_config.xml`, `metadata.json`) untouched**.

### 5.4 Stage 4 — Local Tests Passed (`Gate A` Exit Verification)
- **`BLOCKED`** *(Requires Stage 3 Completion)*:
  - `[ ]` `npm --prefix functions-animal-battle test` (Unit): `100%` pass across 24 scoring transitions (`T01–T24`) + `T25–T26`, Option 6B normalization, Elo caps, dispute attribution, task key dedupe, and precedence logic.
  - `[ ]` `functions-animal-battle` Emulator Integration & Adversarial Suite (`DB_ID` target): **`E-01` through `E-07` all PASS** (simultaneous dual reconnect, zombie epoch `PERMISSION_DENIED`, delayed frames, KO-pending reconnect, post-settlement idempotent reconnect, heartbeat-vs-disconnect race, task-vs-reaper race), plus `aboReportRoundKo` silence->disconnect precedence (`Scenario 2`), private room brute force, anti-collusion, and account deletion. *(Explicitly note Cloud Tasks schedule delay is triggered via direct test invocation of task workers + reaper fallback test in local emulator.)*
  - `[ ]` `firebase emulators:exec --only firestore "node --test firestore.test.js"`: `100%` PASS with `0` AST/access warnings, testing R2 lockouts, `p*Epoch`, `+900` seq cap, and HP monotonic bounds.
  - `[ ]` `./gradlew :app:testDebugUnitTest --rerun-tasks` + `compile_applet`: `100%` PASS (existing preserved `BattleEngine`/Robolectric tests + Option 6B/epoch/timer/draw/App Check Robolectric R2 tests).
  - `[ ]` Local rollback drill verified against `.build-outputs/backup_pre_r2/SHA256SUMS.txt`.

### 5.5 Stage 5 — Cloud Deployment Authorized (`Gate B` External Prerequisites)
- **`BLOCKED`** *(Requires Stage 4 Pass + External Owner Execution)*:
  - `[ ]` **Decision #1:** Blaze billing + GCP Budget Alerts enabled on `gen-lang-client-0431487205`.
  - `[ ]` **Decision #2:** Shared Firebase Auth deletion policy confirmed (`DB_ID` wipe vs project-wide `admin.auth().deleteUser` affecting `com.sogo.chatandmeet`).
  - `[ ]` **Decision #3:** Exact `<DB_REGION>` of named DB `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` verified and pinned across Cloud Functions, Cloud Tasks queues, and Android `Firebase.functions(region)`.
  - `[ ]` **Decision #4:** Authenticated external `firebase` + `gcloud` deployment operator (`IAM`: Cloud Functions Developer, Cloud Tasks Enqueuer/Queue Admin, Datastore Index Admin, Rules Admin, App Check Admin, Artifact Registry Writer, Service Account User).
  - `[ ]` Enable `cloudtasks.googleapis.com` & `cloudscheduler.googleapis.com`; provision `abo-ko-sync` & `abo-ko-dispute` queues + 1-min `aboSweepOverdueDeadlines` + 3 Cloud Monitoring alert policies.
  - `[ ]` Register Play App Signing + Upload SHA-256s in Firebase App Check Console & Play Integrity API linkage.
  - `[ ]` Owner deploys `firestore.indexes.json` (wait `READY`), `functions:animal-battle` (`enforceAppCheck: false`, `enforceEpochInSync: false` Canary), and Canary R2 APK.

### 5.6 Stage 6 — Production Release & Security Cutover Authorized (`Gate C`)
- **`BLOCKED`** *(Requires Stage 5 Canary + Decision #5 + R3 Roadmap)*:
  - `[ ]` `>= 48h` Stage 4 Canary shows `>= 98%` verified Play Integrity App Check tokens and zero unexpected `ABO_REAPER_SETTLED_OVERDUE` spikes.
  - `[ ]` **Decision #5:** Owner authorizes cutover to `enforceAppCheck: true` on `animal-battle` Functions ONLY (`consumeAppCheckToken: true` on high-abuse callables), R2 strict `firestore.rules` deployment on `DB_ID`, and enabling `enforceEpochInSync = true`.
  - `[ ]` Co-resident `com.sogo.chatandmeet` compatibility verified before *any* project-wide Firestore API App Check enforcement (`AC-4`).
  - `[ ]` Production Ranked ships strictly as **"Ranked Pre-Season (Beta)"** with Option 6B equalized stats and **zero cheat-proof PvP claims** until **R3 Cloud Run 60Hz Authoritative Server** passes validation.

---

**PHASE 3B R2 STEP 7A TARGETED SECURITY CORRECTIONS COMPLETE — STOPPING HERE. ZERO SOURCE FILES, TESTS, RULES, INDEXES, GRADLE, CONFIG, BACKUPS, OR FIREBASE/GCP RESOURCES MODIFIED. AWAITING EXPLICIT OWNER AUTHORIZATION TO PROCEED WITH GATE A BACKUP CREATION & LOCAL IMPLEMENTATION.**
