# Animal Battle Online — Official 10 Fighter Artwork & Animation Production Plan

**Status:**
- **10/10 Isolated Base Character PNGs:** **COMPLETE** under `app/src/main/assets/fighters/` (`1024×1024`, `sRGBA` TrueColorAlpha, 8-bit, transparent corners `0,0,0,0`, verified visually on dark slate background).
- **Full Animation Spritesheets (8 remaining fighters + crouch state):** **PLANNED — NOT YET GENERATED.** Do **not** claim animation spritesheets exist for the 8 non-sprite fighters until each strip is rendered, alpha-cleaned, and visually verified in the battle arena.
- **Game Code Integration:** **NOT YET WIRED.** `AnimalRenderer.kt`, `SpriteFighterRenderer.kt`, all 32 existing Lion & Elephant `drawable-nodpi/` sprite strips, combat rules, AI, Firebase/Firestore, matchmaking, online sync, and AdMob remain **100% unchanged**.

---

## 1. Completed Isolated Fighter Assets (`app/src/main/assets/fighters/`)

All 10 renders were generated from the official ABO 10 Fighter Visual Reference Package (plus Lion/Elephant moveset sheet) in a consistent cel-shaded 3D arcade fighting-game style, facing right in a neutral guard stance, head-to-feet visible, with zero text, letters, logos, platforms, shadows, or other characters. Outer white backgrounds (and trapped arm-torso pockets on Gorilla and Hippopotamus) were removed via floodfill so white wraps, teeth, tusks, and ruff fur remain opaque. Each sprite is trimmed, scaled proportionally inside `920×940`, and bottom-aligned inside a `1024×1024` transparent canvas (`-roll +0-32`, feet resting near `y = 992`).

| # | Fighter | Title | File | Format / Alpha | Transparent % | Size (bytes) | SHA-256 |
| -: | --- | --- | --- | --- | ---: | ---: | --- |
| 1 | `LION` | Solar King | `lion.png` | `1024x1024` sRGBA 8-bit | 72.1% | 760,452 | `bcd03684959d2e8c33af8b9fcb67dab2307dcdecc31653a8d9f8e0478e5277c5` |
| 2 | `TIGER` | Savage Claw | `tiger.png` | `1024x1024` sRGBA 8-bit | 69.1% | 764,585 | `290cbd407e422dab88393424dcd416174cdcaa53f43ae7909ebe1bbeb9d47ab6` |
| 3 | `ELEPHANT` | Earth Titan | `elephant.png` | `1024x1024` sRGBA 8-bit | 66.6% | 831,719 | `fda40c4c2db88c86934d0e1811c01e12c52f1ff85defb8fa0a62e8eb7ef80287` |
| 4 | `GRIZZLY_BEAR` | Berserker | `grizzly_bear.png` | `1024x1024` sRGBA 8-bit | 66.0% | 812,140 | `665b66d044bec2f7fa2892219ebc5ccc367d62a22d7707a0911857de82bc4333` |
| 5 | `GORILLA` | Thunder King | `gorilla.png` | `1024x1024` sRGBA 8-bit | 66.8% | 744,683 | `afbdef1c38ebc798aa841bf7e19fece187275617d322aeb1886be991cc03da14` |
| 6 | `CROCODILE` | Death Roll | `crocodile.png` | `1024x1024` sRGBA 8-bit | 58.1% | 1,106,261 | `464110b9f140453f84c4057cd65ceb0be9be6a8bea5421c2c7ba02bc01ea2de1` |
| 7 | `WOLF` | Moon Phantom | `wolf.png` | `1024x1024` sRGBA 8-bit | 70.7% | 772,673 | `fd97627c2fbd345c9d5ceb3d79a92bbe839ce620cf27480ab5c48bb3596972ef` |
| 8 | `BLACK_PANTHER` | Shadow Assassin | `black_panther.png` | `1024x1024` sRGBA 8-bit | 71.4% | 698,534 | `a3b92a822a1781f449e6d8ef9b412254b3952a01cb5e09409f0f82d965765855` |
| 9 | `HIPPOPOTAMUS` | Tidal Destroyer | `hippopotamus.png` | `1024x1024` sRGBA 8-bit | 57.4% | 910,699 | `b088dc16461871749f6cf5de4a7d4e2a299b25715673c86906bc21b274ca8974` |
| 10 | `RHINOCEROS` | Iron Juggernaut | `rhinoceros.png` | `1024x1024` sRGBA 8-bit | 71.2% | 712,732 | `4815b807287771e11556b1b9548565d45ac45965b83dfa57a5a5bd4d94df406d` |

