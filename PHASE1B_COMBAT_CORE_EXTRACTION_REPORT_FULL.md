# ANIMAL BATTLE ONLINE — PHASE 1B
## SHARED PURE-KOTLIN COMBAT CORE EXTRACTION REPORT

**Target Android Application:** `com.aistudio.animalbattle.kxmpzq` (namespace `com.example`)  
**Phase / Scope:** Phase 1B — Shared Pure-Kotlin `:combat-core` Module Extraction (Local Implementation Only)  
**Protected Sibling App:** `com.sogo.chatandmeet` (untouched)  
**Protected Firebase / GCP Backend:** Project `gen-lang-client-0431487205`, database `ai-studio-android-animalba-e59b50fb-cbd6-46f4-b271-21c7a7ee0462` (`functions-animal-battle/`, `firestore.rules`, `firestore.indexes.json`, `firebase.json` untouched; no Cloud Run, WebSocket, or Phase 2A work performed)  
**Completion Timestamp (UTC):** `2026-12-18T13:22:30Z`

---

## 1. Executive Summary

Phase 1B extracted all deterministic 1v1 fighting engine logic, runtime combat state models, arcade AI controller, and fighter/stage catalog/stat formulas into a standalone, pure Kotlin/JVM Gradle module **`:combat-core`** with **zero Android, Compose, UI rendering, Firebase, networking, or coroutine dependencies**.

- `:combat-core` compiles and executes its own pure-JVM JUnit test suite independently (`./gradlew :combat-core:compileKotlin :combat-core:test`: **7/7 tests passed, 0 failures, 0 errors**).
- `:app` depends cleanly on `project(":combat-core")` (`+--- project :combat-core`) with **zero circular dependencies** and **zero duplicate combat classes** (originals under `app/src/main/java/com/example/battle/` were deleted after byte-for-byte verification).
- Compose UI rendering (`AnimalRenderer.kt`, `StageRenderer.kt`, `FighterSelectScreen.kt`) preserves exact visual parity via UI adapter extension properties in `app/src/main/java/com/example/model/CombatUiAdapters.kt`.
- Full Android build (`compile_applet`) succeeded, and the entire `:app` JVM + Robolectric test suite (`./gradlew :app:testDebugUnitTest`) passed **61/61 tests (0 failures, 0 errors)** across all 8 test classes (**68/68 total tests passed across `:combat-core` + `:app`**).
- All 3 extracted combat engine files (`BattleEngine.kt`, `BattleModels.kt`, `AiFighterController.kt`) are **byte-for-byte identical** to the pre-extraction originals—no combat formulas, physics, timings, hitboxes, cooldowns, or game balance were altered.

---

## 2. Pre-Change Backup Manifest & Integrity Verification

All 11 modified/moved source files were backed up prior to editing at:  
`/.build-outputs/backup_phase1b_20261218T131221Z/` (`SHA256SUMS.txt`, **11/11 OK** verified via `sha256sum -c`).

| Backup Relative Path | Original Size (bytes) | Original SHA-256 |
| --- | ---: | --- |
| `settings.gradle.kts` | 560 | `5f8788575b6e3922c998b7c00c2b005ea2bdd6e4670835c6432b5c3d0858bab9` |
| `build.gradle.kts` | 361 | `aae50bb56871bbe6495e5fad0c011ae00ba6da06678ed4b5f7299bbf296a7f54` |
| `gradle/libs.versions.toml` | 7,173 | `c0da6af14dc4a2fb90cb576de32378cc083fa0d0c9a422c01c6d3c4514f4a9e0` |
| `app/build.gradle.kts` | 5,772 | `92331daf82e633274845755e290af762e8649ed91af7e1352cdbc18afbfb117` |
| `app/src/main/java/com/example/model/GameModels.kt` | 19,218 | `b0172309a8cad35e84840bb60a8ff68b9a4f53c16a1fe34146049a8a86dafb3d` |
| `app/src/main/java/com/example/battle/BattleEngine.kt` | 65,685 | `65f6fbff7fa032618d1518f824ce2dbf8a12797064b8b958c5d7c10db7f22477` |
| `app/src/main/java/com/example/battle/BattleModels.kt` | 5,209 | `5ad70ea497f0cd158e4d117c60d831af708e050580e16c52e3d0da1bc8356a96` |
| `app/src/main/java/com/example/battle/AiFighterController.kt` | 6,960 | `0a175ef53d77b0dd95cd8f6fdb8512f876cca0dffe9c047d88ee75e76c0597a6` |
| `app/src/main/java/com/example/ui/FighterSelectScreen.kt` | 22,306 | `2e7042a536d0c59be2a4f5cad870c23135ad5393f41f8cecb3bb323add4dcf03` |
| `app/src/main/java/com/example/ui/arena/StageRenderer.kt` | 9,430 | `5f177f8b4ae5480f116896ebd99007e14355498a15bd59a8480b941429a5efe3` |
| `app/src/main/java/com/example/ui/arena/AnimalRenderer.kt` | 24,547 | `96ad1b996fe67d5c048bca15991cbf2240ccf9981604928835080d061c1ae93a` |

