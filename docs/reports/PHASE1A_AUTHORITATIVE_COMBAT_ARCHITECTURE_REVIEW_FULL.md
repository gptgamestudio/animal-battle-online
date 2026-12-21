# ANIMAL BATTLE ONLINE — PHASE 1A: AUTHORITATIVE COMBAT ARCHITECTURE REVIEW (DOCUMENTATION ONLY)

**Document Status:** Documentation-Only Security & Gameplay Architecture Design Review (Phase 1A Part D)  
**Scope Rule:** Design review only. **Zero** authoritative combat server code, Cloud Functions changes, Firestore Rules changes, or deployments were made in Phase 1A.  
**Target Codebase Analyzed:**
- Android Client Simulation & Sync: `app/src/main/java/com/example/battle/BattleEngine.kt` (1,523 lines), `BattleModels.kt` (187 lines), `viewmodel/BattleViewModel.kt` (1,049 lines), `model/GameModels.kt` (547 lines), `data/GameRepository.kt`
- Firestore Security Rules: `firestore.rules` (192 lines)
- Firebase Cloud Functions v2 Backend: `functions-animal-battle/src/modules/matchLifecycle.ts`, `matchResolution.ts`, `settlement.ts`, `anticheat.ts`, `matchmaking.ts`, `config/catalog.ts`

---

## 1. Executive Summary & Current Trust Boundary

Phase 3B R2 Gate A hardened **account progression, economy, matchmaking, option-6B stats normalization, KO/time-over/disconnect settlement precedence, Elo updates, pairwise collusion throttling, and ranked moderation cooldowns** on Firebase Cloud Functions v2 + Cloud Tasks.

However, **frame-by-frame combat simulation during active rounds remains client-side**:
1. Both devices independently run `BattleEngine.step(...)` at ~60 Hz (`delay(16L)`, clamped `dt in 0.004f..0.045f` in `BattleViewModel.startLoop()`, further clamped `0.001f..0.05f` in `BattleEngine.step()`).
2. Each client writes only its own slot fields (`p1Seq`, `p1Action`, `p1X`, `p1Y`, `p1Hp`, `p1Super`, `p1LastSeenAt` or `p2*` equivalents) to `matches/{matchId}` every `0.09f` seconds (~11.1 Hz) or on important actions (`NORMAL_ATTACK`, `HEAVY_ATTACK`, `JUMP_ATTACK`, `SKILL_1`, `SKILL_2`, `RUN_DASH`, `DODGE`, `SPECIAL_ATTACK`, `FINISHER`, `ROUND_KO`, `MATCH_OVER`).
3. Each device applies hits locally against its smoothed copy of the opponent (`x = remoteFighter.x * 0.45f + remoteX * 0.55f`, `hp = minOf(remoteFighter.hp, remoteHp)` except on newer epoch) and reports `SELF_KO`, `OPPONENT_KO_CLAIMED`, or `ALIVE` via `aboReportRoundKo`.

### What Current Protections Already Mitigate vs. What Remains Vulnerable

