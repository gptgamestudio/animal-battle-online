package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.UserProfile
import com.example.ui.HomeHubScreen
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
class ArcadeArenaAndPauseTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun statsFor(id: AnimalId): FighterComputedStats =
        FighterComputedStats(AnimalCatalog.byId(id), AnimalUpgradeLevels())

    @Test
    @Config(qualifiers = "w800dp-h400dp-land")
    fun `offline pause overlay shows frozen status move guide resume and immediate exit`() {
        val vm = BattleViewModel()
        var exited = false
        vm.startOfflineBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.SAVANNA,
            p1Stats = statsFor(AnimalId.LION),
            p2Stats = statsFor(AnimalId.TIGER),
            aiDifficulty = AiDifficulty.NORMAL,
            p1Name = "Lion",
            p2Name = "Tiger",
            onMatchFinished = {}
        )
        try {
            composeTestRule.setContent {
                AnimalBattleTheme {
                    BattleScreen(
                        battleViewModel = vm,
                        onRematch = {},
                        onExitBattle = { exited = true }
                    )
                }
            }
            composeTestRule.onNodeWithTag("pause_battle_button").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("battle_pause_overlay").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pause_mode_status_pill").assertIsDisplayed()
            composeTestRule.onNodeWithText("OFFLINE • Timer frozen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("pause_move_guide").assertIsDisplayed()
            composeTestRule.onNodeWithText("Royal Roar").assertIsDisplayed()
            composeTestRule.onNodeWithText("Lion Pounce").assertIsDisplayed()

            // Resume returns directly to live arena
            composeTestRule.onNodeWithTag("resume_battle_button").performClick()
            composeTestRule.waitForIdle()
            assertFalse(vm.isPaused.value)

            // Pause again and exit cleanly
            composeTestRule.onNodeWithTag("pause_battle_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("exit_battle_button").performClick()
            composeTestRule.waitForIdle()
            assertTrue(exited)
        } finally {
            vm.stopBattle()
        }
    }

    @Test
    fun `all ten real animal fighters define distinct skills and special moves`() {
        assertEquals(10, AnimalId.entries.size)
        val specialNames = mutableSetOf<String>()
        val skill1Names = mutableSetOf<String>()
        val skill2Names = mutableSetOf<String>()
        for (id in AnimalId.entries) {
            val spec = AnimalCatalog.byId(id)
            assertTrue("${id.name} missing skill1Name", !spec.skill1Name.isNullOrBlank())
            assertTrue("${id.name} missing skill2Name", !spec.skill2Name.isNullOrBlank())
            assertTrue("${id.name} missing specialName", spec.specialName.isNotBlank())
            specialNames.add(spec.specialName)
            skill1Names.add(spec.skill1Name!!)
            skill2Names.add(spec.skill2Name!!)
        }
        assertEquals(10, specialNames.size)
        assertEquals(10, skill1Names.size)
        assertEquals(10, skill2Names.size)
    }

    @Test
    fun `home hub displays auto landscape badge and active fighter super move`() {
        val lion = AnimalCatalog.byId(AnimalId.LION)
        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = UserProfile(
                        displayName = "AlphaTamer",
                        selectedAnimal = AnimalId.LION.name,
                        coins = 500
                    ),
                    incomingInvites = emptyList(),
                    onStartMode = {},
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> },
                    onlinePlayersCount = 4
                )
            }
        }
        composeTestRule.onNodeWithText("AUTO LANDSCAPE").assertIsDisplayed()
        composeTestRule.onNodeWithText("SUPER: ${lion.specialName}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_online_count_pill").assertIsDisplayed()
    }
}
