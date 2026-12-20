package com.example

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.ads.AdConfig
import com.example.ads.AdConsentManager
import com.example.ads.AdLoadState
import com.example.ads.AdMobManager
import com.example.ads.AdsSdkGateway
import com.example.ads.ConsentGateway
import com.example.ads.ConsentSnapshot
import com.example.ads.InterstitialEligibilityPolicy
import com.example.ads.InterstitialEligibilityResult
import com.example.ads.LoadedInterstitialHandle
import com.example.ads.MatchAdOutcome
import com.example.ads.NetworkStatusChecker
import com.example.ads.TcfPrivacyEvaluator
import com.example.ads.shouldShowAdaptiveBanner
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
import com.example.viewmodel.GameViewModel
import com.example.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdMobMonetizationTest {

    private class FakeConsentGateway(
        var snapshot: ConsentSnapshot = ConsentSnapshot(
            canRequestAds = true,
            privacyOptionsRequired = true,
            nonPersonalizedAdsOnly = false
        ),
        var updateOverride: ConsentSnapshot? = null
    ) : ConsentGateway {
        var updateCalls = 0
        var privacyFormCalls = 0

        override fun currentSnapshot(context: Context): ConsentSnapshot = snapshot

        override fun requestConsentInfoUpdate(activity: Activity, onComplete: (ConsentSnapshot) -> Unit) {
            updateCalls += 1
            val result = updateOverride ?: snapshot
            snapshot = result
            onComplete(result)
        }

        override fun showPrivacyOptionsForm(activity: Activity, onComplete: (ConsentSnapshot) -> Unit) {
            privacyFormCalls += 1
            val result = updateOverride ?: snapshot
            snapshot = result
            onComplete(result)
        }
    }

    private class FakeNetworkChecker(var online: Boolean = true) : NetworkStatusChecker {
        override fun isOnline(context: Context): Boolean = online
    }

    private class FakeInterstitialHandle(
        private val failToShowMessage: String? = null
    ) : LoadedInterstitialHandle {
        var showCalls = 0
        override fun show(
            activity: Activity,
            onDismissed: () -> Unit,
            onFailedToShow: (String) -> Unit
        ) {
            showCalls += 1
            if (failToShowMessage != null) {
                onFailedToShow(failToShowMessage)
            } else {
                onDismissed()
            }
        }
    }

    private class FakeAdsSdkGateway(
        var nextHandle: LoadedInterstitialHandle? = FakeInterstitialHandle(),
        var failLoadMessage: String? = null
    ) : AdsSdkGateway {
        var initCalls = 0
        var loadCalls = 0
        var lastNonPersonalizedFlag: Boolean? = null
        var lastAdUnitId: String? = null

        override fun initialize(context: Context, onComplete: () -> Unit) {
            initCalls += 1
            onComplete()
        }

        override fun loadInterstitial(
            context: Context,
            adUnitId: String,
            nonPersonalizedOnly: Boolean,
            onLoaded: (LoadedInterstitialHandle) -> Unit,
            onFailed: (String) -> Unit
        ) {
            loadCalls += 1
            lastAdUnitId = adUnitId
            lastNonPersonalizedFlag = nonPersonalizedOnly
            val failMsg = failLoadMessage
            if (failMsg != null) {
                onFailed(failMsg)
            } else {
                onLoaded(nextHandle ?: FakeInterstitialHandle())
            }
        }
    }

    private class MinimalFakeRepo(
        private val profile: UserProfile = UserProfile(userId = "uid_loser", displayName = "Tester")
    ) : GameRepositoryContract {
        private val profileFlow = MutableStateFlow<UserProfile?>(profile)
        var recordedOfflineBattles = 0

        override fun observeUserProfile(userId: String): Flow<UserProfile?> = profileFlow
        override fun observeOnlinePlayers(): Flow<List<PresenceEntry>> = flowOf(emptyList())
        override fun observeIncomingInvites(userId: String): Flow<List<ChallengeInvite>> = flowOf(emptyList())
        override fun observeLeaderboard(): Flow<List<LeaderboardEntry>> = flowOf(emptyList())
        override fun observeBattleHistory(userId: String): Flow<List<BattleRecord>> = flowOf(emptyList())
        override fun observeMatch(matchId: String): Flow<OnlineMatch?> = flowOf(null)
        override suspend fun ensureUserProfile(defaultDisplayName: String?) = Result.success(profile)
        override suspend fun getModerationStatus() = Result.success(ModerationStatus())
        override suspend fun getActiveMatch() = Result.success(ActiveMatchCheckResult(active = false))
        override suspend fun acquireMatchSessionEpoch(matchId: String): Result<AcquiredSessionEpoch> =
            Result.success(AcquiredSessionEpoch(resumed = false))
        override suspend fun selectAnimal(profile: UserProfile, animalId: AnimalId) = Result.success(Unit)
        override suspend fun unlockAnimal(profile: UserProfile, animalId: AnimalId) = Result.success(Unit)
        override suspend fun upgradeAnimalStat(profile: UserProfile, animalId: AnimalId, statKey: String) = Result.success(Unit)
        override suspend fun findOrCreateMatchmaking(profile: UserProfile, mode: GameMode, stage: ArenaStage, excludeMatchId: String?) =
            Result.failure<Pair<OnlineMatch, Boolean>>(IllegalStateException("unused"))
        override suspend fun createPrivateRoom(profile: UserProfile, stage: ArenaStage, invitedUid: String?) =
            Result.failure<OnlineMatch>(IllegalStateException("unused"))
        override suspend fun joinPrivateRoom(profile: UserProfile, rawCode: String) =
            Result.failure<OnlineMatch>(IllegalStateException("unused"))
        override suspend fun sendChallengeInvite(profile: UserProfile, target: PresenceEntry, stage: ArenaStage) =
            Result.failure<OnlineMatch>(IllegalStateException("unused"))
        override suspend fun respondToInvite(invite: ChallengeInvite, profile: UserProfile, accept: Boolean) =
            Result.success<OnlineMatch?>(null)
        override suspend fun abandonWaitingMatch(matchId: String, profile: UserProfile) = Result.success(Unit)
        override suspend fun syncPresence(profile: UserProfile, status: String, currentMatchId: String?): Result<Unit> = Result.success(Unit)
        override suspend fun deleteUserAccount(confirmationPhrase: String): Result<AccountDeletionResult> =
            Result.success(AccountDeletionResult(deleted = true, battlesDeleted = 0L, authUserDeleted = true))
        override suspend fun recordCompletedBattle(
            profile: UserProfile,
            playerAnimal: AnimalId,
            opponentName: String,
            opponentAnimal: AnimalId,
            stage: ArenaStage,
            mode: GameMode,
            summary: MatchOutcomeSummary
        ): Result<Unit> {
            recordedOfflineBattles += 1
            return Result.success(Unit)
        }
    }

    @Test
    fun `manifest configures verified AdMob App ID while debug tests strictly use Google test ad units and minimal permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        val appId = appInfo.metaData.getString("com.google.android.gms.ads.APPLICATION_ID")
        val runtimeConfig = AdConfig.fromBuildConfig()

        // Actual owner-authorized AdMob identifiers are configured for the app / release build.
        assertEquals(AdConfig.VERIFIED_APP_ID, appId)
        assertEquals(AdConfig.VERIFIED_APP_ID, runtimeConfig.appId)
        assertEquals(AdConfig.VERIFIED_PUBLISHER_ID, runtimeConfig.publisherId)
        assertEquals(AdConfig.VERIFIED_BANNER_AD_UNIT_ID, BuildConfig.ADMOB_PROD_BANNER_AD_UNIT_ID)
        assertEquals(AdConfig.VERIFIED_INTERSTITIAL_AD_UNIT_ID, BuildConfig.ADMOB_PROD_INTERSTITIAL_AD_UNIT_ID)

        // Debug & automated test runs MUST strictly use Google's official test ad unit IDs.
        assertTrue(runtimeConfig.isTestMode)
        assertEquals(AdConfig.OFFICIAL_TEST_BANNER_AD_UNIT_ID, runtimeConfig.bannerAdUnitId)
        assertEquals(AdConfig.OFFICIAL_TEST_INTERSTITIAL_AD_UNIT_ID, runtimeConfig.interstitialAdUnitId)

        assertEquals(true, appInfo.metaData.getBoolean("com.google.android.gms.ads.flag.OPTIMIZE_INITIALIZATION"))
        assertEquals(true, appInfo.metaData.getBoolean("com.google.android.gms.ads.flag.OPTIMIZE_AD_LOADING"))

        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains(android.Manifest.permission.INTERNET))
        assertTrue(perms.contains(android.Manifest.permission.ACCESS_NETWORK_STATE))
        assertFalse(perms.contains(android.Manifest.permission.ACCESS_FINE_LOCATION))
        assertFalse(perms.contains(android.Manifest.permission.ACCESS_COARSE_LOCATION))
        assertFalse(perms.contains(android.Manifest.permission.READ_EXTERNAL_STORAGE))
        assertFalse(perms.contains(android.Manifest.permission.READ_PHONE_STATE))
    }

    @Test
    fun `banner visibility policy strictly hides banner in battle, offline, on error, and without consent`() {
        assertTrue(
            shouldShowAdaptiveBanner(
                inBattleRoute = false,
                isSdkReady = true,
                canRequestAds = true,
                isOnline = true,
                loadFailed = false
            )
        )
        assertFalse(
            shouldShowAdaptiveBanner(
                inBattleRoute = true,
                isSdkReady = true,
                canRequestAds = true,
                isOnline = true,
                loadFailed = false
            )
        )
        assertFalse(
            shouldShowAdaptiveBanner(
                inBattleRoute = false,
                isSdkReady = true,
                canRequestAds = false,
                isOnline = true,
                loadFailed = false
            )
        )
        assertFalse(
            shouldShowAdaptiveBanner(
                inBattleRoute = false,
                isSdkReady = true,
                canRequestAds = true,
                isOnline = false,
                loadFailed = false
            )
        )
        assertFalse(
            shouldShowAdaptiveBanner(
                inBattleRoute = false,
                isSdkReady = true,
                canRequestAds = true,
                isOnline = true,
                loadFailed = true
            )
        )
    }

    @Test
    fun `interstitial eligibility enforces loser-only, non-gameplay, no-duplicate, consent, and offline rules`() {
        val policy = InterstitialEligibilityPolicy()
        val baseLoss = MatchAdOutcome(
            matchId = "match_001",
            mode = GameMode.ONLINE_RANKED,
            isMatchCompleted = true,
            isWinner = false,
            isDrawOrDispute = false,
            isInActiveGameplay = false
        )

        // Loser eligible when completed, outside gameplay, consented, online, and ad loaded
        assertEquals(
            InterstitialEligibilityResult.ELIGIBLE,
            policy.evaluate(baseLoss, hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        // Winner strictly excluded
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_WINNER,
            policy.evaluate(baseLoss.copy(isWinner = true), hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        // Draw / Dispute excluded
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_DRAW_OR_DISPUTE,
            policy.evaluate(baseLoss.copy(isDrawOrDispute = true), hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        // Active gameplay / incomplete match excluded
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_NOT_COMPLETED,
            policy.evaluate(baseLoss.copy(isMatchCompleted = false), hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_ACTIVE_GAMEPLAY,
            policy.evaluate(baseLoss.copy(isInActiveGameplay = true), hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        // Training excluded
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_TRAINING_MODE,
            policy.evaluate(baseLoss.copy(mode = GameMode.TRAINING), hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
        // Missing consent, offline, or unavailable ad skip non-blockingly
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_NO_CONSENT,
            policy.evaluate(baseLoss, hasConsentToRequestAds = false, isNetworkAvailable = true, isAdLoaded = true)
        )
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_OFFLINE,
            policy.evaluate(baseLoss, hasConsentToRequestAds = true, isNetworkAvailable = false, isAdLoaded = true)
        )
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_AD_UNAVAILABLE,
            policy.evaluate(baseLoss, hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = false)
        )
        // Duplicate prevention
        policy.markMatchShown("match_001")
        assertEquals(
            InterstitialEligibilityResult.SKIPPED_DUPLICATE_MATCH,
            policy.evaluate(baseLoss, hasConsentToRequestAds = true, isNetworkAvailable = true, isAdLoaded = true)
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `AdMobManager handles consent, non-personalized flag, interstitial load failure, show, winner exclusion, duplicate prevention, and offline state`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)

        val consentGateway = FakeConsentGateway()
        val consentManager = AdConsentManager(context, consentGateway)
        val adsGateway = FakeAdsSdkGateway()
        val networkChecker = FakeNetworkChecker(online = true)
        var nowMs = 1_000L

        val manager = AdMobManager(
            context = context,
            config = AdConfig.testDefault(),
            consentManager = consentManager,
            sdkGateway = adsGateway,
            networkChecker = networkChecker,
            ioDispatcher = dispatcher,
            clockMs = { nowMs },
            minReloadCooldownMs = 10_000L
        )

        // 1. Offline consent refresh initializes SDK? Yes when cached consent permits, but preload sets OFFLINE without crashing.
        networkChecker.online = false
        manager.refreshConsentAndInitialize(activity)
        assertEquals(1, consentGateway.updateCalls)
        assertEquals(1, adsGateway.initCalls)
        assertEquals(AdLoadState.OFFLINE, manager.interstitialState.value)

        // 2. Load failure handled gracefully and throttled until cooldown elapses
        networkChecker.online = true
        adsGateway.failLoadMessage = "No fill"
        manager.preloadInterstitial(force = true)
        assertEquals(AdLoadState.FAILED, manager.interstitialState.value)
        assertEquals("No fill", manager.lastInterstitialError.value)
        val loadsAfterFail = adsGateway.loadCalls
        nowMs += 2_000L
        manager.preloadInterstitial(force = false)
        assertEquals(loadsAfterFail, adsGateway.loadCalls) // throttled

        // 3. Reload after cooldown succeeds and passes non-personalized flag from consent
        nowMs += 15_000L
        adsGateway.failLoadMessage = null
        val handle1 = FakeInterstitialHandle()
        adsGateway.nextHandle = handle1
        consentGateway.updateOverride = ConsentSnapshot(
            canRequestAds = true,
            privacyOptionsRequired = true,
            nonPersonalizedAdsOnly = true
        )
        manager.showPrivacyOptions(activity)
        assertEquals(1, consentGateway.privacyFormCalls)
        assertEquals(true, adsGateway.lastNonPersonalizedFlag)
        assertEquals(AdLoadState.LOADED, manager.interstitialState.value)

        // 4. Winner NEVER receives interstitial and does NOT consume preloaded ad
        var winnerCallback: InterstitialEligibilityResult? = null
        manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_win", GameMode.ONLINE_CASUAL, true, isWinner = true, isDrawOrDispute = false, isInActiveGameplay = false)
        ) { winnerCallback = it }
        assertEquals(InterstitialEligibilityResult.SKIPPED_WINNER, winnerCallback)
        assertEquals(0, handle1.showCalls)

        // 5. Active gameplay blocks interstitial
        manager.setActiveGameplay(true)
        val blockedResult = manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_loss_active", GameMode.VS_AI, true, isWinner = false, isDrawOrDispute = false, isInActiveGameplay = false)
        )
        assertEquals(InterstitialEligibilityResult.SKIPPED_ACTIVE_GAMEPLAY, blockedResult)
        assertEquals(0, handle1.showCalls)

        // 6. Loser outside gameplay receives interstitial exactly once and triggers reload
        manager.setActiveGameplay(false)
        val handle2 = FakeInterstitialHandle()
        adsGateway.nextHandle = handle2
        var loserFinished = 0
        val showResult = manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_loss_1", GameMode.ONLINE_RANKED, true, isWinner = false, isDrawOrDispute = false, isInActiveGameplay = false)
        ) { loserFinished += 1 }
        assertEquals(InterstitialEligibilityResult.ELIGIBLE, showResult)
        assertEquals(1, handle1.showCalls)
        assertEquals(1, loserFinished)
        assertTrue(manager.hasShownInterstitialForMatch("m_loss_1"))

        // 7. Re-calling with same matchId is prevented as duplicate
        val dupResult = manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_loss_1", GameMode.ONLINE_RANKED, true, isWinner = false, isDrawOrDispute = false, isInActiveGameplay = false)
        )
        assertEquals(InterstitialEligibilityResult.SKIPPED_DUPLICATE_MATCH, dupResult)
        assertEquals(0, handle2.showCalls)

        // 8. Banner state updates propagate cleanly
        manager.onBannerLoadStateChanged(AdLoadState.LOADED)
        assertEquals(AdLoadState.LOADED, manager.bannerState.value)
        manager.onBannerLoadStateChanged(AdLoadState.FAILED)
        assertEquals(AdLoadState.FAILED, manager.bannerState.value)

        // 9. Show failure invokes callback non-blockingly once, records error, and honors reload cooldown
        adsGateway.nextHandle = FakeInterstitialHandle(failToShowMessage = "Display error")
        // m_loss_2 consumes handle2 and triggers reload of the failing handle
        val preFailOutcome = manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_loss_2", GameMode.PRIVATE_ROOM, true, isWinner = false, isDrawOrDispute = false, isInActiveGameplay = false)
        )
        assertEquals(InterstitialEligibilityResult.ELIGIBLE, preFailOutcome)
        assertEquals(1, handle2.showCalls)

        var showFailResult: InterstitialEligibilityResult? = null
        val failOutcome = manager.maybeShowLoserInterstitial(
            activity = activity,
            outcome = MatchAdOutcome("m_loss_3", GameMode.PRIVATE_ROOM, true, isWinner = false, isDrawOrDispute = false, isInActiveGameplay = false)
        ) { showFailResult = it }
        assertEquals(InterstitialEligibilityResult.ELIGIBLE, failOutcome)
        assertEquals(InterstitialEligibilityResult.ELIGIBLE, showFailResult)
        assertEquals(AdLoadState.FAILED, manager.interstitialState.value)
        assertEquals("Display error", manager.lastInterstitialError.value)
    }

    @Test
    fun `TCF privacy evaluator enforces non-personalized ads when personalization consent is missing or RDP active`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("tcf_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertFalse(TcfPrivacyEvaluator.shouldRequestNonPersonalizedAds(prefs))

        // Full consent for Purposes 1,2,3,4
        prefs.edit()
            .putString(TcfPrivacyEvaluator.KEY_TC_STRING, "CP_SAMPLE")
            .putString(TcfPrivacyEvaluator.KEY_PURPOSE_CONSENTS, "1111")
            .commit()
        assertFalse(TcfPrivacyEvaluator.shouldRequestNonPersonalizedAds(prefs))

        // Missing Purpose 3/4 -> must request NPA
        prefs.edit().putString(TcfPrivacyEvaluator.KEY_PURPOSE_CONSENTS, "1100").commit()
        assertTrue(TcfPrivacyEvaluator.shouldRequestNonPersonalizedAds(prefs))

        // Restricted Data Processing active -> must request NPA
        prefs.edit()
            .putString(TcfPrivacyEvaluator.KEY_PURPOSE_CONSENTS, "1111")
            .putInt(TcfPrivacyEvaluator.KEY_RESTRICTED_DATA_PROCESSING, 1)
            .commit()
        assertTrue(TcfPrivacyEvaluator.shouldRequestNonPersonalizedAds(prefs))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `GameViewModel emits pending loser interstitial strictly for defeats and never for wins draws or training`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val repo = MinimalFakeRepo()
            val vm = GameViewModel(repo, "uid_loser")
            // Collect profileState eagerly so UiState.Success is available inside onBattleCompleted
            val job = backgroundScope.launch(dispatcher) { vm.profileState.collect {} }
            assertTrue(vm.profileState.value is UiState.Success)

            // 1. Public Ranked WIN -> NO interstitial event
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Foe",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.SAVANNA,
                mode = GameMode.ONLINE_RANKED,
                summary = MatchOutcomeSummary(1, true, 2, 0, 3, 400, 190, 95, 28, "ko", "uid_loser"),
                onlineMatchId = "ranked_win_1"
            )
            assertNull(vm.pendingLoserInterstitial.value)

            // 2. Public Ranked LOSS -> emits pending loser event with exact matchId
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Champ",
                opponentAnimal = AnimalId.ELEPHANT,
                stage = ArenaStage.VOLCANO,
                mode = GameMode.ONLINE_RANKED,
                summary = MatchOutcomeSummary(2, false, 1, 2, 2, 300, 65, 40, -18, "ko", "uid_winner"),
                onlineMatchId = "ranked_loss_1"
            )
            val rankedLossEvent = vm.consumePendingLoserInterstitial()
            assertNotNull(rankedLossEvent)
            assertEquals("ranked_loss_1", rankedLossEvent?.matchId)
            assertEquals(GameMode.ONLINE_RANKED, rankedLossEvent?.mode)
            assertNull(vm.consumePendingLoserInterstitial())

            // 3. Draw -> NO interstitial event
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Peer",
                opponentAnimal = AnimalId.WOLF,
                stage = ArenaStage.ICE,
                mode = GameMode.ONLINE_CASUAL,
                summary = MatchOutcomeSummary(0, false, 1, 1, 1, 250, 85, 65, 0, "draw", null),
                onlineMatchId = "casual_draw_1"
            )
            assertNull(vm.pendingLoserInterstitial.value)

            // 4. Private Room WIN -> NO interstitial; Private Room LOSS -> emits event
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Friend",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.DESERT,
                mode = GameMode.PRIVATE_ROOM,
                summary = MatchOutcomeSummary(1, true, 2, 1, 3, 500, 120, 95, 0, "ko", "uid_loser"),
                onlineMatchId = "priv_win_1"
            )
            assertNull(vm.pendingLoserInterstitial.value)

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Friend",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.DESERT,
                mode = GameMode.PRIVATE_ROOM,
                summary = MatchOutcomeSummary(2, false, 0, 2, 1, 200, 45, 40, 0, "ko", "uid_friend"),
                onlineMatchId = "priv_loss_1"
            )
            assertEquals("priv_loss_1", vm.consumePendingLoserInterstitial()?.matchId)

            // 5. Offline VS_AI LOSS -> emits event; TRAINING -> never
            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Tiger CPU",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.JUNGLE,
                mode = GameMode.VS_AI,
                summary = MatchOutcomeSummary(2, false, 0, 2, 2, 310, 35, 40, 0, "ko")
            )
            val offlineLoss = vm.consumePendingLoserInterstitial()
            assertNotNull(offlineLoss)
            assertTrue(offlineLoss!!.matchId.startsWith("vs_ai_"))

            vm.onBattleCompleted(
                playerAnimal = AnimalId.LION,
                opponentName = "Dummy",
                opponentAnimal = AnimalId.TIGER,
                stage = ArenaStage.JUNGLE,
                mode = GameMode.TRAINING,
                summary = MatchOutcomeSummary(2, false, 0, 2, 0, 0, 0, 0, 0, "ko")
            )
            assertNull(vm.pendingLoserInterstitial.value)

            job.cancel()
        } finally {
            Dispatchers.resetMain()
        }
    }
}
