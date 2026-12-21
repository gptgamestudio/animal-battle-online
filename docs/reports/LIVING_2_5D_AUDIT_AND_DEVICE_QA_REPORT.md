# ANIMAL BATTLE ONLINE — Living 2.5D Battle World Integration Audit & Device QA Report

**Audit Date:** 2026-12-19  
**Phase Status:** **AUDIT COMPLETE — NOT PRODUCTION-READY** (pending isolated visual/lifecycle fixes and real-device performance & gameplay QA)  
**Scope:** Strictly read-only, non-destructive audit and QA preparation. No source code, `:combat-core`, controls, AI, Firebase, online sync, AdMob, artwork, or backups were modified.

---

## 1. Verification Method Breakdown

| Layer | Status | What Was Actually Checked |
| :--- | :--- | :--- |
| **Source-code inspection** | **Completed** | Direct inspection of runtime wiring, rendering paths, Canvas layer order, state transitions, timers, asset references, allocations, and bitmap memory estimates across all files listed below. |
| **Automated JVM & Robolectric verification** | **Completed (`91/91` passing)** | Executed `:combat-core:test`, `:app:testDebugUnitTest`, and `:app:assembleDebug`. Verifies logic, math, state machines, and headless Compose inflation under Robolectric SDK 36. |
| **Physical-device / Emulator QA** | **NOT PERFORMED (Blocker)** | Container has no Android device, emulator, or `adb` (`which adb emulator` -> `NO_ADB_OR_EMULATOR_AVAILABLE`). No real-GPU rendering, 60 FPS verification, thermal check, or touch-feel validation was performed. |

---

## 2. Actual Files & Classes Inspected

| File | Current SHA-256 | Role Verified |
| :--- | :--- | :--- |
| `app/src/main/java/com/example/ui/arena/LivingWorldEffects.kt` | `181e0563bc8d52a0a419417c27d591c07a16cb0f6b2959433493f47659ddf62e` | `ArenaEffectsQuality`, `detectArenaEffectsQuality`, `FighterIdleProfile` (10 fighters), `computePreFightEntranceOffsetPx`, `computeDampedCameraShakeOffset`, `isFighterBlinking`, `drawClothSashRibbon`, `drawFighterAmbientAura`, `drawArenaCombatReactions` |
| `app/src/main/java/com/example/ui/arena/StageRenderer.kt` | `826b53fb94a6cf613c30e1071df5ce4f447f1033767b7fe7d56c6524179aec7b` | `StageBackdrop`, `ARENA_GROUND_FRACTION = 0.84f`, `drawProceduralStage`, `drawLivingArenaLayers`, `drawDriftingClouds`, `drawSwayingTree`, `drawSwayingPalmTree`, `drawStageParticles` |
| `app/src/main/java/com/example/ui/arena/AnimalRenderer.kt` | `3dd12a96ef0ac418e73f344344837200071931cc6c67b12b6e0bb349f5e95d81` | `AnimalPortraitCanvas`, `drawFighterInArena`, `drawAnimalCharacter`, `drawAnimalTail`, `drawAnimalHead` |
| `app/src/main/java/com/example/ui/arena/SpriteFighterRenderer.kt` | `9f948d63e6b8461185c497490727df70b1094769e9abf8271c19e9a1d6e696e3` | `AnimalSpriteCache`, `drawSpritePortrait`, `drawSpriteFighterInArena`, `drawSingleSpriteCell`, `drawSpriteCharacterVfx`, `selectSpriteFrameIndex` |
| `app/src/main/java/com/example/ui/arena/BattleScreen.kt` | `e3690ecc4b86e8f2f85c7b1165cd0eae54b206ad340c551fd2cb90373a6d0c32` | `BattleScreen`, `computeArenaViewportMetrics`, `PreFightVsBadge`, `PhaseSplashBanner`, `ArcadeControlsDeck`, `VirtualMovementJoystick` |
| `app/src/main/java/com/example/viewmodel/BattleViewModel.kt` | *(unchanged)* | 16 ms game/animation loop (`_animTimeSec`), pause handling, `stopBattle()`, `onCleared()`, online/offline startup |
| `app/src/main/java/com/example/MainActivity.kt` | *(unchanged)* | Route `ROUTE_BATTLE` -> `BattleScreen(...)`, AdMob loser interstitial hook outside combat |
| `combat-core/src/main/kotlin/com/example/battle/BattleEngine.kt` | *(unchanged)* | `BattlePhase` transitions (`WAITING_FOR_PLAYERS`, `VS_SPLASH`, `ROUND_INTRO`, `COUNTDOWN`, `FIGHTING`, `ROUND_KO`, `MATCH_OVER`), `idleCycleSec` updates |

