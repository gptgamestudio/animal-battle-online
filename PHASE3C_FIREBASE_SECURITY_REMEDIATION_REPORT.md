# Phase 3C — Firebase / Firestore Security Remediation Report

**Project:** ANIMAL BATTLE ONLINE  
**Date (UTC):** 2026-12-20  
**Status:** Local implementation and automated verification complete — **NO live Firebase deployment occurred**

---

## 1. Project Identity Verification

All project identifiers matched the expected ANIMAL BATTLE ONLINE target before any edits were made:

| Identifier | Expected Value | Verified Source | Match |
| --- | --- | --- | --- |
| Firebase Project ID | `gen-lang-client-0431487205` | `app/google-services.json` | Yes |
| Android Package | `com.aistudio.animalbattle.kxmpzq` | `app/build.gradle.kts:42` | Yes |
| Firestore Database ID | `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` | `app/src/main/res/values/firebase_applet_config.xml:3`, `firebase.json:4`, `functions-animal-battle/src/config/firebase.ts:6-7` | Yes |

- **Isolation confirmation:** `app/google-services.json` also lists a separate client (`com.sogo.chatandmeet`). That client and its database were **not** inspected, modified, or targeted.
- **Database binding:** `GameRepository.kt:145-146` explicitly calls `FirebaseFirestore.getInstance(context.applicationContext.getString(R.string.firestore_database_id))`.
- **Authentication check:** Zero occurrences of `signInAnonymously`, `signInWithEmailAndPassword`, or hardcoded `.apps.googleusercontent.com` client IDs exist in `app/src/main/`.

---

## 2. Pre-Implementation Findings

The repository already implemented a Phase 3B-R2 server-authoritative architecture (all profile, battle-history, leaderboard, room-lookup, moderation, and invite create/update writes locked to Cloud Functions). Pre-implementation review identified the following concrete gaps:

| Finding | Area | Issue | Remediation |
| --- | --- | --- | --- |
| **F-P3C-1** | **S4** (`firestore.rules`) | `p1Action` / `p2Action` accepted any string up to 40 chars instead of real `FighterActionState` enum names. | Enforced exact 18-state `isValidActionState` allowlist matching `combat-core`. |
| **F-P3C-2** | **S4** (`firestore.rules`) | `isValidArenaX` (`0..1000`) was wider than `BattleEngine` (`70..930`); `isValidArenaY` (`-50..600`) allowed negative underground coordinates while rejecting high jumps above `600` (client clamps `0..1200`). | Aligned `isValidArenaX` to `70..930` and `isValidArenaY` to `0..1200`. |
| **F-P3C-3** | **S4** (`firestore.rules`) | Equal `p1Seq == cur.p1Seq` / `p2Seq == cur.p2Seq` updates could mutate `action`, `x`, `y`, `hp`, or `super` on a replayed sequence number. | Equal `seq` is now permitted **only** for identical-state heartbeats (preserves reconnect `outSeq == minSeqFloor` heartbeats in `BattleViewModel.kt:452`); any state mutation requires `seq > cur.seq`. |
| **F-P3C-4** | **S4** (`firestore.rules`) | Active match update rules did not assert `memberUids.size() == 2`, `request.auth.uid in memberUids`, or `player1Uid != player2Uid`. | Added explicit two-distinct-participant invariants on `matches` updates. |
| **F-P3C-5** | **S5** (`firestore.rules`) | `presence/{userId}` update lacked defensive `existing().userId == request.auth.uid` and `existing().status` allowlist checks. | Added both checks while keeping server `in_battle` lock enforcement covering both `active` and `waiting` matches. |
| **F-P3C-6** | **Invites** (`firestore.rules`) | Participants could delete `accepted` invite records after a match was formed. | Restricted client `invites` delete to `status in ['pending', 'declined', 'expired']`, retaining accepted invites as an audit record. |
| **F-P3C-7** | **Ids / Types** (`firestore.rules`) | `users` / `battles` rules omitted `isValidId` path validation on `get`/`list`. | Added `isValidId(userId)` (and `isValidId(battleId)` on `battles` `get`). Kept `leaderboard` `list` as `resource.data.rankPoints >= 0` after emulator query-proof testing confirmed `is int` broke `where("rankPoints", ">=", 0)`. |
| **F-P3C-8** | **S1 / S3** (`economy.ts`) | `Number(user.coins ?? 0) < cost` silently evaluates to `false` if `coins` is `NaN`, bypassing purchase cost checks; `unlockedAnimals` was not deduplicated/validated; missing `leaderboard/{uid}` docs received partial `merge: true` writes; `recordAiBattleForUid` silently defaulted invalid `opponentAnimal` to `"TIGER"` and accepted loose `roundsScore` strings. | Added `readFiniteNonNegativeInt`, `sanitizeUnlockedAnimals`, complete `buildLeaderboardFallback` when `lbSnap` is absent, strict `assertAnimalId(opponentAnimal)`, and `/^\d{1,2}-\d{1,2}$/` `roundsScore` validation. |
| **F-P3C-9** | **S5 / Rooms** (`rooms.ts`) | `sendChallengeInviteForUid` called `createPrivateRoomForUid` **before** checking whether `targetUid` existed or was `in_battle`, leaving orphaned waiting rooms, `privateRoomLookup` entries, and senders stuck in `in_battle`. | Added pre-allocation existence/availability checks **plus** transactional rollback cleanup if the invite transaction fails on a concurrent race. |
| **F-P3C-10** | **S4 / S5** (`matchmaking.ts`) | `findOrCreatePublicMatchForUid` did not abandon the caller's own stale `waiting` matches when re-queueing (unlike `createPrivateRoomForUid`). | Collected caller's own `waiting` matches and abandoned them atomically inside the matchmaking transaction. |
| **F-P3C-11** | **S3 / Profile** (`profile.ts`) | `ensureProfileForUid` backfilled missing `leaderboard`/`presence` docs without validating `existing.selectedAnimal` against `isValidAnimalId` and `unlockedAnimals`. | Validated `selectedAnimal` and sanitized `displayName` during backfill. |

