# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7C: FINAL TECHNICAL VALIDATION

**Validation Date (UTC):** 2026-12-16T12:32:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY FINAL TECHNICAL VALIDATION (NO SOURCE CODE, TESTS, RULES, INDEXES, GRADLE, CONFIG, BACKUPS, BILLING, IAM, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Preserved Immutable Baseline Reports (Zero Physical Modifications):**
1. `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`, `SHA-256: 9deb29b48034aed7a00e8f4fdfc87a34d005fabd6a26b3b77c08e68fbf289764`) — *Preserved verbatim.*
2. `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`, `SHA-256: 99ff541b3cc7a89946f2fad1af69640f3cd2783755326e0427b9bd8c6a9fa546`) — *Preserved verbatim.*
3. `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`, `SHA-256: 1f115c3243949abc6509aa934fee48d247f04611049d4853e06b471ded79858c`) — *Preserved verbatim.*

**Document Precedence Hierarchy:**
> **`Step 7C (Latest Technical Validation & Cloud Tasks Addendum)` > `Step 7B (Controlling Superseding Addendum over Steps 7 & 7A)` > `Step 7A` > `Step 7` > `Steps 1–6`**  
> Step 7, Step 7A, and Step 7B files remain **100% physically unchanged on disk** as historical audit records. Step 7B is the controlling superseding specification addendum wherever older instructions in Steps 1–7A conflict, except where **Step 7C (§1–§3)** further refines Cloud Tasks retry/deletion semantics, revokes Step 7B's unsubstantiated `T_deadline + 75s` exhaustion ceiling, and documents the post-`SELF_KO` disconnect evaluation nuance.

**Isolation Scope:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Zero touch to `com.sogo.chatandmeet` or `(default)` Firestore)*

---

## Executive Validation Verdict

| Validation Area | Audit Result | Critical Finding / Binding Clarification |
|---|---|---|
| **1. Cloud Tasks Retry, Cutoff, In-Flight Completion, Deletion, & Reaper Semantics** | **`FAIL` in Step 7B (`T_deadline + 75s` error) -> `PASS` in Step 7C** | **Authoritative GCP Cloud Tasks API (`v2 RetryConfig`) proof invalidates two claims in Step 7B `§1.2`:**<br>(a) Cloud Tasks stops retrying & deletes a task **ONLY when BOTH `maxAttempts` AND `maxRetryDuration` are satisfied** (logical **AND**, not OR) — so fast `5xx` errors do *not* stop at `15s`, and `15s` `dispatchDeadline` timeouts yield `4` attempts at `67s` requiring **Attempt 5 (`75s..90s`)**.<br>(b) `maxRetryDuration` starts from **`T_first_attempt`** (not `T_deadline`), and `maxRetryDuration` never aborts an already-dispatched in-flight HTTP attempt. **`T_deadline + 75s` MUST NOT be asserted as a guaranteed maximum.** |
| **2. Cross-Document Terminology & Immutability** | **`PASS` *(Clarified)*** | Confirmed Step 7 and Step 7A originals remain physically untouched on disk. Clarified that Step 7B `"Deleted..."` / `"Aligned..."` prose denotes **speculative/specification supersession**, not physical editing of historical files. Designated **Step 7B** as controlling superseding addendum over Steps 7 & 7A (with Step 7C governing retry math). |
| **3. Recheck of Equations, Targets, Stages 1–6, KO/Disconnect, Rollback, & Isolation** | **`PASS` *(with 1 TX Edge Fix)*** | Stages 1–6, rollback order (`enforceEpochInSync`), and `com.sogo.chatandmeet` isolation hold cleanly. Identified one edge fix in `§3.3`: after Step 2 resolves an overdue `SELF_KO` that advances R1->R2 (`status` still `'active'`), the TX must immediately re-check **Dual/Single-Disconnect** (and set round-timeout `nextDeadlineAt`) so already-offline matches cannot strand with `nextDeadlineAt = null`. |
| **4. Assumptions & External Dependencies Register** | **`PASS` *(Zero Unproven Claims Marked Proven)*** | Cataloged all **11** remaining unverified assumptions and **9** external Gate B/C/R3 dependencies separately from locally verified facts. |