---

## 3. Verified Arena & Fighter Runtime Integration

### A. Six Living Arenas (`StageRenderer.kt` -> `BattleScreen.kt:197`)

| ArenaStage | Static Backdrop Asset | Animated Environmental Layers | `LOW` Quality Scaling |
| :--- | :--- | :--- | :--- |
| `SAVANNA` | `res/drawable/img_arena_savanna_1797064619317.jpg` (`1376x768`, 885K) | Drifting clouds, 2 swaying acacia silhouettes, moving tall grass tufts, rising golden dust particles | Clouds `4→2`, grass `28→14`, particles `22→10` |
| `VOLCANO` | `res/drawable/img_arena_volcano_1797064616999.jpg` (`1376x768`, 764K) | Animated lava veins along floor rim, rising smoke plumes, undulating heat-haze ribbons, rising embers | Plumes `4→2`, heat-haze skipped, particles `22→10` |
| `ICE` | `res/drawable/img_arena_ice_1797064617686.jpg` (`1376x768`, 851K) | Shimmering aurora ribbon, drifting icy ground mist banks, sweeping floor ice gleam, crosswind falling snow | Mist banks `4→2`, particles `22→10` |
| `JUNGLE` | Procedural Canvas (`drawProceduralStage`) | Volumetric light rays, animated waterfall cascade & streaks, waterfall mist pool, swaying vines with leaf clusters, corner fern fronds, rising fireflies | Rays `4→2`, streaks `6→3`, vines `6→4`, ferns `12→6`, particles `22→10` |
| `DESERT` | Procedural Canvas (`drawProceduralStage`) | Pulsing blazing sun, layered dunes, monoliths, drifting haze clouds, sweeping sand-storm curtains, heat-haze waves, blowing sand particles | Clouds `3→2`, gusts `6→3`, heat-haze skipped, particles `22→10` |
| `ISLAND` | Procedural Canvas (`drawProceduralStage`) | Moon glow, ocean surface shimmer reflection, 2-layer rolling wave crests, drifting clouds, 2 swaying palm trees with animated fronds, rising sea spray, coastal particles | Clouds `4→2`, spray `6→3`, particles `22→10` |

### B. Ten Fighters (`LivingWorldEffects.kt` -> `AnimalRenderer.kt` / `SpriteFighterRenderer.kt` -> `BattleScreen.kt:225–250`)

| Fighter (`AnimalId`) | Runtime Renderer Path | Unique Aura Style | `FighterIdleProfile` Connected |
| :--- | :--- | :--- | :--- |
| `LION` | `SpriteFighterRenderer` (`16` `res/drawable-nodpi/lion_*.png` strips) + Canvas VFX | `SOLAR_RAYS` | Yes (`breathRate=2.9`, `tailSwayRate=3.4`, `clothWindAmp=12.0`) |
| `ELEPHANT` | `SpriteFighterRenderer` (`16` `res/drawable-nodpi/elephant_*.png` strips) + Canvas VFX | `EARTH_MOTES` | Yes (`breathRate=2.1`, `tailSwayRate=2.2`, `clothWindAmp=9.0`) |
| `TIGER` | Procedural `AnimalRenderer` | `EMBER_WISPS` | Yes (`breathRate=4.4`, `tailSwayRate=5.6`, `clothWindAmp=14.0`) |
| `GRIZZLY_BEAR` | Procedural `AnimalRenderer` | `FURY_STEAM` | Yes (`breathRate=3.2`, `tailSwayRate=2.6`, `clothWindAmp=10.5`) |
| `GORILLA` | Procedural `AnimalRenderer` | `LIGHTNING_ARCS` | Yes (`breathRate=3.5`, `tailSwayRate=3.0`, `clothWindAmp=11.0`) |
| `CROCODILE` | Procedural `AnimalRenderer` | `AQUA_MIST` | Yes (`breathRate=2.5`, `tailSwayRate=4.1`, `clothWindAmp=8.5`) |
| `WOLF` | Procedural `AnimalRenderer` | `LUNAR_SHARDS` | Yes (`breathRate=4.9`, `tailSwayRate=5.2`, `clothWindAmp=15.5`) |
| `BLACK_PANTHER` | Procedural `AnimalRenderer` | `SHADOW_SMOKE` | Yes (`breathRate=5.1`, `tailSwayRate=6.2`, `clothWindAmp=16.5`) |
| `HIPPOPOTAMUS` | Procedural `AnimalRenderer` | `TIDAL_SPRAY` | Yes (`breathRate=2.3`, `tailSwayRate=2.9`, `clothWindAmp=9.5`) |
| `RHINOCEROS` | Procedural `AnimalRenderer` | `IRON_SPARKS` | Yes (`breathRate=2.7`, `tailSwayRate=3.3`, `clothWindAmp=10.0`) |