| Attack Vector | Current R2 Protection | Residual Vulnerability Under Client Simulation |
|---|---|---|
| Inflated Coins/XP/Rank/Stats | Server-exclusive `users/{uid}` writes + `resolveServerFighterSnapshot` (Ranked forced to `0` upgrades, `baseHp`) | An attacker still earns legitimate server Elo/rewards if they manipulate combat outcome to win rounds. |
| Instant Fake KO / Fake Time-Over | `roundFloorMs`: R1 `9,000ms` KO / `305,000ms` time-over; R2/R3 `7,050ms` KO / `303,050ms` time-over; `OPPONENT_KO_CLAIMED` checked via 6.0s `DISPUTE_WINDOW` | After `9,000ms`, a rooted/patched client can report `OPPONENT_KO_CLAIMED` against an active opponent (forcing `disputed`, denying winner Elo) or run silent damage/HP freeze to win legitimately timed rounds. |
| Self-Healing or Stat Overflow in Sync Doc | `firestore.rules` `canUpdateActiveSlotAsP1`/`P2`: `0 <= p*Hp <= min(p*MaxHp, cur.p*Hp)` (monotonic non-increasing HP), `p*Super in 0..100`, `p*X in 0..1000`, `p*Y in -50..600`, `p*Seq in cur..cur+900` | Rules **cannot stop a client from never decreasing its own `p*Hp`** (freezing HP at `maxHp`), refusing to send `SELF_KO`, teleporting within `[0..1000]`, bypassing cooldowns, or spamming attacks/supers locally. |
| Mutual Full-HP Dispute Farming | `anticheatFlags` + `userRestrictions` (`>= 5` distinct disputed opponents & `>= 30%` dispute rate over 7d, or `>= 3` mutual full-HP disputes) -> 2h/12h/24h Ranked cooldown | Detection is **probabilistic & post-hoc** across multiple matches rather than deterministic per-hit proof within the match itself. |

**Architectural Conclusion:** For casual or peer social play (`ONLINE_CASUAL`, `PRIVATE_ROOM`), client-simulated combat backed by R2 dispute/moderation controls is cost-effective and playable. For **`ONLINE_RANKED`** competitive integrity, the authoritative source of truth for **player inputs -> physics -> hitboxes -> HP/Super/cooldowns -> round outcome** must move to a **server-authoritative combat loop**.

---

## 2. Clean Separation: Client-Side Responsibilities vs. Server-Authoritative Responsibilities

| Layer / Feature | Remains Client-Side (Android App) | Must Become Server-Authoritative (`ONLINE_RANKED`) |
|---|---|---|
| **Rendering & Audio** | Canvas/Compose arena rendering, sprite/vector procedural pose animation, sky/floor stage theming (`SAVANNA`..`ISLAND`), SFX/BGM. | Never on server. |
| **Cosmetic VFX & UI Polish** | `HitSpark`, `FloatingCallout`, `trailingHp` red damage-bar smoothing, `screenShake`, `hitStopSec` visual pause, button press highlights, joystick visual knob. | Triggered reactively from authoritative server combat events/deltas (`hitConfirmed`, `blocked`, `armorAbsorbed`, `superActivated`). |
| **Local Responsive Feel (Prediction & Interpolation)** | Sampling local `BattleInputState` at 60 Hz; optimistic local movement/wind-up prediction (reconciled against server ack `inputSeq`); buffering inputs (`pendingPunch/Kick/...`); interpolating remote fighter pose between server snapshots. | Server holds canonical `(x, y, vx, vy, hp, superMeter, action, actionTimerSec, cooldowns)` and rejects/reconciles illegal client divergence. |
| **Hitbox & Damage Calculation** | Non-authoritative prediction (optional visual spark only if unconfirmed or purely confirmed by server ack) + `VS_AI` / `TRAINING` local full simulation. | All melee active windows (`evaluateMeleeHit`), projectile spawns/collisions (`ProjectileWave`), block/back-guard checks (`isBlocked` 22%/30% chip), Elephant Skill 2 armor (`55%` chip, 1 hit), `defenseMitigation = 100 / (100 + def * 0.55)`, `finalDamage >= 4`. |
| **Movement & Physics Integration** | Display-only prediction + interpolation (`x`, `y`, facing). | Gravity (`2150f`), horizontal speeds (`moveSpeedPxPerSec = 240 + spd*2.4`), stage clamp (`70f..930f`), `MIN_BODY_SEPARATION = 66f` pushbox, dodge i-frames (`0.25s`, `1.6s` CD), Lion/Elephant Skill 2 phase velocities. |
| **Timers, Cooldowns, Super & Rounds** | Countdown display rendered from server clock anchor + monotonic tick count. | 5.0s pre-fight lock, 300s round timer, `+25` Super regen every `20s`, `>= 50` Super consumption, all move cooldowns (`normalCooldownSec`, `heavyCooldownSec`, `jumpAttackCooldownSec`, `specialCooldownSec`, `dodgeCooldownSec`, `skill1CooldownSec`, `skill2CooldownSec`), KO & `time_over` evaluation, Best-of-3 round transitions. |
| **Match Settlement, Progression & Moderation** | Display server-provided outcome (`serverP1Coins`, `xp`, `rankDelta`, `winnerUid`). | Firestore transaction `settleMatchInTx()` triggered directly by authoritative game server / settlement service using signed service credentials—eliminating client `aboReportRoundKo` and `aboClaimTimeOver` trust in Ranked. |

