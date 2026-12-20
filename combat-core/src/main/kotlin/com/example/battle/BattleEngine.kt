package com.example.battle

import com.example.model.AnimalId
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin deterministic 60Hz 1v1 side-view arcade fighting engine.
 * Strictly supports TWO fighters (P1 vs P2 / AI) with:
 * - Punch (C), Kick (B), Jump+Attack (A), Dodge (D)
 * - Universal A+B Super Attack (requires >= 50% Super, consumes 50%)
 * - Hold Back to Guard automatic blocking
 * - 20-second +25% passive Super Power regeneration (clamped 0..100)
 * - 5-minute (300s) match countdown and Best-of-3 rounds.
 */
class BattleEngine {

    companion object {
        const val STAGE_LEFT = 70f
        const val STAGE_RIGHT = 930f
        const val P1_START_X = 260f
        const val P2_START_X = 740f
        const val GRAVITY = 2150f
        const val MIN_BODY_SEPARATION = 66f
        const val ROUND_DURATION_SEC = 300f
        const val SUPER_REGEN_INTERVAL_SEC = 20f
        const val SUPER_REGEN_AMOUNT = 25
        const val SUPER_ACTIVATION_COST = 50
    }

    private var nextEffectId = 1L

    fun createInitialBattle(
        mode: GameMode,
        stage: ArenaStage,
        p1Name: String,
        p1Stats: FighterComputedStats,
        p2Name: String,
        p2Stats: FighterComputedStats,
        skipSplash: Boolean = false,
        requireOnlineSync: Boolean = false
    ): BattleState {
        val p1 = FighterRuntimeState(
            slot = 1,
            name = p1Name,
            stats = p1Stats,
            x = P1_START_X,
            facingRight = true,
            hp = p1Stats.maxHp,
            maxHp = p1Stats.maxHp,
            trailingHp = p1Stats.maxHp.toFloat()
        )
        val p2 = FighterRuntimeState(
            slot = 2,
            name = p2Name,
            stats = p2Stats,
            x = P2_START_X,
            facingRight = false,
            hp = p2Stats.maxHp,
            maxHp = p2Stats.maxHp,
            trailingHp = p2Stats.maxHp.toFloat()
        )
        val initialPhase = when {
            requireOnlineSync -> BattlePhase.WAITING_FOR_PLAYERS
            skipSplash -> BattlePhase.ROUND_INTRO
            else -> BattlePhase.VS_SPLASH
        }
        val initialBanner = when {
            requireOnlineSync -> "WAITING FOR PLAYERS"
            skipSplash -> "ROUND 1"
            else -> "VS"
        }
        val initialSub = when {
            requireOnlineSync -> "SYNCING CONNECTION..."
            skipSplash -> "GET READY!"
            else -> "${p1Stats.spec.id.displayName} vs ${p2Stats.spec.id.displayName}"
        }
        return BattleState(
            mode = mode,
            stage = stage,
            p1 = p1,
            p2 = p2,
            roundTimerSec = ROUND_DURATION_SEC,
            superRegenTimerSec = 0f,
            phase = initialPhase,
            countdownStep = null,
            phaseBannerText = initialBanner,
            phaseSubText = initialSub,
            phaseTimerSec = if (requireOnlineSync) 0f else if (skipSplash) 1.2f else 1.5f
        )
    }

    /**
     * Advances online synchronization state from WAITING_FOR_PLAYERS -> COUNTDOWN (1..5) -> FIGHTING.
     * Driven strictly by elapsed milliseconds since the shared Firebase server countdownStartedAt timestamp.
     */
    fun applySynchronizedCountdown(
        state: BattleState,
        bothConnectedAndReady: Boolean,
        elapsedSinceStartMs: Long?
    ): BattleState {
        if (state.phase != BattlePhase.WAITING_FOR_PLAYERS && state.phase != BattlePhase.COUNTDOWN) {
            return state
        }
        if (!bothConnectedAndReady || elapsedSinceStartMs == null) {
            return state.copy(
                phase = BattlePhase.WAITING_FOR_PLAYERS,
                countdownStep = null,
                phaseBannerText = "WAITING FOR PLAYERS",
                phaseSubText = "BOTH FIGHTERS CONNECTING..."
            )
        }
        val elapsedMs = elapsedSinceStartMs.coerceAtLeast(0L)
        if (elapsedMs < 5000L) {
            val stepNum = ((elapsedMs / 1000L).toInt() + 1).coerceIn(1, 5)
            return state.copy(
                phase = BattlePhase.COUNTDOWN,
                countdownStep = stepNum,
                phaseBannerText = "$stepNum",
                phaseSubText = "GET READY — ATTACKS LOCKED"
            )
        }
        return state.copy(
            phase = BattlePhase.FIGHTING,
            countdownStep = null,
            fightBannerTimerSec = 0.9f,
            phaseBannerText = "FIGHT!",
            phaseSubText = ""
        )
    }

    fun createResumedOnlineBattle(
        mode: GameMode,
        stage: ArenaStage,
        p1Name: String,
        p1Stats: FighterComputedStats,
        p2Name: String,
        p2Stats: FighterComputedStats,
        roundNumber: Int,
        p1RoundWins: Int,
        p2RoundWins: Int,
        p1Hp: Int,
        p2Hp: Int,
        p1Super: Int,
        p2Super: Int,
        p1X: Float,
        p2X: Float,
        baseSeq: Long,
        remainingTimerSec: Float
    ): BattleState {
        val base = createInitialBattle(
            mode = mode,
            stage = stage,
            p1Name = p1Name,
            p1Stats = p1Stats,
            p2Name = p2Name,
            p2Stats = p2Stats,
            requireOnlineSync = true
        )
        val safeP1Hp = p1Hp.coerceIn(0, base.p1.maxHp)
        val safeP2Hp = p2Hp.coerceIn(0, base.p2.maxHp)
        return base.copy(
            p1 = base.p1.copy(
                x = p1X.coerceIn(STAGE_LEFT, STAGE_RIGHT),
                hp = safeP1Hp,
                trailingHp = safeP1Hp.toFloat(),
                superMeter = p1Super.coerceIn(0, 100)
            ),
            p2 = base.p2.copy(
                x = p2X.coerceIn(STAGE_LEFT, STAGE_RIGHT),
                hp = safeP2Hp,
                trailingHp = safeP2Hp.toFloat(),
                superMeter = p2Super.coerceIn(0, 100)
            ),
            roundNumber = roundNumber.coerceIn(1, 3),
            p1RoundWins = p1RoundWins.coerceIn(0, 2),
            p2RoundWins = p2RoundWins.coerceIn(0, 2),
            roundTimerSec = remainingTimerSec.coerceIn(0.1f, ROUND_DURATION_SEC),
            matchSeq = baseSeq.coerceAtLeast(0L)
        )
    }

    fun applyAuthoritativeMatchFinish(
        state: BattleState,
        winnerSlot: Int,
        winnerUid: String?,
        p1RoundWins: Int,
        p2RoundWins: Int,
        finishReason: String,
        lastRoundOutcome: String? = null
    ): BattleState {
        val isDrawOrDispute = winnerSlot == 0
        val winName = if (winnerSlot == 1) state.p1.name else state.p2.name
        val banner = when {
            isDrawOrDispute && finishReason == "disputed" -> "MATCH DISPUTED"
            isDrawOrDispute -> "MATCH DRAW!"
            else -> "$winName WINS!"
        }
        val isRound3TieDecidedOnLead = winnerSlot != 0 && (
            lastRoundOutcome == "P1_WIN_HP_LEAD" ||
                lastRoundOutcome == "P2_WIN_HP_LEAD" ||
                lastRoundOutcome == "double_ko" ||
                lastRoundOutcome == "time_over_tie"
            )
        val leadSuffix = if (isRound3TieDecidedOnLead) {
            " • ROUND 3 TIE — DECIDED ON LEAD"
        } else {
            ""
        }
        val reasonSub = when (finishReason) {
            "disconnect" -> "OPPONENT DISCONNECTED • $p1RoundWins - $p2RoundWins$leadSuffix"
            "forfeit" -> "OPPONENT FORFEITED • $p1RoundWins - $p2RoundWins$leadSuffix"
            "time_over" -> "TIME OVER • $p1RoundWins - $p2RoundWins$leadSuffix"
            "disputed" -> "DISPUTED RESULT • $p1RoundWins - $p2RoundWins"
            "draw" -> "FINAL SCORE $p1RoundWins - $p2RoundWins • DRAW"
            else -> "FINAL SCORE $p1RoundWins - $p2RoundWins$leadSuffix"
        }
        return state.copy(
            p1 = state.p1.copy(
                action = when (winnerSlot) {
                    1 -> FighterActionState.VICTORY
                    2 -> FighterActionState.DEFEAT
                    else -> FighterActionState.IDLE
                },
                vx = 0f
            ),
            p2 = state.p2.copy(
                action = when (winnerSlot) {
                    2 -> FighterActionState.VICTORY
                    1 -> FighterActionState.DEFEAT
                    else -> FighterActionState.IDLE
                },
                vx = 0f
            ),
            p1RoundWins = p1RoundWins,
            p2RoundWins = p2RoundWins,
            phase = BattlePhase.MATCH_OVER,
            countdownStep = null,
            fightBannerTimerSec = 0f,
            winnerSlot = winnerSlot,
            authoritativeWinnerUid = winnerUid,
            authoritativeLastRoundOutcome = lastRoundOutcome,
            phaseBannerText = banner,
            phaseSubText = reasonSub
        )
    }