**Asset Wiring Confirmation:** `grep` confirmed **zero runtime references** to `app/src/main/assets/fighters/` (`10` isolated PNGs, `7.8 MB`) or `assets/animal_battle_2_5d/` (`122` ornate 2.5D package files). Runtime currently renders `LION`/`ELEPHANT` via the `32` `drawable-nodpi` strips and the other `8` fighters procedurally.

---

## 4. Separation & Preserved Systems Check

- `grep` over `app/src/main/java/com/example/ui/arena/` confirmed zero references to AdMob, Firebase, or direct `:combat-core` mutation.
- `:combat-core` (`CombatCatalog`, `BattleEngine`, `BattleModels`) is untouched; `7/7` parity tests pass.
- Virtual joystick (`movement_joystick`), `A/B/C/D` cross pad (`action_buttons_cross`), Super meter (`super_power_meter`), `countdown_banner_text`, and `phase_splash_banner` test tags and wiring are preserved.
- Pre-fight visual entrance offset returns strictly `0f` during `BattlePhase.FIGHTING`, `BattlePhase.ROUND_KO`, and `BattlePhase.MATCH_OVER`.

---

## 5. Audit Findings & Recommended Non-Destructive Fixes

*(Documented before implementation per owner instruction; **not yet applied**.)*

