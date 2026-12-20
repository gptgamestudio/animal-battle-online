# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 5: FINAL TECHNICAL CORRECTIONS

**Report Date (UTC):** 2026-12-16T10:50:00Z  
**Status:** **STRICT DOCUMENTATION-ONLY TECHNICAL CORRECTION REPORT (NO CODE, RULES, GRADLE, BILLING, OR FIREBASE/GCP RESOURCES MODIFIED OR DEPLOYED)**  
**Source Baseline:** `PHASE3B_R2_STEP4_REMEDIATION_PLAN_FULL.md` (`SHA-256: a112c87424f009e3517d33a7af4c40e0a9b3d0633f0db4d27122463fddc4468b`)

---

## Executive Summary

This final correction report locks down the exact R2 security boundaries, deterministic state machines, missing Firestore query/index specifications, and strict **Gate A (Local)** vs. **Gate B (Cloud/External)** separation before any code is modified. It explicitly removes any overstatement of client-side combat guarantees, eliminates policy ambiguities in Step 4, and catalogs issues that **cannot** be resolved in R2 without **R3 (Cloud Run Authoritative Combat Server)**.

---

## 1. Finding-by-Finding Resolution Matrix

| # | Independent Review Finding | Root Gap in Step 4 Plan | Final R2 Technical Correction | Fully Solved in R2? |
|---|---|---|---|---|
| **1** | **Client-Authoritative HP & Super Meter** | Step 4 monotonic HP wording risked implying `req.p*Hp <= cur.p*Hp` stops combat cheating, and lacked explicit Ranked damage-containment vs. `VS_AI` separation. | Explicitly bound R2 claims: monotonic HP only blocks *mid-round healing after damage is already reported*; it **cannot** stop a modified APK that freezes HP at `maxHp`. Add `disputed` (`0` reward/Elo) hold, duration floors, Elo caps, pairwise throttling, and complete `VS_AI` isolation (`0` Elo, capped coins/XP). | **PARTIAL** *(Containment only; true HP/Super authority requires **R3**)* |
| **2** | **Double-KO & Exact-Tie Scoring** | Step 4 §1.3 contained contradictory `"OR"` branches (`0-0 -> 1-1` vs. leave score unchanged) and missed `BattleViewModel.kt:444` defaulting `winnerUid == null` to `player1Uid`. | Adopted **one single deterministic policy** across all rounds (`Pure Tied Round = +0 / +0`): tied rounds add `0` to both players; Round 3 `p1RoundWins == p2RoundWins` terminates as `finishReason = 'draw'`, `winnerUid = null`, `rankDelta = 0`, symmetric rewards. Fix `BattleViewModel.kt:444` & `BattleEngine.applyAuthoritativeMatchFinish` to render `"MATCH DRAW!"`. | **YES** *(for R2 settlement & UI rendering)* |
| **3** | **Public Matchmaking Concurrency & Indexes** | `aboFindOrCreatePublicMatch` `.limit(25)` queue query without `orderBy('updatedAt', 'desc')` can be starved by expired `waiting` docs (`>120s`); missing composite index `(status ASC, mode ASC, updatedAt DESC)`; duplicate-click serialization needed explicit UID lock inside transaction. | Mandate composite index `matches (status ASC, mode ASC, updatedAt DESC)` + `matches (memberUids CONTAINS, status ASC)`; serialize every queue action through transactional read/write of `presence/{uid}` + `rateLimits/{uid}`; expire stale `waiting` docs and reconcile `presence` cleanly. | **YES** |
| **4** | **Combat Sequence & Super Meter Semantics** | Lacked explicit replay/reset rule for `p*Seq` across Round 2/3, clear table separating untrusted client relay fields from server fields, and disclaimer on `0..100` bounds. | Lock `p*Seq >= cur.p*Seq` monotonically across **all 3 rounds** (never resetting to `0` on Round 2/3); client ignores stale `oppSeq <= lastAppliedOppSeq`; explicitly label `p*Action/X/Y/Hp/Super/Seq` as **Untrusted Client Relay** (`0..100` bounds prove schema validity, NOT legitimate meter gain). | **PARTIAL** *(Replay ordering solved in R2; Super gain authority requires **R3**)* |
| **5** | **Gate A vs. Gate B Approval Separation** | Step 4 §5 listed Gate A & Decision #6 cleanly but still mixed `"REGION"` note under Track A without clearly stating which owner decisions gate Gate A vs. Gate B. | Strict separation: **Gate A** requires ONLY local implementation authorization + Decision #6 (online stats policy), with zero cloud billing, IAM, secrets, or Play Console required. **Gate B** gates Stage 4–5 cloud deployment on Decisions #1–#5 (`Blaze`, shared Auth deletion, `<DB_REGION>`, external deploy/SHA-256, canary cutover). | **YES** |