Prior backups preserved and re-verified intact (`sha256sum -c SHA256SUMS.txt`):
- `.build-outputs/backup_pre_r2_20261217T154329Z/` (19/19 OK)
- `.build-outputs/backup_phase1a_20261218T120404Z/` (5/5 OK)

---

## 3. Dependency Audit & Extraction Design

### Part A Platform Dependency Audit
Prior to extraction, `app/src/main/java/com/example/battle/{BattleEngine,BattleModels,AiFighterController}.kt` already contained **zero** Android, Compose, or Firebase imports (using only Kotlin stdlib `kotlin.math.*` / `kotlin.random.Random` and `com.example.model`).  
The sole coupling inside combat domain models was in `app/src/main/java/com/example/model/GameModels.kt`, which coupled:
1. `androidx.compose.ui.graphics.Color` directly inside `ArenaStage` (`skyTop`, `skyBottom`, `floorColor`, `accentColor`) and `AnimalSpec` (`primaryColor`, `secondaryColor`, `accentColor`), alongside
2. Firebase/Firestore DTOs (`@Keep` / `@PropertyName` on `UserProfile`, `BattleRecord`, `PresenceEntry`, `ChallengeInvite`, `OnlineMatch`, `ModerationStatus`, `LeaderboardEntry`).

### Decoupling & UI Adapter Strategy
1. Created pure-Kotlin `combat-core/src/main/kotlin/com/example/model/CombatCatalog.kt` containing `AnimalId`, `ArenaStage` (storing `Long` ARGB hex color fields: `skyTopHex`, `skyBottomHex`, `floorColorHex`, `accentColorHex`), `GameMode`, `AiDifficulty`, `AnimalSpec` (storing `primaryColorHex`, `secondaryColorHex`, `accentColorHex`), `AnimalUpgradeLevels`, `FighterComputedStats`, and `AnimalCatalog`.
2. Moved `BattleEngine.kt`, `BattleModels.kt`, and `AiFighterController.kt` verbatim into `combat-core/src/main/kotlin/com/example/battle/`, then deleted the 3 originals under `app/src/main/java/com/example/battle/` so there is one canonical combat source of truth and zero duplicate class definitions.
3. Created `app/src/main/java/com/example/model/CombatUiAdapters.kt` providing Compose `Color` extension properties (`ArenaStage.skyTop/skyBottom/floorColor/accentColor` and `AnimalSpec.primaryColor/secondaryColor/accentColor`) and imported those extensions into the 3 UI callers (`FighterSelectScreen.kt`, `StageRenderer.kt`, `AnimalRenderer.kt`).
4. Scoped `app/src/main/java/com/example/model/GameModels.kt` to Firebase/Firestore persistence DTOs only (`Color` import removed).

---

## 4. Modified, Created, and Removed File Inventory