| ID | Severity | Location | Finding | Recommended Isolated Fix |
| :--- | :--- | :--- | :--- | :--- |
| **F1** | **High** | `BattleScreen.kt:225–259`, `LivingWorldEffects.kt:548–576` | **Super vignette & speed lines draw ON TOP of both fighters**, darkening both characters during `SPECIAL_ATTACK`/`FINISHER` instead of framing them behind the fighters. | Split `drawArenaCombatReactions` into `drawSuperBackdropVfx(...)` (called **before** `drawFighterInArena`) and `drawArenaGroundReactions(...)` (called **after** fighters for foot dust/debris). |
| **F2** | **Medium** | `BattleScreen.kt:191–195` | **Camera shake exposes black background seam:** `offset { IntOffset(shakeX, shakeY) }` shifts `StageBackdrop` up to `±14 px` horizontally / `±8 px` vertically without overscan padding/scale. | Apply a subtle `graphicsLayer { scaleX = 1.04f; scaleY = 1.04f; translationX = shakeX.toFloat(); translationY = shakeY.toFloat() }` on the shaken world `Box` (still clipped inside `battle_arena_viewport`), eliminating edge gaps and avoiding layout re-measures on shake ticks. |
| **F3** | **Medium** | `LivingWorldEffects.kt:304–325` | **Countdown entrance snapping:** During `COUNTDOWN`, `slideFraction` steps discretely on integer banner text (`5→4→3→2→1`: `0.88→0.52→0.24→0.08→0`), and `WAITING_FOR_PLAYERS` rests near `0.12` then jumps back out to `0.88` when countdown hits `"5"`. | Pass continuous phase elapsed/remaining time (or `phaseTimerSec` / smooth `animateFloatAsState` inside `BattleScreen`) so fighters glide monotonically inward without snapping outward at `"5"`. |
| **F4** | **Medium** | `BattleViewModel.kt:114, 157, 197, 260, 1107`, `LivingWorldEffects.kt:304–314` | **Rematch & Round 2/3 entrance skipped:** `_animTimeSec` is never reset on match start, so rematches and Rounds 2–3 start with `animTimeSec >= 1.1f` and `computePreFightEntranceOffsetPx` evaluates to `0f` immediately. | Drive `VS_SPLASH`/`ROUND_INTRO` entrance from `battle.phaseTimerSec` (available right in `BattleState`!) instead of global `animTimeSec`. Zero changes needed in `BattleViewModel`. |
| **F5** | **Medium** | `AnimalRenderer.kt:204`, `SpriteFighterRenderer.kt:185`, `BattleEngine.kt:690` | **Idle phase discontinuity:** `BattleEngine` resets `idleCycleSec = 0f` outside `IDLE`. Renderers compute `if (idleCycleSec > 0f) idleCycleSec else animTimeSec`, causing a 1-frame phase jump from `animTimeSec` back to `0.016f` when entering `IDLE`. | Use `animTimeSec + spec.id.ordinal * 0.73f` as a continuous clock for ambient breathing/sway/blink (or blend cleanly using `idleCycleSec`). |
| **F6** | **Medium** | `SpriteFighterRenderer.kt:62–89, 139`, `AnimalRenderer.kt:38` | **Bitmap cache duplication & no explicit disposal:** All `32` `drawable-nodpi` strips total **`29.00 MB` decoded ARGB_8888 RAM** (plus `~4 MB` per decoded `1376x768` arena JPG). Each `AnimalPortraitCanvas` for Lion/Elephant creates a separate `AnimalSpriteCache` instance instead of sharing one app-level cache, and caches are never trimmed on low-memory callbacks. | Share a single cache instance (or pass `spriteCache` into `AnimalPortraitCanvas` inside `BattleScreen`) and add `onTrimMemory`/LRU or portrait downsampling where appropriate. |
| **F7** | **Low/Med** | `StageRenderer.kt` & `LivingWorldEffects.kt` | **Per-frame allocations in `Canvas`:** New `Path()` and `Brush.radialGradient`/`horizontalGradient` instances are allocated every frame inside draw loops (rays, dunes, vines, aurora, heat haze, palm fronds, cloth ribbon, lunar shards, auras, Super vignette). On weaker Android devices this can cause avoidable GC pauses. | Hoist reusable `Path` objects via `remember` (or per-`DrawScope` scratch helper) and reuse static/semi-static `Color` lists where practical. |
| **F8** | **Low** | `BattleScreen.kt:858–895` | **`PreFightVsBadge` narrow-screen overflow risk:** `Row` has `p1Name`, `VS`, `p2Name`, and `stageTitle` with no `weight(1f, fill = false)` on fighter names; long player names on `320–360dp` portrait phones could clip `stageTitle` or `p2Name`. | Wrap `p1Name` / `p2Name` with `Modifier.weight(1f, fill = false)` or put `stageTitle` on a crisp second line below the matchup row. |
| **F9** | **Low** | `BattleViewModel.kt:383–386`, `StageRenderer.kt:304–315` | **Pause behavior & DPI scaling:** (a) `_animTimeSec` increments even when an offline match is paused, so weather/lava/idle loops keep running during Pause (acceptable if intended, otherwise gate on `!_isPaused`). (b) `SAVANNA` grass blades & stage particles use raw px constants (`bladeH = 14f..29f`, `radius = 2f..6f`) which appear smaller on `xxhdpi`/`xxxhdpi` displays than on `mdpi`. | Multiply pixel-sized stage particle/grass metrics by `(h / 400f).coerceIn(0.8f, 2.2f)` and confirm desired pause behavior on device. |

---

## 6. Automated Test Results & Build Artifacts

**Command executed:** `./gradlew :combat-core:test :app:testDebugUnitTest :app:assembleDebug --console=plain` (`BUILD SUCCESSFUL`)

- **`:combat-core:test` (1 suite):** `7 tests, 0 failures, 0 errors`
  - `CombatCoreParityTest`: 7/7
- **`:app:testDebugUnitTest` (11 suites):** `84 tests, 0 failures, 0 errors`
  - `AdMobMonetizationTest`: 6/6
  - `BattleEngineTest`: 17/17
  - `ExampleRobolectricTest`: 13/13
  - `ExampleUnitTest`: 1/1
  - `LivingBattleWorldTest`: 6/6
  - `Phase1APrivateRoomFlowTest`: 8/8
  - `Phase3ARobolectricValidationTest`: 4/4
  - `Phase3AValidationTest`: 9/9
  - `Phase3BR1SecurityAlignmentTest`: 5/5
  - `Phase3BR2SecurityAndGameplayTest`: 7/7
  - `TenFightersCombatTest`: 8/8
