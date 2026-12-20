package com.example.battle

import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatCoreParityTest {

    private fun statsFor(
        id: AnimalId,
        hpLvl: Int = 0,
        atkLvl: Int = 0,
        defLvl: Int = 0,
        spdLvl: Int = 0
    ): FighterComputedStats = FighterComputedStats(
        spec = AnimalCatalog.byId(id),
        upgrades = AnimalUpgradeLevels(
            hpLevel = hpLvl,
            atkLevel = atkLvl,
            defLevel = defLvl,
            spdLevel = spdLvl
        )
    )

    private fun fightingState(
        p1Animal: AnimalId = AnimalId.LION,
        p2Animal: AnimalId = AnimalId.TIGER,
        p1Stats: FighterComputedStats = statsFor(p1Animal),
        p2Stats: FighterComputedStats = statsFor(p2Animal),
        mode: GameMode = GameMode.VS_AI,
        stage: ArenaStage = ArenaStage.SAVANNA
    ): BattleState {
        val engine = BattleEngine()
        return engine.createInitialBattle(
            mode = mode,
            stage = stage,
            p1Name = "P1-${p1Animal.displayName}",
            p1Stats = p1Stats,
            p2Name = "P2-${p2Animal.displayName}",
            p2Stats = p2Stats,
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")
    }

    @Test
    fun `roster catalog upgrade formulas and wire fallbacks match original specification`() {
        assertEquals(10, AnimalCatalog.all.size)
        assertEquals(10, AnimalId.entries.size)
        assertEquals(6, ArenaStage.entries.size)
        assertEquals(5, GameMode.entries.size)

        val upgraded = statsFor(AnimalId.LION, hpLvl = 2, atkLvl = 3, defLvl = 4, spdLvl = 5)
        assertEquals(1050 + 2 * 85, upgraded.maxHp)
        assertEquals(92 + 3 * 8, upgraded.attack)
        assertEquals(78 + 4 * 6, upgraded.defense)
        assertEquals(82 + 5 * 6, upgraded.speed)
        assertEquals(240f + (82 + 5 * 6) * 2.4f, upgraded.moveSpeedPxPerSec, 0.001f)
        assertEquals(1 + 2 + 3 + 4 + 5, upgraded.upgrades.totalLevel)

        val parsed = AnimalUpgradeLevels.fromMap(
            mapOf("hp" to 25L, "LION_atk" to -4L, "def" to 6L, "spd" to 10L),
            AnimalId.LION
        )
        assertEquals(10, parsed.hpLevel)
        assertEquals(0, parsed.atkLevel)
        assertEquals(6, parsed.defLevel)
        assertEquals(10, parsed.spdLevel)
        assertEquals(AnimalUpgradeLevels(), AnimalUpgradeLevels.fromMap(emptyMap(), AnimalId.TIGER))

        assertEquals(80, AnimalCatalog.upgradeCost(0))
        assertEquals(210, AnimalCatalog.upgradeCost(2))
        assertEquals(120, AnimalCatalog.xpNeededForLevel(1))
        assertEquals(270, AnimalCatalog.xpNeededForLevel(3))

        assertEquals(AnimalId.ELEPHANT, AnimalId.fromWire("ELEPHANT"))
        assertEquals(AnimalId.LION, AnimalId.fromWire("UNKNOWN"))
        assertEquals(ArenaStage.VOLCANO, ArenaStage.fromWire("VOLCANO"))
        assertEquals(ArenaStage.SAVANNA, ArenaStage.fromWire("UNKNOWN"))
        assertEquals(GameMode.PRIVATE_ROOM, GameMode.fromWire("PRIVATE_ROOM"))
        assertEquals(GameMode.VS_AI, GameMode.fromWire("UNKNOWN"))
        assertEquals(FighterActionState.SKILL_2, FighterActionState.fromWire("SKILL_2"))
        assertEquals(FighterActionState.IDLE, FighterActionState.fromWire("UNKNOWN"))
    }

    @Test
    fun `movement, run dash, stage boundary clamping, gravity, and pushbox separation behave deterministically`() {
        val engine = BattleEngine()
        var state = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.TIGER)

        // Walk forward & backward
        val startP1X = state.p1.x
        state = engine.step(state, 1f / 60f, BattleInputState(moveRight = true), BattleInputState(moveRight = true))
        assertEquals(FighterActionState.WALK_FORWARD, state.p1.action)
        assertEquals(FighterActionState.WALK_BACK, state.p2.action)
        assertTrue(state.p1.x > startP1X)

        // Run dash (integratePhysics applies 0.94f damping on step 1)
        state = engine.step(state, 1f / 60f, BattleInputState(runDashPressed = true), BattleInputState())
        assertEquals(FighterActionState.RUN_DASH, state.p1.action)
        assertEquals(state.p1.stats.moveSpeedPxPerSec * 1.85f * 0.94f, state.p1.vx, 0.5f)

        // Stage clamping at STAGE_LEFT and STAGE_RIGHT
        state = state.copy(
            p1 = state.p1.copy(x = BattleEngine.STAGE_LEFT + 1f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f),
            p2 = state.p2.copy(x = BattleEngine.STAGE_RIGHT - 1f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f)
        )
        repeat(10) {
            state = engine.step(state, 1f / 60f, BattleInputState(moveLeft = true), BattleInputState(moveRight = true))
        }
        assertEquals(BattleEngine.STAGE_LEFT, state.p1.x, 0.001f)
        assertEquals(BattleEngine.STAGE_RIGHT, state.p2.x, 0.001f)

        // Ground pushbox separation enforces MIN_BODY_SEPARATION = 66f
        state = state.copy(
            p1 = state.p1.copy(x = 490f, y = 0f, vx = 0f, vy = 0f),
            p2 = state.p2.copy(x = 510f, y = 0f, vx = 0f, vy = 0f)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        assertTrue(abs(state.p2.x - state.p1.x) >= BattleEngine.MIN_BODY_SEPARATION - 0.01f)

        // Gravity jump arc returns to ground cleanly and skips pushbox when |dy| > 90f
        var airState = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.ELEPHANT)
        airState = airState.copy(p1 = airState.p1.copy(x = 460f), p2 = airState.p2.copy(x = 540f))
        airState = engine.step(airState, 1f / 60f, BattleInputState(jumpPressed = true, moveRight = true), BattleInputState())
        assertEquals(FighterActionState.JUMP, airState.p1.action)
        var peakY = 0f
        repeat(50) {
            airState = engine.step(airState, 1f / 60f, BattleInputState(moveRight = true), BattleInputState())
            peakY = max(peakY, airState.p1.y)
        }
        assertTrue("Lion should jump above 90f", peakY > 120f)
        assertTrue("Lion should land back at y=0 within 50 frames", airState.p1.isGrounded)
    }

    @Test
    fun `damage mitigation, minimum 4 damage floor, hold-back guard, block chip, and dodge invulnerability`() {
        val engine = BattleEngine()
        val state = fightingState(
            p1Animal = AnimalId.LION,
            p2Animal = AnimalId.ELEPHANT,
            p1Stats = statsFor(AnimalId.LION),
            p2Stats = statsFor(AnimalId.ELEPHANT)
        ).copy(
            p1 = fightingState(AnimalId.LION, AnimalId.ELEPHANT).p1.copy(x = 460f),
            p2 = fightingState(AnimalId.LION, AnimalId.ELEPHANT).p2.copy(x = 535f)
        )

        // Exact Solar Fist (Punch) damage formula check:
        // Lion atk=92 -> raw=(92*0.75).roundToInt()=69, Elephant def=98 -> mit=100/(100+98*0.55)
        val expectedRaw = (92f * 0.75f).roundToInt()
        val expectedMit = 100f / (100f + 98f * 0.55f)
        val expectedCleanDmg = max(4, (expectedRaw * expectedMit).roundToInt())
        val expectedBlockedDmg = max(4, (expectedRaw * expectedMit * 0.22f).roundToInt())

        var unblocked = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(7) {
            unblocked = engine.step(unblocked, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(expectedCleanDmg, state.p2.hp - unblocked.p2.hp)
        assertEquals(12, unblocked.p1.superMeter)
        assertEquals(8, unblocked.p2.superMeter)

        // Hold-back auto-guard when moving away during incoming attack applies 0.22f chip multiplier
        var guarded = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState(moveRight = true))
        repeat(7) {
            guarded = engine.step(guarded, 1f / 60f, BattleInputState(), BattleInputState(moveRight = true))
        }
        assertEquals(expectedBlockedDmg, state.p2.hp - guarded.p2.hp)
        assertFalse(guarded.p1.canCancelCombo)

        // Minimum damage floor of 4 even with massive defense
        val ultraTank = fightingState(
            p1Animal = AnimalId.WOLF, // base atk 90
            p2Animal = AnimalId.HIPPOPOTAMUS,
            p2Stats = FighterComputedStats(
                AnimalCatalog.byId(AnimalId.HIPPOPOTAMUS).copy(baseDefense = 10000),
                AnimalUpgradeLevels()
            )
        ).let { s -> s.copy(p1 = s.p1.copy(x = 460f), p2 = s.p2.copy(x = 535f)) }
        var floorState = engine.step(ultraTank, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState(blockHeld = true))
        repeat(7) {
            floorState = engine.step(floorState, 1f / 60f, BattleInputState(), BattleInputState(blockHeld = true))
        }
        assertEquals(4, ultraTank.p2.hp - floorState.p2.hp)

        // Dodge grants invulnSec = 0.25f and dodgeCooldownSec = 1.6f and avoids damage
        var dodgeState = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState(dodgePressed = true))
        assertEquals(FighterActionState.DODGE, dodgeState.p2.action)
        assertTrue(dodgeState.p2.invulnSec > 0.22f)
        assertTrue(dodgeState.p2.dodgeCooldownSec > 1.55f)
        repeat(10) {
            dodgeState = engine.step(dodgeState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(state.p2.hp, dodgeState.p2.hp)
    }

    @Test
    fun `hitbox reach height windows and action cooldowns match engine invariants`() {
        val engine = BattleEngine()
        var state = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.TIGER)

        // Out-of-reach punch (dx = 150 > 106) whiffs completely
        state = state.copy(p1 = state.p1.copy(x = 400f), p2 = state.p2.copy(x = 550f))
        val p2Hp = state.p2.hp
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertTrue(state.p1.normalCooldownSec > 0f)
        repeat(16) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(p2Hp, state.p2.hp)
        assertEquals(FighterActionState.IDLE, state.p1.action)

        // Lion Skill1 cooldown stops immediate repeat after skill finishes
        var cdState = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.TIGER)
        cdState = engine.step(cdState, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_1, cdState.p1.action)
        assertTrue(cdState.p1.skill1CooldownSec > 1.7f)
        repeat(30) { // ~0.50s > 0.46s duration, well before 1.8s cooldown expires
            cdState = engine.step(cdState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(FighterActionState.IDLE, cdState.p1.action)
        assertFalse(cdState.p1.canSkill1)
        cdState = engine.step(cdState, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.IDLE, cdState.p1.action)
    }

    @Test
    fun `super regen, 50 percent activation cost, rejection notice, and all 10 animal supers work identically`() {
        val engine = BattleEngine()
        var regenState = fightingState(mode = GameMode.TRAINING)
        repeat(400) {
            regenState = engine.step(regenState, 0.05f, BattleInputState(), BattleInputState())
        }
        assertEquals(25, regenState.p1.superMeter)
        assertEquals(25, regenState.p2.superMeter)
        repeat(1600) {
            regenState = engine.step(regenState, 0.05f, BattleInputState(), BattleInputState())
        }
        assertEquals(100, regenState.p1.superMeter)

        // Rejection below 50%
        var lowSuper = fightingState().let { it.copy(p1 = it.p1.copy(superMeter = 49)) }
        lowSuper = engine.step(lowSuper, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
        assertNotEquals(FighterActionState.SPECIAL_ATTACK, lowSuper.p1.action)
        assertEquals("NEED 50% SUPER", lowSuper.superNoticeText)

        // All 10 animal Super Attacks activate at >= 50%, consume 50%, and deal damage
        for (animal in AnimalId.entries) {
            var s = fightingState(p1Animal = animal, p2Animal = AnimalId.HIPPOPOTAMUS)
            s = s.copy(
                p1 = s.p1.copy(x = 420f, superMeter = 50),
                p2 = s.p2.copy(x = 560f)
            )
            val preX = s.p1.x
            val startHp = s.p2.hp
            s = engine.step(s, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
            assertEquals(FighterActionState.SPECIAL_ATTACK, s.p1.action)
            assertEquals(0, s.p1.superMeter)
            if (animal == AnimalId.BLACK_PANTHER) {
                // Blink (+110f) plus frame-1 dash minus symmetric pushbox clamping against p2 at 560f
                assertTrue("Black Panther super should blink forward", s.p1.x > preX + 90f)
                val openBlink = engine.step(
                    fightingState(p1Animal = AnimalId.BLACK_PANTHER, p2Animal = AnimalId.HIPPOPOTAMUS).let {
                        it.copy(p1 = it.p1.copy(x = 300f, superMeter = 50), p2 = it.p2.copy(x = 750f))
                    },
                    1f / 60f,
                    BattleInputState(specialPressed = true),
                    BattleInputState()
                )
                assertTrue("Unobstructed Black Panther super should blink >= 110f", openBlink.p1.x >= 410f)
            }
            repeat(55) {
                s = engine.step(s, 1f / 60f, BattleInputState(), BattleInputState())
            }
            assertTrue("Super for ${animal.displayName} should damage target", s.p2.hp < startHp)
        }
    }

    @Test
    fun `ko, double ko, time over, best of 3 round transitions, countdown sync, and outcome rewards are preserved`() {
        val engine = BattleEngine()

        // Double KO grants both players a round win
        var doubleKo = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.TIGER)
        doubleKo = doubleKo.copy(
            p1 = doubleKo.p1.copy(hp = 0),
            p2 = doubleKo.p2.copy(hp = 0)
        )
        doubleKo = engine.step(doubleKo, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals(BattlePhase.ROUND_KO, doubleKo.phase)
        assertEquals("DOUBLE K.O.!", doubleKo.phaseBannerText)
        assertEquals(1, doubleKo.p1RoundWins)
        assertEquals(1, doubleKo.p2RoundWins)

        // Round 1 KO transitions cleanly to Round 2 with reset HP/positions and preserved round wins
        var bo3 = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.TIGER).let {
            it.copy(p1 = it.p1.copy(x = 460f, superMeter = 80), p2 = it.p2.copy(x = 530f, hp = 1))
        }
        bo3 = engine.step(bo3, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(150) {
            bo3 = engine.step(bo3, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(2, bo3.roundNumber)
        assertEquals(1, bo3.p1RoundWins)
        assertEquals(0, bo3.p2RoundWins)
        assertEquals(BattleEngine.P1_START_X, bo3.p1.x, 0.01f)
        assertEquals(BattleEngine.P2_START_X, bo3.p2.x, 0.01f)
        assertEquals(bo3.p1.maxHp, bo3.p1.hp)
        assertEquals(bo3.p2.maxHp, bo3.p2.hp)
        assertTrue(bo3.p1.superMeter >= 80)

        // Outcome summary reward invariants
        val rankedWin = bo3.copy(phase = BattlePhase.MATCH_OVER, winnerSlot = 1, p1RoundWins = 2, p2RoundWins = 0)
        val summary = engine.buildOutcomeSummary(rankedWin, GameMode.ONLINE_RANKED)
        assertEquals(28, summary.rankDelta)
        assertTrue(summary.coinsEarned >= 190)
        assertEquals(0, engine.buildOutcomeSummary(rankedWin, GameMode.TRAINING).coinsEarned)

        // Synchronized online countdown blocks early combat until elapsed >= 5000ms
        var sync = engine.createInitialBattle(
            mode = GameMode.ONLINE_RANKED,
            stage = ArenaStage.SAVANNA,
            p1Name = "A",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "B",
            p2Stats = statsFor(AnimalId.TIGER),
            requireOnlineSync = true
        )
        assertEquals(BattlePhase.WAITING_FOR_PLAYERS, sync.phase)
        sync = engine.applySynchronizedCountdown(sync, bothConnectedAndReady = true, elapsedSinceStartMs = 2400L)
        assertEquals(BattlePhase.COUNTDOWN, sync.phase)
        assertEquals(3, sync.countdownStep)
        sync = engine.step(sync, 0.1f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.IDLE, sync.p1.action)
        sync = engine.applySynchronizedCountdown(sync, bothConnectedAndReady = true, elapsedSinceStartMs = 5000L)
        assertEquals(BattlePhase.FIGHTING, sync.phase)
        assertTrue(sync.combatUnlocked)
    }

    @Test
    fun `lion and elephant prototype specials, armor, combo cancels, and seeded AI determinism match`() {
        val engine = BattleEngine()

        // Lion: Solar Fist -> Solar Fist -> Rising Kick -> Lion Pounce
        var lion = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.ELEPHANT).let {
            it.copy(p1 = it.p1.copy(x = 460f), p2 = it.p2.copy(x = 535f, hp = 2000))
        }
        lion = engine.step(lion, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(7) { lion = engine.step(lion, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertTrue(lion.p1.canCancelCombo)
        lion = engine.step(lion, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(2, lion.p1.normalChainCount)
        repeat(7) { lion = engine.step(lion, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertTrue(lion.p1.canCancelCombo)
        lion = engine.step(lion, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
        assertEquals(FighterActionState.HEAVY_ATTACK, lion.p1.action)

        // Elephant: Titan Charge 1-hit armor [0.28..0.64) absorbs 1st hit at 0.55 chip and breaks on 2nd hit
        var ele = fightingState(p1Animal = AnimalId.ELEPHANT, p2Animal = AnimalId.LION).let {
            it.copy(p1 = it.p1.copy(x = 300f), p2 = it.p2.copy(x = 760f))
        }
        ele = engine.step(ele, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        repeat(12) { ele = engine.step(ele, 1f / 60f, BattleInputState(), BattleInputState()) }
        assertEquals(1, ele.p1.armorHitsRemaining)

        ele = ele.copy(
            p2 = ele.p2.copy(
                x = ele.p1.x - 85f,
                facingRight = true,
                action = FighterActionState.NORMAL_ATTACK,
                actionTimerSec = 0.08f,
                actionDurationSec = 0.25f,
                hitDeliveredInSwing = false
            )
        )
        ele = engine.step(ele, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, ele.p1.action)
        assertEquals(0, ele.p1.armorHitsRemaining)

        repeat(3) { ele = engine.step(ele, 1f / 60f, BattleInputState(), BattleInputState()) }
        ele = ele.copy(
            p2 = ele.p2.copy(
                x = ele.p1.x - 85f,
                facingRight = true,
                action = FighterActionState.NORMAL_ATTACK,
                actionTimerSec = 0.08f,
                actionDurationSec = 0.25f,
                hitDeliveredInSwing = false
            )
        )
        ele = engine.step(ele, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals(FighterActionState.HIT_STUN, ele.p1.action)

        // Seeded AiFighterController produces bit-identical input traces
        val ai1 = AiFighterController(AiDifficulty.HARD, Random(42))
        val ai2 = AiFighterController(AiDifficulty.HARD, Random(42))
        val probe = fightingState(p1Animal = AnimalId.LION, p2Animal = AnimalId.ELEPHANT).let {
            it.copy(p1 = it.p1.copy(x = 320f), p2 = it.p2.copy(x = 510f))
        }
        val trace1 = List(30) { ai1.decideInput(probe) }
        val trace2 = List(30) { ai2.decideInput(probe) }
        assertEquals(trace1, trace2)
    }
}
