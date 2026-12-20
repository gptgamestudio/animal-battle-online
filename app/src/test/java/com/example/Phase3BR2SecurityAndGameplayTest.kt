package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.battle.BattleEngine
import com.example.battle.BattlePhase
import com.example.battle.FighterActionState
import com.example.data.parseModerationStatus
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.BattleRecord
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.ModerationStatus
import com.example.model.OnlineMatch
import com.example.model.UserProfile
import com.example.ui.LeaderboardAndProfileScreen
import com.example.ui.OnlineLobbyScreen
import com.example.ui.arena.BattleScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.BattleViewModel
import com.example.viewmodel.UiState
import com.example.viewmodel.resolveOnlineFighterStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3BR2SecurityAndGameplayTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun resolveWorkspaceFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun `option 6B stats equalizes ranked even if upgrades exist and never infers upgrades from current HP`() {
        val spoofedMatch = OnlineMatch(
            id = "m_ranked_1",
            mode = "ranked",
            player1Uid = "u1",
            player1Name = "Alice",
            player1Animal = AnimalId.LION.name,
            player2Uid = "u2",
            player2Name = "Bob",
            player2Animal = AnimalId.TIGER.name,
            p1Hp = 2200L, // tampered or inflated HP must NOT affect Ranked stats
            p2Hp = 1900L,
            p1Upgrades = mapOf("hp" to 10L, "atk" to 10L, "def" to 10L, "spd" to 10L),
            p2Upgrades = mapOf("TIGER_hp" to 5L, "TIGER_atk" to 5L)
        )

        val (r1, r2) = resolveOnlineFighterStats(spoofedMatch)
        assertEquals(AnimalCatalog.byId(AnimalId.LION).baseHp, r1.maxHp)
        assertEquals(AnimalCatalog.byId(AnimalId.LION).baseAttack, r1.attack)
        assertEquals(AnimalCatalog.byId(AnimalId.TIGER).baseHp, r2.maxHp)
        assertEquals(AnimalCatalog.byId(AnimalId.TIGER).baseAttack, r2.attack)

        val casualMatch = spoofedMatch.copy(mode = "casual")
        val (c1, c2) = resolveOnlineFighterStats(casualMatch)
        assertEquals(AnimalCatalog.byId(AnimalId.LION).baseHp + 10 * 85, c1.maxHp)
        assertEquals(AnimalCatalog.byId(AnimalId.TIGER).baseHp + 5 * 85, c2.maxHp)

        // Missing upgrade map in Casual falls back to 0 upgrades even if p1Hp/p2Hp differs
        val noUpgradeMapCasual = casualMatch.copy(p1Upgrades = null, p2Upgrades = null)
        val (n1, n2) = resolveOnlineFighterStats(noUpgradeMapCasual)
        assertEquals(AnimalCatalog.byId(AnimalId.LION).baseHp, n1.maxHp)
        assertEquals(AnimalCatalog.byId(AnimalId.TIGER).baseHp, n2.maxHp)
    }

    @Test
    fun `resumed online battle restores state accurately with monotonic baseSeq and clamped timer`() {
        val engine = BattleEngine()
        val p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels())
        val p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.ELEPHANT), AnimalUpgradeLevels())

        val resumed = engine.createResumedOnlineBattle(
            mode = GameMode.ONLINE_CASUAL,
            stage = ArenaStage.VOLCANO,
            p1Name = "LionP1",
            p1Stats = p1Stats,
            p2Name = "EleP2",
            p2Stats = p2Stats,
            roundNumber = 2,
            p1RoundWins = 1,
            p2RoundWins = 0,
            p1Hp = 640,
            p2Hp = 910,
            p1Super = 75,
            p2Super = 50,
            p1X = 340f,
            p2X = 690f,
            baseSeq = 88L,
            remainingTimerSec = 195.5f
        )

        assertEquals(2, resumed.roundNumber)
        assertEquals(1, resumed.p1RoundWins)
        assertEquals(0, resumed.p2RoundWins)
        assertEquals(640, resumed.p1.hp)
        assertEquals(910, resumed.p2.hp)
        assertEquals(75, resumed.p1.superMeter)
        assertEquals(50, resumed.p2.superMeter)
        assertEquals(340f, resumed.p1.x, 0.01f)
        assertEquals(690f, resumed.p2.x, 0.01f)
        assertEquals(88L, resumed.matchSeq)
        assertEquals(195.5f, resumed.roundTimerSec, 0.01f)
    }

    @Test
    fun `draw and disputed settlements use winnerSlot zero and render distinct titles without defeat confusion`() {
        val vm = BattleViewModel()
        val match = OnlineMatch(
            id = "m_draw_1",
            mode = "ranked",
            player1Uid = "u1",
            player1Name = "LionU1",
            player1Animal = AnimalId.LION.name,
            player2Uid = "u2",
            player2Name = "TigerU2",
            player2Animal = AnimalId.TIGER.name,
            memberUids = listOf("u1", "u2"),
            status = "active"
        )
        vm.startOnlineBattle(match = match, myUid = "u1", onMatchFinished = {})
        vm.applyAuthoritativeOnlineResultForTesting(
            winnerUid = null,
            p1RoundWins = 1,
            p2RoundWins = 1,
            finishReason = "disputed"
        )

        val summary = vm.outcomeSummary.value!!
        assertEquals(0, summary.winnerSlot)
        assertFalse(summary.p1Won)
        assertEquals(0, summary.coinsEarned)
        assertEquals(0, summary.rankDelta)
        assertEquals(BattlePhase.MATCH_OVER, vm.battleState.value?.phase)
        assertEquals(FighterActionState.IDLE, vm.battleState.value?.p1?.action)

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
        composeTestRule.onNodeWithTag("match_result_title").assertIsDisplayed()
        composeTestRule.onNodeWithText("MATCH DISPUTED").assertIsDisplayed()
    }

    @Test
    fun `round 3 tiebreak lead renders tiebreak subtitle on MatchResultOverlay`() {
        val vm = BattleViewModel()
        val match = OnlineMatch(
            id = "m_r3_lead",
            mode = "ranked",
            player1Uid = "u1",
            player1Name = "LionU1",
            player1Animal = AnimalId.LION.name,
            player2Uid = "u2",
            player2Name = "TigerU2",
            player2Animal = AnimalId.TIGER.name,
            memberUids = listOf("u1", "u2"),
            status = "active"
        )
        vm.startOnlineBattle(match = match, myUid = "u1", onMatchFinished = {})
        vm.applyAuthoritativeOnlineResultForTesting(
            winnerUid = "u1",
            p1RoundWins = 2,
            p2RoundWins = 1,
            finishReason = "ko",
            lastRoundOutcome = "double_ko"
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
        composeTestRule.onNodeWithTag("round3_tie_lead_banner").assertIsDisplayed()
    }

    @Test
    fun `moderation cooldown disables ranked button and parses backend status fields accurately`() {
        val parsed = parseModerationStatus(
            mapOf(
                "rankedRestricted" to true,
                "cooldownUntilMs" to 4_102_444_800_000L, // year 2100
                "disputeNotice" to true,
                "caseReferenceId" to "CASE-abc123",
                "reasonSummary" to "Ranked queue paused due to repeated match desyncs.",
                "supportContact" to "support@animalbattle.example"
            )
        )
        assertTrue(parsed.rankedRestricted)
        assertEquals("CASE-abc123", parsed.caseReferenceId)

        composeTestRule.setContent {
            AnimalBattleTheme {
                OnlineLobbyScreen(
                    currentUid = "u1",
                    onlinePlayersState = UiState.Success(emptyList()),
                    incomingInvites = emptyList(),
                    waitingMatch = null,
                    isBusy = false,
                    moderationStatus = parsed,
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
        composeTestRule.onNodeWithTag("lobby_moderation_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("queue_ranked_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("queue_casual_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("create_room_button").assertIsEnabled()
    }

    @Test
    fun `profile screen delete account dialog requires DELETE phrase and renders DRAW and DISPUTED history`() {
        var submittedPhrase: String? = null
        val records = listOf(
            BattleRecord(
                id = "b1",
                playerAnimal = AnimalId.LION.name,
                opponentName = "TigerOpp",
                opponentAnimal = AnimalId.TIGER.name,
                stage = ArenaStage.SAVANNA.name,
                mode = GameMode.ONLINE_RANKED.name,
                result = "DRAW",
                roundsScore = "1-1",
                coinsEarned = 15L
            ),
            BattleRecord(
                id = "b2",
                playerAnimal = AnimalId.LION.name,
                opponentName = "WolfOpp",
                opponentAnimal = AnimalId.WOLF.name,
                stage = ArenaStage.ICE.name,
                mode = GameMode.ONLINE_RANKED.name,
                result = "DISPUTED",
                roundsScore = "1-1",
                coinsEarned = 0L
            )
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                LeaderboardAndProfileScreen(
                    profile = UserProfile(id = "u1", userId = "u1", displayName = "Tester"),
                    leaderboardState = UiState.Success(emptyList()),
                    battleHistoryState = UiState.Success(records),
                    onSignOut = {},
                    onDeleteAccount = { phrase -> submittedPhrase = phrase }
                )
            }
        }
        composeTestRule.onNodeWithTag("tab_profile_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_history_list").performScrollToNode(hasText("DRAW"))
        composeTestRule.onNodeWithText("DRAW").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_history_list").performScrollToNode(hasText("DISPUTED"))
        composeTestRule.onNodeWithText("DISPUTED").assertIsDisplayed()

        composeTestRule.onNodeWithTag("profile_history_list").performScrollToIndex(0)
        composeTestRule.onNodeWithTag("delete_account_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("delete_account_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("delete_account_confirm_button").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("delete_account_confirm_input").performTextInput("delete")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("delete_account_confirm_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("delete_account_confirm_button").performClick()
        assertEquals("DELETE", submittedPhrase)
    }

    @Test
    fun `repository strips locked match fields and MainActivity wires AppCheck safely`() {
        val repoText = resolveWorkspaceFile("app/src/main/java/com/example/data/GameRepository.kt").readText()
        assertFalse("R2 must remove client finalizeAuthoritativeOutcome", repoText.contains("finalizeAuthoritativeOutcome"))
        assertTrue(repoText.contains("aboGetActiveMatch"))
        assertTrue(repoText.contains("aboAcquireMatchSessionEpoch"))
        assertTrue(repoText.contains("aboReportRoundKo"))
        assertTrue(repoText.contains("aboClaimTimeOver"))
        assertTrue(repoText.contains("aboClaimOpponentDisconnect"))
        assertTrue(repoText.contains("aboForfeitMatch"))
        assertTrue(repoText.contains("aboGetModerationStatus"))
        assertTrue(repoText.contains("aboDeleteUserAccount"))

        val mainText = resolveWorkspaceFile("app/src/main/java/com/example/MainActivity.kt").readText()
        assertTrue(mainText.contains("PlayIntegrityAppCheckProviderFactory"))
        assertTrue(mainText.contains("DebugAppCheckProviderFactory"))
    }
}
