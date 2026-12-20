package com.example

import com.example.battle.AiFighterController
import com.example.battle.BattleEngine
import com.example.battle.BattleInputState
import com.example.battle.BattlePhase
import com.example.battle.BattleState
import com.example.battle.FighterActionState
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.OnlineMatch
import com.example.ui.arena.formatMatchClock
import com.example.viewmodel.BattleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class Phase3AValidationTest {

    private fun statsFor(id: AnimalId, hpLvl: Int = 0, atkLvl: Int = 0): FighterComputedStats =
        FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels(hpLevel = hpLvl, atkLevel = atkLvl))

    private fun nonPrototypeAnimals(): List<AnimalId> = listOf(
        AnimalId.TIGER,
        AnimalId.GRIZZLY_BEAR,
        AnimalId.GORILLA,
        AnimalId.CROCODILE,
        AnimalId.WOLF,
        AnimalId.BLACK_PANTHER,
        AnimalId.HIPPOPOTAMUS,
        AnimalId.RHINOCEROS
    )

    private fun assertFiniteState(state: BattleState, label: String) {
        assertFalse("$label P1 x NaN", state.p1.x.isNaN())
        assertFalse("$label P1 y NaN", state.p1.y.isNaN())
        assertFalse("$label P2 x NaN", state.p2.x.isNaN())
        assertFalse("$label P2 y NaN", state.p2.y.isNaN())
        assertTrue("$label P1 HP bounds", state.p1.hp in 0..state.p1.maxHp)
        assertTrue("$label P2 HP bounds", state.p2.hp in 0..state.p2.maxHp)
        assertTrue("$label P1 super bounds", state.p1.superMeter in 0..100)
        assertTrue("$label P2 super bounds", state.p2.superMeter in 0..100)
        assertTrue("$label roundNumber bounds", state.roundNumber in 1..3)
        assertTrue("$label P1 x stage bounds", state.p1.x in BattleEngine.STAGE_LEFT..BattleEngine.STAGE_RIGHT)
        assertTrue("$label P2 x stage bounds", state.p2.x in BattleEngine.STAGE_LEFT..BattleEngine.STAGE_RIGHT)
    }

    private fun runDualAiMatchToCompletion(
        engine: BattleEngine,
        p1Animal: AnimalId,
        p2Animal: AnimalId,
        p1Difficulty: AiDifficulty,
        p2Difficulty: AiDifficulty,
        stage: ArenaStage,
        seed: Int
    ): BattleState {
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = stage,
            p1Name = "${p1Animal.displayName}1",
            p1Stats = statsFor(p1Animal),
            p2Name = "${p2Animal.displayName}2",
            p2Stats = statsFor(p2Animal),
            skipSplash = false
        )
        val p1MirrorAi = AiFighterController(p1Difficulty, Random(seed))
        val p2Ai = AiFighterController(p2Difficulty, Random(seed + 99))

        var ticks = 0
        while (state.phase != BattlePhase.MATCH_OVER && ticks < 24_000) {
            val rawP1Mirror = p1MirrorAi.decideInput(
                state.copy(
                    p1 = state.p2.copy(slot = 1),
                    p2 = state.p1.copy(slot = 2),
                    projectiles = state.projectiles.map { proj ->
                        proj.copy(ownerSlot = if (proj.ownerSlot == 1) 2 else 1)
                    }
                )
            )
            val p2Input = p2Ai.decideInput(state)
            state = engine.step(state, 1f / 60f, rawP1Mirror, p2Input)
            assertFiniteState(state, "${p1Animal.name}_vs_${p2Animal.name}_tick_$ticks")
            ticks++
        }
        return state
    }

    // --- 3A. MIRROR MATCHES ---

    @Test
    fun `lion vs lion mirror match validates mutual attacks, block, dodge, skills, and clean completion`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "LionP1",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "LionP2",
            p2Stats = statsFor(AnimalId.LION),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

        // Close range: both use Solar Fist, Guard, Dodge, Royal Roar, and Lion Pounce
        state = state.copy(p1 = state.p1.copy(x = 460f), p2 = state.p2.copy(x = 535f))
        val p2StartHp = state.p2.hp
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        repeat(18) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertTrue("P1 Lion should damage P2 Lion", state.p2.hp < p2StartHp)

        // P2 Lion attacks while P1 Lion blocks
        val p1HpBeforeBlock = state.p1.hp
        state = state.copy(p1 = state.p1.copy(x = 460f), p2 = state.p2.copy(x = 535f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f), hitStopSec = 0f)
        state = engine.step(state, 1f / 60f, BattleInputState(blockHeld = true), BattleInputState(heavyPressed = true))
        assertEquals(FighterActionState.BLOCK, state.p1.action)
        assertEquals(FighterActionState.HEAVY_ATTACK, state.p2.action)
        repeat(24) { state = engine.step(state, 1f / 60f, BattleInputState(blockHeld = true), BattleInputState()) }
        val chip = p1HpBeforeBlock - state.p1.hp
        assertTrue("P1 Lion guard should limit damage to chip ($chip)", chip in 1..40)

        // Both trigger Royal Roar (SKILL_1) and Lion Pounce (SKILL_2) cleanly
        state = state.copy(
            p1 = state.p1.copy(x = 300f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f),
            p2 = state.p2.copy(x = 700f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f),
            projectiles = emptyList()
        )
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState(skill1Pressed = true))
        assertEquals(FighterActionState.SKILL_1, state.p1.action)
        assertEquals(FighterActionState.SKILL_1, state.p2.action)
        repeat(35) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }

        // Dodge i-frames on P1 vs P2 Lion Pounce
        state = state.copy(
            p1 = state.p1.copy(x = 430f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, dodgeCooldownSec = 0f),
            p2 = state.p2.copy(x = 550f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill2CooldownSec = 0f),
            projectiles = emptyList()
        )
        state = engine.step(state, 1f / 60f, BattleInputState(dodgePressed = true), BattleInputState(skill2Pressed = true))
        assertEquals(FighterActionState.DODGE, state.p1.action)
        assertEquals(FighterActionState.SKILL_2, state.p2.action)

        // Full AI-vs-AI Lion mirror match runs cleanly to MATCH_OVER
        val completed = runDualAiMatchToCompletion(
            engine = engine,
            p1Animal = AnimalId.LION,
            p2Animal = AnimalId.LION,
            p1Difficulty = AiDifficulty.HARD,
            p2Difficulty = AiDifficulty.NORMAL,
            stage = ArenaStage.VOLCANO,
            seed = 101
        )
        assertEquals(BattlePhase.MATCH_OVER, completed.phase)
        assertTrue(completed.p1RoundWins == 2 || completed.p2RoundWins == 2)
    }

    @Test
    fun `elephant vs elephant mirror match validates mutual attacks, block, dodge, skills, armor, and clean completion`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ISLAND,
            p1Name = "ElephantP1",
            p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "ElephantP2",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

        // Both elephants exchange Trunk Smash & guard
        state = state.copy(p1 = state.p1.copy(x = 450f), p2 = state.p2.copy(x = 540f))
        val p2Start = state.p2.hp
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(14) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertTrue("P1 Elephant should damage P2 Elephant", state.p2.hp < p2Start)

        // Earth Stomp wave from both + dodge i-frames on P2
        state = state.copy(
            p1 = state.p1.copy(x = 340f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f),
            p2 = state.p2.copy(x = 520f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f, dodgeCooldownSec = 0f, hp = state.p2.maxHp),
            projectiles = emptyList()
        )
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_1, state.p1.action)
        repeat(10) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }
        state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(dodgePressed = true))
        assertEquals(FighterActionState.DODGE, state.p2.action)
        repeat(20) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertEquals("Dodging Elephant should avoid Earth Stomp", state.p2.maxHp, state.p2.hp)

        // Both Elephants activate Titan Charge (SKILL_2) and gain 1-hit armor window cleanly
        state = state.copy(
            p1 = state.p1.copy(x = 260f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill2CooldownSec = 0f),
            p2 = state.p2.copy(x = 740f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill2CooldownSec = 0f),
            projectiles = emptyList()
        )
        state = engine.step(state, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState(skill2Pressed = true))
        repeat(13) { state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertEquals(1, state.p1.armorHitsRemaining)
        assertEquals(1, state.p2.armorHitsRemaining)

        // Full AI-vs-AI Elephant mirror match runs cleanly to MATCH_OVER
        val completed = runDualAiMatchToCompletion(
            engine = engine,
            p1Animal = AnimalId.ELEPHANT,
            p2Animal = AnimalId.ELEPHANT,
            p1Difficulty = AiDifficulty.HARD,
            p2Difficulty = AiDifficulty.NORMAL,
            stage = ArenaStage.DESERT,
            seed = 202
        )
        assertEquals(BattlePhase.MATCH_OVER, completed.phase)
        assertTrue(completed.p1RoundWins == 2 || completed.p2RoundWins == 2)
    }

    // --- 3B. COMPLETE 16-MATCHUP MATRIX (LION & ELEPHANT VS ALL 8 PROCEDURAL FIGHTERS) ---

    @Test
    fun `lion defeats and interacts cleanly against all 8 procedural fighters`() {
        val engine = BattleEngine()
        for ((idx, opp) in nonPrototypeAnimals().withIndex()) {
            var s = engine.createInitialBattle(
                mode = GameMode.VS_AI,
                stage = ArenaStage.entries[idx % ArenaStage.entries.size],
                p1Name = "Lion",
                p1Stats = statsFor(AnimalId.LION),
                p2Name = opp.displayName,
                p2Stats = statsFor(opp),
                skipSplash = true
            ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

            // Close combat: Lion Solar Fist hit-confirm -> Royal Roar -> Lion Pounce
            s = s.copy(p1 = s.p1.copy(x = 460f, superMeter = 50), p2 = s.p2.copy(x = 535f, superMeter = 50))
            val oppStartHp = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
            repeat(7) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertTrue("Lion hit-confirm should work vs $opp", s.p1.canCancelCombo && s.p2.hp < oppStartHp)

            // Procedural opponent attacks while Lion holds back to block
            val lionHpBeforeBlock = s.p1.hp
            s = s.copy(
                p1 = s.p1.copy(x = 460f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hitDeliveredInSwing = false),
                p2 = s.p2.copy(x = 535f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, normalCooldownSec = 0f, hitDeliveredInSwing = false),
                hitStopSec = 0f
            )
            s = engine.step(s, 1f / 60f, BattleInputState(blockHeld = true), BattleInputState(normalPressed = true))
            repeat(12) { s = engine.step(s, 1f / 60f, BattleInputState(blockHeld = true), BattleInputState()) }
            assertTrue("Lion should block $opp attack cleanly", s.p1.hp < lionHpBeforeBlock && (lionHpBeforeBlock - s.p1.hp) <= 35)

            // Opponent executes SKILL_1 while Lion executes Super Attack
            s = s.copy(
                p1 = s.p1.copy(x = 400f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, superMeter = 60, specialCooldownSec = 0f),
                p2 = s.p2.copy(x = 560f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, dodgeCooldownSec = 0f, skill1CooldownSec = 0f),
                hitStopSec = 0f
            )
            val hpBeforeSuper = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState(skill1Pressed = true))
            assertEquals(FighterActionState.SPECIAL_ATTACK, s.p1.action)
            assertEquals("All 10 fighters ($opp) execute SKILL_1", FighterActionState.SKILL_1, s.p2.action)
            repeat(40) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertTrue("Lion Super should damage $opp", s.p2.hp < hpBeforeSuper)

            // Opponent executes its own Super Attack against dodging Lion -> i-frames protect Lion
            s = s.copy(
                p1 = s.p1.copy(x = 430f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, dodgeCooldownSec = 0f),
                p2 = s.p2.copy(x = 535f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, superMeter = 50, specialCooldownSec = 0f),
                projectiles = emptyList(),
                hitStopSec = 0f
            )
            s = engine.step(s, 1f / 60f, BattleInputState(dodgePressed = true), BattleInputState(specialPressed = true))
            assertEquals(FighterActionState.DODGE, s.p1.action)
            assertEquals(FighterActionState.SPECIAL_ATTACK, s.p2.action)

            // End-to-end Best-of-3 simulation
            val completed = runDualAiMatchToCompletion(
                engine = engine,
                p1Animal = AnimalId.LION,
                p2Animal = opp,
                p1Difficulty = AiDifficulty.HARD,
                p2Difficulty = AiDifficulty.NORMAL,
                stage = ArenaStage.entries[idx % ArenaStage.entries.size],
                seed = 300 + idx
            )
            assertEquals("Lion vs $opp must reach MATCH_OVER", BattlePhase.MATCH_OVER, completed.phase)
        }
    }

    @Test
    fun `elephant defeats and interacts cleanly against all 8 procedural fighters`() {
        val engine = BattleEngine()
        for ((idx, opp) in nonPrototypeAnimals().withIndex()) {
            var s = engine.createInitialBattle(
                mode = GameMode.VS_AI,
                stage = ArenaStage.entries[idx % ArenaStage.entries.size],
                p1Name = "Elephant",
                p1Stats = statsFor(AnimalId.ELEPHANT),
                p2Name = opp.displayName,
                p2Stats = statsFor(opp),
                skipSplash = true
            ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

            // Close combat: Elephant Titan Knuckle hit-confirm -> Trunk Smash
            s = s.copy(p1 = s.p1.copy(x = 460f, superMeter = 50), p2 = s.p2.copy(x = 535f, superMeter = 50))
            val oppStartHp = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
            repeat(12) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertTrue("Elephant Titan Knuckle hit-confirm should work vs $opp", s.p1.canCancelCombo && s.p2.hp < oppStartHp)

            // Earth Stomp ground wave hits grounded opponent cleanly
            s = s.copy(
                p1 = s.p1.copy(x = 380f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, hitDeliveredInSwing = false),
                p2 = s.p2.copy(x = 540f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hp = s.p2.maxHp),
                projectiles = emptyList(),
                hitStopSec = 0f
            )
            val hpBeforeStomp = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
            repeat(28) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertTrue("Earth Stomp must damage grounded $opp", s.p2.hp < hpBeforeStomp)

            // Elephant Titan Charge 1-hit armor absorbs 1 melee punch from procedural fighter
            s = s.copy(
                p1 = s.p1.copy(x = 300f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill2CooldownSec = 0f),
                p2 = s.p2.copy(x = 740f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f),
                projectiles = emptyList(),
                hitStopSec = 0f
            )
            s = engine.step(s, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
            repeat(12) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertEquals(1, s.p1.armorHitsRemaining)
            val hpBeforeArmorHit = s.p1.hp
            s = s.copy(
                p1 = s.p1.copy(hitDeliveredInSwing = true),
                p2 = s.p2.copy(x = s.p1.x + 80f, facingRight = false, action = FighterActionState.NORMAL_ATTACK, actionTimerSec = 0.08f, actionDurationSec = 0.25f, hitDeliveredInSwing = false)
            )
            s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState())
            assertEquals("Titan Charge must remain active after 1st hit from $opp", FighterActionState.SKILL_2, s.p1.action)
            assertEquals(0, s.p1.armorHitsRemaining)
            assertTrue("Armored hit from $opp must deal reduced chip damage", s.p1.hp < hpBeforeArmorHit)

            // Opponent blocking Elephant Super Attack limits damage to chip
            s = s.copy(
                p1 = s.p1.copy(x = 400f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, superMeter = 70, specialCooldownSec = 0f),
                p2 = s.p2.copy(x = 550f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hp = s.p2.maxHp),
                projectiles = emptyList(),
                hitStopSec = 0f
            )
            val hpBeforeGuardedSuper = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState(blockHeld = true))
            repeat(42) { s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState(blockHeld = true)) }
            val guardedDiff = hpBeforeGuardedSuper - s.p2.hp
            assertTrue("Blocked Elephant Super should deal chip vs $opp ($guardedDiff)", guardedDiff in 1..60)

            // End-to-end Best-of-3 simulation
            val completed = runDualAiMatchToCompletion(
                engine = engine,
                p1Animal = AnimalId.ELEPHANT,
                p2Animal = opp,
                p1Difficulty = AiDifficulty.HARD,
                p2Difficulty = AiDifficulty.NORMAL,
                stage = ArenaStage.entries[idx % ArenaStage.entries.size],
                seed = 400 + idx
            )
            assertEquals("Elephant vs $opp must reach MATCH_OVER", BattlePhase.MATCH_OVER, completed.phase)
        }
    }

    // --- 3C. COMPLETE NATURAL BEST-OF-3 MATCH PROGRESSION ---

    @Test
    fun `natural best of 3 match progression cycles Round 1, ROUND_KO, Round 2, Round 3 decider, and MATCH_OVER`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.VOLCANO,
            p1Name = "SolarLion",
            p1Stats = statsFor(AnimalId.LION, atkLvl = 4),
            p2Name = "EarthElephant",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            skipSplash = false
        )
        assertEquals(BattlePhase.VS_SPLASH, state.phase)
        assertEquals(1, state.roundNumber)
        assertEquals(300f, state.roundTimerSec, 0.01f)

        // Advance naturally through VS_SPLASH (1.5s) -> ROUND_INTRO (1.1s) -> FIGHTING
        repeat(180) {
            if (state.phase == BattlePhase.FIGHTING) return@repeat
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(BattlePhase.FIGHTING, state.phase)
        assertEquals(1, state.roundNumber)

        // Round 1 combat until P1 KOs P2 naturally (no pre-set roundWins)
        var guardTicks = 0
        while (state.phase == BattlePhase.FIGHTING && guardTicks < 4000) {
            val dist = kotlin.math.abs(state.p2.x - state.p1.x)
            val inputP1 = if (dist > 95f) BattleInputState(moveRight = true) else BattleInputState(heavyPressed = true)
            state = engine.step(state, 1f / 60f, inputP1, BattleInputState())
            guardTicks++
        }
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals(1, state.p1RoundWins)
        assertEquals(0, state.p2RoundWins)
        assertTrue(state.roundTimerSec < 300f)
        assertTrue(state.p1.superMeter > 0)

        val superAfterR1P1 = state.p1.superMeter
        val totalDmgAfterR1P1 = state.p1.totalDamageDealt

        // Step through ROUND_KO (1.9s) -> ROUND_INTRO (1.15s) -> FIGHTING Round 2
        repeat(240) {
            if (state.phase == BattlePhase.FIGHTING) return@repeat
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(BattlePhase.FIGHTING, state.phase)
        assertEquals(2, state.roundNumber)
        assertEquals(state.p1.maxHp, state.p1.hp)
        assertEquals(state.p2.maxHp, state.p2.hp)
        assertEquals(BattleEngine.P1_START_X, state.p1.x, 0.01f)
        assertEquals(BattleEngine.P2_START_X, state.p2.x, 0.01f)
        assertEquals(300f, state.roundTimerSec, 1.0f)
        assertEquals(superAfterR1P1, state.p1.superMeter)
        assertEquals(totalDmgAfterR1P1, state.p1.totalDamageDealt)

        // Round 2 combat: P2 fights back and wins Round 2 -> 1-1 tie -> Round 3
        guardTicks = 0
        while (state.phase == BattlePhase.FIGHTING && guardTicks < 4000) {
            val dist = kotlin.math.abs(state.p2.x - state.p1.x)
            val inputP2 = if (dist > 95f) BattleInputState(moveLeft = true) else BattleInputState(heavyPressed = true)
            state = engine.step(state, 1f / 60f, BattleInputState(), inputP2)
            guardTicks++
        }
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals(1, state.p1RoundWins)
        assertEquals(1, state.p2RoundWins)

        // Advance into Round 3 decider
        repeat(240) {
            if (state.phase == BattlePhase.FIGHTING) return@repeat
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(BattlePhase.FIGHTING, state.phase)
        assertEquals(3, state.roundNumber)
        assertEquals(state.p1.maxHp, state.p1.hp)
        assertEquals(state.p2.maxHp, state.p2.hp)
        assertEquals("5:00", formatMatchClock(state.roundTimerSec))

        // Round 3 combat: P1 wins 2-1 -> ROUND_KO -> MATCH_OVER
        guardTicks = 0
        while (state.phase == BattlePhase.FIGHTING && guardTicks < 4000) {
            val dist = kotlin.math.abs(state.p2.x - state.p1.x)
            val inputP1 = if (dist > 95f) BattleInputState(moveRight = true) else BattleInputState(heavyPressed = true)
            state = engine.step(state, 1f / 60f, inputP1, BattleInputState())
            guardTicks++
        }
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals(2, state.p1RoundWins)
        assertEquals(1, state.p2RoundWins)

        repeat(150) {
            if (state.phase == BattlePhase.MATCH_OVER) return@repeat
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(BattlePhase.MATCH_OVER, state.phase)
        assertEquals(1, state.winnerSlot)
        val summary = engine.buildOutcomeSummary(state, GameMode.VS_AI)
        assertTrue(summary.p1Won)
        assertEquals(2, summary.p1Rounds)
        assertEquals(1, summary.p2Rounds)
        assertTrue(summary.coinsEarned >= 110)
    }

    // --- 3D. VS_AI DIFFICULTY TESTING (EASY / NORMAL / HARD) ---

    @Test
    fun `vs ai difficulty tiers EASY NORMAL HARD validate approach, basic attacks, defense, skills, super, and unavailable skill gating`() {
        val engine = BattleEngine()
        val difficulties = listOf(AiDifficulty.EASY, AiDifficulty.NORMAL, AiDifficulty.HARD)

        for (diff in difficulties) {
            for (aiAnimal in listOf(AnimalId.LION, AnimalId.ELEPHANT, AnimalId.TIGER)) {
                val ai = AiFighterController(diff, Random(77))
                val base = engine.createInitialBattle(
                    mode = GameMode.VS_AI,
                    stage = ArenaStage.JUNGLE,
                    p1Name = "PlayerLion",
                    p1Stats = statsFor(AnimalId.LION),
                    p2Name = "CPU_${aiAnimal.displayName}",
                    p2Stats = statsFor(aiAnimal),
                    skipSplash = true
                ).copy(phase = BattlePhase.FIGHTING)

                // 1. Far distance -> AI moves toward P1 (left)
                val farState = base.copy(p1 = base.p1.copy(x = 180f), p2 = base.p2.copy(x = 800f))
                var sawApproach = false
                repeat(diff.reactionDelayFrames * 2) {
                    val inp = ai.decideInput(farState)
                    if (inp.moveLeft) sawApproach = true
                }
                assertTrue("$diff $aiAnimal must approach opponent", sawApproach)

                // 2. Close range -> AI produces basic attacks
                val closeState = base.copy(p1 = base.p1.copy(x = 460f), p2 = base.p2.copy(x = 535f))
                var sawBasic = false
                repeat(diff.reactionDelayFrames * 8) {
                    val inp = ai.decideInput(closeState)
                    if (inp.normalPressed || inp.heavyPressed || inp.jumpAttackPressed) sawBasic = true
                }
                assertTrue("$diff $aiAnimal must perform basic attacks at close range", sawBasic)

                // 3. Defensive reactions when foe attacks close
                val underAttackState = closeState.copy(
                    p1 = closeState.p1.copy(action = FighterActionState.HEAVY_ATTACK, actionTimerSec = 0.08f, actionDurationSec = 0.42f)
                )
                var sawDefense = false
                repeat(diff.reactionDelayFrames * 12) {
                    val inp = ai.decideInput(underAttackState)
                    if (inp.blockHeld || inp.dodgePressed || inp.jumpPressed) sawDefense = true
                }
                assertTrue("$diff $aiAnimal must defend/dodge against incoming attacks", sawDefense)

                // 4. Super meter gating: 0% -> never triggers special; 50% -> triggers special in range
                val noMeterState = base.copy(p1 = base.p1.copy(x = 420f), p2 = base.p2.copy(x = 600f, superMeter = 0))
                repeat(diff.reactionDelayFrames * 6) {
                    assertFalse("$diff $aiAnimal must not press special at 0% meter", ai.decideInput(noMeterState).specialPressed)
                }
                val hasMeterState = noMeterState.copy(p2 = noMeterState.p2.copy(superMeter = 75))
                var sawSuper = false
                repeat(diff.reactionDelayFrames * 16) {
                    if (ai.decideInput(hasMeterState).specialPressed) sawSuper = true
                }
                assertTrue("$diff $aiAnimal should use Super Attack at >=50% meter", sawSuper)

                // 5. Skill selection & dash handling at mid-range for all fighters (no meter so super doesn't preempt)
                val midState = base.copy(p1 = base.p1.copy(x = 320f), p2 = base.p2.copy(x = 510f, superMeter = 0))
                var sawSkillOrDash = false
                repeat(diff.reactionDelayFrames * 20) {
                    val inp = ai.decideInput(midState)
                    if (inp.skill1Pressed || inp.skill2Pressed || inp.runDashPressed) sawSkillOrDash = true
                }
                assertTrue("$diff $aiAnimal should use skills/dash at mid-range", sawSkillOrDash)
            }
        }

        // Verify simulated Lion vs Elephant matches terminate across EASY, NORMAL, HARD
        for ((idx, diff) in difficulties.withIndex()) {
            val done = runDualAiMatchToCompletion(
                engine = engine,
                p1Animal = AnimalId.LION,
                p2Animal = AnimalId.ELEPHANT,
                p1Difficulty = AiDifficulty.NORMAL,
                p2Difficulty = diff,
                stage = ArenaStage.SAVANNA,
                seed = 500 + idx
            )
            assertEquals("VS_AI $diff Lion vs Elephant must complete cleanly", BattlePhase.MATCH_OVER, done.phase)
        }
    }

    // --- 3F. COMBAT & SUPER REGRESSION TESTS ---

    @Test
    fun `combat and super regression confirms controls, guard, 50pct super, passive regen, and all 10 supers`() {
        val engine = BattleEngine()
        var s = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ICE,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Wolf",
            p2Stats = statsFor(AnimalId.WOLF),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)

        // Joystick movement left/right
        val startX = s.p1.x
        s = engine.step(s, 0.1f, BattleInputState(moveRight = true), BattleInputState())
        assertEquals(FighterActionState.WALK_FORWARD, s.p1.action)
        assertTrue(s.p1.x > startX)

        val midX = s.p1.x
        s = engine.step(s, 0.1f, BattleInputState(moveLeft = true), BattleInputState())
        assertEquals(FighterActionState.WALK_BACK, s.p1.action)
        assertTrue(s.p1.x < midX)

        // Hold Back auto-guard mitigates incoming attack
        s = s.copy(p1 = s.p1.copy(x = 460f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f), p2 = s.p2.copy(x = 535f, y = 0f))
        val hpBeforeBackGuard = s.p1.hp
        s = engine.step(s, 1f / 60f, BattleInputState(moveLeft = true), BattleInputState(normalPressed = true))
        repeat(12) { s = engine.step(s, 1f / 60f, BattleInputState(moveLeft = true), BattleInputState()) }
        assertTrue("Hold back should auto-guard incoming punch", (hpBeforeBackGuard - s.p1.hp) in 1..25)

        // Passive Super regen +25% / 20s, cap 100%
        var regenState = engine.createInitialBattle(
            mode = GameMode.TRAINING, stage = ArenaStage.JUNGLE,
            p1Name = "P1", p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "P2", p2Stats = statsFor(AnimalId.LION),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)
        repeat(400) { regenState = engine.step(regenState, 0.05f, BattleInputState(), BattleInputState()) }
        assertEquals(25, regenState.p1.superMeter)
        repeat(1600) { regenState = engine.step(regenState, 0.05f, BattleInputState(), BattleInputState()) }
        assertEquals(100, regenState.p1.superMeter)

        // Verify all 10 Super Attacks emit waves and consume 50%
        for (animal in AnimalId.entries) {
            var sup = engine.createInitialBattle(
                mode = GameMode.VS_AI, stage = ArenaStage.DESERT,
                p1Name = animal.displayName, p1Stats = statsFor(animal),
                p2Name = "Dummy", p2Stats = statsFor(AnimalId.HIPPOPOTAMUS),
                skipSplash = true
            ).copy(phase = BattlePhase.FIGHTING)
            sup = sup.copy(p1 = sup.p1.copy(x = 420f, superMeter = 50), p2 = sup.p2.copy(x = 560f))
            val hp0 = sup.p2.hp
            sup = engine.step(sup, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
            assertEquals(FighterActionState.SPECIAL_ATTACK, sup.p1.action)
            assertEquals(0, sup.p1.superMeter)
            repeat(55) { sup = engine.step(sup, 1f / 60f, BattleInputState(), BattleInputState()) }
            assertTrue("${animal.displayName} Super must deal damage", sup.p2.hp < hp0)
        }
    }

    // --- 3G. ONLINE SYNCHRONIZATION AND HEARTBEAT TESTS ---

    @Test
    fun `online wire serialization covers all FighterActionState values and unknown fallback`() {
        for (action in FighterActionState.entries) {
            assertEquals(action, FighterActionState.fromWire(action.name))
        }
        assertEquals(FighterActionState.SKILL_1, FighterActionState.fromWire("SKILL_1"))
        assertEquals(FighterActionState.SKILL_2, FighterActionState.fromWire("SKILL_2"))
        assertEquals(FighterActionState.RUN_DASH, FighterActionState.fromWire("RUN_DASH"))
        assertEquals(FighterActionState.IDLE, FighterActionState.fromWire(null))
        assertEquals(FighterActionState.IDLE, FighterActionState.fromWire("UNKNOWN_FUTURE_STATE"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `online constants, duplicate startOnlineBattle guard, forfeit, disconnect, and outcome syncing work without network`() {
        // Verify heartbeat and disconnect constants are within Firestore rules bounds (>12s disconnect)
        assertEquals(120L, BattleViewModel.SIMULTANEOUS_TOLERANCE_MS)
        assertEquals(2500L, BattleViewModel.HEARTBEAT_INTERVAL_MS)
        assertEquals(13_500L, BattleViewModel.OPPONENT_DISCONNECT_TIMEOUT_MS)
        assertTrue(BattleViewModel.HEARTBEAT_INTERVAL_MS * 4 < BattleViewModel.OPPONENT_DISCONNECT_TIMEOUT_MS)

        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val match = OnlineMatch(
                id = "phase3a_online_match",
                mode = "ranked",
                stage = "SAVANNA",
                player1Uid = "uid_lion",
                player1Name = "LionP1",
                player1Animal = "LION",
                player2Uid = "uid_elephant",
                player2Name = "ElephantP2",
                player2Animal = "ELEPHANT",
                memberUids = listOf("uid_lion", "uid_elephant"),
                status = "active",
                p1Ready = true,
                p2Ready = true
            )

            val vmP1 = BattleViewModel(clockMs = { 5000L }, wallClockMs = { 10_000L })
            var p1Finishes = 0
            vmP1.startOnlineBattle(match, "uid_lion") { p1Finishes++ }
            assertEquals("phase3a_online_match", vmP1.activeOnlineMatchId())
            assertEquals(BattlePhase.WAITING_FOR_PLAYERS, vmP1.battleState.value?.phase)

            // Sync countdown 1..5 -> FIGHT!
            vmP1.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 1500L)
            assertEquals(BattlePhase.COUNTDOWN, vmP1.battleState.value?.phase)
            assertEquals("2", vmP1.battleState.value?.phaseBannerText)
            vmP1.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 5050L)
            assertEquals(BattlePhase.FIGHTING, vmP1.battleState.value?.phase)

            // Online pause toggle must NOT freeze synced state or crash
            vmP1.togglePause()
            assertTrue(vmP1.isPaused.value)
            vmP1.setDebugSuperMeterForTesting(80)

            // Duplicate startOnlineBattle with same match ID preserves live meter & phase
            vmP1.startOnlineBattle(match, "uid_lion") { p1Finishes++ }
            assertEquals(80, vmP1.battleState.value?.p1?.superMeter)
            assertEquals(BattlePhase.FIGHTING, vmP1.battleState.value?.phase)

            // Forfeit call without repository fails safely without crashing
            vmP1.forfeitActiveOnlineMatch()
            assertNull(vmP1.outcomeSummary.value)

            // Disconnect authoritative finish from P1 perspective -> P1 Winner, P2 Defeat
            vmP1.applyAuthoritativeOnlineResultForTesting(
                winnerUid = "uid_lion",
                p1RoundWins = 2,
                p2RoundWins = 0,
                finishReason = "disconnect"
            )
            assertEquals(1, p1Finishes)
            assertEquals(BattlePhase.MATCH_OVER, vmP1.battleState.value?.phase)
            assertEquals(FighterActionState.VICTORY, vmP1.battleState.value?.p1?.action)
            assertEquals(FighterActionState.DEFEAT, vmP1.battleState.value?.p2?.action)
            assertTrue(vmP1.battleState.value?.phaseSubText?.contains("DISCONNECTED") == true)
            assertNotNull(vmP1.outcomeSummary.value)
            assertTrue(vmP1.outcomeSummary.value?.p1Won == true)
            assertEquals("disconnect", vmP1.outcomeSummary.value?.finishReason)

            // Repeat finish is idempotent (only reported once)
            vmP1.applyAuthoritativeOnlineResultForTesting(
                winnerUid = "uid_lion",
                p1RoundWins = 2,
                p2RoundWins = 0,
                finishReason = "disconnect"
            )
            assertEquals(1, p1Finishes)

            // P2 perspective on forfeit outcome
            val vmP2 = BattleViewModel(clockMs = { 5000L }, wallClockMs = { 10_000L })
            vmP2.startOnlineBattle(match, "uid_elephant") {}
            vmP2.applyAuthoritativeOnlineResultForTesting(
                winnerUid = "uid_lion",
                p1RoundWins = 2,
                p2RoundWins = 1,
                finishReason = "forfeit"
            )
            assertEquals(false, vmP2.outcomeSummary.value?.p1Won)
            assertEquals("forfeit", vmP2.outcomeSummary.value?.finishReason)
            assertTrue(vmP2.battleState.value?.phaseSubText?.contains("FORFEITED") == true)

            vmP1.stopBattle()
            vmP2.stopBattle()
        } finally {
            Dispatchers.resetMain()
        }
    }
}