---

## 3. Exact Files Inspected

- Configuration & Metadata: `app/google-services.json`, `app/build.gradle.kts`, `app/src/main/res/values/firebase_applet_config.xml`, `firebase.json`, `firestore.indexes.json`, `firebase-blueprint.json`, `.gitignore`, `functions-animal-battle/package.json`
- Security Rules & Tests: `firestore.rules`, `firestore.test.js`
- Android Client: `app/src/main/java/com/example/data/GameRepository.kt`, `app/src/main/java/com/example/data/AuthManager.kt`, `app/src/main/java/com/example/data/FirestoreErrorHandler.kt`, `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` (sync/epoch windows), `combat-core/src/main/kotlin/com/example/battle/BattleModels.kt` (`FighterActionState`), `combat-core/src/main/kotlin/com/example/battle/BattleEngine.kt` (stage constants)
- Cloud Functions Source: `functions-animal-battle/src/{index.ts,types.ts}`, `config/{firebase.ts,catalog.ts}`, `utils/{validation.ts,errors.ts}`, `modules/{economy.ts,profile.ts,matchmaking.ts,rooms.ts,matchLifecycle.ts,matchResolution.ts,settlement.ts,anticheat.ts,tasks.ts,accountDeletion.ts}`
- Cloud Functions Tests: `functions-animal-battle/test/emulator/backendIntegration.test.ts`, `functions-animal-battle/test/unit/catalogAndScoring.test.ts`, `functions-animal-battle/test/unit/precedenceAndTasks.test.ts`

---

## 4. Exact Files Modified

- `firestore.rules`
- `firestore.test.js`
- `functions-animal-battle/src/modules/economy.ts` (recompiled to `functions-animal-battle/lib/modules/economy.js`)
- `functions-animal-battle/src/modules/rooms.ts` (recompiled to `functions-animal-battle/lib/modules/rooms.js`)
- `functions-animal-battle/src/modules/matchmaking.ts` (recompiled to `functions-animal-battle/lib/modules/matchmaking.js`)
- `functions-animal-battle/src/modules/profile.ts` (recompiled to `functions-animal-battle/lib/modules/profile.js`)
- `functions-animal-battle/test/emulator/backendIntegration.test.ts`

No Android source files, `:combat-core`, `BattleViewModel`, artwork, Living 2.5D Battle World, AdMob, AI, Gradle files, or `metadata.json` were modified.

---

## 5. Before / After SHA-256 Values