Visual QA contact sheet: `.build-outputs/fighter_art_qa/qa_sheet_dark_v2.png`  
Raw generation sources (moved out of `res/drawable/` so the APK is not bloated): `.build-outputs/fighter_art_qa/raw_sources/`

---

## 2. Existing Renderer Compatibility Inspection

- **`SpriteFighterRenderer.kt`:**
  - `AnimalSpriteCache.supportsSprites(animalId)` currently returns `true` **only** for `AnimalId.LION` and `AnimalId.ELEPHANT`.
  - Strips are decoded from `res/drawable-nodpi/` via `BitmapFactory.decodeResource(resources, resId, opts)` with `inScaled = false` and `ARGB_8888`.
  - Expected layout: **horizontal strip PNG**, square `cellSizePx = bmp.height` (`256×256` per frame for existing strips), `frameCount = bmp.width / cellSizePx`, feet aligned to `SPRITE_BASELINE_FRACTION = 234f / 256f`.
  - Currently mapped `SpriteAnimKey` entries (16): `PORTRAIT`, `IDLE`, `WALK_FORWARD`, `WALK_BACK`, `RUN_DASH`, `JUMP`, `BASIC_1`, `BASIC_2`, `SKILL_1`, `SKILL_2`, `BLOCK`, `DODGE`, `HIT`, `KO_DEFEAT`, `VICTORY`, `SUPER`.
  - **Existing `drawable-nodpi/` strips (32 total, all untouched):**
    - `lion_portrait.png` (`256×256`), `lion_block.png` (`512×256`, 2f), `lion_dodge.png` / `lion_hit.png` (`768×256`, 3f), `lion_super_solar_cataclysm.png` (`1280×256`, 5f), remaining 11 Lion strips (`1024×256`, 4f).
    - `elephant_portrait.png` (`256×256`), `elephant_block.png` (`512×256`, 2f), `elephant_dodge.png` / `elephant_hit.png` (`768×256`, 3f), `elephant_super_worldbreaker_stampede.png` (`1280×256`, 5f), remaining 11 Elephant strips (`1024×256`, 4f).
  - **Assets folder compatibility:** `AnimalSpriteCache` does **not** currently read `app/src/main/assets/fighters/*.png`. It can be cleanly extended in a future integration step using `AssetManager.open("fighters/<id>/<anim>.png")` (or converting finalized strips to `res/drawable-nodpi/`) while keeping `AnimalRenderer.kt` as an automatic fallback for any missing strip.
- **`AnimalRenderer.kt`:**
  - Keeps handling the 8 non-sprite fighters procedurally inside the arena (`drawAnimalCharacter`) and as the portrait fallback inside `AnimalPortraitCanvas`.
  - Do **not** remove or replace `AnimalRenderer.kt` until all strips for a given fighter pass visual and frame-baseline verification.

---

## 3. Standard Animation Spritesheet Specification

Use the exact frame grid already expected by `SpriteFighterRenderer.kt` (optionally extending `SpriteAnimKey` with `CROUCH` and `LAND` later, which currently use transform squash/stretch on `IDLE`/`JUMP`):

- **Cell size:** `256×256` RGBA PNG (source authored at `512×512` per cell, downsampled cleanly to `256×256` for mobile memory).
- **Foot baseline:** `y = 234px` (`SPRITE_BASELINE_FRACTION = 234f / 256f`), horizontally centered on the character torso.
- **Facing:** Right-facing (`+X`); left-facing is mirrored automatically by `drawSingleSpriteCell`.
- **Background:** Pure transparent alpha (`#00000000`); no baked ground shadows (drawn dynamically in `AnimalRenderer.kt`).

| Animation State | Suggested Filename | Frames | Sheet Size | Playback (`selectSpriteFrameIndex`) |
| --- | --- | ---: | --- | --- |
| Portrait / Base | `portrait.png` | 1 | `256×256` | Static portrait / Hub showcase |
| Idle | `idle.png` | 4 | `1024×256` | Loop ~7 fps (subtle breathing/guard bob) |
| Walk Forward | `walk_fwd.png` | 4 | `1024×256` | Loop ~10 fps |
| Walk Backward | `walk_back.png` | 4 | `1024×256` | Loop ~9 fps |
| Run / Dash | `run_dash.png` | 4 | `1024×256` | Loop ~14 fps (forward lean) |
| Jump + Landing | `jump.png` | 4 | `1024×256` | f0 rise (`vy>220`), f1 apex, f2 fall, f3 crouch-land |
| Crouch *(new key)* | `crouch.png` | 2 | `512×256` | Transition into low guard + hold |
| Punch (`BASIC_1`) | `basic1.png` | 4 | `1024×256` | Normalized `progress` (windup, active, follow, recover) |
| Kick (`BASIC_2`) | `basic2.png` | 4 | `1024×256` | Normalized `progress` |
| Block | `block.png` | 2 | `512×256` | Loop ~6 fps |
| Dodge | `dodge.png` | 3 | `768×256` | Normalized `progress` |
| Hit Reaction | `hit.png` | 3 | `768×256` | Normalized `progress` |
| Skill 1 | `skill1.png` | 4 | `1024×256` | Normalized `progress` (see table below) |
| Skill 2 | `skill2.png` | 4 | `1024×256` | Normalized `progress` (see table below) |
| KO / Defeat | `ko_defeat.png` | 4 | `1024×256` | Normalized `progress` (stagger -> collapse -> flat) |
| Victory | `victory.png` | 4 | `1024×256` | Loop ~6 fps |
| Super Attack | `super.png` | 5 | `1280×256` | Normalized `progress` (aura VFX composited dynamically) |