- **Grand Total:** **`91 tests, 0 failures, 0 errors`**

### Debug APK Artifact
- **Path:** `app/build/outputs/apk/debug/app-debug.apk`
- **Size:** `46,906,155` bytes (`44.73 MB`)
- **SHA-256:** `f22ea1a29639f0df2e3399c333cbf3155d2e1e6b06b71faf5f2b9cc24290c7c0`

### Backup Integrity
- **Directory:** `.build-outputs/backup_living_world_20261220T014250Z/`
- **`sha256sum -c SHA256SUMS.txt`:** `4/4 OK` (`AnimalRenderer.kt`, `BattleScreen.kt`, `SpriteFighterRenderer.kt`, `StageRenderer.kt`)

---

## 7. Known Issues & Unresolved Blockers

1. **No Physical Device / Emulator / ADB Access:** Real-GPU rendering, 60 FPS frame pacing, touch latency, heat throttling, and visual inspection across all 6 stages and 10 fighters cannot be executed in this container.
2. **Art-Pipeline Gap (Separate from Living 2.5D Code):** `8` of `10` fighters still render with procedural geometry (`AnimalRenderer.kt`), and `3` of `6` arenas (`JUNGLE`, `DESERT`, `ISLAND`) are procedural backdrops while `SAVANNA`/`VOLCANO`/`ICE` use painted JPGs. The `10` ornate 2.5D armored character masters in `assets/animal_battle_2_5d/` are not yet rigged into multi-frame runtime strips (Blender/Krita/Inkscape unavailable in container).
3. **Audit Findings F1–F9:** Listed above; F1 (Super vignette layer ordering), F2 (camera shake edge seam), and F3–F5 (transition smoothness) should be resolved before real-device sign-off.

---

## 8. Real-Device QA Checklist & Profiling Guide

### Target Device Matrix
- **Tier A (Mid/High-end, `STANDARD` quality):** >4 CPU cores, non-low-RAM Android 12–15 phone (e.g., Pixel 7/8 or Samsung Galaxy A54/S23).
- **Tier B (Entry / Lower-RAM, `LOW` quality):** `≤4` CPU cores or `ActivityManager.isLowRamDevice == true` Android 10–13 device.
- **Form factors:** Narrow portrait (`320–360dp` width), standard portrait (`393–412dp`), short landscape (`<460dp` height), and foldable/tablet.

### Exact Profiling Commands (run on host with connected device via USB/ADB)
```bash
# 1. Install debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 2. Reset frame stats before each 60-second battle run
adb shell dumpsys gfxinfo <applicationId> reset

# 3. After battle (include Super + KO + Arena transitions), capture frame pacing
adb shell dumpsys gfxinfo <applicationId> framestats > gfx_run.txt

# 4. Capture memory footprint (PSS / Graphics / Bitmaps)
adb shell dumpsys meminfo <applicationId> > mem_run.txt

# 5. Check thermal status & battery temperature before and after 3 consecutive matches
adb shell dumpsys thermalservice
adb shell dumpsys battery | grep temperature

# 6. Optional: Record Perfetto trace in Android Studio Profiler (CPU + GPU + Memory + Frame Lifecycle)
```

### Pass/Fail QA Checklist

- [ ] **FPS & Frame-Time Consistency:** Average **≥58 FPS** (`STANDARD` on Tier A; `LOW` on Tier B), 95th percentile frame time **≤16.6 ms**, janky frames **<3%**, zero multi-frame freezes during Super activation or KO.
- [ ] **Memory Usage:** Steady PSS across 5 back-to-back matches (rematches + switching Lion/Elephant/procedural fighters and all 6 arenas). Confirm no monotonic bitmap growth when toggling between Hub and Battle. Watch specifically for Lion+Elephant matches (`29.00 MB` decoded sprite pool + arena JPG).
- [ ] **CPU / GPU Load & Heat:** Record battery temp before and after 3 full best-of-3 matches (~10–15 min continuous). Verify no aggressive thermal throttling or frame drops below 50 FPS; inspect Android Studio CPU Profiler for GC spikes caused by per-frame `Path`/`Brush` allocations.
- [ ] **`LOW` Quality Verification:** Confirm particle counts, mist/plumes, grass blades, and skipped heat-haze ribbons activate properly on Tier B hardware, and that combat clarity remains sharp.
- [ ] **All 6 Arenas Visual Check:**
  - `SAVANNA`: drifting clouds, acacia sway, grass motion, dust, scale readability on `xxhdpi`/`xxxhdpi`.
  - `JUNGLE`: canopy rays, waterfall stream & mist pool, vines, corner ferns, fireflies.
  - `ICE`: aurora ribbon, ground mist banks, sweeping ice gleam, diagonal snow.
  - `VOLCANO`: lava veins pulsing along floor, smoke plumes, heat-haze waves, embers.
  - `DESERT`: sun halo pulse, sand-storm curtains, heat haze, blowing sand.
  - `ISLAND`: moon glow, shimmer reflection, 2-layer waves, palm fronds, sea spray.
