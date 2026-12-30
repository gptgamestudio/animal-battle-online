package com.example

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.ads.InterstitialEligibilityPolicy
import com.example.ads.InterstitialEligibilityResult
import com.example.ads.MatchAdOutcome
import com.example.model.AnimalId
import com.example.model.GameMode
import com.example.model.UserProfile
import com.example.ui.HomeHubScreen
import com.example.ui.LOSER_CHALLENGER_WAIT_SECONDS
import com.example.ui.LoserChallengerCountdownScreen
import com.example.ui.theme.AnimalBattleTheme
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
class HomeFightersAndChallengerCountdownTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `home hub lists all ten vertical animal fighters and dispatches unlocked vs locked clicks`() {
        var selected: AnimalId? = null
        var inspectedLocked: AnimalId? = null
        val profile = UserProfile(
            displayName = "ArcadePro",
            selectedAnimal = AnimalId.LION.name,
            unlockedAnimals = listOf(AnimalId.LION.name, AnimalId.TIGER.name, AnimalId.WOLF.name),
            coins = 100
        )

        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = profile,
                    incomingInvites = emptyList(),
                    onStartMode = {},
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> },
                    onSelectFighter = { selected = it },
                    onInspectLockedFighter = { inspectedLocked = it }
                )
            }
        }

        // Scroll through all 10 fighters in the vertical LazyColumn
        for (id in AnimalId.entries) {
            val tag = "home_fighter_card_${id.name}"
            composeTestRule.onNodeWithTag("home_hub_list").performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }

        // Unlocked fighter selects directly
        composeTestRule.onNodeWithTag("home_hub_list")
            .performScrollToNode(hasTestTag("home_fighter_card_TIGER"))
        composeTestRule.onNodeWithTag("home_fighter_card_TIGER").performClick()
        assertEquals(AnimalId.TIGER, selected)

        // Locked fighter routes to inspect/unlock
        composeTestRule.onNodeWithTag("home_hub_list")
            .performScrollToNode(hasTestTag("home_fighter_card_RHINOCEROS"))
        composeTestRule.onNodeWithTag("home_fighter_card_RHINOCEROS").performClick()
        assertEquals(AnimalId.RHINOCEROS, inspectedLocked)
    }

    @Test
    fun `loser countdown starts at 5 seconds and cancels cleanly`() {
        var cancelled = false
        var autoLaunched = false

        composeTestRule.setContent {
            AnimalBattleTheme {
                LoserChallengerCountdownScreen(
                    playerAnimal = AnimalId.LION,
                    countdownSeconds = LOSER_CHALLENGER_WAIT_SECONDS,
                    onlinePlayersCount = 2,
                    onAutoLaunchAiChallenger = { autoLaunched = true },
                    onCancelAndReturnHome = { cancelled = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("loser_challenger_countdown_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("loser_countdown_cancel_button").performClick()
        assertTrue(cancelled)
        assertFalse(autoLaunched)
    }

    @Test
    fun `loser countdown stays portrait and interstitial skips winner`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            orientationForRoute(ROUTE_LOSER_COUNTDOWN, isAuthenticated = true)
        )

        val policy = InterstitialEligibilityPolicy()
        val winnerOutcome = MatchAdOutcome(
            matchId = "m_win_1",
            mode = GameMode.ONLINE_CASUAL,
            isMatchCompleted = true,
            isWinner = true,
            isDrawOrDispute = false,
            isInActiveGameplay = false
        )
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_WINNER,
            policy.evaluate(winnerOutcome, hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )

        val loserOutcome = winnerOutcome.copy(matchId = "m_loss_1", isWinner = false)
        assertEquals(
            InterstitialEligibilityResult.ELIGIBLE,
            policy.evaluate(loserOutcome, hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
    }

    @Test
    fun `loser countdown automatically triggers AI challenger after countdown completes`() {
        composeTestRule.mainClock.autoAdvance = false
        var autoLaunched = false

        composeTestRule.setContent {
            AnimalBattleTheme {
                LoserChallengerCountdownScreen(
                    playerAnimal = AnimalId.TIGER,
                    countdownSeconds = 5,
                    onAutoLaunchAiChallenger = { autoLaunched = true },
                    onCancelAndReturnHome = {}
                )
            }
        }

        composeTestRule.onNodeWithText("5").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(1_050L)
        composeTestRule.onNodeWithText("4").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(1_050L)
        composeTestRule.onNodeWithText("3").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(1_050L)
        composeTestRule.onNodeWithText("2").assertIsDisplayed()
        composeTestRule.mainClock.advanceTimeBy(1_050L)
        composeTestRule.onNodeWithText("1").assertIsDisplayed()
        assertFalse(autoLaunched)
        composeTestRule.mainClock.advanceTimeBy(1_050L)
        assertTrue(autoLaunched)
    }
}