---

## 2. Finding 1 — Client-Authoritative HP, Super Meter, Safe Ranked Boundaries, & `VS_AI` Separation

### 2.1 Honest R2 Security Boundary (What R2 Can vs. Cannot Validate)
- **What R2 CAN Enforce:**
  1. **Schema, Bounds, & Slot Ownership:** P1 can only write `p1*` fields; `p1Hp` is an integer in `0..p1MaxHp` (server-computed `maxHp`), `p1Super` in `0..100`, `p1X` in `0..1000`, `p1Y` in `-50..600`, and timestamps equal `request.time`.
  2. **No Post-Damage Mid-Round Healing:** Once `p1Hp` drops (e.g., `1050 -> 600`), `req.p1Hp <= cur.p1Hp` forbids raising it back to `1050` within the same `roundNumber`.
  3. **Authoritative Server Outcomes, Timers, & Economy:** Clients cannot forge `winnerUid`, `roundNumber`, `p*RoundWins`, `countdownStartedAt`/`round2StartedAt`/`round3StartedAt`, `coins`, `xp`, `level`, or `rankPoints`.
- **What R2 CANNOT Prevent (Must NOT Overclaim):**
  - **Monotonic HP rules DO NOT prevent combat cheating.** Because live 60Hz `BattleEngine` simulation still runs on user devices in R2, a modified APK can:
    - Freeze its reported `p1Hp` at `p1MaxHp` (`1050 <= 1050` passes monotonic rules!),
    - Report `p1Super = 100` or instant `SPECIAL_ATTACK` frames (`0..100` passes!),
    - Manipulate coordinates (`p1X`, `p1Y`), animation timings, or damage calculations.
  - Even `BattleViewModel.kt:488` (`minOf(remoteFighter.hp, remoteHp)`) cannot force a malicious opponent's Firestore doc to drop `p2Hp` to `0` if their modified client refuses to sync damage.

### 2.2 Safe R2 Ranked Settlement Boundaries (Until R3 Authoritative Server)
Until **R3** simulates combat server-side, R2 treats Ranked matches with strict **outcome skepticism & damage containment**:
1. **No Unilateral Winner Claims:** Clients never send `winnerUid`.
   - `forfeit`: Accepted only from the **losing** caller.
   - `disconnect`: Accepted only if server clock `Timestamp.now() - oppLastSeenAt >= 12_500ms` (or `18_500ms` before opponent ready).
   - `time_over`: Accepted only after server clock confirms `>= 305_000ms` (R1) or `>= 303_050ms` (R2/R3).
   - `ko`: Accepted only if `elapsedRoundMs >= 4_000ms` AND either the **defeated player** sends `SELF_KO` or **both clients** agree on the round loser. If one client claims `OPPONENT_KO_CLAIMED` while the opponent disputes or stalls active, after a `6s` reconciliation hold the server ends the match with **`finishReason = 'disputed'`, `winnerUid = null`, `coins = 0`, `xp = 0`, `rankDelta = 0`**, writing an anomaly record to `/anticheatFlags/{matchId}` (throttling accounts with repeated disputes).
2. **Minimum Ranked Duration Guard:** Ranked matches ending by `forfeit` or `disconnect` `< 12_000ms` after `countdownStartedAt` settle cleanly with **`0` coins, `0` XP, and `0` Elo**.
3. **Elo Bounds & Pairwise Anti-Collusion:** Bounded `K = 32` (`40` placement `< 10` games), clamped `[8..45]`; `/pairCooldowns/{minUid_maxUid}` (`uids: [min, max]`, TTL `expireAt`) reduces Match #3 in 60m to `50%` rewards/Elo and **Matches #4+ in 60m (or #6+ in 24h) to `0` coins / `0` XP / `0` Elo**.
4. **Private & Casual Isolation:** `ONLINE_CASUAL` and `PRIVATE_ROOM` **never** modify `rankPoints` (`rankDelta = 0`).

