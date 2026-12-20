package com.example.battle

import com.example.model.AiDifficulty
import com.example.model.AnimalId
import kotlin.math.abs
import kotlin.random.Random

/**
 * Arcade AI controller for Player 2 in Player vs AI mode.
 * Reads distance, incoming attacks, and cooldowns to move, block, dodge, jump-attack, and chain combos.
 */
class AiFighterController(
    private val difficulty: AiDifficulty = AiDifficulty.NORMAL,
    private val random: Random = Random.Default
) {
    private var frameCounter = 0
    private var cachedInput = BattleInputState()

    fun decideInput(state: BattleState): BattleInputState {
        if (state.phase != BattlePhase.FIGHTING) return BattleInputState()

        frameCounter++
        if (frameCounter % difficulty.reactionDelayFrames != 0) {
            return cachedInput.copy(
                jumpPressed = false,
                jumpAttackPressed = false,
                normalPressed = false,
                heavyPressed = false,
                specialPressed = false,
                dodgePressed = false,
                skill1Pressed = false,
                skill2Pressed = false,
                runDashPressed = false
            )
        }

        val me = state.p2
        val foe = state.p1
        val dist = abs(foe.x - me.x)
        val foeIsLeft = foe.x < me.x

        val foeAttacking = foe.action == FighterActionState.NORMAL_ATTACK ||
            foe.action == FighterActionState.HEAVY_ATTACK ||
            foe.action == FighterActionState.JUMP_ATTACK ||
            foe.action == FighterActionState.SKILL_1 ||
            foe.action == FighterActionState.SKILL_2 ||
            foe.action == FighterActionState.SPECIAL_ATTACK ||
            foe.action == FighterActionState.FINISHER

        val incomingProjectile = state.projectiles.any { it.ownerSlot == 1 && abs(it.x - me.x) < 185f }

        // Defensive reaction (includes Hold Back to Guard)
        if ((foeAttacking && dist < 145f) || incomingProjectile) {
            val roll = random.nextFloat()
            if (incomingProjectile && roll < difficulty.aggressiveness * 0.6f) {
                cachedInput = BattleInputState(jumpPressed = true, moveLeft = foeIsLeft, moveRight = !foeIsLeft)
                return cachedInput
            }
            if (me.canDodge && roll < difficulty.aggressiveness * 0.42f) {
                cachedInput = BattleInputState(dodgePressed = true, moveLeft = !foeIsLeft, moveRight = foeIsLeft)
                return cachedInput
            }
            if (roll < difficulty.aggressiveness * 0.85f) {
                cachedInput = BattleInputState(blockHeld = true)
                return cachedInput
            }
        }

        // Super Attack at medium-close range when meter >= 50%
        if (me.canSpecial && dist < 350f && random.nextFloat() < difficulty.aggressiveness * 0.55f) {
            cachedInput = BattleInputState(specialPressed = true)
            return cachedInput
        }

        // All 10 fighters: intelligent skill, run-dash, and hit-confirm combo extensions
        if (me.canCancelCombo) {
            val comboRoll = random.nextFloat()
            cachedInput = when (me.animalId) {
                AnimalId.LION -> when {
                    me.action == FighterActionState.NORMAL_ATTACK && me.normalChainCount < 2 && comboRoll < 0.72f ->
                        BattleInputState(normalPressed = true)
                    me.action == FighterActionState.NORMAL_ATTACK && me.heavyCooldownSec <= 0f && comboRoll < 0.88f ->
                        BattleInputState(heavyPressed = true)
                    me.action == FighterActionState.NORMAL_ATTACK && me.canSkill1 ->
                        BattleInputState(skill1Pressed = true)
                    (me.action == FighterActionState.HEAVY_ATTACK || me.action == FighterActionState.SKILL_1) && me.canSkill2 ->
                        BattleInputState(skill2Pressed = true)
                    else -> BattleInputState()
                }
                AnimalId.ELEPHANT -> when {
                    me.action == FighterActionState.HEAVY_ATTACK && me.normalCooldownSec <= 0f ->
                        BattleInputState(normalPressed = true)
                    me.action == FighterActionState.NORMAL_ATTACK && me.canSkill1 ->
                        BattleInputState(skill1Pressed = true)
                    me.action == FighterActionState.SKILL_1 && me.canSkill2 ->
                        BattleInputState(skill2Pressed = true)
                    else -> BattleInputState()
                }
                else -> when {
                    me.action == FighterActionState.NORMAL_ATTACK && me.canSkill1 && comboRoll < 0.50f ->
                        BattleInputState(skill1Pressed = true)
                    me.action == FighterActionState.NORMAL_ATTACK && me.heavyCooldownSec <= 0f && comboRoll < 0.85f ->
                        BattleInputState(heavyPressed = true)
                    (me.action == FighterActionState.HEAVY_ATTACK || me.action == FighterActionState.SKILL_1) && me.canSkill2 ->
                        BattleInputState(skill2Pressed = true)
                    else -> BattleInputState()
                }
            }
            if (cachedInput != BattleInputState()) return cachedInput
        }

        if (dist in 105f..310f) {
            val skillRoll = random.nextFloat()
            if (me.canSkill1 && skillRoll < difficulty.aggressiveness * 0.36f) {
                cachedInput = BattleInputState(skill1Pressed = true)
                return cachedInput
            }
            if (me.canSkill2 && dist in 125f..260f && skillRoll < difficulty.aggressiveness * 0.58f) {
                cachedInput = BattleInputState(skill2Pressed = true)
                return cachedInput
            }
            if (dist > 220f && skillRoll < difficulty.aggressiveness * 0.28f) {
                cachedInput = BattleInputState(runDashPressed = true)
                return cachedInput
            }
        }

        // Close range Punch -> Kick / Jump Attack combos
        if (dist <= 104f) {
            val roll = random.nextFloat()
            cachedInput = when {
                me.action == FighterActionState.NORMAL_ATTACK && me.heavyCooldownSec <= 0f && roll < difficulty.aggressiveness ->
                    BattleInputState(heavyPressed = true)
                me.normalCooldownSec <= 0f && roll < 0.58f ->
                    BattleInputState(normalPressed = true)
                me.heavyCooldownSec <= 0f && roll < 0.84f ->
                    BattleInputState(heavyPressed = true)
                me.jumpAttackCooldownSec <= 0f && roll < 0.94f ->
                    BattleInputState(jumpAttackPressed = true)
                else -> BattleInputState(blockHeld = true)
            }
            return cachedInput
        }

        // Approach or leap in with Jump Attack
        cachedInput = BattleInputState(
            moveLeft = foeIsLeft,
            moveRight = !foeIsLeft,
            jumpAttackPressed = dist in 150f..250f && me.jumpAttackCooldownSec <= 0f && random.nextFloat() < 0.14f * difficulty.aggressiveness,
            jumpPressed = dist > 270f && random.nextFloat() < 0.12f * difficulty.aggressiveness
        )
        return cachedInput
    }
}
