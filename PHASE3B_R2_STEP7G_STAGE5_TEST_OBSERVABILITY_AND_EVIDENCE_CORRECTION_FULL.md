# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7G: STAGE 5 TEST OBSERVABILITY AND EVIDENCE CORRECTION

**Correction Date (UTC):** 2026-12-17T15:05:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY EVIDENCE & OBSERVABILITY CORRECTION (NO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE, CONFIG, BACKUPS, EXISTING REPORTS STEPS 7–7F, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Immutable Baseline Reports (Physically Unchanged):**
- `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
- `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
- `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
- `PHASE3B_R2_STEP7C_FINAL_TECHNICAL_VALIDATION_FULL.md` (`24,472 B`)
- `PHASE3B_R2_STEP7D_CLOUD_TASKS_SEMANTICS_VERIFICATION_FULL.md` (`25,554 B`)
- `PHASE3B_R2_STEP7E_MAXATTEMPTS_FINAL_RESOLUTION_FULL.md` (`18,415 B`)
- `PHASE3B_R2_STEP7F_FINAL_RETRY_DISPATCH_BOUNDARY_VERIFICATION_FULL.md` (`15,142 B`)

**Document Precedence Hierarchy:**
> **`Step 7G (Observability & Evidence Reclassification)` > `Step 7F (Retry-Dispatch Boundary Verification)` > `Step 7E` > `Step 7D` > `Step 7C` > `Step 7B` > `Steps 7 & 7A` > `Steps 1–6`**

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Correction Summary

This addendum corrects **only the two evidence/observability review findings identified in Step 7F**, leaving Steps 7–7F physically untouched on disk and preserving Step 7F's central conclusion alongside all verified `AND` termination, Firebase SDK, and transaction invariants:

| Finding Corrected in Step 7G | Pre-7G Defect (in Step 7F / 7D) | Step 7G Binding Correction |
|---|---|---|
| **1. Supported Observation Method for Models A vs. B vs. C** | Step 7F `§4` relied on an unspecified `"task deletion timestamp"` without confirming whether Cloud Tasks exposes or logs a deletion timestamp on internal retry exhaustion. | **Replaced deletion-timestamp assumption with 3 concrete, officially supported GCP mechanisms:** (1) Cloud Run `X-CloudTasks-TaskRetryCount` headers, (2) queue `stackdriverLoggingConfig.samplingRatio = 1.0` (`AttemptDispatch`/`AttemptResponse`), and (3) timed REST `tasks.get` (`gcloud tasks describe`) polling in Windows `W1 = [61s..66s]` and `W2 = [72s+]`. Distinguishes **Model A**, **Model B**, and **Model C** unambiguously using `200 OK` vs. `404 NOT_FOUND` without assuming any deletion timestamp field. |
| **2. Mid-Flight HTTP Cancellation Upon `maxRetryDuration` Expiry** | Step 7D `Q4` & Step 7F `§4` labeled `"no mid-flight cancellation on maxRetryDuration"` as a **`[DOCUMENTED FACT]`**. | **Reclassified to `[INFERENCE — PENDING STAGE 5 VERIFICATION]`.** Authoritative docs explicitly document `dispatchDeadline` HTTP cancellation (`DEADLINE_EXCEEDED`), whereas `maxRetryDuration` only states `"no further attempts are made, and the task is deleted"` without explicitly addressing already-in-flight HTTP sockets. Added **Stage 5 Test T3** to verify empirically. |

---

## 1. Correction #1 — Concrete, Supported Observation Method (Model A vs. Model B vs. Model C)

### 1.1 Explicit Correction Regarding `"Task Deletion Timestamp"` (`[DOCUMENTED FACT]`)
- Inspection of Google Cloud Tasks REST API v2 `Task` (`projects.locations.queues.tasks#Task`) confirms that a `Task` exposes `scheduleTime`, `createTime`, `dispatchCount`, `responseCount`, `firstAttempt`, and `lastAttempt` — **it does NOT expose a `deletionTimestamp` field**.
- Once a task completes or is automatically deleted after retry exhaustion, the resource is removed; polling `projects.locations.queues.tasks.get` (`gcloud tasks describe`) returns **`NOT_FOUND` (`HTTP 404` / `gRPC 5`)**.
- Likewise, while `stackdriverLoggingConfig` (`samplingRatio: 1.0`) logs `task_operations_log` events (`CreateTask`, `DeleteTask` for explicit API delete calls, `AttemptDispatch`, `AttemptResponse`), public docs **do not establish** that automatic internal retry-exhaustion deletion emits an explicit deletion timestamp log entry. **Step 7G forbids relying on an assumed Cloud Tasks deletion timestamp.**

### 1.2 Supported Three-Signal Observation Protocol (Stage 5 Isolated Test Queue)
Using only officially documented, supported Google Cloud Tasks + Cloud Run + Cloud Logging mechanisms on an isolated Stage 5 test queue (`maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetrySeconds: 60`, `dispatchDeadlineSeconds: 15`, `--log-sampling-ratio=1.0`), enqueue one test task (`id = "test-ct-boundary-1"`) whose HTTP handler sleeps `500ms` and returns HTTP `500`:

1. **Signal 1 — Worker HTTP Request Logs (`X-CloudTasks-TaskRetryCount`, `0`-indexed):**
   - Captures exact dispatched HTTP attempts (`0..8` = `9` attempts; `0..9` = `10` attempts) and Cloud Run receive timestamps (`t_0 .. t_last`).
2. **Signal 2 — Supported `tasks.get` Polling (`gcloud tasks describe` / REST `GET .../tasks/test-ct-boundary-1`):**
   - Execute one read-only poll during **`Window W1 = [T_first_attempt + 61s .. T_first_attempt + 66s]`** *(strictly after Attempt #9 fails at `~59.5s` and strictly before proposed Attempt #10 at `~69.5s`)*, and a second poll during **`Window W2 = [T_first_attempt + 72s+]`**.
3. **Signal 3 — Queue `task_operations_log` (`AttemptDispatch` / `AttemptResponse` with `samplingRatio = 1.0`):**
   - Cross-checks `AttemptDispatch` count (`9` vs `10`) and Attempt #9's `AttemptResponse` (`scheduleTime`, `dispatchCount`, `responseCount`).

### 1.3 Unambiguous Model Discrimination Matrix

| Observed Result in `Window W1` (`61s..66s` via `tasks.get`) | Observed Result in `Window W2` (`>= 72s` via `tasks.get`) | Cloud Run Max `X-CloudTasks-TaskRetryCount` & `AttemptDispatch` Count | Confirmed Runtime Model |
|---|---|---|---|
| **`200 OK`** (`dispatchCount = 9`, `responseCount = 9`, `scheduleTime ≈ T_first + 69.5s`) | **`404 NOT_FOUND`** | **`9` (`10` HTTP attempts received; `Attempt #10` logged at `~69.5s`)** | **Model A** *(Failure-time `maxRetryDuration` check only; Attempt #10 dispatched)* |
| **`200 OK`** (`dispatchCount = 9`, `responseCount = 9`, `scheduleTime ≈ T_first + 69.5s`) | **`404 NOT_FOUND`** | **`8` (`9` HTTP attempts received; zero Attempt #10 request; `AttemptDispatch` = `9`)** | **Model B** *(Scheduled for `69.5s`, then aborted pre-dispatch at `~69.5s` before HTTP send)* |
| **`404 NOT_FOUND`** *(already removed before `61s`)* | **`404 NOT_FOUND`** | **`8` (`9` HTTP attempts received; zero Attempt #10 request; `AttemptDispatch` = `9`)** | **Model C** *(Scheduling-time lookahead suppressed Attempt #10 at `~59.5s`)* |

- Notice how **`tasks.get` (`W1`: `200 OK` vs `404 NOT_FOUND`)** cleanly separates **Model B** from **Model C**, while **Cloud Run `X-CloudTasks-TaskRetryCount` (`8` vs `9`) + `AttemptDispatch`** cleanly separates **Models B/C** from **Model A** — with zero reliance on any undocumented deletion timestamp!

---

## 2. Correction #2 — Evidence Reclassification of In-Flight HTTP Cancellation Upon `maxRetryDuration` Expiry

### 2.1 Audit of Public Documentation (`[DOCUMENTED FACT]` vs. `[INFERENCE]`)
Reviewing Google Cloud Tasks REST v2 (`projects.locations.queues#RetryConfig` and `projects.locations.queues.tasks#Task`) verbatim text:
- **`[DOCUMENTED FACT]` (`dispatchDeadline`):**
  > `"The deadline for requests sent to the worker. If the worker does not respond by this deadline then the request is cancelled and the attempt is marked as a DEADLINE_EXCEEDED failure. Cloud Tasks will retry the task according to the RetryConfig."`
- **`[DOCUMENTED FACT]` (`maxRetryDuration`):**
  > `"If positive, specifies the time limit for retrying a failed task, measured from when the task was first attempted. Once maxRetryDuration time has passed and the task has been attempted maxAttempts times, no further attempts are made, and the task is deleted."`
- **No Explicit Clause Found for In-Flight Expiry:** Official Google Cloud Tasks REST v2 documentation and `queue.proto` **do NOT explicitly state** whether an *already-dispatched* HTTP request running across the `T_first_attempt + maxRetryDuration` boundary is left running up to `dispatchDeadline` OR aborted at `maxRetryDuration`.
- **Mandatory Step 7G Reclassification:**
  - Any statement in Steps 7D–7F asserting that *"an already-dispatched HTTP request is not canceled when `maxRetryDuration` expires"* MUST be classified as **`[INFERENCE — PENDING STAGE 5 VERIFICATION]`**, **NOT** `[DOCUMENTED FACT]`!
  - Logical basis for the inference: `maxRetryDuration` is defined as the time limit for *"retrying a failed task"* where *"no further attempts are made"* after failure, while `dispatchDeadline` is the dedicated per-request HTTP cancellation control (`DEADLINE_EXCEEDED`), mirroring documented manual-delete behavior where queue removal does not kill running worker requests.

### 2.2 Stage 5 Controlled Verification Test for In-Flight `maxRetryDuration` Crossing (`Test T3`)
During **Stage 5 (Cloud Deployment / Canary)** on the isolated test queue (`maxAttempts: 5`, `maxRetrySeconds: 60`, `minBackoffSeconds: 1`), enqueue a single synthetic test task with **`dispatchDeadlineSeconds: 30`** (`worker timeoutSeconds: 45`):
- **Step A:** Configure handler to return fast `500` on `retryCount` `0..3` (Attempts `1..4` finish by `~10s`, so `attempts = 4 < 5` and `elapsed < 60s`).
- **Step B:** Wait/backoff until Attempt #5 (`retryCount = 4`) launches before `60s` (or configure `minBackoff` / sleep so Attempt #5 starts at `t ≈ 55s` with `attempts = 4 < 5` -> Attempt #5 or #N is running at `t = 55s`), and sleep **`20s`** (`55s -> 75s` — **past `maxRetryDuration = 60s`, inside `dispatchDeadline = 30s`**), returning HTTP `200` at `t = 75s`.
- **Expected Observations:**
  - If `AttemptResponse` & Cloud Run logs record HTTP `200` at `t ≈ 75s` and `tasks.get` shows task succeeded -> **confirms inference** (`maxRetryDuration` does NOT abort in-flight HTTP attempts).
  - If Cloud Tasks cancels the socket with `DEADLINE_EXCEEDED` / abort at `t ≈ 60s` -> **disproves inference** and requires updating retry envelope calculations accordingly.

---

## 3. Explicitly Preserved Conclusions & Invariants

1. **Step 7F Central Conclusion Preserved (`[VERIFIED CALCULATION]` vs. `[ASSUMPTION / UNVERIFIED]`):**
   - When `maxAttempts = 5`, `maxRetryDuration = "60s"`, and `L_http = 0.5s`: **Attempts `1..9` (`0.0s .. 59.5s`)** are guaranteed to dispatch (`>= 9` attempts `> maxAttempts = 5`), whereas **Attempt #10 (`69.5s`) is NOT guaranteed by cited public documentation** (`9` attempts under Models B/C vs `10` attempts under Model A, pending Stage 5 verification).
2. **`AND` Termination Rule Preserved (`[DOCUMENTED FACT]`):**
   - Cloud Tasks stops retrying and deletes a failed task **only when BOTH `maxAttempts` AND `maxRetryDuration` are satisfied** (or the task succeeds). Pure `15s` timeout-bound (`5` attempts, `~90s`) and non-boundary mixed timelines (`M1`/`M2`) remain valid.
3. **Firebase SDK Mappings & Step 7C/7D Transaction Invariants Preserved:**
   - `firebase-functions/v2/tasks` `retryConfig.maxRetrySeconds: 60`, nested `rateLimits: { maxConcurrentDispatches: 50 }`, and `firebase-admin/functions` `TaskOptions` (`dispatchDeadlineSeconds: 15`, `id`, `scheduleTime`).
   - Chronological `oppDisconnectMs < syncDeadlineAtMs` tie-break, post-`SELF_KO` Round 1->2 immediate disconnect re-check, and `minNonNull(...)` `nextDeadlineAt` invariant inside match transactions (`Step 7C §3.3` & `Step 7D §4`).
   - Canonical **Stages 1–6**, **Option 6B**, `enforceEpochInSync` rollback order, and strict `com.sogo.chatandmeet` / `(default)` DB isolation.

---

## 4. Final Authorization State

- **Stage 1 (Documentation Complete — Steps 1–7G Validated):** **`PASS` *(Pending Owner Review)***
- **Stages 2–6 (Backup Creation, Gate A Local Impl, Gate A Local Tests, Gate B Cloud/Canary Deploy, Gate C Production Cutover):** **`BLOCKED`**

**PHASE 3B R2 STEP 7G COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, EXISTING REPORTS (STEPS 7–7F), `com.sogo.chatandmeet` ASSETS, OR FIREBASE/GCP RESOURCES MODIFIED.**