- [ ] **All 10 Fighters Visual Check:** Verify unique breathing, head/ear/tail sway, eye blink, cloth ribbon, stance shift, and species-specific ambient aura on every fighter; verify grounded feet shadow alignment across idle, crouch, jump, landing, knockdown, and victory.
- [ ] **Pre-Fight, VS, Countdown & Transitions:**
  - Online match: `WAITING FOR PLAYERS` -> `1..5` -> `FIGHT!` (check for jump/snap when entering `"5"` — see F3).
  - Offline VS AI & Training: `VS_SPLASH` -> `ROUND_INTRO` -> `FIGHT!`, plus Rematch and Rounds 2–3 (check F4).
  - Narrow screen (`320–360dp`) with long usernames: verify `PreFightVsBadge` does not clip or overflow (see F8).
- [ ] **Combat, Super, KO & Victory:**
  - Heavy attacks / skills / landings trigger dust/splash puffs and debris aligned to feet.
  - Super Attack: verify character visibility against vignette/speed lines (see F1).
  - Camera shake: verify viewport edges show zero black seam gaps (see F2).
  - Verify winner does **not** see an interstitial ad; losing player ad triggers only after match completion.
- [ ] **Controls & Gameplay Preservation:** Test virtual joystick 8 directions + guard hold + crouch, A/B/C/D cross buttons, multi-touch `A+B`, `Forward+B`, `Forward+C`, `NEED 50% SUPER`, pause/resume, and online sync stability.

---

## 6. F1–F7 Targeted Remediation Verification (2026-12-20)

**Status:** **Remediation F1–F7 implemented and unit/Robolectric verified (`95/95` passing). Still NOT production-ready until physical Android device QA, visual inspection, and 60 FPS/memory/thermal profiling are completed.**

### Changes Applied (F1–F7 Only)

- **F1 — Super Vignette Layering:** Split `drawArenaCombatReactions` into `drawSuperBackdropVfx(...)` and `drawArenaGroundReactions(...)` in `LivingWorldEffects.kt`, and reordered `BattleScreen.kt` so Super vignette and radial speed lines draw strictly **behind** both fighters while landing dust, shockwaves, and debris draw in front. Fixed Super focal `fx` alignment to include the active fighter's entrance `visualOffsetPx`.
- **F2 — Camera-Shake Edge Seams:** Replaced `.offset { IntOffset(shakeX, shakeY) }` on the shaken world `Box` in `BattleScreen.kt` with `.graphicsLayer` overscan scaling (`1f + maxOf(abs(shakeX)*2.4f/W, abs(shakeY)*2.4f/H)`) + GPU translation, preventing exposed edge seams and avoiding per-frame layout passes.
- **F3 — Countdown Entrance Snap-Out:** Added `computePreFightEntranceFraction(...)` in `LivingWorldEffects.kt` so `WAITING_FOR_PLAYERS` holds near `0.78f ± 0.03f` (matching `COUNTDOWN "5"`), and smoothed transitions inside `BattleScreen.kt` via `animateFloatAsState` (`tween(650ms, LinearOutSlowInEasing)` while pre-fight, strictly `0f` outside pre-fight).
- **F4 — Rematch & Round 2–3 Entrance:** Driven `VS_SPLASH` and `ROUND_INTRO` progress from `battle.phaseTimerSec` instead of global `animTimeSec` (without modifying `BattleViewModel` or `:combat-core`), so rematches and Rounds 2–3 always replay the entrance glide cleanly.
- **F5 — Idle Phase Resets:** Replaced `if (idleCycleSec > 0f) idleCycleSec else animTimeSec` with continuous `animTimeSec + ordinal * 0.73f` in both `SpriteFighterRenderer.kt` and `AnimalRenderer.kt`, eliminating 1-frame phase jumps on combat-to-idle transitions while preserving all 10 distinct `FighterIdleProfile`s.
- **F6 — Shared Bitmap Cache & Safe Lifecycle:** Converted `AnimalSpriteCache` to a thread-safe process-wide singleton (`getShared(context)`, `ConcurrentHashMap`, `missingKeys`, synchronized double-checked decoding, `ComponentCallbacks2` non-destructive `clearReferencesSafely()` with zero `bitmap.recycle()` calls). Threaded the shared `spriteCache` instance through `ArcadeTopHud` -> `FighterHudSide` -> both `AnimalPortraitCanvas` calls in `BattleScreen.kt`.
- **F7 — Per-Frame Canvas Allocations:** Added per-composition `ArenaCanvasScratch` (`rememberArenaCanvasScratch()`) and static gradient color stop lists in `LivingWorldEffects.kt` and `StageRenderer.kt`. Passed `scratchPath` through `StageBackdrop`, `drawProceduralStage`, `drawLivingArenaLayers`, `drawSwayingPalmTree`, `drawFighterInArena`, `drawSpriteFighterInArena`, `drawAnimalCharacter`, `drawClothSashRibbon`, `drawFighterAmbientAura`, `drawAnimalTail`, and `drawAnimalHead` (removing 5 procedural `Path().apply` allocations in `AnimalRenderer.kt` as well).