---

## 4. Per-Fighter Move & Visual Consistency Matrix

All animated frames must use each fighter's `app/src/main/assets/fighters/<name>.png` as the locked visual identity reference (exact face, markings, armor, shorts pattern, belt buckle emblem, wraps, tail, and body proportions):

| Fighter | Base Palette / Signature Details | Skill 1 | Skill 2 | Super Attack |
| --- | --- | --- | --- | --- |
| `lion` | Golden fur, orange mane, red/gold shorts, lion buckle | Royal Roar *(sonic wave)* | Lion Pounce *(leap rush)* | Divine Solar Cataclysm |
| `tiger` | Orange/black stripes, white muzzle, crimson/gold shorts, claw guards | Razor Claws *(multi-hit slash)* | Savage Rush *(combo blitz)* | Berserker Fang Storm |
| `elephant` | Slate-grey hide, ivory tusks, royal-blue/gold shorts, gold bracers | Earth Stomp *(ground wave)* | Titan Charge *(1-hit armor)* | Worldbreaker Stampede |
| `grizzly_bear` | Brown shaggy fur, studded leather belt, bronze shorts & wraps | Bear Grapple *(knockdown throw)* | Heavy Maul *(multi-hit)* | Absolute Bear Annihilation |
| `gorilla` | Jet-black/silverback, indigo/cyan shorts, lightning bolt buckle, teal shin braces | Chestquake *(ground wave)* | Thunder Punch *(heavy strike)* | Thunderstorm Impact |
| `crocodile` | Emerald scales, tan belly, spiked tail, swamp-green/bronze shorts, croc buckle | Razor Tail *(tail sweep)* | Death Roll *(1-hit armor spin)* | Abyssal Death Spiral |
| `wolf` | Silver-grey/white fur, ice-blue eyes, navy/cyan shorts, moon buckle | Wolf Howl *(airborne frost wave)* | Phantom Kick *(multi-hit)* | Lunar Tempest |
| `black_panther` | Glossy black/indigo rim, cyan eyes, black/violet shorts, claw buckle | Shadow Claw *(multi-hit)* | Eclipse Dash *(shadow blink)* | Eclipse Phantom Rush |
| `hippopotamus` | Mauve-slate hide, tusks, teal wave shorts, bronze wave buckle | Water Shockwave *(ground wave)* | Aqua Charge *(surge rush)* | Tsunami Devastation |
| `rhinoceros` | Iron-grey hide, twin horns, charcoal/orange shorts, riveted steel buckle, iron gauntlets | Armor Breaker *(guard break)* | Meteor Charge *(heavy rush)* | Apocalypse Horn Impact |

---

## 5. Recommended Safe Integration Workflow

1. **Do NOT crop poster sheets** for animation frames; animate each strip from its locked `assets/fighters/<name>.png` base pose (using Spine/DragonBones/Live2D 2D skeletal rigging, Blender 3D turnaround, or dedicated frame-by-frame spritesheet production).
2. **Keep dynamic combat VFX in Canvas** (shockwaves, lightning arcs, frost crescents, water splashes, hit flashes) so strips stay clean, reusable, and small.
3. **Add `assets/` loading behind a per-fighter capability flag** in `AnimalSpriteCache` only after all 16–17 strips for that fighter exist and pass transparent-edge + baseline (`234/256`) checks.
4. **Verify APK budget:** 10 base `1024×1024` PNGs add ~`8.1 MB` raw (`~8 MB` compressed PNG inside assets). For finalized `256×256` animation strips, target `~0.6–1.5 MB` per fighter (WebP lossless or quantized PNG8 with alpha if keeping APK compact).
5. **Run full verification before retiring any procedural fallback:** Robolectric tests + physical-device 60 FPS frame pacing, hitbox alignment, facing-flip, and multitouch checks.
