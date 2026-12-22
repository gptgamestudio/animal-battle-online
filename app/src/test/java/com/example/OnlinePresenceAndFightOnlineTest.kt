package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.model.AiDifficulty
import com.example.model.AnimalId
import com.example.model.ArenaStage
import com.example.model.LeaderboardEntry
import com.example.model.PresenceEntry
import com.example.model.UserProfile
import com.example.ui.FighterSelectScreen
import com.example.ui.HomeHubScreen
import com.example.ui.LeaderboardAndProfileScreen
import com.example.ui.OnlineLobbyScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnlinePresenceAndFightOnlineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `leaderboard shows live green online count and per-player dot only when presence loaded`() {
        var lobbyOpened = 0
        val entries = listOf(
            LeaderboardEntry(id = "u1", userId = "u1", displayName = "AlphaLion", rankPoints = 1200L, wins = 5L),
            LeaderboardEntry(id = "u2", userId = "u2", displayName = "BetaTusk", rankPoints = 1100L, wins = 3L)
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                LeaderboardAndProfileScreen(
                    profile = UserProfile(userId = "u1", displayName = "AlphaLion"),
                    leaderboardState = UiState.Success(entries),
                    battleHistoryState = UiState.Success(emptyList()),
                    onSignOut = {},
                    onlinePlayersCount = 2,
                    onlineUserIds = setOf("u1"),
                    onOpenOnlineLobby = { lobbyOpened++ }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leaderboard_online_count_pill").assertIsDisplayed()
        composeTestRule.onNodeWithText("2 ONLINE NOW").assertIsDisplayed()
        composeTestRule.onNodeWithTag("leaderboard_online_dot_u1").assertIsDisplayed()
        composeTestRule.onNodeWithTag("leaderboard_online_dot_u2").assertDoesNotExist()
        composeTestRule.onNodeWithTag("leaderboard_online_count_pill").performClick()
        assertEquals(1, lobbyOpened)
    }

    @Test
    fun `leaderboard hides online count pill when presence is unavailable`() {
        composeTestRule.setContent {
            AnimalBattleTheme {
                LeaderboardAndProfileScreen(
                    profile = UserProfile(userId = "u1", displayName = "AlphaLion"),
                    leaderboardState = UiState.Success(emptyList()),
                    battleHistoryState = UiState.Success(emptyList()),
                    onSignOut = {},
                    onlinePlayersCount = null
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("leaderboard_online_count_pill").assertDoesNotExist()
    }

    @Test
    fun `online lobby counts only non-offline players in green online pill`() {
        val presence = listOf(
            PresenceEntry(id = "u1", userId = "u1", displayName = "Alpha", status = "online"),
            PresenceEntry(id = "u2", userId = "u2", displayName = "Beta", status = "in_battle"),
            PresenceEntry(id = "u3", userId = "u3", displayName = "Gamma", status = "offline")
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                OnlineLobbyScreen(
                    currentUid = "u1",
                    onlinePlayersState = UiState.Success(presence),
                    incomingInvites = emptyList(),
                    waitingMatch = null,
                    isBusy = false,
                    onStartRanked = {},
                    onStartCasual = {},
                    onCreatePrivateRoom = {},
                    onJoinPrivateRoom = {},
                    onSendChallenge = {},
                    onRespondInvite = { _, _ -> },
                    onCancelWaiting = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lobby_online_count_pill").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("2 ONLINE NOW").assertIsDisplayed()
    }

    @Test
    fun `fighter select fight online button displays live count and navigates when clicked`() {
        var clickedOnline = 0
        composeTestRule.setContent {
            AnimalBattleTheme {
                FighterSelectScreen(
                    profile = UserProfile(userId = "u1", displayName = "AlphaLion"),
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
                    onFightOnline = { clickedOnline++ },
                    onlinePlayersCount = 4
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fighter_select_list")
            .performScrollToNode(hasTestTag("fight_online_button"))
        composeTestRule.onNodeWithTag("fight_online_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("FIGHT ONLINE (4 ONLINE)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fight_online_button").performClick()
        assertEquals(1, clickedOnline)
    }

    @Test
    fun `home hub shows clickable live online pill when presence loaded`() {
        var openedModeCount = 0
        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = UserProfile(userId = "u1", displayName = "AlphaLion"),
                    incomingInvites = emptyList(),
                    onStartMode = { openedModeCount++ },
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> },
                    onlinePlayersCount = 3
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_online_count_pill").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("3 ONLINE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_online_count_pill").performClick()
        assertEquals(1, openedModeCount)
    }
}