### Pre-Fix Backups Verified

- `.build-outputs/backup_f1_f7_remediation_20261220T015527Z/` — **5/5 OK** (`AnimalRenderer.kt`, `BattleScreen.kt`, `LivingWorldEffects.kt`, `SpriteFighterRenderer.kt`, `StageRenderer.kt` match baseline SHA-256 values from Section 2/above).
- `.build-outputs/backup_living_world_20261220T014250Z/` — **4/4 OK** (`sha256sum -c` passed).

### File Checksums (Before vs After SHA-256)

| File | Before SHA-256 | After SHA-256 |
|---|---|---|
| `app/src/main/java/com/example/ui/arena/AnimalRenderer.kt` | `3dd12a96ef0ac418e73f344344837200071931cc6c67b12b6e0bb349f5e95d81` | `7a35b53ef1c11542e81cfed551a38215c9a1353e30e577dc1f14cd644d217436` |
| `app/src/main/java/com/example/ui/arena/BattleScreen.kt` | `e3690ecc4b86e8f2f85c7b1165cd0eae54b206ad340c551fd2cb90373a6d0c32` | `ebe1aaaab70d0a7fddf04e5ef258fd9fb3e84ed60fd5d12afb96e03f28f47175` |
| `app/src/main/java/com/example/ui/arena/LivingWorldEffects.kt` | `181e0563bc8d52a0a419417c27d591c07a16cb0f6b2959433493f47659ddf62e` | `3ecb5f06c69264091b1974fe691f0f2e6f295e64e50a6fe2f62a254c94f98e88` |
| `app/src/main/java/com/example/ui/arena/SpriteFighterRenderer.kt` | `9f948d63e6b8461185c497490727df70b1094769e9abf8271c19e9a1d6e696e3` | `460d8765312223a9e605149c592c5645388d06d7ca850f9e595adcd1720d2f6a` |
| `app/src/main/java/com/example/ui/arena/StageRenderer.kt` | `826b53fb94a6cf613c30e1071df5ce4f447f1033767b7fe7d56c6524179aec7b` | `c5479896ebfc316524305d3df8d0a7e360c55de2fcf8740dd45ca9c114dff820` |
| `app/src/test/java/com/example/LivingBattleWorldTest.kt` | *(baseline 6 tests)* | `686954ef365e37aaddb477fab2bb779d9da38df9df94f5cbf252f5eeac515200` |

### Untouched Areas Verified

- `:combat-core`, `BattleViewModel.kt`, virtual joystick & `A/B/C/D` controls, AI, Firebase/Firestore/online sync, AdMob, `res/drawable-nodpi/`, `app/src/main/assets/fighters/`, `assets/animal_battle_2_5d/`, and both backup directories were **not** modified.

### Gradle Build & Test Results

