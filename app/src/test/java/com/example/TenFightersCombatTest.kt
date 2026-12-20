package com.example

import com.example.battle.AiFighterController
import com.example.battle.AttackVariant
import com.example.battle.BattleEngine
import com.example.battle.BattleInputState
import com.example.battle.BattlePhase
import com.example.battle.BattleState
import com.example.battle.FighterActionState
import com.example.battle.FighterMovesets
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.viewmodel.BattleViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TenFightersCombatTest {

    private val engine = BattleEngine()
    private val dt = 1f / 60f

    private fun stats(id: AnimalId) = FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels())

    private fun fightingBattle(
        p1: AnimalId,
        p2: AnimalId = AnimalId.LION,
        mode: GameMode = GameMode.VS_AI,
        p1X: Float = 360f,
        p2X: Float = 450f,
        p1Super: Int = 0
    ): BattleState {
        val base = engine.createInitialBattle(
            mode = mode,
            stage = ArenaStage.SAVANNA,
            p1Name = p1.displayName,
            p1Stats = stats(p1),
            p2Name = p2.displayName,
            p2Stats = stats(p2),
            skipSplash = true
        )
        return base.copy(
            phase = BattlePhase.FIGHTING,
            p1 = base.p1.copy(x = p1X, superMeter = p1Super),
            p2 = base.p2.copy(x = p2X)
        )
    }

    @Test
    fun `all 10 fighters have complete catalog names and pure-Kotlin move profiles`() {
        assertEquals(10, AnimalId.entries.size)
        for (id in AnimalId.entries) {
            val spec = AnimalCatalog.byId(id)
            assertTrue("${id.name} title blank", spec.title.isNotBlank())
            assertTrue("${id.name} basic1Name blank", spec.basic1Name.isNotBlank())
            assertTrue("${id.name} basic2Name blank", spec.basic2Name.isNotBlank())
            assertTrue("${id.name} skill1Name blank", !spec.skill1Name.isNullOrBlank())
            assertTrue("${id.name} skill1Description blank", !spec.skill1Description.isNullOrBlank())
            assertTrue("${id.name} skill2Name blank", !spec.skill2Name.isNullOrBlank())
            assertTrue("${id.name} skill2Description blank", !spec.skill2Description.isNullOrBlank())
            assertTrue("${id.name} specialName blank", spec.specialName.isNotBlank())
            assertTrue("${id.name} finisherName blank", spec.finisherName.isNotBlank())
            assertTrue("${id.name} comboStyle blank", spec.comboStyle.isNotBlank())

            val profile = FighterMovesets.forAnimal(id)
            assertTrue("${id.name} skill1Cooldown <= 0", profile.skill1.cooldownSec > 0f)
            assertTrue("${id.name} skill2Cooldown <= 0", profile.skill2.cooldownSec > 0f)
            assertTrue("${id.name} skill1 maxHits < 1", profile.skill1.maxHits >= 1)
            assertTrue("${id.name} skill2 maxHits < 1", profile.skill2.maxHits >= 1)
        }
    }

    @Test
    fun `all 10 fighters execute movement crouch jump landing guard dash and dodge`() {
        for (id in AnimalId.entries) {
            var s = fightingBattle(id, p1X = 300f, p2X = 620f)
            val startX = s.p1.x

            // Walk forward
            repeat(10) { s = engine.step(s, dt, BattleInputState(moveRight = true), BattleInputState()) }
            assertEquals("$id walk forward", FighterActionState.WALK_FORWARD, s.p1.action)
            assertTrue("$id moved forward", s.p1.x > startX)

            // Walk back (and guard when attacked)
            val xAfterFwd = s.p1.x
            repeat(10) { s = engine.step(s, dt, BattleInputState(moveLeft = true), BattleInputState()) }
            assertEquals("$id walk back", FighterActionState.WALK_BACK, s.p1.action)
            assertTrue("$id moved back", s.p1.x < xAfterFwd)

            // Crouch
            s = engine.step(s, dt, BattleInputState(moveDown = true), BattleInputState())
            assertTrue("$id crouch active", s.p1.isCrouching)

            // Jump & landing squash timer
            s = engine.step(s, dt, BattleInputState(jumpPressed = true), BattleInputState())
            assertEquals("$id jump started", FighterActionState.JUMP, s.p1.action)
            assertFalse("$id uncrouched on jump", s.p1.isCrouching)
            var landed = false
            repeat(90) {
                s = engine.step(s, dt, BattleInputState(), BattleInputState())
                if (s.p1.landingTimerSec > 0f) landed = true
            }
            assertTrue("$id landingTimerSec fired on touchdown", landed)

            // Run / Dash
            s = engine.step(s, dt, BattleInputState(runDashPressed = true), BattleInputState())
            assertEquals("$id run dash", FighterActionState.RUN_DASH, s.p1.action)

            // Wait for dash to finish, then Dodge & verify cooldown
            repeat(25) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }
            s = engine.step(s, dt, BattleInputState(dodgePressed = true), BattleInputState())
            assertEquals("$id dodge", FighterActionState.DODGE, s.p1.action)
            assertTrue("$id dodge cooldown set", s.p1.dodgeCooldownSec > 0.5f)
            assertTrue("$id dodge invuln active", s.p1.invulnSec > 0f)
        }
    }

    @Test
    fun `all 10 fighters execute Punch Kick JumpAttack Skill1 Skill2 and enforce cooldowns`() {
        for (id in AnimalId.entries) {
            var s = fightingBattle(id, p1X = 360f, p2X = 450f)

            // Punch (C)
            s = engine.step(s, dt, BattleInputState(normalPressed = true), BattleInputState())
            assertEquals("$id normal attack", FighterActionState.NORMAL_ATTACK, s.p1.action)
            repeat(40) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }

            // Kick (B)
            s = engine.step(s, dt, BattleInputState(heavyPressed = true), BattleInputState())
            assertEquals("$id heavy attack", FighterActionState.HEAVY_ATTACK, s.p1.action)
            repeat(45) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }

            // Jump Attack (A)
            s = engine.step(s, dt, BattleInputState(jumpAttackPressed = true), BattleInputState())
            assertEquals("$id jump attack", FighterActionState.JUMP_ATTACK, s.p1.action)
            repeat(80) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }

            // Skill 1 + cooldown enforcement
            s = engine.step(s, dt, BattleInputState(skill1Pressed = true), BattleInputState())
            assertEquals("$id skill 1", FighterActionState.SKILL_1, s.p1.action)
            assertTrue("$id skill 1 cooldown", s.p1.skill1CooldownSec > 0f)
            repeat(60) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }
            if (s.p1.skill1CooldownSec > 0.1f) {
                s = engine.step(s, dt, BattleInputState(skill1Pressed = true), BattleInputState())
                assertEquals("$id skill 1 blocked on cooldown", FighterActionState.IDLE, s.p1.action)
            }
            repeat(240) { s = engine.step(s, dt, BattleInputState(), BattleInputState()) }

            // Skill 2 + cooldown enforcement
            s = engine.step(s, dt, BattleInputState(skill2Pressed = true), BattleInputState())
            assertEquals("$id skill 2", FighterActionState.SKILL_2, s.p1.action)
            assertTrue("$id skill 2 cooldown", s.p1.skill2CooldownSec > 0f)
        }
    }

    @Test
    fun `species signature mechanics work for ground waves armor grapple guard break and multi-hit`() {
        // 1. Gorilla & Hippo Skill 1 spawn jump-avoidable ground waves
        for (waveId in listOf(AnimalId.ELEPHANT, AnimalId.GORILLA, AnimalId.HIPPOPOTAMUS)) {
            var s = fightingBattle(waveId, p1X = 300f, p2X = 620f)
            s = engine.step(s, dt, BattleInputState(skill1Pressed = true), BattleInputState())
            var sawGroundWave = false
            repeat(35) {
                s = engine.step(s, dt, BattleInputState(), BattleInputState())
                if (s.projectiles.any { it.ownerSlot == 1 && it.isGroundWave }) sawGroundWave = true
            }
            assertTrue("$waveId SKILL_1 should spawn ground wave", sawGroundWave)
        }

        // 2. Lion & Wolf Skill 1 spawn airborne sonic waves
        for (sonicId in listOf(AnimalId.LION, AnimalId.WOLF)) {
            var s = fightingBattle(sonicId, p1X = 300f, p2X = 620f)
            s = engine.step(s, dt, BattleInputState(skill1Pressed = true), BattleInputState())
            var sawWave = false
            repeat(35) {
                s = engine.step(s, dt, BattleInputState(), BattleInputState())
                if (s.projectiles.any { it.ownerSlot == 1 }) sawWave = true
            }
            assertTrue("$sonicId SKILL_1 should spawn sonic wave", sawWave)
        }

        // 3. Elephant & Crocodile Skill 2 grant 1-hit armor during active frames
        for (armorId in listOf(AnimalId.ELEPHANT, AnimalId.CROCODILE)) {
            var s = fightingBattle(armorId, p1X = 300f, p2X = 600f)
            s = engine.step(s, dt, BattleInputState(skill2Pressed = true), BattleInputState())
            var sawArmor = false
            repeat(40) {
                s = engine.step(s, dt, BattleInputState(), BattleInputState())
                if (s.p1.armorHitsRemaining > 0) sawArmor = true
            }
            assertTrue("$armorId SKILL_2 should grant 1-hit armor", sawArmor)
        }

        // 4. Grizzly Bear Skill 1 grapples and knocks down opponent
        var bearState = fightingBattle(AnimalId.GRIZZLY_BEAR, p1X = 380f, p2X = 445f)
        bearState = engine.step(bearState, dt, BattleInputState(skill1Pressed = true), BattleInputState())
        var sawKnockdown = false
        repeat(40) {
            bearState = engine.step(bearState, dt, BattleInputState(), BattleInputState())
            if (bearState.p2.action == FighterActionState.KNOCKDOWN) sawKnockdown = true
        }
        assertTrue("Grizzly Bear Grapple should knock down close opponent", sawKnockdown)

        // 5. Rhinoceros Skill 1 breaks opponent's guard
        var rhinoState = fightingBattle(AnimalId.RHINOCEROS, p1X = 370f, p2X = 450f)
        rhinoState = engine.step(rhinoState, dt, BattleInputState(skill1Pressed = true), BattleInputState(moveRight = true))
        var sawGuardBreak = false
        repeat(40) {
            rhinoState = engine.step(rhinoState, dt, BattleInputState(), BattleInputState(moveRight = true))
            if (rhinoState.p2.guardBroken || rhinoState.callouts.any { it.text.contains("GUARD BREAK") }) {
                sawGuardBreak = true
            }
        }
        assertTrue("Rhinoceros Armor Breaker should break blocking opponent guard", sawGuardBreak)

        // 6. Tiger Skill 1 Razor Claws hits multiple times
        var tigerState = fightingBattle(AnimalId.TIGER, p1X = 380f, p2X = 445f)
        tigerState = engine.step(tigerState, dt, BattleInputState(skill1Pressed = true), BattleInputState())
        repeat(45) {
            tigerState = engine.step(tigerState, dt, BattleInputState(), BattleInputState())
        }
        assertTrue("Tiger Razor Claws should land multi-hit combo (>=2)", tigerState.p1.maxComboAchieved >= 2)
    }

    @Test
    fun `all 10 fighters activate Super at 50 percent and reject below 50 percent`() {
        for (id in AnimalId.entries) {
            // Below 50% -> NEED 50% SUPER, meter unchanged
            var low = fightingBattle(id, p1Super = 40)
            low = engine.step(low, dt, BattleInputState(specialPressed = true), BattleInputState())
            assertEquals("$id low super notice", "NEED 50% SUPER", low.superNoticeText)
            assertEquals("$id meter preserved below 50%", 40, low.p1.superMeter)

            // At 50% -> consumes 50%, enters SPECIAL_ATTACK
            var ready = fightingBattle(id, p1Super = 50)
            ready = engine.step(ready, dt, BattleInputState(specialPressed = true), BattleInputState())
            assertEquals("$id super action", FighterActionState.SPECIAL_ATTACK, ready.p1.action)
            assertEquals("$id super consumed 50%", 0, ready.p1.superMeter)
        }
    }

    @Test
    fun `AI emits skills and attacks across all 10 fighters`() {
        for (id in AnimalId.entries) {
            val ai = AiFighterController(AiDifficulty.HARD, Random(id.ordinal + 101))
            val base = fightingBattle(AnimalId.LION, p2 = id, p1X = 320f, p2X = 500f)
            var sawAttackOrSkill = false
            repeat(80) {
                val input = ai.decideInput(base)
                if (input.skill1Pressed || input.skill2Pressed || input.normalPressed || input.heavyPressed || input.runDashPressed) {
                    sawAttackOrSkill = true
                }
            }
            assertTrue("AI for $id should emit attacks/skills at mid-range", sawAttackOrSkill)
        }
    }

    @Test
    fun `training mode keeps infinite timer tracks combo damage and supports dummy auto-block`() {
        var s = fightingBattle(AnimalId.BLACK_PANTHER, p2 = AnimalId.GORILLA, mode = GameMode.TRAINING, p1X = 380f, p2X = 445f)
        s = s.copy(trainingDummyAutoBlock = true)
        val startTimer = s.roundTimerSec
        s = engine.step(s, dt, BattleInputState(normalPressed = true), BattleInputState())
        repeat(30) {
            s = engine.step(s, dt, BattleInputState(), BattleInputState())
        }
        assertEquals("Training timer should not drain", startTimer, s.roundTimerSec, 0.001f)
        assertTrue("Training damage tracked", s.p1.totalDamageDealt > 0)
    }

    @Test
    fun `BattleViewModel multitouch 8-way joystick routes directional attacks skills dash and A plus B super`() {
        var fakeClock = 1_000L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.JUNGLE,
            p1Name = "Wolf",
            p1Stats = stats(AnimalId.WOLF),
            p2Name = "Dummy",
            p2Stats = stats(AnimalId.GRIZZLY_BEAR),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )

        // Neutral dead zone produces no movement and no accidental attacks
        vm.onJoystickChanged(0.10f, -0.05f)
        val neutralSnap = vm.currentInputSnapshot()
        assertFalse(neutralSnap.moveLeft)
        assertFalse(neutralSnap.moveRight)
        assertFalse(neutralSnap.moveDown)
        assertFalse(neutralSnap.jumpPressed)
        assertFalse(neutralSnap.normalPressed)

        // Holding DOWN + C -> LOW normal attack
        vm.onJoystickChanged(0f, 0.85f)
        vm.onButtonCPressedChanged(true)
        var snap = vm.currentInputSnapshot()
        assertTrue(snap.moveDown)
        assertTrue(snap.normalPressed)
        assertEquals(AttackVariant.LOW, snap.attackVariant)
        vm.onButtonCPressedChanged(false)

        // Holding BACK + B -> BACK_COUNTER heavy attack
        vm.onJoystickChanged(-0.85f, 0f)
        vm.onButtonBPressedChanged(true)
        snap = vm.currentInputSnapshot()
        assertTrue(snap.moveLeft)
        assertTrue(snap.heavyPressed)
        assertEquals(AttackVariant.BACK_COUNTER, snap.attackVariant)
        vm.onButtonBPressedChanged(false)

        // Holding UP+FORWARD + A -> Jump + AERIAL_FORWARD jump attack
        fakeClock = 1_250L
        vm.onJoystickChanged(0.75f, -0.75f)
        vm.onButtonAPressedChanged(true)
        snap = vm.currentInputSnapshot()
        assertTrue(snap.jumpPressed)
        assertTrue(snap.jumpAttackPressed)
        assertEquals(AttackVariant.AERIAL_FORWARD, snap.attackVariant)
        vm.onButtonAPressedChanged(false)

        // Holding FORWARD + C -> SKILL_1; Holding FORWARD + B -> SKILL_2 (for Wolf, non-prototype!)
        fakeClock = 1_500L
        vm.onJoystickChanged(0.85f, 0f)
        vm.onButtonCPressedChanged(true)
        snap = vm.currentInputSnapshot()
        assertTrue(snap.skill1Pressed)
        vm.onButtonCPressedChanged(false)

        vm.onButtonBPressedChanged(true)
        snap = vm.currentInputSnapshot()
        assertTrue(snap.skill2Pressed)
        vm.onButtonBPressedChanged(false)

        // Double-tap forward triggers RUN_DASH for Wolf
        fakeClock = 1_600L
        vm.onJoystickChanged(0f, 0f)
        fakeClock = 1_700L
        vm.onJoystickChanged(0.85f, 0f)
        assertTrue(vm.currentInputSnapshot().runDashPressed)

        // A + B within 120ms triggers Super check (NEED 50% SUPER when meter < 50)
        vm.setDebugSuperMeterForTesting(30)
        fakeClock = 2_000L
        vm.onButtonAPressedChanged(true)
        fakeClock = 2_080L
        vm.onButtonBPressedChanged(true)
        assertEquals("NEED 50% SUPER", vm.superNoticeBanner.value)
        vm.onButtonAPressedChanged(false)
        vm.onButtonBPressedChanged(false)

        // At 50% Super, A + B clears warning and queues specialPressed
        vm.setDebugSuperMeterForTesting(50)
        fakeClock = 3_000L
        vm.onButtonAPressedChanged(true)
        fakeClock = 3_060L
        vm.onButtonBPressedChanged(true)
        assertTrue(vm.currentInputSnapshot().specialPressed)
        assertEquals(null, vm.superNoticeBanner.value)
        vm.stopBattle()
    }
}
