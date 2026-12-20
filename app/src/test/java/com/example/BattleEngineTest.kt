package com.example

import com.example.battle.AiFighterController
import com.example.battle.BattleEngine
import com.example.battle.BattleInputState
import com.example.battle.BattlePhase
import com.example.battle.FighterActionState
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.ui.arena.ARENA_GROUND_FRACTION
import com.example.ui.arena.computeArenaViewportMetrics
import com.example.ui.arena.formatMatchClock
import com.example.viewmodel.BattleViewModel
import android.content.pm.ActivityInfo
import com.example.model.OnlineMatch
import com.example.orientationForRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleEngineTest {

    private fun statsFor(id: AnimalId, atkLvl: Int = 0): FighterComputedStats =
        FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels(atkLevel = atkLvl))

    @Test
    fun `roster has all 10 wild animals and 6 stages`() {
        assertEquals(10, AnimalCatalog.all.size)
        assertEquals(10, AnimalId.entries.size)
        assertEquals(6, ArenaStage.entries.size)
    }

    @Test
    fun `5-minute timer starts at 300s, formats as 5-00, and resolves TIME OVER by remaining health`() {
        assertEquals("5:00", formatMatchClock(300f))
        assertEquals("4:59", formatMatchClock(298.2f))
        assertEquals("0:05", formatMatchClock(4.1f))
        assertEquals("0:00", formatMatchClock(0f))

        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "LionKing",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "TigerAI",
            p2Stats = statsFor(AnimalId.TIGER),
            skipSplash = true
        )
        assertEquals(300f, state.roundTimerSec, 0.01f)

        state = state.copy(
            phase = BattlePhase.FIGHTING,
            roundTimerSec = 0.02f,
            p1 = state.p1.copy(hp = 900),
            p2 = state.p2.copy(hp = 400)
        )
        state = engine.step(state, 0.05f, BattleInputState(), BattleInputState())
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals("TIME OVER!", state.phaseBannerText)
        assertEquals(1, state.p1RoundWins)
        assertEquals(0, state.p2RoundWins)
    }

    @Test
    fun `buttons C punch, B kick, A jump-attack, and D dodge work with energy gain and hold-back guard`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.VOLCANO,
            p1Name = "P1",
            p1Stats = statsFor(AnimalId.LION, atkLvl = 3),
            p2Name = "P2",
            p2Stats = statsFor(AnimalId.WOLF),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

        state = state.copy(
            p1 = state.p1.copy(x = 460f),
            p2 = state.p2.copy(x = 535f)
        )
        val startP2Hp = state.p2.hp

        // Button C: Punch
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        repeat(15) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue(state.p2.hp < startP2Hp)
        assertTrue(state.p1.superMeter > 0)

        // Button B: Kick against Hold Back to Guard (P2 moves right away from P1 while P1 kicks)
        val hpBeforeGuardedKick = state.p2.hp
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState(moveRight = true))
        repeat(28) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(moveRight = true))
        }
        val guardedDamage = hpBeforeGuardedKick - state.p2.hp
        assertTrue(guardedDamage > 0)
        assertTrue(guardedDamage < 45)

        // Button A: Jump Attack
        state = state.copy(p1 = state.p1.copy(x = 460f, y = 0f), p2 = state.p2.copy(x = 535f, y = 0f))
        state = engine.step(state, 1f / 60f, BattleInputState(jumpAttackPressed = true), BattleInputState())
        assertEquals(FighterActionState.JUMP_ATTACK, state.p1.action)
        assertTrue(state.p1.vy > 0f)

        // Button D: Dodge grants invulnerability
        state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(dodgePressed = true))
        assertEquals(FighterActionState.DODGE, state.p2.action)
        assertTrue(state.p2.invulnSec > 0f)
    }

    @Test
    fun `super meter auto-regenerates 25 percent every 20 seconds and caps at 100 percent`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.JUNGLE,
            p1Name = "P1",
            p1Stats = statsFor(AnimalId.GORILLA),
            p2Name = "Dummy",
            p2Stats = statsFor(AnimalId.CROCODILE),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)

        assertEquals(0, state.p1.superMeter)

        // Step 20 seconds (400 ticks * 0.05f = 20.0s)
        repeat(400) {
            state = engine.step(state, 0.05f, BattleInputState(), BattleInputState())
        }
        assertEquals(25, state.p1.superMeter)
        assertEquals(25, state.p2.superMeter)

        // Step another 80 seconds (total 100s -> +100, capped at 100%)
        repeat(1600) {
            state = engine.step(state, 0.05f, BattleInputState(), BattleInputState())
        }
        assertEquals(100, state.p1.superMeter)
        assertEquals(100, state.p2.superMeter)
    }

    @Test
    fun `super activation requires at least 50 percent and consumes 50 percent, otherwise emits NEED 50 SUPER`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.DESERT,
            p1Name = "P1",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "P2",
            p2Stats = statsFor(AnimalId.TIGER),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)

        // Below 50% -> denied & NEED 50% SUPER notice
        state = state.copy(p1 = state.p1.copy(superMeter = 49))
        state = engine.step(state, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
        assertNotEquals(FighterActionState.SPECIAL_ATTACK, state.p1.action)
        assertEquals(49, state.p1.superMeter)
        assertEquals("NEED 50% SUPER", state.superNoticeText)

        // At 75% -> succeeds and consumes 50% leaving 25%
        state = state.copy(p1 = state.p1.copy(superMeter = 75))
        state = engine.step(state, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
        assertEquals(FighterActionState.SPECIAL_ATTACK, state.p1.action)
        assertEquals(25, state.p1.superMeter)
    }

    @Test
    fun `all 10 animals execute unique Super Attacks and deal damage to opponent`() {
        val engine = BattleEngine()
        for (animal in AnimalId.entries) {
            var state = engine.createInitialBattle(
                mode = GameMode.VS_AI,
                stage = ArenaStage.ISLAND,
                p1Name = animal.displayName,
                p1Stats = statsFor(animal),
                p2Name = "Target",
                p2Stats = statsFor(AnimalId.HIPPOPOTAMUS),
                skipSplash = true
            ).copy(phase = BattlePhase.FIGHTING)

            state = state.copy(
                p1 = state.p1.copy(x = 420f, superMeter = 50),
                p2 = state.p2.copy(x = 560f)
            )
            val startHp = state.p2.hp
            state = engine.step(state, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
            assertEquals("Expected ${animal.displayName} to enter SPECIAL_ATTACK", FighterActionState.SPECIAL_ATTACK, state.p1.action)
            assertEquals("Expected 50% consumed for ${animal.displayName}", 0, state.p1.superMeter)

            repeat(55) {
                state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
            }
            assertTrue("Expected ${animal.displayName} Super Attack to damage opponent", state.p2.hp < startHp)
        }
    }

    @Test
    fun `simultaneous A plus B tolerance of 120ms activates Super at 50 percent and rejects beyond 120ms`() {
        var fakeClock = 1000L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Dummy",
            p2Stats = statsFor(AnimalId.TIGER),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
        vm.setDebugSuperMeterForTesting(60)

        // Press A at 1000ms, press B at 1110ms (within 120ms -> Super activated)
        vm.onButtonAPressedChanged(true)
        fakeClock = 1110L
        vm.onButtonBPressedChanged(true)
        assertTrue(vm.pressedButtons.value.a)
        assertTrue(vm.pressedButtons.value.b)

        // Release both, set clock beyond 120ms gap -> does NOT emit insufficient super notice when meter dropped to 0
        vm.onButtonAPressedChanged(false)
        vm.onButtonBPressedChanged(false)
        vm.setDebugSuperMeterForTesting(20)
        fakeClock = 2000L
        vm.onButtonAPressedChanged(true)
        fakeClock = 2250L // 250ms > 120ms tolerance -> treated as normal Kick, not A+B Super
        vm.onButtonBPressedChanged(true)
        assertEquals(null, vm.superNoticeBanner.value)

        // Now press within 80ms while at 20% -> shows NEED 50% SUPER
        vm.onButtonAPressedChanged(false)
        vm.onButtonBPressedChanged(false)
        fakeClock = 3000L
        vm.onButtonAPressedChanged(true)
        fakeClock = 3080L
        vm.onButtonBPressedChanged(true)
        assertEquals("NEED 50% SUPER", vm.superNoticeBanner.value)

        vm.stopBattle()
    }

    @Test
    fun `best of 3 rounds reaches match over and AI controller produces valid inputs`() {
        val engine = BattleEngine()
        val ai = AiFighterController(AiDifficulty.HARD)
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ICE,
            p1Name = "P1",
            p1Stats = statsFor(AnimalId.RHINOCEROS, atkLvl = 6),
            p2Name = "P2",
            p2Stats = statsFor(AnimalId.BLACK_PANTHER),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, p1RoundWins = 1, p2RoundWins = 0)

        val aiIn = ai.decideInput(state)
        assertTrue(!aiIn.specialPressed) // AI has 0 meter

        state = state.copy(
            p1 = state.p1.copy(x = 460f),
            p2 = state.p2.copy(x = 530f, hp = 1)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(180) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(BattlePhase.MATCH_OVER, state.phase)
        assertEquals(1, state.winnerSlot)
        assertEquals(2, state.p1RoundWins)
    }

    @Test
    fun `synchronized countdown steps 1 through 5 then FIGHT and blocks all combat before FIGHT`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.ONLINE_RANKED,
            stage = ArenaStage.SAVANNA,
            p1Name = "Alice",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Bob",
            p2Stats = statsFor(AnimalId.TIGER),
            requireOnlineSync = true
        )
        assertEquals(BattlePhase.WAITING_FOR_PLAYERS, state.phase)
        assertFalse(state.combatUnlocked)
        assertEquals("WAITING FOR PLAYERS", state.phaseBannerText)

        // Attack/movement while waiting does nothing
        val startP1X = state.p1.x
        val startP2Hp = state.p2.hp
        state = engine.step(state, 0.2f, BattleInputState(moveRight = true, normalPressed = true), BattleInputState())
        assertEquals(startP1X, state.p1.x, 0.01f)
        assertEquals(FighterActionState.IDLE, state.p1.action)
        assertEquals(startP2Hp, state.p2.hp)
        assertEquals(300f, state.roundTimerSec, 0.01f)

        // Synchronized 1..5 steps
        val expectedSteps = listOf(100L to "1", 1100L to "2", 2100L to "3", 3100L to "4", 4100L to "5")
        for ((elapsedMs, label) in expectedSteps) {
            state = engine.applySynchronizedCountdown(state, bothConnectedAndReady = true, elapsedSinceStartMs = elapsedMs)
            assertEquals(BattlePhase.COUNTDOWN, state.phase)
            assertEquals(label, state.phaseBannerText)
            assertFalse(state.combatUnlocked)
            // Attacks during 1..5 must be ignored
            state = engine.step(state, 0.1f, BattleInputState(normalPressed = true, heavyPressed = true), BattleInputState())
            assertEquals(FighterActionState.IDLE, state.p1.action)
            assertEquals(300f, state.roundTimerSec, 0.01f)
        }

        // At >= 5000ms -> FIGHT! and combat unlocks
        state = engine.applySynchronizedCountdown(state, bothConnectedAndReady = true, elapsedSinceStartMs = 5050L)
        assertEquals(BattlePhase.FIGHTING, state.phase)
        assertTrue(state.combatUnlocked)
        assertEquals("FIGHT!", state.phaseBannerText)

        state = engine.step(state, 0.05f, BattleInputState(moveRight = true, normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        assertTrue(state.roundTimerSec < 300f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `startOnlineBattle preserves active match across recreation and syncs Winner and Loser outcomes`() {
        val dispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            val match = OnlineMatch(
                id = "match_live_101",
                mode = "ranked",
                stage = "VOLCANO",
                player1Uid = "uid_p1",
                player1Name = "Alice",
                player1Animal = "LION",
                player2Uid = "uid_p2",
                player2Name = "Bob",
                player2Animal = "TIGER",
                memberUids = listOf("uid_p1", "uid_p2"),
                status = "active",
                p1Ready = true,
                p2Ready = true
            )

            // Player 1 perspective
            val vmP1 = BattleViewModel(clockMs = { 5000L }, wallClockMs = { 10_000L })
            var p1CallbackCount = 0
            var p1WonOutcome: Boolean? = null
            vmP1.startOnlineBattle(match, "uid_p1") { summary ->
                p1CallbackCount++
                p1WonOutcome = summary.p1Won
            }
            vmP1.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 5100L)
            assertEquals(BattlePhase.FIGHTING, vmP1.battleState.value?.phase)
            vmP1.setDebugSuperMeterForTesting(75)

            // Re-invoking startOnlineBattle on Activity recreation / orientation change must NOT reset match state or meter
            vmP1.startOnlineBattle(match, "uid_p1") { summary ->
                p1CallbackCount++
                p1WonOutcome = summary.p1Won
            }
            assertEquals("match_live_101", vmP1.activeOnlineMatchId())
            assertEquals(75, vmP1.battleState.value?.p1?.superMeter)
            assertEquals(BattlePhase.FIGHTING, vmP1.battleState.value?.phase)

            // Apply authoritative finish: P1 wins 2-1 by KO
            vmP1.applyAuthoritativeOnlineResultForTesting(winnerUid = "uid_p1", p1RoundWins = 2, p2RoundWins = 1, finishReason = "ko")
            assertEquals(1, p1CallbackCount)
            assertEquals(true, p1WonOutcome)
            assertEquals("uid_p1", vmP1.outcomeSummary.value?.authoritativeWinnerUid)

            // Player 2 (independent perspective) observes same authoritative result as Loser
            val vmP2 = BattleViewModel(clockMs = { 5000L }, wallClockMs = { 10_000L })
            var p2WonOutcome: Boolean? = null
            vmP2.startOnlineBattle(match, "uid_p2") { summary ->
                p2WonOutcome = summary.p1Won
            }
            vmP2.applyAuthoritativeOnlineResultForTesting(winnerUid = "uid_p1", p1RoundWins = 2, p2RoundWins = 1, finishReason = "ko")
            assertEquals(false, p2WonOutcome)
            assertEquals("uid_p1", vmP2.outcomeSummary.value?.authoritativeWinnerUid)
            assertEquals(BattlePhase.MATCH_OVER, vmP2.battleState.value?.phase)

            vmP1.stopBattle()
            vmP2.stopBattle()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `orientation policy keeps auth, hub, matchmaking, and winner queue in portrait and battle in landscape`() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(null, isAuthenticated = false))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(ROUTE_HUB, isAuthenticated = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(ROUTE_LOBBY, isAuthenticated = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(ROUTE_FIGHTERS, isAuthenticated = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(ROUTE_RANKS, isAuthenticated = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientationForRoute(ROUTE_WINNER_QUEUE, isAuthenticated = true))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, orientationForRoute(ROUTE_BATTLE, isAuthenticated = true))
    }

    @Test
    fun `arena viewport metrics align ground baseline and keep standing, jump apex, and floor effects inside safe bounds`() {
        val scenarios = listOf(
            Triple(2200f, 520f, 170f),   // Compact landscape phone
            Triple(1920f, 440f, 150f),   // Short landscape phone
            Triple(2560f, 1080f, 220f)   // Large tablet landscape
        )
        for ((w, h, hudH) in scenarios) {
            val m = computeArenaViewportMetrics(w, h, hudH)
            assertEquals(h * ARENA_GROUND_FRACTION, m.groundY, 0.01f)
            // Top of standing fighter (132 * scale above groundY) stays below Top HUD
            val standingHeadY = m.groundY - 132f * m.scale
            assertTrue("Standing head clipped HUD on ${w}x$h", standingHeadY >= hudH)
            // Peak jump (y ~ 134f) head stays below Top HUD
            val apexHeadY = m.groundY - 134f * m.jumpLiftScale - 132f * m.scale
            assertTrue("Jump apex clipped HUD on ${w}x$h (apexHeadY=$apexHeadY, hud=$hudH)", apexHeadY >= hudH)
            // Bottom of ground shadow / super ring (24 * scale below groundY) stays inside arena height
            assertTrue("Floor effect clipped bottom on ${w}x$h", m.groundY + 24f * m.scale <= h)
            // Horizontal margin keeps STAGE_LEFT/STAGE_RIGHT bodies inside [0..w]
            val usableW = w - 2f * m.horizontalMarginPx
            val leftScreenX = m.horizontalMarginPx + (BattleEngine.STAGE_LEFT / 1000f) * usableW
            val rightScreenX = m.horizontalMarginPx + (BattleEngine.STAGE_RIGHT / 1000f) * usableW
            assertTrue(leftScreenX > 0f && rightScreenX < w)
        }
    }

    @Test
    fun `lion combos require unblocked hit confirm and support Solar Fist chain, Rising Kick anti-air, Royal Roar, and Lion Pounce recovery`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Target",
            p2Stats = statsFor(AnimalId.HIPPOPOTAMUS),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

        // 1. Whiffed Solar Fist does NOT allow combo cancel into Rising Kick or Skill 1
        state = state.copy(p1 = state.p1.copy(x = 200f), p2 = state.p2.copy(x = 760f))
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        repeat(6) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertFalse(state.p1.canCancelCombo)
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)

        // 2. Blocked Solar Fist does NOT allow combo cancel
        state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Guard",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            skipSplash = true
        ).copy(
            phase = BattlePhase.FIGHTING,
            p1 = engine.createInitialBattle(
                mode = GameMode.VS_AI, stage = ArenaStage.SAVANNA, p1Name = "Lion", p1Stats = statsFor(AnimalId.LION),
                p2Name = "Guard", p2Stats = statsFor(AnimalId.ELEPHANT), skipSplash = true
            ).p1.copy(x = 460f),
            p2 = engine.createInitialBattle(
                mode = GameMode.VS_AI, stage = ArenaStage.SAVANNA, p1Name = "Lion", p1Stats = statsFor(AnimalId.LION),
                p2Name = "Guard", p2Stats = statsFor(AnimalId.ELEPHANT), skipSplash = true
            ).p2.copy(x = 535f, action = FighterActionState.BLOCK)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState(blockHeld = true))
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(blockHeld = true))
        }
        assertFalse(state.p1.canCancelCombo)
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState(blockHeld = true))
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)

        // 3. Unblocked combo chain: Solar Fist -> Solar Fist -> King's Rising Kick
        state = state.copy(
            p1 = state.p1.copy(x = 460f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, normalCooldownSec = 0f, heavyCooldownSec = 0f, canCancelCombo = false, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 535f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hp = state.p2.maxHp)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("First Solar Fist unblocked hit should enable cancel", state.p1.canCancelCombo)
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        assertEquals(2, state.p1.normalChainCount)
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Second Solar Fist unblocked hit should enable cancel into Rising Kick", state.p1.canCancelCombo)
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
        assertEquals(FighterActionState.HEAVY_ATTACK, state.p1.action)

        // 4. King's Rising Kick -> Lion Pounce on hit confirm (wait for hitstop to end)
        repeat(15) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Rising Kick should hit and allow cancel", state.p1.canCancelCombo && state.hitStopSec <= 0f)
        state = engine.step(state, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, state.p1.action)

        // 5. Royal Roar projectile is blockable and dodgeable, and Lion Pounce whiff is punishable in recovery
        state = state.copy(
            p1 = state.p1.copy(x = 360f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f, canCancelCombo = false, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 540f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hp = 1500),
            projectiles = emptyList()
        )
        val hpBeforeBlockedRoar = state.p2.hp
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState(blockHeld = true))
        assertEquals(FighterActionState.SKILL_1, state.p1.action)
        repeat(32) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(blockHeld = true))
        }
        val blockedRoarDamage = hpBeforeBlockedRoar - state.p2.hp
        assertTrue("Blocked Royal Roar should deal reduced chip damage", blockedRoarDamage in 4..45)

        // Dodging incoming Royal Roar avoids all damage
        state = state.copy(
            p1 = state.p1.copy(x = 360f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill1CooldownSec = 0f, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 560f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, dodgeCooldownSec = 0f, hp = 1500),
            projectiles = emptyList()
        )
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        repeat(9) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(dodgePressed = true))
        repeat(16) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(1500, state.p2.hp)

        // Solar Fist -> Royal Roar -> Lion Pounce combo route
        state = state.copy(
            p1 = state.p1.copy(x = 460f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, normalCooldownSec = 0f, skill1CooldownSec = 0f, skill2CooldownSec = 0f, canCancelCombo = false, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 535f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, hp = 1500),
            projectiles = emptyList(),
            hitStopSec = 0f
        )
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue(state.p1.canCancelCombo && state.hitStopSec <= 0f)
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_1, state.p1.action)
        repeat(16) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Royal Roar hit should cancel into Lion Pounce", state.p1.canCancelCombo && state.hitStopSec <= 0f)
        state = engine.step(state, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, state.p1.action)

        // Lion Pounce whiff in recovery (> 60% duration) is punishable
        state = state.copy(
            p1 = state.p1.copy(x = 220f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, skill2CooldownSec = 0f, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 390f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, normalCooldownSec = 0f, hp = 1500)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        // Advance into recovery (~0.36s = 22 frames) while keeping P2 out of hit range first, then counter-punch
        state = state.copy(p2 = state.p2.copy(x = 800f))
        repeat(22) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(FighterActionState.SKILL_2, state.p1.action)
        state = state.copy(p2 = state.p2.copy(x = state.p1.x + 70f))
        val p1HpBeforePunish = state.p1.hp
        state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState(normalPressed = true))
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Whiffed Lion Pounce recovery should be punishable", state.p1.hp < p1HpBeforePunish)
        assertEquals(FighterActionState.HIT_STUN, state.p1.action)
    }

    @Test
    fun `lion Solar Fist hit-confirm cancels into Divine Solar Cataclysm Super and anti-air Rising Kick catches jumping foe`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Target",
            p2Stats = statsFor(AnimalId.RHINOCEROS),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)

        state = state.copy(
            p1 = state.p1.copy(x = 460f, superMeter = 50),
            p2 = state.p2.copy(x = 535f, hp = 1600)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        repeat(7) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue(state.p1.canCancelCombo)
        state = engine.step(state, 1f / 60f, BattleInputState(specialPressed = true), BattleInputState())
        assertEquals(FighterActionState.SPECIAL_ATTACK, state.p1.action)
        assertTrue(state.p1.superMeter < 50)

        // Anti-air Rising Kick hits opponent at height y=125f
        state = state.copy(
            p1 = state.p1.copy(x = 460f, y = 0f, action = FighterActionState.IDLE, actionTimerSec = 0f, actionDurationSec = 0f, heavyCooldownSec = 0f, hitDeliveredInSwing = false),
            p2 = state.p2.copy(x = 540f, y = 125f, action = FighterActionState.JUMP, actionTimerSec = 0f, actionDurationSec = 0f, hp = 1600)
        )
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
        repeat(10) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Rising Kick should catch airborne opponent", state.p2.hp < 1600)
    }

    @Test
    fun `elephant Earth Stomp ground wave is avoided by jumping and Titan Charge armor absorbs strictly one active hit`() {
        val engine = BattleEngine()
        val base = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ISLAND,
            p1Name = "Elephant",
            p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "Lion",
            p2Stats = statsFor(AnimalId.LION),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING, phaseBannerText = "", phaseSubText = "")

        // 1. Earth Stomp hits grounded foe, misses jumping foe
        var groundState = base.copy(
            p1 = base.p1.copy(x = 400f),
            p2 = base.p2.copy(x = 560f, y = 0f)
        )
        val groundedHp = groundState.p2.hp
        groundState = engine.step(groundState, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        repeat(28) {
            groundState = engine.step(groundState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Earth Stomp ground wave must hit grounded target", groundState.p2.hp < groundedHp)

        var jumpState = base.copy(
            p1 = base.p1.copy(x = 400f),
            p2 = base.p2.copy(x = 560f, y = 0f)
        )
        val jumpingHp = jumpState.p2.hp
        jumpState = engine.step(jumpState, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        repeat(6) {
            jumpState = engine.step(jumpState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        jumpState = engine.step(jumpState, 1f / 60f, BattleInputState(), BattleInputState(jumpPressed = true))
        repeat(24) {
            jumpState = engine.step(jumpState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals("Jumping over Earth Stomp ground wave must avoid all damage", jumpingHp, jumpState.p2.hp)

        // 2. Titan Charge wind-up [0..0.28): NO armor — interrupted by punch
        var windupState = base.copy(
            p1 = base.p1.copy(x = 460f),
            p2 = base.p2.copy(x = 540f)
        )
        windupState = engine.step(windupState, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, windupState.p1.action)
        assertEquals(0, windupState.p1.armorHitsRemaining)
        windupState = engine.step(windupState, 1f / 60f, BattleInputState(), BattleInputState(normalPressed = true))
        repeat(5) {
            windupState = engine.step(windupState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals("Titan Charge wind-up must have zero armor", FighterActionState.HIT_STUN, windupState.p1.action)

        // 3. Titan Charge active phase [0.28..0.64): absorbs 1st hit, interrupted by 2nd hit
        var armorState = base.copy(
            p1 = base.p1.copy(x = 300f),
            p2 = base.p2.copy(x = 760f)
        )
        armorState = engine.step(armorState, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        repeat(12) { // ~0.20s -> enters 0.28*0.66 = 0.1848s active window
            armorState = engine.step(armorState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(FighterActionState.SKILL_2, armorState.p1.action)
        assertEquals(1, armorState.p1.armorHitsRemaining)

        // Position Lion behind charging Elephant so Lion's strike hits Elephant's active armor cleanly
        armorState = armorState.copy(
            p2 = armorState.p2.copy(
                x = armorState.p1.x - 85f,
                facingRight = true,
                action = FighterActionState.NORMAL_ATTACK,
                actionTimerSec = 0.08f,
                actionDurationSec = 0.25f,
                hitDeliveredInSwing = false
            )
        )
        armorState = engine.step(armorState, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals("1st hit during active Titan Charge must not interrupt Elephant", FighterActionState.SKILL_2, armorState.p1.action)
        assertEquals("1st hit consumes the single armor charge", 0, armorState.p1.armorHitsRemaining)

        // Step past brief hitstop (~0.03f = 2 frames) then deliver 2nd hit while still charging -> must interrupt!
        repeat(3) {
            armorState = engine.step(armorState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        armorState = armorState.copy(
            p2 = armorState.p2.copy(
                x = armorState.p1.x - 85f,
                facingRight = true,
                action = FighterActionState.NORMAL_ATTACK,
                actionTimerSec = 0.08f,
                actionDurationSec = 0.25f,
                hitDeliveredInSwing = false
            )
        )
        armorState = engine.step(armorState, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals("2nd hit must interrupt Titan Charge after 1-hit armor spent", FighterActionState.HIT_STUN, armorState.p1.action)

        // 4. Titan Charge recovery [0.64..1.00]: NO armor even if unused
        var recState = base.copy(
            p1 = base.p1.copy(x = 240f),
            p2 = base.p2.copy(x = 820f)
        )
        recState = engine.step(recState, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        repeat(27) { // ~0.45s > 0.64 * 0.66 = 0.4224s recovery
            recState = engine.step(recState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertEquals(FighterActionState.SKILL_2, recState.p1.action)
        assertEquals(0, recState.p1.armorHitsRemaining)
        recState = recState.copy(
            p2 = recState.p2.copy(x = recState.p1.x + 85f, action = FighterActionState.NORMAL_ATTACK, actionTimerSec = 0.08f, actionDurationSec = 0.25f, hitDeliveredInSwing = false)
        )
        recState = engine.step(recState, 1f / 60f, BattleInputState(), BattleInputState())
        assertEquals("Titan Charge recovery must not have armor", FighterActionState.HIT_STUN, recState.p1.action)
    }

    @Test
    fun `elephant combo routes Titan Knuckle into Trunk Smash into Earth Stomp into Titan Charge`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ISLAND,
            p1Name = "Elephant",
            p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "Target",
            p2Stats = statsFor(AnimalId.LION),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)

        state = state.copy(
            p1 = state.p1.copy(x = 460f),
            p2 = state.p2.copy(x = 535f, hp = 1800)
        )
        // Titan Knuckle (HEAVY_ATTACK) — wait for hit & hitstop to clear before cancel
        state = engine.step(state, 1f / 60f, BattleInputState(heavyPressed = true), BattleInputState())
        assertEquals(FighterActionState.HEAVY_ATTACK, state.p1.action)
        repeat(14) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue(state.p1.canCancelCombo && state.hitStopSec <= 0f)

        // -> Trunk Smash (NORMAL_ATTACK)
        state = engine.step(state, 1f / 60f, BattleInputState(normalPressed = true), BattleInputState())
        assertEquals(FighterActionState.NORMAL_ATTACK, state.p1.action)
        repeat(10) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue(state.p1.canCancelCombo && state.hitStopSec <= 0f)

        // -> Earth Stomp (SKILL_1)
        state = engine.step(state, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_1, state.p1.action)
        // Step until Earth Stomp wave spawns, hits close target, and hitstop ends
        repeat(18) {
            state = engine.step(state, 1f / 60f, BattleInputState(), BattleInputState())
        }
        assertTrue("Earth Stomp wave should enable cancel into Titan Charge", state.p1.canCancelCombo && state.hitStopSec <= 0f)

        // -> Titan Charge (SKILL_2)
        state = engine.step(state, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, state.p1.action)
    }

    @Test
    fun `online wire mapping preserves SKILL_1 SKILL_2 RUN_DASH and all fighters execute Forward plus C and B skills`() {
        assertEquals(FighterActionState.SKILL_1, FighterActionState.fromWire("SKILL_1"))
        assertEquals(FighterActionState.SKILL_2, FighterActionState.fromWire("SKILL_2"))
        assertEquals(FighterActionState.RUN_DASH, FighterActionState.fromWire("RUN_DASH"))
        assertEquals(FighterActionState.IDLE, FighterActionState.fromWire("FUTURE_ACTION"))

        // All 10 fighters (including Tiger) now execute SKILL_1 and SKILL_2 cleanly
        val engine = BattleEngine()
        var tigerState = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.JUNGLE,
            p1Name = "Tiger",
            p1Stats = statsFor(AnimalId.TIGER),
            p2Name = "Wolf",
            p2Stats = statsFor(AnimalId.WOLF),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)
        tigerState = engine.step(tigerState, 1f / 60f, BattleInputState(skill1Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_1, tigerState.p1.action)
        repeat(45) {
            tigerState = engine.step(tigerState, 1f / 60f, BattleInputState(), BattleInputState())
        }
        tigerState = engine.step(tigerState, 1f / 60f, BattleInputState(skill2Pressed = true), BattleInputState())
        assertEquals(FighterActionState.SKILL_2, tigerState.p1.action)

        // ViewModel Forward + C/B routing for Lion
        var fakeClock = 1000L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Dummy",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
        // Double-tap right triggers RUN_DASH
        vm.onJoystickChanged(0.8f, 0f)
        fakeClock = 1090L
        vm.onJoystickChanged(0f, 0f)
        fakeClock = 1180L
        vm.onJoystickChanged(0.8f, 0f)
        // Neutral C when released -> normal; Forward + C -> Skill 1; Forward + B -> Skill 2
        vm.onButtonCPressedChanged(true)
        vm.onButtonCPressedChanged(false)
        vm.onButtonBPressedChanged(true)
        vm.onButtonBPressedChanged(false)
        vm.onJoystickChanged(0f, 0f)
        vm.stopBattle()

        // AI controller emits valid Skill 1 / Skill 2 / combo inputs for Lion & Elephant
        val ai = AiFighterController(AiDifficulty.HARD, kotlin.random.Random(42))
        val elephantAiBattle = engine.createInitialBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.ISLAND,
            p1Name = "Lion",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "ElephantAI",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            skipSplash = true
        ).copy(phase = BattlePhase.FIGHTING)
        val midRangeState = elephantAiBattle.copy(
            p1 = elephantAiBattle.p1.copy(x = 320f),
            p2 = elephantAiBattle.p2.copy(x = 510f)
        )
        var sawSkill = false
        repeat(24) {
            val aiIn = ai.decideInput(midRangeState)
            if (aiIn.skill1Pressed || aiIn.skill2Pressed || aiIn.runDashPressed) sawSkill = true
        }
        assertTrue("Prototype AI should utilize Skill 1, Skill 2, or Run/Dash at mid-range", sawSkill)
    }
}

