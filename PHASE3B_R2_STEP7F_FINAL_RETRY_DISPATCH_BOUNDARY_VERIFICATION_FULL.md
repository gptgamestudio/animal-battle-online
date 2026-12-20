# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7F: FINAL RETRY-DISPATCH BOUNDARY VERIFICATION

**Verification Date (UTC):** 2026-12-17T14:59:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY FINAL RETRY-DISPATCH BOUNDARY VERIFICATION (NO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE, CONFIG, BACKUPS, REPORTS STEPS 7–7E, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Immutable Baseline Reports (Physically Unchanged):**
- `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
- `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
- `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
- `PHASE3B_R2_STEP7C_FINAL_TECHNICAL_VALIDATION_FULL.md` (`24,472 B`)
- `PHASE3B_R2_STEP7D_CLOUD_TASKS_SEMANTICS_VERIFICATION_FULL.md` (`25,554 B`)
- `PHASE3B_R2_STEP7E_MAXATTEMPTS_FINAL_RESOLUTION_FULL.md` (`18,415 B`)

**Document Precedence Hierarchy:**
> **`Step 7F (Retry-Dispatch Boundary Correction)` > `Step 7E (MaxAttempts AND Resolution)` > `Step 7D (SDK Mismatches & TX Refinements)` > `Step 7C (Technical Validation)` > `Step 7B (Superseding Consistency Addendum)` > `Steps 7 & 7A` > `Steps 1–6`**

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Resolution Summary

Step 7E (`§3.1`) modeled the fast-failure timeline (`L_http = 0.5s`, `maxAttempts = 5`, `maxRetryDuration = "60s"`) by concluding that when **Attempt #9 fails at `T_first_attempt + 59.5s`**, a `10s` backoff schedules and dispatches **Attempt #10 at `T_first_attempt + 69.5s`** before deleting the task at `70.0s`.

An independent verification of Google Cloud Tasks API v2 REST documentation (`projects.locations.queues#RetryConfig`) and protobuf definitions (`google/cloud/tasks/v2/queue.proto`) finds that **public documentation does NOT specify whether a retry scheduled before `maxRetryDuration` (`59.5s < 60s`) whose proposed dispatch time falls after `maxRetryDuration` (`69.5s > 60s`) is dispatched (`Attempt #10`) or canceled/not scheduled (`9` attempts only)**.

Every statement below separates `[DOCUMENTED FACT]`, `[VERIFIED CALCULATION]`, and `[ASSUMPTION / UNVERIFIED]`.

| Audit Question | Verdict | Binding Conclusion (Supersedes Step 7E Attempt-Count Certainty) |
|---|---|---|
| **Q1. Pre-Dispatch Re-Evaluation of `maxRetryDuration`?** | **`[DOCUMENTED FACT]` = UNSPECIFIED IN PUBLIC DOCS** | Official REST v2 & `queue.proto` state *what* terminates retries (`maxAttempts` AND `maxRetryDuration` satisfied), **not** whether the scheduler skips scheduling if `t_next > 60s`, re-evaluates at pre-dispatch `69.5s`, or dispatches because `59.5s < 60s` at failure evaluation. |
| **Q2. Is Attempt #10 (`69.5s`) Actually Dispatched?** | **`[ASSUMPTION / UNVERIFIED]` (`9` vs `10` Attempts)** | **Cannot assert Attempt #10 is guaranteed.** Attempts `1..9` (`0.0s .. 59.0s < 60s`) **are** guaranteed to dispatch under documented `AND` rules (`>= 9` attempts `> maxAttempts = 5`); Attempt #10 (`69.5s > 60s`) is **unverified** until tested on live GCP Cloud Tasks in **Stage 5**. |
| **Q3. Effect on Timeout & Mixed Timelines?** | **`[VERIFIED CALCULATION]`** | - **Pure Timeout (`5 × 15s`):** **NOT affected** (`attempts = 4 < 5` at `67s -> 75s`, so Attempt #5 **MUST** dispatch -> exact **`5` attempts**, deleted `~90s`).<br>- **Mixed (`M1`/`M2`):** **NOT affected** when `attempts < 5` (`M2`: `5` attempts) or next dispatch `< 60s` (`M1`: `6` attempts); **IS affected** identically whenever `attempts >= 5` AND failure falls in `[50s, 60s)` so `10s` backoff crosses `60s`. |
| **Q4. Fact vs. Calculation vs. Live Test** | **`PASS`** | Explicitly partitioned in `§1–§4` with a controlled **Stage 5** live verification protocol (`§4`). |
| **Q5. Corrections to Step 7E** | **`PASS` *(In Step 7F Only)*** | Revised Step 7E's `10`-attempt / `70.0s` certainty to **`9` attempts confirmed (`<= 59.5s`), `10th` attempt (`69.5s`) conditional/unverified**, and overall fast-fail span **`~59.5s..70.0s`** (`8–10` across `L_http in [0s, 1s]`). |
| **Q6. Prior Verified Findings Preserved?** | **`PASS`** | Logical `AND` rule, Firebase SDK fields (`maxRetrySeconds: 60`, `dispatchDeadlineSeconds: 15`, `rateLimits.maxConcurrentDispatches: 50`), and Step 7C/7D TX invariants (`oppDisconnectMs < syncDeadlineAtMs`, `minNonNull` `nextDeadlineAt`) remain **100% intact**. |

---

## 1. Authoritative Evidence Check (`Q1` & `Q2`): Documented Behavior vs. Unspecified Scheduler Internals

### 1.1 Exact Text in Google Cloud Tasks API v2 & `queue.proto` (`[DOCUMENTED FACT]`)
All retry-termination behavior documented in `google/cloud/tasks/v2/queue.proto` and `https://cloud.google.com/tasks/docs/reference/rest/v2/projects.locations.queues#RetryConfig` is contained in these sentences:
- > `"Cloud Tasks stops retrying only when maxAttempts and maxRetryDuration are both satisfied, or when the task is successfully executed. When the task has been attempted maxAttempts times and when the maxRetryDuration time has passed, no further attempts are made, and the task is deleted."`
- > `"If positive, specifies the time limit for retrying a failed task, measured from when the task was first attempted."`

Notice **what is absent** from official Cloud Tasks REST v2 docs, `queue.proto`, `creating-queues`, and `creating-http-target-tasks`:
- There is **zero documented clause** stating whether Cloud Tasks checks `elapsed >= maxRetryDuration` **only against `now` when the failed HTTP response returns**, OR **also against `now + nextBackoff` when computing the next `scheduleTime`**, OR **a second time immediately before dispatching the task at `scheduleTime`**.

### 1.2 The Three Possible Cloud Tasks Runtime Behaviors at `t = 59.5s -> 69.5s` (`[VERIFIED CALCULATION]`)
At Attempt #9 failure (`elapsed = 59.5s`, `attempts = 9 >= 5`, `nextBackoff = 10s`, `T_proposed_10 = 69.5s`):

| Candidate Runtime Behavior | Evaluation Point | Resulting Action at `59.5s` -> `69.5s` | Total Attempts | Deletion Time (from `T_first_attempt`) |
|---|---|---|---|---|
| **Model A (Failure-Time Check Only)** | Checked once at `59.5s` (`59.5s < 60s` -> False) | Schedules Attempt #10 for `69.5s`; dispatches Attempt #10 at `69.5s`; stops after `#10` fails at `70.0s` (`70.0s >= 60s`). | **`10` attempts** | **`~70.0s`** |
| **Model B (Pre-Dispatch Re-Evaluation)** | Checked at `59.5s` (schedules) **AND** re-checked at `69.5s` before HTTP send (`69.5s >= 60s` & `9 >= 5`) | Schedules wait to `69.5s`; at `69.5s` dispatcher sees both limits met, **aborts dispatch before HTTP call**, and deletes task. | **`9` attempts** | **`~69.5s`** *(task remains pending until `69.5s`, never calling worker)* |
| **Model C (Scheduling Lookahead `t_next > 60s`)** | Checked at `59.5s` using `t_next = 59.5s + 10s = 69.5s > 60s` (with `9 >= 5`) | Declines to schedule Attempt #10 (`69.5s > 60s`) and deletes task immediately at `59.5s`. | **`9` attempts** | **`~59.5s`** |

### 1.3 Direct Answers to Q1 & Q2
- **Answer to Q1:** **`[DOCUMENTED FACT]` = Unknown / Undocumented.** Public Google Cloud Tasks API documentation does not state whether Cloud Tasks implements **Model A** (no pre-dispatch/lookahead cutoff), **Model B** (pre-dispatch cancellation), or **Model C** (scheduling-time lookahead cutoff).
- **Answer to Q2:** **`Attempt #10` (`t = 69.5s`) CANNOT be asserted as guaranteed.**
  - Under `[DOCUMENTED FACT]` + `[VERIFIED CALCULATION]`, **Attempts `1..9` (`0.0s .. 59.0s < 60s`) ARE guaranteed** (`attempts < 9` before `#9` and `elapsed < 60s` at every failure `1..8`, so `AND` termination is strictly `FALSE` through Attempt #9's dispatch). This independently confirms **`maxAttempts = 5` DOES allow `>= 9` attempts (`> 5`)**.
  - Whether Attempt #10 (`69.5s`) dispatches (**`10` attempts**) or is suppressed (**`9` attempts**) is **`[ASSUMPTION / UNVERIFIED]`** until tested against live Cloud Tasks in **Stage 5**.

---

## 2. Dispatch-Boundary Impact on Timeout & Mixed-Failure Timelines (`Q3`)

### 2.1 Pure Timeout-Bound Timeline (`dispatchDeadline = 15s` per attempt) — **NOT AFFECTED (`[VERIFIED CALCULATION]`)**
Look at Attempts 1..5 in Step 7E `§3.2`:
- `Attempt #1` (`0..15s`) + `1s` -> `Attempt #2` (`16..31s`) + `2s` -> `Attempt #3` (`33..48s`) + `4s` -> `Attempt #4` (`52..67s`).
- At `67s`, `elapsed = 67s >= 60s`, **but `attempts = 4 < 5` (`A_cond == FALSE`)!**
- `Attempt #5` is scheduled for `67s + 8s = 75s`. **Even if Cloud Tasks performs Model B (pre-dispatch check at `75s`) or Model C (scheduling lookahead at `67s`):** `attempts = 4 < maxAttempts = 5` remains **`FALSE`**, so the joint `AND` predicate is **`FALSE`**!
- **Conclusion:** Attempt #5 **MUST dispatch** (`75s..90s`), and task deletion still occurs only after Attempt #5 completes (`~T_first_attempt + 90s`, **`5` attempts exact**, zero boundary ambiguity).

### 2.2 Mixed-Failure Timelines — **CONDITIONALLY AFFECTED (`[VERIFIED CALCULATION]`)**
Using the two mixed patterns from Step 7E `§3.3` plus boundary-crossing cases:

| Mixed Pattern | Last Failure Before/At `60s` | `attempts >= 5`? | Next Proposed Dispatch (`t_next`) | Dispatch-Boundary Affected? | Exact Attempt Count & Deletion Window |
|---|---|---|---|---|---|
| **Pattern M1 (Step 7E):** `3 × 0.5s`, then `3 × 15s` | Attempt #5 fails at `46.5s` | Yes (`5`) | **`56.5s`** (`< 60s`) | **NO** (`t_next < 60s`, so Attempt #6 dispatches before `60s` under ALL Models A/B/C!) | **`6` attempts exact**, deleted **`~71.5s`** |
| **Pattern M1-Boundary:** `3 × 0.5s`, `15s`, `19s` *(or `3s` extra latency pushing #5 to `50.5s`)* | Attempt #5 fails at `50.5s` (`[50s, 60s)`) | **Yes (`5`)** | **`60.5s`** (`> 60s`) | **YES — SAME AMBIGUITY AS FAST-FAIL!** | **`5` attempts (Models B/C)** or **`6` attempts (Model A)**; deleted `~50.5s..75.5s` |
| **Pattern M2 (Step 7E):** `3 × 15s`, then `2 × 0.5s` | Attempt #4 fails at `52.5s` | **No (`4 < 5`)** | **`60.5s`** (`> 60s`) | **NO** (`attempts = 4 < 5` forces Attempt #5 under ALL Models A/B/C!) | **`5` attempts exact**, deleted **`~61.0s`** |
| **Pattern M2-Boundary:** `3 × 10s`, then `2 × 0.5s` | Attempt #5 fails at `52.5s` (`[50s, 60s)`) | **Yes (`5`)** | **`62.5s`** (`> 60s`) | **YES — SAME AMBIGUITY AS FAST-FAIL!** | **`5` attempts (Models B/C)** or **`6` attempts (Model A)**; deleted `~52.5s..63.0s` |

**Exact Rule (`[VERIFIED CALCULATION]`):** Any failure timeline **is immune** to the dispatch-boundary ambiguity whenever `(attempts < 5)` OR `(t_next_dispatch < 60s)`, and **is subject** to the exact `N` vs `N+1` ambiguity whenever `(attempts >= 5)` AND `t_failure < 60s <= t_failure + nextBackoff`!

---

## 3. Targeted Corrections to Step 7E Conclusions (`Q5` — Applied Only Here in Step 7F)

Steps 7–7E remain **physically untouched on disk**. In logical specification precedence, Step 7F narrows Step 7E's fast-failure and mixed-failure conclusions as follows:

1. **Step 7E Fast-Failure Timeline (`§3.1` & Executive Summary):**
   - *Step 7E Claim Corrected:* Step 7E stated Attempt #10 dispatches at `69.5s..70.0s` (`10` attempts for `L_http = 0.5s`, `"9–10"` across `0..1s`) as a `[VERIFIED CALCULATION]`.
   - *Step 7F Correction:* For `L_http = 0.5s`, **Attempts `1..9` (`0.0s .. 59.5s`) are `[VERIFIED CALCULATION]`**, proving `>= 9` attempts (`> maxAttempts = 5`). **Attempt #10 (`69.5s`) is `[ASSUMPTION / UNVERIFIED]` (`9` attempts under Models B/C vs `10` attempts under Model A)**, so deletion time spans **`~59.5s..70.0s`** (`8–10` attempts across `L_http in [0s, 1s]`).
2. **Step 7E Truth Table Case 3/5 Interpretation (`§2.1`):**
   - *Step 7F Clarification:* Case 3 (`attempt_count >= 5 && elapsed_at_failure < 60s -> RETRY`) strictly guarantees the next retry **when its scheduled time also precedes `60s`**; when `elapsed_at_failure < 60s <= elapsed_at_failure + backoff`, whether that crossing retry dispatches (`Model A`) or is dropped (`Models B/C`) is undocumented until live **Stage 5** testing.

---

## 4. Epistemic Classification & Controlled Live Cloud Tasks Verification Test (`Q4`)

- **`[DOCUMENTED FACT]`:** Logical `AND` termination (`maxAttempts` AND `maxRetryDuration`), `T_first_attempt` clock origin, `dispatchDeadline = 15s` (`[15s, 1800s]` HTTP range, `600s` default), no mid-flight cancellation on `maxRetryDuration`, Firebase `maxRetrySeconds` / `dispatchDeadlineSeconds` / `rateLimits` schemas.
- **`[VERIFIED CALCULATION]`:** `>= 9` fast-fail attempts (`L_http = 0.5s`) before `60s`; `5` attempts exact (`~90s`) on `5 × 15s` timeouts; `5` (`M2`) and `6` (`M1`) attempts exact on non-boundary mixed failures; exact `[50s, 60s)` boundary trigger condition for `N` vs `N+1`.
- **`[ASSUMPTION / UNVERIFIED]` — Stage 5 Controlled Test Protocol:**
  1. During **Stage 5 (Cloud Deployment / Canary)** *(only after Gate A & Gate B authorization; zero cloud action now)*, enqueue one synthetic non-match test task on an isolated test queue configured identically (`maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetrySeconds: 60`, `dispatchDeadlineSeconds: 15`) whose handler sleeps `500ms` and returns HTTP `500`.
  2. Inspect Cloud Run HTTP request logs for `X-CloudTasks-TaskRetryCount` (`0`-indexed) and task deletion timestamp:
     - Highest logged `X-CloudTasks-TaskRetryCount = 8` (`9` attempts total; deleted `~59.5s` or `~69.5s`) -> confirms **Model B or Model C**.
     - Highest logged `X-CloudTasks-TaskRetryCount = 9` (`10` attempts total; deleted `~70.0s`) -> confirms **Model A**.
  3. Run a companion `20s`-sleep timeout test (`dispatchDeadlineSeconds: 15`) verifying `X-CloudTasks-TaskRetryCount = 0..4` (`5` attempts exact, `~90s + Q_initial_lag` deletion).

---

## 5. Preserved Findings (`Q6`) & Final Gate State

- **Preserved Valid Findings:**
  1. Cloud Tasks `AND` termination & `maxAttempts = 5` non-ceiling proof (`Step 7E`), bounded by the `Q1/Q2` `[50s, 60s)` boundary clarification in Step 7F.
  2. All 4 Firebase Functions v2 / Admin SDK schema mappings (`Step 7D §3 Q8`: `retryConfig.maxRetrySeconds: 60`, `TaskOptions.dispatchDeadlineSeconds: 15`, nested `rateLimits.maxConcurrentDispatches: 50`, `id` + `scheduleTime`).
  3. Step 7C `§3.3` & Step 7D `§4` transaction invariants (`oppDisconnectMs < syncDeadlineAtMs` tie-break, immediate post-`SELF_KO` disconnect re-check, `minNonNull(...)` `nextDeadlineAt` invariant).
  4. Canonical **Stages 1–6**, Option 6B, `enforceEpochInSync` rollback order, and strict `com.sogo.chatandmeet` / `(default)` DB isolation.
- **Authorization State:** **Stage 1 Documentation (`PASS` — Pending Owner Review)** | **Stages 2–6 (`BLOCKED` — Zero Code, Rules, Backups, or Cloud Resources Touched)**.

**PHASE 3B R2 STEP 7F FINAL RETRY-DISPATCH BOUNDARY VERIFICATION COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, EXISTING REPORTS (STEPS 7–7E), OR FIREBASE/GCP RESOURCES MODIFIED.**