### 2.3 Strict Separation of `VS_AI` from Online Competitive Settlement
Because offline `VS_AI` matches execute purely on the user's device without a remote opponent:
- **Zero Competitive Cross-Contamination:** `aboRecordAiBattle` **never** reads or writes `leaderboard/{uid}.rankPoints`, `users/{uid}.rankPoints`, or online `wins`/`losses` if separated (or explicitly tracks `aiWins` separately; **strict rule: `rankPoints` & ranked `leaderboard` entries are NEVER altered by `VS_AI`!** Note: if `users/{uid}.wins` is displayed globally, store `offlineAiWins` separately or clarify UI counts; **under zero circumstances can `VS_AI` award Ranked Elo or advance leaderboard rank!**).
- **Rate-Limit & Daily Economic Cap:** Enforced inside `/rateLimits/{uid}`: minimum `25s` cooldown between rewarded claims; max `10` rewarded `VS_AI` matches / `1,100` coins per UTC day (additional fights record battle history at `0` coins / `0` XP); fixed server formula (`WIN: 110 C / 95 XP`, `LOSS: 35 C / 40 XP`), ignoring unverified client combo multipliers.

---

## 3. Finding 2 — Single Deterministic Double-KO & Exact-Tie Scoring Policy

Step 4's `"OR"` alternative (`0-0 -> 1-1` vs. unchanged) is **eliminated**. R2 enforces **ONE universal, unambiguous rule** in `transitionRoundOrSettleTx`:

### 3.1 Single Canonical Policy: Tied Round Awards `+0` to Both Players
- A round is **Tied** if:
  1. **Double KO:** Both players attest `SELF_KO` within the same round/reconciliation window (or server observes both `p1Hp == 0` and `p2Hp == 0`), OR
  2. **Exact Time-Over Percentage Tie:** `aboClaimTimeOver` finds `(p1Hp / p1MaxHp) == (p2Hp / p2MaxHp)` (exact rational comparison `p1Hp * p2MaxHp === p2Hp * p1MaxHp` to avoid floating-point rounding drift!).
- **Core Scoring Rule:** **Neither player receives a round point on a Tied Round (`+0 / +0`).** Maximum match length remains Best-of-3 rounds (`roundNumber in 1..3`), making `(2, 2)` mathematically unreachable (`p1RoundWins + p2RoundWins <= 3`).