---

## 3. Detailed Review Across the 9 Mandatory Architecture Areas

### A. Hit Validation & Damage Calculation

**Current State (`BattleEngine.kt:1249-1432`):**
- Attacker runs `evaluateMeleeHit` and `maybeSpawnSkillOrSuperEffect` locally using deterministic formulas against its local view of `defender.x/y/action/invulnSec`.
- `defender.hp` is only reduced on Defender's Firestore field `p*Hp` when Defender's own device decides it got hit and pushes `pushCombatSlotSync`. Because Firestore rules check `p1Hp <= cur.p1Hp` for P1's own updates, P1 cannot damage P2 directly in Firestore, and P2 can refuse to report damage taken.

**Authoritative Ranked Design:**
1. **Server-Owned Health & Hitbox Evaluation:** Clients NEVER submit HP values or damage numbers in Ranked. Clients submit **timestamped/sequenced input frames** (`BattleInputState`).
2. **Deterministic Damage Portability:** Extract `BattleEngine` physics/combat math (currently pure Kotlin with zero Android UI dependencies—verified in `BattleEngine.kt` imports) or compile an identical deterministic Kotlin/JVM (`Ktor`/Cloud Run) or TypeScript fixed-point/float32-matched module. **Key Recommendation:** Running the **exact shared Kotlin `BattleEngine` core inside a JVM-based Cloud Run authoritative match server (e.g., Ktor WebSockets)** guarantees **bit-for-bit identical mechanics, hit windows, Elephant armor phases (`0.28..0.64`), Lion pounce phases (`0.24..0.60`), and combo cancels** without maintaining two diverging implementations in Kotlin + TypeScript.
3. **Hit Confirmation Event Stream:** When the server tick detects `evaluateMeleeHit` or `ProjectileWave` impact, it updates authoritative `p1.hp`, `p2.hp`, `p1.superMeter`, `p2.superMeter`, `comboCount`, and broadcasts a compact authoritative hit event + snapshot delta to both players.
4. **Elimination of `disputed` Matches in Authoritative Ranked:** Because the server computes every HP decrement, `SELF_KO` vs `OPPONENT_KO_CLAIMED` conflicts disappear in server-authoritative Ranked matches. Every KO is unambiguous (`p1.hp <= 0` or `p2.hp <= 0` on server).

---

### B. Movement, Positioning & Hitbox Validation

**Current State (`BattleEngine.kt:1084-1115`, `firestore.rules:25-31`):**
- Firestore rules only check bounding box invariants (`0 <= x <= 1000`, `-50 <= y <= 600`), not velocity (`dx/dt`), jump gravity curves, pushbox collisions (`MIN_BODY_SEPARATION = 66f`), or whether `x` jumped 500 px in 1 frame.