| File | Before SHA-256 | After SHA-256 |
| --- | --- | --- |
| `firestore.rules` | `50aff73c63f3e90afa95dd44c5b5795ba12b8f35a8396d2f275c5f1797e31d16` | `df47d34727146246c2e91a7eabc092d1a7716b5f55d71695330bd81c2900aabb` |
| `firestore.test.js` | `88fd9051be80a84d2a2a3c2513060f2dcd0e0ca5bdb400e9c72f39ac6ac1fa53` | `b42ae044a7c38b360821b65bbd5ba54b52c4ad900ed92550fff0193664d01525` |
| `functions-animal-battle/src/modules/economy.ts` | `6c24aed51f19bac90b43dd0d876a6db20c83163597496da41e8b9407ff3fb025` | `cdcf8945caf30b7ff54ec61131fd2aafe668b3c38f290a243bc1b0cd39748d98` |
| `functions-animal-battle/src/modules/rooms.ts` | `0c58a14b22cff068b5b95d87aae93ef467015fafdd2a79f74cc08048fc8eb143` | `390e35c0037ab916ba9c69922202ecfb4dcb812f4779239d6960e523b2516582` |
| `functions-animal-battle/src/modules/matchmaking.ts` | `35a83c3a3e5f2a738a2b0b5eab1cf7e56dae42538b302cc011dda254746d419b` | `756e3bd8c0b4e3c4da0c4836670dee433b59be1525c991c94fa9811403ea525a` |
| `functions-animal-battle/src/modules/profile.ts` | `be18f55ce5a776a9e10e0e4a2a3e301b21f13923b1b5161b4db667f72a04484a` | `c974a4b4f516069903f275364f7f69660ea8233a34d0e6f3498ceab7a3dfff65` |
| `functions-animal-battle/lib/modules/economy.js` | `8f57a013a7c09f63f811872705b99486043c1b75003af41aaa61563cd5482494` | `9b78dced46afe25351379874056eee16b0a826b4df46d64124bb190bdbb6ee6e` |
| `functions-animal-battle/lib/modules/rooms.js` | `f88ffe3d739c72098612df0b8a94cf34bbd439054441e4684dff3b08b3eff86d` | `f00db5600fd86bf33544d0eb8967882d14b3b30f2b00fb604ca25064e3ea50f2` |
| `functions-animal-battle/lib/modules/matchmaking.js` | `608ccacdc7c61422a7457f148d7df90f9018b65751fefe73f49ab571589a0ce6` | `237f3dbbcea8a3db9fad5e9183372af438285f65c5556492fbcdc9ad787b2e81` |
| `functions-animal-battle/lib/modules/profile.js` | `6cf86574ef2a14ac9cb5c308feec9fb0308a0830e2c5462f4e5848035024dcbf` | `2b21d5e3a4e31c225dfe1ca8112dd2999d631de19f7e2853c93bde6b082e823a` |
| `functions-animal-battle/test/emulator/backendIntegration.test.ts` | *(not backed up; test-only append)* | `2ffdc3484fec7609e6a2d1585dc11f4ab05a50bf8b766259e8a93bf4d607b27e` |

---

## 6. Backup Integrity Results

- **Backup Directory:** `.build-outputs/backup_phase3c_security_20261220T021406Z`
- **Previous Backups Preserved Untouched:** `backup_living_world_20261220T014250Z`, `backup_f1_f7_remediation_20261220T015527Z`
- **SHA-256 Verification (`SHA256SUMS.txt`):** **OK** (all 12 backed-up files matched their original hashes exactly).

---

## 7. Security Areas Corrected (S1–S6 & Additional)

- **S1 (Coins & economy):** Server-exclusive `users` writes in Firestore Rules; `readFiniteNonNegativeInt` stops `NaN`/negative coin bypasses in unlocks, upgrades, and AI rewards; AI reward cooldown/daily cap preserved; idempotent match settlement unchanged.
- **S2 (XP, wins, losses, level):** Server-exclusive writes enforced; `recordAiBattleForUid` never modifies `rankPoints` or Ranked `wins`/`losses` and validates `xp`/`level` as finite non-negative integers.
- **S3 (Animal unlocks & upgrades):** `unlockedAnimals` deduplicated and filtered against the 10-fighter catalog; `selectedAnimal` validated on backfill; Option 6B zero-upgrade Ranked enforcement preserved; bounds `[0..10]` enforced.
- **S4 (Online match integrity):** Exact 18-state `FighterActionState` allowlist, stage bounds `X: 70..930` / `Y: 0..1200`, replay-proof equal-`seq` heartbeat check, HP non-healing (`<= cur.p*Hp` and `<= cur.p*MaxHp`), `Super` `[0..100]`, two-distinct-participant invariant, blocked opponent-slot/round-win/completion writes, and double-queue stale waiting cleanup.
- **S5 (Presence & in-battle locking):** Defensive `existing().userId` and `existing().status` checks added; active **and** waiting battle locks enforced against client unlocks; orphaned invite rooms and stuck `in_battle` sender state eliminated via pre-validation + rollback cleanup.
- **S6 (Leaderboard integrity):** Client writes/deletes denied; server creates complete `LeaderboardEntry` documents instead of partial merges; `where("rankPoints", ">=", 0)` query verified against emulator.
- **Additional (Invites, IDs, default-deny):** Accepted invites cannot be deleted by clients; `isValidId` enforced on `users`/`battles`; all 5 moderation collections (`privateRoomLookup`, `rateLimits`, `pairCooldowns`, `anticheatFlags`, `userRestrictions`) remain read- and write-denied.