    fun step(
        state: BattleState,
        dtSec: Float,
        p1Input: BattleInputState,
        p2Input: BattleInputState
    ): BattleState {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        var s = updateEffects(state, dt)

        // Smooth delayed red damage bars
        s = s.copy(
            p1 = s.p1.copy(trailingHp = smoothTrailingHp(s.p1.trailingHp, s.p1.hp.toFloat(), dt)),
            p2 = s.p2.copy(trailingHp = smoothTrailingHp(s.p2.trailingHp, s.p2.hp.toFloat(), dt))
        )

        if (s.hitStopSec > 0f) {
            return s.copy(hitStopSec = max(0f, s.hitStopSec - dt))
        }

        return when (s.phase) {
            BattlePhase.WAITING_FOR_PLAYERS,
            BattlePhase.COUNTDOWN -> {
                // Strictly prevent movement, attacks, timer drain, and super regen prior to FIGHT!
                s
            }
            BattlePhase.VS_SPLASH -> {
                val rem = s.phaseTimerSec - dt
                if (rem <= 0f) {
                    s.copy(
                        phase = BattlePhase.ROUND_INTRO,
                        phaseBannerText = "ROUND ${s.roundNumber}",
                        phaseSubText = "FIGHT!",
                        phaseTimerSec = 1.1f
                    )
                } else {
                    s.copy(phaseTimerSec = rem)
                }
            }
            BattlePhase.ROUND_INTRO -> {
                val rem = s.phaseTimerSec - dt
                if (rem <= 0f) {
                    s.copy(
                        phase = BattlePhase.FIGHTING,
                        fightBannerTimerSec = 0.65f,
                        phaseBannerText = "FIGHT!",
                        phaseSubText = "",
                        phaseTimerSec = 0f
                    )
                } else {
                    val text = if (rem < 0.45f) "FIGHT!" else "ROUND ${s.roundNumber}"
                    s.copy(phaseTimerSec = rem, phaseBannerText = text)
                }
            }
            BattlePhase.FIGHTING -> stepFighting(s, dt, p1Input, p2Input)
            BattlePhase.ROUND_KO -> {
                val rem = s.phaseTimerSec - dt
                var p1 = integratePhysics(s.p1, dt)
                var p2 = integratePhysics(s.p2, dt)
                if (rem <= 0f) {
                    if (s.p1RoundWins >= 2 || s.p2RoundWins >= 2) {
                        val winSlot = if (s.p1RoundWins >= 2) 1 else 2
                        val winnerName = if (winSlot == 1) p1.name else p2.name
                        p1 = p1.copy(action = if (winSlot == 1) FighterActionState.VICTORY else FighterActionState.DEFEAT, vx = 0f)
                        p2 = p2.copy(action = if (winSlot == 2) FighterActionState.VICTORY else FighterActionState.DEFEAT, vx = 0f)
                        s.copy(
                            p1 = p1,
                            p2 = p2,
                            phase = BattlePhase.MATCH_OVER,
                            winnerSlot = winSlot,
                            phaseBannerText = "$winnerName WINS!",
                            phaseSubText = "FINAL SCORE ${s.p1RoundWins} - ${s.p2RoundWins}"
                        )
                    } else {
                        val nextRound = s.roundNumber + 1
                        s.copy(
                            p1 = resetForNextRound(p1, P1_START_X, true),
                            p2 = resetForNextRound(p2, P2_START_X, false),
                            roundNumber = nextRound,
                            roundTimerSec = ROUND_DURATION_SEC,
                            superRegenTimerSec = 0f,
                            phase = BattlePhase.ROUND_INTRO,
                            phaseBannerText = "ROUND $nextRound",
                            phaseSubText = "READY!",
                            phaseTimerSec = 1.15f,
                            projectiles = emptyList()
                        )
                    }
                } else {
                    s.copy(p1 = p1, p2 = p2, phaseTimerSec = rem)
                }
            }
            BattlePhase.MATCH_OVER -> s
        }
    }