**Authoritative Ranked Design:**
1. **Zero Position Authority on Client:** Client sends **intent bits** (`moveLeft`, `moveRight`, `jumpPressed`, `runDashPressed`, `dodgePressed`, `blockHeld`, attack button triggers)—never `(x, y, vx, vy)`.
2. **Server Kinematics & Pushbox Resolution:** The server integrates `integratePhysics(f, fixedDt)` at fixed `dt = 1/60s` (`16.667ms`) or `1/30s` (`33.333ms` with sub-step `2 x 16.667ms`), clamping `STAGE_LEFT = 70f .. STAGE_RIGHT = 930f`, applying `GRAVITY = 2150f`, and resolving `resolveBodyPushbox` centrally so both clients always agree on spacing and corner traps.
3. **No-Teleport & Anti-Air Guarantees:** Because Black Panther's Special blink (`x + dir * 110f`), Lion Pounce (`vx = dir * 480f`), and knockbacks (`knockback` up to `360f`) execute exclusively on the server, teleport hacks and out-of-range hit spoofing become impossible by construction.
4. **Client Reconciliation:** Client predicts its own movement locally from the same `BattleEngine` physics step; when a server state packet arrives for `ackInputSeq`, if `abs(clientX - serverX) > threshold` (e.g. `12f`–`20f`) or `hp/action` diverges due to an opponent hitstun/knockback the client hadn't seen yet, client snaps/lerps from server state at `ackInputSeq` and replays buffered unacknowledged local inputs.

---

### C. Input Sequencing, Serialization & Replay / Injection Protection

**Current State:**
- Active round sync relies on `p1Seq` / `p2Seq` bounded in Firestore Rules to `[cur.p*Seq .. cur.p*Seq + 900]` and `p1Epoch` / `p2Epoch` lock.
- While `BattleViewModel` already builds `BattleInputState` (12 booleans), those inputs stay local and are never validated server-side.

**Authoritative Ranked Design:**
1. **Compact Input Wire Schema:** Serialize per-tick (or input-change + keepalive) packets as a small binary/JSON struct (or packed 16-bit bitmask):
   - `matchId` (bound on authenticated WebSocket handshake via Firebase ID Token + App Check token)
   - `epoch: UInt16` (issued by `aboAcquireMatchSessionEpoch` / room join, invalidating stale/duplicate sessions)
   - `inputSeq: UInt32` (strictly monotonic `lastSeq + 1`, sliding window redundancy e.g. last 3 input frames per UDP/WS message if needed)
   - `inputMask: UInt16` (12 bits for the 12 flags in `BattleInputState`)
   - `clientTick: UInt32` (diagnostic only — server ignores wall-clock claims for simulation timing)
2. **Server Anti-Injection & Rate-Limiting:**
   - Strictly enforce **max 1 `BattleInputState` consumed per server simulation tick** (60 ticks/sec max, plus small jitter buffer of 2–4 ticks).
   - Reject duplicate, out-of-order (`inputSeq <= lastProcessedSeq`), or future-burst (`inputSeq > expectedTick + maxLeadTicks`) frames so a client cannot speed-hack (`dt` manipulation) or rapid-fire 100 attacks in 1 second.
   - Bind socket connection to `(uid, matchId, slot 1|2, epoch)` via Firebase Admin `verifyIdToken` + App Check verification on HTTP/WebSocket upgrade, preventing cross-player input spoofing.
   - Require `combatUnlocked` (`phase == FIGHTING`) on server before executing any non-idle action, neutralizing pre-FIGHT early-hit cheats (`COUNTDOWN 1..5`).

---

### D. Match Timers, Round Transitions & Super-Meter / Cooldown Integrity

**Current State:**
- Countdown (`5_000ms`), R1 (`9,000ms` KO floor / `305,000ms` time-over floor), and R2/R3 (`7,050ms` KO floor / `303,050ms` time-over floor) are enforced coarsely on Cloud Functions via timestamps (`countdownStartedAt`, `round2StartedAt`, `round3StartedAt`).
- Inside a round, **all cooldowns** (`normalCooldownSec 0.20..0.26s`, `heavyCooldownSec 0.46..0.52s`, `dodgeCooldownSec 1.6s`, `skill1 1.8..2.2s`, `skill2 2.2..2.6s`, `specialCooldownSec 1.6s`), **20-second `+25%` Super regeneration**, **hit-confirm combo cancels**, and **exact 300.0s remaining round clock** run only on devices.

