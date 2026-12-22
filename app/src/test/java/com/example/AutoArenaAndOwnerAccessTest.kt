package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.OwnerAccess
import com.example.model.AiDifficulty
import com.example.model.AnimalId
import com.example.model.AppConfig
import com.example.model.ArenaAutoSelector
import com.example.model.ArenaStage
import com.example.model.UserProfile
import com.example.ui.FighterSelectScreen
import com.example.ui.LeaderboardAndProfileScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoArenaAndOwnerAccessTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `owner access accepts only verified owner Gmail account`() {
        assertTrue(OwnerAccess.isAuthorizedOwner("gptgamestudioph@gmail.com", emailVerified = true))
        assertTrue(OwnerAccess.isAuthorizedOwner("GPTGAMESTUDIOPH@GMAIL.COM", emailVerified = true))
        assertFalse(OwnerAccess.isAuthorizedOwner("gptgamestudioph@gmail.com", emailVerified = false))
        assertFalse(OwnerAccess.isAuthorizedOwner("player@gmail.com", emailVerified = true))
        assertFalse(OwnerAccess.isAuthorizedOwner(null, emailVerified = true))
        assertFalse(OwnerAccess.isAuthorizedOwner("", emailVerified = true))
    }

    @Test
    fun `auto arena selector respects allowed stages and avoids repeating last stage`() {
        val restricted = listOf(ArenaStage.ICE, ArenaStage.VOLCANO)
        val picked = ArenaAutoSelector.pickBattleArena(
            p1Animal = AnimalId.LION,
            p2Animal = AnimalId.TIGER,
            lastStage = ArenaStage.ICE,
            allowedStages = restricted,
            random = Random(42)
        )
        assertTrue(picked in restricted)
        assertNotEquals(ArenaStage.ICE, picked)
        assertEquals(ArenaStage.VOLCANO, picked)
    }

    @Test
    fun `auto arena selector parses valid wire stages and falls back to all stages when invalid`() {
        assertEquals(ArenaStage.entries, ArenaAutoSelector.parseAllowedStages(listOf("INVALID")))
        assertEquals(
            listOf(ArenaStage.SAVANNA, ArenaStage.JUNGLE),
            ArenaAutoSelector.parseAllowedStages(listOf("SAVANNA", "BAD", "JUNGLE", "SAVANNA"))
        )
    }

    @Test
    fun `fighter select displays Auto Arena card and supports toggling back to auto`() {
        var toggledAuto: Boolean? = null
        composeTestRule.setContent {
            AnimalBattleTheme {
                FighterSelectScreen(
                    profile = UserProfile(userId = "u1", displayName = "Alpha"),
                    inspectedAnimal = AnimalId.LION,
                    selectedStage = ArenaStage.SAVANNA,
                    selectedDifficulty = AiDifficulty.NORMAL,
                    onInspectAnimal = {},
                    onSelectFighter = {},
                    onUnlockFighter = {},
                    onUpgradeStat = { _, _ -> },
                    onSelectStage = {},
                    onSelectDifficulty = {},
                    onStartAiBattle = {},
                    onStartTraining = {},
                    autoArenaEnabled = false,
                    onToggleAutoArena = { toggledAuto = it }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fighter_select_list")
            .performScrollToNode(hasTestTag("stage_card_AUTO"))
        composeTestRule.onNodeWithTag("stage_card_AUTO").assertIsDisplayed().performClick()
        assertEquals(true, toggledAuto)
    }

    @Test
    fun `profile tab hides owner controls for regular players`() {
        composeTestRule.setContent {
            AnimalBattleTheme {
                LeaderboardAndProfileScreen(
                    profile = UserProfile(userId = "u1", displayName = "Player"),
                    leaderboardState = UiState.Success(emptyList()),
                    battleHistoryState = UiState.Success(emptyList()),
                    onSignOut = {},
                    isOwnerAdmin = false,
                    appConfig = AppConfig()
                )
            }
        }
        composeTestRule.onNodeWithTag("tab_profile_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("owner_controls_card").assertDoesNotExist()
    }

    @Test
    fun `profile tab shows owner controls and saves config for verified owner`() {
        var savedTriple: Triple<Boolean, Boolean, Boolean>? = null
        composeTestRule.setContent {
            AnimalBattleTheme {
                LeaderboardAndProfileScreen(
                    profile = UserProfile(userId = "u1", displayName = "Owner"),
                    leaderboardState = UiState.Success(emptyList()),
                    battleHistoryState = UiState.Success(emptyList()),
                    onSignOut = {},
                    isOwnerAdmin = true,
                    appConfig = AppConfig(autoArenaDefault = true, newFeaturesEnabled = true, maintenanceMode = false),
                    onSaveOwnerConfig = { a, f, m -> savedTriple = Triple(a, f, m) }
                )
            }
        }
        composeTestRule.onNodeWithTag("tab_profile_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_history_list")
            .performScrollToNode(hasTestTag("owner_controls_card"))
        composeTestRule.onNodeWithTag("owner_controls_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_history_list")
            .performScrollToNode(hasTestTag("owner_save_config_button"))
        composeTestRule.onNodeWithTag("owner_toggle_maintenance").performClick()
        composeTestRule.onNodeWithTag("owner_save_config_button").performClick()
        assertEquals(Triple(true, true, true), savedTriple)
    }
}