    private fun stepFighting(
        state: BattleState,
        dt: Float,
        p1Input: BattleInputState,
        p2Input: BattleInputState
    ): BattleState {
        var s = state

        // Fade out initial FIGHT! overlay smoothly once combat has started
        if (s.fightBannerTimerSec > 0f) {
            val remBanner = max(0f, s.fightBannerTimerSec - dt)
            s = s.copy(
                fightBannerTimerSec = remBanner,
                phaseBannerText = if (remBanner > 0f) s.phaseBannerText else ""
            )
        }

        // Decrement 5-minute countdown timer (frozen in Training Mode)
        val newTimer = if (s.mode == GameMode.TRAINING) ROUND_DURATION_SEC else max(0f, s.roundTimerSec - dt)
        s = s.copy(roundTimerSec = newTimer)

        // Update facing when grounded and neutral/moving/guarding
        var p1 = updateFacing(s.p1, s.p2.x)
        var p2 = updateFacing(s.p2, s.p1.x)

        // Super Power passive regeneration (+25% every 20 seconds, max 100%)
        var regenAccum = s.superRegenTimerSec + dt
        while (regenAccum + 0.0005f >= SUPER_REGEN_INTERVAL_SEC) {
            regenAccum = max(0f, regenAccum - SUPER_REGEN_INTERVAL_SEC)
            p1 = p1.copy(superMeter = min(100, p1.superMeter + SUPER_REGEN_AMOUNT))
            p2 = p2.copy(superMeter = min(100, p2.superMeter + SUPER_REGEN_AMOUNT))
        }

        val effectiveP2Input = if (s.mode == GameMode.TRAINING && s.trainingDummyAutoBlock) {
            p2Input.copy(blockHeld = true)
        } else {
            p2Input
        }

        val callouts = s.callouts.toMutableList()
        var noticeText = s.superNoticeText
        var noticeTimer = s.superNoticeTimerSec

        val p1WasSpecial = p1Input.specialPressed && p1.action != FighterActionState.SPECIAL_ATTACK
        val p1PreMeter = p1.superMeter
        p1 = applyFighterInput(p1, p1Input, p2, s.projectiles, dt)
        if (p1WasSpecial && p1.action != FighterActionState.SPECIAL_ATTACK && p1PreMeter < SUPER_ACTIVATION_COST) {
            noticeText = "NEED 50% SUPER"
            noticeTimer = 1.4f
        } else if (p1WasSpecial && p1.action == FighterActionState.SPECIAL_ATTACK) {
            callouts.add(
                FloatingCallout(
                    id = nextEffectId++,
                    x = p1.x,
                    y = 215f,
                    text = p1.stats.spec.specialName.uppercase(),
                    colorHex = 0xFFFFD54FL,
                    lifeSec = 1.05f,
                    scale = 1.25f
                )
            )
        }

        val p2WasSpecial = effectiveP2Input.specialPressed && p2.action != FighterActionState.SPECIAL_ATTACK
        p2 = applyFighterInput(p2, effectiveP2Input, p1, s.projectiles, dt)
        if (p2WasSpecial && p2.action == FighterActionState.SPECIAL_ATTACK) {
            callouts.add(
                FloatingCallout(
                    id = nextEffectId++,
                    x = p2.x,
                    y = 215f,
                    text = p2.stats.spec.specialName.uppercase(),
                    colorHex = 0xFFFFD54FL,
                    lifeSec = 1.05f,
                    scale = 1.25f
                )
            )
        }

        // Physics & body pushbox separation
        p1 = integratePhysics(p1, dt)
        p2 = integratePhysics(p2, dt)
        val separated = resolveBodyPushbox(p1, p2)
        p1 = separated.first
        p2 = separated.second

        // Spawn Lion/Elephant Skill 1 waves & animal-specific Super Attack waves on active frames
        val newProjectiles = s.projectiles.toMutableList()
        p1 = maybeSpawnSkillOrSuperEffect(p1, newProjectiles)
        p2 = maybeSpawnSkillOrSuperEffect(p2, newProjectiles)

        val sparks = s.sparks.toMutableList()
        var hitStop = s.hitStopSec
        var shake = s.screenShake
        var combatOccurred = false

        // Melee hitbox checks: P1 -> P2
        val p1Hit = evaluateMeleeHit(p1, p2)
        if (p1Hit != null) {
            p1 = p1Hit.attacker
            p2 = p1Hit.defender
            sparks.add(p1Hit.spark)
            callouts.add(p1Hit.callout)
            if (p1.comboCount >= 2) {
                callouts.add(
                    FloatingCallout(
                        id = nextEffectId++,
                        x = p1.x,
                        y = 195f,
                        text = "${p1.comboCount} HITS!",
                        colorHex = 0xFFFFD54FL,
                        lifeSec = 0.85f,
                        scale = 1.15f
                    )
                )
            }
            hitStop = max(hitStop, p1Hit.hitStop)
            shake = max(shake, p1Hit.shake)
            combatOccurred = true
        }

        // Melee hitbox checks: P2 -> P1
        val p2Hit = evaluateMeleeHit(p2, p1)
        if (p2Hit != null) {
            p2 = p2Hit.attacker
            p1 = p2Hit.defender
            sparks.add(p2Hit.spark)
            callouts.add(p2Hit.callout)
            if (p2.comboCount >= 2) {
                callouts.add(
                    FloatingCallout(
                        id = nextEffectId++,
                        x = p2.x,
                        y = 195f,
                        text = "${p2.comboCount} HITS!",
                        colorHex = 0xFFFF3D57L,
                        lifeSec = 0.85f,
                        scale = 1.15f
                    )
                )
            }
            hitStop = max(hitStop, p2Hit.hitStop)
            shake = max(shake, p2Hit.shake)
            combatOccurred = true
        }

        // Projectile, Skill Wave & Super Attack Wave updates & collisions
        val survivingProjectiles = mutableListOf<ProjectileWave>()
        for (proj in newProjectiles) {
            val moved = proj.copy(x = proj.x + proj.vx * dt, lifeSec = proj.lifeSec - dt)
            if (moved.lifeSec <= 0f || moved.x < STAGE_LEFT - 70f || moved.x > STAGE_RIGHT + 70f) {
                continue
            }
            val target = if (moved.ownerSlot == 1) p2 else p1
            val attacker = if (moved.ownerSlot == 1) p1 else p2
            val maxTargetY = if (moved.isGroundWave) 46f else 120f
            if (abs(moved.x - target.x) < moved.radius && target.y < maxTargetY && target.invulnSec <= 0f && target.hp > 0) {
                val res = applyDamage(
                    attacker = attacker,
                    defender = target,
                    rawDamage = moved.damage,
                    knockback = moved.knockback,
                    launchY = moved.launchY,
                    isHeavy = true,
                    isSuper = !moved.isSkillWave,
                    fromRight = moved.vx < 0f
                )
                val updatedAttacker = if (moved.isSkillWave && !res.wasBlocked &&
                    res.attacker.action == FighterActionState.SKILL_1
                ) {
                    res.attacker.copy(canCancelCombo = true)
                } else {
                    res.attacker
                }
                if (moved.ownerSlot == 1) {
                    p1 = updatedAttacker; p2 = res.defender
                } else {
                    p2 = updatedAttacker; p1 = res.defender
                }
                sparks.add(res.spark)
                callouts.add(res.callout)
                hitStop = max(hitStop, if (moved.isSkillWave) 0.06f else 0.11f)
                shake = max(shake, if (moved.isSkillWave) 7.5f else 14f)
                combatOccurred = true
            } else {
                survivingProjectiles.add(moved)
            }
        }

        // Training mode: regen dummy HP when out of combat, keep 20s super meter regeneration real
        val outOfCombat = if (combatOccurred || p2.action == FighterActionState.HIT_STUN) 0f else s.timeOutOfCombatSec + dt
        if (s.mode == GameMode.TRAINING) {
            if (p2.hp <= 0) {
                p2 = p2.copy(hp = p2.maxHp, trailingHp = p2.maxHp.toFloat(), action = FighterActionState.IDLE)
            } else if (outOfCombat >= 1.4f && p2.hp < p2.maxHp) {
                p2 = p2.copy(hp = min(p2.maxHp, p2.hp + (p2.maxHp * 0.08f).toInt()))
            }
            if (p1.hp <= 0) {
                p1 = p1.copy(hp = p1.maxHp, trailingHp = p1.maxHp.toFloat(), action = FighterActionState.IDLE)
            }
            return s.copy(
                p1 = p1,
                p2 = p2,
                superRegenTimerSec = regenAccum,
                superNoticeText = noticeText,
                superNoticeTimerSec = noticeTimer,
                sparks = sparks,
                callouts = callouts,
                projectiles = survivingProjectiles,
                hitStopSec = hitStop,
                screenShake = shake,
                timeOutOfCombatSec = outOfCombat,
                matchSeq = s.matchSeq + 1L
            )
        }

        // Check KO or 5-Minute Time Over
        if (p1.hp <= 0 || p2.hp <= 0 || newTimer <= 0f) {
            val p1Lost = p1.hp <= 0
            val p2Lost = p2.hp <= 0
            val p1RoundWon: Boolean
            val p2RoundWon: Boolean
            val banner: String
            val sub: String

            if (p1Lost && p2Lost) {
                p1RoundWon = true
                p2RoundWon = true
                banner = "DOUBLE K.O.!"
                sub = "DRAW ROUND"
            } else if (p2Lost) {
                p1RoundWon = true
                p2RoundWon = false
                p2 = p2.copy(action = FighterActionState.KNOCKDOWN, vx = if (p1.x < p2.x) 240f else -240f, vy = 320f)
                banner = "K.O.!"
                sub = "${p1.name} TAKES ROUND ${s.roundNumber}"
            } else if (p1Lost) {
                p1RoundWon = false
                p2RoundWon = true
                p1 = p1.copy(action = FighterActionState.KNOCKDOWN, vx = if (p2.x < p1.x) 240f else -240f, vy = 320f)
                banner = "K.O.!"
                sub = "${p2.name} TAKES ROUND ${s.roundNumber}"
            } else {
                val p1Pct = p1.hp.toFloat() / p1.maxHp.toFloat()
                val p2Pct = p2.hp.toFloat() / p2.maxHp.toFloat()
                p1RoundWon = p1Pct >= p2Pct
                p2RoundWon = p2Pct >= p1Pct
                banner = "TIME OVER!"
                sub = if (p1Pct == p2Pct) "DRAW!" else if (p1RoundWon) "${p1.name} WINS ON HEALTH" else "${p2.name} WINS ON HEALTH"
            }

            return s.copy(
                p1 = p1,
                p2 = p2,
                superRegenTimerSec = regenAccum,
                superNoticeText = noticeText,
                superNoticeTimerSec = noticeTimer,
                p1RoundWins = s.p1RoundWins + if (p1RoundWon) 1 else 0,
                p2RoundWins = s.p2RoundWins + if (p2RoundWon) 1 else 0,
                phase = BattlePhase.ROUND_KO,
                phaseBannerText = banner,
                phaseSubText = sub,
                phaseTimerSec = 1.9f,
                sparks = sparks,
                callouts = callouts,
                projectiles = survivingProjectiles,
                hitStopSec = 0.16f,
                screenShake = 16f,
                matchSeq = s.matchSeq + 1L
            )
        }

        return s.copy(
            p1 = p1,
            p2 = p2,
            superRegenTimerSec = regenAccum,
            superNoticeText = noticeText,
            superNoticeTimerSec = noticeTimer,
            sparks = sparks,
            callouts = callouts,
            projectiles = survivingProjectiles,
            hitStopSec = hitStop,
            screenShake = shake,
            timeOutOfCombatSec = outOfCombat,
            matchSeq = s.matchSeq + 1L
        )
    }

    private fun updateFacing(f: FighterRuntimeState, opponentX: Float): FighterRuntimeState {
        if (!f.isGrounded) return f
        return when (f.action) {
            FighterActionState.IDLE,
            FighterActionState.WALK_FORWARD,
            FighterActionState.WALK_BACK,
            FighterActionState.BLOCK -> f.copy(facingRight = opponentX >= f.x)
            else -> f
        }
    }

    private fun isHoldingBack(f: FighterRuntimeState, input: BattleInputState, opponentX: Float): Boolean {
        if (!f.isGrounded) return false
        val oppOnRight = opponentX >= f.x
        return (oppOnRight && input.moveLeft && !input.moveRight) ||
            (!oppOnRight && input.moveRight && !input.moveLeft)
    }

    private fun isThreatIncoming(
        f: FighterRuntimeState,
        opponent: FighterRuntimeState,
        projectiles: List<ProjectileWave>
    ): Boolean {
        val dist = abs(opponent.x - f.x)
        val oppAttacking = opponent.action == FighterActionState.NORMAL_ATTACK ||
            opponent.action == FighterActionState.HEAVY_ATTACK ||
            opponent.action == FighterActionState.JUMP_ATTACK ||
            opponent.action == FighterActionState.SKILL_1 ||
            opponent.action == FighterActionState.SKILL_2 ||
            opponent.action == FighterActionState.SPECIAL_ATTACK ||
            opponent.action == FighterActionState.FINISHER
        if (oppAttacking && dist < 210f) return true
        return projectiles.any { it.ownerSlot != f.slot && abs(it.x - f.x) < 220f }
    }