### Newly Created Files (`:combat-core` & `:app` Adapter)
| Path | Size (bytes) | SHA-256 | Notes |
| --- | ---: | --- | --- |
| `combat-core/build.gradle.kts` | 304 | `063612287fb7edcecb31d18233d3533fa95795d1a27d32b587ddc621fa6b074b` | Pure `org.jetbrains.kotlin.jvm` + Java 11 target + `libs.junit` test dep only |
| `combat-core/src/main/kotlin/com/example/model/CombatCatalog.kt` | 12,949 | `66a50d963ff0c7137f7b52bb2a299d818f9710292a8684546ee1718e233a9a98` | Pure Kotlin fighter catalog, stages, modes, stats, upgrades |
| `combat-core/src/main/kotlin/com/example/battle/BattleEngine.kt` | 65,685 | `65f6fbff7fa032618d1518f824ce2dbf8a12797064b8b958c5d7c10db7f22477` | Byte-for-byte identical to original `app/.../BattleEngine.kt` |
| `combat-core/src/main/kotlin/com/example/battle/BattleModels.kt` | 5,209 | `5ad70ea497f0cd158e4d117c60d831af708e050580e16c52e3d0da1bc8356a96` | Byte-for-byte identical to original `app/.../BattleModels.kt` |
| `combat-core/src/main/kotlin/com/example/battle/AiFighterController.kt` | 6,960 | `0a175ef53d77b0dd95cd8f6fdb8512f876cca0dffe9c047d88ee75e76c0597a6` | Byte-for-byte identical to original `app/.../AiFighterController.kt` |
| `combat-core/src/test/kotlin/com/example/battle/CombatCoreParityTest.kt` | 20,810 | `dd4c497e501a4e7c6f61cc39999da464d4884e80376899711ce89c0551f96400` | Pure-JVM JUnit4 behavior parity test suite (7 comprehensive tests) |
| `app/src/main/java/com/example/model/CombatUiAdapters.kt` | 511 | `7292a29e1f0b6a2e211ee942320459f43a57a47cf1683937db6c2dff0e97ca40` | Compose `Color` adapter extensions for `ArenaStage` & `AnimalSpec` |

### Modified Existing Files
| Path | Size (bytes) | SHA-256 | Change Summary |
| --- | ---: | --- | --- |
| `settings.gradle.kts` | 584 | `760fd303074b7208f64641eba2d7a4b162c4588066623992b5fe3742f946b808` | Added `include(":combat-core")` |
| `build.gradle.kts` | 406 | `28251cd0e6dc082c58e7ec22b193946b3ed963246396cc67e1f953a11d865b46` | Added `alias(libs.plugins.kotlin.jvm) apply false` |
| `gradle/libs.versions.toml` | 7,246 | `f45f65b83f096d6934a09ff2999c591723136f1bc42c7be0bae07cd859a2570d` | Added `kotlin-jvm` plugin alias |
| `app/build.gradle.kts` | 5,814 | `ba36b1c36266152b923920cfd403313ae87f8c6509966061a0b8be3c002fa1da` | Added `implementation(project(":combat-core"))` |
| `app/src/main/java/com/example/model/GameModels.kt` | 6,105 | `158f13baebd2b994b02abd089dbeafd03cc10edc6e59557096d8f57e82e7a6d0` | Retained Firebase DTOs; removed extracted combat catalog & Compose import |
| `app/src/main/java/com/example/ui/FighterSelectScreen.kt` | 22,448 | `e045f7531500e4fdcc19de64e06b41956af5763aac4bc92ae3dc322bf57eea35` | Imported `CombatUiAdapters` Compose color extensions |
| `app/src/main/java/com/example/ui/arena/StageRenderer.kt` | 9,570 | `14bbbdcaee62685a6a2e4fb2bb9381bb10b56eff37bab9a683d5b011de9d9c83` | Imported `CombatUiAdapters` Compose color extensions |
| `app/src/main/java/com/example/ui/arena/AnimalRenderer.kt` | 24,662 | `fb5510da1d50ab70980bdd25ce0738b90d047c2585bf4ae6898fe0a46c876374` | Imported `CombatUiAdapters` Compose color extensions |

### Removed Duplicate Originals (`:app`)
- `app/src/main/java/com/example/battle/BattleEngine.kt`
- `app/src/main/java/com/example/battle/BattleModels.kt`
- `app/src/main/java/com/example/battle/AiFighterController.kt`

---

## 5. Module Dependency Graph & Purity Verification

1. **`./gradlew :combat-core:dependencies --configuration compileClasspath --console=plain`**:
   ```
   Project ':combat-core'
   compileClasspath - Compile classpath for 'main'.
   \--- org.jetbrains.kotlin:kotlin-stdlib:2.4.21
        \--- org.jetbrains:annotations:13.0
   ```
2. **`./gradlew :app:dependencies --configuration debugCompileClasspath --console=plain | grep -E 'project :'`**:
   ```
   +--- project :combat-core
   ```
3. **Forbidden Import Scan (`grep -rnIE 'import\s+(android|androidx|com\.google\.firebase|kotlinx\.coroutines|io\.ktor|retrofit2|okhttp3)\.' combat-core/src`)**:
   - Result: `ZERO_FORBIDDEN_IMPORTS` (exit code 0 cleanly confirmed).
