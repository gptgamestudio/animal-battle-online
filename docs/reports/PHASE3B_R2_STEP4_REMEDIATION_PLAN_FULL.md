# ANIMAL BATTLE ONLINE — PHASE 3B R2 STEP 4: TARGETED REMEDIATION PLAN

**Remediation Plan Date (UTC):** 2026-12-16T10:35:00Z  
**Status:** **STRICT READ-ONLY REMEDIATION PLAN (NO SOURCE CODE, FIRESTORE RULES, ANDROID CODE, BILLING, OR FIREBASE/GCP RESOURCES MODIFIED)**  
**Supersedes Gaps Identified In:**
- `.build-outputs/phase3b/PHASE3B_R2_STEP2_IMPLEMENTATION_PLAN.md`
- `.build-outputs/phase3b/PHASE3B_R2_STEP3_INDEPENDENT_PLAN_REVIEW.md`

---

## Executive Summary

This remediation plan resolves every **FAIL** (`Areas #3, #4, #7`), **CRITICAL/HIGH/MEDIUM** targeted correction (`Areas #1, #2, #5, #6, #8, #9`), and **BLOCKED** governance boundary (`Areas #10, #12`) identified in the independent Step 3 review.

### Non-Negotiable Architecture & Isolation Mandates
1. **Strict Multi-App Isolation:** All code, Cloud Functions (`codebase: "animal-battle"`, camelCase `abo*` exports), composite indexes, Firestore rules, and App Check enforcement target **exclusively** Animal Battle Online (`com.aistudio.animalbattle.kxmpzq`) and named Firestore database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`. Nothing touches sibling package `com.sogo.chatandmeet` or `(default)` database.
2. **Zero Untrusted Client Authority:** Clients never dictate `winnerUid`, round advancement, timestamps, `maxHp`, HP increases, `coinsEarned`, `xpEarned`, `level`, or `rankPoints`.
3. **R2 vs. R3 Boundary Preserved:** R2 moves economy, matchmaking, private rooms, round transitions, 300s round clocks, disconnect/forfeit arbitration, settlement, and account deletion to 2nd Gen Cloud Functions + Play Integrity App Check. Live 60Hz `BattleEngine` hitbox physics & input simulation remain on Cloud Run WebSockets for **R3**.

---

## 1. Area #3 Remediation — Server-Only Round Transitions, 3.05s Banner Alignment, & Idempotent Settlement

### 1.1 Elimination of Standalone `aboAdvanceRound` Callable
- **Vulnerability Fixed:** `aboAdvanceRound` must **NEVER** exist as a client-callable HTTPS endpoint. A modified client could invoke it directly to increment `roundNumber` (`1 -> 2 -> 3`) and restore `p1Hp`/`p2Hp` to full at any moment.
- **Remediation Design:** Replace `aboAdvanceRound` with a private, unexported server transaction helper **`transitionRoundOrSettleTx(tx, matchRef, roundWinnerSlot, reason, nowMs)`** callable **ONLY** by:
  1. `aboReportRoundKo` (once dual-sided attestation or verified `SELF_KO` + `>= 4_000ms` fight duration passes), OR
  2. `aboClaimTimeOver` (once trusted server round clock expires).

### 1.2 Exact 3.05-Second Round 2/3 Transition & 300-Second Round Timer Ownership
Verified from `BattleEngine.kt`:
- **Round 1 (`BattleEngine.kt:118–134, 30`):** Synchronized `COUNTDOWN` (`5.0s`, `5000ms`) precedes `FIGHTING` (`300.0s`, `300_000ms`). Total server elapsed floor from `countdownStartedAt` = **`305_000ms`**.
- **Rounds 2 & 3 (`BattleEngine.kt:227–263, 530`):** Ending Round 1 or 2 enters `BattlePhase.ROUND_KO` for **`1.9s`** (`BattleEngine.kt:530`), then `resetForNextRound()` enters `BattlePhase.ROUND_INTRO` for **`1.15s`** (`BattleEngine.kt:256`) before `FIGHTING` unlocks movement/attacks and starts decrementing `roundTimerSec = 300f` (`ROUND_DURATION_SEC`). Total inter-round lock = **`1.9s + 1.15s = 3.05s` (`3_050ms`)**, NOT `2.5s`.

| Round | Server Anchor Field (Written Only by Server) | Inter-Round Lock Offset | Server `aboClaimTimeOver` Validity Threshold | Client `BattleViewModel` Sync Formula |
|---|---|---|---|---|
| **Round 1** | `countdownStartedAt` *(unify; drop redundant `round1StartedAt`)* | `5_000ms` (`COUNTDOWN` `1..5`) | `serverNowMs - countdownStartedAtMs >= 305_000L` | `roundTimerSec = (300f - ((serverNowMs - countdownStartedAtMs - 5000L) / 1000f)).coerceIn(0f, 300f)` |
| **Round 2** | `round2StartedAt = FieldValue.serverTimestamp()` (stamped inside `transitionRoundOrSettleTx`) | `3_050ms` (`ROUND_KO` `1.9s` + `ROUND_INTRO` `1.15s`) | `serverNowMs - round2StartedAtMs >= 303_050L` | Client starts Round 2 fight countdown at `round2StartedAtMs + 3_050L`; `roundTimerSec` tracks `(300f - elapsedFightSec)` |
| **Round 3** | `round3StartedAt = FieldValue.serverTimestamp()` (stamped inside `transitionRoundOrSettleTx`) | `3_050ms` (`ROUND_KO` `1.9s` + `ROUND_INTRO` `1.15s`) | `serverNowMs - round3StartedAtMs >= 303_050L` | Client starts Round 3 fight countdown at `round3StartedAtMs + 3_050L`; `roundTimerSec` tracks `(300f - elapsedFightSec)` |

*Note on Reconnect / Latency Slack:* Allow a deterministic `0ms` early tolerance on the server (`>= 305_000L` for Round 1, `>= 303_050L` for Round 2/3) so no player can ever claim `time_over` early; if a client calls `aboClaimTimeOver` `< 1.5s` early due to minor local frame drift, return `{ status: 'timer_pending', remainingMs }` without erroring so `BattleViewModel` retries cleanly once `remainingMs` elapses.

### 1.3 Round Boundaries, Double-KO / Exact Tie (`2-2` Prevention), Idempotency, & Settlement Concurrency
1. **Round Winner & `2-2` Prevention (`BattleEngine.kt:493–497, 513–514`):**
   - `BattleEngine` offline mode increments both players' `RoundWins` on Double-KO or exact HP% tie, which could produce `2-2` at `1-1`.
   - **Server Invariant in `transitionRoundOrSettleTx`:**
     - **Single-winner round:** Winner increments `RoundWins += 1`. If `newRoundWins >= 2`, transition to `status = 'finished'` and invoke `settleMatchTransaction` immediately. Else advance `roundNumber += 1` (`1->2` or `2->3`), reset `p1Hp = p1MaxHp`, `p2Hp = p2MaxHp`, clear `koClaims`, stamp `round{2|3}StartedAt`.
     - **Double-KO or Exact `p1Hp/p1MaxHp == p2Hp/p2MaxHp` Tie in Online Rounds 1 or 2:** If `roundNumber < 3` and score is `0-0` -> `1-1` (`roundNumber -> 2`). If score was `1-0` or `0-1` -> **Round Draw (neither player gains a match-clinching tie-to-2 point if opponent would hit 2 simultaneously; only award 1 point if `<1`, OR leave score unchanged and advance `roundNumber += 1`)**.
     - **Double-KO or Exact Tie at `roundNumber == 3` (`1-1` or `2-2` Impossible):** Terminate match deterministically with `finishReason = 'draw'` (preserving `p1RoundWins == p2RoundWins`), **`winnerUid = null`, `rankDelta = 0`**, and symmetric participation coins/XP (`ONLINE_RANKED: 75 C / 75 XP`, `ONLINE_CASUAL: 55 C / 55 XP`, `PRIVATE_ROOM: 40 C / 40 XP`) — guaranteeing `p*RoundWins` never reaches `2-2` and Elo never inflates.
2. **Dual KO Attestation & `roundEpoch` Replay Lock:**
   - Track `roundEpoch` (equals `roundNumber`, `1..3`) inside `koClaims`. Claims submitted for a stale `roundNumber != match.roundNumber` are idempotent no-ops returning current match state (prevents duplicate increment when both players click KO simultaneously!).
3. **Single Authoritative Settlement Path (Eliminating Contention):**
   - **Primary Path:** All terminal callables (`aboForfeitMatch`, `aboClaimOpponentDisconnect`, `aboClaimTimeOver`, `aboReportRoundKo` when clinching Round 2/3, and `aboDeleteUserAccount` forfeiting an active match) execute **`settleMatchTransaction` synchronously** inside the same transaction or immediately in sequence.
   - **Fallback Trigger (`aboOnMatchUpdatedFallback`):** `onDocumentUpdated` on `matches/{matchId}` in `DB_ID` triggers **ONLY** if `after.status == 'finished' && after.settledAt == null && before.status != 'finished'`. Because synchronous settlement stamps `settledAt` in the initial write, `aboOnMatchUpdatedFallback` returns immediately without starting a competing transaction!
   - **Idempotency Double-Lock:** `settleMatchTransaction` requires `match.settledAt == null` **AND** verifies `!tx.get(users/{p1}/battles/${matchId}).exists && !tx.get(users/{p2}/battles/${matchId}).exists`.
   - **Winner-Queue `presence` Race Protection:** `settleMatchTransaction` reads `presence/{p1Uid}` and `presence/{p2Uid}` **before writes** and clears `status = "online", currentMatchId = null` **ONLY IF `presence.currentMatchId == matchId`**, never clobbering a winner who has already re-entered `aboFindOrCreatePublicMatch`.

---

## 2. Area #4 Remediation — Monotonic HP Validation, Authoritative Online `maxHp`, & Anti-Tamper Enforcement

### 2.1 Verified Audit of Legitimate HP Restoration in `BattleEngine.kt`
A full codebase search (`BattleEngine.kt:457–482, 1354–1363`) confirms:
- **Zero mid-round healing exists in `VS_AI`, `ONLINE_RANKED`, `ONLINE_CASUAL`, or `PRIVATE_ROOM`.** The only in-round HP recovery (`BattleEngine.kt:459–467`) is strictly gated on `if (s.mode == GameMode.TRAINING)` (an offline-only mode with zero Firestore match docs).
- **The ONLY legitimate HP restoration in online modes** occurs during `resetForNextRound()` (`BattleEngine.kt:1354–1363`) when advancing from Round 1 -> 2 or Round 2 -> 3 — which in R2 is performed **exclusively by the server** (`transitionRoundOrSettleTx`), setting `p1Hp = match.p1MaxHp` and `p2Hp = match.p2MaxHp` alongside `roundNumber += 1`.
- **Conclusion:** There are **NO mid-round client healing exceptions** during an online round (`req.roundNumber == cur.roundNumber`).

### 2.2 Resolution of the Online `maxHp` Mismatch (`BattleViewModel.kt:190–191` vs. `GameRepository.kt:540`)
- **Verified Discrepancy:** `GameModels.kt:148` defines `maxHp = spec.baseHp + upgrades.hpLevel * 85` (range: Black Panther base `920` up to Hippopotamus Lv 10 `1360 + 850 = 2210`). Every online match create/join call in `GameRepository.kt` (`L488, 540, 613, 698, 811`) writes **upgraded `maxHp`**, whereas `BattleViewModel.kt:190–191` constructs `FighterComputedStats(AnimalCatalog.byId(animal), AnimalUpgradeLevels())` (**0 upgrades, base HP only**).
- **Authoritative Server Fix (Zero Divergence):**
  1. Keep `AnimalCatalog` base HP + `upgrades.hpLevel * 85` (`hpLevel in 0..10`) as the canonical character HP formula (`GameModels.kt:148, 155–349`), preserving player progression invested in `FighterSelectScreen` upgrades (while keeping competitive balance configurable per queue if normalized Ranked is later opted in via Decision #6).
  2. When server Functions create or join ANY online match (`aboFindOrCreatePublicMatch`, `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboRespondToChallengeInvite`), the server reads `users/{player1Uid}` / `users/{player2Uid}` in `DB_ID`, computes exact verified stats from `catalog.ts`, and writes immutable server-owned fields onto `matches/{matchId}`:
     - `p1Upgrades: { hp, atk, def, spd }`, `p1MaxHp: number` (`920..2210`)
     - `p2Upgrades: { hp, atk, def, spd }`, `p2MaxHp: number` (`920..2210`)
     - `p1Hp = p1MaxHp`, `p2Hp = p2MaxHp`
  3. **`BattleViewModel.kt:188–192` Update:** Read `match.p1Upgrades` / `match.p2Upgrades` (falling back to `AnimalUpgradeLevels()` only if absent) so local `BattleEngine` starts with the **exact same `p1MaxHp` / `p2MaxHp`** stored on `matches/{matchId}`.
  4. **`aboClaimTimeOver` Server Math:** Computes `p1Pct = clamp(match.p1Hp, 0, match.p1MaxHp) / match.p1MaxHp` vs `p2Pct = clamp(match.p2Hp, 0, match.p2MaxHp) / match.p2MaxHp`, guaranteeing 100% client-server percentage parity.

### 2.3 Target R2 `firestore.rules` HP, Slot, & Presence Lockouts
In `/matches/{matchId}` active updates (`cur.status == 'active'`):
- **Allowed keys for P1 ONLY:** `['p1Seq', 'p1Action', 'p1X', 'p1Y', 'p1Hp', 'p1Super', 'p1LastSeenAt', 'updatedAt']` (and matching `p2*` ONLY for P2).
- **Immutable server fields (client write FORBIDDEN):** `status`, `winnerUid`, `finishReason`, `roundNumber`, `p1RoundWins`, `p2RoundWins`, `countdownStartedAt`, `round2StartedAt`, `round3StartedAt`, `p1Ready`, `p2Ready`, `p1MaxHp`, `p2MaxHp`, `p1Upgrades`, `p2Upgrades`, `settledAt`.
- **Monotonic & Bounded Combat Slot Rules:**
  - `req.roundNumber == cur.roundNumber` (enforced since `roundNumber` is not in `affectedKeys()`)
  - `req.p1Hp is int && req.p1Hp >= 0 && req.p1Hp <= cur.p1MaxHp && req.p1Hp <= cur.p1Hp` *(strict monotonic non-increasing within round; `p2Hp` analogously for P2)*
  - `req.p1Seq is int && req.p1Seq >= cur.p1Seq` *(monotonic sequence)*
  - `req.p1Super is int && req.p1Super >= 0 && req.p1Super <= 100`
  - `req.p1LastSeenAt == request.time && req.updatedAt == request.time`
- **Presence Spoofing Lockout (`/presence/{userId}`):**
  - Client `create` disallowed (`aboEnsureProfile` creates it).
  - Client `update` restricted ONLY to `['status', 'lobbyVisible', 'updatedAt']`, requiring `incoming().status in ['online', 'offline']`, `incoming().lobbyVisible == (incoming().status == 'online')`, `existing().status != 'in_battle'` (unless referenced `matches/{existing().currentMatchId}` is missing/`finished`/`abandoned`), and `incoming().updatedAt == request.time`. **`rankPoints`, `level`, `animalId`, `displayName`, `in_battle`, and `currentMatchId` are 100% server-written.**

### 2.4 Required Adversarial HP & Combat Tests (`firestore.test.js` + `functions-animal-battle/test/`)
1. **Mid-round HP increase rejected:** P1 has `p1Hp: 700` -> attempts update `p1Hp: 701` or `p1MaxHp` -> **`PERMISSION_DENIED`**.
2. **Above-`maxHp` rejected:** Lion (`p1MaxHp: 1050`) attempts `p1Hp: 1051` (even though global catalog ceiling is `2210`) -> **`PERMISSION_DENIED`**.
3. **Negative / float / string HP rejected:** `p1Hp: -1`, `p1Hp: 500.5`, `p1Hp: "1050"` -> **`PERMISSION_DENIED`**.
4. **Cross-slot tampering rejected:** P1 attempts to write `p2Hp: 0` -> **`PERMISSION_DENIED`**.
5. **Server-locked field tampering rejected:** P1 attempts to write `p1MaxHp: 2210`, `roundNumber: 2`, `p1RoundWins: 2`, `winnerUid`, `finishReason`, `status: 'finished'` -> **`PERMISSION_DENIED`**.
6. **Monotonic `Seq` regression rejected:** `p1Seq: 40` when `cur.p1Seq == 50` -> **`PERMISSION_DENIED`**.
7. **Boundary accepts:** `p1Hp: 0` (from `50`), `p1Hp == cur.p1Hp` (unchanged action sync), and server transaction resetting `p1Hp -> p1MaxHp` when `roundNumber: 1 -> 2` **all succeed**.
8. **Client fake KO/timeout/rewards rejected:** Calling `aboReportRoundKo` `< 4000ms` into round fails; sending extra `{ winnerUid, coinsEarned }` payload fields is ignored/rejected; uncorroborated `OPPONENT_KO_CLAIMED` while opponent is active yields `disputed` (`0` rewards), never awarding a free win.

---

## 3. Area #7 Remediation — Complete `aboFindOrCreatePublicMatch` Design & R2 Rules Lockouts

### 3.1 Backend Callables: `aboFindOrCreatePublicMatch` & `aboCancelWaitingMatch`
Added explicitly to `functions-animal-battle/src/modules/matchmaking.ts` and exported in `src/index.ts`:

1. **`aboFindOrCreatePublicMatch({ mode, stage, excludeMatchId? })`:**
   - **Authentication & Input Validation:** Requires valid `request.auth.uid`; validates `mode in ['ranked', 'casual']` (rejects `'private'`, preventing private/public queue leakage), `stage in VALID_STAGES`, optional `excludeMatchId` valid ID.
   - **Duplicate-Request & Eligibility Protection:**
     - Reads `presence/{uid}` & `users/{uid}` in `DB_ID`.
     - If `presence/{uid}.status == 'in_battle'` and `currentMatchId` points to an `active` match -> rejects (`FAILED_PRECONDITION: "ALREADY_IN_ACTIVE_MATCH"`, instructing client to resume via `aboGetActiveMatch`).
     - Enforces `/rateLimits/{uid}` queue-join burst limit (e.g., max `6` queue requests per `60s`) and rejects if caller already owns an active `waiting` match that hasn't been cancelled (unless stale `> 120s`, or auto-abandons caller's own prior `waiting` rooms/matches cleanly before queueing).
   - **Private-Room Isolation:** Queries ONLY `matches` where `status == 'waiting' AND mode == wireMode` (`wireMode in ['ranked', 'casual']`, **never `'private'`**), matching composite index `(status ASC, mode ASC)` in `firestore.indexes.json`, excluding `excludeMatchId`, `player1Uid == uid`, and expired docs (`updatedAt < now - 120_000ms`), and for `'ranked'`, preferring Elo-band candidates (`|p1Rank - callerRank| <= 250` before wider fallback).
   - **Transactional Join or Create:**
     - If candidate found: inside `db.runTransaction()`, re-verify `live.status == 'waiting'`, `live.mode == wireMode`, `live.memberUids.length == 1`, `live.player1Uid != uid`, and `p2Presence.status != 'in_battle'` (unless stale). Compute `p2Upgrades` + `p2MaxHp` from `users/{uid}`, atomically set `player2Uid`, `player2Name`, `player2Animal`, `player2Level`, `p2Upgrades`, `p2MaxHp`, `p2Hp = p2MaxHp`, `memberUids = [live.player1Uid, uid]`, `status = 'active'`, `p2Ready = false`, `p2LastSeenAt = serverTimestamp()`, and set caller `presence/{uid}` -> `{ status: 'in_battle', lobbyVisible: true, currentMatchId: candidate.id }`.
     - If no candidate found: atomically create `matches/{autoId}` (`status: 'waiting'`, `mode: wireMode`, `roundNumber: 1`, `p1RoundWins: 0`, `p2RoundWins: 0`, server-computed `p1Upgrades`, `p1MaxHp`, `p1Hp = p1MaxHp`, `memberUids: [uid]`) and update caller `presence/{uid}` -> `{ status: 'in_battle', lobbyVisible: true, currentMatchId: docRef.id }`.
2. **`aboCancelWaitingMatch({ matchId? })`:**
   - Transactionally verifies caller owns a `waiting` match (`player1Uid == uid && status == 'waiting' && memberUids.length == 1`), sets `status = 'abandoned'`, deletes `/privateRoomLookup` hash if `mode == 'private'`, and resets caller `presence/{uid}` -> `{ status: 'online', lobbyVisible: true, currentMatchId: null }` (only if `currentMatchId == matchId`).

### 3.2 Complete Target R2 `firestore.rules` Permission Matrix
| Collection Path | `get` | `list` | `create` | `update` | `delete` |
|---|---|---|---|---|---|
| `/users/{uid}` | Owner (`auth.uid == uid`) | Owner | **`false`** (`aboEnsureProfile`) | **`false`** (`aboUpdateProfileCustomization` / economy callables) | **`false`** (`aboDeleteUserAccount`) |
| `/users/{uid}/battles/{battleId}` | Owner | Owner | **`false`** | **`false`** | **`false`** |
| `/leaderboard/{uid}` | Signed-in | Signed-in (`rankPoints >= 0`) | **`false`** | **`false`** | **`false`** |
| `/presence/{uid}` | Signed-in (`lobbyVisible` or owner) | Signed-in (`lobbyVisible`) | **`false`** (`aboEnsureProfile`) | Owner ONLY for `['status', 'lobbyVisible', 'updatedAt']` when `status in ['online','offline']` & not locked in active match | **`false`** |
| `/invites/{inviteId}` | `fromUid` or `toUid` | `fromUid` or `toUid` | **`false`** (`aboSendChallengeInvite`) | **`false`** (`aboRespondToChallengeInvite`) | `fromUid` or `toUid` |
| `/matches/{matchId}` | `auth.uid in memberUids` ONLY *(or `waiting` & `mode in ['ranked','casual']`)* — **zero private room `get()`** | `auth.uid in memberUids` ONLY | **`false`** *(moved to `aboFindOrCreatePublicMatch` & `aboCreatePrivateRoom`)* | **`active` P1/P2 own-slot fields ONLY** (`p*Seq` >= cur, `p*Hp <= cur.p*Hp && <= p*MaxHp`, `p*Super 0..100`, `p*LastSeenAt == request.time`, `updatedAt == request.time`). **No status/round/winner/maxHp writes.** | **`false`** |
| `/privateRoomLookup/{hash}` | **`false`** | **`false`** | **`false`** | **`false`** | **`false`** |
| `/rateLimits/{uid}` | **`false`** | **`false`** | **`false`** | **`false`** | **`false`** |
| `/pairCooldowns/{pairId}` | **`false`** | **`false`** | **`false`** | **`false`** | **`false`** |
| `/anticheatFlags/{flagId}` | **`false`** | **`false`** | **`false`** | **`false`** | **`false`** |

### 3.3 Android Client Matchmaking Integration & Failure Handling
- **`GameRepository.kt`:**
  - `findOrCreateMatchmaking(profile, mode, stage, excludeMatchId)` -> calls `aboFindOrCreatePublicMatch`, returning `Result<Pair<OnlineMatch, Boolean>>` (preserving existing signature used by `GameViewModel`). On `FAILED_PRECONDITION ("ALREADY_IN_ACTIVE_MATCH")`, triggers `aboGetActiveMatch` recovery banner / reconnect.
  - `abandonWaitingMatch(matchId, profile)` & `abandonStaleWaitingMatches(uid)` -> calls `aboCancelWaitingMatch(matchId)` instead of client Firestore `.update()`.
  - `markPlayerReadyAndStartCountdown`, `pushHeartbeat`, `claimTimeOver`, `claimDisconnect`, `forfeitMatch`, `reportRoundKo` -> all non-slot actions routed to `abo*` callables with typed `FirebaseFunctionsException` mapping (`RESOURCE_EXHAUSTED` -> `"Please wait before queueing again"`, `UNAVAILABLE` -> exponential backoff retry prompt, `FAILED_PRECONDITION` -> state sync refresh).
- **`GameViewModel.kt`:**
  - Keeps `inFlightMatchmaking` debounce mutex, `watchMatch(match.id)` snapshot listener, and `WinnerQueueState` auto-requeue using `excludeMatchId = onlineMatchId` identically.

---

## 4. Resolution of All Other Targeted Corrections (Review Areas #1, #2, #5, #6, #8, #9)

| Review Ref | Remediation Applied |
|---|---|
| **Area #1 (`revokeRefreshTokens` & Naming)** | Removed `admin.auth().revokeRefreshTokens(uid)` from Option B of `aboDeleteUserAccount` so sibling `com.sogo.chatandmeet` sessions are never forcibly signed out. Standardized **every** Cloud Function export to **camelCase `abo*`** (`aboEnsureProfile`, `aboOnMatchUpdatedFallback`, etc.) across `functions-animal-battle/src/index.ts`, `firebase.json`, and `GameRepository.kt`. |
| **Area #2 (Named DB & Emulator)** | All emulator tests (`firestore.test.js` + `functions-animal-battle/test/emulator`) will explicitly configure `databaseId = "ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462"` and test `getFirestore(app, DB_ID)` read/write/trigger behavior. |
| **Area #5 (`firebase.json` Schema)** | Remove redundant `"runtime"` inside `firebase.json` `functions[]` if using `"engines": { "node": "22" }` in `functions-animal-battle/package.json` (`firebase.json` defines `source`, `codebase: "animal-battle"`, `ignore`). |
| **Area #6 (QA / Emulator App Check)** | Document Firebase Console -> App Check -> *Manage debug tokens* procedure so QA / Android Studio Emulator builds generate & whitelist a debug token during `AC-3` enforcement without modifying release `PlayIntegrityAppCheckProviderFactory`. |
| **Area #8 (`pairCooldowns`, PII, Re-Auth)** | 1. Store `uids: [minUid, maxUid]` and `expireAt` TTL on `/pairCooldowns/{pairId}` so `aboDeleteUserAccount` queries `where('uids', 'array-contains', uid)` cleanly.<br>2. When deleting `users/{uid}`, batch-anonymize caller's `player*Name` on retained historical `matches` to `"Deleted Fighter"` and disclose historical battle log retention.<br>3. `AuthManager.kt` implements explicit `reauthenticateGoogleForDeletion()` using `user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()` followed by `user.getIdToken(true).await()` so `auth_time` is refreshed before `aboDeleteUserAccount`. |
| **Area #9 (`BattleEngine` & Test Scope)** | Clarify that `BattleEngine.kt` adds **zero gameplay/physics changes** while exposing one pure factory `createResumedOnlineBattle(...)` (used by `BattleViewModel.resumeOnlineBattle`), and add explicit tests for Double-KO `draw` settlement, WinnerQueue `presence.currentMatchId` race, and named-DB emulator routing. |

---

## 5. Separation of Local Work vs. External Cloud/Owner Blockers (Areas #10 & #12)

**Zero secrets, keys, service account JSONs, or personal tokens will ever be requested in chat or written into version control.**

### Track A — Local-Only Implementation & Verification (No Billing, IAM, or Region Needed)
Once you authorize **Stage 1–3 Local Implementation**, the following can be built and verified 100% locally against the Firebase Local Emulator Suite & Robolectric JVM tests:
1. Backup creation (`.build-outputs/backup_pre_r2/` + `SHA256SUMS.txt`).
2. `functions-animal-battle/` TypeScript Node 22 codebase (`abo*` callables, `catalog.ts`, `settleMatchTransaction`, unit tests, emulator tests) using an explicit config constant (`REGION = process.env.ABO_FUNCTIONS_REGION || "asia-east1"` parameterized cleanly prior to deploy).
3. Target R2 `firestore.rules`, `firestore.indexes.json`, and adversarial `firestore.test.js` updates.
4. Android Gradle, `MainActivity.kt` App Check, `AuthManager.kt` re-auth, `GameRepository.kt`, `GameViewModel.kt`, `BattleViewModel.kt` (including server-verified `p*Upgrades`/`p*MaxHp` & `3.05s` Round 2/3 sync), `LeaderboardAndProfileScreen.kt` Delete Account UI, and Robolectric unit tests (`./gradlew :app:testDebugUnitTest`, `compile_applet`).

### Track B — External Owner Prerequisites (Blocked Until Executed by Project Owner)
1. **Owner Decision #1 — Blaze Billing & Budget Alerts:** Owner upgrades `gen-lang-client-0431487205` (`492343241434`) to Blaze in Firebase Console and configures GCP Billing Budgets/Alerts.
2. **Owner Decision #2 — Shared Firebase Auth Account Deletion Scope:** Owner decides whether `aboDeleteUserAccount` should call `admin.auth().deleteUser(uid)` project-wide (affecting `com.sogo.chatandmeet` if user shares the same Google account) OR wipe Animal Battle `DB_ID` only without deleting project-wide Auth.
3. **Owner Decision #3 — Named Database GCP Region:** Owner inspects Firebase Console -> Firestore -> Settings (or `gcloud firestore databases describe --database="ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462"`) and supplies the region string (`e.g., nam5 / us-central1 / asia-east1`) so `ABO_FUNCTIONS_REGION` & Android `Firebase.functions(region)` match.
4. **Owner Decision #4 — Deployment Execution & Play Console App Check:** Because this container has no `gcloud`, no authorized `firebase login`, and AI Studio `fax` RPC cannot deploy Functions/Indexes/App Check, owner (or owner-managed CI/CD with IAM roles `Cloud Functions Developer`, `Firebase Rules Admin`, `Datastore Index Admin`, `Artifact Registry Writer`, `Service Account User`, `Firebase App Check Admin`) executes `firebase deploy` and registers Play App Signing + Upload SHA-256 certificates in Play Console / Firebase App Check.
5. **Owner Decision #5 — Phased Authorization Gate:** Confirm **Gate A** (Stage 1–3 local build & emulator/unit verification) vs **Gate B** (Stage 4–5 live deployment & App Check cutover).
6. **Owner Decision #6 — Online Roster Stat Policy:** Confirm default plan recommendation: **Apply user's verified `animalUpgrades` server-side in online battles** (stored immutably on `matches/{matchId}` as `p1Upgrades`/`p1MaxHp` and `p2Upgrades`/`p2MaxHp`, fixing `BattleViewModel.kt:190–191` to match `GameRepository.kt`), OR normalize online `ONLINE_RANKED` specifically to `0` upgrades while keeping upgrades in `ONLINE_CASUAL`/`PRIVATE_ROOM`/`VS_AI`.

---

## 6. Revised File Inventory & Pre-Implementation Backup Strategy

### 6.1 Pre-Implementation Backup Strategy (`.build-outputs/backup_pre_r2/`)
Before editing any file, archive exact pre-R2 copies and lock `SHA256SUMS.txt` (`sha256sum -c`) covering all 14 existing modified targets:
- `firebase.json`, `firestore.rules`, `firestore.indexes.json`, `firestore.test.js`
- `gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/src/main/res/values/strings.xml`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/data/AuthManager.kt`, `app/src/main/java/com/example/data/GameRepository.kt`
- `app/src/main/java/com/example/model/GameModels.kt`
- `app/src/main/java/com/example/battle/BattleEngine.kt`
- `app/src/main/java/com/example/viewmodel/GameViewModel.kt`, `app/src/main/java/com/example/viewmodel/BattleViewModel.kt`
- `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt`

