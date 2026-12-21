# ANIMAL BATTLE ONLINE — PHASE 3B R2 STAGE 3 GATE A IMPLEMENTATION REPORT

**Report Status:** Verified & Recovered against Actual Workspace Files, SHA-256 Checksums, & Re-Executed Local Tests  
**Stage Covered:** **Stage 3 — Gate A (Local Implementation ONLY)**  
**Target Android Package (`applicationId`):** `com.aistudio.animalbattle.kxmpzq` (`namespace = "com.example"`)  
**Target Firebase Project:** `gen-lang-client-0431487205` (`492343241434`)  
**Target Named Firestore Database (`DB_ID`):** `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`  
**Target Cloud Functions Codebase / Region:** `functions-animal-battle/` (`codebase: "animal-battle"`, Node 22, `asia-east1`, `abo*` exports only)

---

## 1. Executive Summary & Scope Verification

Phase 3B R2 Stage 3 (**Gate A — Local Implementation ONLY**) has been implemented and verified locally across Firebase configuration, Firestore Security Rules & Indexes, the isolated TypeScript Cloud Functions v2 codebase (`functions-animal-battle/`), and the Android client & test suites.

During this verification and recovery audit, the original `.build-outputs/phase3b/PHASE3B_R2_STAGE3_GATE_A_IMPLEMENTATION_REPORT.md` was checked against all workspace files, checksums, and freshly executed test suites:
- Every modified and newly created file was inventoried with byte counts and live SHA-256 hashes.
- Earlier summary inaccuracies were corrected to match actual workspace state:
  - Backend unit test files on disk are `functions-animal-battle/test/unit/catalogAndScoring.test.ts` and `functions-animal-battle/test/unit/precedenceAndTasks.test.ts` (no `r2Core.test.ts` exists).
  - `functions-animal-battle/.gitignore` does not exist on disk.
  - Production `KO_TASK_RETRY_CONFIG` in `functions-animal-battle/src/modules/tasks.ts` uses `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetrySeconds: 60`, `dispatchDeadlineSeconds: 15` (whereas Step 7H Test T3's `minBackoffSeconds: 10`, `maxBackoffSeconds: 10`, `maxDoublings: 0` parameters are reserved for isolated Stage 5 T3 canary verification and are not hardcoded into production `tasks.ts`).
  - `BattleModels.kt` and `BattleScreen.kt` were modified during Stage 3 in addition to the 19 files snapshot-backed-up in Stage 2.
- **No Firebase/GCP deployment, billing modification, IAM change, or production cutover was performed.** Stage 4 final audit and Stages 5–6 remain intentionally blocked pending explicit owner authorization.

---

## 2. Architecture & Component Implementation Results

### 2.1 Backend & Named Database Isolation (`functions-animal-battle/`)
- **Strict Isolation (`src/config/firebase.ts`):** All Admin SDK access binds exclusively to `DB_ID = "ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462"` via `getFirestore(app, DB_ID)`. Default region is `asia-east1` (`FUNCTIONS_REGION`).
- **Rollout Feature Toggles (`src/config/firebase.ts`):**
  - `isAppCheckEnforced()` -> `process.env.ABO_ENFORCE_APP_CHECK === "true"` (defaults `false` for canary until Stage 5/6 cutover; `aboDeleteUserAccount`, `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboSendChallengeInvite`, `aboFindOrCreatePublicMatch`, `aboReportRoundKo`, `aboClaimTimeOver`, `aboClaimOpponentDisconnect` request `consumeAppCheckToken: true` once enforced).
  - `isEpochInSyncEnforced()` -> `process.env.ABO_ENFORCE_EPOCH_IN_SYNC === "true"`.
  - `shouldDeleteAuthUser()` -> `process.env.ABO_DELETE_AUTH_USER === "true"` (protects shared Auth users across sibling `com.sogo.chatandmeet` until Decision #2 sign-off).
- **21 Exported `abo*` v2 Entrypoints (`src/index.ts`):**
  - Profile & Economy: `aboEnsureProfile`, `aboUpdateProfileCustomization`, `aboUnlockAnimal`, `aboUpgradeAnimalStat`, `aboRecordAiBattle`.
  - Matchmaking & Rooms: `aboFindOrCreatePublicMatch`, `aboCancelWaitingMatch`, `aboCreatePrivateRoom`, `aboJoinPrivateRoomByCode`, `aboSendChallengeInvite`, `aboRespondToChallengeInvite`.
  - Active Match Lifecycle: `aboGetActiveMatch`, `aboAcquireMatchSessionEpoch`, `aboMarkPlayerReady`, `aboHeartbeat`, `aboReportRoundKo`, `aboClaimTimeOver`, `aboClaimOpponentDisconnect`, `aboForfeitMatch`.
  - Cloud Tasks & Reaper: `aboResolveKoSyncTask`, `aboResolveKoDisputeTask`, `aboSweepOverdueDeadlines`.
  - Moderation, Deletion, & Backup Trigger: `aboGetModerationStatus`, `aboDeleteUserAccount`, `aboOnMatchUpdatedFallback` (`onDocumentUpdated` scoped strictly to `database: DB_ID`).
- **Canonical 7-Step Deadline Precedence & Settlement (`src/modules/matchResolution.ts`, `settlement.ts`):**
  - Enforces Step 1 Terminal Guard -> Step 2 Overdue Single-`SELF_KO` Chronological Tie-Break -> Step 3 Dual-Disconnect Draw -> Step 4 Single-Player Disconnect -> Step 5 Mutual KO Agreement / Mutual Victory Dispute -> Step 5B Respondent Wakeup during `AWAITING_DISCONNECT_OR_ACK` -> Step 6 6.0s Dispute Deadline Evaluation (`disputed` vs silent `AWAITING_DISCONNECT_OR_ACK`) -> `nextDeadlineAt` refresh.
  - Option 6B parity (`ranked` forces 0 upgrades; `casual`/`private` clamp `[0..10]` from server snapshots) and cross-multiplied `BigInt` rational HP% tiebreak (`T25`) implemented and unit-tested.

### 2.2 Cloud Tasks & Scheduled Reaper (`src/modules/tasks.ts`)
- **Production Task Configuration (`KO_TASK_RETRY_CONFIG` / `KO_TASK_RATE_LIMITS`):**
  - `maxAttempts: 5`, `minBackoffSeconds: 1`, `maxBackoffSeconds: 10`, `maxDoublings: 3`, `maxRetrySeconds: 60`
  - `maxConcurrentDispatches: 50`, `KO_TASK_DISPATCH_DEADLINE_SECONDS = 15`, worker `timeoutSeconds: 30`, `memory: "256MiB"`.
- **Deterministic Idempotent Task Keys & Post-Commit Failure Fallback:**
  - Task IDs: `abo-kosync-<matchId>-r<round>-e<koEpoch>` and `abo-kodisp-<matchId>-r<round>-e<koEpoch>`, ignoring `ALREADY_EXISTS` / `functions/task-already-exists`.
  - 2-attempt enqueue with `250ms` backoff; on failure marks `koClaims.dispatchStatus = "ENQUEUE_FAILED"` and emits structured log `ABO_TASK_ENQUEUE_FAILED` while leaving durable `nextDeadlineAt` on the match doc.
  - Exhausted retries (`retryCount >= maxAttempts - 1`) emit structured log `ABO_TASK_DISPATCH_EXHAUSTED`.
- **Scheduled Reaper (`aboSweepOverdueDeadlines`):**
  - Schedule `"every 1 minutes"` in `asia-east1`, `REAPER_BATCH_LIMIT = 100`, `REAPER_BUDGET_MS = 45_000`.
  - Queries `status == "active"` and `nextDeadlineAt <= nowTs`, settles overdue docs transactionally, and emits `ABO_REAPER_SETTLED_OVERDUE` / `ABO_REAPER_SWEEP_SUMMARY`.

### 2.3 Firestore Security Rules & Indexes (`firestore.rules`, `firestore.indexes.json`, `firebase.json`)
- **Default-Deny Baseline:** `match /{document=**}` denies all reads/writes by default.
- **Server-Exclusive Collections (`allow read, write: if false`):** `privateRoomLookup`, `rateLimits`, `pairCooldowns`, `anticheatFlags`, `userRestrictions`.
- **Locked Owner-Readable Collections:** `users/{userId}` and `users/{userId}/battles/{battleId}` (`get, list` owner only; `create, update, delete: if false`); `leaderboard/{userId}` (signed-in read only; all writes `false`); `invites/{inviteId}` (`create, update: if false`, participant read/delete only).
- **Restricted `presence/{userId}`:** Allows owner `update` ONLY for `['status', 'lobbyVisible', 'updatedAt']` (`status in ['online', 'offline']`, `updatedAt == request.time`), blocked if `in_battle` against an active match.
- **Strict `matches/{matchId}` Slot Rules:** `create, delete: if false`; private/waiting probing blocked for non-members; active updates restricted to `canUpdateActiveSlotAsP1` / `canUpdateActiveSlotAsP2` allowlists (`p*Seq` monotonic `[cur, cur+900]`, `p*Hp` monotonic `[0, min(cur.p*Hp, p*MaxHp)]`, bounds on `p*X`, `p*Y`, `p*Action`, server timestamps on `updatedAt`/`p*LastSeenAt`, and optional `enforceEpochInSync` equality).
- **Composite Indexes (`firestore.indexes.json`):** 4 composite indexes on `matches`: `(status, mode)`, `(status, mode, updatedAt DESC)`, `(memberUids CONTAINS, status)`, and `(status, nextDeadlineAt)`.
- **`firebase.json` Scoping:** Binds Firestore rules/indexes strictly to database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` and declares isolated codebase `"animal-battle"` (`functions-animal-battle`, `nodejs22`).

### 2.4 Android Client Integration, Security, Match Recovery, Moderation & Account Deletion
- **App Check (`MainActivity.kt`):** `installAppCheckSafely()` installs `DebugAppCheckProviderFactory` on `FLAG_DEBUGGABLE` builds and `PlayIntegrityAppCheckProviderFactory` on release builds, guarded safely for environments lacking Google Play Services (e.g., Robolectric).
- **Repository Migration (`GameRepository.kt`):** Migrated profile, customization, animal unlock/upgrade, AI battle logging, matchmaking, private rooms, invites, ready/heartbeat, and authoritative KO/time-over/disconnect/forfeit claims to `abo*` v2 callables in `asia-east1`; removed `finalizeAuthoritativeOutcome`; stripped locked fields from `pushCombatSlotSync`.
- **Option 6B Character Stats & Active Match Recovery (`BattleEngine.kt`, `BattleModels.kt`, `BattleViewModel.kt`, `GameViewModel.kt`):**
  - `BattleViewModel.resolveOnlineFighterStats(match)` enforces `AnimalUpgradeLevels()` (`0` upgrades) for `ranked` and reads `p1Upgrades`/`p2Upgrades` maps strictly for `casual`/`private` (never inferring from current `p*Hp`).
  - `GameViewModel.checkAndRecoverActiveMatch()` invokes `aboGetActiveMatch` at startup; `BattleViewModel.resumeOnlineBattle(...)` calls `aboAcquireMatchSessionEpoch`, resumes via `BattleEngine.createResumedOnlineBattle`, guards frames monotonically by `(oppEpoch, oppSeq)`, auto-acks open opponent KO claims (`ALIVE`/`SELF_KO`), and handles `winnerSlot == 0` draws/disputes (`MATCH DRAW!` / `MATCH DISPUTED` in `BattleScreen.kt`, streak reset, `ROUTE_HUB` return).
- **Moderation (`anticheat.ts`, `HomeHubScreen.kt`, `OnlineLobbyScreen.kt`):**
  - Server evaluates pairwise collusion (`3rd/hr -> 50%`, `>=4th/hr or >=6th/day -> 0%`), short `< 12s` Ranked forfeit/disconnect payout suppression, forensic `anticheatFlags`, and tiered 7-day/14-day outlier cooldowns (`userRestrictions`).
  - Client displays Pre-Season Ranked badge, Equalized stats notice, `home_moderation_banner` / `lobby_moderation_banner`, and disables `queue_ranked_button` during active Ranked cooldown while keeping Casual, Private, and AI accessible.
- **Account Deletion (`accountDeletion.ts`, `AuthManager.kt`, `LeaderboardAndProfileScreen.kt`):**
  - Client dialog requires exact `"DELETE"` confirmation phrase and catches `REAUTH_REQUIRED` to launch `reauthenticateGoogleForDeletion` via Credential Manager.
  - Server enforces `confirmationPhrase === "DELETE"` and `auth_time <= 300s`, forfeits active matches fairly for opponents, anonymizes match names to `"Deleted Fighter"`, deletes `/users/{uid}/battles/*` in `400`-doc batches, cleans up invites/pairCooldowns/presence/leaderboard/rateLimits/userRestrictions/profile, and gates `admin.auth().deleteUser(uid)` behind `ABO_DELETE_AUTH_USER === "true"`.

---

## 3. Complete Created & Modified File Inventory (with Actual Sizes & SHA-256 Hashes)

### 3.1 Modified Workspace Files (21 Files)

| # | File Path | Stage 2 Backup Status | Size (Bytes) | Current SHA-256 Hash |
|---|---|---|---:|---|
| 1 | `firebase.json` | Backed up (`cc9407d759...`) | `938` | `634a8fc334b78373c05ccf143312cfcabdbbd8745b15f527b27ad20b28245656` |
| 2 | `firestore.rules` | Backed up (`eb2bf55571...`) | `8,799` | `50aff73c63f3e90afa95dd44c5b5795ba12b8f35a8396d2f275c5f1797e31d16` |
| 3 | `firestore.indexes.json` | Backed up (`a120261acd...`) | `1,008` | `390765d862ae8fbe34b66355dec4cc98bc18a2a4bdb365fda2b512ee3b4a5269` |
| 4 | `firestore.test.js` | Backed up (`e300ba5f34...`) | `11,598` | `88fd9051be80a84d2a2a3c2513060f2dcd0e0ca5bdb400e9c72f39ac6ac1fa53` |
| 5 | `firebase-blueprint.json` | Backed up (`451aad9df9...`) | `10,653` | `c40a32fe8a844785ffb5cb114d45c65f315e2def7836938e66a6d6eae62e62dc` |
| 6 | `gradle/libs.versions.toml` | Backed up (`bdf1ba031a...`) | `7,173` | `c0da6af14dc4a2fb90cb576de32378cc083fa0d0c9a422c01c6d3c4514f4a9e0` |
| 7 | `app/build.gradle.kts` | Backed up (`3999e2aeb5...`) | `5,772` | `92331daf82e633274845755e290af4762e8649ed91af7e1352cdbc18afbfb117` |
| 8 | `app/src/main/res/values/strings.xml` | Backed up (`c9ad3e2461...`) | `1,723` | `e09c3fcc55194783adb8e3ce74d87d416324c005cbfa7c1e7eda4314855c18d9` |
| 9 | `app/src/main/java/com/example/MainActivity.kt` | Backed up (`11350d1b78...`) | `28,713` | `96a3f5dda6c8c291d04fc227cc21133f125d7fda213cfb860e21ee16faae6f11` |
| 10 | `app/src/main/java/com/example/data/AuthManager.kt` | Backed up (`c5466aa6da...`) | `7,543` | `6d513490dae50cd8ea2c88516e0fee71899cef58ec507542257ab353378c2c62` |
| 11 | `app/src/main/java/com/example/data/GameRepository.kt` | Backed up (`8200e6fd39...`) | `41,812` | `3a23ec7f0be3ae87372bc7e50d6d7e46b27e77768a0c22fe4b0d8d57163a0418` |
| 12 | `app/src/main/java/com/example/model/GameModels.kt` | Backed up (`10d469db7e...`) | `19,218` | `b0172309a8cad35e84840bb60a8ff68b9a4f53c16a1fe34146049a8a86dafb3d` |
| 13 | `app/src/main/java/com/example/battle/BattleModels.kt` | Not in Stage 2 list (R2 addition) | `5,209` | `5ad70ea497f0cd158e4d117c60d831af708e050580e16c52e3d0da1bc8356a96` |
| 14 | `app/src/main/java/com/example/battle/BattleEngine.kt` | Backed up (`9d2806cb2e...`) | `65,685` | `65f6fbff7fa032618d1518f824ce2dbf8a12797064b8b958c5d7c10db7f22477` |
| 15 | `app/src/main/java/com/example/viewmodel/GameViewModel.kt` | Backed up (`347fe927dc...`) | `23,701` | `a2493a9625da1b548b40204d48b22db3edfb699eec9db5169e6da2d413a1e32f` |
| 16 | `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` | Backed up (`9896d7f090...`) | `46,238` | `5bf2abbba6546407c775a7ef1a2d3e89dbdc0bb088d59bd5bd888979b249bb9e` |
| 17 | `app/src/main/java/com/example/ui/arena/BattleScreen.kt` | Not in Stage 2 list (R2 addition) | `54,647` | `9af6cac7c57e38715d3bc010d123c4293753246b3fd820677da18e261b4cb1fa` |
| 18 | `app/src/main/java/com/example/ui/HomeHubScreen.kt` | Backed up (`e52bf5c58b...`) | `19,129` | `86c9b3d020bbcd80023b3ea9b84eb012b5038dc55d8e53a7ae1088c4767d30f8` |
| 19 | `app/src/main/java/com/example/ui/OnlineLobbyScreen.kt` | Backed up (`59b7d4bfff...`) | `25,189` | `4f7d38b437c4dc5320656cc4c3a586d79c6d8011ae844002998d7fecb8fedffd` |
| 20 | `app/src/main/java/com/example/ui/LeaderboardAndProfileScreen.kt` | Backed up (`0d3da200f0...`) | `21,170` | `a208d604026395b6e2aa1b5cc566f6d83d0fd9c3e3551c971d3684e2aac34b25` |
| 21 | `app/src/test/java/com/example/Phase3BR1SecurityAlignmentTest.kt` | Backed up (`61e71ae747...`) | `7,823` | `9bd3a22165ee5a3af9e0cad947f0da8cd342d61ae87876ba9b416c4e74afa8ef` |

### 3.2 Newly Created Files (24 Files)

| # | File Path | Size (Bytes) | SHA-256 Hash |
|---|---|---:|---|
| 1 | `app/src/test/java/com/example/Phase3BR2SecurityAndGameplayTest.kt` | `13,925` | `3217da20e225ed56d65399f648ecfc0d5014cd3c1c0b3e5dee70147ceef45557` |
| 2 | `functions-animal-battle/eslint.config.mjs` | `901` | `2ee558cd0a59b2d6eb56ec6ad917e32aefe4399b215886331879b7586c2ca279` |
| 3 | `functions-animal-battle/package.json` | `788` | `0e1a34e2928242606bee78ccbc350f3d958ae509f095451c702cb4218ddc472f` |
| 4 | `functions-animal-battle/package-lock.json` | `328,405` | `484f1ab9f030d0ba49a6496040ffc0ebd8e6b6c8635357114cd419da1fb900c1` |
| 5 | `functions-animal-battle/tsconfig.json` | `469` | `d956803a9c7d67cac0a9c4be32c0111a02e349bf9d78cdb2acea0d69826b78bf` |
| 6 | `functions-animal-battle/src/index.ts` | `2,383` | `2c678284b85813ad23fda6e259d63391cb8ca30a1267690df2f3fa2256371ec0` |
| 7 | `functions-animal-battle/src/types.ts` | `3,189` | `a03b6fbd0e9d0365d75b4818820b363596272200e194a420a2472915e9093e9f` |
| 8 | `functions-animal-battle/src/config/catalog.ts` | `7,335` | `f1910e9f39b282e1535a7b9ac7c197e37fb9a700b5e29ceb1871ab58ec6b0e57` |
| 9 | `functions-animal-battle/src/config/firebase.ts` | `1,712` | `10c199fe17fe9ff48ab7d4465cfefcf8fb57739b98bf0aa6864255f7a26a43ee` |
| 10 | `functions-animal-battle/src/utils/errors.ts` | `1,222` | `7360cbabb997e2e1800ae56736adc20490ee0a8d2239f7c4a2b101d2fb180fed` |
| 11 | `functions-animal-battle/src/utils/validation.ts` | `2,753` | `ceb7f9a9d3baed247b1b7fce4dda8cd115541cd0883300c427faaeab717ca564` |
| 12 | `functions-animal-battle/src/modules/accountDeletion.ts` | `5,978` | `05361f7e988c55c27e174343ded8e67965a376a89d30703577094d6dae417ab6` |
| 13 | `functions-animal-battle/src/modules/anticheat.ts` | `16,728` | `d7824b088c5e7b395a5f0dd80e7d5fe894517d4c87b4701d5eece7a833a1caa4` |
| 14 | `functions-animal-battle/src/modules/economy.ts` | `9,628` | `6c24aed51f19bac90b43dd0d876a6db20c83163597496da41e8b9407ff3fb025` |
| 15 | `functions-animal-battle/src/modules/matchLifecycle.ts` | `35,185` | `ac85e8f1bf31f09da5aa5d01fe6d879c4164b1ef63c48192d70f4b64f4fcc898` |
| 16 | `functions-animal-battle/src/modules/matchmaking.ts` | `13,012` | `35a83c3a3e5f2a738a2b0b5eab1cf7e56dae42538b302cc011dda254746d419b` |
| 17 | `functions-animal-battle/src/modules/matchResolution.ts` | `12,936` | `22d8422286e11d3a27ce7048d1fcf90169ac949326832a922b8640875f5552a8` |
| 18 | `functions-animal-battle/src/modules/profile.ts` | `6,747` | `be18f55ce5a776a9e10e0e4a2a3e301b21f13923b1b5161b4db667f72a04484a` |
| 19 | `functions-animal-battle/src/modules/rooms.ts` | `21,855` | `0c58a14b22cff068b5b95d87aae93ef467015fafdd2a79f74cc08048fc8eb143` |
| 20 | `functions-animal-battle/src/modules/settlement.ts` | `26,493` | `94b0112c59a9d7877b15b2be54541e0fab0df224c44f96198a73e33213d3d04c` |
| 21 | `functions-animal-battle/src/modules/tasks.ts` | `8,776` | `e72ecd55ffef27a9cec8ad0ef3b438a594ab2600a84459e264025e24d8604b65` |
| 22 | `functions-animal-battle/test/emulator/backendIntegration.test.ts` | `17,928` | `bcb114a246bfea0f5ff2fc4746cc81a0425e00d9a49b5dc3bf74366686983585` |
| 23 | `functions-animal-battle/test/unit/catalogAndScoring.test.ts` | `10,836` | `e59e668875d38c339818edb0a0922e7e52a4bf23bf4a1757e3c5aeebeaa76f60` |
| 24 | `functions-animal-battle/test/unit/precedenceAndTasks.test.ts` | `3,214` | `a5271637ddcf083006c68b2d3b576069610e3d090244e3b332fe63a5ceb13dba` |

*(Excluded generated build artifacts under `functions-animal-battle/lib/` and installed dependencies under `functions-animal-battle/node_modules/`.)*

---

## 4. Actual Verification Commands & Re-Verified Outputs

All checks below ran cleanly after restoring `functions-animal-battle/node_modules/` strictly from `package-lock.json` (`npm --prefix functions-animal-battle ci --no-audit --no-fund`) with zero edits to application source, backend code, Firestore Rules, indexes, or the Stage 2 backup.

### 4.1 Backend Build, ESLint, & Unit Tests (`11 / 11` Pass)
Command:
```bash
npm --prefix functions-animal-battle run build && npm --prefix functions-animal-battle run lint && npm --prefix functions-animal-battle run test:unit
```
Output (exit code `0`):
```text
> functions-animal-battle@1.0.0 build
> tsc

> functions-animal-battle@1.0.0 lint
> eslint src test

> functions-animal-battle@1.0.0 test:unit
> tsx --test test/unit/*.test.ts

TAP version 13
ok 1 - Catalog parity: 10 animals, base stats, unlock costs, upgrade & XP formulas match GameModels.kt
ok 2 - Multi-level XP loop advances multiple levels cleanly and caps at 200
ok 3 - Option 6B: ranked forces 0 upgrades & baseHp, while casual/private clamp [0..10] upgrades
ok 4 - Elo calculation respects placement K=40 vs K=32 and clamps [8..45]
ok 5 - Canonical 24-Row Best-of-3 Transition Matrix T01-T24
ok 6 - Pairwise anti-collusion & short Ranked guard awards 0/50%/100% accurately
ok 7 - Deterministic Cloud Tasks keys & Step 7B/7H retry configuration invariants
ok 8 - Round fight floors & time-over floors align with BattleEngine countdown/banner timing
ok 9 - minNonNull nextDeadlineAt calculation selects earliest valid active deadline and returns null when terminal
ok 10 - computeEffectiveSeenMs enforces max(p*LastSeenAt, joinedAt) to defeat long queue-wait exploit
ok 11 - T25: Cross-multiplied integer rational HP% detects exact equality vs 1-HP lead
1..11
# tests 11
# suites 0
# pass 11
# fail 0
# cancelled 0
# skipped 0
# todo 0
```

### 4.2 Firestore Emulator Backend Integration (`4 / 4` Pass) & Security Rules (`5 / 5` Pass)
Commands:
```bash
firebase emulators:exec --only firestore --project demo-no-project "npm --prefix functions-animal-battle run test:emulator"
firebase emulators:exec --only firestore --project demo-no-project "npm --prefix functions-animal-battle run test:emulator && node --test firestore.test.js"
```
Output (exit code `0`):
```text
# test:emulator
TAP version 13
ok 1 - Option 6B + Full KO & Round 1->2->3 Settlement Parity + Idempotency + (default) DB Isolation
ok 2 - E-01, E-04a, E-05, E-06, E-07 Concurrency & Task/Reaper Race Verification
ok 3 - Scenario 2 (Silence -> Disconnect) & Wakeup Transition + Post-Commit ENQUEUE_FAILED Reaper Recovery
ok 4 - Private Rooms Brute Force, Invites, Anti-Collusion, AI Daily Cap, & Account Deletion
1..4
# tests 4
# pass 4
# fail 0

# firestore.test.js
TAP version 13
ok 1 - Unauthenticated requests are denied across all collections
ok 2 - R2 locks all client writes to users, battles, leaderboard, and server-only collections
ok 3 - R2 presence allows safe non-battle availability toggle only
ok 4 - R2 invites block client create/update and restrict read/delete to participants
ok 5 - R2 matches lock creation/deletion/server-fields, block private room get() probing, and enforce E-02/E-03 epoch/seq/HP bounds
1..5
# tests 5
# pass 5
# fail 0
✔  Script exited successfully (code 0)
```

### 4.3 Android Compilation & Unit/Robolectric Test Suite (`53 / 53` Pass Across 7 Suites)
Commands & Tool:
- `compile_applet` -> `Build succeeded - the applet is compiled`
- `./gradlew :app:testDebugUnitTest --rerun-tasks --console=plain` -> exit code `0`:
```text
> Task :app:testDebugUnitTest
BUILD SUCCESSFUL in 1m 16s
33 actionable tasks: 33 executed
```
Per-suite XML results (`app/build/test-results/testDebugUnitTest/TEST-*.xml`):
```text
com.example.BattleEngineTest                17 tests, 0 failures, 0 errors, 0 skipped
com.example.ExampleRobolectricTest          10 tests, 0 failures, 0 errors, 0 skipped
com.example.ExampleUnitTest                  1 tests, 0 failures, 0 errors, 0 skipped
com.example.Phase3ARobolectricValidationTest 4 tests, 0 failures, 0 errors, 0 skipped
com.example.Phase3AValidationTest            9 tests, 0 failures, 0 errors, 0 skipped
com.example.Phase3BR1SecurityAlignmentTest   5 tests, 0 failures, 0 errors, 0 skipped
com.example.Phase3BR2SecurityAndGameplayTest 7 tests, 0 failures, 0 errors, 0 skipped
TOTAL:                                      53 tests, 0 failures, 0 errors, 0 skipped
```

---

## 5. Stage 2 Backup Integrity, Protected Resources, & Zero-Deployment Confirmation

### 5.1 Stage 2 Backup Unchanged (`19 / 19 OK`)
Verified via `(cd .build-outputs/backup_pre_r2_20261217T154329Z && sha256sum -c SHA256SUMS.txt)` (exit code `0`) and manifest SHA-256 `0c80115a7406a57a39162bc9eb6185f4263683e43973657a5e0b98acf63dcb40` (`2,032` bytes):
- All 19 backed-up files (`firebase.json`, `firestore.rules`, `firestore.indexes.json`, `firestore.test.js`, `firebase-blueprint.json`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `strings.xml`, `MainActivity.kt`, `AuthManager.kt`, `GameRepository.kt`, `GameModels.kt`, `BattleEngine.kt`, `GameViewModel.kt`, `BattleViewModel.kt`, `HomeHubScreen.kt`, `OnlineLobbyScreen.kt`, `LeaderboardAndProfileScreen.kt`, `Phase3BR1SecurityAlignmentTest.kt`) passed `OK` with zero modification to the Stage 2 archive.

### 5.2 Protected Resources & Category D Files Untouched
- **Sibling App & `(default)` Firestore:** Zero code, rules, indexes, functions, or triggers touch `com.sogo.chatandmeet` or `(default)` Firestore (`backendIntegration.test.ts` subtest 1 explicitly verifies `(default)` DB isolation).
- **Category D Files Verified Unchanged on Disk:**

| Protected Resource | Size (Bytes) | SHA-256 Hash |
|---|---:|---|
| `app/google-services.json` | `3,106` | `edb9da0100bffa1d1e4b7d3e84d727bf15405499a04f54409ab3502a752614ab` |
| `app/src/main/res/values/firebase_applet_config.xml` | `214` | `89971dbb63a14df93613214fbe4e5a1e4a5da50bcdbf65929c348ad0b705d550` |
| `app/src/main/AndroidManifest.xml` | `1,262` | `c048fbe5c76241615db4a8c05a719dda172b37bea08b6614103b4152c3e48771` |
| `metadata.json` | `296` | `5574c0cf2e871c2f0aafe773577db39acfb9432ecac938f5d471bff49993f9ab` |
| `app/src/test/java/com/example/BattleEngineTest.kt` | — | `6788cf2794c42ded2a7eb899ab8154bd0766fb43fb7b5c3725eb8a5125f078af` |
| `app/src/test/java/com/example/ExampleRobolectricTest.kt` | — | `577e1eed0b3f999d7fda9b960c9019efca0a96951beea88febc684f742729e57` |
| `app/src/test/java/com/example/ExampleUnitTest.kt` | — | `23f42e47e120caa28734bae3302e7277bbd805e597302f7cb79354641d441cdb` |
| `app/src/test/java/com/example/Phase3ARobolectricValidationTest.kt` | — | `2bb3172f2c4c32089434ef19a36b5b97de36e302dfab68db3c3f16c5836ff160` |
| `app/src/test/java/com/example/Phase3AValidationTest.kt` | — | `a6ad12f17d4e45125f99bbe06f086f3a4712d2fc11473fb4ce58c3bfd04ec92a` |

### 5.3 No Deployment, Billing, or Production Cutover
- Zero `firebase deploy`, `gcloud`, Cloud Tasks queue creation, Cloud Scheduler deployment, IAM policy change, App Check enforcement flip, billing update, or production cutover commands were executed.
- All Phase 3B R2 Changes exist locally in the workspace and pass local emulator/unit/Robolectric verification only.

---

## 6. Unresolved Issues, Limitations, & Stage 4/5/6 Preconditions

1. **Live Cloud Tasks Timing & Cutoff Empirical Verification (Steps 7E–7H — Gated on Stage 5):** The local Firestore emulator tests validate `handleKoTaskDispatch`, deterministic keys, stale-epoch noop exits, and `ENQUEUE_FAILED` reaper recovery, whereas actual Google Cloud Tasks retry/cutoff boundary behavior (`Model A/B/C` and Step 7H Test T3 `minBackoffSeconds=10 / maxDoublings=0` isolated queue experiment) and Cloud Scheduler `aboSweepOverdueDeadlines` delivery delay can only be observed after Stage 5 canary deployment.
2. **External Owner Decisions & Security Rollout Toggles (Gated on Stages 4–6):**
   - **Decision #2 (`ABO_DELETE_AUTH_USER`):** Defaults to `false` (`authUserDeleted = false`), wiping `DB_ID` user data safely without deleting shared Firebase Auth accounts used by `com.sogo.chatandmeet`.
   - **Decision #5 (`ABO_ENFORCE_APP_CHECK`, `ABO_ENFORCE_EPOCH_IN_SYNC`, Play Integrity, & Rules Cutover):** Production flags remain `false` locally until Stage 5 `>= 48h` canary validation and owner cutover sign-off.
3. **Ephemeral Dependency Directory:** `functions-animal-battle/node_modules/` is excluded from snapshots/deployment archives and must be installed via `npm --prefix functions-animal-battle ci` in fresh environments before running TypeScript/ESLint/tsx scripts.
4. **Stage 2 Backup Scope Note:** `BattleModels.kt` and `BattleScreen.kt` were modified during Stage 3 R2 implementation outside Stage 2's 19-file backup set (preserved cleanly; neither was touched during this report verification).

---

**STOPPING HERE FOR INDEPENDENT REVIEW — STAGE 4 AND STAGES 5–6 HAVE NOT BEEN STARTED.**
