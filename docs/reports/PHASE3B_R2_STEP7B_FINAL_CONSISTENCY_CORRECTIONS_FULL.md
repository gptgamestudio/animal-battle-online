# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7B: FINAL CONSISTENCY CORRECTIONS

**Audit & Correction Date (UTC):** 2026-12-16T11:36:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY FINAL CONSISTENCY CORRECTIONS (NO SOURCE CODE, TESTS, RULES, INDEXES, GRADLE, CONFIG, BACKUPS, BILLING, IAM, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Audited Documents:**
1. `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`, `SHA-256: 9deb29b48034aed7a00e8f4fdfc87a34d005fabd6a26b3b77c08e68fbf289764`)
2. `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`, `SHA-256: 99ff541b3cc7a89946f2fad1af69640f3cd2783755326e0427b9bd8c6a9fa546`)  

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Summary & Step 7B Audit Scorecard

A strict cross-document consistency and mathematical audit of **Step 7** (`PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md`) and **Step 7A** (`PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md`) uncovered two remaining defects inside Step 7A plus multiple stage-numbering collisions between Step 7 and Step 7A:

1. **Disproven `<= 90s` Recovery Bound in Step 7A:** Step 7A claimed `"<= 75s–90s"` / `"<= 90s"` worst-case recovery while pairing `maxRetryDuration = "60s"` with an `every 1 minutes` (`60s`) Cloud Scheduler reaper. Mathematically, `60s` of retry duration + up to `60s` wait until the next `1-minute` scheduler tick already yields **`120s` before adding Cloud Tasks `dispatchDeadline`, scheduler delivery jitter, Cloud Run cold start, reaper execution time, or >100-doc backlog pagination**. Even if the reaper runs independently without waiting for retry exhaustion, `60s (max cron wait) + 15s (delivery/cold-start) + 45s (execution budget)` reaches **`120s`** on a single un-queued batch, and serverless Cloud Scheduler / Cloud Tasks provide **no hard real-time SLA**. All `"<= 90s"` claims are revoked and replaced with explicit regime-by-regime math and **operational targets**.
2. **Authorization Stage Drift Across Step 7 & Step 7A:** Step 7 used `Tier 1–3` with local `"Stages 1–3"`, `"Stage 4 Canary"`, and `"Stage 5 Cutover"`. Step 7A introduced the canonical 6-stage checklist (**Stage 4 = Local Tests Passed**, **Stage 5 = Cloud Deployment / Canary**, **Stage 6 = Production Release & Security Cutover**) in `§5`, yet left stale `"Stage 1–3"`, `"Stage 4 Canary"`, and `"Stage 5"` strings in `§3`, `§4.2`, and `§5.6` (specifically `"Stage 4 Canary"` inside Stage 6's `>= 48h` telemetry gate). All references across both documents are normalized to the single canonical **Stages 1–6** model below.

| Audit Track | Pre-7B Consistency Status | Step 7B Verdict | Summary of Binding Resolution |
|---|---|---|---|
| **1. Cloud Tasks Recovery Bounds** | **`FAIL`** *(Unproven `<= 90s` claim in Step 7A; `5-min` cron in Step 7; missing `dispatchDeadline` cap)* | **`PASS` *(Math Corrected; Labeled Operational Targets)*** | Revoked `<= 90s`; proved separate bounds for Post-Commit Enqueue Failure vs. Exhausted Dispatch Retries; added mandatory `dispatchDeadline: "15s"` cap on Cloud Tasks HTTP requests; preserved `matches/{matchId}.nextDeadlineAt`, `2.5s` heartbeat piggyback, `1-minute` reaper, and 3 Cloud Monitoring alerts. |
| **2. Authorization-Stage Alignment** | **`FAIL`** *(Stage 4/5/6 collisions in Step 7 `§4–5` & Step 7A `§3, §4.2, §5.6`)* | **`PASS` *(Canonical Stages 1–6 Locked)*** | Standardized **Stages 1–6** across all specs, rollback guides, Canary guards, and the `48h` Canary telemetry gate (**Stage 4 = Local Tests**, **Stage 5 = Cloud Deploy / Canary**, **Stage 6 = Production Cutover**). |
| **3. Cross-Document Audit (All 5 Areas)** | **`PARTIAL` / `FAIL`** *(Timing & Stage conflicts; minor wakeup edge case in `AWAITING_DISCONNECT_OR_ACK`)* | **`PASS` *(Zero Spec Contradictions Remaining)*** | Reconciled timing, KO/disconnect precedence (adding respondent heartbeat-wakeup rule), epoch/`enforceEpochInSync` rollback order, Gate A/B/C rules, and `com.sogo.chatandmeet` isolation. |

---

## 1. Correction 1 — Recalculated Cloud Tasks Worst-Case Recovery Bounds

**Status:** **`PASS` (Mathematical Model Corrected; Operational Targets Separated from Guarantees)**

### 1.1 Why Step 7A's `"<= 90s"` Claim Is Mathematically & Operationally Invalid
Step 7A (`lines 16, 34, 35, 36, 39, 163`) claimed a `"<= 75s–90s"` / `"<= 90s"` worst-case dual-offline recovery bound while specifying:
- Cloud Tasks queue `retryConfig`: `maxAttempts = 5`, `minBackoffSeconds = 1`, `maxBackoffSeconds = 10`, `maxDoublings = 3`, `maxRetryDuration = "60s"`
- Cloud Scheduler reaper (`aboSweepOverdueDeadlines`): `every 1 minutes` (`60s` period), `.limit(100)` batch inside a `45s` loop execution budget.

That `<= 90s` figure fails mathematical verification for **four independent reasons**:
1. **Sequential Retry Exhaustion + Full `60s` Cron Period (`>= 120s` Base):** When measuring worst-case recovery *after* Cloud Tasks exhausts retries at `T_exhausted = T_deadline + 60s` (or longer if an in-flight HTTP attempt hangs up to its `dispatchDeadline`), the worst-case wait until the next `every 1 minutes` Cloud Scheduler tick is a **full `60s`** (not `30s`), giving `60s + 60s = 120s` *before* any delivery delay, cold start, or execution time.
2. **Unbounded Default Cloud Tasks `dispatchDeadline` (`10 minutes` if omitted):** In GCP Cloud Tasks HTTP targets, `dispatchDeadline` defaults to **10 minutes (`600s`)** if not explicitly configured. Without setting `dispatchDeadline: "15s"`, a retry started at `t = 59s` within `maxRetryDuration = 60s` that hangs on a downstream timeout keeps the attempt alive well past `60s`.
   - **Mandatory Step 7B Config Fix:** Explicitly pin Cloud Tasks HTTP `dispatchDeadline = "15s"` (paired with worker `timeoutSeconds: 30s` and Firestore transaction timeout), capping worst-case retry-exhaustion completion at `T_deadline + 60s (maxRetryDuration) + 15s (final attempt dispatchDeadline) = T_deadline + 75s` under normal Cloud Tasks scheduling.
3. **Independent Reaper Execution Still Exceeds `90s` (`60s + Delivery + 45s Budget`):** Even though `aboSweepOverdueDeadlines` queries `status == 'active' && nextDeadlineAt <= now` every minute *independently* (so it does NOT have to wait for Cloud Tasks retries to exhaust), a match whose `nextDeadlineAt` falls `0.1s` *after* tick `k` waits **`59.9s`** for tick `k+1`, plus Cloud Scheduler Pub/Sub-to-HTTP delivery jitter (`~1s–15s`), plus Cloud Run Node 22 cold start (`~2s–8s` if `minInstances == 0`), plus up to **`45s`** of reaper batch execution budget — reaching **`~108s–128s`** on a single clean batch.
4. **Backlog Pagination & Managed-Service Non-Guarantee:** Cloud Scheduler (`every 1 minutes`), Cloud Tasks, and Firestore do not offer hard real-time sub-minute SLAs. During an outage or traffic spike where `> 100` overdue matches accumulate in a single minute (or the `45s` batch loop exits early), overflow matches roll to subsequent `60s` ticks (`+60s` per additional batch cycle).

**Binding Rule (Supersedes Step 7A `§1`):** **Revoke all `"<= 75s–90s"` and `"<= 90s"` claims.** Express all recovery delays separately per failure regime and label every numeric bound as an **operational target under healthy GCP control-plane conditions** (never a guaranteed hard maximum SLA).

---

### 1.2 Exact Regime-by-Regime Mathematical Breakdown

Let:
- `T_deadline` = persisted `nextDeadlineAt` (`T_claim + 1.2s` for single `SELF_KO`; `T_claim + 6.0s` for `OPPONENT_KO_CLAIMED`; or `effectiveOppSeenMs + 12.5s/18.5s` for deferred disconnect).
- `W_cron` = time from `T_ref` until next `every 1 minutes` Cloud Scheduler tick -> range `[0s, 60s]` (`max = 60s` under healthy scheduler cadence).
- `J_sched` = Cloud Scheduler queue/PubSub dispatch latency + Cloud Run cold start (`~1s–15s` typical when `minInstances = 0`; `~0.5s–3s` warm).
- `E_reaper` = `aboSweepOverdueDeadlines` execution window before committing match `M` (`~0.2s–45s`, capped by `45s` loop budget and `timeoutSeconds: 60s`).
- `B_overflow` = `60s × ceil(backlog_rank / N_per_run) - 60s` (`0s` when overdue backlog `<= 100` matches and fits inside `45s`).

#### Regime A — Normal Cloud Tasks Execution (Both or 1 Player Online/Offline, Tasks Healthy)
- **Path:** `aboReportRoundKo` commits `nextDeadlineAt` -> `.createTask()` succeeds -> Cloud Tasks dispatches to worker at `T_deadline`.
- **Operational Target:** **`~1.5s–4.0s`** total from `SELF_KO` claim (`1.2s` + queue jitter + worker latency); **`~6.5s–9.0s`** total from `OPPONENT_KO_CLAIMED` (`6.0s` + jitter + latency). *(Not a guaranteed SLA; cold start adds `~2s–5s` if `minInstances == 0`.)*

#### Regime B — Post-Commit Enqueue Failure (`.createTask()` Fails After Firestore TX Commit)
*(Occurs if Cloud Tasks API returns `503`/timeout across inline `250ms` retry or instance crashes immediately after TX commit; no Cloud Task exists.)*
- **Sub-Case B1 — At Least One Player Remains Connected:**
  - Next `aboHeartbeat` (`2.5s` interval) or `aboGetActiveMatch` / `aboAcquireMatchSessionEpoch` detects `nextDeadlineAt <= serverNow` and settles inline inside its TX.
  - **Operational Target:** **`~2.5s–10.0s`** past `T_deadline`.
- **Sub-Case B2 — Both Players Disconnect / Force-Close App (`aboSweepOverdueDeadlines` Recovery):**
  - *Best case:* Scheduler fires right after `T_deadline` -> **`~1s–5s`** past `T_deadline`.
  - *Worst-case single-batch calculation (no backlog overflow):*
    `Delay_enqueue_fail = W_cron (<= 60s) + J_sched (~1s–15s) + E_reaper (~1s–45s)` = **`~62s–120s`** past `T_deadline`.
  - *With backlog overflow (`> 100` overdue matches or `45s` batch cap reached):* **`~62s–120s + B_overflow`** (`+60s` per overflow minute).
  - **Classification:** **Operational target (`~62s–120s` normal single-batch)** — *not a hard SLA* because Cloud Scheduler cron ticks and Firestore RPCs are best-effort during GCP degradation.

#### Regime C — Task Enqueued, Dispatch Fails Until Retries Exhausted (`maxRetryDuration = 60s`)
*(Occurs if Cloud Tasks repeatedly gets `5xx` or worker timeouts from `aboResolveKoSyncTask` / `aboResolveKoDisputeTask` across retries.)*
- **Step 1 — Retry Exhaustion Timeline (`T_exhausted`):**
  - Cloud Tasks queue config: `maxAttempts = 5`, `minBackoffSeconds = 1`, `maxBackoffSeconds = 10`, `maxDoublings = 3`, `maxRetryDuration = "60s"`, **`dispatchDeadline = "15s"`** *(pinned in Step 7B)*.
  - Notice two distinct retry termination shapes:
    - *Fast-failure `5xx` (`< 1s` per attempt):* `5` attempts with backoffs `1s + 2s + 4s + 8s = 15s` exhausts `maxAttempts = 5` at **`~T_deadline + 15s–20s`**.
    - *Slow-timeout `5xx` (up to `15s` per attempt):* `maxRetryDuration = "60s"` halts scheduling new retries after `60s`; an in-flight attempt launched just before `60s` finishes by `60s + 15s (dispatchDeadline) = 75s`. Thus **`T_exhausted <= T_deadline + 75s`** under normal Cloud Tasks timing.
- **Step 2 — Wait From `T_exhausted` Until Next Scheduler Invocation (Post-Exhaustion Calculation):**
  - Measured strictly *after* retries are exhausted at `T_exhausted`, if no online heartbeat already settled the match, the maximum remaining wait until the next `every 1 minutes` Cloud Scheduler invocation is **`W_cron <= 60s`**, plus `J_sched (~1s–15s)` + `E_reaper (~1s–45s)` (+ `B_overflow` if backlogged):
    - *Total time from `T_deadline` measured sequentially through retry exhaustion + next scheduler tick (`Post-Exhaustion Envelope`):*
      - Fast-fail `5xx` (`T_exhausted ≈ +20s`): `20s + 60s + (1s–15s) + (1s–45s)` = **`~82s–140s`**.
      - Timeout-bound `5xx` (`T_exhausted <= +75s`): `75s + 60s + (1s–15s) + (1s–45s)` = **`~137s–195s`** *(if a match only enters reaper eligibility after exhaustion, OR if the scheduler outage correlates with worker `5xx`)*.
    - *Important Architectural Advantage (Independent Reaper Overlap):* Because `aboSweepOverdueDeadlines` queries `status == 'active' && nextDeadlineAt <= now` every minute **without waiting for Cloud Tasks to exhaust retries** (and `E-07` guarantees idempotent winner-takes-all TX via `koEpoch`), whenever Cloud Run/Firestore are healthy for the reaper itself, the reaper sweeps `nextDeadlineAt <= now` on its normal **`~62s–120s`** single-batch operational schedule (or `~2.5s–10s` via `aboHeartbeat` if 1 player is online!).
    - *True Combined Worst-Case (Both Worker & First Reaper Tick Hit Transient Failure, Or Backlog Overflow):* **No defensible hard maximum exists** in serverless GCP infrastructure; therefore **`~62s–120s` (independent reaper / enqueue fail)** and **`~137s–195s` (sequential post-exhaustion + next tick, single batch)** are strictly documented as **operational targets**, backed by alerts so sustained delays page an operator.

### 1.3 Preserved Durability & Monitoring Controls
The following Step 7A durability and ops controls remain **mandatory and unchanged**:
- **Self-Contained Match Deadline State:** Persist `nextDeadlineAt`, `koClaims.syncDeadlineAt`/`disputeDeadlineAt`, and `koClaims.dispatchStatus` (`'PENDING_ENQUEUE' | 'ENQUEUED' | 'ENQUEUE_FAILED'`) atomically in `matches/{matchId}` inside `aboReportRoundKo` (avoiding Eventarc `/taskOutbox` `+1–4.5s` overhead).
- **Multi-Layer Recovery:** `250ms` inline enqueue retry -> `2.5s` `aboHeartbeat` / `aboGetActiveMatch` / `aboAcquireMatchSessionEpoch` piggyback sweep -> `1-minute` (`every 1 minutes`) `aboSweepOverdueDeadlines` cron (`limit(100)` batches inside `45s` loop budget, `timeoutSeconds: 60s`, returning `200 OK` on stale/resolved docs).
- **Mandatory Queue Config Additions:** Explicitly configure `dispatchDeadline: "15s"` alongside `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetryDuration: "60s"`.
- **Cloud Monitoring Alerting (`codebase: "animal-battle"`):**
  1. `ABO_TASK_ENQUEUE_FAILED`: Warn at `>= 1` in `5m`; page at `>= 5` in `5m`.
  2. `ABO_TASK_DISPATCH_EXHAUSTED`: Alert immediately when a task hits `maxAttempts` / `maxRetryDuration` or task worker `5xx > 2%`.
  3. `ABO_REAPER_SETTLED_OVERDUE`: Log `overdueLagMs = now - nextDeadlineAt`; alert if `>= 1` match has `overdueLagMs > 30_000` **OR** `aboSweepOverdueDeadlines` hits its `limit(100)` / `45s` loop cap (indicating backlog overflow!).

---

## 2. Correction 2 — Canonical Authorization-Stage Taxonomy (Stages 1–6)

**Status:** **`PASS` (All Stage References Across Step 7 & Step 7A Harmonized)**

### 2.1 Canonical 6-Stage Model (Binding Across All R2 Documents)
All prior `"Tier 1–3"` / `"Stage 1–5"` / `"Stage 4 Canary"` / `"Stage 5 Cutover"` labels are permanently standardized to this **exact 6-stage lifecycle**:

| Canonical Stage | Gate | Scope & Mandatory Meaning | Current Status (`2026-12-16`) |
|---|---|---|---|
| **Stage 1: Documentation Complete** | Pre-Gate A | Complete architecture, security, test, rollback, and consistency specs (`Steps 1–6`, `Step 7`, `Step 7A`, `Step 7B`). | **`PASS`** *(upon Step 7B completion)* |
| **Stage 2: Backup Creation Authorized** | **Gate A** | Explicit owner go-ahead to create `.build-outputs/backup_pre_r2/` (`16` mandatory files + optional `#17 firebase-blueprint.json`) and lock `SHA256SUMS.txt` (`100% OK`). | **`BLOCKED`** *(awaiting owner authorization)* |
| **Stage 3: Local Implementation Authorized** | **Gate A** | Workspace-only code changes (`Phase 3A`: `firebase.json` + `functions-animal-battle/`; `Phase 3B`: `firestore.rules` + `firestore.indexes.json` + `firestore.test.js`; `Phase 3C`: Android Kotlin/Gradle/strings + R2 tests + `Phase3BR1SecurityAlignmentTest.kt`). Zero cloud deploys. | **`BLOCKED`** *(awaiting Gate A authorization + Stage 2 backup)* |
| **Stage 4: Local Tests Passed** | **Gate A Exit** | `100%` pass across backend unit tests (`T01–T26`, Option 6B, precedence), local Emulator integration/adversarial tests (`E-01`–`E-07`, Scenario 2, deletion), `firestore.test.js` (`node --test`), `./gradlew :app:testDebugUnitTest --rerun-tasks`, `compile_applet`, and local rollback restore drill. | **`BLOCKED`** *(requires Stage 3 completion)* |
| **Stage 5: Cloud Deployment / Canary** | **Gate B** | External owner execution after Decisions `#1–#4`: deploy indexes (`READY`), `functions:animal-battle` (`enforceAppCheck: false`, **`enforceEpochInSync: false`**), Cloud Tasks (`abo-ko-sync`, `abo-ko-dispute` w/ `dispatchDeadline: "15s"`), `1-min` reaper, & alerts on `DB_ID`/`<DB_REGION>`; distribute Canary R2 APK; run **`>= 48h` Canary monitoring** verifying `>= 98%` valid Play Integrity App Check tokens and zero unexpected `ABO_REAPER_SETTLED_OVERDUE` / backlog alerts. | **`BLOCKED`** *(requires Stage 4 Pass + External Gate B)* |
| **Stage 6: Production Release & Security Cutover** | **Gate C** | Post-Canary (`>= 48h` Stage 5 telemetry + Decision `#5`): redeploy `functions:animal-battle` with `enforceAppCheck: true` (`consumeAppCheckToken: true` on high-abuse callables), set `ABO_ENFORCE_EPOCH_IN_SYNC = "true"`, deploy strict R2 `firestore.rules` to `DB_ID`, verify sibling `com.sogo.chatandmeet` safety (`AC-4`), and launch Ranked strictly as **"Ranked Pre-Season (Beta)"** until R3. | **`BLOCKED`** *(requires Stage 5 `>= 48h` Canary Pass + Decision `#5`)* |

### 2.2 Exact Line-by-Line Stage Reference Fixes Across Step 7 & Step 7A

| Source File & Location | Erroneous / Inconsistent Pre-7B Text | Binding Corrected Text (Step 7B) |
|---|---|---|
| **Step 7A `§3` (`line 110`)** | `"Ready for Stage 1–3 Test Implementation"` | **`"Ready for Stage 3 (Local Implementation) & Stage 4 (Local Tests Passed)"`** |
| **Step 7A `§4.2` (`lines 135, 138, 140`)** | `"during Stage 4 Canary"` / `"new Stage 4 Canary matches"` | **`"during Stage 5 Cloud Deployment / Canary"` / `"new Stage 5 Canary matches"`** |
| **Step 7A `§4.2` (`lines 138, 141, 142`)** | `"rolling Stage 5 R2 Rules back to R1 Rules"` / `"Once Stage 5 R2 firestore.rules ... Stage 5 enables enforceEpochInSync = true"` | **`"rolling Stage 6 R2 Rules back to R1 Rules"` / `"Once Stage 6 R2 firestore.rules ... Stage 6 enables enforceEpochInSync = true"`** |
| **Step 7A `§5.6` (`line 204`)** | `">= 48h Stage 4 Canary shows >= 98% verified Play Integrity App Check tokens..."` | **`">= 48h Stage 5 Canary shows >= 98% verified Play Integrity App Check tokens..."`** |
| **Step 7 `§3B.2` (`line 132`)** | `"During Stage 4 Canary ... before Stage 5 locks R2 rules"` | **`"During Stage 5 Cloud Deployment / Canary ... before Stage 6 locks R2 rules"`** |
| **Step 7 `§4.1` (`lines 260–277`), `§4.2` (`line 282`), `§4.3` (`line 284`), `§5.1` (`lines 314–320`)** | Used `"Stage 1"`, `"Stage 2"`, `"Stage 3"` / `"Stages 1–3"` for sub-phases inside Local Implementation | Renamed to **Local Build Sub-Phases `3A` (Backend), `3B` (Rules/Indexes/Tests), `3C` (Android/Tests)** inside **Stage 3 (Local Implementation)**, verified in **Stage 4 (Local Tests Passed)**. |
| **Step 7 `§5.2` (`line 327`)** | `"before Stage 4 deploy"` | **`"before Stage 5 Cloud Deployment / Canary"`** |
| **Step 7 `§5.3` (`line 337`)** | `"Stage 4 Canary Telemetry (enforceAppCheck: false, >= 98% verified tokens over 48h)"` | **`"Stage 5 Cloud Deployment / Canary Telemetry (enforceAppCheck: false, >= 98% verified tokens over 48h)"`** *(Gate C entry gate for **Stage 6**)* |
| **Step 7 `§6` (`line 347`) & `§7` (`line 357`)** | `"Gate A Local Implementation (Stages 1–3)"`, `"Stage 4 Canary -> Stage 5 Cutover"` | **`"Gate A Local Implementation (Stage 2 Backup + Stage 3 Implementation + Stage 4 Local Tests)"`**, **`"Stage 5 (Cloud Deployment / Canary) -> Stage 6 (Production Release and Security Cutover)"`** |

---

## 3. Correction 3 — Cross-Document Consistency Audit (Step 7 vs. Step 7A)

**Status:** **`PASS` (All 5 Domains Audited; Zero Unreconciled Contradictions)**

| Audited Domain | Step 7 Position | Step 7A Position | Conflict Detected? | Canonical Binding Specification (Step 7B) |
|---|---|---|---|---|
| **A. Recovery Timing Claims** | `1.2s`/`6.0s` Cloud Tasks + `5-min` reaper (`limit(50)`); no max lag stated. | `1-min` reaper (`limit(100)`, `45s` budget) + `2.5s` heartbeat piggyback + `250ms` inline retry + monitoring alerts; claimed `<= 75s–90s` / `<= 90s`. | **YES** (`5-min` vs `1-min`; invalid `<= 90s`; omitted `dispatchDeadline`) | **`1-min` reaper (`every 1 minutes`)** + `dispatchDeadline: "15s"` + `nextDeadlineAt` + `aboHeartbeat` sweep + 3 alerts. **`<= 90s` deleted.** Operational targets: `~1.5s–4s`/`~6.5s–9s` (normal task), `~2.5s–10s` (online piggyback), `~62s–120s` (enqueue fail / independent single-batch reaper), `~137s–195s` (post-exhaustion sequential envelope). No hard SLA claimed. |
| **B. KO / Disconnect Priority Rules** | Unfinished `time_over` bullet (`§3A.3 #2`); `>= 12.5s` disconnect beat dispute, but **`6.0s` dispute settled immediately** even if respondent crashed silently (`< 12.5s`). | Fixed `6.0s < 12.5s/18.5s` rage-quit exploit via `postClaimActive(opp)` (`ALIVE` or heartbeat `>= disputeStartedAt + 1.5s`) and `AWAITING_DISCONNECT_OR_ACK` deferral; locked 7-step TX priority order (`§2.4`) & 6-scenario table (`§2.3`). | **YES** (Step 7 had critical crash-quit bug + unfinished `time_over` text; minor wakeup nuance in `AWAITING_DISCONNECT_OR_ACK`) | **Step 7A `§2.2–§2.4` supersedes Step 7 `§3A.3`**, plus **Step 7B Wakeup Clarification:** If a silent respondent later heartbeats or calls `aboAcquireMatchSessionEpoch` during `koClaims.phase == 'AWAITING_DISCONNECT_OR_ACK'`, server sets `disputeDeadlineAt = max(existing, serverNowMs + 1_500)`, resets `koClaims.phase = 'DISPUTE_WINDOW'`, and re-enqueues `aboResolveKoDisputeTask` so `postClaimActive(opp)` resolves cleanly after `1.5s` without truncating or stalling. |
| **C. Epoch Enforcement & Rollback Compatibility** | Defined `p1Epoch`/`p2Epoch` + `<= cur + 900` seq; called Rules rollback `"Instant"` (`§4.1`); missed `p*Epoch` vs R1 `hasOnly(...)` conflict. | Removed `"instant"`/`"automatic"` claims; added `enforceEpochInSync` rollout flag + reverse rollback order (`disable flag -> drain/compat rule -> rollback rules`); split 5 rollback domains; added 7-row `E-01`–`E-07` matrix. | **YES** (`"Instant"` rollback claim in Step 7; Stage 4/5 mislabeling in Step 7A `§4.2`) | **Step 7A `§3–§4` supersedes Step 7 `§4.1` rollback claims**, using **Stage 5 (`enforceEpochInSync = false`) -> Stage 6 (`enforceEpochInSync = true`)** and explicit `~10s–60s` (Rules) / `~15s–120s` (Functions) / `minutes–hours` (Indexes) timelines. |
| **D. Gate A / B / C Authorization** | Tier 1/2/3 + local Stages 1–3, Stage 4 Canary, Stage 5 Cutover. | Canonical 6-stage model (`§5.1–§5.6`), but mixed old Stage numbers in `§3`, `§4.2`, `§5.6`. | **YES** (Stage taxonomy mismatch across both docs) | **Section 2 above locks Stages 1–6** (`1`: Docs `PASS`, `2`: Backup `BLOCKED`, `3`: Local Impl `BLOCKED`, `4`: Local Tests `BLOCKED`, `5`: Cloud Deploy / 48h Canary `BLOCKED`, `6`: Prod Cutover & Ranked Beta `BLOCKED`). |
| **E. Project / DB Isolation** | `com.aistudio.animalbattle.kxmpzq`, `gen-lang-client-0431487205`, named DB `ai-studio-android-animalba-...`, `codebase: "animal-battle"`, `AC-4` + Decision `#2` Auth scope guardrails. | Identical isolation scope across all 5 rollback domains and `DB_ID`-scoped Functions/Rules/Indexes/Alerts. | **NO CONFLICT** (`PASS` across both docs) | Preserved intact: zero read/write/deploy/App-Check impact on `com.sogo.chatandmeet` or `(default)` Firestore at any stage. |

---

## 4. Complete List of Corrections & Unresolved Risks

### 4.1 Exact Summary of Step 7B Corrections
1. **Deleted unsubstantiated `"<= 75s–90s"` / `"<= 90s"` recovery SLA claims** from Step 7A (`Executive Summary`, `§1.1`, `§1.2`, `§5.1`) and superseded Step 7's `5-minute` cron (`§3A.2`, `§3A.3`, `§5.2`).
2. **Published explicit separate recovery equations** for Post-Commit Enqueue Failure (`~62s–120s` single-batch operational target when dual-offline; `~2.5s–10s` when >= 1 player online) and Exhausted Dispatch Retries (`~137s–195s` sequential post-exhaustion envelope with `dispatchDeadline = 15s`, vs `~62s–120s` when independent `1-min` reaper sweeps `nextDeadlineAt <= now`), explicitly stating **no guaranteed hard maximum SLA exists** under GCP serverless contention or `> 100`-doc backlog overflow.
3. **Added mandatory Cloud Tasks `dispatchDeadline: "15s"` cap** (absent from both Step 7 and Step 7A) so default `10-minute` Cloud Tasks HTTP deadlines cannot stall retry exhaustion.
4. **Expanded `ABO_REAPER_SETTLED_OVERDUE` alert trigger** to also alert if `aboSweepOverdueDeadlines` hits its `limit(100)` or `45s` batch-loop budget (backlog overflow indicator).
5. **Aligned all stage references to Canonical Stages 1–6** across Step 7 (`§3B, §4.1–§4.3, §5–§7`) and Step 7A (`§3, §4.2, §5.6`), moving the **`>= 48h` Canary monitoring telemetry gate cleanly to Stage 5** as the entry prerequisite for **Stage 6 (Production Release & Security Cutover)**.
6. **Added `AWAITING_DISCONNECT_OR_ACK` Wakeup Transition Clarification** (`Table §3` row B) ensuring a late respondent heartbeat/reconnect during the deferred disconnect window cleanly restores a `1.5s` `DISPUTE_WINDOW` rather than racing `disputeDeadlineAt`.

### 4.2 Unresolved Risks & Remaining External Blockers
1. **`R-01` — No Hard Sub-Minute Serverless Fallback SLA:** During GCP Cloud Scheduler regional delays, Firestore write outages, or massive concurrent match abandonment (`> 100` overdue matches/minute), dual-offline recovery can exceed the `~62s–195s` operational targets. *Mitigation:* `2.5s` online `aboHeartbeat` piggyback + `1-min` reaper + `ABO_REAPER_SETTLED_OVERDUE` & batch-overflow alerts.
2. **`R-02` — Local Emulator Blind Spot on Cloud Tasks Timers:** `firebase-tools` does not execute delayed Cloud Tasks schedules automatically. Stage 4 local tests verify deterministic keys, direct worker invocation, `E-01`–`E-07` concurrency, and reaper sweep, while real Cloud Tasks dispatch latency/cold-start jitter can only be measured in **Stage 5 Canary**.
3. **`R-03` — Client-Simulated Combat Until R3:** R2 cannot prevent a modified APK from freezing `HP = maxHp`, spamming `Super`, or altering local hitboxes; Ranked MUST remain labeled **"Ranked Pre-Season (Beta)"** with **Option 6B** equalized stats and zero cash/esports prizes until R3 Cloud Run 60Hz server validation completes.
4. **`R-04` — Unverified Blaze Billing & Scheduler Baseline Cost (`Decision #1`):** Running `every 1 minutes` Cloud Scheduler incurs ~43,200 invocations/month plus Firestore query reads. Requires Blaze plan + GCP Budget Alerts prior to Stage 5.
5. **`R-05` — Unverified `<DB_REGION>` (`Decision #3`):** Exact GCP region of `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` is unreadable offline; deploying Cloud Functions/Tasks in a mismatched region adds latency and cross-region egress fees.
6. **`R-06` — Shared Auth & Sibling App Isolation (`Decision #2` & `AC-4`):** Owner must decide whether `aboDeleteUserAccount` wipes only `DB_ID` or calls project-wide `admin.auth().deleteUser(uid)` (affecting `com.sogo.chatandmeet`), and must audit `com.sogo.chatandmeet` before enabling project-wide Firestore App Check enforcement.
7. **`R-07` — External CLI/IAM & Play Integrity Setup (`Decision #4` & `Decision #5`):** Container has no authenticated `firebase`/`gcloud` session (`No authorized accounts`); Play App Signing + Upload SHA-256 linkage and `>= 48h` Stage 5 Canary verification remain external owner gates.
8. **`R-08` — Historical Step 5 Naming Discrepancy (`Step 7 §1.1`):** `PHASE3B_R2_STEP5_IMPLEMENTATION_PLAN_FULL.md` does not exist; Step 5 content resides in `PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md` (`30,147 B`). *(Documentation taxonomy note only; zero technical ambiguity.)*

---

## 5. Final Authorization State (As of Step 7B Completion)

- **Stage 1 (Documentation Complete):** **`PASS`**
- **Stage 2 (Backup Creation Authorized):** **`BLOCKED`** — Awaiting explicit owner authorization
- **Stage 3 (Local Implementation Authorized — Gate A):** **`BLOCKED`** — Awaiting explicit owner authorization + Stage 2 backup verification
- **Stage 4 (Local Tests Passed — Gate A Exit):** **`BLOCKED`**
- **Stage 5 (Cloud Deployment / Canary — Gate B):** **`BLOCKED`** — Requires Stage 4 Pass + Decisions `#1–#4`
- **Stage 6 (Production Release & Security Cutover — Gate C):** **`BLOCKED`** — Requires Stage 5 `>= 48h` Canary Pass + Decision `#5`

**PHASE 3B R2 STEP 7B FINAL CONSISTENCY CORRECTIONS COMPLETE — STOPPING HERE. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, OR FIREBASE/GCP RESOURCES MODIFIED OR CREATED. AWAITING EXPLICIT OWNER AUTHORIZATION TO PROCEED WITH BACKUP CREATION AND GATE A IMPLEMENTATION.**