4. **Duplicate Class Scan (`grep -rnE 'class BattleEngine|enum class BattlePhase|enum class FighterActionState|class AiFighterController|enum class AnimalId|enum class ArenaStage|enum class GameMode|object AnimalCatalog' app/src combat-core/src`)**:
   - Result: All 8 core symbols are defined strictly once inside `combat-core/src/main/kotlin/...`. Zero duplicates in `app/src`.

---

## 6. Build & Behavior Parity Test Verification

### Commands & Observed Outputs
1. **Android Applet Compilation (`compile_applet`)**:
   - Result: `Build succeeded - the applet is compiled`
2. **Independent `:combat-core` & `:app` Full Test Execution**:
   - Command: `./gradlew :combat-core:compileKotlin :combat-core:test :app:testDebugUnitTest --rerun-tasks --console=plain`
   - Result: `BUILD SUCCESSFUL in 1m 2s` (`37 actionable tasks: 37 executed`)

### Exact XML Test Counts
- **`:combat-core:test`** (`combat-core/build/test-results/test/TEST-com.example.battle.CombatCoreParityTest.xml`):
  - `com.example.battle.CombatCoreParityTest`: **7 tests, 0 failures, 0 errors, 0 skipped**
  - Coverage:
    - 10-animal / 6-stage catalog, `FighterComputedStats`, `AnimalUpgradeLevels.fromMap` clamping, upgrade costs, XP curves, wire fallbacks.
    - Movement (`WALK_FORWARD`, `WALK_BACK`, `RUN_DASH` w/ `0.94f` frame-1 damping), stage boundary clamping (`STAGE_LEFT = 70f..STAGE_RIGHT = 930f`), gravity jump arc, `MIN_BODY_SEPARATION = 66f` pushbox.
    - Hitbox reach/height windows, cooldowns (`normalCooldownSec`, `skill1CooldownSec`, etc.), non-prototype Skill guard.
    - Damage formula (`100 / (100 + def * 0.55)`), minimum 4 damage floor, hold-back auto-guard & explicit block (`0.22f` chip), Dodge `0.25f` i-frames & `1.6f` cooldown.
    - Super meter passive `+25%` every `20s` (cap `100%`), `< 50%` rejection (`"NEED 50% SUPER"`), `-50%` cost, all 10 unique animal Supers (including Black Panther `+110f` blink).
    - KO, Double KO, Time Over HP% tiebreak, Best-of-3 round transitions, synchronized countdown gating (`WAITING_FOR_PLAYERS -> COUNTDOWN 1..5 -> FIGHTING`), and `buildOutcomeSummary` rewards across modes.
    - Lion hit-confirm chains (`Solar Fist x2 -> Rising Kick`), Elephant `Titan Charge` 1-hit `[0.28..0.64)` armor absorption vs 2nd-hit interrupt, and `AiFighterController` determinism with `Random(42)`.
- **`:app:testDebugUnitTest`** (`app/build/test-results/testDebugUnitTest/*.xml`):
  - `com.example.BattleEngineTest`: 17 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.ExampleRobolectricTest`: 10 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.ExampleUnitTest`: 1 test, 0 failures, 0 errors, 0 skipped
  - `com.example.Phase1APrivateRoomFlowTest`: 8 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.Phase3ARobolectricValidationTest`: 4 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.Phase3AValidationTest`: 9 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.Phase3BR1SecurityAlignmentTest`: 5 tests, 0 failures, 0 errors, 0 skipped
  - `com.example.Phase3BR2SecurityAndGameplayTest`: 7 tests, 0 failures, 0 errors, 0 skipped
  - **`:app` Subtotal:** **61 tests, 0 failures, 0 errors, 0 skipped**
- **Combined Grand Total:** **68/68 JVM tests passed (0 failures, 0 errors, 0 skipped)**.

---

## 7. Unchanged Scope Confirmation & Next Phase Readiness

- **Game Modes Preserved:** `VS_AI`, `TRAINING`, `ONLINE_CASUAL`, `PRIVATE_ROOM`, and `ONLINE_RANKED` all compile and pass existing tests against `:combat-core` without functional changes.
- **Zero Backend / Cloud / Sibling Impact:** `functions-animal-battle/`, `firestore.rules`, `firestore.indexes.json`, `firebase.json`, Cloud Run, and `com.sogo.chatandmeet` remain untouched.
- **Phase 1B Boundary:** WebSocket transport and server-authoritative combat execution were intentionally NOT implemented in this phase. `:combat-core` is now ready for Phase 2A consumption by a JVM/Ktor authoritative combat server when authorized.