    private fun applyFighterInput(
        f: FighterRuntimeState,
        input: BattleInputState,
        opponent: FighterRuntimeState,
        projectiles: List<ProjectileWave>,
        dt: Float
    ): FighterRuntimeState {
        var state = f.copy(
            normalCooldownSec = max(0f, f.normalCooldownSec - dt),
            heavyCooldownSec = max(0f, f.heavyCooldownSec - dt),
            jumpAttackCooldownSec = max(0f, f.jumpAttackCooldownSec - dt),
            specialCooldownSec = max(0f, f.specialCooldownSec - dt),
            dodgeCooldownSec = max(0f, f.dodgeCooldownSec - dt),
            skill1CooldownSec = max(0f, f.skill1CooldownSec - dt),
            skill2CooldownSec = max(0f, f.skill2CooldownSec - dt),
            invulnSec = max(0f, f.invulnSec - dt),
            comboWindowSec = max(0f, f.comboWindowSec - dt),
            landingTimerSec = max(0f, f.landingTimerSec - dt),
            knockdownRecoverySec = max(0f, f.knockdownRecoverySec - dt),
            idleCycleSec = if (f.action == FighterActionState.IDLE) f.idleCycleSec + dt else 0f
        )
        if (state.comboWindowSec <= 0f && state.comboCount > 0) {
            state = state.copy(comboCount = 0)
        }

        // Advance active timed actions (attacks, skills, run dash, hitstun, dodge)
        if (state.actionDurationSec > 0f) {
            val nextTimer = state.actionTimerSec + dt
            if (nextTimer < state.actionDurationSec) {
                val prevProgress = state.actionTimerSec / max(0.01f, state.actionDurationSec)
                val nextProgress = nextTimer / max(0.01f, state.actionDurationSec)
                val dir = if (state.facingRight) 1f else -1f

                // Run / Dash can transition directly into attacks, skills, dodge, or Super
                if (state.action == FighterActionState.RUN_DASH) {
                    if (input.specialPressed && state.canSpecial) return startAnimalSuperAttack(state)
                    if (input.dodgePressed && state.canDodge) return startDodge(state, input)
                    if (input.skill2Pressed && state.canSkill2) return startSkill2(state)
                    if (input.skill1Pressed && state.canSkill1) return startSkill1(state)
                    if (input.jumpAttackPressed && state.jumpAttackCooldownSec <= 0f) return startJumpAttack(state, input)
                    if (input.heavyPressed && state.heavyCooldownSec <= 0f) return startKickAttack(state, input.attackVariant)
                    if (input.normalPressed && state.normalCooldownSec <= 0f) return startPunchAttack(state, chainCount = 1, variant = input.attackVariant)
                    if (input.jumpPressed && state.isGrounded) {
                        return state.copy(
                            action = FighterActionState.JUMP,
                            actionTimerSec = 0f,
                            actionDurationSec = 0f,
                            isCrouching = false,
                            vy = state.stats.spec.jumpForce,
                            vx = dir * state.stats.moveSpeedPxPerSec * 1.15f
                        )
                    }
                    return state.copy(actionTimerSec = nextTimer)
                }

                // Update timed phase transitions for Skill 1 / Skill 2 dash, hop, and armor windows
                if (state.action == FighterActionState.SKILL_1) {
                    state = updateSkill1PhaseMotion(state, prevProgress, nextProgress, dir)
                } else if (state.action == FighterActionState.SKILL_2) {
                    state = updateSkill2PhaseMotion(state, prevProgress, nextProgress, dir)
                }

                // Super cancel on valid unblocked hit-confirm (strictly preserves Lion/Elephant rule)
                val isStrike = state.action == FighterActionState.NORMAL_ATTACK ||
                    state.action == FighterActionState.HEAVY_ATTACK ||
                    state.action == FighterActionState.JUMP_ATTACK ||
                    state.action == FighterActionState.SKILL_1
                val superCancelAllowed = if (state.animalId == AnimalId.LION || state.animalId == AnimalId.ELEPHANT) {
                    isStrike && state.canCancelCombo
                } else {
                    isStrike && (state.canCancelCombo || nextTimer <= 0.14f)
                }
                if (superCancelAllowed && input.specialPressed && state.canSpecial) {
                    return startAnimalSuperAttack(state)
                }

                // Hit-confirm combo cancels for all 10 fighters
                if (state.canCancelCombo) {
                    val chained = tryAnimalComboCancel(state, input)
                    if (chained != null) return chained
                } else if (state.animalId != AnimalId.LION && state.animalId != AnimalId.ELEPHANT) {
                    val allowEarlyFollowup = state.action == FighterActionState.NORMAL_ATTACK &&
                        nextTimer >= state.actionDurationSec * 0.55f
                    if (allowEarlyFollowup && input.heavyPressed && state.heavyCooldownSec <= 0f) {
                        return startKickAttack(state, input.attackVariant)
                    }
                    if (allowEarlyFollowup && input.jumpAttackPressed && state.jumpAttackCooldownSec <= 0f) {
                        return startJumpAttack(state, input)
                    }
                }
                return state.copy(actionTimerSec = nextTimer)
            } else {
                val wasKnockdown = state.action == FighterActionState.KNOCKDOWN
                state = state.copy(
                    action = if (state.isGrounded) FighterActionState.IDLE else FighterActionState.JUMP,
                    actionTimerSec = 0f,
                    actionDurationSec = 0f,
                    hitDeliveredInSwing = false,
                    canCancelCombo = false,
                    armorHitsRemaining = 0,
                    normalChainCount = 0,
                    attackVariant = AttackVariant.NEUTRAL,
                    lastHitHeavy = false,
                    guardBroken = false,
                    skillHitCount = 0,
                    knockdownRecoverySec = if (wasKnockdown && state.isGrounded) 0.28f else state.knockdownRecoverySec
                )
            }
        }

        val locked = state.action == FighterActionState.HIT_STUN ||
            state.action == FighterActionState.KNOCKDOWN ||
            state.action == FighterActionState.VICTORY ||
            state.action == FighterActionState.DEFEAT
        if (locked) return state

        // Priority: A+B Super (>= 50% required) -> Dodge (D) -> Skill 2 -> Skill 1 -> Jump+Attack (A) -> Kick (B) -> Punch (C) -> Guard -> Dash/Crouch/Move/Jump
        if (input.specialPressed && state.canSpecial) {
            return startAnimalSuperAttack(state)
        }
        if (input.dodgePressed && state.canDodge) {
            return startDodge(state, input)
        }
        if (input.skill2Pressed && state.canSkill2 && state.isGrounded) {
            return startSkill2(state)
        }
        if (input.skill1Pressed && state.canSkill1 && state.isGrounded) {
            return startSkill1(state)
        }
        if (input.jumpAttackPressed && state.jumpAttackCooldownSec <= 0f) {
            return startJumpAttack(state, input)
        }
        if (input.heavyPressed && state.heavyCooldownSec <= 0f) {
            return startKickAttack(state, input.attackVariant)
        }
        if (input.normalPressed && state.normalCooldownSec <= 0f) {
            return startPunchAttack(state, chainCount = 1, variant = input.attackVariant)
        }

        val autoBackGuard = isHoldingBack(state, input, opponent.x) && isThreatIncoming(state, opponent, projectiles)
        if ((input.blockHeld || autoBackGuard) && state.isGrounded) {
            return state.copy(
                action = FighterActionState.BLOCK,
                vx = 0f,
                armorHitsRemaining = 0,
                isCrouching = input.moveDown
            )
        }

        if (input.runDashPressed && state.isGrounded) {
            val dir = if (state.facingRight) 1f else -1f
            return state.copy(
                action = FighterActionState.RUN_DASH,
                actionTimerSec = 0f,
                actionDurationSec = 0.28f,
                vx = dir * (state.stats.moveSpeedPxPerSec * 1.85f),
                armorHitsRemaining = 0,
                normalChainCount = 0,
                isCrouching = false
            )
        }

        var nextVx = 0f
        var nextVy = state.vy
        var nextAction = if (state.isGrounded) FighterActionState.IDLE else FighterActionState.JUMP
        val wantsCrouch = input.moveDown && state.isGrounded && !input.jumpPressed && !input.moveLeft && !input.moveRight

        if (input.moveLeft && !input.moveRight && !input.moveDown) {
            nextVx = -state.stats.moveSpeedPxPerSec
            if (state.isGrounded) {
                nextAction = if (state.facingRight) FighterActionState.WALK_BACK else FighterActionState.WALK_FORWARD
            }
        } else if (input.moveRight && !input.moveLeft && !input.moveDown) {
            nextVx = state.stats.moveSpeedPxPerSec
            if (state.isGrounded) {
                nextAction = if (state.facingRight) FighterActionState.WALK_FORWARD else FighterActionState.WALK_BACK
            }
        } else if (input.moveDown && state.isGrounded && !input.jumpPressed) {
            // Subtle crouched shuffle only when holding both down and a horizontal direction
            if (input.moveLeft && !input.moveRight) {
                nextVx = -state.stats.moveSpeedPxPerSec * 0.45f
                nextAction = if (state.facingRight) FighterActionState.WALK_BACK else FighterActionState.WALK_FORWARD
            } else if (input.moveRight && !input.moveLeft) {
                nextVx = state.stats.moveSpeedPxPerSec * 0.45f
                nextAction = if (state.facingRight) FighterActionState.WALK_FORWARD else FighterActionState.WALK_BACK
            }
        }

        if (input.jumpPressed && state.isGrounded) {
            nextVy = state.stats.spec.jumpForce
            nextAction = FighterActionState.JUMP
            if (input.moveLeft && !input.moveRight) nextVx = -state.stats.moveSpeedPxPerSec * 1.05f
            if (input.moveRight && !input.moveLeft) nextVx = state.stats.moveSpeedPxPerSec * 1.05f
        }

        return state.copy(
            vx = nextVx,
            vy = nextVy,
            action = nextAction,
            isCrouching = wantsCrouch || (input.moveDown && state.isGrounded && !input.jumpPressed)
        )
    }

