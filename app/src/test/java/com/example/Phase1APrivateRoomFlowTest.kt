package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.battle.MatchOutcomeSummary
import com.example.data.AccountDeletionResult
import com.example.data.AcquiredSessionEpoch
import com.example.data.ActiveMatchCheckResult
import com.example.data.GameRepositoryContract
import com.example.model.AnimalId
import com.example.model.ArenaStage
import com.example.model.BattleRecord
import com.example.model.ChallengeInvite
import com.example.model.GameMode
import com.example.model.LeaderboardEntry
import com.example.model.ModerationStatus
import com.example.model.OnlineMatch
import com.example.model.PresenceEntry
import com.example.model.UserProfile
import com.example.ui.OnlineLobbyScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.GameViewModel
import com.example.viewmodel.PrivateRoomResultState
import com.example.viewmodel.UiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeGameRepository(
    uid: String = "u1"
) : GameRepositoryContract {
    val profileFlow = MutableStateFlow<UserProfile?>(
        UserProfile(
            id = uid,
            userId = uid,
            displayName = "LionChamp",
            selectedAnimal = AnimalId.LION.name
        )
    )
    val matchFlow = MutableStateFlow<OnlineMatch?>(null)

    val matchmakingCalls = mutableListOf<Pair<GameMode, String?>>()
    val recordedBattles = mutableListOf<GameMode>()
    val presenceStatuses = mutableListOf<String>()
    var createPrivateRoomCalls = 0
    var matchmakingGate: CompletableDeferred<Unit>? = null

    override fun observeUserProfile(userId: String): Flow<UserProfile?> = profileFlow
    override fun observeBattleHistory(userId: String): Flow<List<BattleRecord>> = MutableStateFlow(emptyList())
    override fun observeOnlinePlayers(): Flow<List<PresenceEntry>> = MutableStateFlow(emptyList())
    override fun observeIncomingInvites(userId: String): Flow<List<ChallengeInvite>> = MutableStateFlow(emptyList())
    override fun observeLeaderboard(): Flow<List<LeaderboardEntry>> = MutableStateFlow(emptyList())
    override fun observeMatch(matchId: String): Flow<OnlineMatch?> = matchFlow

    override suspend fun ensureUserProfile(defaultDisplayName: String?): Result<UserProfile> =
        Result.success(profileFlow.value!!)

    override suspend fun syncPresence(profile: UserProfile, status: String, currentMatchId: String?): Result<Unit> {
        presenceStatuses.add(status)
        return Result.success(Unit)
    }

    override suspend fun selectAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit> = Result.success(Unit)
    override suspend fun unlockAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit> = Result.success(Unit)
    override suspend fun upgradeAnimalStat(profile: UserProfile, animalId: AnimalId, statKey: String): Result<Unit> = Result.success(Unit)

    override suspend fun recordCompletedBattle(
        profile: UserProfile,
        playerAnimal: AnimalId,
        opponentName: String,
        opponentAnimal: AnimalId,
        stage: ArenaStage,
        mode: GameMode,
        summary: MatchOutcomeSummary
    ): Result<Unit> {
        recordedBattles.add(mode)
        return Result.success(Unit)
    }

    override suspend fun findOrCreateMatchmaking(
        profile: UserProfile,
        mode: GameMode,
        stage: ArenaStage,
        excludeMatchId: String?
    ): Result<Pair<OnlineMatch, Boolean>> {
        if (mode != GameMode.ONLINE_RANKED && mode != GameMode.ONLINE_CASUAL) {
            return Result.failure(IllegalArgumentException("Invalid public matchmaking mode: ${mode.name}"))
        }
        matchmakingCalls.add(mode to excludeMatchId)
        matchmakingGate?.await()
        val waiting = OnlineMatch(
            id = "queued_${mode.name}_${matchmakingCalls.size}",
            mode = if (mode == GameMode.ONLINE_RANKED) "ranked" else "casual",
            stage = stage.name,
            player1Uid = profile.userId,
            player1Name = profile.displayName,
            status = "waiting"
        )
        matchFlow.value = waiting
        return Result.success(waiting to true)
    }

    override suspend fun createPrivateRoom(profile: UserProfile, stage: ArenaStage, invitedUid: String?): Result<OnlineMatch> {
        createPrivateRoomCalls++
        val room = OnlineMatch(
            id = "priv_room_$createPrivateRoomCalls",
            mode = "private",
            roomCode = "ABCD2345",
            stage = stage.name,
            player1Uid = profile.userId,
            player1Name = profile.displayName,
            status = "waiting"
        )
        matchFlow.value = room
        return Result.success(room)
    }

    override suspend fun joinPrivateRoom(profile: UserProfile, rawCode: String): Result<OnlineMatch> =
        Result.success(OnlineMatch(id = "joined_priv", mode = "private", status = "active"))

    override suspend fun sendChallengeInvite(profile: UserProfile, target: PresenceEntry, stage: ArenaStage): Result<OnlineMatch> =
        Result.success(OnlineMatch(id = "invite_priv", mode = "private", status = "waiting"))

    override suspend fun respondToInvite(invite: ChallengeInvite, profile: UserProfile, accept: Boolean): Result<OnlineMatch?> =
        Result.success(null)

    override suspend fun abandonWaitingMatch(matchId: String, profile: UserProfile): Result<Unit> = Result.success(Unit)
    override suspend fun getActiveMatch(): Result<ActiveMatchCheckResult> = Result.success(ActiveMatchCheckResult(active = false))
    override suspend fun acquireMatchSessionEpoch(matchId: String): Result<AcquiredSessionEpoch> =
        Result.success(AcquiredSessionEpoch(resumed = false))
    override suspend fun getModerationStatus(): Result<ModerationStatus> = Result.success(ModerationStatus())
    override suspend fun deleteUserAccount(confirmationPhrase: String): Result<AccountDeletionResult> =
        Result.success(AccountDeletionResult(deleted = true, battlesDeleted = 0L, authUserDeleted = false))
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1APrivateRoomFlowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun outcome(
        winnerSlot: Int,
        winnerUid: String?,
        p1Won: Boolean,
        p1Rounds: Int = 2,
        p2Rounds: Int = 0,
        finishReason: String = "ko"
    ) = MatchOutcomeSummary(
        winnerSlot = winnerSlot,
        p1Won = p1Won,
        p1Rounds = p1Rounds,
        p2Rounds = p2Rounds,
        maxCombo = 4,
        damageDealt = 900,
        coinsEarned = if (p1Won) 90 else 30,
        xpEarned = if (p1Won) 110 else 45,
        rankDelta = 0,
        finishReason = finishReason,
        authoritativeWinnerUid = winnerUid
    )

    private fun attachProfileCollector(
        scope: kotlinx.coroutines.CoroutineScope,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        vm: GameViewModel
    ) {
        scope.launch(dispatcher) {
            vm.profileState.collect()
        }
        assertTrue(vm.profileState.value is UiState.Success)
    }

    @Test
    fun `1_private_room_winner_does_not_auto_enter_online_casual`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "FriendTiger",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.SAVANNA,
                mode = GameMode.PRIVATE_ROOM,
                summary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true),
                onlineMatchId = "priv_match_win_1"
            )

            assertTrue("PRIVATE_ROOM win must NOT enqueue public matchmaking", repo.matchmakingCalls.isEmpty())
            assertNull("PRIVATE_ROOM win must NOT enter WinnerQueueState", vm.winnerQueueState.value)
            assertNull("PRIVATE_ROOM win must NOT emit loserReturnHomeEvent", vm.loserReturnHomeEvent.value)
            assertNull("PRIVATE_ROOM win must NOT create waitingMatch", vm.waitingMatch.value)

            val privResult = vm.privateRoomResultState.value
            assertNotNull("PRIVATE_ROOM win must produce PrivateRoomResultState", privResult)
            assertEquals("priv_match_win_1", privResult!!.completedMatchId)
            assertTrue(privResult.isWinner)
            assertFalse(privResult.isDrawOrDispute)
            assertEquals("FriendTiger", privResult.opponentName)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `2_private_room_loser_and_draw_do_not_auto_enter_online_casual`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "FriendWolf",
                opponentAnimal = AnimalId.WOLF,
                stage = ArenaStage.ICE,
                mode = GameMode.PRIVATE_ROOM,
                summary = outcome(winnerSlot = 2, winnerUid = "u2", p1Won = false, p1Rounds = 1, p2Rounds = 2),
                onlineMatchId = "priv_match_loss_1"
            )

            assertTrue(repo.matchmakingCalls.isEmpty())
            assertNull(vm.winnerQueueState.value)
            assertNull(vm.loserReturnHomeEvent.value)
            val lossResult = vm.privateRoomResultState.value
            assertNotNull(lossResult)
            assertFalse(lossResult!!.isWinner)
            assertFalse(lossResult.isDrawOrDispute)

            vm.dismissPrivateRoomResult()
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "FriendWolf",
                opponentAnimal = AnimalId.WOLF,
                stage = ArenaStage.ICE,
                mode = GameMode.PRIVATE_ROOM,
                summary = outcome(winnerSlot = 0, winnerUid = null, p1Won = false, p1Rounds = 1, p2Rounds = 1, finishReason = "draw"),
                onlineMatchId = "priv_match_draw_1"
            )

            assertTrue(repo.matchmakingCalls.isEmpty())
            assertNull(vm.winnerQueueState.value)
            val drawResult = vm.privateRoomResultState.value
            assertNotNull(drawResult)
            assertFalse(drawResult!!.isWinner)
            assertTrue(drawResult.isDrawOrDispute)
            assertEquals("draw", drawResult.finishReason)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `3_explicit_user_action_enters_intended_public_queue_after_private_room`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "FriendLion",
                opponentAnimal = AnimalId.LION,
                stage = ArenaStage.VOLCANO,
                mode = GameMode.PRIVATE_ROOM,
                summary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true),
                onlineMatchId = "priv_match_then_public"
            )
            assertTrue(repo.matchmakingCalls.isEmpty())
            assertNotNull(vm.privateRoomResultState.value)

            // Guarded against accidental non-public mode entry
            vm.startOnlineMatchmaking(GameMode.PRIVATE_ROOM)
            vm.startOnlineMatchmaking(GameMode.VS_AI)
            assertTrue(repo.matchmakingCalls.isEmpty())

            // Explicit Casual entry
            vm.startOnlineMatchmaking(GameMode.ONLINE_CASUAL)
            assertNull("Starting public queue clears prior private room result banner", vm.privateRoomResultState.value)
            assertEquals(listOf(GameMode.ONLINE_CASUAL to null), repo.matchmakingCalls)

            // Cancel Casual, then explicitly enter Ranked
            vm.cancelWaitingMatch()
            vm.startOnlineMatchmaking(GameMode.ONLINE_RANKED)
            assertEquals(
                listOf(GameMode.ONLINE_CASUAL to null, GameMode.ONLINE_RANKED to null),
                repo.matchmakingCalls
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `4_online_casual_behavior_remains_correct`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "CasualOpp",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.SAVANNA,
                mode = GameMode.ONLINE_CASUAL,
                summary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true),
                onlineMatchId = "casual_win_1"
            )
            assertEquals(listOf(GameMode.ONLINE_CASUAL to "casual_win_1"), repo.matchmakingCalls)
            val wq = vm.winnerQueueState.value
            assertNotNull(wq)
            assertEquals(GameMode.ONLINE_CASUAL, wq!!.mode)
            assertEquals(1, wq.streakWins)
            assertNull(vm.privateRoomResultState.value)

            // Casual loss resets streak, adds no queue call, emits return home event
            vm.cancelWaitingMatch()
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "CasualOpp2",
                opponentAnimal = AnimalId.GRIZZLY_BEAR,
                stage = ArenaStage.SAVANNA,
                mode = GameMode.ONLINE_CASUAL,
                summary = outcome(winnerSlot = 2, winnerUid = "u2", p1Won = false, p1Rounds = 0, p2Rounds = 2),
                onlineMatchId = "casual_loss_2"
            )
            assertEquals(1, repo.matchmakingCalls.size)
            assertNull(vm.winnerQueueState.value)
            assertNull(vm.privateRoomResultState.value)
            assertNotNull(vm.loserReturnHomeEvent.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `5_online_ranked_behavior_remains_correct`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "RankedOpp1",
                opponentAnimal = AnimalId.ELEPHANT,
                stage = ArenaStage.DESERT,
                mode = GameMode.ONLINE_RANKED,
                summary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true),
                onlineMatchId = "ranked_win_1"
            )
            assertEquals(listOf(GameMode.ONLINE_RANKED to "ranked_win_1"), repo.matchmakingCalls)
            val wq = vm.winnerQueueState.value
            assertNotNull(wq)
            assertEquals(GameMode.ONLINE_RANKED, wq!!.mode)
            assertEquals(1, wq.streakWins)
            assertNull(vm.privateRoomResultState.value)

            // Ranked dispute returns home without re-queuing
            vm.cancelWaitingMatch()
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "RankedOpp2",
                opponentAnimal = AnimalId.WOLF,
                stage = ArenaStage.DESERT,
                mode = GameMode.ONLINE_RANKED,
                summary = outcome(winnerSlot = 0, winnerUid = null, p1Won = false, p1Rounds = 1, p2Rounds = 1, finishReason = "disputed"),
                onlineMatchId = "ranked_dispute_2"
            )
            assertEquals(1, repo.matchmakingCalls.size)
            assertNull(vm.winnerQueueState.value)
            assertTrue(vm.loserReturnHomeEvent.value?.contains("disputed", ignoreCase = true) == true)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `6_vs_ai_and_training_behavior_remain_unchanged`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Tiger CPU",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.SAVANNA,
                mode = GameMode.VS_AI,
                summary = outcome(winnerSlot = 1, winnerUid = null, p1Won = true),
                onlineMatchId = null
            )

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Training Dummy",
                opponentAnimal = AnimalId.ELEPHANT,
                stage = ArenaStage.JUNGLE,
                mode = GameMode.TRAINING,
                summary = outcome(winnerSlot = 1, winnerUid = null, p1Won = true),
                onlineMatchId = null
            )

            assertEquals(listOf(GameMode.VS_AI, GameMode.TRAINING), repo.recordedBattles)
            assertTrue(repo.matchmakingCalls.isEmpty())
            assertNull(vm.winnerQueueState.value)
            assertNull(vm.privateRoomResultState.value)
            assertNull(vm.loserReturnHomeEvent.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `7_repeated_match_result_events_and_double_taps_do_not_create_duplicate_queue_entries`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = FakeGameRepository("u1")
            val vm = GameViewModel(repo, "u1")
            attachProfileCollector(backgroundScope, dispatcher, vm)

            // Repeated PRIVATE_ROOM match completion -> 0 matchmaking calls
            val privSummary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true)
            repeat(3) {
                vm.onBattleCompleted(
                    playerAnimal = AnimalId.LION,
                    opponentName = "FriendA",
                    opponentAnimal = AnimalId.WOLF,
                    stage = ArenaStage.SAVANNA,
                    mode = GameMode.PRIVATE_ROOM,
                    summary = privSummary,
                    onlineMatchId = "priv_repeat_1"
                )
            }
            assertTrue(repo.matchmakingCalls.isEmpty())

            // Repeated ONLINE_CASUAL winner completion -> strictly 1 matchmaking call
            val casSummary = outcome(winnerSlot = 1, winnerUid = "u1", p1Won = true)
            repeat(3) {
                vm.onBattleCompleted(
                    playerAnimal = AnimalId.LION,
                    opponentName = "CasA",
                    opponentAnimal = AnimalId.TIGER,
                    stage = ArenaStage.SAVANNA,
                    mode = GameMode.ONLINE_CASUAL,
                    summary = casSummary,
                    onlineMatchId = "cas_repeat_1"
                )
            }
            assertEquals(1, repo.matchmakingCalls.size)
            assertEquals(1, vm.winnerQueueState.value?.streakWins)

            // Double-tap startOnlineMatchmaking while request is suspended -> strictly 1 call
            vm.cancelWaitingMatch()
            val gate = CompletableDeferred<Unit>()
            repo.matchmakingGate = gate
            vm.startOnlineMatchmaking(GameMode.ONLINE_CASUAL)
            vm.startOnlineMatchmaking(GameMode.ONLINE_CASUAL)
            gate.complete(Unit)
            assertEquals(2, repo.matchmakingCalls.size) // 1 prior casual win + 1 from explicit double-tapped start
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `8_online_lobby_renders_private_room_result_card_and_supports_explicit_actions`() {
        var casualClicks = 0
        var rankedClicks = 0
        var createRoomClicks = 0
        var hubClicks = 0
        var dismissClicks = 0

        val result = PrivateRoomResultState(
            completedMatchId = "priv_ui_1",
            isWinner = true,
            isDrawOrDispute = false,
            finishReason = "ko",
            opponentName = "FriendWolf",
            p1Rounds = 2,
            p2Rounds = 1,
            coinsEarned = 90,
            xpEarned = 110
        )

        composeTestRule.setContent {
            AnimalBattleTheme {
                OnlineLobbyScreen(
                    currentUid = "u1",
                    onlinePlayersState = UiState.Success(emptyList()),
                    incomingInvites = emptyList(),
                    waitingMatch = null,
                    isBusy = false,
                    moderationStatus = ModerationStatus(),
                    privateRoomResult = result,
                    onStartRanked = { rankedClicks++ },
                    onStartCasual = { casualClicks++ },
                    onCreatePrivateRoom = { createRoomClicks++ },
                    onJoinPrivateRoom = {},
                    onSendChallenge = {},
                    onRespondInvite = { _, _ -> },
                    onCancelWaiting = {},
                    onDismissPrivateRoomResult = { dismissClicks++ },
                    onReturnHubFromPrivateResult = { hubClicks++ }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("private_room_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("private_room_result_title").assertIsDisplayed()
        composeTestRule.onNodeWithText("PRIVATE ROOM VICTORY!").assertIsDisplayed()

        // Zero auto-queues triggered on render
        assertEquals(0, casualClicks)
        assertEquals(0, rankedClicks)

        // Explicit actions
        composeTestRule.onNodeWithTag("queue_casual_button").performClick()
        assertEquals(1, casualClicks)

        composeTestRule.onNodeWithTag("queue_ranked_button").performClick()
        assertEquals(1, rankedClicks)

        composeTestRule.onNodeWithTag("private_result_new_room_button").performClick()
        assertEquals(1, dismissClicks)
        assertEquals(1, createRoomClicks)

        composeTestRule.onNodeWithTag("private_result_return_hub_button").performClick()
        assertEquals(1, hubClicks)
    }
}