**Authoritative Ranked Design:**
1. **Single Server Match Clock:** The authoritative room server runs the fixed-tick loop using its monotonic clock (`System.nanoTime()`), stepping through:
   - `WAITING_FOR_PLAYERS` (wait up to connection grace timeout) -> `COUNTDOWN` (`5.0s`) -> `ROUND_INTRO` -> `FIGHTING` (`300.0s` active timer) -> `ROUND_KO` (`1.9s` slow-mo/KO pose) -> next round (`ROUND_INTRO`) or `MATCH_OVER`.
2. **Server-Enforced Cooldowns & Meter:** `superMeter` increments (`+25` per `20.0s`, `+12/+18` attacker, `+8/+10` defender) and `>= 50` deduction happen strictly inside the server simulation. Zero cooldown bypasses or infinite-Super exploits remain possible.
3. **Elimination of Clock Drift Exploits:** Device `wallClockMs()` or `System.nanoTime()` speedup (rooted time-dilation tools like GameGuardian) has **zero effect** on server round timer, passive Super ticks, or attack speed—if a client sends ticks 2x fast, the excess inputs simply overflow the jitter queue and are dropped/clamped to 1 tick per `16.67ms`.

---

### E. Disconnects, Reconnects & Grace Window Timeout Authority

**Current State (`matchResolution.ts`, `matchmaking.ts`):**
- Disconnection relies on 2.5s `aboHeartbeat` HTTP callable + Firestore doc sync updates touching `p*LastSeenAt`, with `12.5s` (both ready) or `18.5s` (initial join) disconnect thresholds and Cloud Tasks delayed wakeups (`sync` 1.2s, `dispute` 6.0s -> awaiting disconnect).

**Authoritative Ranked Design:**
1. **Transport-Level Liveness + Application Heartbeat:**
   - WebSocket server detects socket close / missed pings within **2–3 seconds** cleanly, yet **still preserves the R2 UX grace window (`12.5s` before forfeit/disconnect loss)** to tolerate transient mobile handoffs (Wi-Fi <-> 5G switches).
   - During the grace window, the disconnected player's fighter holds `IDLE`/neutral on the server (no AI takeover in Ranked), while the opponent sees a non-blocking `"RECONNECTING OPPONENT..."` HUD countdown.
2. **Seamless Epoch Reconnect:**
   - Reconnecting client calls `aboAcquireMatchSessionEpoch` (or exchanges a signed room reconnect token + bumped `epoch`), closes any zombie socket for the old `epoch`, and receives a **full authoritative snapshot** (`roundNumber`, `p1/p2RoundWins`, `roundTimerSec`, `hp`, `superMeter`, `x/y`, cooldowns, `roundHistory`).
3. **Safety Fallback via Firestore + Cloud Tasks:**
   - The Cloud Run room instance writes a single coarse checkpoint to Firestore at **match start, round transitions, and final settlement** (or if the Cloud Run container crashes unexpectedly, Cloud Tasks / `getActiveMatch` falls back to R2 recovery/draw-safe handling so matches never strand `in_battle` presence).

---

### F. Ranked Settlement, Elo Integrity & Forensic Evidence

**Current State (`settlement.ts:380-750`, `anticheat.ts`):**
- `settleMatchInTx()` in Cloud Functions is already strong once given trustworthy `(winnerUid, finishReason, p1RoundWins, p2RoundWins, roundHistory)`. It computes rewards from `ONLINE_PAYOUTS`, Elo via `computeEloDelta`, `pairCooldowns`, `leaderboard`, `users/{uid}/battles/{matchId}`, and cleans up `presence`.

