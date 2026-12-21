# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7H: TEST T3 DETERMINISTIC TIMING CORRECTION

**Correction Date (UTC):** 2026-12-17T15:16:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY TEST DESIGN CORRECTION (NO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE, CONFIG, BACKUPS, EXISTING REPORTS STEPS 7–7G, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Immutable Baseline Reports (Physically Unchanged):**
- `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
- `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
- `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
- `PHASE3B_R2_STEP7C_FINAL_TECHNICAL_VALIDATION_FULL.md` (`24,472 B`)
- `PHASE3B_R2_STEP7D_CLOUD_TASKS_SEMANTICS_VERIFICATION_FULL.md` (`25,554 B`)
- `PHASE3B_R2_STEP7E_MAXATTEMPTS_FINAL_RESOLUTION_FULL.md` (`18,415 B`)
- `PHASE3B_R2_STEP7F_FINAL_RETRY_DISPATCH_BOUNDARY_VERIFICATION_FULL.md` (`15,142 B`)
- `PHASE3B_R2_STEP7G_STAGE5_TEST_OBSERVABILITY_AND_EVIDENCE_CORRECTION_FULL.md` (`12,440 B`)

**Document Precedence Hierarchy:**
> **`Step 7H (Test T3 Deterministic Timing Design)` > `Step 7G (Observability & Evidence Reclassification)` > `Step 7F` > `Step 7E` > `Step 7D` > `Step 7C` > `Step 7B` > `Steps 7 & 7A` > `Steps 1–6`**

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Correction Summary

Step 7G (`§2.2`) proposed **Test T3** to verify whether Cloud Tasks cancels an already-in-flight HTTP request when `maxRetryDuration = "60s"` expires, but left the timing non-reproducible: under `minBackoffSeconds = 1` fast `500`s, Attempts `1..4` finish by `~8.5s`, launching Attempt #5 around `~17s` (never `~55s`), so a `20s` sleep finishes at `~37s < 60s` without crossing `maxRetryDuration`.

This Step 7H addendum defines a **mathematically reproducible isolated Stage 5 test configuration (`Test T3-LowJitter`)** that launches the target in-flight attempt at **`t ≈ 55.3s`** (`4.7s` before `T = 60.0s`) with `responseCount >= maxAttempts` **already satisfied**, sleeps `15.0s` across `T = 60.0s` to complete at **`t ≈ 70.3s`** (well inside `dispatchDeadlineSeconds = 30`), while explicitly documenting Cloud Tasks scheduling-jitter limitations and gating criteria.

---

## 1. Reproducible Isolated Queue & Worker Specification (`Test T3-LowJitter`)

*Run strictly on a temporary, non-production isolated Stage 5 test function (`aboTestT3InflightProbe`) and never on `aboResolveKoSyncTask` / `aboResolveKoDisputeTask`.*

| Parameter Layer | Exact Field / Setting | Value | Rationale |
|---|---|---|---|
| **Queue (`onTaskDispatched` `retryConfig`)** | `maxAttempts` | **`2`** | Satisfied early (`Attempt #2` finishes at `~10.2s`), so by the time Attempt #4 launches at `~55.3s`, **`responseCount = 3 >= maxAttempts (2)` is indisputably TRUE** even before `t = 60s` expires mid-flight. |
| **Queue (`onTaskDispatched` `retryConfig`)** | `maxRetrySeconds` | **`60`** | Matches production `maxRetryDuration = "60s"` boundary (`T_first_attempt + 60s`). |
| **Queue (`onTaskDispatched` `retryConfig`)** | `minBackoffSeconds` | **`10`** | First backoff `b_1 = 10s` (`10s -> 20s -> 25s`), avoiding 8 cumulative jitter hops. |
| **Queue (`onTaskDispatched` `retryConfig`)** | `maxBackoffSeconds` | **`25`** | Caps `b_3 = min(40s, 25s) = 25s` so `10s + 20s + 25s = 55.0s` exactly (`~4.7s` margin under `60s`). |
| **Queue (`onTaskDispatched` `retryConfig`)** | `maxDoublings` | **`2`** | Doubles twice (`10s -> 20s`), then caps cleanly at `25s`. |
| **Queue (`onTaskDispatched` `rateLimits`)** | `maxConcurrentDispatches` | **`5`** | Dedicated isolated probe queue (`--log-sampling-ratio=1.0`). |
| **Task (`queue.enqueue` `TaskOptions`)** | `dispatchDeadlineSeconds` | **`30`** | HTTP request timeout (`30s` > `15s` handler sleep, `+15s` safety margin; target `dispatchDeadline` expires at `~85.3s`, **`+25.3s` AFTER `60s`**). |
| **Task (`queue.enqueue` `TaskOptions`)** | `id` | **`"test-t3-inflight-1"`** | Single idempotent probe task; enqueued immediately (`scheduleDelaySeconds: 0`) after a pre-warm ping so cold start doesn't skew Attempt #1. |
| **Worker (`onTaskDispatched`)** | `timeoutSeconds` | **`45`** | Cloud Run worker timeout (`45s` > `30s` `dispatchDeadlineSeconds` > `15s` sleep). |

---

## 2. Handler Behavior & Expected Request Start / Completion Timeline

Assume `0.1s` handler processing overhead per fast-fail response (`L_fast = 0.1s`) and baseline `0s` queue jitter (`[VERIFIED CALCULATION]`; live GCP jitter analyzed in `§4`):

| Attempt # | `X-CloudTasks-TaskRetryCount` | Handler Action | Expected Request Start (`t_start` from `T_first_attempt`) | Expected Request End (`t_end` from `T_first_attempt`) | Completed `attempts >= 2`? | `elapsed >= 60s`? | Next Backoff (`b_k`) |
|---|---|---|---|---|---|---|---|
| **#1** | `0` | Return HTTP `500` immediately (`~0.1s`); record `T_first_attempt = Date.now()` in Firestore probe doc | **`0.0s`** | **`0.1s`** | No (`1 < 2`) | No (`0.1s`) | `10s` |
| **#2** | `1` | Return HTTP `500` immediately (`~0.1s`) | **`10.1s`** | **`10.2s`** | **Yes (`2 >= 2`)** | No (`10.2s`) | `20s` |
| **#3** | `2` | Return HTTP `500` immediately (`~0.1s`) | **`30.2s`** | **`30.3s`** | **Yes (`3 >= 2`)** | No (`30.3s`) | `min(40, 25) = 25s` |
| **#4 *(Target)*** | **`3`** | Verify `elapsed_start = Date.now() - T_first_attempt`; **`await sleep(15_000)`**, then return **HTTP `200 OK`** + log `elapsed_end` | **`55.3s`** | **`70.3s`** *(if not canceled at `60.0s`)* | **Yes (`3` prior failures, `4`th dispatched)** | **Crosses `60.0s` mid-sleep!** | *(None if `200 OK`)* |

*(Note: Notice why `T_first_attempt` starts when Attempt #1 arrives at Cloud Tasks dispatch; recording `T_first_attempt` on `retryCount == 0` in the worker approximates Cloud Tasks' `firstAttempt.dispatchTime`, and `tasks.get` / `AttemptDispatch` logs provide exact server-side `firstAttempt.dispatchTime` and `scheduleTime` for exact reconciliation!)*

---

## 3. Mathematical Verification of All Boundary Constraints (`[VERIFIED CALCULATION]`)

Let `J_total` = total cumulative Cloud Tasks scheduling/network/cold-start overhead accumulated across Attempt #1 (`L_fast = 0.1s` × `3` = `0.3s` included in `55.3s`, plus any extra `Q_hop` drift):

1. **Target Request Starts Before `T = 60s`:**
   - Baseline start: `t_start = 0.1 + 10 + 0.1 + 20 + 0.1 + 25 = 55.3s < 60.0s` (**`4.7s` headroom**).
   - Valid whenever cumulative `3`-hop scheduling drift `J_drift < 4.7s`.
2. **Target Request Crosses `T = 60s` & Completes After `T = 60s` (If Not Canceled):**
   - Baseline end: `t_end = 55.3s + 15.0s = 70.3s > 60.0s` (**`+10.3s` past `maxRetryDuration = 60s`**).
   - Even if target starts early at `50.0s` (zero extra latency): `50.0s + 15.0s = 65.0s > 60.0s`.
3. **Target Request Remains Strictly Within `dispatchDeadlineSeconds = 30` (Even With Drift):**
   - Handler duration is **`15.0s < 30.0s` (`+15.0s` headroom)** and **`< 45.0s` Cloud Run `timeoutSeconds` (`+30.0s` headroom)**.
4. **`dispatchDeadline` Cannot Trigger Before `maxRetryDuration = 60s` Boundary:**
   - `Attempt #1..#3` last **`~0.1s << 30.0s`**.
   - Target `Attempt #4` `dispatchDeadline` cutoff sits at **`t_start + 30.0s ≈ 85.3s`** (`>= 55.0s + 30.0s = 85.0s`), which is **`+25.3s` AFTER `maxRetryDuration = 60.0s`**. Therefore `DEADLINE_EXCEEDED` **cannot** preempt `t = 60.0s`.

---

## 4. Documented Limitations, Safe Alternative Validation Guard, & Unverified Behavior

### 4.1 Explicit Cloud Tasks Scheduling Limitation (`[DOCUMENTED FACT]` & `[ASSUMPTION / UNVERIFIED]`)
- **No Guaranteed Sub-Second Wall-Clock Dispatch SLA:** Google Cloud Tasks documentation does **not** guarantee zero backoff jitter, zero queue throttling, or exact second `55.3s` dispatch timing. Cloud Tasks backoff delays are scheduling lower bounds subject to internal queue dispatch latency and Cloud Run instance warmup (`[ASSUMPTION / UNVERIFIED]`).
- Therefore, **neither `55.3s` nor any static retry configuration can *guarantee* in advance** that `Attempt #4` lands inside `[50.0s, 58.0s]` on every live run under unpredictable GCP load. We explicitly do **not** invent or claim a deterministic exact-second scheduling guarantee.

### 4.2 Safe Alternative / Self-Validating Test Design (`Stage 5 Canary`)
To prevent silent timing drift from invalidating Test T3's conclusion in Stage 5:
1. **Pre-Warm Worker:** Invoke the test HTTP function once ~`5s` before enqueueing `"test-t3-inflight-1"` so `Attempt #1..#4` avoid Node.js 22 cold starts.
2. **Self-Gating Window Check on `retryCount = 3` (`Attempt #4`):**
   - Measure `elapsed_at_start = firstAttemptDispatchTime -> Attempt4DispatchTime` (from `Task.firstAttempt` / `AttemptDispatch` logs).
   - **Valid Probe Gate:** Accept the run **ONLY if `50_000ms <= elapsed_at_start <= 58_000ms`**.
   - If `elapsed_at_start >= 58_000ms` (or Attempt #4 was suppressed at `t >= 60s`), mark that run **`INCONCLUSIVE_QUEUE_DRIFT`**, inspect `AttemptDispatch` timestamps, and re-run once — **never** misinterpret a drifted run as proof of mid-flight cancellation!
3. **Optional Companion Verification on Production Backoff (`1/10/3`):**
   - After `T3-LowJitter` (`10s -> 20s -> 25s`, 3 hops) settles whether `maxRetryDuration` cancels in-flight HTTP sockets, optionally run **`T3-Prod` (`maxAttempts: 5, minBackoffSeconds: 1, maxBackoffSeconds: 10, maxDoublings: 3, dispatchDeadlineSeconds: 30`)** where fast `500`s on `retryCount = 0..7` put `Attempt #9` at `~55.8s` (`8` hops) sleeping `15s` (gated by the same `50s <= elapsed_at_start <= 58s` check) to double-check production queue parameters.

### 4.3 What Remains Unverified Until Stage 5 Execution
- Whether Cloud Tasks keeps Attempt #4's HTTP socket open past `t = 60.0s` until HTTP `200` at `~70.3s` (confirming `[INFERENCE]`) or cancels it at `t = 60.0s`.
- Actual live `3`-hop (`T3-LowJitter`) and `8`-hop (`T3-Prod` / Models A–C) GCP queue jitter and cold-start overhead in `<DB_REGION>`.
- Exact Model A vs. Model B vs. Model C outcome (`9` vs. `10` attempts) via Step 7G's `tasks.get` (`W1` / `W2`) + `X-CloudTasks-TaskRetryCount` + `AttemptDispatch` protocol.

---

## 5. Explicitly Preserved Step 7G Conclusions & System Invariants

- **Cloud Tasks `AND` Termination Rule:** Confirmed (`maxAttempts` AND `maxRetryDuration` must both be satisfied, or attempt succeeds).
- **Attempt #10 Uncertainty:** Attempt #10 (`69.5s`) remains **unguaranteed** by public documentation (`>= 9` attempts `< 60s` verified calculation; `10`th attempt unverified `Model A` vs `Models B/C`).
- **Models A/B/C Observability Protocol (`Step 7G §1`):** Preserved intact (`X-CloudTasks-TaskRetryCount` + `stackdriverLoggingConfig.samplingRatio = 1.0` `AttemptDispatch`/`AttemptResponse` + `tasks.get` polling in `W1 = [61s..66s]` and `W2 = [72s+]`; zero assumed deletion timestamp).
- **Mid-Flight HTTP Cancellation Status (`Step 7G §2`):** Remains **`[INFERENCE — PENDING STAGE 5 VERIFICATION]`**.
- **Firebase SDK Mappings & Step 7C/7D Transaction Invariants:** `retryConfig.maxRetrySeconds: 60`, nested `rateLimits.maxConcurrentDispatches: 50`, `TaskOptions.dispatchDeadlineSeconds: 15` (on production KO queues), chronological `oppDisconnectMs < syncDeadlineAtMs` tie-break, post-`SELF_KO` Round 1->2 disconnect re-check, `minNonNull(...)` `nextDeadlineAt`, Canonical **Stages 1–6**, **Option 6B**, `enforceEpochInSync` rollback order, and strict `com.sogo.chatandmeet` / `(default)` DB isolation all remain **100% intact**.

---

## 6. Final Authorization State

- **Stage 1 (Documentation Complete — Steps 1–7H Validated):** **`PASS` *(Pending Owner Review)***
- **Stages 2–6 (Backup Creation, Gate A Local Impl, Gate A Local Tests, Gate B Cloud/Canary Deploy, Gate C Production Cutover):** **`BLOCKED`**

**PHASE 3B R2 STEP 7H COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, EXISTING REPORTS (STEPS 7–7G), `com.sogo.chatandmeet` ASSETS, OR FIREBASE/GCP RESOURCES MODIFIED.**