### 3.2 Exhaustive Score State Table (Every Possible Entering Score in Rounds 1, 2, & 3)
| Entering Round | Entering Score `(P1, P2)` | Outcome of Current Round | Next Score `(P1, P2)` | Match Transition / Settlement | `winnerUid` | `finishReason` | Ranked `rankDelta` & Rewards |
|---|---|---|---|---|---|---|---|
| **Round 1** | `(0, 0)` | P1 Wins | `(1, 0)` | Advance to **Round 2**, stamp `round2StartedAt` | `null` | `null` | Unsettled |
| **Round 1** | `(0, 0)` | P2 Wins | `(0, 1)` | Advance to **Round 2**, stamp `round2StartedAt` | `null` | `null` | Unsettled |
| **Round 1** | `(0, 0)` | **Tied (Double-KO / Tie)** | **`(0, 0)`** | Advance to **Round 2**, stamp `round2StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(1, 0)` | P1 Wins | `(2, 0)` | **MATCH OVER** (Settle) | `p1Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 2** | `(1, 0)` | P2 Wins | `(1, 1)` | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(1, 0)` | **Tied (Double-KO / Tie)** | **`(1, 0)`** | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(0, 1)` | P1 Wins | `(1, 1)` | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(0, 1)` | P2 Wins | `(0, 2)` | **MATCH OVER** (Settle) | `p2Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 2** | `(0, 1)` | **Tied (Double-KO / Tie)** | **`(0, 1)`** | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(0, 0)` | P1 Wins | `(1, 0)` | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(0, 0)` | P2 Wins | `(0, 1)` | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 2** | `(0, 0)` | **Tied (Double-KO / Tie)** | **`(0, 0)`** | Advance to **Round 3**, stamp `round3StartedAt` | `null` | `null` | Unsettled |
| **Round 3** | `(1, 1)` | P1 Wins | `(2, 1)` | **MATCH OVER** (Settle) | `p1Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(1, 1)` | P2 Wins | `(1, 2)` | **MATCH OVER** (Settle) | `p2Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(1, 1)` | **Tied (Double-KO / Tie)** | **`(1, 1)`** | **MATCH OVER — DRAW** (Settle) | **`null`** | **`'draw'`** | **`rankDelta = 0`**; Ranked `75 C / 75 XP`, Casual `55 C / 55 XP`, Private `40 C / 40 XP`; `wins += 0, losses += 0` |
| **Round 3** | `(1, 0)` | P1 Wins | `(2, 0)` | **MATCH OVER** (Settle) | `p1Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(1, 0)` | P2 Wins | `(1, 1)` | **MATCH OVER — DRAW** (Settle) | **`null`** | **`'draw'`** | **`rankDelta = 0`**; symmetric draw rewards (`75/55/40`); `wins += 0, losses += 0` |
| **Round 3** | `(1, 0)` | **Tied (Double-KO / Tie)** | **`(1, 0)`** | **MATCH OVER — P1 Wins on Rounds (`1 > 0`)** | `p1Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(0, 1)` | P1 Wins | `(1, 1)` | **MATCH OVER — DRAW** (Settle) | **`null`** | **`'draw'`** | **`rankDelta = 0`**; symmetric draw rewards (`75/55/40`); `wins += 0, losses += 0` |
| **Round 3** | `(0, 1)` | P2 Wins | `(0, 2)` | **MATCH OVER** (Settle) | `p2Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(0, 1)` | **Tied (Double-KO / Tie)** | **`(0, 1)`** | **MATCH OVER — P2 Wins on Rounds (`1 > 0`)** | `p2Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(0, 0)` | P1 Wins | `(1, 0)` | **MATCH OVER — P1 Wins on Rounds (`1 > 0`)** | `p1Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(0, 0)` | P2 Wins | `(0, 1)` | **MATCH OVER — P2 Wins on Rounds (`1 > 0`)** | `p2Uid` | `'ko'` / `'time_over'` | Normal Ranked Elo + Win/Loss Coins & XP |
| **Round 3** | `(0, 0)` | **Tied (Double-KO / Tie)** | **`(0, 0)`** | **MATCH OVER — DRAW** (Settle) | **`null`** | **`'draw'`** | **`rankDelta = 0`**; symmetric draw rewards (`75/55/40`); `wins += 0, losses += 0` |

### 3.3 Mandatory Android UI / ViewModel Draw Fix (`BattleViewModel.kt:444`)
Currently `BattleViewModel.kt:444` reads `val winUid = remote.winnerUid ?: remote.player1Uid` — which would mistakenly display Player 1 as the winner on a `draw` (`winnerUid == null`)!
- **Required Client Update:**
  - When `remote.finishReason == "draw"` (or `remote.winnerUid == null && remote.status == "finished"`), `BattleViewModel` sets `winnerSlot = 0`, `authoritativeWinnerUid = null`, and `BattleEngine.applyAuthoritativeMatchFinish` handles `winnerSlot == 0` by rendering `"MATCH DRAW!"` (`"${p1RoundWins} - ${p2RoundWins}"`, neutral pose).
  - `GameViewModel.onBattleCompleted` checks `summary.finishReason == "draw"` / `summary.authoritativeWinnerUid == null` to reset `currentWinStreak = 0` cleanly and return both players to Hub without triggering `WinnerWaitingNextOpponentScreen`.

### 3.4 Exhaustive Unit & Emulator Test Cases for Scoring Policy
All 24 transitions in the §3.2 table MUST have direct parameterized tests in `functions-animal-battle/test/unit/scoring.test.ts` + emulator tests verifying:
1. All 3 outcomes from Round 1 `(0,0)` -> exact scores & `round2StartedAt` stamped.
2. All 12 outcomes from Round 2 (`(1,0)`, `(0,1)`, `(0,0)`) -> `2-0`/`0-2` early finishes vs `round3StartedAt` advances.
3. All 12 outcomes from Round 3 (`(1,1)`, `(1,0)`, `(0,1)`, `(0,0)`) -> `(1,1)` and `(0,0)` draw paths (`winnerUid == null`, `rankDelta == 0`, symmetric coins/XP, `wins/losses` unchanged, `"DRAW"` record written to `users/{uid}/battles/{matchId}`), plus `(1,0)` / `(0,1)` tie-keeps-leader victory.
4. Floating-point exact tie test: e.g., `P1: 525 / 1050` (`0.5`) vs `P2: 680 / 1360` (`0.5`) resolves deterministically as tie via integer cross-multiplication (`525 * 1360 == 680 * 1050`).
5. Disputed/stalled KO -> `finishReason = 'disputed'`, `0` coins/XP/Elo.

---

## 4. Finding 3 — Public Matchmaking Concurrency, Cleanup, & Missing Composite Index

### 4.1 Identified Missing Composite Index & Query Starvation Fix
- **Critical Gap Identified:** Current `GameRepository.kt:470–473` queries `.whereEqualTo("status", "waiting").whereEqualTo("mode", wireMode).limit(25)` **with no `orderBy`**. If 25 stale/orphaned `waiting` docs exist in the collection, `limit(25)` can return only expired docs (`> 120s`), starving newly queued players!
- **Required Remediation (`firestore.indexes.json`):**
  1. **NEW Composite Index #1:** `matches`: `(status ASC, mode ASC, updatedAt DESC)` — lets `aboFindOrCreatePublicMatch` query `.where('status', '==', 'waiting').where('mode', '==', wireMode).orderBy('updatedAt', 'desc').limit(25)` so freshest active searchers always surface first! *(Keep `(status ASC, mode ASC)` only if legacy queries remain during Canary Stage 4; prune in Stage 5 cleanup).*
  2. **NEW Composite Index #2:** `matches`: `(memberUids CONTAINS, status ASC)` — required for `aboGetActiveMatch` (`status == 'active'`) and server-side stale waiting cleanup (`status == 'waiting'`) inside `aboFindOrCreatePublicMatch`, `aboCreatePrivateRoom`, and `aboDeleteUserAccount` (`active`/`waiting` scans).
  3. **Existing Invites Indexes (`invites`):** Single-field indexes on `fromUid` and `toUid` are automatic in Firestore (no extra composite index needed unless filtering `status` alongside `toUid` in server cleanup; keeping single-field `where('toUid', '==', uid)` + `where('fromUid', '==', uid)` avoids extra composite indexes).
  4. **Pair Cooldowns Cleanup:** Single-field `where('uids', 'array-contains', uid)` on `/pairCooldowns` works natively with Firestore automatic single-field indexing, plus Firestore **TTL policy** on `expireAt` (`Timestamp`) auto-purges expired anti-collusion docs.

### 4.2 Transaction Atomicity, Duplicate Requests, Concurrent Joins, & Presence Recovery
`aboFindOrCreatePublicMatch({ mode, stage, excludeMatchId? })` executes the following strict protocol:
1. **Auth & Eligibility:** Verify `uid = request.auth.uid`, `mode in ['ranked', 'casual']`, `stage in VALID_STAGES`. Reject if `users/{uid}` does not exist (`FAILED_PRECONDITION`).
2. **Pre-Transaction Candidate Discovery:**
   - Query freshest 25 open waiting matches using `(status == 'waiting' && mode == wireMode ORDER BY updatedAt DESC LIMIT 25)`. Filter out `excludeMatchId`, `player1Uid == uid`, and stale (`updatedAt < now - 120_000ms`), ordering Ranked candidates by `|p1Rank - myRank|`.
   - Pre-query caller's own stale waiting matches (`memberUids CONTAINS uid AND status == 'waiting'`) and active matches (`memberUids CONTAINS uid AND status == 'active'`).
3. **Per-UID Serialization & Rate Limit Inside `db.runTransaction`:**
   - **ALL reads before ANY writes:** Read `users/{uid}`, `presence/{uid}`, `rateLimits/{uid}`, caller's `waiting/active` match refs, AND up to 3 candidate `waiting` match refs (`ref1..ref3`).
   - **Duplicate-Request Mutex:** Writing `rateLimits/{uid}` (queue timestamp + burst check max `6 / 60s`) AND `presence/{uid}` inside the transaction serializes parallel double-taps from the same `uid` via Firestore's native optimistic transaction retry (`ABORTED` -> second tap sees `in_battle` / existing match and returns it cleanly or `ALREADY_IN_MATCH` without creating 2 rooms!).
   - **Active-Match Guard & Stale Presence Recovery:** If any `active` match exists for `uid`, return `{ action: 'resume_active', match }` (or throw `FAILED_PRECONDITION ("ALREADY_IN_ACTIVE_MATCH")`) and fix `presence/{uid}` to point to it. If `presence/{uid}.status == 'in_battle'` points to a missing/`finished`/`abandoned` match, auto-heal `presence/{uid}` inside the same transaction rather than stranding the user!
   - **Stale Waiting Match Cleanup:** Any existing `waiting` match owned by `uid` (`player1Uid == uid`) is marked `status = 'abandoned'` inside the transaction (deleting any `/privateRoomLookup` doc if private) before creating/joining the new queue slot.
   - **Concurrent Join Safety (2 Challengers Pick Same Waiting Doc):** Both Player B and Player C try `tx.update(candidateRef, ...)`. Firestore executes Player B's transaction first (`status: 'waiting' -> 'active', memberUids: [A, B]`); Player C's transaction retries, reads `live.status == 'active'` (`memberUids.length == 2`), rejects that candidate inside TX, and either picks Candidate #2 or safely opens a new waiting match without double-booking!
   - **Retry & Timeout Handling:** Wrap candidate join in a bounded retry loop (max `2` candidate re-fetches if all 3 pre-fetched candidates were claimed concurrently) before atomically creating a fresh `waiting` document.

---

## 5. Finding 4 — Combat Sequence, Replay Protection, & Client vs. Server Field Authority

### 5.1 Strict Sequence (`p*Seq`) & Replay Protection Semantics
- **Rules Enforcement (`firestore.rules`):**
  - On match creation (`waiting`): server initializes `p1Seq = 0`, `p2Seq = 0`.
  - Throughout **all 3 rounds** (`active` updates): P1 must satisfy `req.p1Seq is int && req.p1Seq >= cur.p1Seq && req.p1Seq <= cur.p1Seq + 600` *(bounded per-sync increment prevents int64 overflow or synthetic jump)*; P2 satisfies the analogous `p2Seq` rule.
  - **CRITICAL Rule:** **`p1Seq` and `p2Seq` NEVER reset to `0` between Round 1 -> Round 2 -> Round 3!** Client `BattleEngine` keeps `matchSeq` strictly advancing from initial join, and `BattleEngine.resetForNextRound` (`L1354`) already preserves `s.matchSeq`!
- **Client Replay Defense (`BattleViewModel.startOnlineObserver`):**
  - Track `lastAppliedOppSeq: Long = -1L`. Drop any incoming snapshot frame whose `oppSeq < lastAppliedOppSeq` when updating visual position/action interpolation (still processing server-owned `status`, `roundNumber`, `p*RoundWins`, `countdownStartedAt`, `round2StartedAt`, `round3StartedAt`).
  - Note: Sequence monotonicity **only enforces relay stream ordering** — it does **NOT** verify physical legality of actions within a frame (reserved for **R3**).

### 5.2 Explicit Classification: Client-Reported Relay vs. Server-Authoritative Fields (`/matches/{matchId}`)
| Field Group | Fields | Owner | R2 Security Guarantee & Explicit Limitation |
|---|---|---|---|
| **Match Identity & Mode** | `mode`, `stage`, `roomCodeHash`, `invitedUid`, `memberUids`, `player1Uid/Name/Animal/Level`, `player2Uid/Name/Animal/Level` | **Server Only** | 100% immutable to clients after server creation/join. |
| **Combat Stats Baseline** | `p1Upgrades`, `p2Upgrades`, `p1MaxHp`, `p2MaxHp` | **Server Only** | Server-computed from `users/{uid}` & `catalog.ts`; guarantees client & `time_over` share exact `maxHp`. |
| **Round & Match State** | `status`, `roundNumber`, `p1RoundWins`, `p2RoundWins`, `countdownStartedAt`, `round2StartedAt`, `round3StartedAt`, `p1Ready`, `p2Ready`, `koClaims` | **Server Only** | 100% server clock & transaction controlled; clients cannot advance rounds or forge timeouts/wins. |
| **Settlement & Audit** | `winnerUid`, `finishReason`, `settledAt`, `settlementVersion`, `serverP1Coins`, `serverP2Coins`, `serverP1RankDelta`, `serverP2RankDelta` | **Server Only** | Client writes strictly `false`; double-guarded idempotency. |
| **Live Combat Relay** | `p1Seq`, `p1Action`, `p1X`, `p1Y`, `p1Hp`, `p1Super`, `p1LastSeenAt` *(and `p2*`)* | **Slot Owner Client Relay** *(with R2 constraints)* | `p*Super in 0..100` & `p*Seq >= cur` enforce **schema/ordering bounds ONLY — they do NOT verify hitboxes, damage math, or genuine Super gain**. Full simulation validation requires **R3**. |

---

## 6. Explicit Unsolvable R2 Issues Reserved for R3 (Cannot Be Safely Resolved Without R3)

The following **4 threats** remain fundamentally outside R2's stateless Cloud Functions + Firestore relay architecture and **require R3 (Cloud Run Stateful WebSocket Simulation)**:
1. **Frozen-HP / God-Mode Tampering:** A modified APK that refuses to decrement its own `p*Hp` keeps `p*Hp == p*MaxHp` legally under monotonic HP rules (`cur == req`).
2. **Arbitrary Super Meter (`p*Super = 100`), Teleport (`X/Y`), & Speed/Frame Cheating:** R2 rules verify `0..100` and arena `[0..1000]`, not whether hits or 20s passive regeneration earned the Super meter.
3. **Colluding Win-Trading Using Scripted `SELF_KO` Timing (`>= 4s`) Beneath Throttles:** Two colluding accounts below the hourly `pairCooldowns` threshold can run fake `4s+` fights without hitting real hitboxes.
4. **Offline `VS_AI` Outcome Integrity:** Local CPU battles cannot be observed by Firebase without streaming inputs/replays. *(Mitigated in R2 by isolating `VS_AI` from Ranked Elo and enforcing 25s cooldown + daily cap.)*

---

## 7. Finding 5 — Strict Separation of Gate A (Local) vs. Gate B (Cloud/External) Approvals

**Zero secrets, API keys, service accounts, or credentials will ever be requested in chat or committed to source control.**

| Prerequisite / Owner Decision | Gate A (Local Stage 1–3 Build & Tests) | Gate B (Stage 4–5 Cloud Deploy & App Check) | Notes |
|---|---|---|---|
| **Local Authorization (Create backup + `functions-animal-battle/` + R2 Rules + Android R2 code + Run local Emulator & Robolectric tests)** | **REQUIRED NOW** | Already satisfied | Zero GCP/billing/credentials needed; uses `ABO_FUNCTIONS_REGION = process.env.ABO_FUNCTIONS_REGION \|\| "asia-east1"` placeholder cleanly. |
| **Decision #6: Online Roster Stat Policy** *(Apply verified `animalUpgrades` stored immutably on match doc vs. 0-upgrade normalization in `ONLINE_RANKED`)* | **REQUIRED NOW** | Needed for final client/server parity | Directly affects `catalog.ts`, `matches` schema, `BattleViewModel`, and unit tests built in Stage 1–3. |
| **Decision #1: Blaze Billing & GCP Budget Alerts** | *Deferred* | **REQUIRED BEFORE STAGE 4** | Cannot deploy 2nd Gen Cloud Functions on Spark plan. |
| **Decision #2: `aboDeleteUserAccount` Shared Auth Policy** *(`admin.auth().deleteUser(uid)` project-wide vs. Animal Battle `DB_ID` wipe only protecting `com.sogo.chatandmeet`)* | *Default-safe stub testable locally; confirm before Stage 4* | **REQUIRED BEFORE STAGE 4** | Prevents unintended deletion of `com.sogo.chatandmeet` Auth users. |
| **Decision #3: Named DB GCP Region (`<DB_REGION>`)** | *Deferred* | **REQUIRED BEFORE STAGE 4** | Owner verifies region of `ai-studio-android-animalba-...` in Console / `gcloud` and sets deploy region before `firebase deploy`. |
| **Decision #4: External Deployment & Play Integrity SHA-256 Setup** | *Deferred* | **REQUIRED BEFORE STAGE 4/5** | Container lacks `gcloud`/`firebase login`; owner deploys via authenticated CLI/CI and registers Play Integrity SHA-256s in Console. |
| **Decision #5: Canary (`enforceAppCheck: false`) -> Cutover (`enforceAppCheck: true` + R2 Rules) Sign-Off** | *Deferred* | **REQUIRED AT STAGE 4 -> 5** | Protects live users & sibling `com.sogo.chatandmeet`. |

---

## 8. Revised Implementation Order, Rollback Requirements, & Final Pre-Gate Checklist

### 8.1 Revised Implementation Order
1. **Gate A Sign-Off + Decision #6:** Receive owner approval for local build + online stat policy.
2. **Pre-R2 Backup:** Copy all 15 target files into `.build-outputs/backup_pre_r2/` and lock `.build-outputs/backup_pre_r2/SHA256SUMS.txt`.
3. **Stage 1 — `functions-animal-battle/` (Node 22 + TS):**
   - Implement `DB_ID`-scoped `firebase.ts`, `catalog.ts`, `profile.ts`, `economy.ts`, `matchmaking.ts` (`aboFindOrCreatePublicMatch` w/ `(status, mode, updatedAt DESC)` query + `aboCancelWaitingMatch`), `rooms.ts`, `matchLifecycle.ts` (no `aboAdvanceRound`, `305s` R1 / `303.05s` R2–R3 clocks, dual KO attestation + `disputed`), `settlement.ts` (Pure Tied Round `+0/+0` table, R3 `draw`, WinnerQueue `presence` guard, `aboOnMatchUpdatedFallback`), `anticheat.ts`, `accountDeletion.ts`.
   - Run all unit tests (including all 24 scoring-table cases) + local Functions/Firestore Emulator integration & adversarial tests (`100%` pass).
4. **Stage 2 — R2 `firestore.rules`, `firestore.indexes.json`, & `firestore.test.js`:**
   - Lock client writes, enforce `p*Seq >= cur` across all rounds & monotonic `p*Hp <= cur.p*Hp && <= p*MaxHp`, add `(status ASC, mode ASC, updatedAt DESC)` and `(memberUids CONTAINS, status ASC)` indexes, pass all adversarial tests with `0` expression/access warnings.
5. **Stage 3 — Android Client & Robolectric Verification:**
   - Update Gradle BoM `35.1.0` (`firebase-functions`, `firebase-appcheck-playintegrity`, `debugImplementation(firebase-appcheck-debug)`), `MainActivity.kt` App Check, `AuthManager.kt` `reauthenticateGoogleForDeletion()`, `GameModels.kt`, `BattleEngine.kt` (`applyAuthoritativeMatchFinish` `draw` UI + `createResumedOnlineBattle`), `GameRepository.kt`, `GameViewModel.kt`, `BattleViewModel.kt` (`p*Upgrades`, `3.05s` R2/R3 clock, `draw` handling, stripped slot sync), `LeaderboardAndProfileScreen.kt` (Delete Account modal).
   - Run `./gradlew :app:testDebugUnitTest` + `compile_applet` (`100%` pass).
6. **Gate B Sign-Off + External Prerequisites (Owner):** Decisions #1–#5 (`Blaze`, Auth deletion scope, `<DB_REGION>`, deploy credentials, Play Integrity SHA-256).
7. **Stage 4 — Canary Rollout (Owner-Executed):** Deploy `firestore.indexes.json` (wait `READY`), deploy `functions:animal-battle` with `enforceAppCheck: false`, release R2 APK, verify `>= 98%` verified App Check tokens over 48h.
8. **Stage 5 — Security Enforcement Cutover (Owner-Executed):** Deploy R2 strict `firestore.rules`, enable `enforceAppCheck: true` (+ `consumeAppCheckToken: true` on high-abuse callables) on `animal-battle` Functions ONLY; audit `com.sogo.chatandmeet` before ever considering project-wide Firestore App Check.

### 8.2 Rollback Requirements
- **Zero-Downtime Rule:** Never deploy R2 locking `firestore.rules` before R2 Functions + R2 APK are live (R1 rules permit Admin SDK writes safely during Stage 4).
- **Instant Functions Rollback:** Cloud Run traffic shift (`gcloud run services update-traffic`) or `firebase deploy --only functions:animal-battle` from prior git commit.
- **Instant Rules Rollback:** Restore R1 Final Patch `firestore.rules` (`eb2bf555...` in `.build-outputs/backup_pre_r2/`) via CLI or Firebase Console Rules History.
- **Instant App Check Rollback:** Disable `enforceAppCheck` (`false`) / Firebase Console enforcement without requiring an emergency APK release.
- **Post-Index Cleanup Note:** Retain R1 index `(status ASC, mode ASC)` during Stage 4 rollout and prune only after all R1 clients are retired.

---

**PHASE 3B R2 STEP 5 FINAL TECHNICAL CORRECTIONS COMPLETE — STOPPING HERE. AWAITING REVIEW AND EXPLICIT OWNER AUTHORIZATION FOR GATE A (DECISION #6 + LOCAL STAGE 1–3 IMPLEMENTATION).**