Command: `./gradlew :combat-core:test :app:testDebugUnitTest :app:assembleDebug --console=plain` — **`BUILD SUCCESSFUL in 46s`** (0 failures, 0 errors).

| Module | Suite | Tests | Fail | Err | Skipped |
|---|---|---|---|---|---|
| `:combat-core` | `com.example.battle.CombatCoreParityTest` | 7 | 0 | 0 | 0 |
| `:app` | `com.example.AdMobMonetizationTest` | 6 | 0 | 0 | 0 |
| `:app` | `com.example.BattleEngineTest` | 17 | 0 | 0 | 0 |
| `:app` | `com.example.ExampleRobolectricTest` | 13 | 0 | 0 | 0 |
| `:app` | `com.example.ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `:app` | `com.example.LivingBattleWorldTest` *(+4 F1–F7 tests)* | 10 | 0 | 0 | 0 |
| `:app` | `com.example.Phase1APrivateRoomFlowTest` | 8 | 0 | 0 | 0 |
| `:app` | `com.example.Phase3ARobolectricValidationTest` | 4 | 0 | 0 | 0 |
| `:app` | `com.example.Phase3AValidationTest` | 9 | 0 | 0 | 0 |
| `:app` | `com.example.Phase3BR1SecurityAlignmentTest` | 5 | 0 | 0 | 0 |
| `:app` | `com.example.Phase3BR2SecurityAndGameplayTest` | 7 | 0 | 0 | 0 |
| `:app` | `com.example.TenFightersCombatTest` | 8 | 0 | 0 | 0 |
| **TOTAL** | **12 suites** | **95** | **0** | **0** | **0** |

### Debug APK Output

- **Path:** `app/build/outputs/apk/debug/app-debug.apk`
- **Size:** `47,021,907` bytes
- **SHA-256:** `34967c286ace519b5ab8205db7955671cf8e9486b7435bb4f6ae5bc331678eeb`

### Remaining Risks & Out-of-Scope Items

- **F8 (Open):** `PreFightVsBadge` narrow-screen (`320–360dp`) row weight / long username layout left untouched (out of F1–F7 scope).
- **F9 (Open):** Pause behavior / DPI scaling polish left untouched (out of F1–F7 scope).
- **Minor Compiler Warning:** `SpriteFighterRenderer.kt:135–136` uses deprecated `ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL` and `TRIM_MEMORY_COMPLETE` constants (functional today; consider replacing with `TRIM_MEMORY_BACKGROUND` / `TRIM_MEMORY_UI_HIDDEN` in a future cleanup).
- **Unused Art Assets:** `app/src/main/assets/fighters/` (10 PNGs) and `assets/animal_battle_2_5d/` (122 files) remain unreferenced at runtime and untouched.
- **Residual Performance Risk:** `Brush.radialGradient(...)` and `Color.copy(...)` inside hot Canvas draw loops still allocate small Kotlin objects each frame; profile allocation rate in Android Studio CPU/Memory Profiler on Tier B hardware.
- **No Device/Emulator Verification:** Real-device visual verification, GPU overdraw inspection, 60 FPS frame pacing, memory trim testing (`am send-trim-memory`), and thermal runs have **not** been executed in this cloud container.

### Updated Device QA Additions (for Physical Device Testing)

- [ ] **F1 Super Readability Check:** Trigger Super Attacks for all 10 fighters across all 6 arenas and confirm neither sprite is darkened or covered by the backdrop vignette or radial lines.
- [ ] **F2 Shake Seam Check:** Trigger max camera shake (heavy hits, Supers, volcano slam) on edge-to-edge notch/cutout phones; confirm zero black/dark viewport gaps on all 4 edges.
- [ ] **F3/F4 Entrance Continuity:** Confirm online `WAITING_FOR_PLAYERS` -> `"5..1"` -> `FIGHT!` glides smoothly inward with no snap-out, and offline rematch / Round 2–3 replay the entrance slide cleanly.
- [ ] **F5 Idle Continuity:** Rapidly switch between idle, attacks, hit stun, and back to idle on both sprite and procedural fighters; verify zero 1-frame breathing/sway jump.
- [ ] **F6 Trim-Memory Check:** Trigger `adb shell am send-trim-memory <applicationId> RUNNING_CRITICAL` (or background/foreground pressure) mid-session and confirm clean reload without crashes or recycled-bitmap errors.