**Architectural Integration with Authoritative Ranked Server:**
1. **Reuse `settleMatchInTx()` Directly:** Do **not** reinvent economy/Elo/collusion logic. Have the authoritative match server either:
   - Execute the settlement transaction via a dedicated **internal Cloud Run / Cloud Functions settlement endpoint authenticated by IAM (OIDC service account) + Cloud Tasks idempotent backup**, OR
   - Write signed combat summary (`schemaVersion: 3`, `authoritativeServerId`, `matchStats`) and invoke the exact TypeScript `settleMatchInTx()` logic.
2. **Server-Computed `maxCombo` and `damageDealt` Rewards:** Currently Android `BattleViewModel.emitOutcomeOnce()` fills `damageDealt` and `maxCombo` locally; once the combat engine runs on server, even match statistics (`p1DamageDealt`, `p2DamageDealt`, `p1MaxCombo`, `p2MaxCombo`) become 100% authentic.
3. **Replay / Forensic Log for Appeals & Anomaly Audits:** Record compressed input logs (`(tick, p1Mask, p2Mask)` — roughly ~20–40 KB per 3-minute Bo3 match!) in Cloud Storage / TTL-backed forensic store when anomalies trigger (e.g., abnormal disconnect rate, improbable win streaks, repeated frame-perfect input macros). Any match can be re-verified deterministically by replaying inputs through `BattleEngine`.

---

### G. Latency, Tick Rate & Transport Strategy (Firestore vs. Dedicated Server)

#### Why Firestore Document Sync Cannot Scale to True Server-Authoritative Combat
Firestore is an ACID document database optimized for state persistence and ~1 Hz–5 Hz sync, **not** 20–60 Hz action-fighting input streams:
1. **Latency:** Firestore write + snapshot fan-out typically adds **80–250+ ms RTT** even before simulation, compared to **25–80 ms RTT** on a persistent WebSocket / UDP channel.
2. **Cost Explosion:** At 30–60 writes/sec across two players (`60–120` writes/sec + `120` reads/sec per match), a single 3-minute Ranked match would incur **`~21,600` Firestore writes + `~21,600` reads** (~$0.05/match vs ~$0.0005 on a WebSocket room server — **~100x costlier**) plus risk hitting **Firestore's 1 write/sec sustained soft limit on a single document** (`matches/{matchId}`)! Even today's 11 Hz P1+P2 writes (`~22` writes/sec on one `matches/{matchId}` doc) can experience contention and elevated tail latency under burst load.

#### Recommended Transport & Simulation Architecture

