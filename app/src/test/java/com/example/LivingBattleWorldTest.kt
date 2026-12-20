package com.example

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.example.battle.BattleEngine
import com.example.battle.BattlePhase
import com.example.battle.FighterActionState
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.OnlineMatch
import com.example.ui.arena.AnimalSpriteCache
import com.example.ui.arena.ArenaCanvasScratch
import com.example.ui.arena.ArenaEffectsQuality
import com.example.ui.arena.BattleScreen
import com.example.ui.arena.SpriteAnimKey
import com.example.ui.arena.StageBackdrop
import com.example.ui.arena.computeArenaViewportMetrics
import com.example.ui.arena.computeDampedCameraShakeOffset
import com.example.ui.arena.computePreFightEntranceFraction
import com.example.ui.arena.computePreFightEntranceOffsetPx
import com.example.ui.arena.drawArenaGroundReactions
import com.example.ui.arena.drawFighterInArena
import com.example.ui.arena.drawSuperBackdropVfx
import com.example.ui.arena.fighterIdleProfile
import com.example.ui.arena.isFighterBlinking
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.BattleViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LivingBattleWorldTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `all 10 fighters have unique idle profiles and aura styles`() {
        val profiles = AnimalId.entries.map { fighterIdleProfile(it) }
        assertEquals(10, profiles.size)
        assertEquals(10, profiles.map { it.auraStyle }.toSet().size)
        assertEquals(10, profiles.map { it.breathRate }.toSet().size)
        assertEquals(10, profiles.map { it.tailSwayRate }.toSet().size)
        assertEquals(10, profiles.map { it.clothWindAmp }.toSet().size)
        profiles.forEach { p ->
            assertTrue("breathRate positive for ${p.animalId}", p.breathRate > 0f)
            assertTrue("stanceShiftAmp positive for ${p.animalId}", p.stanceShiftAmp > 0f)
            assertTrue("blink window shorter than interval for ${p.animalId}", p.blinkDurationSec < p.blinkIntervalSec)
        }
    }

    @Test
    fun `pre-fight entrance slides fighters inward and returns exact zero during combat`() {
        val arenaWidth = 1000f
        val p1Waiting = computePreFightEntranceOffsetPx(BattlePhase.WAITING_FOR_PLAYERS, "WAITING", 0f, arenaWidth, true)
        val p2Waiting = computePreFightEntranceOffsetPx(BattlePhase.WAITING_FOR_PLAYERS, "WAITING", 0f, arenaWidth, false)
        assertTrue("P1 starts shifted left during waiting", p1Waiting < -100f)
        assertTrue("P2 starts shifted right during waiting", p2Waiting > 100f)

        val p1Count5 = abs(computePreFightEntranceOffsetPx(BattlePhase.COUNTDOWN, "5", 1.2f, arenaWidth, true))
        val p1Count3 = abs(computePreFightEntranceOffsetPx(BattlePhase.COUNTDOWN, "3", 1.8f, arenaWidth, true))
        val p1Count1 = computePreFightEntranceOffsetPx(BattlePhase.COUNTDOWN, "1", 2.5f, arenaWidth, true)
        assertTrue("Entrance offset eases inward as countdown progresses", p1Count5 > p1Count3 && p1Count3 > p1Count1)
        assertEquals(0f, p1Count1, 0.0001f)

        // Strict deterministic safety: zero visual offset during active combat and post-match states
        assertEquals(0f, computePreFightEntranceOffsetPx(BattlePhase.FIGHTING, "FIGHT!", 4f, arenaWidth, true), 0.0f)
        assertEquals(0f, computePreFightEntranceOffsetPx(BattlePhase.FIGHTING, "FIGHT!", 4f, arenaWidth, false), 0.0f)
        assertEquals(0f, computePreFightEntranceOffsetPx(BattlePhase.ROUND_KO, "K.O.!", 5f, arenaWidth, true), 0.0f)
        assertEquals(0f, computePreFightEntranceOffsetPx(BattlePhase.MATCH_OVER, "WIN", 6f, arenaWidth, false), 0.0f)
        assertTrue(computePreFightEntranceOffsetPx(BattlePhase.VS_SPLASH, "VS", 0f, arenaWidth, true) < -100f)
    }

    @Test
    fun `camera shake is damped and capped safely`() {
        assertEquals(0 to 0, computeDampedCameraShakeOffset(0.2f, 1.0f))
        val (sx, sy) = computeDampedCameraShakeOffset(50f, 0.42f)
        assertTrue("shake X capped <= 14", abs(sx) <= 14)
        assertTrue("shake Y capped <= 9", abs(sy) <= 9)
    }

    @Test
    fun `eye blink triggers only during blink window`() {
        val profile = fighterIdleProfile(AnimalId.LION)
        assertFalse(isFighterBlinking(profile, 0.2f))
        assertTrue(isFighterBlinking(profile, profile.blinkIntervalSec - 0.03f))
    }

    @Test
    fun `all 6 living arena stages render cleanly under STANDARD and LOW quality`() {
        assertEquals(6, ArenaStage.entries.size)
        composeTestRule.setContent {
            AnimalBattleTheme {
                ArenaStage.entries.forEach { stage ->
                    StageBackdrop(
                        stage = stage,
                        animTimeSec = 1.75f,
                        modifier = Modifier.size(width = 360.dp, height = 220.dp),
                        quality = ArenaEffectsQuality.STANDARD
                    )
                    StageBackdrop(
                        stage = stage,
                        animTimeSec = 2.5f,
                        modifier = Modifier.size(width = 360.dp, height = 220.dp),
                        quality = ArenaEffectsQuality.LOW
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `pre-fight battle screen shows VS matchup badge alongside waiting banner`() {
        val vm = BattleViewModel()
        val match = OnlineMatch(
            id = "living_world_vs_test",
            mode = "casual",
            stage = ArenaStage.JUNGLE.name,
            player1Uid = "u1",
            player1Name = "LionKing",
            player1Animal = AnimalId.LION.name,
            player2Uid = "u2",
            player2Name = "WolfPack",
            player2Animal = AnimalId.WOLF.name,
            memberUids = listOf("u1", "u2"),
            status = "active"
        )
        vm.startOnlineBattle(match, "u1", onMatchFinished = {})
        composeTestRule.setContent {
            AnimalBattleTheme {
                BattleScreen(
                    battleViewModel = vm,
                    onRematch = {},
                    onExitBattle = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pre_fight_vs_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("VS").assertIsDisplayed()
        composeTestRule.onNodeWithTag("phase_splash_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("battle_arena_viewport").assertIsDisplayed()
        vm.stopBattle()
    }

    @Test
    fun `F3 countdown entrance is monotonic with no snap-out from waiting state`() {
        val waitingMin = computePreFightEntranceFraction(BattlePhase.WAITING_FOR_PLAYERS, "WAITING", animTimeSec = 3.5f)
        val waitingMax = computePreFightEntranceFraction(BattlePhase.WAITING_FOR_PLAYERS, "WAITING", animTimeSec = 0.87f)
        val count5 = computePreFightEntranceFraction(BattlePhase.COUNTDOWN, "5", animTimeSec = 4.0f)
        val count4 = computePreFightEntranceFraction(BattlePhase.COUNTDOWN, "4", animTimeSec = 5.0f)
        val count3 = computePreFightEntranceFraction(BattlePhase.COUNTDOWN, "3", animTimeSec = 6.0f)
        val count2 = computePreFightEntranceFraction(BattlePhase.COUNTDOWN, "2", animTimeSec = 7.0f)
        val count1 = computePreFightEntranceFraction(BattlePhase.COUNTDOWN, "1", animTimeSec = 8.0f)

        assertTrue("Waiting pose stays aligned with Countdown 5", abs(waitingMin - count5) <= 0.04f)
        assertTrue("Waiting pose stays aligned with Countdown 5", abs(waitingMax - count5) <= 0.04f)
        assertTrue(
            "Countdown glides strictly inward: $count5 > $count4 > $count3 > $count2 > $count1",
            count5 > count4 && count4 > count3 && count3 > count2 && count2 > count1
        )
        assertEquals(0f, count1, 0.0001f)
    }

    @Test
    fun `F4 rematch and round 2-3 entrance replay from phaseTimerSec regardless of animTimeSec`() {
        val largeAnimTime = 120f
        val vsStart = computePreFightEntranceFraction(
            phase = BattlePhase.VS_SPLASH,
            phaseBannerText = "VS",
            animTimeSec = largeAnimTime,
            phaseTimerSec = 1.5f
        )
        val vsEnd = computePreFightEntranceFraction(
            phase = BattlePhase.VS_SPLASH,
            phaseBannerText = "VS",
            animTimeSec = largeAnimTime + 1.4f,
            phaseTimerSec = 0.05f
        )
        assertTrue("VS_SPLASH replays from start even when animTimeSec=120s ($vsStart -> $vsEnd)", vsStart > 0.80f && vsStart > vsEnd)

        val roundStart = computePreFightEntranceFraction(
            phase = BattlePhase.ROUND_INTRO,
            phaseBannerText = "ROUND 2",
            animTimeSec = largeAnimTime,
            phaseTimerSec = 1.15f
        )
        val roundMid = computePreFightEntranceFraction(
            phase = BattlePhase.ROUND_INTRO,
            phaseBannerText = "ROUND 2",
            animTimeSec = largeAnimTime + 0.5f,
            phaseTimerSec = 0.55f
        )
        val roundEnd = computePreFightEntranceFraction(
            phase = BattlePhase.ROUND_INTRO,
            phaseBannerText = "ROUND 2",
            animTimeSec = largeAnimTime + 1.1f,
            phaseTimerSec = 0.01f
        )
        assertTrue("ROUND_INTRO replays cleanly for Round 2-3 ($roundStart -> $roundMid -> $roundEnd)", roundStart > roundMid && roundMid > roundEnd)
        assertEquals(0f, roundEnd, 0.01f)
        assertEquals(0f, computePreFightEntranceFraction(BattlePhase.FIGHTING, "FIGHT!", largeAnimTime, 0f), 0f)
        assertEquals(0f, computePreFightEntranceFraction(BattlePhase.ROUND_KO, "K.O.!", largeAnimTime, 0.5f), 0f)
        assertEquals(0f, computePreFightEntranceFraction(BattlePhase.MATCH_OVER, "WIN", largeAnimTime, 0f), 0f)
    }

    @Test
    fun `F6 shared AnimalSpriteCache returns single instance and clears safely`() {
        val context = RuntimeEnvironment.getApplication()
        val first = AnimalSpriteCache.getShared(context)
        val second = AnimalSpriteCache.getShared(context)
        assertSame("Shared cache must return identical singleton instance", first, second)
        first.stripFor(AnimalId.LION, SpriteAnimKey.IDLE)
        first.clearReferencesSafely()
        assertEquals("clearReferencesSafely resets entry count", 0, first.cachedEntryCount())
        assertEquals(0L, first.estimatedBytes())
    }

    @Test
    fun `F1 and F7 super backdrop, fighters, ground reactions, and scratch paths render cleanly for all 10 fighters`() {
        val scratch = ArenaCanvasScratch()
        val baseState = BattleEngine().createInitialBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.VOLCANO,
            p1Name = "P1",
            p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels()),
            p2Name = "P2",
            p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.RHINOCEROS), AnimalUpgradeLevels()),
            skipSplash = true
        ).let { s ->
            s.copy(
                phase = BattlePhase.FIGHTING,
                screenShake = 10f,
                p1 = s.p1.copy(action = FighterActionState.SPECIAL_ATTACK, actionTimerSec = 0.3f, actionDurationSec = 0.8f)
            )
        }
        val context = RuntimeEnvironment.getApplication()
        val sharedCache = AnimalSpriteCache.getShared(context)

        composeTestRule.setContent {
            AnimalBattleTheme {
                Canvas(modifier = Modifier.size(width = 400.dp, height = 240.dp)) {
                    val metrics = computeArenaViewportMetrics(size.width, size.height, 48f)
                    drawSuperBackdropVfx(baseState, metrics, 2.1f, ArenaEffectsQuality.STANDARD)
                    AnimalId.entries.forEachIndexed { idx, id ->
                        val f = baseState.p1.copy(
                            stats = FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels()),
                            x = 120f + idx * 75f,
                            action = if (idx % 2 == 0) FighterActionState.IDLE else FighterActionState.SPECIAL_ATTACK
                        )
                        drawFighterInArena(
                            fighter = f,
                            arenaWidthPx = size.width,
                            groundYPx = metrics.groundY,
                            scale = metrics.scale,
                            animTimeSec = 2.1f + idx * 0.2f,
                            jumpLiftScale = metrics.jumpLiftScale,
                            horizontalMarginPx = metrics.horizontalMarginPx,
                            spriteCache = sharedCache,
                            quality = ArenaEffectsQuality.STANDARD,
                            scratchPath = scratch.primaryPath
                        )
                    }
                    drawArenaGroundReactions(baseState, metrics, 2.1f, ArenaEffectsQuality.STANDARD)
                }
            }
        }
        composeTestRule.waitForIdle()
    }
}
