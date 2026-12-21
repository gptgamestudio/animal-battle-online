# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 6: INDEPENDENT REVIEW AND CORRECTIONS

**Report Date (UTC):** 2026-12-16T10:57:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY REVIEW & CORRECTION REPORT (NO CODE, RULES, INDEXES, GRADLE, CONFIG, BILLING, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Reviewed Baseline:** `PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md` (`SHA-256: d808b3c69f760dfdc6b3256a048dd1d8de2bec3177079d4e6ebfd7350fa32104`)  
**Prior Plans Cross-Checked:** `PHASE3B_R2_STEP4_REMEDIATION_PLAN_FULL.md`, `.build-outputs/phase3b/PHASE3B_R2_STEP2_IMPLEMENTATION_PLAN.md`, `.build-outputs/phase3b/PHASE3B_R2_STEP3_INDEPENDENT_PLAN_REVIEW.md`  
**Codebase Verified Read-Only:** `firebase.json`, `firestore.rules` (`eb2bf555...`), `firestore.indexes.json`, `firestore.test.js`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/res/values/strings.xml`, `MainActivity.kt`, `AuthManager.kt`, `GameRepository.kt`, `GameModels.kt`, `BattleEngine.kt`, `BattleModels.kt`, `GameViewModel.kt`, `BattleViewModel.kt`, `OnlineLobbyScreen.kt`, `LeaderboardAndProfileScreen.kt`, `Phase3BR1SecurityAlignmentTest.kt`, `Phase3AValidationTest.kt`, `Phase3ARobolectricValidationTest.kt`, `BattleEngineTest.kt`, `ExampleRobolectricTest.kt`

---

## Executive Summary & Scorecard

An independent, code-verified review of `PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md` across all **7 target review findings** confirms that while Step 5 substantially improved honesty around client-authoritative R2 limits and Gate A/B separation, **five findings fail or remain only partially resolved** due to concrete arithmetic errors, unhandled griefing/race vectors, schema conflation, an incomplete target-file inventory, and subtle Firestore runtime bugs.

| # | Review Finding | Verdict | Key Defect / Verification Outcome |
|---|---|---|---|
| **1** | **Scoring Test Count & 24-Row Checklist Alignment** | **FAIL** | Step 5 `§3.4` states Round 2 has `12` outcomes (`3 + 12 + 12 = 27`) while the `§3.2` table has `9` Round 2 rows (`3 + 9 + 12 = 24`). Corrected with an exact 1-to-1 `24`-case test checklist (`T01`–`T24`). |
| **2** | **`SELF_KO`, Mutual KO, Disputed KO, & 6s Reconciliation** | **FAIL** | Found 4 unresolved flaws: (a) immediate round finish on first `SELF_KO` breaks Double-KO detection; (b) Round 2/3 `4s` fight floor ignores `3.05s` banner lock; (c) stateless Cloud Functions lack a `6s` wake-up trigger + disconnect precedence; (d) toxic losers can grief Ranked winners into free `0`-Elo `'disputed'` draws. |
| **3** | **Separation of Round Outcome vs. Match `finishReason`** | **FAIL** | Step 5 `§3.2` conflates round outcomes (`double_ko`, `time_over_tie`, `p2_ko`) with match-level `finishReason`, notably at Round 3 ties with `(1,0)`/`(0,1)` leaders and Round 3 `(1,0)+P2 -> (1,1)` match draws. Resolved via explicit decoupled `lastRoundOutcome` + `finishReason` contract. |
| **4** | **Exact 15 Proposed Gate A Target Files & Backup Mapping** | **BLOCKED / PARTIAL** | All **15** paths from Step 4 `§6.1` exist on disk and are verified below with exact paths, sizes, purposes, and `.build-outputs/backup_pre_r2/` mapping. **However:** Step 5 failed to list them, Step 4 miscounted `15` as `14`, existing test `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt` (breaks under R2!) was omitted, and pre-R2 backup creation remains **BLOCKED** pending Gate A approval. |
| **5** | **`ONLINE_RANKED` `animalUpgrades` Trusted Snapshot & Fallbacks** | **PARTIAL** | Concept of server-computed immutable match snapshots (`p1Upgrades`/`p2Upgrades`/`p1MaxHp`/`p2MaxHp`) is sound, but Decision #6 remains unresolved and validation (`0..10` clamping), corrupted-doc recovery, legacy R1 Canary fallback, and zero-client-override guards were missing. |
| **6** | **Internal Consistency Across All 24 Transitions** | **FAIL** | Mathematical `(P1, P2)` transitions are sound (`(2,2)` unreachable), but battle history `"DRAW"`/`"DISPUTED"` vs. R1 `firestore.rules:104`, missing perspective-relative `roundsScore`, `LeaderboardAndProfileScreen.kt` missing `"DRAW"`/`"DISPUTED"` styling, `BattleEngine.applyAuthoritativeMatchFinish` missing `"disputed"` state, and `<12s`/anti-collusion overrides needed reconciliation. |
| **7** | **Matchmaking Transactions, Indexes, Seq, & Disconnect Timestamps** | **FAIL** | Found 2 critical runtime bugs: (a) joining a `waiting` match fails to refresh `p1LastSeenAt` / `joinedAt`, enabling instant `0.5s` fake disconnect claims after long queue waits; (b) `createResumedOnlineBattle` resetting `matchSeq` or `>= 10s` lag hitting `cur.p*Seq + 600` triggers `PERMISSION_DENIED`. Also corrected TX retry placement and `arrayConfig: "CONTAINS"` index syntax. |

---

## 1. Finding 1 — Scoring Test Count & 24-Row Checklist Alignment

**Verdict: `FAIL` (in Step 5 `§3.4` — Arithmetic Defect; Corrected Below)**

### 1.1 Exact Defect in Step 5
In `PHASE3B_R2_STEP5_FINAL_TECHNICAL_CORRECTIONS_FULL.md` (`§3.4`, lines 104–107):
- Line 104 promises: `"All 24 transitions in the §3.2 table"`.
- Line 105 states: `1. All 3 outcomes from Round 1 (0,0)` (**3** cases).
- Line 106 states: `2. All 12 outcomes from Round 2 ((1,0), (0,1), (0,0))` — **ERROR (`3 states × 3 outcomes = 9`, NOT `12`)**, yielding `3 + 12 + 12 = 27` instead of `24`.
- Line 107 states: `3. All 12 outcomes from Round 3 ((1,1), (1,0), (0,1), (0,0))` (**12** cases), and only explicitly calls out `(1,1)` and `(0,0)` draw paths, omitting the two Round 3 score-equalizing draw paths `(1,0) + P2 Wins -> (1,1)` and `(0,1) + P1 Wins -> (1,1)`.

### 1.2 Corrected Canonical Test Distribution & Exhaustive 24-Case Checklist
Total deterministic round-transition test cases = **`3` (Round 1) + `9` (Round 2) + `12` (Round 3) = `24` transitions**, matching the `24` data rows in Step 5 `§3.2` (`lines 72–95`) 1-to-1:

| Test ID | Round | Entering `(P1, P2)` | Round Outcome | Expected Next `(P1, P2)` | Expected Match State | `winnerUid` | Expected Match `finishReason` / `lastRoundOutcome` |
|---|---|---|---|---|---|---|---|
| **T01** | Round 1 | `(0, 0)` | P1 Wins | `(1, 0)` | `active`, `roundNumber = 2`, `round2StartedAt` stamped | `null` | `null` / `'p1_ko'` or `'p1_time_over'` |
| **T02** | Round 1 | `(0, 0)` | P2 Wins | `(0, 1)` | `active`, `roundNumber = 2`, `round2StartedAt` stamped | `null` | `null` / `'p2_ko'` or `'p2_time_over'` |
| **T03** | Round 1 | `(0, 0)` | Tied | `(0, 0)` | `active`, `roundNumber = 2`, `round2StartedAt` stamped | `null` | `null` / `'double_ko'` or `'time_over_tie'` |
| **T04** | Round 2 | `(1, 0)` | P1 Wins | `(2, 0)` | `finished` (**Early Match Win**) | `p1Uid` | `'ko'` or `'time_over'` / `'p1_ko'` or `'p1_time_over'` |
| **T05** | Round 2 | `(1, 0)` | P2 Wins | `(1, 1)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'p2_ko'` or `'p2_time_over'` |
| **T06** | Round 2 | `(1, 0)` | Tied | `(1, 0)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'double_ko'` or `'time_over_tie'` |
| **T07** | Round 2 | `(0, 1)` | P1 Wins | `(1, 1)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'p1_ko'` or `'p1_time_over'` |
| **T08** | Round 2 | `(0, 1)` | P2 Wins | `(0, 2)` | `finished` (**Early Match Win**) | `p2Uid` | `'ko'` or `'time_over'` / `'p2_ko'` or `'p2_time_over'` |
| **T09** | Round 2 | `(0, 1)` | Tied | `(0, 1)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'double_ko'` or `'time_over_tie'` |
| **T10** | Round 2 | `(0, 0)` | P1 Wins | `(1, 0)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'p1_ko'` or `'p1_time_over'` |
| **T11** | Round 2 | `(0, 0)` | P2 Wins | `(0, 1)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'p2_ko'` or `'p2_time_over'` |
| **T12** | Round 2 | `(0, 0)` | Tied | `(0, 0)` | `active`, `roundNumber = 3`, `round3StartedAt` stamped | `null` | `null` / `'double_ko'` or `'time_over_tie'` |
| **T13** | Round 3 | `(1, 1)` | P1 Wins | `(2, 1)` | `finished` (Match Win) | `p1Uid` | `'ko'` or `'time_over'` / `'p1_ko'` or `'p1_time_over'` |
| **T14** | Round 3 | `(1, 1)` | P2 Wins | `(1, 2)` | `finished` (Match Win) | `p2Uid` | `'ko'` or `'time_over'` / `'p2_ko'` or `'p2_time_over'` |
| **T15** | Round 3 | `(1, 1)` | Tied | `(1, 1)` | `finished` (**DRAW**) | `null` | `'draw'` / `'double_ko'` or `'time_over_tie'` |
| **T16** | Round 3 | `(1, 0)` | P1 Wins | `(2, 0)` | `finished` (Match Win) | `p1Uid` | `'ko'` or `'time_over'` / `'p1_ko'` or `'p1_time_over'` |
| **T17** | Round 3 | `(1, 0)` | P2 Wins | `(1, 1)` | `finished` (**DRAW**) | `null` | `'draw'` / `'p2_ko'` or `'p2_time_over'` |
| **T18** | Round 3 | `(1, 0)` | Tied | `(1, 0)` | `finished` (**P1 Wins on Prior Lead `1 > 0`**) | `p1Uid` | `'ko'` or `'time_over'` / `'double_ko'` or `'time_over_tie'` |
| **T19** | Round 3 | `(0, 1)` | P1 Wins | `(1, 1)` | `finished` (**DRAW**) | `null` | `'draw'` / `'p1_ko'` or `'p1_time_over'` |
| **T20** | Round 3 | `(0, 1)` | P2 Wins | `(0, 2)` | `finished` (Match Win) | `p2Uid` | `'ko'` or `'time_over'` / `'p2_ko'` or `'p2_time_over'` |
| **T21** | Round 3 | `(0, 1)` | Tied | `(0, 1)` | `finished` (**P2 Wins on Prior Lead `1 > 0`**) | `p2Uid` | `'ko'` or `'time_over'` / `'double_ko'` or `'time_over_tie'` |
| **T22** | Round 3 | `(0, 0)` | P1 Wins | `(1, 0)` | `finished` (Sudden Decision `1 > 0`) | `p1Uid` | `'ko'` or `'time_over'` / `'p1_ko'` or `'p1_time_over'` |
| **T23** | Round 3 | `(0, 0)` | P2 Wins | `(0, 1)` | `finished` (Sudden Decision `1 > 0`) | `p2Uid` | `'ko'` or `'time_over'` / `'p2_ko'` or `'p2_time_over'` |
| **T24** | Round 3 | `(0, 0)` | Tied | `(0, 0)` | `finished` (**DRAW**) | `null` | `'draw'` / `'double_ko'` or `'time_over_tie'` |

Plus mandatory non-transition edge tests in the same suite:
- **T25:** Exact rational HP% tie cross-multiplication (`525 * 1360 === 680 * 1050`) vs. 1-HP lead (`526 * 1360 > 680 * 1050`).
- **T26:** Disputed KO (`OPPONENT_KO_CLAIMED` uncorroborated `>= 6s` with active opponent) -> `finishReason = 'disputed'`, `winnerUid = null`, `0` coins/XP/Elo.

---

## 2. Finding 2 — `SELF_KO`, Mutual KO Agreement, Disputed KO, & 6-Second Reconciliation

**Verdict: `FAIL` (in Step 5 `§2.2(1)` & `§3.1` — Race Bug, Floor Offset Bug, & Unmitigated Griefing Vector; Corrected Below)**

### 2.1 Concrete Flaws Identified in Step 5
1. **BUG #1 — Immediate Settlement on First `SELF_KO` Breaks Double-KO Detection:**
   - Step 5 `§2.2(1)` (`line 47`) settles a round immediately when `"either the defeated player sends SELF_KO or both clients agree on the round loser"`.
   - If a genuine **Double KO** occurs in `BattleEngine.stepFighting` (`L493–497`), both clients submit `SELF_KO` within `~50–300ms` of each other. Whichever client's HTTP callable hits Firestore **first** immediately triggers `transitionRoundOrSettleTx` as a **single-player loss** (incrementing `opponentRoundWins` and either advancing `roundNumber` or ending the match!). The second player's `SELF_KO` then arrives against a bumped `roundNumber` or `finished` match and is silently dropped as stale — **turning a Double KO into an arbitrary random loss!**
2. **BUG #2 — Wrong Minimum Fight-Start Floor (`4_000ms`) in Rounds 1–3:**
   - Step 5 checks `elapsedRoundMs >= 4_000ms` without anchoring to effective combat start!
   - `BattleEngine` (`L119`, `L256`, `L530`) keeps controls locked during `COUNTDOWN` (**`5_000ms`** in Round 1) and `ROUND_KO + ROUND_INTRO` (**`1_900ms + 1_150ms = 3_050ms`** in Rounds 2 & 3).
   - Measuring `4_000ms` from `countdownStartedAt` rejects legitimate attacks only if `<0s` (or allows `SELF_KO` *before* `COUNTDOWN` ends at `4.0s < 5.0s`!), and in Round 2/3 allows `SELF_KO` just `0.95s` after `FIGHT!` begins (`3.05s + 0.95s = 4.0s`)!
3. **BUG #3 — Stateless 6-Second Reconciliation Mechanism Undefined:**
   - Step 5 says `"after a 6s reconciliation hold the server ends the match with finishReason = 'disputed'"`, without specifying what Cloud Function runs at `t + 6s` (Cloud Functions 2nd Gen do not wake up on a Firestore timestamp without a caller, Cloud Task, or trigger) or how a `6s` dispute interacts with the `12.5s` disconnect window if the victim actually crashed/disconnected right as they died!
4. **RISK #4 — Unmitigated Ranked Griefing (Denial-of-Victory Exploit):**
   - A Ranked loser who is knocked out (`p2Hp == 0` locally on P1) can intentionally **refuse `SELF_KO`**, hold their client's `p2Hp > 0` (or keep `aboHeartbeat` alive for 6 seconds while claiming `ALIVE`), and force **`finishReason = 'disputed'`, `rankDelta = 0`**. Under Step 5, `'disputed'` gives the griefing loser `0` Elo loss instead of `-18..-45` Elo, creating a perverse incentive to force `'disputed'` on every losing Ranked match!

### 2.2 Required R2 Reconciliation Design & Safeguards
1. **Exact Effective Fight-Start Floor (`>= 4_000ms` Real Combat):**
   - **Round 1:** `serverNowMs - countdownStartedAtMs >= 9_000L` (`5_000ms` countdown + `4_000ms` fighting).
   - **Round 2:** `serverNowMs - round2StartedAtMs >= 7_050L` (`3_050ms` banners + `4_000ms` fighting).
   - **Round 3:** `serverNowMs - round3StartedAtMs >= 7_050L` (`3_050ms` banners + `4_000ms` fighting).
   *(Also verify inside `tx` that `roundStartedAt != null`, preventing KO submission before both players became ready.)*
2. **Double-KO Capture Window Before Settling Single `SELF_KO`:**
   - Because `BattleEngine` (`L137`, `L227`) always pauses `1.9s` (`ROUND_KO`) before next-round banners, and both clients submit KO claims near-simultaneously:
   - Store structured map `koClaims` on `matches/{matchId}` keyed by `roundNumber`:
     `{ round: N, p1Claim?: 'SELF_KO' | 'OPPONENT_KO_CLAIMED' | 'ALIVE', p1At?: Timestamp, p2Claim?: ..., p2At?: Timestamp, disputeStartedAt?: Timestamp }`.
   - **Resolution Rules inside `aboReportRoundKo` (transactional):**
     1. **Immediate Mutual Agreement (Zero Delay):**
        - `p1Claim == 'SELF_KO'` AND `p2Claim == 'SELF_KO'` -> **Double KO (`Tied Round`)** immediately!
        - `p1Claim == 'SELF_KO'` AND `p2Claim == 'OPPONENT_KO_CLAIMED'` -> **P2 Wins Round** immediately!
        - `p2Claim == 'SELF_KO'` AND `p1Claim == 'OPPONENT_KO_CLAIMED'` -> **P1 Wins Round** immediately!
     2. **Double Victory Claim Conflict:**
        - `p1Claim == 'OPPONENT_KO_CLAIMED'` AND `p2Claim == 'OPPONENT_KO_CLAIMED'` -> Immediate **`finishReason = 'disputed'`** (`winnerUid = null, coins = 0, xp = 0, rankDelta = 0`) + log both UIDs in `/anticheatFlags/{matchId}` (`reason: 'MUTUAL_VICTORY_CLAIM'`).
     3. **Single `SELF_KO` Without Opponent Claim Yet (Prevents Double-KO Truncation!):**
        - Record `koClaims[slot] = 'SELF_KO'` + `koClaims.firstClaimAt = serverTimestamp()`, return `{ status: 'ko_pending_sync', waitMs: 1200 }`.
        - If opponent submits `OPPONENT_KO_CLAIMED` or `SELF_KO` within `1.2s`, rule (1) resolves immediately!
        - If opponent's match doc ALREADY shows `round` winner unambiguous after `>= 1.2s` when the claimant calls `aboReportRoundKo(..., 'RESOLVE_KO_PENDING')` (matching the natural `1.9s ROUND_KO` animation window!), settle in favor of the opponent cleanly (no UX delay since client is in `ROUND_KO` for `1.9s` anyway!).
     4. **Single `OPPONENT_KO_CLAIMED` While Opponent Disagrees / Stalls (`6s` Hold):**
        - Store `koClaims.disputeStartedAt = serverTimestamp()` (only if null) and return `{ status: 'dispute_pending', retryAfterMs: 6000 }`.
        - Opponent's observer sees `koClaims` has `OPPONENT_KO_CLAIMED` against them: honest Android client checks local fighter HP (`hp <= 0` -> auto-emits `SELF_KO`; `hp > 0` -> emits `ALIVE`).
        - **Stateless Trigger for 6s Resolution:** Claiming client re-invokes `aboReportRoundKo(matchId, roundNumber, 'RESOLVE_DISPUTE')` once `>= 6_000ms` has elapsed since `disputeStartedAt`. Server verifies `Timestamp.now() - disputeStartedAt >= 6_000ms` AND checks whether opponent disconnected:
          - If `Timestamp.now() - oppLastSeenAt >= 12_500ms` (`oppLastSeenAt` stale -> victim crashed/disconnected!), **disconnect settlement wins over dispute** (`finishReason = 'disconnect'`, active caller wins).
          - Otherwise (opponent stayed connected / sent `ALIVE`), settle **`finishReason = 'disputed'`**, `winnerUid = null`, `coins = 0`, `xp = 0`, `rankDelta = 0`, and write `/anticheatFlags/{matchId}` (`reason: 'UNCORROBORATED_KO'`).
3. **Abuse & Griefing Risk Matrix + R2 Mitigations:**

| Risk | Vector | R2 Mitigation | Residual R2 Limit (Needs R3) |
|---|---|---|---|
| **Ranked Rage-Quit Griefing** | Losing player refuses `SELF_KO` / spoofs `p*Hp > 0` while heartbeating `>= 6s` to turn a loss into `0`-Elo `'disputed'`. | Increment server-only `users/{uid}.disputeStats` (`disputes7d`, `lastDisputeAt`) for **both** (or track disputed rate per UID across matches). Accounts appearing in **`>= 3` `disputed` Ranked matches in 24h** (without matching clean opponents) receive a **24h Ranked queue lockout (`RESOURCE_EXHAUSTED`)** + zero Ranked rewards across subsequent disputes, deterring repeat griefers. | In an isolated single match, R2 **cannot** prove which of two active heartbeating clients lied about HP; therefore first-offense `'disputed'` MUST award `0` Elo rather than guessing a winner. |
| **Colluding `SELF_KO` Win-Trade** | Two colluding UIDs wait `9s` (R1) + `7.05s` (R2) -> send `SELF_KO` x 2 (`~16s > 12s`) to farm Elo/coins. | Pairwise `/pairCooldowns/{min_max}` halves Match #3 in 60m and zeroes Matches `#4+` (`60m`) / `#6+` (`24h`), + `< 12s` total match duration guard. | Two distinct collusion partners trading `1–2` fake `SELF_KO` games below `pairCooldowns` cannot be stopped without **R3** server combat simulation. |
| **Fake Early KO Flood** | Modified client calls `aboReportRoundKo` at `t = 0.2s`. | Strict server fight-start floor (`9_000ms` R1, `7_050ms` R2/R3) + `/rateLimits/{uid}`. | Cannot verify actual hitbox geometry inside those `4s`. |

---

## 3. Finding 3 — Separation of Round Outcome from Match-Level `finishReason`

**Verdict: `FAIL` (in Step 5 `§3.2` — Schema & UI Conflation; Corrected Below)**

### 3.1 Root Defect in Step 5
In Step 5 `§3.2` (`lines 88–95`):
- **Case A (Rows `T18`, `T21` — Round 3 Tied, Prior Lead `1-0` or `0-1`):**
  Entering `(1, 0)` in Round 3, P1 & P2 Double-KO (or exact Time-Over tie). Final score is `(1, 0)` and **P1 wins the match (`winnerUid = p1Uid`)**. Step 5 sets `finishReason = 'ko' / 'time_over'`, conflating *how Round 3 terminated* (a Round 3 Double-KO / Time-Over tie) with *how the match concluded* (`P1 won 1-0 on round points after Round 3 ended in a tie`).
- **Case B (Rows `T17`, `T19` — Round 3 Decisive, Match Score Tied `1-1`):**
  Entering `(1, 0)` in Round 3, P2 **wins Round 3** by KO (`lastRoundOutcome = 'p2_ko'`). The score becomes `(1, 1)`, so the match ends in a **Draw** (`winnerUid = null`, `finishReason = 'draw'`). Calling the round outcome `"draw"` would be factually wrong (P2 *won* Round 3!), while calling the match outcome `"ko"` would be factually wrong (the *match* is a Draw!).

### 3.2 Mandatory Decoupled Contract (`lastRoundOutcome` vs. `finishReason`)
Keep existing match-level enum compatibility while adding an explicit server-owned round-result field on `matches/{matchId}`:
1. **`lastRoundOutcome` (Round-Level Enum — Server Only):**
   - `'p1_ko'` | `'p2_ko'` | `'double_ko'` | `'p1_time_over'` | `'p2_time_over'` | `'time_over_tie'` | `null` *(null for mid-round `'forfeit'` / `'disconnect'` / `'disputed'`)*
   - Optional audit trail array on `matches/{matchId}`: `roundHistory: [{ round: 1, outcome: 'p1_ko', p1Score: 1, p2Score: 0 }, ...]`
2. **`finishReason` (Match-Level Enum — Server Only):**
   - `'ko'` | `'time_over'` | `'draw'` | `'forfeit'` | `'disconnect'` | `'disputed'`
3. **Exact Deterministic Mapping Rules:**
   - **Rule A (Match Winner Exists by KO / Time-Over, Including `T18` / `T21` Round-3 Tie With Prior `1-0` Lead):**
     - `winnerUid = p1RoundWins > p2RoundWins ? p1Uid : p2Uid`
     - `finishReason`: `'time_over'` if final round ended via `aboClaimTimeOver`, `'ko'` if final round ended via `aboReportRoundKo` (preserving all existing Android `BattleEngine` / test `finishReason` assertions for KO vs. timeout!).
     - `lastRoundOutcome`: `'double_ko'` or `'time_over_tie'` for `T18`/`T21`; `'p1_ko'`/`'p2_ko'`/`'p1_time_over'`/`'p2_time_over'` for decisive final rounds (`T04`, `T08`, `T13`, `T14`, `T16`, `T20`, `T22`, `T23`).
   - **Rule B (Equal Final Round Score After Round 3 — `T15`, `T17`, `T19`, `T24`):**
     - `winnerUid = null`
     - `finishReason = 'draw'`
     - `lastRoundOutcome` preserves the true Round 3 outcome (`'double_ko'`, `'time_over_tie'`, `'p2_ko'`, `'p1_ko'`, etc.).
   - **Rule C (Early Match Termination — `forfeit`, `disconnect`, `disputed`):**
     - `finishReason` = `'forfeit'` | `'disconnect'` | `'disputed'`, `lastRoundOutcome = null`.
4. **Client UI Mapping (`BattleEngine.applyAuthoritativeMatchFinish`):**
   - Reads **both** `finishReason` and `lastRoundOutcome` (added as nullable field on `OnlineMatch`):
     - When `finishReason == "draw"`: `winnerSlot = 0`, Banner `"MATCH DRAW!"`, Subtext `"FINAL ROUND TIE • $p1RoundWins - $p2RoundWins"` (or `"ROUND 3 DECIDED — TIED $p1RoundWins - $p2RoundWins"`), both fighters neutral `IDLE`.
     - When `finishReason == "disputed"`: `winnerSlot = 0`, Banner `"MATCH DISPUTED"`, Subtext `"UNVERIFIED RESULT • 0 REWARDS"`, both fighters `IDLE`.
     - When `winnerUid != null` AND `lastRoundOutcome in ["double_ko", "time_over_tie"]` (`T18`/`T21`): Banner `"$winName WINS!"`, Subtext `"ROUND 3 TIE — DECIDED ON LEAD $p1RoundWins - $p2RoundWins"`.

---

## 4. Finding 4 — Exact Gate A Target Files, Paths, Purpose, & Backup/Rollback Mapping

**Verdict: `BLOCKED` / `PARTIAL`**
- **Path Existence Verification (`15` Step 4 targets):** **PASS** (all 15 existing files enumerated in Step 4 `§6.1` are verified present on disk with exact sizes below; **zero filenames invented**).
- **Step 5 Completeness & Backup Gate:** **BLOCKED** — Step 5 (`§8.1:191`) referenced `"all 15 target files"` without listing them; Step 4 (`§6.1:184`) miscounted those 15 files as `"14"`; an existing R1 test file (**#16: `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt`**, verified `7,584` bytes on disk) **was omitted** even though its assertions directly break once R2 migrates `GameRepository.kt` and `firestore.rules`; and `.build-outputs/backup_pre_r2/` does not yet exist pending Gate A approval.

### 4.1 Verified Existing Backup & Modification Inventory (Exact Workspace Paths)

| # | Exact Workspace Path (Verified on Disk) | Verified Size | Stage | Gate A Purpose | Backup Target (`.build-outputs/backup_pre_r2/...`) & Rollback Method |
|---|---|---|---|---|---|
| **1** | `firebase.json` | `333 B` | Stage 1 | Register `"functions": [{ "source": "functions-animal-battle", "codebase": "animal-battle", "ignore": [...] }]` + `"functions"`/`"auth"` emulators alongside `"firestore"` (`8085`). | `backup_pre_r2/firebase.json` — `cp` restore & re-validate emulator/CLI config. |
| **2** | `firestore.rules` | `36,987 B` *(SHA-256 `eb2bf555...`)* | Stage 2 | Lock client writes (`users`, `battles`, `leaderboard`, `invites create/update`, `matches create/delete/server fields`, private room `get()`); enforce `p*Hp <= cur.p*Hp && <= p*MaxHp`, `p*Seq` monotonic, default-deny server collections. | `backup_pre_r2/firestore.rules` — **Instant Rollback:** `firebase deploy --only firestore:rules` from R1 `eb2bf555...` snapshot or Console Rules History. |
| **3** | `firestore.indexes.json` | `266 B` | Stage 2 | Retain R1 `(status ASC, mode ASC)` during canary; add `matches (status ASC, mode ASC, updatedAt DESC)` and `matches (memberUids CONTAINS, status ASC)`. | `backup_pre_r2/firestore.indexes.json` — Restore & deploy prior index manifest. |
| **4** | `firestore.test.js` | `48,219 B` | Stage 2 | Update rules emulator suite (`databaseId`-aware) for R2 client write denials, HP/Seq/MaxHp adversarial tests, and default-deny private collections. | `backup_pre_r2/firestore.test.js` — `cp` restore to re-verify R1 `9/9` rules baseline. |
| **5** | `gradle/libs.versions.toml` | `6,979 B` | Stage 3 | Preserve `firebaseBom = "35.1.0"`; add BoM-managed `firebase-functions` & `firebase-appcheck-playintegrity` aliases. | `backup_pre_r2/gradle/libs.versions.toml` — `cp` restore & Gradle re-sync. |
| **6** | `app/build.gradle.kts` | `5,673 B` | Stage 3 | Add `implementation(libs.firebase.functions)`, `implementation(libs.firebase.appcheck.playintegrity)`, `debugImplementation(libs.firebase.appcheck.debug)`. *(Preserve `signingConfigs` & `compileSdk`/`minSdk`.)* | `backup_pre_r2/app/build.gradle.kts` — `cp` restore. |
| **7** | `app/src/main/res/values/strings.xml` | `83 B` | Stage 3 | Add localized UI strings for account deletion confirmation, re-auth prompts, draw/dispute labels, and callable error banners. | `backup_pre_r2/app/src/main/res/values/strings.xml` — `cp` restore. |
| **8** | `app/src/main/java/com/example/MainActivity.kt` | `23,551 B` | Stage 3 | Initialize `FirebaseAppCheck` (`PlayIntegrity` release / `Debug` debug) safely before ViewModels (Robolectric-guarded) and wire Delete Account callback. | `backup_pre_r2/app/src/main/java/com/example/MainActivity.kt` — `cp` restore. |
| **9** | `app/src/main/java/com/example/data/AuthManager.kt` | `5,895 B` | Stage 3 | Add `reauthenticateGoogleForDeletion()` calling `user.reauthenticate(...)` + `user.getIdToken(true)` to refresh `auth_time` before `aboDeleteUserAccount`. | `backup_pre_r2/app/src/main/java/com/example/data/AuthManager.kt` — `cp` restore. |
| **10** | `app/src/main/java/com/example/data/GameRepository.kt` | `43,512 B` | Stage 3 | Inject `FirebaseFunctions` (`<DB_REGION>`); migrate matchmaking, cancel, private rooms, invites, economy, progression, ready, KO/timeout/disconnect/forfeit, reconnect, & account deletion to `abo*` callables; strip locked fields from `pushCombatSlotSync`. | `backup_pre_r2/app/src/main/java/com/example/data/GameRepository.kt` — `cp` restore (R1 rules allow rolling rollback). |
| **11** | `app/src/main/java/com/example/model/GameModels.kt` | `17,475 B` | Stage 3 | Add `@IgnoreExtraProperties` nullable snapshot/server fields to `OnlineMatch` (`p1Upgrades`, `p2Upgrades`, `p1MaxHp`, `p2MaxHp`, `round2StartedAt`, `round3StartedAt`, `joinedAt`, `lastRoundOutcome`, `settledAt`, server payout/delta audit fields). | `backup_pre_r2/app/src/main/java/com/example/model/GameModels.kt` — `cp` restore. |
| **12** | `app/src/main/java/com/example/battle/BattleEngine.kt` | `62,437 B` | Stage 3 | Add `createResumedOnlineBattle(...)` (preserving `matchSeq`), handle `winnerSlot == 0` (`"MATCH DRAW!"` / `"MATCH DISPUTED"`) & `lastRoundOutcome` subtext in `applyAuthoritativeMatchFinish`. **Zero gameplay/physics changes.** | `backup_pre_r2/app/src/main/java/com/example/battle/BattleEngine.kt` — `cp` restore. |
| **13** | `app/src/main/java/com/example/viewmodel/GameViewModel.kt` | `17,683 B` | Stage 3 | Reconnect check via `aboGetActiveMatch`, skip double client settlement in online modes, handle `"draw"`/`"disputed"` without triggering WinnerQueue, add account deletion state/trigger. | `backup_pre_r2/app/src/main/java/com/example/viewmodel/GameViewModel.kt` — `cp` restore. |
| **14** | `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` | `33,806 B` | Stage 3 | Hydrate `p*Upgrades`/`p*MaxHp` (with R1 fallback), `3.05s` Round 2/3 timer sync, replay-safe `lastAppliedOppSeq`, `aboReportRoundKo`/`aboClaimTimeOver`/`aboClaimOpponentDisconnect`/`aboForfeitMatch`, `resumeOnlineBattle`, `winnerSlot == 0` draw/disputed fix (`L444`). | `backup_pre_r2/app/src/main/java/com/example/viewmodel/BattleViewModel.kt` — `cp` restore. |
| **15** | `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` | `14,220 B` | Stage 3 | Add Account Deletion confirmation modal on Profile tab + support neutral amber `"DRAW"` & `"DISPUTED"` badges in battle history list (`L258–294`). | `backup_pre_r2/app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` — `cp` restore. |

### 4.2 Omitted Existing Targets & New Stage 1–3 Creations (Reconciliation Required Before Gate A)
- **MISSING Existing Target #16 (Must Be Added to `backup_pre_r2/` & Gate A Scope):**
  `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt` (`7,584 B`, verified on disk) — Lines `67–79` and `160–169` statically scan `GameRepository.kt` for `.whereEqualTo("status", "waiting")` / `db.batch()` and `firestore.rules` for `incoming().roundNumber == 1`. **These tests WILL FAIL `./gradlew :app:testDebugUnitTest` at Stage 3** unless `Phase3BR1SecurityAlignmentTest.kt` is backed up and updated (or superseded) alongside an R2 test suite!
- **Verified Optional Existing File (Check If Schema Docs Stay Synced):**
  `firebase-blueprint.json` (`8,157 B`, verified on disk) — Was backed up in `backup_pre_r1/`; remains R1 schema documentation unless updated in Stage 2/3. *(Keep unmodified or add as #17 if updating schema documentation.)*
- **Newly Created Artifacts (Not in Pre-R2 Backup; Rollback = Delete Directory/Files):**
  - `functions-animal-battle/**` (Stage 1 new isolated Node 22 + TypeScript Cloud Functions package, unit tests, and emulator integration tests; rolled back locally via directory removal or in Cloud via `gcloud run services update-traffic` / redeploy prior commit).
  - New R2 JVM/Robolectric unit tests under `app/src/test/java/com/example/` (created at Stage 3; rolled back by removing newly added test files).

---

## 5. Finding 5 — `ONLINE_RANKED` `animalUpgrades`: Trusted Server Computation, Validation, & Fallbacks

**Verdict: `PARTIAL` (in Step 5 `§5.2` & `§7` — Concept Correct, Validation & Fallbacks Missing; Corrected Below)**

### 5.1 Decision #6 Policy vs. Universal Server Authority
Regardless of whether Gate A Owner Decision #6 selects **Policy A (Recommended: Apply verified `users/{uid}.animalUpgrades` in all modes)** or **Policy B (0-upgrade normalization specifically in `ONLINE_RANKED` while keeping verified upgrades in `ONLINE_CASUAL` & `PRIVATE_ROOM`)**:
1. **Zero Client Input:** Callable requests (`aboFindOrCreatePublicMatch`, `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboSendChallengeInvite`, `aboRespondToChallengeInvite`) **NEVER accept `upgrades`, `stats`, or `maxHp` from the client**. Server reads `users/{uid}` in `DB_ID` exclusively inside Admin SDK transactions.
2. **Immutable Match Snapshot:** At match creation (for P1) and join (for P2), server writes `p1Upgrades`, `p1MaxHp` (P1) and `p2Upgrades`, `p2MaxHp` (P2) onto `/matches/{matchId}`. Subsequent `aboUpgradeAnimalStat` purchases mid-match **do not** mutate the in-progress match doc, guaranteeing both clients and `aboClaimTimeOver` share an immutable `maxHp` denominator for the entire Best-of-3 match.
3. **`firestore.rules` Lockout:** `p1Upgrades`, `p2Upgrades`, `p1MaxHp`, and `p2MaxHp` are strictly forbidden in client `affectedKeys()`.

### 5.2 Exact Server Validation, Normalization, & Fallback Rules
When `resolveServerFighterSnapshot(userData, wireMode, rosterCatalog)` builds `{ animalId, level, upgrades, maxHp }`:
1. **Animal Selection Validation:**
   - Verify `unlocked = Array.isArray(userData.unlockedAnimals) ? userData.unlockedAnimals.filter(isValidAnimal) : ['LION', 'TIGER', 'WOLF']`.
   - `animalId = isValidAnimal(userData.selectedAnimal) && unlocked.includes(userData.selectedAnimal) ? userData.selectedAnimal : (unlocked[0] || 'LION')`.
   - If fallback triggers (corrupted profile doc), log warning to `/anticheatFlags/profile_${uid}_${matchId}`.
2. **Stat Upgrade Clamping & Sanitization (`hp`, `atk`, `def`, `spd`):**
   - If `wireMode === 'ranked'` AND Decision #6 selects **Normalized 0-Upgrades**:
     force `upgrades = { hp: 0, atk: 0, def: 0, spd: 0 }`, ignoring `users/{uid}.animalUpgrades`.
   - Otherwise (**Policy A — Verified Upgrades**):
     For each `statKey` in `['hp', 'atk', 'def', 'spd']`:
     - Read `raw = userData?.animalUpgrades?.[`${animalId}_${statKey}`]`.
     - If `typeof raw !== 'number' || !Number.isFinite(raw)`: fallback to **`0`** (log anomaly if non-null/non-undefined corrupted type).
     - Truncate to integer and clamp strictly to **`[0, 10]`**: `clamped = Math.min(10, Math.max(0, Math.trunc(raw)))`.
     - If `raw !== clamped`: log out-of-bounds `/anticheatFlags` anomaly (`'OUT_OF_BOUNDS_UPGRADE'`), then proceed safely with `clamped` without crashing matchmaking.
3. **Authoritative `maxHp` Calculation & Range Check:**
   - `spec = ANIMAL_CATALOG[animalId]` (`baseHp` in `920..1360`).
   - `maxHp = spec.baseHp + upgrades.hp * 85` (guaranteed integer in **`920..2210`**).
   - Store `p{1|2}Upgrades: { hp, atk, def, spd }`, `p{1|2}MaxHp: maxHp`, `p{1|2}Hp: maxHp` on `matches/{matchId}`.

### 5.3 Android Client Validation & Canary Rollout Fallback (`BattleViewModel.kt`)
- In `BattleViewModel.startOnlineBattle` / `resumeOnlineBattle`:
  1. Read `match.p1Upgrades` / `match.p2Upgrades` (if present), clamping each stat `0..10`.
  2. **Legacy R1 Canary Fallback (Stage 4 backward compatibility):** If `match.p1Upgrades == null` (legacy R1 match doc during rolling upgrade):
     - If `match.p1MaxHp != null`: infer `hpLevel = ((match.p1MaxHp - spec.baseHp) / 85).toInt().coerceIn(0, 10)` so `maxHp` still matches server!
     - Else (`p1MaxHp == null` on pure R1 doc): if `match.p1Hp > spec.baseHp`, infer `hpLevel = ((match.p1Hp - spec.baseHp) / 85).toInt().coerceIn(0, 10)` when divisible, else `AnimalUpgradeLevels()`.
  3. Initialize `BattleState` fighters with those exact `FighterComputedStats` so local KO / HUD percentage bars and `aboClaimTimeOver` math (`p1Hp * p2MaxHp` vs `p2Hp * p1MaxHp`) match `100%`.

---

## 6. Finding 6 — Complete Audit of All 24 Scoring Transitions for Internal Consistency

**Verdict: `FAIL` (in Step 5 `§3.2` / `§3.4` — Battle History Rules Mismatch, UI Draw/Dispute Gaps, & Mode Reward Parity; Corrected Below)**

### 6.1 Transition Math & Invariants Verification
Re-verifying all `24` transitions (`T01`–`T24` in §1.2 above):
- **Score Bounds:** `p1RoundWins in 0..2`, `p2RoundWins in 0..2`, `p1RoundWins + p2RoundWins <= 3`. State `(2, 2)` is **mathematically unreachable**.
- **Terminal Conditions:**
  - Early win (`2-0` or `0-2`): `T04`, `T08` (end Round 2).
  - Decisive Round 3 win (`2-1`, `1-2`, `2-0`, `0-2`, `1-0`, `0-1`): `T13`, `T14`, `T16`, `T18`, `T20`, `T21`, `T22`, `T23` (`8` terminal win states).
  - Match Draw (`1-1` or `0-0` after Round 3): `T15`, `T17`, `T19`, `T24` (`4` terminal draw states).
  - Total terminal match outcomes in table = `2 + 8 + 4 = 14` (`+ 10` non-terminal round advances `T01–T03, T05–T07, T09–T12` = `24` rows).

### 6.2 Concrete Consistency Gaps Found & Locked Corrections
1. **Battle History `result` Enum vs. R1 `firestore.rules:104` & `LeaderboardAndProfileScreen.kt`:**
   - **Gap:** Step 5 writes `result = "DRAW"` on draws (`§3.4:107`), didn't define `result` on `'disputed'`, while R1 `firestore.rules:104` allows only `['WIN', 'LOSS']` and `LeaderboardAndProfileScreen.kt:259–278` paints anything `!= "WIN"` in **red (`CrimsonStrike`)**! *(Also Step 4/5 notes R1 rules are still active during Stage 4 Canary; while Admin SDK writes bypass Firestore Rules on production, emulator tests or client model parsing must align!)*
   - **Fix:**
     - Authoritative battle-history `result` enum = **`"WIN" | "LOSS" | "DRAW" | "DISPUTED"`**.
     - Update R2 `firestore.rules` `isValidBattleRecord` (for schema parity, even with `allow create: if false`) to list `data.result in ['WIN', 'LOSS', 'DRAW', 'DISPUTED']`.
     - Update `LeaderboardAndProfileScreen.kt` (`L259–278`) to render `"DRAW"` in `ArcadeAmber` and `"DISPUTED"` in neutral `SteelBorder`/gray rather than red loss styling.
2. **Perspective-Relative `roundsScore` & History Parity (`GameRepository.kt:374`):**
   - **Rule:** Inside `settleMatchTransaction`, write `users/{p1Uid}/battles/{matchId}.roundsScore = "${p1RoundWins}-${p2RoundWins}"` and `users/{p2Uid}/battles/{matchId}.roundsScore = "${p2RoundWins}-${p1RoundWins}"` (length always `>= 3`, matching existing P1-first POV history).
   - For `"WIN"` player: `result = "WIN"`; for `"LOSS"` player: `result = "LOSS"`; for `winnerUid == null && finishReason == 'draw'`: **both** get `result = "DRAW"`; for `finishReason == 'disputed'`: **both** get `result = "DISPUTED"`, `coinsEarned = 0`, `xpEarned = 0`.
3. **Complete Internal Reward, Elo, & `wins/losses` Table (Including All Overrides):**

| Match Outcome / Mode | `ONLINE_RANKED` | `ONLINE_CASUAL` | `PRIVATE_ROOM` | `wins` / `losses` / `leaderboard` |
|---|---|---|---|---|
| **Winner** *(Normal KO / Time-Over / Disconnect / Forfeit `>= 12s`)* | `180 C / 160 XP` + `rankDelta = +[8..45]` | `130 C / 120 XP` + `rankDelta = 0` | `90 C / 80 XP` + `rankDelta = 0` | Winner `wins += 1`, `rankPoints += delta` (Ranked only) |
| **Loser** *(Normal KO / Time-Over / Disconnect / Forfeit `>= 12s`)* | `65 C / 65 XP` + `rankDelta = -[8..45]` *(min 0)* | `50 C / 50 XP` + `rankDelta = 0` | `35 C / 35 XP` + `rankDelta = 0` | Loser `losses += 1`, `rankPoints -= delta` (Ranked only) |
| **Draw (`T15, T17, T19, T24`)** *(Both Players)* | `75 C / 75 XP` + `rankDelta = 0` | `55 C / 55 XP` + `rankDelta = 0` | `40 C / 40 XP` + `rankDelta = 0` | `wins += 0`, `losses += 0`, `rankPoints += 0`; `currentWinStreak = 0` |
| **Match #3 in 60m Same Pair** *(Ranked Anti-Collusion)* | `50%` of Winner/Loser/Draw Coins, XP, & Elo | `50%` Coins & XP (`rankDelta = 0`) | Normal *(no Elo)* | Normal `wins`/`losses`, halved `rankDelta` |
| **Match #4+ (60m) or #6+ (24h) Same Pair** | **`0 C / 0 XP / rankDelta = 0`** *(Win-Trade Throttle)* | `0 C / 0 XP / rankDelta = 0` | Normal *(0 Elo)* | Record history; zero ranked rewards/Elo |
| **Short Ranked Forfeit/Disconnect (`< 12_000ms` post-`countdownStartedAt`)** | **`0 C / 0 XP / rankDelta = 0`** *(Both Players)* | `0 C / 0 XP / rankDelta = 0` | `0 C / 0 XP / rankDelta = 0` | Record history (`WIN`/`LOSS`, `0 C / 0 XP`); **no Elo/economy gain** |
| **Disputed (`finishReason = 'disputed'`)** *(Both Players)* | **`0 C / 0 XP / rankDelta = 0`** | **`0 C / 0 XP / rankDelta = 0`** | **`0 C / 0 XP / rankDelta = 0`** | `wins += 0`, `losses += 0`, `rankPoints += 0`; history `result = "DISPUTED"`; logged to `/anticheatFlags/{matchId}` |

*(Note on Casual/Private Coin/XP Reconciliation: Explicitly lock `ONLINE_RANKED: 180/65`, `ONLINE_CASUAL: 130/50`, `PRIVATE_ROOM: 90/35` in `functions-animal-battle/src/config/catalog.ts` — superseding offline client `BattleEngine.kt:1410–1414`'s `190/140/120` estimates for online modes while preserving `BattleEngine.kt`'s `VS_AI: 110/35` and `TRAINING: 0`.)*

4. **`BattleEngine.kt` & `GameViewModel.kt` Symmetry Check:**
   - Update `BattleEngine.applyAuthoritativeMatchFinish` (`L145–170`) to explicitly branch on `winnerSlot == 0` (`DRAW` vs `DISPUTED`) so `p2.name WINS!` never renders when `winnerUid == null`!
   - Update `GameViewModel.onBattleCompleted` (`L314, 341–373`): when `summary.authoritativeWinnerUid == null` (`"draw"` or `"disputed"`), reset `currentWinStreak = 0`, clear `_winnerQueueState`, and return both players cleanly to `ROUTE_HUB` with `"Match Draw!"` / `"Match ended: Disputed"` status banner (never invoking `WinnerWaitingNextOpponentScreen`).

---

## 7. Finding 7 — Matchmaking Transactions, Index Query Shapes, Sequence Monotonicity, & Disconnect Timestamp Ownership

**Verdict: `FAIL` (in Step 5 `§4` & `§5` — Two Runtime Exploits/Bugs Found; Corrected Below)**

### 7.1 Matchmaking Transaction Claims Audit (`aboFindOrCreatePublicMatch`)
Re-checking Step 5 `§4.2` (`lines 124–136`):
1. **Firestore TX Read-Before-Write & Retry Boundary Fix:**
   - Step 5 `line 135` phrased candidate re-fetching ambiguously relative to `db.runTransaction`.
   - **Rule:** Pre-discovery query (`LIMIT 25 ORDER BY updatedAt DESC`) and caller's active/waiting match discovery queries run **OUTSIDE `db.runTransaction`**. If all pre-fetched candidates are claimed inside the transaction, the outer retry wrapper (max `2` outer attempts) runs a fresh pre-discovery query and starts a new `db.runTransaction`. Inside `db.runTransaction`, **100% of `tx.get(...)` calls execute strictly before ANY `tx.set` / `tx.update` / `tx.delete`**.
2. **Missing Document Initialization (`rateLimits/{uid}` & `presence/{uid}`):**
   - For brand-new or post-deletion accounts, `rateLimits/{uid}` and `presence/{uid}` may not exist yet (`!snap.exists`). Always use `tx.set(ref, payload, { merge: true })` (never bare `tx.update`) on first write.
3. **In-TX Candidate Freshness & `player1Uid` Presence Validation:**
   - Inside `db.runTransaction`, verify for the chosen candidate doc:
     - `live.status === 'waiting'`
     - `live.mode === wireMode` (`'ranked'` or `'casual'`, NEVER `'private'`)
     - `Array.isArray(live.memberUids) && live.memberUids.length === 1`
     - `live.player1Uid !== uid`
     - `nowMs - live.updatedAt.toMillis() < 120_000` (not expired between pre-query and TX!)
4. **Finished-Match `presence` Self-Healing (`WinnerQueueState` Safe):**
   - If `presence/{uid}.status === 'in_battle'` and `presence/{uid}.currentMatchId` points to a match that is missing, `'finished'`, or `'abandoned'`, treat `presence` as idle and overwrite atomically — guaranteeing a WinnerQueue player who re-queues faster than settlement clears `presence` is never locked out.

### 7.2 Index Query Shapes Audit (`firestore.indexes.json`)
Verifying every R2 Firestore query against `firestore.indexes.json`:
- **Composite Index #1 (`matches` Public Queue Query):**
  - Query: `.collection('matches').where('status', '==', 'waiting').where('mode', '==', wireMode).orderBy('updatedAt', 'desc').limit(25)`
  - Index JSON:
    ```json
    {
      "collectionGroup": "matches",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "status", "order": "ASCENDING" },
        { "fieldPath": "mode", "order": "ASCENDING" },
        { "fieldPath": "updatedAt", "order": "DESCENDING" }
      ]
    }
    ```
  - **Status:** **VALID** (prevents stale waiting doc starvation). *(Retain R1 `(status ASC, mode ASC)` during Canary Stage 4; remove only after R1 APK retirement.)*
- **Composite Index #2 (`matches` Member Active / Waiting Lookup):**
  - Query: `.collection('matches').where('memberUids', 'array-contains', uid).where('status', '==', 'active')` (and `'waiting'`)
  - Index JSON (**MUST use `"arrayConfig": "CONTAINS"`, NOT `"order"`!**):
    ```json
    {
      "collectionGroup": "matches",
      "queryScope": "COLLECTION",
      "fields": [
        { "fieldPath": "memberUids", "arrayConfig": "CONTAINS" },
        { "fieldPath": "status", "order": "ASCENDING" }
      ]
    }
    ```
  - **Status:** **VALID** once explicit `"arrayConfig": "CONTAINS"` syntax is enforced.
- **Single-Field Automatic Indexes (Must NOT Be Added to `firestore.indexes.json`):**
  - `invites` (`toUid`, `fromUid`), `pairCooldowns` (`uids` `array-contains`), `matches` (`memberUids` `array-contains` alone in deletion anonymization), `leaderboard` (`rankPoints` DESC), `presence` (`lobbyVisible`), `users/{uid}/battles` (`createdAt` DESC) all use Firestore automatic single-field indexes. Adding single-field entries to `firestore.indexes.json` causes `firebase deploy --only firestore:indexes` to fail!

### 7.3 Sequence Monotonicity Audit (`p*Seq`) — Two Concrete Fixes Needed
1. **BUG — `+ 600` Per-Sync Rule Cap Fails During `10–12s` Transient Lag:**
   - `BattleViewModel` runs at **60Hz** (`matchSeq` increments by `~60/sec` in `BattleEngine.stepFighting`).
   - Step 5 `§5.1` (`line 144`) caps `req.p1Seq <= cur.p1Seq + 600` (`600 frames = 10.0 seconds`).
   - A transient `10.5s` mobile network drop (still **below** the `12.5s`/`13.5s` disconnect threshold!) advances `matchSeq` by `~630` frames. Upon reconnection, Firestore Rules would **reject every subsequent packet with `PERMISSION_DENIED`**, permanently freezing that player's sync!
   - **Fix:** Raise the overflow/jump guard ceiling to **`cur.p1Seq + 2000`** (`~33s` of 60Hz headroom, safely above the `12.5s` / `18.5s` disconnect window while still blocking int64 / synthetic jumps).
2. **BUG — `BattleEngine.createResumedOnlineBattle` Sequence Hydration:**
   - If the app restarts/reconnects mid-match (`resumeOnlineBattle`), starting `BattleEngine.matchSeq = 0L` causes the very first `pushCombatSlotSync` to send `p*Seq = 1`, which **FAILS `req.p*Seq >= cur.p*Seq`** (`PERMISSION_DENIED` whenever `cur.p*Seq > 1`)!
   - **Fix:** `BattleEngine.createResumedOnlineBattle` MUST initialize `matchSeq = max(myPersistedSeq, 0L) + 1L` from `matches/{matchId}` (`match.p1Seq` if P1 else `match.p2Seq`), and `BattleViewModel` initializes `lastSyncedSeq = matchSeq`, guaranteeing uninterrupted monotonicity across crashes/reconnects!
3. **Observer Guard Consistency (`Step 5 §1 Row 4 vs §5.1`):**
   - Standardize `BattleViewModel.startOnlineObserver` on `oppSeq >= lastAppliedOppSeq` for applying `oppAction`/`X`/`Y`/`Hp`/`Super` (`oppSeq < lastAppliedOppSeq` drops stale out-of-order combat frames), **while processing server-owned fields (`status`, `roundNumber`, `p*RoundWins`, timestamps, `p*LastSeenAt` disconnect signal) BEFORE the `oppSeq` gate** so disconnect/ready/round transitions are never dropped!

### 7.4 Disconnect Timestamp Ownership Audit — Critical Queue-Wait Exploit Found!
1. **CRITICAL BUG — Stale Queue-Wait `p1LastSeenAt` Enables Instant `0.5s` Disconnect Loss on Join:**
   - Look at current matchmaking (`GameRepository.kt:568` & Step 4 `§3.1:118`): P1 sets `p1LastSeenAt = serverTimestamp()` when creating a **`waiting`** match (`T = 0s`). If P1 waits `30 seconds` in queue before P2 joins (`T = 30s`), the join transaction updates `p2LastSeenAt = serverTimestamp()` (`T = 30s`) **without refreshing `p1LastSeenAt`!**
   - Consequently, at `T = 30.5s` (`0.5s` into match setup before P1's first `pushHeartbeat` commits!), `nowMs - p1LastSeenAtMs = 30_500ms >= 18_500ms` — allowing a modified P2 to call `aboClaimOpponentDisconnect` **immediately upon joining** and win by fake disconnect in `< 1 second`!
   - **Mandatory Fix:**
     - Every server transaction that transitions `matches/{matchId}` from `'waiting' -> 'active'` (`aboFindOrCreatePublicMatch` join, `aboJoinPrivateRoomByCode`, `aboRespondToChallengeInvite`) MUST write:
       - **`joinedAt: FieldValue.serverTimestamp()`**
       - **`p1LastSeenAt: FieldValue.serverTimestamp()`**
       - **`p2LastSeenAt: FieldValue.serverTimestamp()`**
     - Inside `aboClaimOpponentDisconnect(matchId)`: compute `effectiveOppSeenMs = Math.max(oppLastSeenAt.toMillis(), match.joinedAt?.toMillis() ?? 0)`. Only allow disconnect settlement if `serverNowMs - effectiveOppSeenMs >= (oppReady ? 12_500L : 18_500L)`.
2. **Additional Timestamp Ownership Checks Verified:**
   - `p1LastSeenAt` / `p2LastSeenAt` are **exclusively** written via `FieldValue.serverTimestamp()` inside Admin SDK (`aboHeartbeat`, `aboMarkPlayerReady`, matchmaking/room join) or strictly enforced via `req.p{1|2}LastSeenAt == request.time` in Firestore Rules.
   - `aboClaimOpponentDisconnect` strictly reads **`Timestamp.now()` vs `effectiveOppSeenMs`** (never client wall clock, and never `match.updatedAt` which the claimant updates!).
   - **`< 12_000ms` Ranked Duration Floor:** Measured from `countdownStartedAt` (if `countdownStartedAt != null`), OR if disconnect occurs before `countdownStartedAt` (`!oppReady` pre-fight startup crash), `elapsedFightMs = 0 < 12_000ms` -> match still ends cleanly (`finishReason = 'disconnect'`, `status = 'finished'`), awarding **`0` coins, `0` XP, and `0` Elo** so pre-fight dodge/disconnects cannot farm Ranked Elo!

---

## 8. Final Unresolved Blockers & Exact Gate A Approval Required

No source files, Firestore rules/indexes, Gradle configs, billing settings, or Firebase/GCP resources were modified by this review. Before **any** implementation file is created or edited:

### 8.1 Unresolved Blockers

#### Gate A Blockers (Must Be Resolved Before Stage 1–3 Local Implementation)
1. **Explicit Owner Authorization for Gate A Local Implementation (`Stage 1–3`):** Authorize creating `.build-outputs/backup_pre_r2/` (plus `SHA256SUMS.txt`), creating `functions-animal-battle/`, updating `firebase.json` / `firestore.rules` / `firestore.indexes.json` / `firestore.test.js`, updating the Android files, and running local Emulator + Robolectric unit tests.
2. **Owner Decision #6 (Online Roster Stat Policy):** Choose explicitly between:
   - **Option 6A (Recommended):** Apply each player's server-verified `users/{uid}.animalUpgrades` (`0..10` clamped) stored as an immutable match snapshot across all online modes (`ONLINE_RANKED`, `ONLINE_CASUAL`, `PRIVATE_ROOM`).
   - **Option 6B:** Normalize `ONLINE_RANKED` specifically to `0` upgrades (`spec.baseHp` / base stats), while keeping verified `animalUpgrades` in `ONLINE_CASUAL`, `PRIVATE_ROOM`, and `VS_AI`.
3. **16th Existing Target File Sign-Off (`Phase3BR1SecurityAlignmentTest.kt`):** Confirm inclusion of `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt` (alongside the 15 verified targets in §4.1 and optionally `firebase-blueprint.json` if keeping schema docs aligned) in `.build-outputs/backup_pre_r2/` and Stage 3 test migration so `./gradlew :app:testDebugUnitTest` passes cleanly under R2.

#### Gate B Blockers (External Cloud / Owner Prerequisites — Deferred Until Stage 4–5 Deployment)
4. **Owner Decision #1 — Blaze Billing & Budget Alerts:** Project `gen-lang-client-0431487205` (`492343241434`) must be upgraded to Blaze with GCP Budget Alerts before Cloud Functions 2nd Gen can deploy.
5. **Owner Decision #2 — Shared Firebase Auth Account Deletion Scope:** Confirm whether `aboDeleteUserAccount` deletes Auth project-wide (`admin.auth().deleteUser(uid)`, impacting shared Google logins on `com.sogo.chatandmeet`) or scopes deletion strictly to Animal Battle Online data inside `DB_ID`.
6. **Owner Decision #3 — Exact `<DB_REGION>` of Named Database:** Owner must confirm the live GCP region of `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` before Cloud Functions deployment so `ABO_FUNCTIONS_REGION` and `Firebase.functions(region)` match.
7. **Owner Decision #4 — Deployment Credentials & Play Integrity Console Setup:** Container lacks `gcloud` and authorized `firebase login`, and `fax` RPC cannot deploy Functions/Indexes/App Check; owner/CI must run `firebase deploy` and register App Signing + Upload SHA-256 certificates in Play Console & Firebase App Check.
8. **Owner Decision #5 — Canary (`enforceAppCheck: false`) to Enforcement (`enforceAppCheck: true` + R2 Rules) Cutover Sign-Off:** Separate owner sign-off required after `>= 48h` canary telemetry before flipping enforcement live.

---

**PHASE 3B R2 STEP 6 INDEPENDENT REVIEW AND CORRECTIONS COMPLETE — STOPPING HERE. ZERO SOURCE/CONFIG/FIREBASE CHANGES MADE. AWAITING EXPLICIT OWNER AUTHORIZATION FOR GATE A (LOCAL APPROVAL + DECISION #6 + 16-FILE BACKUP SCOPE).**
