package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.battle.BattlePhase
import com.example.battle.FighterActionState
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.ui.arena.BattleScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.BattleViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3ARobolectricValidationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun statsFor(id: AnimalId): FighterComputedStats =
        FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels())

    private fun pumpUntil(vm: BattleViewModel, timeoutMs: Long, predicate: () -> Boolean) {
        val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L
        while (!predicate()) {
            if (System.nanoTime() >= deadlineNs) {
                val cur = vm.battleState.value
                throw AssertionError("Timed out after ${timeoutMs}ms (phase=${cur?.phase}, p1Action=${cur?.p1?.action}, timer=${cur?.phaseTimerSec})")
            }
            Thread.sleep(18L)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(20L, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeTestRule.waitForIdle()
        }
    }

    @Test
    fun `elephant BattleScreen holds forward and triggers Earth Stomp SKILL_1 on C and Titan Charge SKILL_2 on B`() {
        var fakeClock = 500L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.DESERT,
            p1Name = "ElephantP1",
            p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "LionDummy",
            p2Stats = statsFor(AnimalId.LION),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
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
        pumpUntil(vm, 4000L) {
            vm.battleState.value?.phase == BattlePhase.FIGHTING
        }

        // Hold Forward and press C -> Earth Stomp (SKILL_1)
        vm.onJoystickChanged(0.8f, 0f)
        composeTestRule.onNodeWithTag("btn_action_c").performTouchInput { down(center); up() }
        pumpUntil(vm, 2000L) {
            vm.battleState.value?.p1?.action == FighterActionState.SKILL_1
        }
        assertEquals(FighterActionState.SKILL_1, vm.battleState.value?.p1?.action)

        // Wait for Earth Stomp to finish while Forward remains held, then press B -> Titan Charge (SKILL_2)
        pumpUntil(vm, 2500L) {
            vm.battleState.value?.p1?.action != FighterActionState.SKILL_1
        }
        fakeClock = 1500L
        assertEquals(0.8f, vm.joystickVector.value.first, 0.01f)
        composeTestRule.onNodeWithTag("btn_action_b").performTouchInput { down(center); up() }
        pumpUntil(vm, 2000L) {
            vm.battleState.value?.p1?.action == FighterActionState.SKILL_2
        }
        assertEquals(FighterActionState.SKILL_2, vm.battleState.value?.p1?.action)

        vm.stopBattle()
    }

    @Test
    fun `mirror match Lion vs Lion renders cleanly on BattleScreen`() {
        val vm = BattleViewModel()
        vm.startOfflineBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Name = "Lion_P1",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "Lion_P2",
            p2Stats = statsFor(AnimalId.LION),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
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
        composeTestRule.onNodeWithTag("battle_arena_viewport").assertIsDisplayed()
        composeTestRule.onNodeWithTag("p1_health_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("p2_health_bar").assertIsDisplayed()
        vm.stopBattle()
    }

    @Test
    fun `mirror match Elephant vs Elephant renders cleanly on BattleScreen`() {
        val vm = BattleViewModel()
        vm.startOfflineBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.DESERT,
            p1Name = "Elephant_P1",
            p1Stats = statsFor(AnimalId.ELEPHANT),
            p2Name = "Elephant_P2",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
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
        composeTestRule.onNodeWithTag("battle_arena_viewport").assertIsDisplayed()
        composeTestRule.onNodeWithTag("p1_health_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("p2_health_bar").assertIsDisplayed()
        vm.stopBattle()
    }

    @Test
    fun `training mode auto block toggle, reset button, and pause overlay work cleanly`() {
        val vm = BattleViewModel()
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.JUNGLE,
            p1Name = "LionP1",
            p1Stats = statsFor(AnimalId.LION),
            p2Name = "ElephantDummy",
            p2Stats = statsFor(AnimalId.ELEPHANT),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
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

        // Training controls: Dummy Block toggle & Reset
        composeTestRule.onNodeWithTag("training_dummy_block_chip").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.battleState.value?.trainingDummyAutoBlock == true)

        composeTestRule.onNodeWithTag("training_reset_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(100, vm.battleState.value?.p1?.superMeter)

        // Pause button opens pause overlay and Resume closes it
        composeTestRule.onNodeWithTag("pause_battle_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.isPaused.value)
        composeTestRule.onNodeWithText("PAUSED").assertIsDisplayed()
        composeTestRule.onNodeWithTag("resume_battle_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.isPaused.value)

        vm.stopBattle()
    }
}