---

## 8. Trusted Backend Changes & Build Verification

Installed `functions-animal-battle` dependencies from existing `package-lock.json` (`npm ci --prefix functions-animal-battle --no-audit --no-fund`) and ran:

- `npm --prefix functions-animal-battle run lint` — **0 errors**
- `npm --prefix functions-animal-battle run build` (`tsc`) — **0 errors** (`lib/` synchronized with `src/`)
- `npm --prefix functions-animal-battle test` — **11 / 11 unit tests passed (0 failed)**

---

## 9. Emulator Test Breakdown (Firestore Emulator `127.0.0.1:8085`, `--project demo-no-project`)

1. **Firestore Security Rules (`node --test firestore.test.js`):** **5 / 5 test groups passed (0 failed)**
   - Unauthenticated denials across `users`, `battles`, `presence`, `leaderboard`, `invites`, `matches`, and `privateRoomLookup`.
   - Owner read vs cross-user read denial, invalid doc IDs, client write/delete denials across `coins`, `xp`, `level`, `wins`, `losses`, `rankPoints`, `unlockedAnimals`, `selectedAnimal`, `animalUpgrades`, injected fields, `battles` (injection/update/delete), `leaderboard` (read allowed, write/delete denied), and all 5 server-exclusive collections.
   - Presence safe `online`/`offline` toggle, cross-user/delete/extra-field/invalid-status denials, active match lock denial, **waiting** match lock denial, and post-finish unlock allowance.
   - Invites create/update denials, non-participant read/delete denials, accepted-invite delete denial, pending-invite participant delete allowance.
   - Matches private-waiting probing denial, public-waiting read allowance, direct create/join/delete denials, duplicate self-match mutation denial, opponent-slot/round-win/finish/extra-field denials, stale epoch (E-02), regressing `seq` (E-03), excessive `seq` jump (`> +900`), **replayed equal-`seq` mutation denial**, **equal-`seq` pure heartbeat allowance**, HP healing denial, invalid `ActionState` denial, out-of-bounds `X`/`Y` denials, invalid `Super` denial, valid P1 slot sync (including `y=750`), and valid P2 slot sync.
2. **Backend Integration (`npm --prefix functions-animal-battle run test:emulator`):** **5 / 5 tests passed (0 failed)**
   - Existing 4 suites passed (Option 6B + KO/settlement idempotency + `(default)` DB isolation; E-01/E-04a/E-05/E-06/E-07 concurrency; silence-to-disconnect & reaper recovery; private rooms brute-force, invites, anti-collusion, AI daily cap, account deletion).
   - New **Phase 3C** test passed: `NaN` coin balance rejection in unlock/upgrade, strict `opponentAnimal` & `roundsScore` rejection in AI rewards, nonexistent invite target rejection with zero orphaned waiting rooms and sender remaining `online`, and double-queue matchmaking abandoning the stale waiting match cleanly.

*(During initial run, the new `leaderboard` query test caught that `resource.data.rankPoints is int` failed Firestore query-proof analysis for `where("rankPoints", ">=", 0)`. Reverted to `resource.data.rankPoints >= 0` and re-ran both suites green.)*

---

## 10. Android Build & Unit Test Results

Command: `./gradlew :combat-core:test :app:testDebugUnitTest :app:assembleDebug --console=plain`

- **Build:** `BUILD SUCCESSFUL` (53 actionable tasks, all `UP-TO-DATE` because no Android/Kotlin/resource/Gradle files changed).
- **`:combat-core:test`:** `7` tests, `0` failures, `0` errors, `0` skipped.
- **`:app:testDebugUnitTest`:** `88` tests, `0` failures, `0` errors, `0` skipped.
- **Total Android unit tests:** **95 / 95 passed**.

---

## 11. Firestore Rules Expression Complexity Check

