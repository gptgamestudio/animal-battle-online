# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 7: FINAL BLOCKER RESOLUTION PLAN

**Plan Date (UTC):** 2026-12-16T11:20:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY FINAL BLOCKER RESOLUTION PLAN (NO CODE, RULES, INDEXES, TESTS, GRADLE, CONFIG, BILLING, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Project & Target Isolation:** Package `com.aistudio.animalbattle.kxmpzq` | Firebase Project `gen-lang-client-0431487205` (`492343241434`) | Named Firestore Database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` *(Strict isolation from co-resident `com.sogo.chatandmeet` and `(default)` database)*  

---

## Executive Summary

This Step 7 Final Blocker Resolution Plan reconciles all prior R2 planning and review documents (`Step 1` through `Step 6`), records the owner's locked **Option 6B** competitive-balance policy, resolves all **five remaining critical architectural/security blockers (`A`–`E`)**, locks down the exact **16-file (+1 optional) backup and rollback matrix**, and establishes an evidence-backed **Gate A / Gate B / Gate C** readiness checklist.

### High-Level Verdicts

| Area | Step 7 Verdict | Summary of Evidence & Resolution |
|---|---|---|
| **1. Required Document Reconciliation** | **PARTIAL** *(Clarified)* | **`PHASE3B_R2_STEP5_IMPLEMENTATION_PLAN_FULL.md` does not exist**; verified actual Step 5 file is `PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md` (`30,147 B`) alongside `.build-outputs/phase3b/PHASE3B_R2_STEP2_IMPLEMENTATION_PLAN.md` (`51,620 B`) and `PHASE3B_R2_STEP6_INDEPENDENT_REVIEW_AND_CORRECTIONS_FULL.md` (`51,304 B`). All cross-document contradictions are resolved in §1. |
| **2. Owner Decision — Option 6B** | **PASS** *(Policy Locked; Unimplemented)* | `ONLINE_RANKED` normalizes all fighters to equal base stats (`0` upgrades); `ONLINE_CASUAL` & `PRIVATE_ROOM` use immutable server-verified upgrade snapshots; `VS_AI` preserves local progression (isolated from Ranked Elo). |
| **3A. Durable KO & Dispute Resolution** | **PASS** *(Designed)* / **PARTIAL** *(Emulator Testing)* | Replaced Step 6 client-recalled `RESOLVE_KO_PENDING`/`RESOLVE_DISPUTE` with **Cloud Tasks (`onTaskDispatched`)** `1.2s`/`6.0s` server deadlines + persisted Firestore deadline fallback (`aboHeartbeat` / `aboGetActiveMatch` catch-up + `onSchedule` reaper). Zero matches can hang on client close. |
| **3B. Safe Legacy `maxHp` Handling** | **PASS** *(Designed)* | Explicitly **forbids** Step 6 `§5.3` inference of `hpLevel` from current `p*Hp`. Enforces `schemaVersion >= 2` filtering on R2 matchmaking/rooms and safe non-Ranked degradation if any legacy `p*MaxHp == null` doc appears. |
| **3C. Sequence Numbers & Reconnect Epochs** | **PASS** *(Designed)* | Replaced Step 6's `+2000` window with **server-incremented `p1Epoch`/`p2Epoch` session epochs** via `aboAcquireMatchSessionEpoch` + tighter `<= cur + 900` transport jump bound + stale-session rejection. Explicitly states sequence monotonicity **does not prove combat authenticity**. |
| **3D. Fair Dispute-Abuse Enforcement** | **PASS** *(Designed)* | Eliminated Step 6's symmetric 3-strike 24h auto-lockout (targeted griefing vector). Replaced with forensic role attribution, distinct-opponent thresholds (`>= 5` distinct opponents + `>= 30%` rate), proportional tiered Ranked cooldowns, and support/appeal visibility. |
| **3E. R2 vs. R3 Combat Authority** | **PASS** *(Documented)* / **BLOCKED** *(Full Ranked Trust Until R3)* | Explicitly bounds R2 to settlement/economy/timers/attribution security. Mandates **R3 Cloud Run WebSocket 60Hz `BattleEngine` server** for combat trust and imposes Beta/Pre-Season guardrails + marketing restrictions on R2 Ranked until R3 passes validation. |
| **4. 16-File Backup & Rollback Scope** | **PASS** *(Audited)* / **BLOCKED** *(Execution)* | Verified all 16 mandatory existing targets (15 original + `Phase3BR1SecurityAlignmentTest.kt`, exact byte sizes on disk), optional `firebase-blueprint.json`, new `functions-animal-battle/**` & R2 tests, and immutable "NEVER CHANGE" files. Backup creation stays `BLOCKED` until Gate A approval. |
| **5. Gate A Readiness Checklist** | **PASS** *(Spec Ready)* / **BLOCKED** *(Approval & Cloud Infra)* | Separates **Tier 1: Gate A Local Build** (blocked only on owner Gate A go-ahead), **Tier 2: Gate B External Cloud Deploy** (blocked on Blaze, Auth scope, `<DB_REGION>`, CLI/IAM, Cloud Tasks, Play Integrity SHA-256), and **Tier 3: Production / Ranked Release** (blocked on Canary `AC-2/AC-3` + R3). |

---

## 1. Required Document Audit & Cross-Report Reconciliation

### 1.1 Exact Inventory of Inspected Documents & Discrepancy Note
Inspection of `/` and `/.build-outputs/phase3b/` confirms:

| Requested / Referenced Document | Actual Verified Path on Disk | Size & Status | Note / Discrepancy |
|---|---|---|---|
| `"PHASE3B_R2_STEP5_IMPLEMENTATION_PLAN_FULL.md"` | **Does NOT exist** anywhere in workspace | **NOT FOUND** | **Naming Discrepancy:** No file with that exact name was created. The actual Step 5 document in project root is **`PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md`** (`30,147 B`, SHA-256 `d808b3c69f760dfdc6b3256a048dd1d8de2bec3177079d4e6ebfd7350fa32104`), paired with `.build-outputs/phase3b/PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS.md`. Meanwhile, the earlier R2 implementation plan is `.build-outputs/phase3b/PHASE3B_R2_STEP2_IMPLEMENTATION_PLAN.md` (`51,620 B`). |
| `"PHASE3B_R2_STEP6_INDEPENDENT_REVIEW_AND_CORRECTIONS_FULL.md"` | `/PHASE3B_R2_STEP6_INDEPENDENT_REVIEW_AND_CORRECTIONS_FULL.md` & `/.build-outputs/phase3b/PHASE3B_R2_STEP6_INDEPENDENT_REVIEW_AND_CORRECTIONS.md` | **VERIFIED** (`51,304 B`, SHA-256 `ff6b97ca...`) | Reviewed in full and cross-checked against codebase. |
| Step 1–4 Supporting Reports | `.build-outputs/phase3b/PHASE3B_R2_STEP1_ARCHITECTURE_PREFLIGHT.md` (`30,182 B`), `STEP2` (`51,620 B`), `STEP3` (`24,219 B`), `STEP4` (`35,047 B` + `_FULL.md`) | **VERIFIED** | Cross-checked to ensure zero lost invariants from R1 (`PHASE3B_R1_FINAL_PATCH_VERIFICATION.md`: `9/9` Firestore Emulator tests, `46/46` Android tests). |

### 1.2 Contradictions Resolved Across Steps 2–6
1. **Option 6A vs. Option 6B (`Step 4 §5` / `Step 6 §5` vs. Owner Decision):** Earlier recommendations leaned toward applying `animalUpgrades` across all online modes (Option 6A). **Resolved:** Owner formally selected **Option 6B** (§2 below), normalizing `ONLINE_RANKED` to base stats while retaining immutable server upgrade snapshots in `ONLINE_CASUAL` & `PRIVATE_ROOM`.
2. **Client Polling vs. Durable Server KO/Dispute Deadlines (`Step 6 §2.2`):** Step 6 assumed the claiming client stays alive to trigger `RESOLVE_KO_PENDING` (`1.2s`) and `RESOLVE_DISPUTE` (`6s`). **Resolved:** Superseded by **Cloud Tasks + persisted Firestore deadlines + sweepers** (§3A).
3. **Legacy `p*Hp` Inference vs. Strict Non-Inference (`Step 6 §5.3:237`):** Step 6 included an `else` clause inferring `hpLevel` from `match.p1Hp > spec.baseHp`. **Resolved:** Prohibited unconditionally (§3B).
4. **Sequence Jump Allowance `+2000` vs. Epoch-Bound Seq (`Step 6 §7.3`):** Step 6 jumped from `+600` to `+2000` to survive reconnects and `10.5s` drops. **Resolved:** Replaced with **server-owned `p*Epoch` session epochs** + capped `<= cur + 900` delta (§3C).
5. **Symmetric 3-Strike Dispute Lockout (`Step 6 §2.2:122`):** Counting disputes against both players enabled targeted griefing. **Resolved:** Replaced with asymmetric forensic attribution, distinct-opponent metrics, and proportional Ranked cooldowns (§3D).
6. **File Inventory Count (`Step 4 §6.1` vs. `Step 5 §8.1` vs. `Step 6 §4`):** Step 4 listed 15 paths but wrote "14", omitted `Phase3BR1SecurityAlignmentTest.kt`, and Step 5 omitted the list. **Resolved:** Full verified 16-file (+1 optional) matrix locked in §4.

---

## 2. Owner Design Decision — Option 6B (Competitive Stat Normalization)

**Status:** **`PASS` (Design Policy Locked; Implementation Deferred to Gate A)**

### 2.1 Canonical Mode-by-Mode Stat Policy

| Mode (`GameMode` / Firestore `mode`) | Stat Source | Upgrades Applied? | Snapshot Behavior | Rank (`rankPoints`) Eligibility |
|---|---|---|---|---|
| **`ONLINE_RANKED`** (`"ranked"`) | Server `ANIMAL_CATALOG[animalId]` base stats ONLY (`hp: baseHp, atk: baseAttack, def: baseDefense, spd: baseSpeed`) | **NO (`0 / 0 / 0 / 0`)** | Server writes `p1Upgrades = {hp:0,atk:0,def:0,spd:0}`, `p2Upgrades = {hp:0,atk:0,def:0,spd:0}`, `p1MaxHp = spec1.baseHp`, `p2MaxHp = spec2.baseHp` onto `matches/{matchId}` (`schemaVersion: 2`). | **YES** *(server Elo `[8..45]`, bounded by R2 safeguards & R3 caveats)* |
| **`ONLINE_CASUAL`** (`"casual"`) | Server-read `users/{uid}.animalUpgrades` (`[0..10]` integer clamped) + `ANIMAL_CATALOG` | **YES** *(validated server-side)* | Server computes `p*Upgrades` and `p*MaxHp = baseHp + hpLevel * 85` once at match create/join; **frozen immutably** for the match (`schemaVersion: 2`). | **NO** (`rankDelta = 0`) |
| **`PRIVATE_ROOM`** (`"private"`) | Server-read `users/{uid}.animalUpgrades` (`[0..10]` integer clamped) + `ANIMAL_CATALOG` | **YES** *(validated server-side)* | Server computes `p*Upgrades` and `p*MaxHp = baseHp + hpLevel * 85` once at room create/join/invite accept; **frozen immutably** (`schemaVersion: 2`). | **NO** (`rankDelta = 0`) |
| **`VS_AI`** & **`TRAINING`** *(offline)* | Local `UserProfile.computedStatsFor(animalId)` (`users/{uid}.animalUpgrades`) | **YES** | Client offline only. `VS_AI` rewards settled by `aboRecordAiBattle` using server catalog + rate caps; `TRAINING` awards `0`. | **NEVER** (`rankDelta = 0`, zero leaderboard touch) |

### 2.2 How Option 6B Protects Competitive Fairness
1. **Eliminates Stat P2W / Grind Asymmetry in Ranked:** In `GameModels.kt:148–152`, a fully upgraded Lv10 fighter gains **`+850 HP`** (`+62%` to `+92%` more health), **`+80 ATK`**, **`+60 DEF`**, and **`+60 SPD` (`+144 px/s`)** over a Lv0 opponent — enough to dominate identical skill matchups regardless of player ability. Option 6B ensures two players picking Lion in `ONLINE_RANKED` always enter with exact `1050 HP / 92 ATK / 78 DEF / 82 SPD`, making Ranked leaderboard placement reflect matchup skill rather than account age or coin grind.
2. **Preserves Progression Economy Purpose:** Players still earn coins/XP from all modes to unlock all 10 fighters (`200–450` coins) and invest in upgrades (`80 + level * 65` coins) that meaningfully power up `VS_AI`, `ONLINE_CASUAL`, and `PRIVATE_ROOM` friend battles.
3. **Stops Mid-Match Upgrade Injection & `maxHp` Drift:** Storing `p1MaxHp` and `p2MaxHp` immutably on `matches/{matchId}` fixes `BattleViewModel.kt:190–191` vs. `GameRepository.kt:540` divergence and prevents a player from upgrading HP on a second device mid-match to skew `aboClaimTimeOver` percentages.

### 2.3 Exact Server & Client Validation Rules for Option 6B
- **Zero Client Stat/Mode Trust:** Creation/join callables (`aboFindOrCreatePublicMatch`, `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboSendChallengeInvite`, `aboRespondToChallengeInvite`) reject any caller-supplied `upgrades`, `stats`, or `maxHp` and enforce strict mode binding:
  - Public queue accepts **only** `mode in ['ranked', 'casual']`.
  - Private rooms/invites set **only** `mode = 'private'` (never convertible to `'ranked'`).
- **Server Snapshot Helper `resolveServerFighterSnapshot(userData, wireMode)`:**
  1. Verify `animalId` is a valid `AnimalCatalog` ID AND `animalId in userData.unlockedAnimals` (else safe default `'LION'` + `/anticheatFlags` log).
  2. If `wireMode === 'ranked'`: unconditionally return `upgrades = { hp: 0, atk: 0, def: 0, spd: 0 }`, `maxHp = CATALOG[animalId].baseHp`. *(User's stored `animalUpgrades` in `users/{uid}` is never read into combat stats for Ranked, nor modified.)*
  3. If `wireMode in ['casual', 'private']`: read `raw = userData.animalUpgrades?.[`${animalId}_${stat}`]`, coerce invalid/non-finite types to `0`, truncate and clamp strictly `[0, 10]`, log `/anticheatFlags` (`OUT_OF_BOUNDS_UPGRADE`) if clamped, and compute `maxHp = CATALOG[animalId].baseHp + upgrades.hp * 85` (`920..2210`).
- **Firestore Rules Immutability:** `mode`, `schemaVersion`, `p1Upgrades`, `p2Upgrades`, `p1MaxHp`, and `p2MaxHp` are excluded from all client `allow update` `affectedKeys()`.
- **Android Client Alignment (`BattleViewModel.startOnlineBattle` / `resumeOnlineBattle`):**
  - If `match.mode == "ranked"`: always build `AnimalUpgradeLevels()` (`0,0,0,0`) regardless of local profile cache, while verifying `match.p1MaxHp == spec1.baseHp` & `match.p2MaxHp == spec2.baseHp`.
  - If `match.mode in ["casual", "private"]`: hydrate directly from `match.p1Upgrades` / `match.p2Upgrades` (never from `BattleEngine` hardcoded zeros or current `p*Hp`).

---

## 3. Resolution of All Five Critical Blockers (A–E)

### 3A. Blocker A — Durable Server-Managed KO Sync (`1.2s`) & Dispute (`6.0s`) Deadlines

**Status:** **`PASS` (Architecture & Contracts Locked)** / **`PARTIAL` (Emulator Requires Task-Handler + Sweeper Harness)**

#### 1. Why Step 6's Client-Triggered Resolution Failed
Step 6 (`§2.2`) required the claiming client to sleep `1.2s` or `6.0s` and invoke `RESOLVE_KO_PENDING` / `RESOLVE_DISPUTE`. If the claimant closes the app, background-kills WebView/coroutines, or drops connectivity right after pressing KO or dying, **no Cloud Function ever wakes up**, leaving `matches/{matchId}` stuck in `status = 'active'` and stranding the opponent or `presence/{uid}`.

#### 2. Selected Server Mechanism: Cloud Tasks (`onTaskDispatched`) + Persisted Deadlines + Dual Catch-Up
Evaluate alternatives:
- **Pure Cloud Scheduler Cron:** `60s` minimum interval — unacceptable `10x–50x` latency overshoot on a `1.2s` KO sync window and `6s` dispute deadline.
- **Holding `aboReportRoundKo` HTTP Open (`await delay(6000)`):** Wastes instance concurrency/billing, breaks cleanly if mobile client drops the HTTPS socket mid-flight, and risks duplicate execution.
- **Selected Solution — Cloud Tasks Task Queue (`firebase-functions/v2/tasks` `onTaskDispatched`) + Persisted Firestore Deadlines:**
  1. When `aboReportRoundKo` opens a `1.2s` Single-`SELF_KO` window or `6.0s` `OPPONENT_KO_CLAIMED` dispute window inside a Firestore transaction, it persists the exact deadline (`Timestamp.fromMillis(serverNowMs + 1200)` or `+ 6000`) plus `nextDeadlineAt` directly inside `matches/{matchId}`.
  2. Immediately after transaction commit, `aboReportRoundKo` enqueues a **named Cloud Task** (`scheduleTime = deadline`) targeting two dedicated regional 2nd Gen Task Queue functions in `functions-animal-battle`:
     - `aboResolveKoSyncTask` (`1.2s` single-`SELF_KO` window)
     - `aboResolveKoDisputeTask` (`6.0s` uncorroborated `OPPONENT_KO_CLAIMED` window)
  3. **Zero-Drop Catch-Up Guarantees (Even If Cloud Tasks Fails or Delays):**
     - **Client-Piggyback Sweeper:** Any active `aboHeartbeat`, `aboClaimOpponentDisconnect`, `aboClaimTimeOver`, `aboAcquireMatchSessionEpoch`, or `aboGetActiveMatch` on that match checks `match.koClaims?.syncDeadlineAt` / `disputeDeadlineAt` and **resolves any overdue deadline inline inside its transaction**.
     - **Scheduled Backup Reaper (`aboSweepOverdueDeadlines`):** Lightweight Cloud Scheduler job (`every 5 minutes`, querying `.where('status', '==', 'active').where('nextDeadlineAt', '<=', Timestamp.now()).limit(50)`) catches orphaned matches where **both** clients went offline AND Cloud Tasks exhausted retries.

#### 3. Exact Durable Task Contract

| Property | Specification |
|---|---|
| **Deadline Persistence Schema** (`matches/{matchId}`) | `koClaims: { round, koEpoch, p1Claim?, p1At?, p2Claim?, p2At?, syncDeadlineAt?, disputeDeadlineAt?, syncTaskKey?, disputeTaskKey? }`, plus top-level indexed `nextDeadlineAt: Timestamp | null` *(equals `min(active syncDeadlineAt, disputeDeadlineAt)` or `null`)* |
| **Deterministic Idempotency Keys** | `syncTaskKey = abo-kosync-${matchId}-r${roundNumber}-e${koEpoch}`<br>`disputeTaskKey = abo-kodisp-${matchId}-r${roundNumber}-e${koEpoch}`<br>Passed as Cloud Tasks `name` (`.../tasks/${taskKey}`). Duplicate `.createTask()` calls return gRPC `6 ALREADY_EXISTS` (handled silently as idempotent OK). |
| **Transaction Locking & Concurrency** | Worker opens single `db.runTransaction()`, reads `matches/{matchId}` (+ user/presence refs), checks:<br>`status === 'active' && settledAt == null && roundNumber === payload.round && koClaims?.koEpoch === payload.koEpoch`.<br>If mutual agreement or round advance already cleared `koClaims`, TX exits cleanly without writes and worker returns `200 OK`. |
| **Retry Behavior** | Cloud Tasks queue `retryConfig`: `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetryDuration: "60s"`. Transient `ABORTED`/`UNAVAILABLE`/`5xx` triggers retry; permanent state-already-resolved returns `200 OK` immediately (zero infinite retry loops). |
| **Worker Failure Recovery** | Because `syncDeadlineAt` / `disputeDeadlineAt` & `nextDeadlineAt` live durably in Firestore, failed/dropped tasks are automatically resolved by (a) live player's next `aboHeartbeat` / `aboGetActiveMatch`, or (b) `aboSweepOverdueDeadlines` (5-min Cloud Scheduler sweep). |
| **Disconnect & Time-Over Precedence** | Inside every resolution TX (task worker, `aboReportRoundKo`, `aboHeartbeat`, or reaper), evaluate in strict priority order:<br>**1.** Already `status !== 'active'` or `settledAt != null` -> no-op.<br>**2.** **`time_over` already elapsed** (`serverNowMs >= roundAnchorMs + roundThresholdMs`) if `claimant` didn't claim KO after legitimate KO? Wait: KO claims made *before* timeout settle KO; if neither resolved and `time_over` hasn't settled -> evaluate Disconnect.<br>**3.** **Disconnect Precedence (`>= 12_500ms` / `18_500ms` stale `effectiveOppSeenMs`):** If `p1Claim == 'OPPONENT_KO_CLAIMED'` while P2 stopped heartbeating `>= 12.5s` ago (P2 crashed/force-quit right when KO'd!), **disconnect settlement wins over `'disputed'`** — awarding P1 `'disconnect'` instead of penalizing P1 with `'disputed'`!<br>**4.** **Mutual Agreement (`SELF_KO + SELF_KO` -> Double KO; `SELF_KO + OPPONENT_KO_CLAIMED` -> decisive round winner):** Instant `transitionRoundOrSettleTx` (`koEpoch += 1`, `koClaims = null`, `nextDeadlineAt = null`).<br>**5.** **Expired `syncDeadlineAt` (`>= 1,200ms` with single `SELF_KO` and no opponent `SELF_KO`):** Settle decisive round win for opponent cleanly (`transitionRoundOrSettleTx`).<br>**6.** **Expired `disputeDeadlineAt` (`>= 6,000ms` with single `OPPONENT_KO_CLAIMED` and active opponent `< 12.5s`):** Settle match **`finishReason = 'disputed'`, `winnerUid = null`, `0` rewards, `0` Elo** + log forensic `/anticheatFlags/{matchId}` (§3D). |
| **Local Emulator Note** | Firebase Emulator Suite (`firebase-tools`) does not fire delayed GCP Cloud Tasks schedules automatically; Stage 1 integration tests MUST test: (a) deterministic task payload/key generation, (b) `409 ALREADY_EXISTS` dedupe, (c) invoking `aboResolveKoSyncTask` & `aboResolveKoDisputeTask` handlers at `t+1.2s` & `t+6s` under concurrent race conditions, and (d) `aboHeartbeat` + `aboSweepOverdueDeadlines` fallback when task enqueue is simulated failed. |

---

### 3B. Blocker B — Safe Legacy `maxHp` Handling (Zero Current-HP Inference)

**Status:** **`PASS` (Policy Locked)**

#### 1. Defect Eliminated from Step 6
Step 6 (`§5.3:237`) permitted inferring `hpLevel = ((match.p1Hp - spec.baseHp) / 85)` if `p1MaxHp` and `p1Upgrades` were absent. **This is strictly prohibited:**
- `match.p1Hp` / `match.p2Hp` represents **current damaged HP** and is writable by the client slot owner during combat (`firestore.rules`).
- Using damaged `p1Hp` to infer `maxHp` causes silent stat corruption (e.g., a Lv10 fighter damaged from `2170` down to `1360` looks like Lv0 `1360/1360 = 100%` HP at `time_over`!).
- Allowing a client with an unknown baseline (`p*MaxHp == null`) to win `ONLINE_RANKED` `time_over` lets untrusted initial HP bias competitive Elo.

#### 2. Canonical Step 7 Legacy Compatibility & Rejection Policy
1. **Strict Schema Tag (`schemaVersion: 2`):** Every match created by R2 Cloud Functions carries `schemaVersion = 2`, immutable `p1Upgrades`, `p2Upgrades`, `p1MaxHp`, and `p2MaxHp`.
2. **Stage 4 Canary Queue Isolation (Prevents Mixed R1/R2 Matches Without Extra Indexes):**
   - During Stage 4 Canary (while any legacy R1 APK may still create `waiting` matches directly under R1 rules without `p*MaxHp`), `aboFindOrCreatePublicMatch` queries `(status == 'waiting' && mode == wireMode ORDER BY updatedAt DESC LIMIT 25)` and **skips any candidate where `candidate.schemaVersion !== 2 || candidate.p1MaxHp == null`** (enforced inside both pre-filter and `db.runTransaction()`). R1 matches only match R1 clients (which settle via R1 path before Stage 5 locks R2 rules); R2 clients only match R2 `schemaVersion: 2` server-snapshotted matches!
3. **Android `BattleViewModel` Behavior on Legacy/Malformed Docs:**
   - **Never** read `match.p1Hp` or `match.p2Hp` to infer `upgrades` or `maxHp`.
   - Under **Option 6B**, `ONLINE_RANKED` unconditionally uses `AnimalUpgradeLevels()` (`0,0,0,0`) and `AnimalSpec.baseHp`.
   - In `ONLINE_CASUAL` / `PRIVATE_ROOM`: require explicit `match.p1Upgrades` & `match.p1MaxHp` (if `null` on an unexpected doc, fall back strictly to conservative base `AnimalUpgradeLevels()` = `0` upgrades and surface non-ranked local notice, **never** inferring from `p*Hp`).
4. **Server `aboClaimTimeOver` & `settleMatchTransaction` Legacy Guard:**
   - If a match lacking trusted `p1MaxHp` or `p2MaxHp` (`schemaVersion !== 2`) ever hits R2 server endpoints:
     - **`ONLINE_RANKED`:** Server **refuses** to compute percentage wins or grant Ranked Elo/coins/XP from untrusted current HP. Settles deterministically with **`finishReason = 'draw'`, `winnerUid = null`, `rankDelta = 0`**, symmetric flat participation fallback (or throws `FAILED_PRECONDITION: "LEGACY_MATCH_REQUIRES_R1"` if untouched by R2 client), and logs `/anticheatFlags/{matchId}` (`reason: 'MISSING_SERVER_MAXHP'`).
     - **`ONLINE_CASUAL` / `PRIVATE_ROOM`:** Likewise **never** infers from `match.p*Hp`; falls back strictly to `ANIMAL_CATALOG[animalId].baseHp` only OR settles cleanly as `draw` / `0` differential if `p*Hp > baseHp` makes ratio `> 1.0`, guaranteeing zero fabricated advantage.

---

### 3C. Blocker C — Sequence Numbers, Reconnect Epochs, & Transport Replay Defense

**Status:** **`PASS` (Architecture Locked)**

#### 1. Why `p*Seq` Does NOT Prove Combat Authenticity
Explicitly documented invariant for all R2 reviews, docs, and tests:
- Sequence numbers (`p1Seq`, `p2Seq`) enforce **frame ordering and stale-packet rejection ONLY**.
- Even tight monotonic rules (`req.p1Seq >= cur.p1Seq && req.p1Seq <= cur.p1Seq + MAX_SEQ_STEP`) **cannot** prevent a modified APK from sending monotonically valid sequence numbers attached to frozen `p1Hp = p1MaxHp`, fabricated `p1Super = 100`, or teleported `p1X`/`p1Y` coordinates. Combat action authenticity requires **R3 server-side input simulation**.

#### 2. Reconnect Session Epochs (`p1Epoch`, `p2Epoch`) Architecture
Instead of widening `p*Seq` to `+2000` (which masked reconnect gaps inside a single numeric counter and left zombie app instances able to overwrite live frames if they shared `matchSeq`), Step 7 separates **session lifetime (`p*Epoch`)** from **per-session frame sequencing (`p*Seq`)**:

| Field | Owner | Rule / Lifecycle | Purpose |
|---|---|---|---|
| `p1Epoch`, `p2Epoch` *(int, init `1`)* | **Server Only** *(Never in client `affectedKeys`)* | Initialized to `1` on match create/join. Incremented (`+= 1`) exclusively by transactional callable **`aboAcquireMatchSessionEpoch(matchId)`** on reconnect (`resumeOnlineBattle`), alongside `p*LastSeenAt = serverTimestamp()`. | Terminates any lingering/zombie coroutine, second device login, or delayed packet from an earlier process epoch immediately via Firestore Rules. |
| `p1Seq`, `p2Seq` *(int, init `0`)* | **Slot Owner Client Relay** *(with Firestore bounds)* | Monotonic non-decreasing across the entire match (`req.p1Seq >= cur.p1Seq`), **capped at `req.p1Seq <= cur.p1Seq + 900`** per write (`900 frames = 15.0s at 60Hz`, covering the full `12.5s` disconnect window cleanly with buffer). Never resets between Rounds 1->2->3. | Prevents out-of-order delayed network frames from regressing state and blocks `int64` / synthetic huge jumps. |

#### 3. Reconnect Hydration, Stale-Session Rejection, & Concurrency Behavior
1. **Reconnect Handshake (`aboGetActiveMatch` -> `aboAcquireMatchSessionEpoch(matchId)`):**
   - On reconnect in `GameViewModel` -> `BattleViewModel.resumeOnlineBattle`:
   - Client calls `aboAcquireMatchSessionEpoch(matchId)` inside a server transaction:
     - Checks `match.status === 'active' && match.settledAt == null`. *(If opponent already claimed `'disconnect'` 100ms earlier, TX returns `{ resumed: false, finishedMatch }` cleanly — client shows final result instead of spawning an orphaned fight!)*
     - Increments `p{slot}Epoch = curEpoch + 1`, stamps `p{slot}LastSeenAt = serverTimestamp()`, and returns `{ epoch: newEpoch, minSeq: cur.p{slot}Seq + 1, matchSnapshot }`.
   - `BattleEngine.createResumedOnlineBattle(...)` initializes:
     - `matchSeq = returned.minSeq` (`cur.p*Seq + 1`),
     - `localSessionEpoch = returned.epoch`,
     - `lastSyncedSeq = matchSeq`,
     - Fighter HP clamped strictly `<= cur.p*Hp` & `<= serverMaxHp` (preserving round damage!).
2. **Stale-Session Rejection (`firestore.rules` + Observer):**
   - Active slot `firestore.rules` requires:
     `req.p1Epoch is int && req.p1Epoch == cur.p1Epoch && req.p1Seq is int && req.p1Seq >= cur.p1Seq && req.p1Seq <= cur.p1Seq + 900`.
   - Notice: because `p1Epoch` is **immutable to clients** (`p1Epoch` NOT in client `affectedKeys`), any delayed coroutine or second device running with old `epoch = 1` receives immediate **`PERMISSION_DENIED`** the instant server bumps `p1Epoch = 2`!
   - In `BattleViewModel.startOnlineObserver`: track `lastAppliedOppEpoch` and `lastAppliedOppSeq`. Apply remote `oppAction`/`X`/`Y`/`Hp`/`Super` only if `remoteOppEpoch > lastAppliedOppEpoch || (remoteOppEpoch == lastAppliedOppEpoch && remoteOppSeq >= lastAppliedOppSeq)` (process server-owned `status`, `roundNumber`, `p*RoundWins`, timestamps **before** the epoch/seq gate!).
3. **Justified `MAX_SEQ_STEP = 900` & Concurrent `pushCombatSlotSync` Behavior:**
   - Why `900`: `BattleEngine` loops at `60Hz`. During temporary packet blackouts just below the `12.5s` disconnect cutoff (`12.5s × 60 = 750` frames), local simulation legitimately advances `~750–850` frames before reconnection. `900` frames (`15.0s`) covers 100% of survivable temporary lags while rejecting artificial `10^6` jumps; meanwhile `aboAcquireMatchSessionEpoch` handles real app restarts/reconnects seamlessly with `minSeq = cur.p*Seq + 1` (`step = 1`).
   - During in-flight concurrent `launch { repository.pushCombatSlotSync(...) }` coroutines on cellular jitter: if Frame `#105` commits before Frame `#102` arrives late at Firestore, `#102` fails `req.p1Seq >= cur.p1Seq` (`102 < 105 -> PERMISSION_DENIED`), which `GameRepository.pushCombatSlotSync` silently treats as a non-fatal dropped stale frame without crashing combat!

---

### 3D. Blocker D — Fair Dispute-Abuse Enforcement (Zero Innocent Punishments)

**Status:** **`PASS` (Governance & Safeguards Locked)**

#### 1. Flaw in Step 6 (`§2.2`)
Step 6 incremented dispute counters identically on both participants and auto-banned anyone hitting `>= 3` Ranked disputes in 24h. A cheater could deliberately provoke 3 disputed KOs against an innocent target to lock the victim out of Ranked!

#### 2. Evidence-Based Attribution & False-Positive Protection Architecture
All dispute records live in server-only `/anticheatFlags/{matchId}` and `/userRestrictions/{uid}` (`allow read, write: if false;` in `firestore.rules`):

1. **Asymmetric Forensic Attribution (Not Blunt Shared Blame):**
   When `disputeDeadlineAt` expires or `MUTUAL_VICTORY_CLAIM` fires, the server logs full context into `/anticheatFlags/{matchId}`:
   - `subType`: `'UNCORROBORATED_CLAIMANT_SILENT_OPP'` | `'CLAIMANT_VS_ACTIVE_ALIVE_OPP'` | `'MUTUAL_VICTORY_CLAIM'`
   - `claimantUid`, `respondentUid`
   - **Pre-dispute match state snapshot:** `roundNumber`, `p1RoundWins`, `p2RoundWins`, `p1Hp`, `p2Hp`, `claimantMinHpSeen`, `respondentLastHpSeen`, `roundElapsedMs`, `wasRespondentTrailingOnRounds`
   - **Historical context tag:** Did Claimant repeatedly claim premature KOs when losing, OR did Respondent repeatedly suppress `SELF_KO` while staying connected across multiple unrelated opponents?
2. **Innocent Player & Targeted-Griefing Protection Rules:**
   - **Rule #1 (Distinct-Opponent Counting):** `userRestrictions/{uid}.rankedDisputeStats` tracks a deduplicated sliding map of **unique opponent UIDs** (`distinctOpponentUids7d`) — **10 disputes against the same opponent UID count as `1` distinct incident, not `10`**, blocking stalker/snipe-griefing attacks completely!
   - **Rule #2 (Minimum Sample Size & Rate Threshold):** Minor lag spikes happen in peer-simulated games. **Zero restrictions apply** if:
     - `distinctDisputedOpponents7d < 5`, **OR**
     - User's 7-day dispute rate `(disputedRankedMatches / totalRankedMatches7d) < 0.30` (30%), **OR**
     - The disputed matches include verifiable severe RTT/disconnect recovery telemetry showing genuine transient network instability on *both* sides without unilateral victory claiming.
   - **Rule #3 (Single Match Ambiguity Stays Neutral):** On any individual disputed match below escalation thresholds, **neither player gains or loses Elo (`0 C / 0 XP / 0 Elo`)** and **neither player gets penalized**.
3. **Proportional Escalation Ladder (Statistical Outliers Only):**
   Only when automated attribution flags a persistent outlier (`>= 5` distinct opponents in 7d **AND** `>= 30%` Ranked dispute rate, **OR** `>= 3` distinct-opponent `MUTUAL_VICTORY_CLAIM` collisions where player's reported HP stayed `== maxHp`):
   - **Level 1 — Objective Warning Banner (0 Restriction):** Next Ranked queue attempt returns warning metadata (`disputeNotice = true`) reminding user to check network stability before queuing; match still starts normally.
   - **Level 2 — Proportional Temporary Ranked Cooldown (Modes Preserved):**
     - Trigger #1: **`2 hours`** Ranked queue cooldown.
     - Trigger #2 (repeat after expiry within 14d): **`12 hours`** Ranked queue cooldown.
     - Trigger #3+: **`24 hours`** Ranked queue cooldown.
     - **Blast Radius Strictly Contained:** Cooldown blocks **only** `aboFindOrCreatePublicMatch({ mode: 'ranked' })` (`RESOURCE_EXHAUSTED`). Player retains full access to **`ONLINE_CASUAL`**, **`PRIVATE_ROOM`**, **`VS_AI`**, **`TRAINING`**, Shop/Unlocks, Profile, History, and **`aboDeleteUserAccount`**.
   - **Level 3 — Indefinite Ranked Suspension Requires Manual Admin Review:** Cloud Functions **never** issue permanent bans automatically. Outliers crossing >3 repeated 24h cooldowns write `requiresManualReview: true` in `/anticheatFlags` for human inspection.
4. **Appeals & Transparency (`aboGetModerationStatus`):**
   - Profile/Ranked Lobby calls read-only `aboGetModerationStatus()` returning `{ rankedRestricted: bool, cooldownUntilMs: Long?, caseReferenceId: String?, reasonSummary: String, supportContact: String }`.
   - Uses neutral operational wording (`"Ranked queue paused due to repeated match desyncs. Case Ref: <id>."`) rather than accusing legitimate laggy users of cheating, and gives a concrete reference ID + expiry timestamp + support appeal channel so false positives can be reviewed and cleared via `/userRestrictions/{uid}`.

---

### 3E. Blocker E — R2 vs. R3 Combat Authority & Ranked Launch Guardrails

**Status:** **`PASS` (Explicit Scope Boundary)** / **`BLOCKED` (Full Anti-Cheat Competitive Ranked Until R3)**

#### 1. What R2 Secures vs. What Remains Client-Authoritative
| Security Domain | Enforcement Owner in R2 | Is It Tamper-Proof Against a Modified APK in R2? |
|---|---|---|
| Coins, XP, Levels, Unlocks, Upgrade Purchases | Server (`abo*` Callables + `DB_ID`) | **YES** (client writes `false` in R2 Rules) |
| Elo Formula, Caps `[8..45]`, Pairwise Throttles, Casual/Private/AI Isolation | Server (`settleMatchTransaction`, `aboRecordAiBattle`) | **YES** |
| Private Room Brute-Force, Code Privacy, Invite Binding | Server (`aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `/privateRoomLookup`) | **YES** |
| Per-Round `300s` Clocks (Rounds 1–3) & Server Disconnect Thresholds | Server (`Timestamp.now()`, `countdownStartedAt`, `round2StartedAt`, `round3StartedAt`) | **YES** |
| Monotonic Frame Order (`p*Seq`/`p*Epoch`) & No Mid-Round Healing | Server Rules + Epoch TX | **PARTIAL** *(blocks healing after damage is synced and stale replays; **does NOT** stop frozen `HP = maxHp`)* |
| **Live HP Damage, Hitboxes, Blocking, Dodge i-frames, Super Meter (`0..100`), Coordinates (`X/Y`), Genuine `SELF_KO` Truth** | **Client Devices (`BattleEngine` 60Hz)** | **NO — Fundamentally Client-Authoritative Until R3!** |

#### 2. Mandatory R3 Architecture Requirement
**R3 (Authoritative Real-Time Game Server)** must remove combat trust from player phones:
- Deploy stateful regional **Cloud Run (WebSockets/gRPC)** room instances (using signed short-lived session JWTs issued by R2).
- Clients transmit **only timestamped `BattleInputState`** (`moveLeft`, `moveRight`, `jump`, `attack`, `skill`, `dodge`, `block`, `special`); server runs canonical 60Hz `BattleEngine` physics/hitboxes/Super gain/round timers and commits verified final outcomes to Firestore (`~5` writes/match vs `~10,000+` today).

#### 3. Required Ranked Launch Restrictions Until R3 Passes Validation
Until **R3** passes independent gameplay, latency, and adversarial cheat verification:
1. **Truthful Claims & Store Listing Rule:** R2 **MUST NOT** be marketed or described in store copy, patch notes, or security docs as `"cheat-proof Ranked"`, `"server-validated combat"`, or `"tamper-resistant PvP"`. Accurate framing: *"Server-verified progression, economy, match settlement, room security, and Play Integrity App Check; authoritative real-time combat simulation planned for R3."*
2. **Pre-Season / Beta Ranked Guardrails on R2 Launch:**
   - Label R2 Ranked clearly in-app as **"Ranked Pre-Season (Beta)"**, noting leaderboard resets upon **R3 Authoritative Combat Server** launch.
   - Enforce **Play Integrity `enforceAppCheck: true`** (`AC-3`) requiring valid Google-signed app attestation before entering Ranked.
   - Keep **Option 6B** base-stat equality locked + daily Ranked match Elo cap / `pairCooldowns` throttling active.
   - Prohibitions until R3: **zero real-money prizes, physical rewards, irreversible account bans, or "verified esports" events** tied to R2 Ranked points.

---

## 4. Reconciled Backup and Rollback Scope (All Files Verified on Disk)

**Status:** **`PASS` (Audit & Mapping Complete)** / **`BLOCKED` (Backup Creation Requires Gate A Authorization)**

Every file path and byte size below was verified directly on the workspace filesystem (`2026-12-16`):

### 4.1 Category A — Mandatory Pre-R2 Backup Targets (`16` Existing Files -> `.build-outputs/backup_pre_r2/`)
Step 4 listed 15 paths (mislabeling them as "14") and omitted existing test `Phase3BR1SecurityAlignmentTest.kt`. Adding **#16** yields the exact complete **16-file mandatory backup set**:

| # | Exact Workspace Path (Verified on Disk) | Verified Size | Stage | Gate A Modification Reason | Backup Target (`.build-outputs/backup_pre_r2/...`) & Exact Rollback Procedure |
|---|---|---|---|---|---|---|
| **1** | `firebase.json` | `333 B` *(SHA `cc9407d7...`)* | Stage 1 | Add `"functions"` (`source: "functions-animal-battle"`, `codebase: "animal-battle"`) & `"functions"`/`"auth"` emulators. | Archive copy + `SHA256SUMS.txt` check; rollback via `cp` restore. |
| **2** | `firestore.rules` | `36,987 B` *(SHA `eb2bf555...`)* | Stage 2 | Enforce R2 write lockouts (`users`, `battles`, `leaderboard`, `invites`, `matches` server fields), `p*Epoch == cur.p*Epoch`, `p*Seq <= cur + 900`, `p*Hp <= cur.p*Hp && <= p*MaxHp`, default-deny private collections. | Archive copy; **Instant Cloud Rollback:** `firebase deploy --only firestore:rules` from R1 `eb2bf555...` backup or Console Rules History. |
| **3** | `firestore.indexes.json` | `266 B` *(SHA `a120261a...`)* | Stage 2 | Retain R1 `(status ASC, mode ASC)`; add `matches (status ASC, mode ASC, updatedAt DESC)`, `matches (memberUids CONTAINS, status ASC)`, and `matches (status ASC, nextDeadlineAt ASC)` for reaper sweep. | Archive copy; rollback via `cp` + index manifest redeploy. |
| **4** | `firestore.test.js` | `48,219 B` | Stage 2 | Migrate emulator suite (`databaseId`-aware) for R2 write lockouts, `p*Epoch` & `+900` seq checks, `p*MaxHp`/HP monotonic tests, and default-deny collections. | Archive copy; restore to re-verify R1 `9/9` baseline. |
| **5** | `gradle/libs.versions.toml` | `6,979 B` | Stage 3 | Preserve `firebaseBom = "35.1.0"`; add BoM-managed `firebase-functions` & `firebase-appcheck-playintegrity` aliases. | Archive copy; `cp` restore & Gradle sync. |
| **6** | `app/build.gradle.kts` | `5,673 B` | Stage 3 | Enable `firebase-functions`, `firebase-appcheck-playintegrity`, `debugImplementation(firebase-appcheck-debug)`. *(Keep `signingConfigs`, `applicationId`, SDK versions untouched.)* | Archive copy; `cp` restore. |
| **7** | `app/src/main/res/values/strings.xml` | `83 B` | Stage 3 | Add Account Deletion, re-auth, draw/dispute, Ranked beta/moderation notice strings. | Archive copy; `cp` restore. |
| **8** | `app/src/main/java/com/example/MainActivity.kt` | `23,551 B` | Stage 3 | Initialize `FirebaseAppCheck` (`PlayIntegrity` release / `Debug` debug, Robolectric-safe) & wire Account Deletion callback. | Archive copy; `cp` restore. |
| **9** | `app/src/main/java/com/example/data/AuthManager.kt` | `5,895 B` | Stage 3 | Add `reauthenticateGoogleForDeletion()` (`user.reauthenticate(...)` + `getIdToken(true)`). | Archive copy; `cp` restore. |
| **10** | `app/src/main/java/com/example/data/GameRepository.kt` | `43,512 B` | Stage 3 | Inject `FirebaseFunctions` (`<DB_REGION>`); migrate public matchmaking, rooms, invites, economy, progression, ready, `aboAcquireMatchSessionEpoch`, KO/timeout/disconnect/forfeit, & account deletion to `abo*` callables; strip locked fields from `pushCombatSlotSync`. | Archive copy; `cp` restore (R1 rules preserve canary rollbacks). |
| **11** | `app/src/main/java/com/example/model/GameModels.kt` | `17,475 B` | Stage 3 | Add nullable `@IgnoreExtraProperties` server fields to `OnlineMatch` (`schemaVersion`, `p1Epoch`, `p2Epoch`, `p1Upgrades`, `p2Upgrades`, `p1MaxHp`, `p2MaxHp`, `round2StartedAt`, `round3StartedAt`, `joinedAt`, `lastRoundOutcome`, `settledAt`, server payout deltas). | Archive copy; `cp` restore. |
| **12** | `app/src/main/java/com/example/battle/BattleEngine.kt` | `62,437 B` | Stage 3 | Add `createResumedOnlineBattle(...)` (preserving `matchSeq`) + handle `winnerSlot == 0` (`"MATCH DRAW!"` / `"MATCH DISPUTED"`) + `lastRoundOutcome` subtext. **Zero physics/hitbox/300s timer changes.** | Archive copy; `cp` restore. |
| **13** | `app/src/main/java/com/example/viewmodel/GameViewModel.kt` | `17,683 B` | Stage 3 | Reconnect check (`aboGetActiveMatch`), Option 6B local/server awareness, draw/disputed completion handling, account deletion & Ranked moderation banner state. | Archive copy; `cp` restore. |
| **14** | `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` | `33,806 B` | Stage 3 | Option 6B stat selection (0 upgrades in Ranked, server snapshot in Casual/Private), `3.05s` Round 2/3 sync, `(oppEpoch, oppSeq)` observer replay defense, `aboReportRoundKo`/`aboClaimTimeOver`/`aboClaimOpponentDisconnect`/`aboForfeitMatch`, `resumeOnlineBattle` via `aboAcquireMatchSessionEpoch`, `winnerSlot == 0` fix (`L444`). | Archive copy; `cp` restore. |
| **15** | `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` | `14,220 B` | Stage 3 | Add Play-compliant Account Deletion dialog on Profile tab + neutral amber/gray `"DRAW"` / `"DISPUTED"` badges in Battle History (`L259–278`). | Archive copy; `cp` restore. |
| **16** | `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt` | `7,584 B` | Stage 3 | **CRITICAL ADDITION:** `L67–79, 160–169` statically assert R1 `GameRepository.kt` (`whereEqualTo`, `db.batch()`) & R1 `firestore.rules` (`roundNumber == 1`), which intentionally break once R2 lands. Back up and update/re-scope to R2 security alignment cleanly. | Archive copy; `cp` restore returns test suite to R1 baseline. |

### 4.2 Category B — Optional Existing File (`firebase-blueprint.json`)
| File | Verified Size | Decision & Backup Rule |
|---|---|---|
| `firebase-blueprint.json` | `8,157 B` | **Optional #17:** Either (a) **keep untouched** if treated as historical R1 blueprint, OR (b) **include in `.build-outputs/backup_pre_r2/firebase-blueprint.json`** before updating it in Stage 2/3 to document `/privateRoomLookup`, `/rateLimits`, `/pairCooldowns`, `/anticheatFlags`, `/userRestrictions`, and Option 6B `/matches` fields. *(Zero edits permitted unless backed up first.)* |

### 4.3 Category C — New Files & Directories (Created in Stages 1–3; Rollback = Delete / Cloud Revision Revert)
| New Artifact Scope | Purpose | Local & Cloud Rollback Method |
|---|---|---|
| `functions-animal-battle/**` | Isolated Node.js 22 + TypeScript Cloud Functions 2nd Gen codebase (`package.json`, `tsconfig.json`, `eslint.config.mjs`, `src/index.ts`, `src/config/firebase.ts`, `catalog.ts`, `modules/profile.ts`, `economy.ts`, `matchmaking.ts`, `rooms.ts`, `matchLifecycle.ts`, `tasks.ts`, `settlement.ts`, `anticheat.ts`, `accountDeletion.ts`, `utils/*`, `test/unit/*`, `test/emulator/*`). | **Local:** Delete `functions-animal-battle/`.<br>**Cloud:** `gcloud run services update-traffic` / `firebase deploy --only functions:animal-battle` from prior revision. |
| New R2 Android Tests (`app/src/test/java/com/example/Phase3BR2*.kt`) | Unit + Robolectric tests for Option 6B Ranked base stats vs Casual/Private snapshots, `p*Epoch` hydration, `3.05s` Round 2/3 clocks, draw/dispute UI, App Check Robolectric guard, stripped slot sync. | Delete newly created R2 test file(s). |
| Step 7+ Implementation & Verification Reports (`.build-outputs/phase3b/...` + root `*_FULL.md`) | Audit trail per Documentation Auto-Save Standard. | Keep audit trail or archive under `.build-outputs/phase3b/`. |

### 4.4 Category D — Strictly Immutable "NEVER CHANGE" Files & Assets
The following files **MUST NEVER be modified, deleted, or overwritten** during any R2 stage:
- **Shared Project & DB Identity:** `app/google-services.json` (`3,106 B` — shared with `com.sogo.chatandmeet`), `app/src/main/res/values/firebase_applet_config.xml` (`214 B` — binds `DB_ID`).
- **Signing & Keystores:** `debug.keystore`, `debug.keystore.base64` (`3,536 B`), `signingConfigs` (`release` & `debugConfig`) and `buildTypes` signing assignments in `app/build.gradle.kts`.
- **App Identity & Build Tooling:** `applicationId = "com.aistudio.animalbattle.kxmpzq"`, `namespace = "com.example"`, `compileSdk`/`targetSdk`/`minSdk`, `build.gradle.kts` (`361 B`), `settings.gradle.kts` (`560 B`), `app/src/main/AndroidManifest.xml` (`1,262 B`), `metadata.json` (`296 B` — `MAJOR_CAPABILITY_SERVER_SIDE_GEMINI_API` preserved).
- **Existing Verified Code & Visual Assets:** `res/drawable-nodpi/**`, `res/font/**`, unrelated Compose screens, `BattleEngineTest.kt` (`43,298 B`), `ExampleRobolectricTest.kt` (`19,786 B`), `ExampleUnitTest.kt` (`325 B`), `Phase3ARobolectricValidationTest.kt` (`7,881 B`), `Phase3AValidationTest.kt` (`40,269 B`).
- **Historical Archives & Reports:** `.build-outputs/backup_pre_phase2/`, `.build-outputs/backup_pre_r1/`, `.build-outputs/backup_pre_r1_patch/`, and all existing `PHASE3*` reports (`.build-outputs/phase3b/*` and root `*_FULL.md`).

---

## 5. Final Gate A Implementation Readiness Checklist

Statuses strictly reflect **actual verified evidence as of `2026-12-16`**. No item may be marked `PASS` without on-disk evidence.

### 5.1 Tier 1 — Local Implementation Readiness (`Gate A`)

| Check Item | Current Status | Actual Evidence / Exact Missing Gate |
|---|---|---|
| **Architectural & Security Spec Complete (Options 6B, Cloud Tasks, Safe Legacy, Epochs, Fair Disputes, R2/R3 Split)** | **`PASS`** | Reconciled in `PHASE3B_R2_STEP7_FINAL_BLOCKER_RESOLUTION_PLAN_FULL.md` across Steps 1–6 and codebase. |
| **Current R1 Baseline Health (`9/9` Firestore Emulator + `46/46` Android Tests)** | **`PASS`** *(Pre-R2 Baseline)* | Verified in `.build-outputs/phase3b/PHASE3B_R1_FINAL_PATCH_VERIFICATION.md`; all tracked files intact on disk (`eb2bf555...`). |
| **16-File Pre-Change Backup Created & `SHA256SUMS.txt` Locked (`.build-outputs/backup_pre_r2/`)** | **`BLOCKED`** | Directory `.build-outputs/backup_pre_r2/` does not exist yet — awaiting explicit **Gate A** owner authorization. |
| **Isolated Cloud Functions Package (`functions-animal-battle/`, Node 22 + TS)** | **`BLOCKED`** | Not created; container verified Node `v22.24.0` + npm `10.9.9` + Firebase CLI `15.39.0` ready once Gate A approved. |
| **Target R2 `firestore.rules` & `firestore.indexes.json` Applied Locally** | **`BLOCKED`** | R1 `firestore.rules` (`eb2bf555...`) & `firestore.indexes.json` (`266 B`) untouched; awaiting Gate A. |
| **Android R2 Client Migration Scope (`GameRepository`, `BattleViewModel`, Option 6B, Epochs, Delete Account UI)** | **`BLOCKED`** | Awaiting Gate A; zero Kotlin/Gradle edits performed. |
| **Local Firestore + Functions + Auth Emulator Suite (`abo*` Callables & Adversarial Rules)** | **`BLOCKED`** | Depends on Stage 1–2 code. *(Note: Local Cloud Tasks delay emulation is `PARTIAL` — tests must invoke `aboResolveKoSyncTask` / `aboResolveKoDisputeTask` handlers directly + test `aboSweepOverdueDeadlines` fallback.)* |
| **Backend Unit Tests (`npm --prefix functions-animal-battle test` — 24 Scoring Transitions + Option 6B + Elo + Fairness)** | **`BLOCKED`** | Not yet written; awaiting Gate A Stage 1. |
| **Android Robolectric, Unit, & Security Regression Tests (`./gradlew :app:testDebugUnitTest` + `compile_applet`)** | **`BLOCKED`** | Existing `46` tests pass R1; updating `Phase3BR1SecurityAlignmentTest.kt` + adding R2 security tests awaits Gate A Stage 3. |
| **Rollback Verification Drill (Backup Restore + `sha256sum -c`)** | **`PARTIAL`** | Prior R1 backups verified `4/4` & `7/7 OK`; R2 rollback drill (`backup_pre_r2/`) blocked pending Gate A creation. |
| **Required Owner Approvals for Gate A (`Decision #6: Option 6B` + `16-File Backup & Local Stage 1–3 Go-Ahead`)** | **`PARTIAL`** | **Option 6B** is now confirmed by user prompt; **explicit `"Proceed with Gate A Local Implementation"` authorization** still required before creating `.build-outputs/backup_pre_r2/` or editing files. |

### 5.2 Tier 2 — External Firebase / GCP Deployment Readiness (`Gate B`)

| Check Item | Current Status | Actual Evidence / External Blocker |
|---|---|---|
| **Blaze Billing & GCP Budget Alerts (`Decision #1`)** | **`BLOCKED`** | Project `gen-lang-client-0431487205` (`492343241434`) billing plan cannot be inspected or upgraded locally; Blaze required for 2nd Gen Cloud Functions & Cloud Tasks. |
| **Shared Auth Account Deletion Scope (`Decision #2`)** | **`BLOCKED`** | `app/google-services.json` shares Auth with `com.sogo.chatandmeet`; owner must confirm `DB_ID`-only wipe vs. project-wide `admin.auth().deleteUser(uid)` before Stage 4 deploy. |
| **Exact Named DB GCP Region `<DB_REGION>` (`Decision #3`)** | **`BLOCKED`** | Named DB `ai-studio-android-animalba-...` region is not readable offline; owner must supply exact region before deploying Functions/Cloud Tasks queues. |
| **Deploy CLI Credentials, `gcloud`, & IAM Roles (`Decision #4`)** | **`BLOCKED`** | Container verified `gcloud` not found, `firebase login:list` shows `No authorized accounts`, and AI Studio `fax` RPC cannot deploy Functions, Indexes, Queues, or App Check. |
| **Cloud Tasks API (`cloudtasks.googleapis.com`), Queues, & Service Agent IAM** | **`BLOCKED`** | External GCP setup required to dispatch durable `1.2s`/`6.0s` `onTaskDispatched` callbacks + 5-min Cloud Scheduler sweeper. |
| **Play Integrity API Linkage & Signing SHA-256 Registration** | **`BLOCKED`** | Owner must link Play Console to GCP `492343241434` and register Play App Signing + Upload SHA-256s in Firebase App Check Console. |

### 5.3 Tier 3 — Production Release & Competitive Ranked Readiness (`Gate C` & R3)

| Check Item | Current Status | Actual Evidence / External Blocker |
|---|---|---|
| **Stage 4 Canary Telemetry (`enforceAppCheck: false`, `>= 98%` verified tokens over 48h) & `AC-3` Sign-Off (`Decision #5`)** | **`BLOCKED`** | Requires Gate B deployment & real APK traffic telemetry before enabling `enforceAppCheck: true` + R2 strict `firestore.rules`. |
| **Project-Wide Firestore App Check Sibling Audit (`com.sogo.chatandmeet`)** | **`BLOCKED`** | `AC-4` cannot enable Firestore API App Check enforcement without auditing sibling `com.sogo.chatandmeet` traffic. |
| **Full Competitive Ranked Anti-Cheat / Uncapped Ranked Launch (`R3`)** | **`FAIL` *(Deferred to R3)*** | **R2 is client-simulated combat.** Full HP/Super/hitbox integrity requires **R3 Cloud Run Authoritative 60Hz Server**; R2 Ranked stays bounded to **"Pre-Season (Beta)"** with strict Option 6B & disclaimer guardrails. |

---

## 6. Explicit Implementation & Deployment Authorization Boundaries

1. **Current Authorization State (Step 7):** **DOCUMENTATION-ONLY COMPLETE.** Zero source code, rules, indexes, Gradle files, tests, backups, APK builds, billing settings, or Firebase/GCP resources were touched.
2. **Next Authorized Milestone — Gate A (Local Only, Zero Cloud Cost/Changes):**
   - Triggered ONLY upon explicit owner prompt authorizing **Gate A Local Implementation (`Stages 1–3`)** (covering `.build-outputs/backup_pre_r2/` 16-file [+optional #17] archive, `functions-animal-battle/`, R2 `firestore.rules`/`indexes.json`/`firestore.test.js`, Android R2 code implementing Option 6B + session epochs + re-auth + Delete Account UI + `Phase3BR1SecurityAlignmentTest.kt` alignment, local Emulator tests, Robolectric tests, and `compile_applet`).
3. **Separate Later Milestone — Gate B / Gate C (External Cloud Execution):**
   - Triggered ONLY after Gate A local verification passes `100%` **AND** owner resolves External Decisions **#1–#5** (`Blaze`, shared Auth scope, `<DB_REGION>`, CLI/Cloud Tasks/Play Integrity setup, canary cutover).
4. **Strict `com.sogo.chatandmeet` Isolation Boundary:** At every stage, no tool or script may read, write, deploy to, trigger on, or enforce project-wide policies breaking `com.sogo.chatandmeet` or `(default)` Firestore.

---

## 7. Final Recommendation

1. **Approve Gate A Local Implementation (`Stages 1–3`) Next:** All 5 technical blockers (`durable Cloud Tasks KO/dispute deadlines`, `zero current-HP legacy inference`, `session epochs + bounded seq`, `evidence-based dispute fairness`, and `R2 vs R3 Ranked boundaries`) plus **Owner Decision Option 6B** and the **16-file (+1 optional) backup scope** are now completely specified with zero architectural contradictions.
2. **Keep R2 Cloud Deployment Explicitly Gated Behind Owner Decisions #1–#5 (Gate B):** Do not attempt partial cloud provisioning from the container; execute Stages 1–3 locally first, prove `100%` pass across backend unit tests, Firestore/Functions Emulator adversarial tests, and `./gradlew :app:testDebugUnitTest`, and hand off a clean, verified deploy bundle for Stage 4 Canary -> Stage 5 Cutover.
3. **Begin R3 Cloud Run Authoritative Server Design Immediately After R2 Cutover:** Treat R2 Ranked strictly as **Pre-Season (Beta)** with Option 6B equalized stats and zero cheat-proof combat claims until R3 replaces client-simulated 60Hz combat.

---

**PHASE 3B R2 STEP 7 FINAL BLOCKER RESOLUTION PLAN COMPLETE — STOPPING HERE. ZERO SOURCE, RULES, CONFIG, TEST, OR FIREBASE/GCP CHANGES MADE. AWAITING EXPLICIT OWNER AUTHORIZATION FOR GATE A LOCAL IMPLEMENTATION.**