### 6.2 Complete Revised File Inventory
| File / Directory | Action | Remediation Scope |
|---|---|---|
| `firebase.json` | Modify | Register `"functions": [{ "source": "functions-animal-battle", "codebase": "animal-battle", "ignore": [...] }]` + `"functions"`/`"auth"` emulators alongside `"firestore"` (`8085`) |
| `firestore.indexes.json` | Modify | Keep `matches (status ASC, mode ASC)`; add `invites (fromUid ASC)`, `invites (toUid ASC)`, `matches (memberUids CONTAINS, status ASC)` |
| `firestore.rules` | Modify | Complete R2 write lockout (`users`, `battles`, `leaderboard`, `invites create/update`, `matches create/delete/status/round/winner/maxHp`, `presence rank/level/in_battle`), strict monotonic `p*Hp <= cur.p*Hp && <= p*MaxHp`, default-deny private collections |
| `firestore.test.js` | Modify | Add all 8 Area #4 adversarial HP/slot tests + R2 lockout regressions (`databaseId` aware) |
| `functions-animal-battle/**` | **Create** | `package.json` (`engines.node = "22"`), `tsconfig.json`, `src/index.ts` (all `abo*` 2nd Gen functions), `src/config/firebase.ts` (`DB_ID` enforced), `src/config/catalog.ts`, `src/modules/profile.ts`, `economy.ts`, `matchmaking.ts` (`aboFindOrCreatePublicMatch`, `aboCancelWaitingMatch`), `rooms.ts`, `matchLifecycle.ts` (no `aboAdvanceRound`, includes `aboReportRoundKo`, `aboClaimTimeOver`, `aboClaimOpponentDisconnect`, `aboForfeitMatch`, `aboMarkPlayerReady`, `aboHeartbeat`, `aboGetActiveMatch`), `settlement.ts`, `anticheat.ts`, `accountDeletion.ts`, `test/unit/*`, `test/emulator/*` |
| `gradle/libs.versions.toml` & `app/build.gradle.kts` | Modify | Keep `firebaseBom = "35.1.0"`; add `firebase-functions`, `firebase-appcheck-playintegrity`, `debugImplementation(firebase-appcheck-debug)` |
| `app/src/main/java/com/example/MainActivity.kt` | Modify | Initialize Play Integrity / Debug App Check synchronously before ViewModels (Robolectric-safe) |
| `app/src/main/java/com/example/data/AuthManager.kt` | Modify | Add `reauthenticateGoogleForDeletion()` (`user.reauthenticate(...)` + `getIdToken(true)`) |
| `app/src/main/java/com/example/model/GameModels.kt` | Modify | Add server-computed `p1Upgrades`/`p2Upgrades`, `p1MaxHp`/`p2MaxHp`, `round2StartedAt`/`round3StartedAt`, `settledAt` to `OnlineMatch` |
| `app/src/main/java/com/example/battle/BattleEngine.kt` | Modify *(minimal)* | Add `createResumedOnlineBattle(...)` pure state hydration helper ONLY (zero physics/timer/move-set changes) |
| `app/src/main/java/com/example/data/GameRepository.kt` | Modify | Migrate matchmaking, cancelling, private rooms, invites, economy, progression, ready, KO/timeout/disconnect/forfeit, reconnect, & account deletion to `abo*` callables |
| `app/src/main/java/com/example/viewmodel/GameViewModel.kt` | Modify | Active-match reconnect check, `aboCancelWaitingMatch`, account deletion workflow, online double-settlement removal |
| `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` | Modify | Use `match.p1Upgrades`/`p2Upgrades`, server-calibrated Round 1 (`5s` + `300s`) and Round 2/3 (`3.05s` + `300s`), `aboReportRoundKo`/`aboClaimTimeOver`/`aboClaimOpponentDisconnect`/`aboForfeitMatch`, `resumeOnlineBattle`, stripped restricted slot keys |
| `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` & `strings.xml` | Modify | Add Google Play-compliant Delete Account dialog & localized feedback strings |
| `app/src/test/java/com/example/...` | Modify / Create | Robolectric + ViewModel tests for R2 online `maxHp`, `3.05s` Round 2/3 timer sync, reconnect hydration, and App Check init |

