# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7E: MAXATTEMPTS SEMANTICS FINAL RESOLUTION

**Resolution Date (UTC):** 2026-12-17T14:54:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY FINAL RESOLUTION (NO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE, CONFIG, BACKUPS, EXISTING REPORTS STEPS 7–7D, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Immutable Baseline Reports (Physically Unchanged):**
- `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
- `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
- `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
- `PHASE3B_R2_STEP7C_FINAL_TECHNICAL_VALIDATION_FULL.md` (`24,472 B`)
- `PHASE3B_R2_STEP7D_CLOUD_TASKS_SEMANTICS_VERIFICATION_FULL.md` (`25,554 B`)

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Resolution Verdict

This addendum resolves the apparent contradiction highlighted in **Step 7D** between:
- **Statement A (standalone `maxAttempts` field summary):** `"Number of attempts per task, including the first attempt (if the first attempt fails, there will be maxAttempts - 1 retries)."`
- **Statement B (Step 7D finding under `maxAttempts = 5`, `maxRetryDuration = "60s"`):** `maxAttempts = 5` is **not** a hard ceiling on total attempts, and **`9–10` total attempts** may occur under fast failures before retries stop.

### Conclusive Determination (`[DOCUMENTED FACT]`)
**YES — When BOTH `maxAttempts = 5` AND `maxRetryDuration = "60s"` are configured, `maxAttempts = 5` PERMITS MORE THAN FIVE TOTAL ATTEMPTS (`9–10` attempts on fast failures).**

There is **no error in Google's specification**, only an **incompletely contextualized quotation in Step 7D**:
1. Statement A describes `maxAttempts` *in isolation* (i.e., when `maxRetryDuration` is disabled/zero `"0s"` or has already elapsed by the time `maxAttempts` completes).
2. In the **very next sentences of the exact same `RetryConfig` documentation and `cloud.google.com/tasks/docs/creating-queues` guide**, Google explicitly defines **joint `AND` termination** across `maxAttempts` and `maxRetryDuration`: retries stop and the task is deleted **only after BOTH limits are satisfied** (or the task succeeds).
3. Consequently, `maxAttempts = 5` acts as a **minimum attempt floor** whenever 5 attempts finish in under `60s`, and `maxRetryDuration = "60s"` acts as a **minimum duration floor** whenever fewer than 5 attempts exceed `60s` (`Attempt #5` runs past `60s` under `15s` timeouts).
4. **Firebase SDK & Step 7C `§3.3` Findings Retained Intact:** All four Firebase Functions v2 / Admin SDK field mappings (`maxRetrySeconds: 60`, `TaskOptions.dispatchDeadlineSeconds: 15`, `rateLimits.maxConcurrentDispatches: 50`, `id` + `scheduleTime`) and the Stage 3 chronological `SELF_KO`/disconnect tie-break + `minNonNull(...)` `nextDeadlineAt` invariants remain **valid and unchanged**.

---

## 1. Authoritative Google Cloud Tasks API v2 Documentation, Protobuf Definition, & Exact Quotations

### 1.1 Official Sources Inspected
1. **Protobuf Schema:** `google/cloud/tasks/v2/queue.proto` (`google.cloud.tasks.v2.RetryConfig`) & `google/cloud/tasks/v2/task.proto` / `target.proto`
2. **REST API Reference (`RetryConfig`):** `https://cloud.google.com/tasks/docs/reference/rest/v2/projects.locations.queues#RetryConfig`
3. **REST API Reference (`Task` / `dispatchDeadline`):** `https://cloud.google.com/tasks/docs/reference/rest/v2/projects.locations.queues.tasks#Task`
4. **Official Cloud Tasks Retry Guide:** `https://cloud.google.com/tasks/docs/creating-queues`

### 1.2 Exact Surrounding Quotations (Verbatim)

- **`maxAttempts` (`google.cloud.tasks.v2.RetryConfig`, REST v2 Reference & `queue.proto`):**
  > `"Number of attempts per task, including the first attempt (if the first attempt fails, there will be maxAttempts - 1 retries)."`
  *(Field constraints: `int32`; must be `>= -1`; `-1` indicates unlimited attempts. Note: `v2beta2` proto earlier stated `"Must be > 0"`, while `v2` allows `>= -1`.)*

- **`maxRetryDuration` (`google.cloud.tasks.v2.RetryConfig`, REST v2 Reference & `queue.proto`):**
  > `"If positive, specifies the time limit for retrying a failed task, measured from when the task was first attempted."`
  *(Format: `google.protobuf.Duration` string ending in `"s"`, truncated to the nearest second; `"0s"` indicates an unlimited duration up to maximum task retention.)*

- **Joint Termination & Task Deletion Clause (`RetryConfig`, REST v2 Reference):**
  > `"Cloud Tasks stops retrying only when maxAttempts and maxRetryDuration are both satisfied, or when the task is successfully executed. When the task has been attempted maxAttempts times and when the maxRetryDuration time has passed, no further attempts are made, and the task is deleted."`

- **Cloud Tasks Queue Retry Guide (`cloud.google.com/tasks/docs/creating-queues`):**
  > `"Cloud Tasks stops retrying only after both conditions are met or the task succeeds. When the task has been attempted MAX_ATTEMPTS times and the MAX_RETRY_DURATION time has passed, no further attempts are made."`

- **`dispatchDeadline` (`Task` / `HttpRequest`, REST v2 Reference):**
  > `"The deadline for requests sent to the worker. If the worker does not respond by this deadline then the request is cancelled and the attempt is marked as a DEADLINE_EXCEEDED failure. Cloud Tasks will retry the task according to the RetryConfig. Note that when the request is cancelled, Cloud Tasks will stop listening for the response, but whether the worker stops processing depends on the worker. For example, if the worker is stuck, it may not react to cancelled requests."`
  *(HTTP Task bounds `[DOCUMENTED FACT]`: default `10 minutes` [`600s`]; valid interval `15 seconds` to `30 minutes` [`1800s`].)*

### 1.3 Why Statements A & B Do Not Contradict Each Other
- Statement A describes the **attempt counter parameter alone** when no positive `maxRetryDuration` extends retries past `maxAttempts` (e.g., when `maxRetryDuration = "0s"`, where duration is unlimited so `maxAttempts` is the sole governing stop rule).
- Statement B applies the **joint `RetryConfig` termination rule** when *both* `maxAttempts = 5` and positive `maxRetryDuration = "60s"` are configured: Cloud Tasks evaluates `(attempts >= 5) AND (now - T_first_attempt >= 60s)` after each failed attempt. Step 7D's mistake was quoting Statement A and asserting `9–10` attempts without explicitly stating that Statement A's `"maxAttempts - 1 retries"` clause is **subordinated to the joint `AND` condition whenever `maxRetryDuration > 0`**. Step 7E formally makes that subordination explicit.

---

## 2. Unambiguous Cloud Tasks Retry Termination Truth Table

Let:
- `S` = Latest attempt succeeded (`HTTP 2xx`)
- `A_cond` = `(attempt_count >= maxAttempts)` *(automatically **`TRUE`** if `maxAttempts == -1` unlimited and only positive `maxRetryDuration` bounds retries, Wait — careful! Verify sentinel handling per Google's documentation: if `maxAttempts == -1`, `maxAttempts` is **unlimited** so `maxRetryDuration` alone stops retries; if `maxRetryDuration == "0s"`, duration is **unlimited** so `maxAttempts` alone stops retries; if BOTH `-1` and `"0s"`, retries run until 365-day global retention limit!)*
- Let `Done_A = (maxAttempts == -1) ? (maxRetryDuration > 0s) : (attempt_count >= maxAttempts)` *(for bounded `maxAttempts = 5`, simply `attempt_count >= 5`)*
- Let `Done_D = (maxRetryDuration == 0s) ? (maxAttempts >= 1) : (elapsed_from_first_attempt >= 60s)` *(for bounded `maxRetryDuration = "60s"`, simply `elapsed >= 60s`)*

### 2.1 Truth Table for Our Bounded Configuration (`maxAttempts = 5`, `maxRetryDuration = "60s"`)

| Case | Attempt Succeeded (`S`) | `attempt_count >= 5` (`A_cond`) | `elapsed >= 60s` (`D_cond`) | Next Cloud Tasks Action | Task State After Evaluation | Example Scenario |
|---|---|---|---|---|---|---|
| **1** | **TRUE** (`2xx`) | Any | Any | **STOP retrying** | **Completed & removed** | Any successful TX (`sync`, `dispute`, or stale `200 OK` no-op). |
| **2** | **FALSE** (Fail/`DEADLINE_EXCEEDED`) | **FALSE** (`1..4`) | **FALSE** (`< 60s`) | **RETRY** (schedule after backoff) | **Retained in queue** | Attempt #1..#4 failing fast or timing out within `60s`. |
| **3** | **FALSE** | **TRUE** (`>= 5`) | **FALSE** (`< 60s`) | **RETRY** (schedule after backoff; **permits Attempt #6..#10+!**) | **Retained in queue** | Fast `5xx` errors (`0.5s`): Attempt #5 fails at `t = 17.5s < 60s`. |
| **4** | **FALSE** | **FALSE** (`1..4`) | **TRUE** (`>= 60s`) | **RETRY** (schedule after backoff; **permits Attempt #5 past `60s`!**) | **Retained in queue** | Timeout-bound (`15s` each): Attempt #4 fails at `t = 67s >= 60s`, only `4` attempts made. |
| **5** | **FALSE** | **TRUE** (`>= 5`) | **TRUE** (`>= 60s`) | **STOP retrying** | **Permanently DELETED** | Fast-fail Attempt #10 at `t = 70s`, OR Timeout Attempt #5 at `t = 90s`. |

### 2.2 Sentinel Reference (`-1` / `"0s"` — `[DOCUMENTED FACT]`)
- `maxAttempts = 5, maxRetryDuration = "0s"`: Stops strictly at **Attempt #5** (`0` retries beyond `5`), regardless of elapsed time. *(Note: To achieve `"<= 5 attempts total"`, one would set `maxRetrySeconds: 0` or rely on omitting it — NOT `60`! However, for match KO recovery, keeping `maxRetrySeconds: 60` + `maxAttempts: 5` intentionally survives brief 60s worker hiccups rather than burning 5 fast `503`s in 16s and giving up early.)*
- `maxAttempts = -1, maxRetryDuration = "60s"`: Retries for `60s` from `T_first_attempt` regardless of attempt count, then stops after the first failure at/past `60s`.

---

## 3. Recalculated Attempt-by-Attempt Timelines (Fast, Timeout, & Mixed Failures)

**Locked Configuration:**
- Queue (`onTaskDispatched` `retryConfig`): `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetrySeconds: 60` (`maxRetryDuration: "60s"`).
- Task (`enqueue` `TaskOptions`): `dispatchDeadlineSeconds: 15` (`dispatchDeadline: "15s"`).
- Backoff sequence `b_k` after Attempt `k` fails (`[DOCUMENTED FACT]` exponential formula `min(minBackoff * 2^min(k-1, maxDoublings), maxBackoff)`):
  `b_1 = 1s`, `b_2 = 2s`, `b_3 = 4s`, `b_4 = 8s`, `b_5+ = 10s`.
- All `t` values below are measured from **`T_first_attempt = T_deadline + Q_initial_lag`** (`[VERIFIED CALCULATION]`; `Q_initial_lag` & backoff scheduling jitter are `[ASSUMPTION / UNVERIFIED]`).

### 3.1 Fast-Failure Timeline (`L_http = 0.5s` `500/503` per attempt)
| Attempt # | Execution `[start .. end]` | `attempts >= 5`? | `elapsed >= 60s`? | Joint `AND` Stop? | Next Backoff |
|---|---|---|---|---|---|
| **1** | `0.0s .. 0.5s` | No (`1`) | No (`0.5s`) | **No -> Retry** | `1s` |
| **2** | `1.5s .. 2.0s` | No (`2`) | No (`2.0s`) | **No -> Retry** | `2s` |
| **3** | `4.0s .. 4.5s` | No (`3`) | No (`4.5s`) | **No -> Retry** | `4s` |
| **4** | `8.5s .. 9.0s` | No (`4`) | No (`9.0s`) | **No -> Retry** | `8s` |
| **5** | `17.0s .. 17.5s` | **Yes (`5`)** | **No (`17.5s`)** | **No -> Retry** *(beyond `maxAttempts`!)* | `10s` |
| **6** | `27.5s .. 28.0s` | Yes (`6`) | No (`28.0s`) | **No -> Retry** | `10s` |
| **7** | `38.0s .. 38.5s` | Yes (`7`) | No (`38.5s`) | **No -> Retry** | `10s` |
| **8** | `48.5s .. 49.0s` | Yes (`8`) | No (`49.0s`) | **No -> Retry** | `10s` |
| **9** | `59.0s .. 59.5s` | Yes (`9`) | No (`59.5s`) | **No -> Retry** | `10s` |
| **10** | `69.5s .. 70.0s` | **Yes (`10`)** | **Yes (`70.0s`)** | **YES -> STOP & DELETE** | *(Deleted)* |

- **Result (`[VERIFIED CALCULATION]`):** **`10` total attempts** (if `L_http = 0.0s`, Attempt 10 finishes at `~65.0s`; if `L_http = 1.0s`, Attempt 9 finishes at `~64.0s` -> **`9` attempts**). Task deletion occurs around **`T_first_attempt + ~60s..70s`**.

### 3.2 Timeout-Bound Timeline (`DEADLINE_EXCEEDED` at `dispatchDeadline = 15s` per attempt)
| Attempt # | Execution `[start .. end]` | `attempts >= 5`? | `elapsed >= 60s`? | Joint `AND` Stop? | Next Backoff |
|---|---|---|---|---|---|
| **1** | `0s .. 15s` | No (`1`) | No (`15s`) | **No -> Retry** | `1s` |
| **2** | `16s .. 31s` | No (`2`) | No (`31s`) | **No -> Retry** | `2s` |
| **3** | `33s .. 48s` | No (`3`) | No (`48s`) | **No -> Retry** | `4s` |
| **4** | `52s .. 67s` | **No (`4`)** | **Yes (`67s`)** | **No -> Retry** *(beyond `60s`!)* | `8s` |
| **5** | `75s .. 90s` | **Yes (`5`)** | **Yes (`90s`)** | **YES -> STOP & DELETE** | *(Deleted)* |

- **Result (`[VERIFIED CALCULATION]`):** **`5` total attempts**; task deleted around **`T_first_attempt + 90s` (`= T_deadline + Q_initial_lag + 90s`)**.

### 3.3 Mixed-Failure Timelines (Fast `5xx` + `15s` Timeout Combinations; `[VERIFIED CALCULATION]`)

#### Pattern M1 — Initial Fast Cold-Start/Firestore `503`s Followed by Hung `15s` Attempts
- `Attempt 1` (`0.5s` `503`): `0.0s .. 0.5s` -> `+1s`
- `Attempt 2` (`0.5s` `503`): `1.5s .. 2.0s` -> `+2s`
- `Attempt 3` (`0.5s` `503`): `4.0s .. 4.5s` -> `+4s`
- `Attempt 4` (`15s` hang): `8.5s .. 23.5s` -> `+8s`
- `Attempt 5` (`15s` hang): `31.5s .. 46.5s` (`attempts = 5` **MET**, `elapsed = 46.5s < 60s` **NOT MET**) -> `+10s`
- `Attempt 6` (`15s` hang): `56.5s .. 71.5s` (**`attempts = 6 >= 5` AND `elapsed = 71.5s >= 60s`**) -> **STOP & DELETE at `~T_first_attempt + 71.5s`** (`6` attempts).
*(Variation: if `Attempt 6` started at `59.5s` via `+3s` extra latency and hung `15s`, deletion lands at `~T_first_attempt + 74.5s`.)*

#### Pattern M2 — Slow Start (`15s` Timeout + `11s` `5xx`) Followed by Fast `500`s Across the `60s` Threshold
- `Attempt 1` (`15s` hang): `0.0s .. 15.0s` -> `+1s`
- `Attempt 2` (`15s` hang): `16.0s .. 31.0s` -> `+2s`
- `Attempt 3` (`15s` hang): `33.0s .. 48.0s` -> `+4s`
- `Attempt 4` (`0.5s` fast `500`): `52.0s .. 52.5s` -> `+8s`
- `Attempt 5` (`0.5s` fast `500`): `60.5s .. 61.0s` (**`attempts = 5 >= 5` AND `elapsed = 61.0s >= 60s`**) -> **STOP & DELETE at `~T_first_attempt + 61.0s`** (`5` attempts).

**Combined Span Summary (`[VERIFIED CALCULATION]`):** Across fast, mixed, and timeout failures under healthy Cloud Tasks scheduling, task deletion spans **`~60s..90s` past `T_first_attempt`** (`5` to `10` total attempts) — with **no hard upper guarantee** if `Q_initial_lag` or queue scheduling jitter grows under GCP load.

---

## 4. Documented Semantics vs. Runtime Behavior Requiring Controlled Stage 5 Cloud Tasks Verification

Because the local Firebase Emulator Suite does **not** run Google's production Cloud Tasks backend, the following distinctions between `[DOCUMENTED FACT]` and live GCP runtime behavior **MUST NOT be treated as empirically proven** until executed on a real isolated test queue in **Stage 5 (Cloud Deployment / Canary)**:

1. **Firebase CLI Queue Provisioning Fidelity (`[ASSUMPTION / UNVERIFIED]`):** Verify via `gcloud tasks queues describe` after `firebase deploy --only functions:animal-battle` that `onTaskDispatched({ retryConfig: { maxAttempts: 5, minBackoffSeconds: 1, maxBackoffSeconds: 10, maxDoublings: 3, maxRetrySeconds: 60 }, rateLimits: { maxConcurrentDispatches: 50 } })` actually writes `maxAttempts: 5` and `maxRetryDuration: "60s"` (and does not silently drop fields or keep defaults).
2. **`TaskOptions.dispatchDeadlineSeconds: 15` Cutover Fidelity (`[ASSUMPTION / UNVERIFIED]`):** Confirm Admin SDK `queue.enqueue(payload, { dispatchDeadlineSeconds: 15 })` enforces a ~`15s` HTTP abort (not default `600s`) when the Cloud Run worker sleeps for `25s`, and measure whether Node.js 22 continues holding Firestore locks after Cloud Tasks closes the HTTP socket.
3. **Live Fast-Failure Attempt Count > 5 & `T_first_attempt` Truncation (`[ASSUMPTION / UNVERIFIED]`):** Force-return HTTP `500` from a non-production test task (`id = "test-ct-and-check-1"`) and count actual attempts via Cloud Logging (`X-CloudTasks-TaskRetryCount` headers `0..8/9`) plus observed deletion time vs. `maxRetryDuration` integer-second truncation (`"truncated to the nearest second"`).
4. **Actual `Q_initial_lag`, Backoff Jitter, & Cold-Start Distribution (`[ASSUMPTION / UNVERIFIED]`):** Measure `T_first_attempt - scheduleTime` and `1-minute` `aboSweepOverdueDeadlines` lag across `>= 48h` Stage 5 Canary telemetry in `<DB_REGION>`.

---

## 5. Preservation & Integrity Check of Prior Findings (`Step 7D §3 & §4`, `Step 7C §3.3`)

- **Step 7D `§3` (Q8 — Firebase SDK vs. Cloud Tasks REST Mismatches):** **CONFIRMED INTACT** (`maxRetrySeconds: 60`, `dispatchDeadlineSeconds: 15` on `enqueue`, `rateLimits: { maxConcurrentDispatches: 50 }`, explicit declaration of all 5 `retryConfig` fields, `id` + `scheduleTime`).
- **Step 7C `§3.3` & Step 7D `§4` (Transaction Ordering, Chronological Tie-Break, & `minNonNull` `nextDeadlineAt`):** **CONFIRMED INTACT** (run `Sync` chronological disconnect tie-break if `oppDisconnectMs < syncDeadlineAtMs`; re-check disconnect immediately after Round 1->2 transition inside the same TX; maintain `nextDeadlineAt = minNonNull(...)` across KO, disconnect, and `roundTimeout + 5_000` deadlines whenever `status === 'active'`).
- **Step 7D Corrections Applied ONLY Here in Step 7E:**
  1. Reconciled Step 7D's Statement A (`"maxAttempts - 1 retries"`) vs Statement B (`"9–10 attempts"`) explicitly, showing `maxAttempts = 5` is a minimum attempt floor under `AND` semantics rather than a hard cap when `maxRetryDuration = "60s"`.
  2. Added the formal 5-row Truth Table (`§2.1`) + sentinel semantics (`-1` / `"0s"`).
  3. Added explicit step-by-step fast, timeout, and mixed (`M1`, `M2`) timeline tables (`§3.1–§3.3`) and the 4 controlled Stage 5 live runtime verification checks (`§4`).
  4. **Steps 7, 7A, 7B, 7C, and 7D remain 100% physically unchanged on disk.**

---

## 6. Final Authorization State

- **Stage 1 (Documentation Complete — Steps 1–7E Validated):** **`PASS` *(Awaiting Owner Review of Step 7E)***
- **Stages 2–6 (Backup, Gate A Local Impl, Gate A Local Tests, Gate B Cloud/Canary Deploy, Gate C Production Cutover):** **`BLOCKED`**

**PHASE 3B R2 STEP 7E MAXATTEMPTS SEMANTICS FINAL RESOLUTION COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, EXISTING REPORTS (STEPS 7–7D), OR FIREBASE/GCP RESOURCES MODIFIED.**