    private fun updateSkill1PhaseMotion(
        state: FighterRuntimeState,
        prevProgress: Float,
        nextProgress: Float,
        dir: Float
    ): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(state.animalId).skill1
        if (spec.dashSpeedPxPerSec <= 0f) return state
        return when {
            nextProgress in spec.activeStartProgress..spec.activeEndProgress ->
                state.copy(vx = dir * spec.dashSpeedPxPerSec)
            prevProgress < spec.activeEndProgress && nextProgress >= spec.activeEndProgress ->
                state.copy(vx = 0f)
            nextProgress >= spec.activeEndProgress ->
                state.copy(vx = 0f)
            else -> state.copy(vx = dir * (spec.dashSpeedPxPerSec * 0.25f))
        }
    }

    private fun updateSkill2PhaseMotion(
        state: FighterRuntimeState,
        prevProgress: Float,
        nextProgress: Float,
        dir: Float
    ): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(state.animalId).skill2
        val aStart = spec.activeStartProgress
        val aEnd = spec.activeEndProgress
        val armorActive = spec.armorHits > 0
        return when {
            prevProgress < aStart && nextProgress >= aStart ->
                state.copy(
                    actionTimerSec = state.actionTimerSec,
                    armorHitsRemaining = if (armorActive) spec.armorHits else 0,
                    vx = dir * spec.dashSpeedPxPerSec,
                    vy = if (spec.hopVy > 0f && state.isGrounded) spec.hopVy else state.vy
                )
            nextProgress in aStart..aEnd ->
                state.copy(vx = dir * spec.dashSpeedPxPerSec)
            prevProgress < aEnd && nextProgress >= aEnd ->
                state.copy(armorHitsRemaining = 0, vx = 0f)
            nextProgress >= aEnd ->
                state.copy(armorHitsRemaining = 0, vx = 0f)
            else -> state.copy(
                vx = if (armorActive && state.animalId == AnimalId.ELEPHANT) 0f else dir * (spec.dashSpeedPxPerSec * 0.16f),
                armorHitsRemaining = 0
            )
        }
    }

    private fun tryAnimalComboCancel(state: FighterRuntimeState, input: BattleInputState): FighterRuntimeState? {
        return when (state.animalId) {
            AnimalId.LION -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.normalPressed && state.normalChainCount < 2 ->
                        startPunchAttack(state, chainCount = state.normalChainCount + 1, variant = input.attackVariant)
                    input.heavyPressed && state.heavyCooldownSec <= 0f ->
                        startKickAttack(state, input.attackVariant)
                    input.skill1Pressed && state.canSkill1 ->
                        startSkill1(state)
                    else -> null
                }
                FighterActionState.HEAVY_ATTACK, FighterActionState.SKILL_1 -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.ELEPHANT -> when (state.action) {
                FighterActionState.HEAVY_ATTACK -> when {
                    input.normalPressed && state.normalCooldownSec <= 0f ->
                        startPunchAttack(state, chainCount = 1, variant = input.attackVariant)
                    else -> null
                }
                FighterActionState.NORMAL_ATTACK -> when {
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    else -> null
                }
                FighterActionState.SKILL_1 -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.TIGER -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.normalPressed && state.normalChainCount < 2 ->
                        startPunchAttack(state, chainCount = state.normalChainCount + 1, variant = input.attackVariant)
                    input.heavyPressed && state.heavyCooldownSec <= 0f ->
                        startKickAttack(state, input.attackVariant)
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    else -> null
                }
                FighterActionState.HEAVY_ATTACK -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.GRIZZLY_BEAR -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    input.heavyPressed && state.heavyCooldownSec <= 0f -> startKickAttack(state, input.attackVariant)
                    else -> null
                }
                FighterActionState.SKILL_1 -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.GORILLA -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.normalPressed && state.normalChainCount < 2 ->
                        startPunchAttack(state, chainCount = state.normalChainCount + 1, variant = input.attackVariant)
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    input.heavyPressed && state.heavyCooldownSec <= 0f -> startKickAttack(state, input.attackVariant)
                    else -> null
                }
                FighterActionState.HEAVY_ATTACK -> when {
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.CROCODILE, AnimalId.WOLF, AnimalId.HIPPOPOTAMUS -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.heavyPressed && state.heavyCooldownSec <= 0f -> startKickAttack(state, input.attackVariant)
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    else -> null
                }
                FighterActionState.HEAVY_ATTACK -> when {
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                FighterActionState.SKILL_1 -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.BLACK_PANTHER -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.dodgePressed && state.canDodge -> startDodge(state, input)
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    input.heavyPressed && state.heavyCooldownSec <= 0f -> startKickAttack(state, input.attackVariant)
                    else -> null
                }
                FighterActionState.SKILL_1, FighterActionState.HEAVY_ATTACK -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
            AnimalId.RHINOCEROS -> when (state.action) {
                FighterActionState.NORMAL_ATTACK -> when {
                    input.skill1Pressed && state.canSkill1 -> startSkill1(state)
                    input.heavyPressed && state.heavyCooldownSec <= 0f -> startKickAttack(state, input.attackVariant)
                    else -> null
                }
                FighterActionState.SKILL_1 -> when {
                    input.skill2Pressed && state.canSkill2 -> startSkill2(state)
                    else -> null
                }
                else -> null
            }
        }
    }

    private fun startDodge(state: FighterRuntimeState, input: BattleInputState): FighterRuntimeState {
        val dashDir = when {
            input.moveLeft && !input.moveRight -> -1f
            input.moveRight && !input.moveLeft -> 1f
            else -> if (state.facingRight) -1f else 1f
        }
        return state.copy(
            action = FighterActionState.DODGE,
            actionTimerSec = 0f,
            actionDurationSec = 0.26f,
            vx = dashDir * (state.stats.moveSpeedPxPerSec * 2.15f),
            invulnSec = 0.25f,
            dodgeCooldownSec = 1.6f,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            canCancelCombo = false,
            isCrouching = false,
            attackVariant = if (dashDir * (if (state.facingRight) 1f else -1f) > 0f) {
                AttackVariant.FORWARD
            } else {
                AttackVariant.BACK_COUNTER
            }
        )
    }

    // Button C: Punch (supports Neutral, Forward, Back Counter, and Low variations)
    private fun startPunchAttack(
        f: FighterRuntimeState,
        chainCount: Int = 1,
        variant: AttackVariant = AttackVariant.NEUTRAL
    ): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(f.animalId).punch
        val dir = if (f.facingRight) 1f else -1f
        val forwardVx = when (variant) {
            AttackVariant.BACK_COUNTER -> -35f
            AttackVariant.LOW -> spec.forwardVx * 0.65f
            AttackVariant.FORWARD -> spec.forwardVx * 1.25f
            else -> spec.forwardVx
        }
        return f.copy(
            action = FighterActionState.NORMAL_ATTACK,
            actionTimerSec = 0f,
            actionDurationSec = spec.durationSec,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0,
            normalChainCount = chainCount,
            normalCooldownSec = spec.cooldownSec,
            isCrouching = variant == AttackVariant.LOW,
            attackVariant = variant,
            vx = if (f.isGrounded) dir * forwardVx else f.vx
        )
    }

    // Button B: Kick (supports Neutral, Forward, Back Counter, and Low variations)
    private fun startKickAttack(
        f: FighterRuntimeState,
        variant: AttackVariant = AttackVariant.NEUTRAL
    ): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(f.animalId).kick
        val dir = if (f.facingRight) 1f else -1f
        val forwardVx = when (variant) {
            AttackVariant.BACK_COUNTER -> -25f
            AttackVariant.LOW -> spec.forwardVx * 0.75f
            AttackVariant.FORWARD -> spec.forwardVx * 1.22f
            else -> spec.forwardVx
        }
        return f.copy(
            action = FighterActionState.HEAVY_ATTACK,
            actionTimerSec = 0f,
            actionDurationSec = spec.durationSec,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            heavyCooldownSec = spec.cooldownSec,
            isCrouching = variant == AttackVariant.LOW,
            attackVariant = variant,
            vx = if (f.isGrounded) dir * forwardVx else f.vx
        )
    }

    // Forward + C: Animal-unique Skill 1
    private fun startSkill1(f: FighterRuntimeState): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(f.animalId).skill1
        val dir = if (f.facingRight) 1f else -1f
        val blinkX = if (spec.blinkDistance > 0f) {
            (f.x + dir * spec.blinkDistance).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        } else f.x
        return f.copy(
            x = blinkX,
            action = FighterActionState.SKILL_1,
            actionTimerSec = 0f,
            actionDurationSec = spec.durationSec,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            skill1CooldownSec = spec.cooldownSec,
            skillHitCount = 0,
            isCrouching = false,
            attackVariant = AttackVariant.FORWARD,
            vx = if (spec.dashSpeedPxPerSec > 0f) dir * (spec.dashSpeedPxPerSec * 0.35f) else 0f
        )
    }

    // Forward + B: Animal-unique Skill 2
    private fun startSkill2(f: FighterRuntimeState): FighterRuntimeState {
        val spec = FighterMovesets.forAnimal(f.animalId).skill2
        val dir = if (f.facingRight) 1f else -1f
        val blinkX = if (spec.blinkDistance > 0f) {
            (f.x + dir * spec.blinkDistance).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        } else f.x
        val startVx = if (spec.armorHits > 0 && f.animalId == AnimalId.ELEPHANT) 0f else dir * (spec.dashSpeedPxPerSec * 0.16f)
        return f.copy(
            x = blinkX,
            action = FighterActionState.SKILL_2,
            actionTimerSec = 0f,
            actionDurationSec = spec.durationSec,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0, // Active armor engages strictly after readable wind-up
            normalChainCount = 0,
            skill2CooldownSec = spec.cooldownSec,
            skillHitCount = 0,
            isCrouching = false,
            attackVariant = AttackVariant.FORWARD,
            vx = startVx
        )
    }

    // Button A: Jump + Attack (supports neutral, forward, and backward aerial arcs)
    private fun startJumpAttack(f: FighterRuntimeState, input: BattleInputState = BattleInputState()): FighterRuntimeState {
        val facingDir = if (f.facingRight) 1f else -1f
        val aerialDir = when {
            input.moveRight && !input.moveLeft -> 1f
            input.moveLeft && !input.moveRight -> -1f
            else -> facingDir
        }
        val variant = when {
            input.attackVariant == AttackVariant.AERIAL_BACK || aerialDir * facingDir < 0f -> AttackVariant.AERIAL_BACK
            input.attackVariant == AttackVariant.AERIAL_FORWARD || aerialDir * facingDir > 0f -> AttackVariant.AERIAL_FORWARD
            else -> AttackVariant.NEUTRAL
        }
        val speedFactor = if (variant == AttackVariant.AERIAL_BACK) 0.78f else 0.95f
        return f.copy(
            action = FighterActionState.JUMP_ATTACK,
            actionTimerSec = 0f,
            actionDurationSec = 0.46f,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            jumpAttackCooldownSec = 0.48f,
            isCrouching = false,
            attackVariant = variant,
            vy = if (f.isGrounded) f.stats.spec.jumpForce * 0.72f else max(f.vy, 240f),
            vx = aerialDir * (f.stats.moveSpeedPxPerSec * speedFactor)
        )
    }

    // A + B Universal Super Attack (Requires >= 50%, consumes 50%)
    private fun startAnimalSuperAttack(f: FighterRuntimeState): FighterRuntimeState {
        val profile = FighterMovesets.forAnimal(f.animalId)
        val dir = if (f.facingRight) 1f else -1f
        val blinkX = if (profile.superBlinkDistance > 0f) {
            (f.x + dir * profile.superBlinkDistance).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        } else f.x
        return f.copy(
            x = blinkX,
            action = FighterActionState.SPECIAL_ATTACK,
            actionTimerSec = 0f,
            actionDurationSec = profile.superDurationSec,
            hitDeliveredInSwing = false,
            canCancelCombo = false,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            skillHitCount = 0,
            isCrouching = false,
            attackVariant = AttackVariant.NEUTRAL,
            superMeter = max(0, f.superMeter - SUPER_ACTIVATION_COST),
            specialCooldownSec = 1.6f,
            invulnSec = 0.34f,
            vx = dir * profile.superDashVx,
            vy = if (profile.superLaunchVy > 0f && f.isGrounded) profile.superLaunchVy else f.vy
        )
    }

    private fun integratePhysics(f: FighterRuntimeState, dt: Float): FighterRuntimeState {
        val wasGrounded = f.wasGrounded
        val nextX = (f.x + f.vx * dt).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        var nextY = f.y + f.vy * dt
        var nextVy = f.vy
        if (nextY > 0f || nextVy > 0f) {
            nextVy -= GRAVITY * dt
            if (nextY <= 0f) {
                nextY = 0f
                nextVy = 0f
            }
        }
        val nowGrounded = nextY <= 0.5f
        val landingTimer = if (!wasGrounded && nowGrounded) 0.14f else f.landingTimerSec
        val dampenedVx = when (f.action) {
            FighterActionState.HIT_STUN, FighterActionState.KNOCKDOWN -> f.vx * 0.88f
            FighterActionState.NORMAL_ATTACK, FighterActionState.HEAVY_ATTACK -> f.vx * 0.85f
            FighterActionState.SPECIAL_ATTACK, FighterActionState.RUN_DASH -> f.vx * 0.94f
            else -> f.vx
        }
        return f.copy(
            x = nextX,
            y = nextY,
            vx = dampenedVx,
            vy = nextVy,
            wasGrounded = nowGrounded,
            landingTimerSec = landingTimer
        )
    }

    private fun resolveBodyPushbox(p1: FighterRuntimeState, p2: FighterRuntimeState): Pair<FighterRuntimeState, FighterRuntimeState> {
        if (abs(p1.y - p2.y) > 90f) return p1 to p2
        val dx = p2.x - p1.x
        val absDx = abs(dx)
        if (absDx >= MIN_BODY_SEPARATION) return p1 to p2

        val push = (MIN_BODY_SEPARATION - absDx) * 0.5f
        val dir = if (dx >= 0f) 1f else -1f
        val newP1X = (p1.x - dir * push).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        val newP2X = (p2.x + dir * push).coerceIn(STAGE_LEFT, STAGE_RIGHT)
        return p1.copy(x = newP1X) to p2.copy(x = newP2X)
    }

    private fun maybeSpawnSkillOrSuperEffect(f: FighterRuntimeState, out: MutableList<ProjectileWave>): FighterRuntimeState {
        if (f.hitDeliveredInSwing) return f
        val dir = if (f.facingRight) 1f else -1f
        val atk = f.stats.attack.toFloat()

        if (f.action == FighterActionState.SKILL_1) {
            val skill1 = FighterMovesets.forAnimal(f.animalId).skill1
            if (skill1.spawnsProjectile && f.actionTimerSec >= skill1.projectileSpawnTimeSec) {
                out.add(
                    ProjectileWave(
                        id = nextEffectId++,
                        ownerSlot = f.slot,
                        animalId = f.animalId,
                        x = f.x + dir * 54f,
                        y = if (skill1.projectileIsGroundWave) 14f else f.y + 66f,
                        vx = dir * skill1.projectileSpeed,
                        colorHex = skill1.projectileColorHex,
                        damage = (atk * skill1.damageMultiplier).roundToInt(),
                        isFinisher = false,
                        knockback = skill1.knockback,
                        launchY = skill1.launchY,
                        radius = skill1.projectileRadius,
                        lifeSec = skill1.projectileLifeSec,
                        isGroundWave = skill1.projectileIsGroundWave,
                        isSkillWave = true
                    )
                )
                return f.copy(hitDeliveredInSwing = true)
            }
            return f
        }

        val isSuper = f.action == FighterActionState.SPECIAL_ATTACK || f.action == FighterActionState.FINISHER
        if (!isSuper) return f
        if (f.actionTimerSec < 0.14f) return f

        val wave = when (f.animalId) {
            AnimalId.LION -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.LION,
                x = f.x + dir * 56f, y = f.y + 68f, vx = dir * 640f,
                colorHex = 0xFFFFD54FL, damage = (atk * 1.55f).roundToInt(),
                isFinisher = false, knockback = 260f, launchY = 180f, radius = 64f, lifeSec = 0.82f
            )
            AnimalId.TIGER -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.TIGER,
                x = f.x + dir * 48f, y = f.y + 64f, vx = dir * 690f,
                colorHex = 0xFFFF5722L, damage = (atk * 1.65f).roundToInt(),
                isFinisher = false, knockback = 240f, launchY = 200f, radius = 62f, lifeSec = 0.62f
            )
            AnimalId.ELEPHANT -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.ELEPHANT,
                x = f.x + dir * 58f, y = 24f, vx = dir * 500f,
                colorHex = 0xFFFEF08AL, damage = (atk * 1.75f).roundToInt(),
                isFinisher = true, knockback = 320f, launchY = 300f, radius = 78f, lifeSec = 0.78f
            )
            AnimalId.GRIZZLY_BEAR -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.GRIZZLY_BEAR,
                x = f.x + dir * 54f, y = f.y + 66f, vx = dir * 540f,
                colorHex = 0xFFFB923CL, damage = (atk * 1.70f).roundToInt(),
                isFinisher = true, knockback = 360f, launchY = 240f, radius = 72f, lifeSec = 0.60f
            )
            AnimalId.GORILLA -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.GORILLA,
                x = f.x + dir * 52f, y = 34f, vx = dir * 560f,
                colorHex = 0xFF38BDF8L, damage = (atk * 1.68f).roundToInt(),
                isFinisher = true, knockback = 300f, launchY = 340f, radius = 76f, lifeSec = 0.68f
            )
            AnimalId.CROCODILE -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.CROCODILE,
                x = f.x + dir * 60f, y = f.y + 42f, vx = dir * 610f,
                colorHex = 0xFFA3E635L, damage = (atk * 1.58f).roundToInt(),
                isFinisher = false, knockback = 250f, launchY = 160f, radius = 66f, lifeSec = 0.68f
            )
            AnimalId.WOLF -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.WOLF,
                x = f.x + dir * 52f, y = f.y + 62f, vx = dir * 720f,
                colorHex = 0xFF38BDF8L, damage = (atk * 1.52f).roundToInt(),
                isFinisher = false, knockback = 230f, launchY = 180f, radius = 60f, lifeSec = 0.72f
            )
            AnimalId.BLACK_PANTHER -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.BLACK_PANTHER,
                x = f.x + dir * 56f, y = f.y + 72f, vx = dir * 740f,
                colorHex = 0xFFC084FCL, damage = (atk * 1.62f).roundToInt(),
                isFinisher = false, knockback = 220f, launchY = 220f, radius = 64f, lifeSec = 0.64f
            )
            AnimalId.HIPPOPOTAMUS -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.HIPPOPOTAMUS,
                x = f.x + dir * 58f, y = 40f, vx = dir * 540f,
                colorHex = 0xFF2DD4BFL, damage = (atk * 1.66f).roundToInt(),
                isFinisher = true, knockback = 340f, launchY = 220f, radius = 78f, lifeSec = 0.76f
            )
            AnimalId.RHINOCEROS -> ProjectileWave(
                id = nextEffectId++, ownerSlot = f.slot, animalId = AnimalId.RHINOCEROS,
                x = f.x + dir * 58f, y = f.y + 56f, vx = dir * 680f,
                colorHex = 0xFFF43F5EL, damage = (atk * 1.72f).roundToInt(),
                isFinisher = true, knockback = 260f, launchY = 460f, radius = 68f, lifeSec = 0.66f
            )
        }
        out.add(wave)
        return f.copy(hitDeliveredInSwing = true)
    }

    private data class HitResult(
        val attacker: FighterRuntimeState,
        val defender: FighterRuntimeState,
        val spark: HitSpark,
        val callout: FloatingCallout,
        val hitStop: Float,
        val shake: Float,
        val wasBlocked: Boolean
    )

    private fun evaluateMeleeHit(attacker: FighterRuntimeState, defender: FighterRuntimeState): HitResult? {
        if (defender.invulnSec > 0f || defender.hp <= 0) return null

        val isPunch = attacker.action == FighterActionState.NORMAL_ATTACK
        val isKick = attacker.action == FighterActionState.HEAVY_ATTACK
        val isJumpAttack = attacker.action == FighterActionState.JUMP_ATTACK
        val isSkill1 = attacker.action == FighterActionState.SKILL_1
        val isSkill2 = attacker.action == FighterActionState.SKILL_2
        if (!isPunch && !isKick && !isJumpAttack && !isSkill1 && !isSkill2) return null

        val profile = FighterMovesets.forAnimal(attacker.animalId)
        val progress = attacker.actionTimerSec / max(0.01f, attacker.actionDurationSec)

        // Projectile Skill 1 moves deliver hits via their ProjectileWave rather than melee
        if (isSkill1 && profile.skill1.spawnsProjectile) return null

        val maxHitsForMove = when {
            isSkill1 -> profile.skill1.maxHits
            isSkill2 -> profile.skill2.maxHits
            else -> 1
        }
        val isMultiHitSkill = (isSkill1 || isSkill2) && maxHitsForMove > 1
        if (!isMultiHitSkill && attacker.hitDeliveredInSwing) return null
        if (isMultiHitSkill && attacker.skillHitCount >= maxHitsForMove) return null

        val activeStart: Float
        val activeEnd: Float
        val reach: Float
        val maxHeight: Float
        var rawMult: Float
        var knockback: Float
        var launchY: Float
        var breaksGuard = false
        var isGrappleThrow = false

        when {
            isSkill1 -> {
                val s = profile.skill1
                activeStart = s.activeStartProgress; activeEnd = s.activeEndProgress
                reach = s.reach; maxHeight = s.maxHeight
                rawMult = s.damageMultiplier; knockback = s.knockback; launchY = s.launchY
                breaksGuard = s.breaksGuard; isGrappleThrow = s.isGrappleThrow
            }
            isSkill2 -> {
                val s = profile.skill2
                activeStart = s.activeStartProgress; activeEnd = s.activeEndProgress
                reach = s.reach; maxHeight = s.maxHeight
                rawMult = s.damageMultiplier; knockback = s.knockback; launchY = s.launchY
                breaksGuard = s.breaksGuard; isGrappleThrow = s.isGrappleThrow
            }
            isPunch -> {
                val s = profile.punch
                activeStart = s.activeStartProgress; activeEnd = s.activeEndProgress
                reach = s.reach; maxHeight = s.maxHeight
                rawMult = s.damageMultiplier; knockback = s.knockback; launchY = s.launchY
            }
            isKick -> {
                val s = profile.kick
                activeStart = s.activeStartProgress; activeEnd = s.activeEndProgress
                reach = s.reach; maxHeight = s.maxHeight
                rawMult = s.damageMultiplier; knockback = s.knockback; launchY = s.launchY
            }
            else -> {
                activeStart = 0.20f; activeEnd = 0.85f
                reach = 122f; maxHeight = 150f
                rawMult = 1.05f; knockback = 195f; launchY = 160f
            }
        }

        // Directional attack modifiers (keeps exact Lion/Elephant neutral formulas unchanged)
        if (!isSkill1 && !isSkill2) {
            when (attacker.attackVariant) {
                AttackVariant.LOW -> {
                    rawMult *= 0.96f
                    knockback *= 0.85f
                }
                AttackVariant.BACK_COUNTER -> {
                    rawMult *= 1.08f
                    knockback *= 1.25f
                }
                else -> Unit
            }
        }

        // Gate multi-hit skills across evenly spaced sub-windows inside [activeStart, activeEnd]
        val inActiveWindow = if (isMultiHitSkill) {
            val windowSpan = (activeEnd - activeStart).coerceAtLeast(0.05f)
            val stepStart = activeStart + (windowSpan / maxHitsForMove) * attacker.skillHitCount
            progress in stepStart..activeEnd
        } else {
            progress in activeStart..activeEnd
        }
        if (!inActiveWindow) return null

        val forwardDelta = if (attacker.facingRight) defender.x - attacker.x else attacker.x - defender.x
        val heightDelta = abs(defender.y - attacker.y)
        if (forwardDelta < -18f || forwardDelta > reach || heightDelta > maxHeight) return null

        val updatedAttackerForSwing = if (isMultiHitSkill) {
            val nextHits = attacker.skillHitCount + 1
            attacker.copy(
                skillHitCount = nextHits,
                hitDeliveredInSwing = nextHits >= maxHitsForMove
            )
        } else {
            attacker.copy(hitDeliveredInSwing = true)
        }

        return applyDamage(
            attacker = updatedAttackerForSwing,
            defender = defender,
            rawDamage = (attacker.stats.attack * rawMult).roundToInt(),
            knockback = knockback,
            launchY = launchY,
            isHeavy = isKick || isJumpAttack || isSkill1 || isSkill2,
            isSuper = false,
            fromRight = !attacker.facingRight,
            breaksGuard = breaksGuard,
            isGrappleThrow = isGrappleThrow
        )
    }

    private fun applyDamage(
        attacker: FighterRuntimeState,
        defender: FighterRuntimeState,
        rawDamage: Int,
        knockback: Float,
        launchY: Float,
        isHeavy: Boolean,
        isSuper: Boolean,
        fromRight: Boolean,
        breaksGuard: Boolean = false,
        isGrappleThrow: Boolean = false
    ): HitResult {
        val defenseMitigation = 100f / (100f + defender.stats.defense * 0.55f)
        val wasBlocking = defender.action == FighterActionState.BLOCK && defender.isGrounded
        val isGuardBreak = wasBlocking && breaksGuard
        val isBlocked = wasBlocking && !breaksGuard

        val defSkill2Spec = FighterMovesets.forAnimal(defender.animalId).skill2
        val defProgress = if (defender.actionDurationSec > 0f) {
            defender.actionTimerSec / defender.actionDurationSec
        } else 0f
        val armorAbsorbed = !isBlocked && !isGuardBreak &&
            defSkill2Spec.armorHits > 0 &&
            defender.action == FighterActionState.SKILL_2 &&
            defender.armorHitsRemaining > 0 &&
            defProgress in defSkill2Spec.activeStartProgress..defSkill2Spec.activeEndProgress

        val chipMultiplier = when {
            isBlocked -> if (isSuper) 0.30f else 0.22f
            armorAbsorbed -> 0.55f
            isGuardBreak -> 1.0f
            else -> 1f
        }
        val finalDamage = max(4, (rawDamage * defenseMitigation * chipMultiplier).roundToInt())

        val nextHp = max(0, defender.hp - finalDamage)
        val kbDir = if (fromRight) -1f else 1f

        val nextCombo = if (isBlocked) attacker.comboCount else attacker.comboCount + 1
        val nextMaxCombo = max(attacker.maxComboAchieved, nextCombo)
        val meterGainAttacker = if (isSuper) 0 else if (isHeavy) 18 else 12
        val meterGainDefender = if (isBlocked || armorAbsorbed) 10 else 8

        val updatedAttacker = attacker.copy(
            superMeter = min(100, attacker.superMeter + meterGainAttacker),
            comboCount = nextCombo,
            comboWindowSec = 1.35f,
            canCancelCombo = !isBlocked && !isSuper && attacker.action != FighterActionState.SKILL_2,
            totalDamageDealt = attacker.totalDamageDealt + finalDamage,
            maxComboAchieved = nextMaxCombo
        )

        val updatedDefender = if (armorAbsorbed && nextHp > 0) {
            // Absorb exactly one hit without interrupting active armored charge / death roll
            defender.copy(
                hp = nextHp,
                superMeter = min(100, defender.superMeter + meterGainDefender),
                armorHitsRemaining = defender.armorHitsRemaining - 1
            )
        } else {
            val triggerKnockdown = isGrappleThrow || (isSuper && nextHp > 0)
            defender.copy(
                hp = nextHp,
                superMeter = min(100, defender.superMeter + meterGainDefender),
                vx = kbDir * (if (isBlocked) knockback * 0.45f else knockback),
                vy = if (!isBlocked && launchY > 0f && defender.isGrounded) launchY else defender.vy,
                action = when {
                    isBlocked -> FighterActionState.BLOCK
                    triggerKnockdown -> FighterActionState.KNOCKDOWN
                    else -> FighterActionState.HIT_STUN
                },
                actionTimerSec = 0f,
                actionDurationSec = when {
                    isBlocked -> 0.14f
                    triggerKnockdown -> 0.62f
                    isGuardBreak -> 0.44f
                    isHeavy || isSuper -> 0.34f
                    else -> 0.2f
                },
                armorHitsRemaining = 0,
                normalChainCount = 0,
                isCrouching = false,
                lastHitHeavy = isHeavy || isSuper || isGrappleThrow || isGuardBreak,
                guardBroken = isGuardBreak
            )
        }

        val spark = HitSpark(
            id = nextEffectId++,
            x = defender.x,
            y = defender.y + 70f,
            colorHex = when {
                isBlocked || armorAbsorbed -> 0xFF38BDF8L
                isGuardBreak -> 0xFFF43F5EL
                isSuper -> 0xFFFFD54FL
                else -> 0xFFFF3D57L
            },
            radius = if (isSuper) 74f else if (isGuardBreak || isGrappleThrow) 64f else if (isHeavy) 52f else 36f,
            lifeSec = 0.26f,
            maxLifeSec = 0.26f,
            isBlockSpark = isBlocked || armorAbsorbed
        )

        val calloutText = when {
            isBlocked -> "BLOCKED -$finalDamage"
            isGuardBreak -> "GUARD BREAK! -$finalDamage"
            isGrappleThrow -> "GRAPPLE! -$finalDamage"
            armorAbsorbed -> "ARMOR -$finalDamage"
            isSuper -> "SUPER! -$finalDamage"
            else -> "-$finalDamage"
        }
        val callout = FloatingCallout(
            id = nextEffectId++,
            x = defender.x,
            y = defender.y + 130f,
            text = calloutText,
            colorHex = when {
                isBlocked || armorAbsorbed -> 0xFF38BDF8L
                isGuardBreak -> 0xFFF43F5EL
                isSuper -> 0xFFFFD54FL
                else -> 0xFFFFFFFFL
            },
            lifeSec = 0.65f,
            scale = if (isSuper || isGuardBreak) 1.32f else if (isHeavy) 1.12f else 0.95f
        )

        return HitResult(
            attacker = updatedAttacker,
            defender = updatedDefender,
            spark = spark,
            callout = callout,
            hitStop = if (isBlocked || armorAbsorbed) 0.03f else if (isSuper) 0.12f else if (isGuardBreak || isGrappleThrow) 0.09f else if (isHeavy) 0.07f else 0.03f,
            shake = if (isBlocked || armorAbsorbed) 2f else if (isSuper) 16f else if (isGuardBreak || isGrappleThrow) 12f else if (isHeavy) 9f else 3.5f,
            wasBlocked = isBlocked
        )
    }

    private fun resetForNextRound(f: FighterRuntimeState, startX: Float, facingRight: Boolean): FighterRuntimeState =
        f.copy(
            x = startX,
            y = 0f,
            vx = 0f,
            vy = 0f,
            facingRight = facingRight,
            hp = f.maxHp,
            trailingHp = f.maxHp.toFloat(),
            action = FighterActionState.IDLE,
            actionTimerSec = 0f,
            actionDurationSec = 0f,
            hitDeliveredInSwing = false,
            normalCooldownSec = 0f,
            heavyCooldownSec = 0f,
            jumpAttackCooldownSec = 0f,
            specialCooldownSec = 0f,
            dodgeCooldownSec = 0f,
            skill1CooldownSec = 0f,
            skill2CooldownSec = 0f,
            armorHitsRemaining = 0,
            normalChainCount = 0,
            invulnSec = 0f,
            comboCount = 0,
            comboWindowSec = 0f,
            canCancelCombo = false,
            isCrouching = false,
            attackVariant = AttackVariant.NEUTRAL,
            lastHitHeavy = false,
            landingTimerSec = 0f,
            knockdownRecoverySec = 0f,
            idleCycleSec = 0f,
            wasGrounded = true,
            guardBroken = false,
            skillHitCount = 0
        )

    private fun updateEffects(state: BattleState, dt: Float): BattleState {
        val sparks = state.sparks.mapNotNull {
            val rem = it.lifeSec - dt
            if (rem > 0f) it.copy(lifeSec = rem) else null
        }
        val callouts = state.callouts.mapNotNull {
            val rem = it.lifeSec - dt
            if (rem > 0f) it.copy(lifeSec = rem, y = it.y + 42f * dt) else null
        }
        val noticeRem = max(0f, state.superNoticeTimerSec - dt)
        return state.copy(
            sparks = sparks,
            callouts = callouts,
            superNoticeTimerSec = noticeRem,
            superNoticeText = if (noticeRem > 0f) state.superNoticeText else "",
            screenShake = max(0f, state.screenShake - 48f * dt)
        )
    }

    private fun smoothTrailingHp(trailing: Float, target: Float, dt: Float): Float {
        if (trailing <= target) return target
        val drop = max(120f, (trailing - target) * 4.5f) * dt
        return max(target, trailing - drop)
    }

    fun buildOutcomeSummary(state: BattleState, mode: GameMode): MatchOutcomeSummary {
        val winSlot = state.winnerSlot ?: when {
            state.p1RoundWins > state.p2RoundWins -> 1
            state.p2RoundWins > state.p1RoundWins -> 2
            else -> if (state.mode.online) 0 else 1
        }
        val p1Won = winSlot == 1
        val isDrawOrDispute = winSlot == 0
        val baseCoins = when (mode) {
            GameMode.VS_AI -> if (p1Won) 110 else 35
            GameMode.ONLINE_CASUAL -> if (isDrawOrDispute) 85 else if (p1Won) 140 else 50
            GameMode.ONLINE_RANKED -> if (isDrawOrDispute) 110 else if (p1Won) 190 else 65
            GameMode.PRIVATE_ROOM -> if (isDrawOrDispute) 75 else if (p1Won) 120 else 45
            GameMode.TRAINING -> 0
        }
        val comboBonus = min(60, state.p1.maxComboAchieved * 8)
        val coins = if (mode == GameMode.TRAINING) 0 else baseCoins + comboBonus
        val xp = if (mode == GameMode.TRAINING) 0 else (if (p1Won) 95 else if (isDrawOrDispute) 65 else 40) + min(40, state.p1.maxComboAchieved * 5)
        val rankDelta = when (mode) {
            GameMode.ONLINE_RANKED -> if (isDrawOrDispute) 0 else if (p1Won) 28 else -18
            else -> 0
        }
        return MatchOutcomeSummary(
            winnerSlot = winSlot,
            p1Won = p1Won,
            p1Rounds = state.p1RoundWins,
            p2Rounds = state.p2RoundWins,
            maxCombo = state.p1.maxComboAchieved,
            damageDealt = state.p1.totalDamageDealt,
            coinsEarned = coins,
            xpEarned = xp,
            rankDelta = rankDelta,
            lastRoundOutcome = state.authoritativeLastRoundOutcome
        )
    }
}