---

## 7. Implementation Order, Test Matrix, Rollback Plan, & Approval Gates

### 7.1 Staged Implementation & Cutover Order
1. **Gate A (Local Approval):** Owner approves Track A local build + Decision #6 (online stat normalization policy).
2. **Stage 1 — Backup & Backend:** Create `.build-outputs/backup_pre_r2/` + `SHA256SUMS.txt`. Build `functions-animal-battle/` + run unit tests & Functions/Firestore Emulator tests.
3. **Stage 2 — R2 Rules & Adversarial Suite:** Update `firestore.rules`, `firestore.indexes.json`, and `firestore.test.js`; verify `100%` pass with `0` expression/access warnings.
4. **Stage 3 — Android Client & Unit Verification:** Update Android Gradle/Kotlin files + Profile Delete Account dialog; run `./gradlew :app:testDebugUnitTest` and `compile_applet`.
5. **Gate B (Cloud Prerequisites & Canary Approval):** Owner satisfies Track B (Blaze billing, `<DB_REGION>`, Decision #2 Auth deletion scope, Play Integrity SHA-256 console setup, external CLI/CI deploy access).
6. **Stage 4 — Canary Cloud Deploy (Owner-Executed):**
   - Deploy `firestore.indexes.json` -> wait `READY`.
   - Deploy `firebase deploy --only functions:animal-battle` with `enforceAppCheck: false` (telemetry logging only).
   - Release R2 APK -> monitor Play Integrity token rate (`>= 98%` over 48h).
7. **Stage 5 — Security Enforcement Cutover (Owner-Executed):**
   - Deploy R2 strict `firestore.rules`.
   - Enable `enforceAppCheck: true` (+ `consumeAppCheckToken: true` on `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboRecordAiBattle`, `aboDeleteUserAccount`) on `animal-battle` Functions only.
   - Gate project-wide Cloud Firestore App Check strictly behind `com.sogo.chatandmeet` compatibility audit.

### 7.2 Consolidated Verification Test Matrix
| Suite | Target Coverage | Gate |
|---|---|---|
| `npm --prefix functions-animal-battle test` (Unit) | 10-fighter `AnimalCatalog` parity, upgrade costs, Elo `[8..45]`, Double-KO/tie `draw` logic, Round 1 (`305_000ms`) & Round 2/3 (`303_050ms`) boundaries, room hash & rate-limit math | Stage 1 |
| `functions-animal-battle` Emulator Integration | `aboFindOrCreatePublicMatch` race/duplicate prevention, `aboCancelWaitingMatch`, private room brute-force `RESOURCE_EXHAUSTED`, atomic `aboRespondToChallengeInvite`, `aboReportRoundKo` dual attestation + `disputed`, `aboClaimTimeOver` R1/R2/R3, `aboClaimOpponentDisconnect`, double-settlement idempotency, WinnerQueue `presence` guard, pairwise anti-collusion, `aboDeleteUserAccount` (`auth_time`, active forfeit, `pairCooldowns`, named DB isolation) | Stage 1 |
| `node --test firestore.test.js` (Firestore Emulator `8085`) | R2 client write denial across `users`, `battles`, `leaderboard`, `invites create/update`, `matches create/delete`, `privateRoomLookup`/`rateLimits`/`pairCooldowns`/`anticheatFlags`, all 8 adversarial HP/Seq/MaxHp/cross-slot tests, `presence` rank/level lockout, `0` expression warnings | Stage 2 |
| `./gradlew :app:testDebugUnitTest` + `compile_applet` | Existing `46` Android tests + R2 tests (`BattleViewModel` server `p*Upgrades`/`p*MaxHp`, `3.05s` Round 2/3 sync, `createResumedOnlineBattle`, `MainActivity` App Check Robolectric guard, stripped slot sync payload) | Stage 3 |
| Staging Debug APK + Enforced Functions | Valid Debug App Check token succeeds; missing/invalid App Check header rejected (`UNAUTHENTICATED`); `com.sogo.chatandmeet` verified unaffected | Stage 4–5 |

### 7.3 Rollback Plan
- **Functions Rollback:** Shift Cloud Run revision traffic back to previous healthy revision (`gcloud run services update-traffic`) or deploy prior git commit (`firebase deploy --only functions:animal-battle`). Deploying functions *before* locking R2 `firestore.rules` guarantees zero downtime for R1 clients during Stage 4.
- **Rules Rollback:** Instant restore to R1 Final Patch (`eb2bf555...` preserved in `.build-outputs/backup_pre_r2/`) via `firebase deploy --only firestore:rules` or Firebase Console Rules Version History.
- **App Check Rollback:** Toggle `enforceAppCheck: false` or disable enforcement in Firebase Console immediately without requiring a client APK patch.

---

**PHASE 3B R2 STEP 4 TARGETED REMEDIATION PLAN COMPLETE — STOPPING HERE. AWAITING EXPLICIT OWNER AUTHORIZATION FOR GATE A (LOCAL STAGE 1–3 IMPLEMENTATION) AND OWNER DECISIONS #1–#6.**