---

## 1. Authoritative Verification of Cloud Tasks Retry & Deletion Semantics

### 1.1 Exact Google Cloud Tasks v2 API Semantics (`RetryConfig` & `HttpRequest`)
Per official Google Cloud Tasks REST API v2 specification (`projects.locations.queues#RetryConfig` and `tasks#HttpRequest`) and Firebase Functions 2nd Gen (`firebase-functions/v2/tasks` `onTaskDispatched`):

1. **Logical `AND` Termination Rule (`maxAttempts` AND `maxRetryDuration`):**
   - Cloud Tasks stops retrying a failed task **only when BOTH** conditions are met (or an attempt returns HTTP `2xx` / succeeds):
     1. The task has been attempted `maxAttempts` times (including attempt #1), **AND**
     2. `maxRetryDuration` (`maxRetrySeconds` in `firebase-functions/v2/tasks` `retryConfig`) has elapsed **since when the task was FIRST attempted (`T_first_attempt`)** — *not* from `enqueueTime` or Firestore `T_deadline`!
   - *Config Naming Caution:* In `firebase-functions/v2/tasks` (`onTaskDispatched`), the queue option field is `retryConfig.maxRetrySeconds` (integer seconds, mapped to Cloud Tasks `maxRetryDuration` string `"60s"`). Meanwhile, `dispatchDeadline` is a **per-task `HttpRequest` field** (`dispatchDeadlineSeconds` in Firebase Admin SDK `TaskOptions` / Cloud Tasks `HttpRequest.dispatchDeadline`), allowed range **`15s` to `1800s` (`30m`)**, defaulting to **`600s` (`10m`)** if omitted.

2. **Four Distinct Lifecycle Boundaries (Must Never Be Conflated):**

| Lifecycle Phase | Exact Governing Clock / Mechanism | Authoritative Behavior | Can It Exceed `T_deadline + 75s`? |
|---|---|---|---|
| **A. Retry Scheduling Cutoff (`maxRetryDuration = 60s`)** | Clock starts at **`T_first_attempt`** (`= T_deadline + Q_initial_lag`), where `Q_initial_lag >= 0` is Cloud Tasks scheduling/queueing lag before Attempt #1. | After each failing attempt completes, Cloud Tasks checks `(attempts >= 5) && (now - T_first_attempt >= 60s)`. If **either** is false, Cloud Tasks schedules another retry after backoff. Does **not** interrupt an in-flight request! | **YES** — `Q_initial_lag` can exceed `0s`, AND if `attempts < 5` at `T_first_attempt + 60s`, scheduling continues! |
| **B. In-Flight Attempt Completion (`dispatchDeadline = 15s`)** | Per-HTTP-request timer (`15s` minimum/chosen; `600s` default if omitted). Worker `timeoutSeconds` should be **`30s`** (with inner TX timeout `<= 10s`) so transient handlers finish cleanly inside `15s` or drop gracefully. | If Cloud Run worker fails to return HTTP status within `15s`, Cloud Tasks cancels its HTTP wait, marks that attempt `DEADLINE_EXCEEDED`, and feeds retry evaluation. *(Note: Cloud Run container execution may continue briefly after socket disconnect if un-aborted.)* | **YES** — See Attempt #5 timeout scenario below (`~90s+` from `T_first_attempt`). |
| **C. Permanent Task Deletion** | Occurs strictly **after** the final failing attempt completes/times out when **both** `attempts >= 5` **and** `elapsed >= 60s` hold true. | No further retries occur and **Cloud Tasks permanently deletes the task** without emitting a native failure webhook or dead-letter queue callback. | **YES** — See verified timelines in `§1.2`. |
| **D. Reaper Recovery (`aboSweepOverdueDeadlines`)** | Independent Cloud Scheduler (`every 1 minutes`) querying `status == 'active' && nextDeadlineAt <= Timestamp.now()` (up to `limit(100)` / `45s` batch budget). | Runs every minute **independently** of Cloud Tasks deletion (and `aboHeartbeat` `2.5s` sweeps inline if >=1 player is online). **Zero hard real-time SLA.** | **YES** — Best-effort managed cron + backlog pagination (`+60s` per overflow batch). |

### 1.2 Why `T_deadline + 75s` in Step 7B Is NOT Valid as a Guaranteed Maximum
Step 7B (`§1.2 Regime C`) wrote `"~T_deadline + 15s–20s"` for fast `5xx` errors and `"T_exhausted <= T_deadline + 75s under normal Cloud Tasks timing"`. **Both statements contained technical errors under official Cloud Tasks AND semantics:**

- **Fast-Failure Error (`5xx` in `0.2s–1s` per attempt) — Does NOT Stop at `15s–20s`:**
  - Attempts 1–5 (`1s + 2s + 4s + 8s` backoffs) finish in `~16s–20s`. At Attempt 5 failure, `attempts = 5` is satisfied, **but `elapsed ≈ 16s–20s < 60s` (`maxRetryDuration`)!**
  - Under the Cloud Tasks **AND** rule, Cloud Tasks **continues retrying** at `maxBackoffSeconds = 10s` intervals (`~26s, 36s, 46s, 56s, 66s`) until an attempt ends at `>= T_first_attempt + 60s`.
  - **Actual Healthy Fast-Failure Deletion Time:** **`~T_first_attempt + 60s..70s`** *(never `15s–20s`)*, assuming `Q_initial_lag` is small.
- **Timeout-Bound Error (`dispatchDeadline = 15s` per attempt) — Exceeds `75s`:**
  - Attempt #1 (`0..15s`) + `1s` -> Attempt #2 (`16..31s`) + `2s` -> Attempt #3 (`33..48s`) + `4s` -> Attempt #4 (`52..67s`).
  - At `T_first_attempt + 67s`, `maxRetryDuration = 60s` **has** passed, **but `attempts = 4 < maxAttempts = 5`!**
  - Under the Cloud Tasks **AND** rule, Cloud Tasks schedules backoff `8s` (`67s -> 75s`) and dispatches **Attempt #5 (`75s..90s`)**!
  - **Actual Healthy Timeout-Bound Deletion Time:** **`~T_first_attempt + 90s`** (`= T_deadline + Q_initial_lag + 90s`), already **`15s` above Step 7B's `75s` claim** even before adding any Cloud Tasks initial queue lag or GCP incident delays!
- **Validation Conclusion:** **Do NOT assert `T_deadline + 75s` (or any fixed `T_deadline + N`) as a guaranteed upper bound.** Step 7C classifies retry exhaustion and task deletion strictly as **illustrative timelines under healthy GCP Cloud Tasks behavior**, backed by durable Firestore `nextDeadlineAt`, `aboHeartbeat` piggyback, and `1-minute` reaper recovery.

---

## 2. Cross-Document Terminology & Document Immutability Correction

1. **Physical Immutability Confirmed:**
   - Neither Step 7B nor Step 7C modified any byte of:
     - `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` (`52,366 B`)
     - `PHASE3B_R2_STEP7A_TARGETED_SECURITY_CORRECTIONS_FULL.md` (`40,069 B`)
     - `PHASE3B_R2_STEP7B_FINAL_CONSISTENCY_CORRECTIONS_FULL.md` (`29,139 B`)
   - Whenever Step 7B wrote `"Deleted unsubstantiated <= 90s claims"` or `"Erroneous Pre-7B Text -> Binding Corrected Text"`, that language refers solely to **logical specification supersession**, not physical file alteration.
2. **Controlling Specification Hierarchy:**
   - **Step 7B** is explicitly designated as the **controlling superseding addendum** over **Step 7** and **Step 7A** wherever older instructions conflict (specifically: `1-min` reaper replacing `5-min` cron; revocation of `<= 90s`; `Stages 1–6` canonical lifecycle replacing Tier 1–3 / old Stage 1–5; Step 7A `§2.2–§2.4` + Step 7B wakeup rule superseding Step 7 `§3A.3`; Step 7A `§4` rollback domains + `enforceEpochInSync` superseding Step 7 `"Instant"` rollback claim).
   - **Step 7C** is the narrow technical validation addendum over **Step 7B** for **Cloud Tasks retry/deletion math** (`§1`) and the **post-`SELF_KO` disconnect/round-deadline safeguard** (`§3.3`).

---

## 3. Comprehensive Recheck of Core Equations, Lifecycle, Precedence, Rollback, & Isolation

### 3.1 Recovery Equations & Operational Targets (Corrected for Cloud Tasks `AND` Semantics)

Let:
- `T_deadline` = persisted Firestore `nextDeadlineAt` (`T_claim + 1.2s` / `+6.0s`, or `effectiveOppSeenMs + 12.5s/18.5s`).
- `Q_initial_lag` = Cloud Tasks queue delay between `scheduleTime` (`T_deadline`) and `T_first_attempt` (`~0.2s–3s` typical under healthy GCP; unguaranteed during incidents).
- `W_cron` = time to next `every 1 minutes` Cloud Scheduler tick (`[0s, 60s]` under healthy scheduler cadence).
- `J_sched` = Cloud Scheduler Pub/Sub-HTTP delivery jitter + Cloud Run cold start (`~1s–15s` typical when `minInstances = 0`).
- `E_reaper` = `aboSweepOverdueDeadlines` scan/TX duration (`~0.2s–45s`, capped by `limit(100)` & `45s` loop budget).
- `B_overflow` = `60s × (ceil(overdue_rank / batch_capacity) - 1)` (`0s` if `<= 100` docs and `< 45s`).

| Regime | Corrected Formula / Lifecycle Path | Illustrative Operational Target *(Healthy GCP; NOT a Hard SLA)* |
|---|---|---|
| **A. Normal Cloud Tasks Execution** | `T_deadline + Q_initial_lag + worker_tx` | **`~1.5s–4.0s`** (`1.2s` KO sync) / **`~6.5s–9.0s`** (`6.0s` dispute) |
| **B1. Enqueue Fail / Any Error (1+ Player Online)** | `T_deadline + heartbeat_interval (2.5s)` + TX | **`~2.5s–10.0s`** past `T_deadline` (piggyback on `aboHeartbeat`) |
| **B2. Post-Commit Enqueue Fail (Dual-Offline)** | `W_cron (0..60s) + J_sched (~1–15s) + E_reaper (~1–45s) + B_overflow` | **`~62s–120s`** single-batch target (`~1s–5s` best-case; **no guaranteed max** if scheduler lags or `B_overflow > 0`) |
| **C1. Task Retry Exhaustion -> Deletion (Standalone Task Clock)** | `Q_initial_lag + max(T_5_attempts, 60s) + in_flight_tail`:<br>- Fast `5xx`: `~60s–70s` past `T_first_attempt`<br>- Timeout (`15s` × `5` + `15s` backoff): **`~90s` past `T_first_attempt`** | **No guaranteed `T_deadline + 75s` cap.** Typical healthy task deletion occurs **`~60s–95s+` past `T_deadline`** (`Q_initial_lag` dependent) |
| **C2. Independent Reaper Overlap During Dispatch Failures (Dual-Offline)** | `aboSweepOverdueDeadlines` ignores Cloud Tasks retries and sweeps `nextDeadlineAt <= now` directly (`W_cron + J_sched + E_reaper + B_overflow`) | **`~62s–120s`** single-batch target (provided reaper's own Cloud Run route is healthy) |
| **C3. Sequential Post-Deletion Sweep (If Task Exhausted/Deleted Before Reaper Runs)** | `T_deleted (~60s–95s+) + W_cron (0..60s) + J_sched (~1–15s) + E_reaper (~1–45s) + B_overflow` | **`~122s–215s+`** single-batch illustrative envelope (**NOT a hard maximum**; unbounded under correlated outage/backlog) |

### 3.2 Stage 1–6 Lifecycle Recheck
Verified 100% consistent with Step 7B `§2.1`:
- **Stage 1 — Documentation Complete (`PASS`):** Technical & security design finalized across Steps 1–7C; historical Step 7/7A/7B files preserved unchanged.
- **Stage 2 — Backup Creation Authorized (`BLOCKED`):** `.build-outputs/backup_pre_r2/` (`16` mandatory + optional `#17 firebase-blueprint.json`, `SHA256SUMS.txt` `100% OK`). Gate A prerequisite.
- **Stage 3 — Local Implementation Authorized (`BLOCKED` — Gate A):** Local build sub-phases `3A` (Backend `functions-animal-battle/`), `3B` (`firestore.rules`/`indexes.json`/`firestore.test.js`), `3C` (Android/Gradle/strings + R2 tests + `Phase3BR1SecurityAlignmentTest.kt`). Zero cloud deploys.
- **Stage 4 — Local Tests Passed (`BLOCKED` — Gate A Exit):** Backend unit tests (`T01–T26`), local Emulator suite (`E-01`–`E-07`, Scenario 2, deletion), `firestore.test.js`, `./gradlew :app:testDebugUnitTest --rerun-tasks`, `compile_applet`, and local backup restore drill.
- **Stage 5 — Cloud Deployment / Canary (`BLOCKED` — Gate B):** External owner deployment (`Decisions #1–#4`: indexes `READY`, `functions:animal-battle` w/ `enforceAppCheck: false` & `enforceEpochInSync: false`, Cloud Tasks `dispatchDeadlineSeconds: 15`, `maxRetrySeconds: 60`, `1-min` reaper, 3 alerts, Canary APK) + **`>= 48h` Canary monitoring** (`>= 98%` verified Play Integrity tokens).
- **Stage 6 — Production Release & Security Cutover (`BLOCKED` — Gate C):** Post-`48h` Stage 5 Canary + `Decision #5`: `enforceAppCheck: true` (`consumeAppCheckToken: true`), `ABO_ENFORCE_EPOCH_IN_SYNC = "true"`, strict R2 `firestore.rules` on `DB_ID`, sibling `com.sogo.chatandmeet` audit (`AC-4`), and **"Ranked Pre-Season (Beta)"** launch (Option 6B) until R3.

### 3.3 KO / Disconnect Precedence Recheck (+ Overdue `SELF_KO` + Disconnect Edge Fix)
All 6 scenarios (`Step 7A §2.3`), server `Timestamp.now()` authority, and Step 7B `AWAITING_DISCONNECT_OR_ACK` heartbeat-wakeup clarification hold, with **one important transaction refinement identified for Stage 3 implementation**:
- **Step 7A `§2.4` Priority Order Check:** Step 2 evaluates **Overdue Single-`SELF_KO`** (`syncDeadlineAt <= serverNow`), before Step 3 (**Dual-Disconnect**) and Step 4 (**Single-Player Disconnect**).
- **Subtle Dual-Offline Edge Case After Overdue `SELF_KO`:** If Round 1 `SELF_KO` expires at `T = 101.2s` while **both** players crash/go offline, and the `1-minute` reaper runs at `T = 130s`:
  - Step 2 legitimately credits the Round 1 KO (`p1RoundWins: 0 -> 1`), clearing `koClaims` and leaving `status = 'active'` entering Round 2.
  - If the TX exited immediately with `nextDeadlineAt = null`, both players are *already* `>= 18.5s` disconnected, yet `aboSweepOverdueDeadlines` would never query the match again because `nextDeadlineAt == null`!
- **Required Stage 3 Guard:** Inside the resolution TX, whenever Step 2 (`syncDeadlineAt`) or Step 5 (Mutual KO) advances Round `1 -> 2` or `2 -> 3` with `status === 'active'`:
  1. Immediately evaluate **Dual-Disconnect / Single-Disconnect** on the still-active match in the *same* TX so an already-elapsed disconnect settles cleanly on the spot; AND
  2. For any active match whose `koClaims` is cleared, persist a fallback `nextDeadlineAt = Timestamp.fromMillis(roundAnchorMs + roundTimeOverFloorMs + 5_000)` so **no active match ever rests with `nextDeadlineAt = null`**!

### 3.4 Rollback Order & Project / Database Isolation Recheck
- **Rollback Order (`PASS`):** Five isolated domains (Local Restore -> Local Emulator -> Live `DB_ID` Rules `~10s–60s` -> Live `DB_ID` Indexes `minutes–hours` -> `codebase: "animal-battle"` Functions/Tasks `~15s–120s`). Reverse R2->R1 Rules rollback MUST first set `ABO_ENFORCE_EPOCH_IN_SYNC = "false"` and wait for active 15-min matches to drain (or deploy intermediate R1-compat optional-epoch rule) before restoring pure R1 `firestore.rules`. Zero `"instant"`/`"automatic"` cloud rollback claims; Gate B approval mandatory.
- **Project / Database Isolation (`PASS`):** `com.aistudio.animalbattle.kxmpzq`, `gen-lang-client-0431487205` (`492343241434`), named DB `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`, and `codebase: "animal-battle"` remain strictly isolated from `com.sogo.chatandmeet` and `(default)` Firestore.

---

## 4. Complete Register of Remaining Assumptions & External Dependencies

Nothing marked **`UNVERIFIED / ASSUMED`** below has been tested or proven in live GCP; all require explicit verification in Stages 4–6.

### 4.1 Remaining Unverified Technical & Operational Assumptions

| ID | Assumption | Current Basis / Evidence | Why Unproven Locally (Verification Stage) |
|---|---|---|---|
| **A-01** | `firebase-functions/v2/tasks` + Admin SDK `TaskOptions.dispatchDeadlineSeconds: 15` enforces `15s` HTTP cutoff and maps `retryConfig.maxRetrySeconds: 60` + `maxAttempts: 5` to Cloud Tasks `AND` termination cleanly | Official Cloud Tasks v2 REST docs + Firebase v2 docs | Requires deploying & force-failing a test task in **Stage 5 Canary** (`gcloud tasks queues describe` + live timeout test). |
| **A-02** | Healthy Cloud Tasks initial dispatch jitter `Q_initial_lag` stays within `~0.2s–3s` (`1.5s–4s` KO sync / `6.5s–9s` dispute target) | Standard regional Cloud Tasks behavior | Depends on `<DB_REGION>` (**unverified**), Cloud Run cold starts (`minInstances = 0` vs `1`), and Firebase queue provisioning (**Stage 5 Canary**). |
| **A-03** | Cloud Run Node 22 cold start (`~2s–8s`) stays within target budgets without `minInstances = 1` | General Node 22 Cloud Run profile | Measured cold-start latency vs budget alert cost only verifiable in **Stage 5 Canary**. |
| **A-04** | `aboSweepOverdueDeadlines` (`1-min` cron, `limit(100)`, `45s` loop budget) drains overdue backlog inside 1 tick under normal load | Estimated query + TX cost | Live throughput depends on concurrent active players and Firestore contention; unverified under real load (**Stage 5+**). |
| **A-05** | `15s` `dispatchDeadline` vs `30s` Cloud Run worker `timeoutSeconds` avoids spurious duplicate TX collisions when Firestore TX stalls briefly | Engineering design target | Must validate inner Firestore TX timing logs in **Stage 5 Canary**. |
| **A-06** | Wait time to drain active Stage 5/6 matches before R2->R1 Rules rollback (`15 min` max) completes cleanly without client sync errors | Match duration / disconnect bounds | Assumes active match cleanup/heartbeat termination works under mobile backgrounding (**Stage 4–5**). |
| **A-07** | Option 6B equalized Ranked stats + asymmetric distinct-opponent fairness keeps R2 false-positive Ranked cooldown rate near zero | Logic analysis (`Step 7 §3D`) | Real mobile cellular packet-loss patterns unmeasured until **Stage 5 Canary / Stage 6 Beta**. |
| **A-08** | Existing R1 `9/9` Firestore Emulator + `46/46` Android tests remain valid up to current workspace state (`2026-12-16`) | Verified in Step 7 preflight checks (`eb2bf555...` rules intact); not re-executed in Steps 7A–7C | Re-verified as Stage 4 Gate A regression baseline. |
| **A-09** | Play Integrity token pass rate on real user devices reaches `>= 98%` over `>= 48h` Canary | Rollout threshold target | Cannot test real Play Integrity hardware attestation in local emulator or container (**Stage 5 Canary**). |
| **A-10** | Sibling app `com.sogo.chatandmeet` does not rely on any conflicting Firestore/Auth assumptions affected by R2 | Isolation design | Project-wide Firestore App Check (`AC-4`) & Auth deletion (**Decision #2**) remain unverified until owner sibling audit. |
| **A-11** | No `firebase-tools` local Cloud Tasks timer auto-dispatch exists for delayed `scheduleTime` tasks | Known Firebase Emulator Suite behavior | Stage 4 tests use direct task handler + sweeper harness; real delayed HTTP task scheduling unverified until **Stage 5**. |

### 4.2 External Dependencies (Outside Container Control)

| # | External Dependency / Owner Gate | Required Stage | Blocking Status |
|---|---|---|---|
| **D-01** | **Owner Authorization for Stage 2 Backup & Stage 3 Local Gate A** | Stage 2 -> Stage 3 | **`BLOCKED`** |
| **D-02** | **`Decision #1`:** GCP Blaze Billing Upgrade + Budget Alerts on `gen-lang-client-0431487205` (`492343241434`) | Stage 5 (Gate B) | **`BLOCKED`** |
| **D-03** | **`Decision #2`:** Shared Firebase Auth Deletion Policy (`DB_ID` wipe vs project-wide `admin.auth().deleteUser`, impacting `com.sogo.chatandmeet`) | Stage 3 (`accountDeletion.ts`) / Stage 5 | **`BLOCKED`** |
| **D-04** | **`Decision #3`:** Exact GCP `<DB_REGION>` of `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` | Stage 5 (Gate B) | **`BLOCKED`** |
| **D-05** | **`Decision #4`:** Authenticated `firebase` CLI & `gcloud` Operator + IAM Roles (`Functions Developer`, `Cloud Tasks Enqueuer/Queue Admin`, `Datastore Index Admin`, `Rules Admin`, `App Check Admin`, `Artifact Registry Writer`, `Service Account User`) | Stage 5 (Gate B) | **`BLOCKED`** *(Container has `No authorized accounts`, no `gcloud`)* |
| **D-06** | **GCP APIs & Ops Infra:** Enable `cloudtasks.googleapis.com` & `cloudscheduler.googleapis.com`; provision `abo-ko-sync` & `abo-ko-dispute` queues, `1-min` `aboSweepOverdueDeadlines` job, and 3 Cloud Monitoring alert policies | Stage 5 (Gate B) | **`BLOCKED`** |
| **D-07** | **Play Console / App Check Registration:** Link Play Integrity API + register Play App Signing & Upload SHA-256 certificates in Firebase App Check | Stage 5 (Gate B) | **`BLOCKED`** |
| **D-08** | **`Decision #5` + `>= 48h` Stage 5 Canary Telemetry + Sibling Audit (`AC-4`):** Cutover approval to `enforceAppCheck: true`, `enforceEpochInSync = true`, strict R2 `firestore.rules` | Stage 6 (Gate C) | **`BLOCKED`** |
| **D-09** | **R3 Authoritative 60Hz Cloud Run Combat Server:** Eliminates client-authoritative `HP` / `Super` / hitbox trust | Post-R2 (`R3`) | **`BLOCKED` (Deferred to R3)** |

---

## 5. Final Validation Sign-Off State

- **Stage 1 (Documentation Complete — Steps 1–7C Validated):** **`PASS` *(Awaiting Owner Review of Step 7C)***
- **Stage 2 (Backup Creation Authorized):** **`BLOCKED`**
- **Stage 3 (Local Implementation Authorized — Gate A):** **`BLOCKED`**
- **Stage 4 (Local Tests Passed — Gate A Exit):** **`BLOCKED`**
- **Stage 5 (Cloud Deployment / Canary — Gate B):** **`BLOCKED`**
- **Stage 6 (Production Release & Security Cutover — Gate C):** **`BLOCKED`**

**PHASE 3B R2 STEP 7C FINAL TECHNICAL VALIDATION COMPLETE — STOPPING HERE FOR OWNER REVIEW. ZERO SOURCE CODE, TESTS, FIRESTORE RULES, INDEXES, GRADLE FILES, CONFIG, BACKUPS, REPORTS (STEPS 7/7A/7B), OR FIREBASE/GCP RESOURCES MODIFIED.**
