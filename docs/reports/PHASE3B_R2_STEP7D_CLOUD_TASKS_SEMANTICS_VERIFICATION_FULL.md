# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7D: CLOUD TASKS RETRY SEMANTICS INDEPENDENT VERIFICATION

**Verification Date (UTC):** 2026-12-17T14:46:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY INDEPENDENT VERIFICATION (NO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE, CONFIG, BACKUPS, REPORTS STEPS 7–7C, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Baseline Reports (Physically Unchanged):**
- `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
- `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
- `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
- `PHASE3B_R2_STEP7C_FINAL_TECHNICAL_VALIDATION_FULL.md` (`24,472 B`)

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Summary & Epistemic Classification

This independent verification audits Cloud Tasks v2 retry/deletion behavior for **`maxAttempts = 5`**, **`maxRetryDuration = "60s"`**, and **`dispatchDeadline = "15s"`**, inspects SDK schema mismatches across **Firebase Functions v2**, **Firebase Admin Node.js**, and **Google Cloud Tasks REST API v2**, and audits **Step 7C `§3.3`** (post-`SELF_KO` disconnect ordering, fallback `nextDeadlineAt`, and transaction race conditions).

Every statement below separates:
- **[DOCUMENTED FACT]:** Verified directly from official Google Cloud / Firebase API documentation.
- **[VERIFIED CALCULATION]:** Mathematical derivation from `[DOCUMENTED FACT]` parameters.
- **[ASSUMPTION / UNVERIFIED]:** Runtime GCP behavior (`Q_initial_lag`, cold starts, live backlog) not directly testable in this offline container.

| Critical Question / Audit Item | Independent Verdict | Key Verified Conclusion |
|---|---|---|
| **Q1. AND vs. OR Termination** | **`[DOCUMENTED FACT]` — Logical `AND`** | Retries stop and task is deleted **only when BOTH** `maxAttempts` AND `maxRetryDuration` are satisfied (or an attempt succeeds). |
| **Q2. Is `maxAttempts` a True Max?** | **`[DOCUMENTED FACT]` — NO** | Attempts **beyond `maxAttempts = 5` ARE permitted and WILL occur** if 5 attempts fail in `< 60s` (`maxRetryDuration` not yet elapsed). |
| **Q3. Retry Clock Origin** | **`[DOCUMENTED FACT]` — `T_first_attempt`** | Measured strictly **"from when the task was first attempted"**, NOT from `createTask` / enqueue time and NOT from `scheduleTime` (`T_deadline`). |
| **Q4. Interrupts In-Flight HTTP?** | **`[DOCUMENTED FACT]` — NO** | `maxRetryDuration` governs *retry scheduling* after failures; it never cancels an already-dispatched HTTP attempt mid-flight. |
| **Q5. `dispatchDeadline = 15s` Behavior** | **`[DOCUMENTED FACT]`** | Per-request timeout (`[15s, 30m]` HTTP interval; default `10m` if omitted). Cancels Cloud Tasks HTTP wait as `DEADLINE_EXCEEDED`, triggering retry; worker execution may still linger briefly if un-aborted. |
| **Q6. Fast-Fail & Timeout Timelines** | **`[VERIFIED CALCULATION]`** | Fast `5xx` (`~0.5s`): `9–10` attempts deleting **`~60s–70s` past `T_first_attempt`**. Timeout (`15s`): Attempt #4 ends at `67s < 5` attempts -> Attempt #5 runs `75s..90s`, deleting at **`~90s` past `T_first_attempt`** (`+ Q_initial_lag`). Step 7B's `15s–20s` and `T_deadline + 75s` claims remain revoked. |
| **Q7. Official Docs & Exact Quotes** | **`[DOCUMENTED FACT]`** | Direct Google Cloud Tasks REST v2 & Firebase SDK references and exact verbatim quotations provided in `§2`. |
| **Q8. Firebase vs. REST Field Mismatches** | **`[DOCUMENTED FACT]` — 4 Concrete Mismatches Found** | Steps 7A/7B mixed REST `maxRetryDuration: "60s"` and per-task `dispatchDeadline: "15s"` into `onTaskDispatched({ retryConfig })`, and flattened `maxConcurrentDispatches`. Corrected TypeScript contract locked in `§4`. |
| **Step 7C `§3.3` TX Order & `nextDeadlineAt`** | **`PARTIAL` -> `PASS` (Refined in `§5`)** | Identified chronological edge case (`oppDisconnectMs < syncDeadlineMs`) and round-boundary dual-offline gap (`~5 min` vs `~12.5s`), resolved via `min(activeDeadlines)` TX invariant. |

---

## 1. Independent Verification of Critical Questions 1–6

### Q1. `maxAttempts = 5` and `maxRetryDuration = "60s"` Termination Semantics (`AND` vs. `OR`)
- **`[DOCUMENTED FACT]`:** Google Cloud Tasks evaluates retry termination using **logical `AND`**, not logical `OR`. Cloud Tasks stops retrying and deletes a failed task **only when both** `attempts >= maxAttempts` **and** `elapsed_since_first_attempt >= maxRetryDuration` are true (or an attempt returns HTTP `2xx`).
- Neither threshold alone terminates retries unless the other threshold is explicitly set to unlimited (`maxAttempts = -1` or `maxRetryDuration = "0s"`).

### Q2. Is `maxAttempts` a True Hard Maximum on Total Attempts?
- **`[DOCUMENTED FACT]` / `[VERIFIED CALCULATION]`:** **No.** `maxAttempts = 5` acts only as a **minimum attempt floor** whenever `maxRetryDuration = "60s"` has not yet elapsed when Attempt #5 fails!
- Specifically, with `minBackoffSeconds = 1`, `maxBackoffSeconds = 10`, `maxDoublings = 3`:
  - Backoffs between Attempts 1..5 are `1s, 2s, 4s, 8s` (`15s` cumulative backoff).
  - Whenever HTTP requests fail faster than `~9s` each (typical `0.1s–1s` application `5xx` or immediate `503`), Attempt #5 finishes at `~15.5s–20s < 60s`.
  - Because `elapsed < maxRetryDuration (60s)`, **Attempt #6, #7, #8, #9 (and potentially #10)** **ARE dispatched** every `maxBackoffSeconds = 10s` until `>= 60s` has passed since Attempt #1!
  - Conversely, `maxAttempts` acts as an attempt floor in the *reverse* direction too: if slow `15s` timeouts exhaust `60s` after only 4 attempts (`67s`), Attempt #5 is still permitted after `60s` because `attempts = 4 < 5`.

### Q3. Exact Retry Clock Origin (`T_first_attempt`)
- **`[DOCUMENTED FACT]`:** `maxRetryDuration` is measured strictly **from when the task was first attempted (`T_first_attempt`)** — **NOT** from `createTime` (when `queue.enqueue()` succeeded) and **NOT** from `scheduleTime` (`T_deadline = T_claim + 1.2s/6.0s`).
- **`[VERIFIED CALCULATION]`:** Let `T_first_attempt = T_deadline + Q_initial_lag`, where `Q_initial_lag >= 0` is Cloud Tasks queue dispatch/scheduling latency between `scheduleTime` (`T_deadline`) and Attempt #1 dispatch.
  - Because `Q_initial_lag` is an **`[ASSUMPTION / UNVERIFIED]`** managed-service latency (`~0.2s–3s` typical under healthy regional load, higher during queue contention or outages), tying any guaranteed ceiling to `T_deadline` (like `T_deadline + 75s`) is invalid.

### Q4. Does `maxRetryDuration` Interrupt an In-Flight HTTP Attempt?
- **`[DOCUMENTED FACT]`:** **No.** `maxRetryDuration` is evaluated *after* a failed attempt finishes (or times out via `dispatchDeadline`) to decide whether to schedule the *next* retry.
- An attempt dispatched at `T_first_attempt + 59.9s` (or `T_first_attempt + 75s` when `attempts < 5`) is **not aborted** when `T_first_attempt + 60s` passes on the wall clock; it continues executing up to its own `dispatchDeadline` (`15s`).

### Q5. Exact Behavior of `dispatchDeadline = "15s"` (`TaskOptions.dispatchDeadlineSeconds: 15`)
- **`[DOCUMENTED FACT]`:**
  - `dispatchDeadline` is a **per-Task `HttpRequest` timeout**, NOT a queue `RetryConfig` field.
  - For **HTTP target queues** (including Firebase Cloud Functions 2nd Gen `onTaskDispatched`), the valid range is **15 seconds to 30 minutes (`1800s`)**, and the default if omitted is **10 minutes (`600s`)**.
  - When `15s` elapses without a complete HTTP response from the Cloud Run worker, Cloud Tasks cancels its outbound HTTP wait, classifies the attempt as a **`DEADLINE_EXCEEDED`** failure, and feeds it back into `RetryConfig` (`maxAttempts` & `maxRetryDuration`).
  - **Worker Socket Caveat (`[DOCUMENTED FACT]`):** Cancelling the HTTP request stops Cloud Tasks from listening for a response, **but does not guarantee the Node.js 22 handler inside Cloud Run stops mid-execution immediately** unless aborted/timed out internally. Therefore:
    - Set `dispatchDeadlineSeconds: 15` on `.enqueue(..., { dispatchDeadlineSeconds: 15 })` (`15s` minimum HTTP cutoff),
    - Set worker Cloud Function `timeoutSeconds: 30` (`>= dispatchDeadline`, per Google's recommendation that worker/handler timeouts behave cleanly without leaving long runaway processes), AND bound internal Firestore transactions cleanly (`<= 10s`).

### Q6. Recalculated Fast-Failure & Timeout-Bound Timelines (`maxAttempts = 5`, `minBackoff = 1s`, `maxBackoff = 10s`, `maxDoublings = 3`, `maxRetryDuration = 60s`, `dispatchDeadline = 15s`)

#### Case A — Fast-Failure `5xx` Timeline (`L_http ≈ 0.5s` per attempt; `[VERIFIED CALCULATION]`)
- `Attempt 1`: `t = 0.0s .. 0.5s` (`attempts = 1 < 5`, `elapsed = 0.5s < 60s`) -> wait `min(1 × 2^0, 10) = 1s`
- `Attempt 2`: `t = 1.5s .. 2.0s` (`attempts = 2 < 5`, `elapsed = 2.0s < 60s`) -> wait `min(1 × 2^1, 10) = 2s`
- `Attempt 3`: `t = 4.0s .. 4.5s` (`attempts = 3 < 5`, `elapsed = 4.5s < 60s`) -> wait `min(1 × 2^2, 10) = 4s`
- `Attempt 4`: `t = 8.5s .. 9.0s` (`attempts = 4 < 5`, `elapsed = 9.0s < 60s`) -> wait `min(1 × 2^3, 10) = 8s` *(3 doublings used)*
- `Attempt 5`: `t = 17.0s .. 17.5s` (`attempts = 5 >= 5` **MET**, **`elapsed = 17.5s < 60s` NOT MET!**) -> **Continues!** wait `10s` (`maxBackoffSeconds`)
- `Attempt 6`: `t = 27.5s .. 28.0s` (`elapsed = 28.0s < 60s`) -> wait `10s`
- `Attempt 7`: `t = 38.0s .. 38.5s` (`elapsed = 38.5s < 60s`) -> wait `10s`
- `Attempt 8`: `t = 48.5s .. 49.0s` (`elapsed = 49.0s < 60s`) -> wait `10s`
- `Attempt 9`: `t = 59.0s .. 59.5s` (`elapsed = 59.5s < 60s`) -> wait `10s`
- `Attempt 10`: `t = 69.5s .. 70.0s` (**`attempts = 10 >= 5` AND `elapsed = 70.0s >= 60s` BOTH MET!**) -> **Retries stop & task is permanently deleted around `T_first_attempt + ~60s..70s`.**
*(If `L_http ≈ 0.0s`: Attempt 9 finishes around `~55.0s`, Attempt 10 finishes around `~65.0s`; if `L_http ≈ 1.0s`: Attempt 9 finishes around `~64.0s`. In ALL fast-fail cases, total attempts = **`9–10` (`> maxAttempts = 5`)** and deletion occurs at **`~T_first_attempt + 60s..70s`**, NEVER `15s–20s`!)*

#### Case B — Timeout-Bound `DEADLINE_EXCEEDED` Timeline (`L_http = 15s` per attempt; `[VERIFIED CALCULATION]`)
- `Attempt 1`: `t = 0s .. 15s` (`attempts = 1 < 5`, `elapsed = 15s < 60s`) -> wait `1s`
- `Attempt 2`: `t = 16s .. 31s` (`attempts = 2 < 5`, `elapsed = 31s < 60s`) -> wait `2s`
- `Attempt 3`: `t = 33s .. 48s` (`attempts = 3 < 5`, `elapsed = 48s < 60s`) -> wait `4s`
- `Attempt 4`: `t = 52s .. 67s` (`elapsed = 67s >= 60s` **MET**, **`attempts = 4 < 5` NOT MET!**) -> **Continues!** wait `8s`
- `Attempt 5`: `t = 75s .. 90s` (**`attempts = 5 >= 5` AND `elapsed = 90s >= 60s` BOTH MET!**) -> **Retries stop & task is permanently deleted around `T_first_attempt + 90s` (`= T_deadline + Q_initial_lag + 90s`).**
*(Notice why Step 7B's `T_exhausted <= T_deadline + 75s` claim was false: `Attempt 5` runs `75s..90s` past `T_first_attempt`! Even worse: a mixed `15s` timeout on Attempt 1–3 followed by fast `5xx` or vice versa creates intermediate completion points anywhere up to `~90s+` past `T_first_attempt`.)*

#### Case C — Mixed Slow/Hang + Fast Failure Example (`~11s` per attempt; `[VERIFIED CALCULATION]`)
- `Attempt 1 (0..11s) + 1s + Attempt 2 (12..23s) + 2s + Attempt 3 (25..36s) + 4s + Attempt 4 (40..51s) + 8s = 59s`.
- `Attempt 5` starts at `59s` (`< 60s`), hangs for full `dispatchDeadline = 15s`, finishing at `59s + 15s = 74s` (`attempts = 5 >= 5 && elapsed = 74s >= 60s`).
- Shows why healthy task deletion spans **`~60s..90s` past `T_first_attempt`** (`= T_deadline + Q_initial_lag + 60s..90s`), with **zero hard GCP SLA ceiling** if `Q_initial_lag` spikes or `dispatchDeadline` is left at its `600s` default.

#### Case D — Independent Reaper vs. Sequential Post-Deletion Recovery (`[VERIFIED CALCULATION]` + `[ASSUMPTION / UNVERIFIED]`)
- **If `>= 1` player stays online (`aboHeartbeat` 2.5s):** Operational target **`~2.5s–10.0s` past `T_deadline`**, independent of Cloud Tasks deletion.
- **If both players are offline (`aboSweepOverdueDeadlines` `every 1 minutes`):**
  - *Normal Independent Overlap (reaper healthy while task worker fails):* `W_cron (0..60s) + J_sched (~1–15s unverified) + E_reaper (~1–45s)` = **`~62s–120s`** single-batch illustrative operational target (`+ 60s` per batch overflow `> 100` docs).
  - *Sequential Post-Deletion Envelope (if reaper ran only after `T_deleted` or correlated worker/first-tick failure):* `T_deleted (T_deadline + Q_initial_lag + ~60s..90s) + W_cron (0..60s) + J_sched (~1–15s) + E_reaper (~1–45s)` = **`~122s–210s+ + Q_initial_lag`** illustrative single-batch envelope (**NOT a guaranteed maximum**).

---

## 2. Q7 — Official Google Cloud & Firebase Documentation References & Exact Quotations

1. **Google Cloud Tasks REST API v2 — `RetryConfig` (`projects.locations.queues`):**
   - **Reference:** `https://cloud.google.com/tasks/docs/reference/rest/v2/projects.locations.queues#RetryConfig` *(backed by `google/cloud/tasks/v2/queue.proto`)*
   - **Exact Supporting Quotations:**
     - **AND Termination & Deletion:**
       > `"Cloud Tasks stops retrying only when maxAttempts and maxRetryDuration are both satisfied, or when the task is successfully executed. When the task has been attempted maxAttempts times and when the maxRetryDuration time has passed, no further attempts are made, and the task is deleted."`
     - **`maxAttempts` Definition:**
       > `"Number of attempts per task, including the first attempt (if the first attempt fails, there will be maxAttempts - 1 retries)."` *(Valid `>= -1`; `-1` indicates unlimited attempts.)*
     - **`maxRetryDuration` Clock Origin:**
       > `"If positive, specifies the time limit for retrying a failed task, measured from when the task was first attempted."` *(A zero `"0s"` indicates unlimited duration.)*

2. **Google Cloud Tasks REST API v2 — `Task.dispatchDeadline` (`projects.locations.queues.tasks`):**
   - **Reference:** `https://cloud.google.com/tasks/docs/reference/rest/v2/projects.locations.queues.tasks#Task` *(and `HttpRequest` / `target.proto`)*
   - **Exact Supporting Quotations:**
     - **Timeout, Retry, & Un-aborted Worker Behavior:**
       > `"The deadline for requests sent to the worker. If the worker does not respond by this deadline then the request is cancelled and the attempt is marked as a DEADLINE_EXCEEDED failure. Cloud Tasks will retry the task according to the RetryConfig. Note that when the request is cancelled, Cloud Tasks will stop listening for the response, but whether the worker stops processing depends on the worker. For example, if the worker is stuck, it may not react to cancelled requests."`
     - **HTTP Limits (`[DOCUMENTED FACT]`):** Default **`10 minutes`** (`600s`); allowed HTTP target interval **`15 seconds` to `30 minutes`** (`15s` to `1800s`).

3. **Firebase Cloud Functions (2nd Gen) — `firebase-functions/v2/tasks` `RetryConfig`:**
   - **Reference:** `https://firebase.google.com/docs/reference/functions/2nd-gen/tasks.md` (`tasks.RetryConfig` & `tasks.onTaskDispatched`)
   - **Exact Supporting Quotations:**
     - **`onTaskDispatched`:** `"Creates a handler for tasks sent to a Google Cloud Tasks queue."`
     - **`tasks.RetryConfig.maxRetrySeconds`:** `"Maximum amount of time for retrying failed task. If left unspecified will retry indefinitely."`
     - **Defaults (`firebase-functions/v2/tasks`):** `maxAttempts` defaults to `3`; `minBackoffSeconds` defaults to `0.1`; `maxBackoffSeconds` defaults to `3600`; `maxDoublings` defaults to `16`; `maxRetrySeconds` defaults to indefinite (relying on `maxAttempts`).

4. **Firebase Admin Node.js SDK — `firebase-admin/functions` `TaskOptions` & `DeliverySchedule`:**
   - **Reference:** `https://firebase.google.com/docs/reference/admin/node/firebase-admin.functions.taskoptions`
   - **Exact Supporting Signature Quotation:**
     > `export type TaskOptions = DeliverySchedule & TaskOptionsExperimental & { dispatchDeadlineSeconds?: number; id?: string; headers?: Record<string, string>; };`
   - **`DeliverySchedule` Union (`[DOCUMENTED FACT]`):** Mutually exclusive `DelayDelivery` (`scheduleDelaySeconds?: number`) or `AbsoluteDelivery` (`scheduleTime?: Date`).

---

## 3. Q8 — SDK & API Schema Mismatches Across Steps 7A/7B (Must Fix in Stage 3)

Inspecting **Step 7A `§1.3`** and **Step 7B `§1.3`** against official Firebase & Cloud Tasks v2 schemas exposes **four configuration mismatches** that MUST be corrected in `functions-animal-battle/src/tasks.ts` (Phase 3A):

| Concept | Cloud Tasks REST API v2 | Firebase Functions v2 (`onTaskDispatched` `TaskQueueOptions`) | Firebase Admin SDK (`queue.enqueue(data, TaskOptions)`) | Defect in Step 7A / 7B Prose & Exact TypeScript Fix |
|---|---|---|---|---|
| **1. Retry Time Limit** | `Queue.retryConfig.maxRetryDuration`: string (`"60s"`) | `retryConfig.maxRetrySeconds`: **`number`** (`60`) | *(Queue-level only; not in `TaskOptions`)* | Step 7A `§1.3` & Step 7B `§1.3` wrote `maxRetryDuration: "60s"` directly in worker config. **Stage 3 must use `maxRetrySeconds: 60`!** |
| **2. Per-Request HTTP Deadline** | `Task.dispatchDeadline`: string (`"15s"`; default `"600s"`) | *(Not exposed in `TaskQueueOptions` / `retryConfig`; worker uses `timeoutSeconds: 30`)* | **`TaskOptions.dispatchDeadlineSeconds`: `number`** (`15`; `[15..1800]`) | Step 7B `§1.3` listed `dispatchDeadline: "15s"` alongside `RetryConfig` fields. **Stage 3 must pass `dispatchDeadlineSeconds: 15` on EVERY `queue.enqueue(...)` call**, and keep worker `timeoutSeconds: 30`! |
| **3. Concurrency Limit** | `Queue.rateLimits.maxConcurrentDispatches`: int | **`rateLimits: { maxConcurrentDispatches: 50 }`** *(nested object)* | *(Queue-level only)* | Step 7A `§1.3` listed `maxConcurrentDispatches: 50` flat next to `retryConfig` keys. **Stage 3 must nest inside `rateLimits: { maxConcurrentDispatches: 50 }`.** |
| **4. Task Identity & Schedule** | `Task.name`: full resource path; `Task.scheduleTime`: RFC 3339 string | *(Handled by Admin SDK)* | **`id: syncTaskKey`**, **`scheduleTime: deadlineDate`** (`Date`, mutually exclusive w/ `scheduleDelaySeconds`) | Confirm `.enqueue(payload, { id: taskKey, scheduleTime: deadline.toDate(), dispatchDeadlineSeconds: 15 })` maps cleanly without mixing `scheduleDelaySeconds` & `scheduleTime`. |

*(Also `[DOCUMENTED FACT]`: Omitting `retryConfig` fields in `onTaskDispatched` falls back to Firebase SDK defaults — `maxAttempts: 3, maxBackoffSeconds: 3600, maxRetrySeconds: undefined` — so all 5 `retryConfig` properties MUST be declared explicitly in `functions-animal-battle/src/tasks.ts`!)*

---

## 4. Independent Audit of Step 7C `§3.3` (Transaction Ordering, Fallback `nextDeadlineAt`, & Races)

### 4.1 Overdue `SELF_KO` vs. Disconnect Transaction Ordering Audit (`Step 7A §2.4` + `Step 7C §3.3`)
- **Confirmed Valid Mechanism:** When an expired `syncDeadlineAt` (`Step 2`) resolves Round 1 or Round 2 by crediting the `SELF_KO` round (`status` stays `'active'`, `koClaims` cleared), immediately running **Dual-Disconnect (`Step 3`) / Single-Disconnect (`Step 4`)** inside the **same transaction** prevents a dead match (where both players disconnected after `SELF_KO` fired) from advancing silently into Round 2 with no active clients.
- **Chronological Overlap Edge Case Identified:** Consider Round 2 (`p2RoundWins == 1`) where P2 stopped heartbeating at `T = 88.0s` (`oppDisconnectCutoff = 100.5s`, ready), while P1 emits `SELF_KO` at `T = 100.0s` (`syncDeadlineAt = 101.2s`), and TX executes at `T = 102.0s`.
  - Notice `oppDisconnectCutoff (100.5s) <= syncDeadlineAt (101.2s)`: P2 **already breached the disconnect cutoff `0.7s` before `syncDeadlineAt` expired**!
  - If `Step 2` runs blindly before `Step 4`, `p2RoundWins` hits `2`, terminating the match (`status = 'finished'`) and awarding a `2–0` KO victory to **already-disconnected P2** before `Step 4` ever runs!
- **Required Chronological Tie-Break Rule (Refinement for Stage 3 TX):**
  - Check **Dual-Disconnect** (`both >= thresh`) first if **both** `disconnectCutoff(p1)` and `disconnectCutoff(p2)` are `<= syncDeadlineAtMs` (neither player was alive when KO expired).
  - For single disconnect vs. overdue `SELF_KO`: if the *non-`SELF_KO` opponent's* disconnect cutoff (`effectiveOppSeenMs + thresh(opp)`) elapsed **strictly before** `syncDeadlineAtMs` (`oppDisconnectMs < syncDeadlineAtMs`), resolve **Single-Player Disconnect (`winnerUid = selfKoSender`)** instead of handing a match win to a disconnected player! Otherwise (`syncDeadlineAtMs <= oppDisconnectMs`), resolve `Step 2` (`SELF_KO`) first, then re-evaluate disconnect if `status` remains `'active'`.

### 4.2 Required Fallback `nextDeadlineAt` Behavior
Comparing Step 7C `§3.3` (`roundAnchorMs + roundTimeOverFloorMs + 5_000`) vs. full lifecycle protection:
- **Gap Identified if `nextDeadlineAt` Uses Only Round Timeout (`~308s–310s`):** If both players crash mid-round right after advancing to Round 2 (when `koClaims == null`), setting `nextDeadlineAt = roundAnchor + 308.05s` leaves `nextDeadlineAt` `~5 minutes` in the future — so the `1-minute` reaper will NOT pick up the dual-offline match until `~5–6 minutes` later, even though both players exceeded `12.5s` disconnect cutoff at `+12.5s`!
- **Required Binding `nextDeadlineAt` Invariant (`computeNextDeadlineAt(matchState)`):**
  Inside **every** match-mutating Firestore transaction (`findOrCreate`, `joinRoom`, `heartbeat`, `acquireEpoch`, `reportRoundKo`, `koTaskWorker`, `reaper`):
  1. **When `match.status !== 'active'`:** `nextDeadlineAt = null`.
  2. **When `match.status === 'active'`:** `nextDeadlineAt` MUST **NEVER be `null`**, and MUST equal the **minimum** active server deadline:
     ```ts
     nextDeadlineAt = minNonNull(
       match.koClaims?.syncDeadlineAt,
       match.koClaims?.disputeDeadlineAt,
       match.koClaims?.disconnectTargetAt, // AWAITING_DISCONNECT_OR_ACK
       Timestamp.fromMillis(effectiveP1SeenMs + thresh(p1)),
       Timestamp.fromMillis(effectiveP2SeenMs + thresh(p2)),
       Timestamp.fromMillis(roundAnchorMs + roundTimeOverFloorMs + 5_000)
     )
     ```
  - **Why This Works Cleanly (`0` Extra Reads/Writes):** Because `aboHeartbeat` (`2.5s`) and `aboAcquireMatchSessionEpoch` already execute inside `db.runTransaction(...)` to stamp `p*LastSeenAt` and sweep deadlines, `computeNextDeadlineAt` reads both `p1LastSeenAt` & `p2LastSeenAt` inside the same TX, advances `nextDeadlineAt` seamlessly (`+12.5s`/`+18.5s`) while players are live, **guarantees dual-offline detection at `12.5s/18.5s + reaper` even mid-round**, and guarantees `1.2s`/`6.0s` KO deadlines are never masked by a `12.5s` or `308s` timestamp!
  - **TX Contention Note (`[ASSUMPTION / UNVERIFIED]`):** Two clients hitting `aboHeartbeat` every `2.5s` (`~0.8 writes/s` aggregate per match doc) stay below Firestore's `1 write/sec/doc` soft contention guideline; optimistic TX retry handles rare exact-tick collisions, and Stage 5 Canary monitoring should confirm low TX `ABORTED` rates.

### 4.3 Conflicting Deadlines & Race Conditions Summary
1. **`aboHeartbeat` vs. `aboReportRoundKo` Overwrite Race:** Prevented completely because **both** run inside Firestore `db.runTransaction(...)` and compute `nextDeadlineAt` via `minNonNull(...)` — a heartbeat can never overwrite an earlier `1.2s` `syncDeadlineAt` or `6.0s` `disputeDeadlineAt` with `+12.5s`.
2. **Round `time_over` Ceiling (`308s–310s`) vs. Active `koClaims`:** Protected by `Step 7A §2.4` priority order (`Steps 2–6` evaluate KO/dispute/disconnect before `Step 7 time_over`), `aboClaimTimeOver` returning `ko_resolution_pending` while `koClaims != null`, and the `+5_000ms` grace on the reaper's fallback round deadline so live clients have `5s` to submit `aboClaimTimeOver` first.
3. **Concurrent `aboResolveKoSyncTask` / `aboResolveKoDisputeTask` / `aboSweepOverdueDeadlines` / `aboHeartbeat`:** Serialized by Firestore TX + `status === 'active' && settledAt == null` + `koClaims.koEpoch === payload.koEpoch`; stale workers exit no-op and return HTTP `200 OK` (zero retry storms).
4. **Deadlock Check on In-Flight Attempt #5 Timeout (`90s`) vs. Reaper (`~62s–120s`):** If `aboSweepOverdueDeadlines` settles the match at `~70s` while Cloud Tasks Attempt #5 is still queued/running for `90s`, Attempt #5 enters TX, sees `status === 'finished'` (or `koEpoch` bumped), exits no-op, and returns `200 OK`, deleting the task cleanly.

---

## 5. Final Independent Verification Status

- **Cloud Tasks Retry Semantics (`Q1–Q8`):** **`PASS` *(Verified Against Official Google Cloud Tasks v2 & Firebase Docs)***
- **Step 7C `§3.3` TX Order & `nextDeadlineAt` (`§4`):** **`PASS` *(Chronological Tie-Break & `minNonNull` Invariant Specified for Stage 3)***
- **Preservation of Steps 7, 7A, 7B, 7C & Codebase:** **`PASS` *(Zero Physical Edits; Zero Code/Rules/Cloud Changes)***
- **Gate Status:** **Stage 1 Documentation Complete (`PASS`)** | **Stages 2–6 (`BLOCKED` pending owner review and explicit Gate A authorization)**.

**PHASE 3B R2 STEP 7D CLOUD TASKS RETRY SEMANTICS INDEPENDENT VERIFICATION COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, EXISTING REPORTS (STEPS 7–7C), OR FIREBASE/GCP RESOURCES MODIFIED.**