Static inspection of the updated `firestore.rules`:

- Total lines: `230` (`197` non-comment, non-blank lines)
- Helper functions: `11`
- Database `get(/databases/...)` calls: **`1`** (limit: `20`)
- Database `exists(/databases/...)` calls: **`1`** (limit: `20`)
- Map `.get(key, default)` calls: `22` (in-memory field reads; do **not** count against database `get()` quota)
- Approximate operator tokens: `297` across the entire file (any single request evaluates only one match branch, well under the `1,000`-expression limit)
- Maximum parenthesis nesting depth: `4`

---

## 12. Debug APK Artifact

- **Path:** `app/build/outputs/apk/debug/app-debug.apk`
- **Size:** `47,021,907` bytes
- **SHA-256:** `34967c286ace519b5ab8205db7955671cf8e9486b7435bb4f6ae5bc331678eeb`
- *(Unchanged from prior verified build because Phase 3C modified only Firestore rules, Cloud Functions backend, and test suites.)*

---

## 13. Verification Scope & Remaining Blockers / Risks

| Layer | Verified Here? | Details / Remaining Risk |
| --- | --- | --- |
| Source code & config | Yes | Full inspection of rules, client repository/sync, and all Cloud Functions modules. |
| Firestore Emulator & Backend | Yes | All rules tests (5/5), backend unit tests (11/11), and backend emulator integration tests (5/5) passed locally. |
| Android build & JVM tests | Yes | `:combat-core` (7/7), `:app` (88/88), and `assembleDebug` succeeded. |
| Live Firebase Console parity | **No** | Not inspected or modified due to strict no-live-deployment prohibition. Live rules/functions may differ from local files. |

**Known Architectural Limitations & Risks:**
1. **Client-authoritative combat (S4):** Hit detection and physics run on the two clients; Firestore Rules cannot independently verify that a reported hit, HP drop, or match outcome reflects legitimate combat. Mitigated by mutual KO claims, 1.2s sync / 6s dispute windows, server KO/time-over floors, server `maxHp`, Option 6B zero-upgrade Ranked, idempotent settlement, pairwise collusion throttling, and forensic flags.
2. **Offline `VS_AI` self-report (S1/S2):** `aboRecordAiBattle` cannot prove offline AI combat occurred; bounded by 25s cooldown, daily cap (`10` matches / `1,100` coins), and zero Ranked impact.
3. **Epoch omission limitation (S4):** In Firestore Rules `update()`, a field omitted from the payload preserves `cur.p1Epoch` and cannot be distinguished from sending the matching `p1Epoch`. Stale non-matching epochs are still rejected when `enforceEpochInSync` is `true`.
4. **Blaze / billing prerequisite:** 2nd-gen Cloud Functions, Cloud Tasks (`onTaskDispatched`), and Cloud Scheduler (`onSchedule`) require Firebase **Blaze** billing before live deployment.
5. **NPM engine warning:** `@firebase/util@1.15.4` prints an `EBADENGINE` advisory on Node `22.24.0` (expects `>=24.12.0` in its metadata); tests and `tsc` ran cleanly.

---

## 14. Manual Firebase Console Steps (Owner Action Required Before Publishing)

1. Open Firebase Console for project **`gen-lang-client-0431487205`** and select database **`ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462`** (do **not** select the Sogo Chat and Meet database).
2. Compare the live published Firestore Rules in the Console against local `firestore.rules` to confirm parity before publishing.
3. Confirm the Firebase project is on the **Blaze** plan if deploying 2nd-gen Cloud Functions, Cloud Tasks, and Cloud Scheduler.
4. When ready to deploy (explicitly outside this phase), deploy **only** targeting the ANIMAL BATTLE ONLINE database and codebase (`functions-animal-battle`), then verify `firestore.indexes.json` composite indexes are active (`READY`).
5. Monitor Cloud Functions logs and `anticheatFlags` after release, and test a real 1v1 match, invite flow, and AI reward flow on physical Android devices against the deployed backend.
6. Confirm App Check enforcement policy (`ABO_ENFORCE_APP_CHECK`) matches your release readiness (Play Integrity configured for release SHA-256).

---

## 15. Explicit No-Deployment Confirmation

**No live Firebase deployment occurred during Phase 3C.**  
No `deploy_firebase`, `rpc_action DeployRules`, `firebase deploy`, Cloud Functions deployment, Firestore rule publication, billing change, live document migration, or change to the Sogo Chat and Meet database (`com.sogo.chatandmeet`) was executed.