| Option | How It Works | Verdict for Animal Battle Online |
|---|---|---|
| **1. Firestore Polling / Doc Updates (Current)** | Clients write `matches/{matchId}` at ~11 Hz. | **Keep ONLY as temporary fallback / non-combat metadata.** Unviable for server-authoritative combat (1-doc write contention + high RTT + prohibitive read/write billing). |
| **2. Pure Deterministic Lockstep (P2P)** | Clients exchange only inputs and freeze if remote packet is late. | **Reject for Ranked.** Exposes player IPs, stalls horribly on mobile 4G/5G jitter, and still lets a tampered peer inspect memory or drop packets selectively to dodge losses. |
| **3. Dedicated Stateful Authoritative Tick Server (Cloud Run WebSockets + Shared Kotlin `BattleEngine`)** | Clients stream `BattleInputState` over TLS WebSocket (or Ktor WS); server steps `BattleEngine` at fixed `60 Hz` internal sim (`dt = 1/60s`, stepping `2x` per `33.3ms` network broadcast tick = `30 Hz` snapshots). | **RECOMMENDED PRIMARY ARCHITECTURE for `ONLINE_RANKED`.** Lowest implementation risk (reuses existing `BattleEngine` logic), clean separation from Firestore doc limits, natural support for client prediction + snapshot interpolation, runs cleanly on GCP Cloud Run (already in the project's Google Cloud stack, `gen-lang-client-0431487205`). |

#### Latency, Bandwidth & Cost Modeling (Recommended Option 3)
- **Simulation vs. Network Broadcast Rate:**
  - Server internal simulation tick: **60 Hz** (`16.67 ms` fixed step) — preserves exact `BattleEngine.kt` frame timings (`0.25s` punch, `0.26s` dodge, `dt` clamps) without rebalancing animals or combos.
  - Network snapshot broadcast rate: **30 Hz** (`33.33 ms`, sending state every 2 sim ticks) + immediate flush on KO/Hit/RoundTransition.
  - Client sends input changes immediately + keepalive at max **30–60 Hz** (16 bytes payload; with WebSocket framing ~30 bytes -> `< 2 KB/s` upstream per player, `< 4 KB/s` downstream).
- **Cloud Run Concurrency & Cost Estimates:**
  - Each `BattleState` is lightweight in-memory (`< 4 KB`). One `1 vCPU / 512 MB` Cloud Run instance with `--session-affinity` and WebSocket concurrency (e.g., `max-concurrent-requests = 200`, i.e., **100 concurrent 1v1 matches** per container) easily handles 100 active rooms at `< 15%` CPU.
  - At Cloud Run pricing, 100 concurrent matches for an entire hour (~1,500–2,000 matches) consumes roughly **1 vCPU-hour + 0.5 GiB-hour** plus modest egress (< 30 MB/match bidirectional), keeping per-match infra cost orders of magnitude below Firestore per-frame document writes.
  - **Min-instances = 1** during peak hours avoids JVM cold-start stalls (especially with GraalVM native / trimmed Ktor Netty/CIO container).
- **Mobile Lag Compensation / UX Tuning:**
  - Local client runs **1–2 frame input buffer + optimistic local animation/movement prediction** against server `ackInputSeq`.
  - Remote fighter renders **1-snapshot (~33 ms) interpolation** rather than harsh snapping.
  - Matchmaking (`matchmaking.ts`) can optionally prefer regional affinity / latency buckets once player concurrency grows.

---

### H. Abuse, Desync & Tampering Prevention

Moving simulation to the server eliminates the top mobile cheating classes directly while leaving specific edge cases to harden:

1. **Speed Hack / Clock Manipulation:** Server ticks exclusively off its own monotonic `System.nanoTime()`. Fast-forwarding device clock merely overflows the client input queue (capped at `<= 4` buffered future frames; extras dropped).
2. **HP Freeze / One-Hit Kill / Stat Injection:** Client holds **zero write authority** over `hp`, `maxHp`, `attack`, `defense`, `speed`, or `superMeter`. Room server loads fighter snapshot exclusively from Firestore / server match doc created by `findOrCreatePublicMatchForUid` (`resolveServerFighterSnapshot`).
3. **Ghost KO / `disputed` Spam / Elo Loss Dodging:** Client `aboReportRoundKo` is **disabled for `schemaVersion: 3` authoritative Ranked matches**. Only the room server writes round/match completion. Disconnecting to dodge a losing match triggers the standard 12.5s server disconnect loss (`finishReason = "disconnect"`).
4. **Cooldown / Hitbox Extension / Teleportation:** Server validates every `BattleInputState` through the canonical `BattleEngine` cooldown timers (`applyFighterInput`), reach (`reach = 106f..132f`), and stage clamping (`70f..930f`).
5. **Input Macro / Bot Prevention (Post-Simulation Telemetry):** Server tracks input entropy / sub-16ms inhuman perfect-react ratios across matches into `anticheatFlags` (non-fatal telemetry initially -> review queue) without false-positive mid-match disconnects.
6. **Firebase App Check + Room Session Token:** WebSocket `/ws/match` requires BOTH valid Firebase Auth ID token (`uid` verified as `player1Uid` or `player2Uid` of `matchId`), a valid single-use/epoch-bound HMAC `roomJoinToken` minted during matchmaking, and Play Integrity / App Check verification (once App Check enforcement is enabled for production).

---

### I. Phased Migration Plan (Zero Disruption to Casual, Private Room, VS AI, or Training)

The existing `BattleViewModel` already separates transport synchronization from rendering (`BattleScreen.kt` observes only `BattleState`), and Firestore matches already carry `schemaVersion` (`1` vs `2`). Introducing `schemaVersion = 3` + `authorityMode = "server_tick"` allows clean, reversible rollout:

1. **Phase 1B (Prep / Shared Core Extraction — Local):**
   - Extract `BattleEngine.kt`, `BattleModels.kt`, and fighter stat catalog into a pure multiplatform/JVM-compatible Kotlin module (`:combat-core`) with **zero `android.*` / `androidx.compose.*` imports** (`Color` replaced cleanly by hex `Long` or UI mapper). Verify identical 60 Hz unit test parity (`BattleEngineTest`).
2. **Phase 2A (Authoritative Ktor/Cloud Run Room Service Prototype + Protocol Contract):**
   - Implement `AuthoritativeRoomServer` hosting `:combat-core` at 60 Hz fixed tick, authenticating via Firebase Admin SDK, minting/verifying `epoch`-bound WebSocket sessions, and settling via shared `settleMatchInTx` contract (invoked via IAM-secured internal Cloud Function / Admin SDK).
   - Keep `matchmaking.ts` returning `authorityMode = "client_r2"` for `casual`/`private` and feature-flagged `authorityMode = "server_tick"` (`schemaVersion = 3`) for `ranked`.
3. **Phase 2B (Android Ranked Transport Adapter + Shadow Testing):**
   - Add `CombatTransport` interface under `BattleViewModel`:
     - `FirestoreSlotCombatTransport` (existing R2 behavior — **remains active untouched for `ONLINE_CASUAL` and `PRIVATE_ROOM`**).
     - `WebSocketAuthoritativeCombatTransport` (used when `match.authorityMode == "server_tick"`).
   - Offline modes (`VS_AI`, `TRAINING`) continue running local `:combat-core` `BattleEngine` directly—zero network dependency.
   - Run **shadow/canary verification** on staging / test project before enabling flag in production Ranked.
4. **Phase 2C (Ranked Cutover & Sunset of Client-Claim Settlement for Ranked):**
   - Enforce `authorityMode = "server_tick"` for all new `ranked` matches (`schemaVersion = 3`).
   - Disable `aboReportRoundKo` and `aboClaimTimeOver` acceptance for `schemaVersion = 3` matches in `matchLifecycle.ts`.
   - Optionally expand `server_tick` to `ONLINE_CASUAL` later if Cloud Run cost metrics remain well within budget, while keeping `PRIVATE_ROOM` flexible or optional.

---

## 4. Architecture Review Summary

- **Is the current R2 system safe enough to ship Private Room / Casual immediately?** Yes, with the Phase 1A Private Room winner flow fix and Phase 3B R2 Gate A safeguards (`firestore.rules`, server settlement, KO/disconnect floors, collusion/dispute cooldowns) once Firebase R2 deployment + Stage 5 Cloud Tasks verification are completed.
- **What is the #1 security gap if Ranked scales competitively without an authoritative combat server?** Client-controlled `p*Hp` decrements, client-controlled movement/hitboxes, and the ability for a compromised Ranked client to force `disputed` outcomes or prevent HP loss until `dispute/cooldown` heuristics catch up across multiple matches.
- **Recommended Long-Term Target:** Shared pure-Kotlin `:combat-core` running on a **Cloud Run stateful WebSocket 60 Hz tick server** (`30 Hz` state snapshots, client prediction/reconciliation), enabled first strictly behind a `schemaVersion = 3` / `authorityMode = "server_tick"` flag for **`ONLINE_RANKED`** while leaving `ONLINE_CASUAL`, `PRIVATE_ROOM`, `VS_AI`, and `TRAINING` intact.
