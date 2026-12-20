package com.example.battle

import com.example.model.AnimalId
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode

enum class FighterActionState {
    IDLE,
    WALK_FORWARD,
    WALK_BACK,
    RUN_DASH,
    JUMP,
    JUMP_ATTACK,
    NORMAL_ATTACK,
    HEAVY_ATTACK,
    SKILL_1,
    SKILL_2,
    BLOCK,
    DODGE,
    SPECIAL_ATTACK,
    FINISHER,
    HIT_STUN,
    KNOCKDOWN,
    VICTORY,
    DEFEAT;

    companion object {
        fun fromWire(raw: String?): FighterActionState =
            entries.firstOrNull { it.name == raw } ?: IDLE
    }
}

enum class AttackVariant {
    NEUTRAL,
    FORWARD,
    LOW,
    BACK_COUNTER,
    AERIAL_FORWARD,
    AERIAL_BACK
}

enum class BattlePhase {
    WAITING_FOR_PLAYERS,
    COUNTDOWN,
    VS_SPLASH,
    ROUND_INTRO,
    FIGHTING,
    ROUND_KO,
    MATCH_OVER
}

data class BattleInputState(
    val moveLeft: Boolean = false,
    val moveRight: Boolean = false,
    val moveDown: Boolean = false,
    val moveUp: Boolean = false,
    val jumpPressed: Boolean = false,
    val jumpAttackPressed: Boolean = false,
    val normalPressed: Boolean = false,
    val heavyPressed: Boolean = false,
    val blockHeld: Boolean = false,
    val specialPressed: Boolean = false,
    val dodgePressed: Boolean = false,
    val skill1Pressed: Boolean = false,
    val skill2Pressed: Boolean = false,
    val runDashPressed: Boolean = false,
    val attackVariant: AttackVariant = AttackVariant.NEUTRAL
)

data class FighterRuntimeState(
    val slot: Int, // 1 for P1, 2 for P2
    val name: String,
    val stats: FighterComputedStats,
    val x: Float,
    val y: Float = 0f,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val facingRight: Boolean,
    val hp: Int,
    val maxHp: Int,
    val trailingHp: Float, // Delayed red damage bar
    val superMeter: Int = 0, // 0..100
    val action: FighterActionState = FighterActionState.IDLE,
    val actionTimerSec: Float = 0f,
    val actionDurationSec: Float = 0f,
    val hitDeliveredInSwing: Boolean = false,
    val normalCooldownSec: Float = 0f,
    val heavyCooldownSec: Float = 0f,
    val jumpAttackCooldownSec: Float = 0f,
    val specialCooldownSec: Float = 0f,
    val dodgeCooldownSec: Float = 0f,
    val skill1CooldownSec: Float = 0f,
    val skill2CooldownSec: Float = 0f,
    val armorHitsRemaining: Int = 0,
    val normalChainCount: Int = 0,
    val invulnSec: Float = 0f,
    val comboCount: Int = 0,
    val comboWindowSec: Float = 0f,
    val canCancelCombo: Boolean = false,
    val totalDamageDealt: Int = 0,
    val maxComboAchieved: Int = 0,
    // Extended animation & combat state metadata (all defaulted for full wire & caller compatibility)
    val isCrouching: Boolean = false,
    val attackVariant: AttackVariant = AttackVariant.NEUTRAL,
    val lastHitHeavy: Boolean = false,
    val landingTimerSec: Float = 0f,
    val knockdownRecoverySec: Float = 0f,
    val idleCycleSec: Float = 0f,
    val wasGrounded: Boolean = true,
    val guardBroken: Boolean = false,
    val skillHitCount: Int = 0
) {
    val animalId: AnimalId get() = stats.spec.id
    val isGrounded: Boolean get() = y <= 0.5f
    val canSpecial: Boolean get() = superMeter >= 50 && specialCooldownSec <= 0f
    val canFinisher: Boolean get() = superMeter >= 100 && specialCooldownSec <= 0f
    val canDodge: Boolean get() = dodgeCooldownSec <= 0f
    val canSkill1: Boolean get() = skill1CooldownSec <= 0f
    val canSkill2: Boolean get() = skill2CooldownSec <= 0f
}

data class HitSpark(
    val id: Long,
    val x: Float,
    val y: Float,
    val colorHex: Long,
    val radius: Float,
    val lifeSec: Float,
    val maxLifeSec: Float,
    val isBlockSpark: Boolean = false
)

data class FloatingCallout(
    val id: Long,
    val x: Float,
    val y: Float,
    val text: String,
    val colorHex: Long,
    val lifeSec: Float,
    val scale: Float = 1f
)

data class ProjectileWave(
    val id: Long,
    val ownerSlot: Int,
    val animalId: AnimalId = AnimalId.LION,
    val x: Float,
    val y: Float,
    val vx: Float,
    val colorHex: Long,
    val damage: Int,
    val isFinisher: Boolean,
    val knockback: Float = 240f,
    val launchY: Float = 180f,
    val radius: Float = 58f,
    val lifeSec: Float,
    val isGroundWave: Boolean = false,
    val isSkillWave: Boolean = false
)

data class BattleState(
    val mode: GameMode,
    val stage: ArenaStage,
    val p1: FighterRuntimeState,
    val p2: FighterRuntimeState,
    val roundNumber: Int = 1,
    val p1RoundWins: Int = 0,
    val p2RoundWins: Int = 0,
    val roundTimerSec: Float = 300f,
    val superRegenTimerSec: Float = 0f,
    val phase: BattlePhase = BattlePhase.VS_SPLASH,
    val countdownStep: Int? = null,
    val fightBannerTimerSec: Float = 0f,
    val phaseBannerText: String = "VS",
    val phaseSubText: String = "",
    val phaseTimerSec: Float = 1.6f,
    val superNoticeText: String = "",
    val superNoticeTimerSec: Float = 0f,
    val hitStopSec: Float = 0f,
    val screenShake: Float = 0f,
    val sparks: List<HitSpark> = emptyList(),
    val callouts: List<FloatingCallout> = emptyList(),
    val projectiles: List<ProjectileWave> = emptyList(),
    val trainingDummyAutoBlock: Boolean = false,
    val timeOutOfCombatSec: Float = 0f,
    val winnerSlot: Int? = null,
    val authoritativeWinnerUid: String? = null,
    val authoritativeLastRoundOutcome: String? = null,
    val matchSeq: Long = 0L
) {
    val combatUnlocked: Boolean get() = phase == BattlePhase.FIGHTING
}

data class MatchOutcomeSummary(
    val winnerSlot: Int,
    val p1Won: Boolean,
    val p1Rounds: Int,
    val p2Rounds: Int,
    val maxCombo: Int,
    val damageDealt: Int,
    val coinsEarned: Int,
    val xpEarned: Int,
    val rankDelta: Int,
    val finishReason: String = "ko",
    val authoritativeWinnerUid: String? = null,
    val lastRoundOutcome: String? = null
)
