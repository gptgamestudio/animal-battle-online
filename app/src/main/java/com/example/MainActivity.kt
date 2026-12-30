package com.example

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ads.AdMobManager
import com.example.ads.AnchoredAdaptiveBannerBar
import com.example.ads.MatchAdOutcome
import com.example.data.GameRepository
import com.example.data.OwnerAccess
import com.example.data.findActivity
import com.example.data.reauthenticateGoogleForDeletion
import com.example.data.signOutFromFirebase
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.ui.AuthScreen
import com.example.ui.FighterSelectScreen
import com.example.ui.HomeHubScreen
import com.example.ui.LeaderboardAndProfileScreen
import com.example.ui.OnlineLobbyScreen
import com.example.ui.WinnerWaitingNextOpponentScreen
import com.example.ui.arena.BattleScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.viewmodel.BattleViewModel
import com.example.viewmodel.GameViewModel
import com.example.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

const val ROUTE_HUB = "hub"
const val ROUTE_FIGHTERS = "fighters"
const val ROUTE_LOBBY = "lobby"
const val ROUTE_WINNER_QUEUE = "winner_queue"
const val ROUTE_LOSER_COUNTDOWN = "loser_countdown"
const val ROUTE_RANKS = "ranks"
const val ROUTE_BATTLE = "battle"

fun orientationForRoute(route: String?, isAuthenticated: Boolean): Int {
    if (!isAuthenticated) return ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    return if (route == ROUTE_BATTLE) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
}

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val tag: String
)

class MainActivity : ComponentActivity() {
    private lateinit var adMobManager: AdMobManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        installAppCheckSafely()
        adMobManager = AdMobManager.getInstance(applicationContext)
        adMobManager.consentManager.refreshCachedState()
        setContent {
            AnimalBattleTheme {
                AppRoot(adMobManager = adMobManager)
            }
        }
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                adMobManager.refreshConsentAndInitialize(this)
            }
        }
    }

    override fun onDestroy() {
        if (::adMobManager.isInitialized) {
            adMobManager.setActiveGameplay(false)
        }
        super.onDestroy()
    }

    private fun installAppCheckSafely() {
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            if (FirebaseApp.getApps(this).isEmpty()) return
            val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val appCheck = FirebaseAppCheck.getInstance()
            val factory = if (isDebuggable) {
                DebugAppCheckProviderFactory.getInstance()
            } else {
                PlayIntegrityAppCheckProviderFactory.getInstance()
            }
            appCheck.installAppCheckProviderFactory(factory)
        } catch (_: Throwable) {
            // Safe fallback in environments without Google Play Services / Robolectric
        }
    }
}

@Composable
fun AppRoot(adMobManager: AdMobManager = AdMobManager.getInstance(LocalContext.current.applicationContext)) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    val context = LocalContext.current
    if (user == null) {
        LaunchedEffect(Unit) {
            adMobManager.setActiveGameplay(false)
            context.findActivity()?.requestedOrientation = orientationForRoute(null, false)
        }
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AnimalBattleAppShell(
                currentUserId = user.uid,
                displayName = user.displayName,
                adMobManager = adMobManager
            )
        }
    }
}

@Composable
private fun AnimalBattleAppShell(
    currentUserId: String,
    displayName: String?,
    adMobManager: AdMobManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val gameViewModel: GameViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                GameViewModel(GameRepository(app), currentUserId)
            }
        }
    )

    val battleViewModel: BattleViewModel = viewModel(
        key = "battle_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                BattleViewModel(GameRepository(app))
            }
        }
    )

    LaunchedEffect(currentUserId) {
        gameViewModel.ensureProfileInitialized(displayName)
    }

    val profileState by gameViewModel.profileState.collectAsStateWithLifecycle()
    val onlinePlayersState by gameViewModel.onlinePlayersState.collectAsStateWithLifecycle()
    val incomingInvitesState by gameViewModel.incomingInvitesState.collectAsStateWithLifecycle()
    val leaderboardState by gameViewModel.leaderboardState.collectAsStateWithLifecycle()
    val battleHistoryState by gameViewModel.battleHistoryState.collectAsStateWithLifecycle()

    val appConfig by gameViewModel.appConfig.collectAsStateWithLifecycle()
    val autoArenaEnabled by gameViewModel.autoArenaEnabled.collectAsStateWithLifecycle()
    val selectedStage by gameViewModel.selectedStage.collectAsStateWithLifecycle()
    val isOwnerAdmin = remember(currentUserId) {
        OwnerAccess.isAuthorizedOwner(Firebase.auth.currentUser)
    }
    val selectedDifficulty by gameViewModel.selectedDifficulty.collectAsStateWithLifecycle()
    val inspectedAnimal by gameViewModel.inspectedAnimal.collectAsStateWithLifecycle()
    val waitingMatch by gameViewModel.waitingMatch.collectAsStateWithLifecycle()
    val activeOnlineMatch by gameViewModel.activeOnlineMatch.collectAsStateWithLifecycle()
    val resumedSession by gameViewModel.resumedSession.collectAsStateWithLifecycle()
    val moderationStatus by gameViewModel.moderationStatus.collectAsStateWithLifecycle()
    val isDeletingAccount by gameViewModel.isDeletingAccount.collectAsStateWithLifecycle()
    val needsDeleteReauth by gameViewModel.needsDeleteReauth.collectAsStateWithLifecycle()
    val winnerQueueState by gameViewModel.winnerQueueState.collectAsStateWithLifecycle()
    val privateRoomResult by gameViewModel.privateRoomResultState.collectAsStateWithLifecycle()
    val loserReturnHomeEvent by gameViewModel.loserReturnHomeEvent.collectAsStateWithLifecycle()
    val adConsentState by adMobManager.consentState.collectAsStateWithLifecycle()
    val battleOutcome by battleViewModel.outcomeSummary.collectAsStateWithLifecycle()
    val statusBanner by gameViewModel.statusBanner.collectAsStateWithLifecycle()
    val isBusy by gameViewModel.isBusy.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_HUB
    val snackbarHostState = remember { SnackbarHostState() }
    val deletePhrase = stringResource(R.string.abo_delete_account_confirm_word)
    val privacyUpdatedMsg = stringResource(R.string.abo_ads_privacy_updated)
    val privacyUnavailableMsg = stringResource(R.string.abo_ads_privacy_unavailable)

    // Strictly flag active gameplay so interstitials can never fire during countdowns, rounds, or combat.
    LaunchedEffect(currentRoute, battleOutcome) {
        adMobManager.setActiveGameplay(currentRoute == ROUTE_BATTLE && battleOutcome == null)
    }

    // Enforce Portrait for Hub/Matchmaking/Waiting and Landscape for 1v1 Battle Arena
    val desiredOrientation = orientationForRoute(currentRoute, isAuthenticated = true)
    LaunchedEffect(desiredOrientation) {
        val activity = context.findActivity()
        if (activity != null && activity.requestedOrientation != desiredOrientation) {
            activity.requestedOrientation = desiredOrientation
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            gameViewModel.clearBanner()
        }
    }

    // Automatically route confirmed Best-of-3 Public Match Winner into Portrait Waiting-for-Next-Opponent Queue
    LaunchedEffect(winnerQueueState?.completedMatchId) {
        winnerQueueState ?: return@LaunchedEffect
        battleViewModel.stopBattle()
        navController.navigate(ROUTE_WINNER_QUEUE) {
            popUpTo(ROUTE_HUB) { inclusive = false }
            launchSingleTop = true
        }
    }

    // Route Private Room finishers (winner, loser, draw, or dispute) to Online/Private Lobby without public auto-queue
    LaunchedEffect(privateRoomResult?.completedMatchId) {
        val result = privateRoomResult ?: return@LaunchedEffect
        battleViewModel.stopBattle()
        adMobManager.setActiveGameplay(false)
        navController.navigate(ROUTE_LOBBY) {
            popUpTo(ROUTE_HUB) { inclusive = false }
            launchSingleTop = true
        }
        val pendingAd = gameViewModel.consumePendingLoserInterstitial()
        if (!result.isWinner && !result.isDrawOrDispute && pendingAd != null) {
            adMobManager.maybeShowLoserInterstitial(
                activity = context.findActivity(),
                outcome = MatchAdOutcome(
                    matchId = pendingAd.matchId,
                    mode = pendingAd.mode,
                    isMatchCompleted = true,
                    isWinner = false,
                    isDrawOrDispute = false,
                    isInActiveGameplay = false
                )
            )
        }
    }

    // Automatically route confirmed Public Match Loser (or Draw/Dispute) back to Portrait;
    // confirmed losers watch the loser-only interstitial (if eligible) then enter the 5-4-3-2-1
    // "Wait for Another Challenger" countdown which auto-launches an AI fighter if none joins.
    LaunchedEffect(loserReturnHomeEvent) {
        val msg = loserReturnHomeEvent ?: return@LaunchedEffect
        battleViewModel.stopBattle()
        adMobManager.setActiveGameplay(false)
        val pendingAd = gameViewModel.consumePendingLoserInterstitial()
        if (pendingAd != null) {
            navController.navigate(ROUTE_HUB) {
                popUpTo(ROUTE_HUB) { inclusive = false }
                launchSingleTop = true
            }
            snackbarHostState.showSnackbar(msg)
            gameViewModel.consumeLoserReturnHomeEvent()
            adMobManager.maybeShowLoserInterstitial(
                activity = context.findActivity(),
                outcome = MatchAdOutcome(
                    matchId = pendingAd.matchId,
                    mode = pendingAd.mode,
                    isMatchCompleted = true,
                    isWinner = false,
                    isDrawOrDispute = false,
                    isInActiveGameplay = false
                )
            ) {
                navController.navigate(ROUTE_LOSER_COUNTDOWN) {
                    launchSingleTop = true
                }
            }
        } else {
            navController.navigate(ROUTE_HUB) {
                popUpTo(ROUTE_HUB) { inclusive = false }
                launchSingleTop = true
            }
            snackbarHostState.showSnackbar(msg)
            gameViewModel.consumeLoserReturnHomeEvent()
        }
    }

    // Resume interrupted active online match via server epoch + minSeq
    LaunchedEffect(resumedSession?.match?.id, resumedSession?.epoch) {
        val session = resumedSession ?: return@LaunchedEffect
        val match = session.match
        val mode = when (match.mode) {
            "ranked" -> GameMode.ONLINE_RANKED
            "private" -> GameMode.PRIVATE_ROOM
            else -> GameMode.ONLINE_CASUAL
        }
        val stage = ArenaStage.fromWire(match.stage)
        val p1Animal = AnimalId.fromWire(match.player1Animal)
        val p2Animal = AnimalId.fromWire(match.player2Animal)
        val amP1 = match.player1Uid == currentUserId
        val myAnimal = if (amP1) p1Animal else p2Animal
        val oppName = if (amP1) (match.player2Name ?: "Challenger") else match.player1Name
        val oppAnimal = if (amP1) p2Animal else p1Animal

        battleViewModel.resumeOnlineBattle(
            match = match,
            myUid = currentUserId,
            epoch = session.epoch,
            minSeq = session.minSeq,
            serverNowMs = session.serverNowMs,
            onMatchFinished = { summary ->
                gameViewModel.onBattleCompleted(
                    playerAnimal = myAnimal,
                    opponentName = oppName,
                    opponentAnimal = oppAnimal,
                    stage = stage,
                    mode = mode,
                    summary = summary,
                    onlineMatchId = match.id
                )
            }
        )
        navController.navigate(ROUTE_BATTLE) {
            launchSingleTop = true
        }
    }

    // Automatically switch to Landscape & launch 1v1 Battle Arena when Firebase confirms 2 connected players
    LaunchedEffect(activeOnlineMatch?.id) {
        val match = activeOnlineMatch ?: return@LaunchedEffect
        val validTwoPlayerMatch = match.status == "active" &&
            !match.player2Uid.isNullOrBlank() &&
            match.memberUids.size == 2 &&
            match.player1Uid != match.player2Uid
        if (!validTwoPlayerMatch) return@LaunchedEffect

        val mode = when (match.mode) {
            "ranked" -> GameMode.ONLINE_RANKED
            "private" -> GameMode.PRIVATE_ROOM
            else -> GameMode.ONLINE_CASUAL
        }
        val stage = ArenaStage.fromWire(match.stage)
        val p1Animal = AnimalId.fromWire(match.player1Animal)
        val p2Animal = AnimalId.fromWire(match.player2Animal)
        val amP1 = match.player1Uid == currentUserId
        val myAnimal = if (amP1) p1Animal else p2Animal
        val oppName = if (amP1) (match.player2Name ?: "Challenger") else match.player1Name
        val oppAnimal = if (amP1) p2Animal else p1Animal

        battleViewModel.startOnlineBattle(
            match = match,
            myUid = currentUserId,
            onMatchFinished = { summary ->
                gameViewModel.onBattleCompleted(
                    playerAnimal = myAnimal,
                    opponentName = oppName,
                    opponentAnimal = oppAnimal,
                    stage = stage,
                    mode = mode,
                    summary = summary,
                    onlineMatchId = match.id
                )
            }
        )
        navController.navigate(ROUTE_BATTLE) {
            launchSingleTop = true
        }
    }

    val tabs = listOf(
        NavTab(ROUTE_HUB, "Hub", Icons.Default.Home, "nav_hub"),
        NavTab(ROUTE_FIGHTERS, "Fighters", Icons.Default.Pets, "nav_fighters"),
        NavTab(ROUTE_LOBBY, "Online", Icons.Default.Public, "nav_lobby"),
        NavTab(ROUTE_RANKS, "Ranks", Icons.Default.EmojiEvents, "nav_ranks")
    )

    val launchOfflineBattle: (GameMode) -> Unit = { mode ->
        val profile = (profileState as? UiState.Success)?.data
        if (profile != null) {
            gameViewModel.setMode(mode)
            val p1Animal = AnimalId.fromWire(profile.selectedAnimal)
            val p1Stats = profile.computedStatsFor(p1Animal)
            val cpuAnimal = gameViewModel.pickRandomCpuAnimal(p1Animal)
            gameViewModel.setCpuAnimal(cpuAnimal)
            val chosenStage = gameViewModel.resolveBattleStage(p1Animal, cpuAnimal)
            val cpuStats = FighterComputedStats(AnimalCatalog.byId(cpuAnimal), AnimalUpgradeLevels())
            val oppName = if (mode == GameMode.TRAINING) "Training Dummy" else "${cpuAnimal.displayName} CPU"

            battleViewModel.startOfflineBattle(
                mode = mode,
                stage = chosenStage,
                p1Name = profile.displayName,
                p1Stats = p1Stats,
                p2Name = oppName,
                p2Stats = cpuStats,
                aiDifficulty = selectedDifficulty,
                onMatchFinished = { summary ->
                    gameViewModel.onBattleCompleted(
                        playerAnimal = p1Animal,
                        opponentName = oppName,
                        opponentAnimal = cpuAnimal,
                        stage = chosenStage,
                        mode = mode,
                        summary = summary
                    )
                }
            )
            navController.navigate(ROUTE_BATTLE) {
                launchSingleTop = true
            }
        }
    }

    val performPostDeleteSignOut: () -> Unit = {
        signOutFromFirebase(
            credentialManager = credentialManager,
            scope = scope,
            onBeforeSignOut = {}
        )
    }

    val inBattleRoute = currentRoute == ROUTE_BATTLE

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 680.dp && !inBattleRoute

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = if (inBattleRoute) WindowInsets(0, 0, 0, 0) else WindowInsets.systemBars,
            bottomBar = {
                if (!inBattleRoute && !useRail) {
                    Column(
                        modifier = Modifier
                            .background(CharcoalPanel)
                            .navigationBarsPadding()
                            .testTag("home_bottom_nav_container")
                    ) {
                        NavigationBar(
                            containerColor = CharcoalPanel,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentRoute == tab.route,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(ROUTE_HUB) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, maxLines = 1) },
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                        // Anchored adaptive banner placed safely below NavigationBar and never inside ROUTE_BATTLE
                        AnchoredAdaptiveBannerBar(
                            adMobManager = adMobManager,
                            inBattleRoute = false
                        )
                    }
                } else if (!inBattleRoute && useRail) {
                    AnchoredAdaptiveBannerBar(
                        adMobManager = adMobManager,
                        inBattleRoute = false,
                        modifier = Modifier
                            .background(CharcoalPanel)
                            .navigationBarsPadding()
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = CharcoalPanel) {
                        tabs.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(ROUTE_HUB) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                when (val profState = profileState) {
                    is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ArcadeAmber)
                    }
                    is UiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(profState.message)
                    }
                    is UiState.Success -> {
                        val profile = profState.data
                        val invites = (incomingInvitesState as? UiState.Success)?.data ?: emptyList()
                        val loadedOnlineList = (onlinePlayersState as? UiState.Success)?.data
                        val liveOnlineCount = loadedOnlineList?.count { it.status != "offline" }
                        val liveOnlineUserIds = remember(loadedOnlineList) {
                            loadedOnlineList
                                ?.filter { it.status != "offline" }
                                ?.map { it.userId }
                                ?.toSet()
                                ?: emptySet()
                        }

                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_HUB,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(ROUTE_HUB) {
                                HomeHubScreen(
                                    profile = profile,
                                    incomingInvites = invites,
                                    moderationStatus = moderationStatus,
                                    onlinePlayersCount = liveOnlineCount,
                                    onStartMode = { mode ->
                                        when (mode) {
                                            GameMode.VS_AI -> launchOfflineBattle(GameMode.VS_AI)
                                            GameMode.TRAINING -> launchOfflineBattle(GameMode.TRAINING)
                                            GameMode.ONLINE_RANKED,
                                            GameMode.ONLINE_CASUAL,
                                            GameMode.PRIVATE_ROOM -> {
                                                navController.navigate(ROUTE_LOBBY) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        }
                                    },
                                    onOpenRoster = {
                                        navController.navigate(ROUTE_FIGHTERS) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onSelectFighter = gameViewModel::selectFighter,
                                    onInspectLockedFighter = { animalId ->
                                        gameViewModel.setInspectedAnimal(animalId)
                                        navController.navigate(ROUTE_FIGHTERS) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onRespondInvite = { invite, accept ->
                                        gameViewModel.respondToInvite(invite, accept)
                                    }
                                )
                            }

                            composable(ROUTE_FIGHTERS) {
                                FighterSelectScreen(
                                    profile = profile,
                                    inspectedAnimal = inspectedAnimal,
                                    selectedStage = selectedStage,
                                    selectedDifficulty = selectedDifficulty,
                                    onInspectAnimal = gameViewModel::setInspectedAnimal,
                                    onSelectFighter = gameViewModel::selectFighter,
                                    onUnlockFighter = gameViewModel::unlockFighter,
                                    onUpgradeStat = gameViewModel::upgradeFighterStat,
                                    onSelectStage = gameViewModel::setStage,
                                    onSelectDifficulty = gameViewModel::setDifficulty,
                                    onStartAiBattle = { launchOfflineBattle(GameMode.VS_AI) },
                                    onStartTraining = { launchOfflineBattle(GameMode.TRAINING) },
                                    onFightOnline = {
                                        navController.navigate(ROUTE_LOBBY) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onlinePlayersCount = liveOnlineCount,
                                    autoArenaEnabled = autoArenaEnabled,
                                    onToggleAutoArena = gameViewModel::setAutoArenaEnabled
                                )
                            }

                            composable(ROUTE_LOBBY) {
                                OnlineLobbyScreen(
                                    currentUid = currentUserId,
                                    onlinePlayersState = onlinePlayersState,
                                    incomingInvites = invites,
                                    waitingMatch = waitingMatch,
                                    isBusy = isBusy,
                                    moderationStatus = moderationStatus,
                                    privateRoomResult = privateRoomResult,
                                    onStartRanked = { gameViewModel.startOnlineMatchmaking(GameMode.ONLINE_RANKED) },
                                    onStartCasual = { gameViewModel.startOnlineMatchmaking(GameMode.ONLINE_CASUAL) },
                                    onCreatePrivateRoom = gameViewModel::createPrivateRoom,
                                    onJoinPrivateRoom = gameViewModel::joinPrivateRoom,
                                    onSendChallenge = gameViewModel::sendChallenge,
                                    onRespondInvite = gameViewModel::respondToInvite,
                                    onCancelWaiting = gameViewModel::cancelWaitingMatch,
                                    onDismissPrivateRoomResult = gameViewModel::dismissPrivateRoomResult,
                                    onReturnHubFromPrivateResult = {
                                        gameViewModel.dismissPrivateRoomResult()
                                        navController.navigate(ROUTE_HUB) {
                                            popUpTo(ROUTE_HUB) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }

                            composable(ROUTE_WINNER_QUEUE) {
                                val wq = winnerQueueState
                                WinnerWaitingNextOpponentScreen(
                                    streakWins = wq?.streakWins ?: 1,
                                    defeatedOpponentName = wq?.defeatedOpponentName ?: "Challenger",
                                    mode = wq?.mode ?: GameMode.ONLINE_CASUAL,
                                    waitingMatch = waitingMatch,
                                    onCancelAndReturnHub = {
                                        gameViewModel.cancelWaitingMatch()
                                        navController.navigate(ROUTE_HUB) {
                                            popUpTo(ROUTE_HUB) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }

                            composable(ROUTE_LOSER_COUNTDOWN) {
                                val playerAnimal = AnimalId.fromWire(profile.selectedAnimal)
                                com.example.ui.LoserChallengerCountdownScreen(
                                    playerAnimal = playerAnimal,
                                    onlinePlayersCount = liveOnlineCount,
                                    onAutoLaunchAiChallenger = {
                                        launchOfflineBattle(GameMode.VS_AI)
                                    },
                                    onCancelAndReturnHome = {
                                        navController.navigate(ROUTE_HUB) {
                                            popUpTo(ROUTE_HUB) { inclusive = false }
                                            launchSingleTop = true
                                        }
                                    }
                                )
                            }

                            composable(ROUTE_RANKS) {
                                LeaderboardAndProfileScreen(
                                    profile = profile,
                                    leaderboardState = leaderboardState,
                                    battleHistoryState = battleHistoryState,
                                    isDeletingAccount = isDeletingAccount,
                                    needsDeleteReauth = needsDeleteReauth,
                                    onSignOut = {
                                        signOutFromFirebase(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            onBeforeSignOut = { gameViewModel.prepareSignOut() }
                                        )
                                    },
                                    onDeleteAccount = { phrase ->
                                        gameViewModel.requestAccountDeletion(
                                            confirmationPhrase = phrase,
                                            onDeleted = performPostDeleteSignOut
                                        )
                                    },
                                    onReauthenticateForDelete = {
                                        scope.launch {
                                            reauthenticateGoogleForDeletion(context, credentialManager)
                                                .onSuccess {
                                                    gameViewModel.requestAccountDeletion(
                                                        confirmationPhrase = deletePhrase,
                                                        onDeleted = performPostDeleteSignOut
                                                    )
                                                }
                                                .onFailure { err ->
                                                    gameViewModel.clearDeleteReauthPrompt()
                                                    snackbarHostState.showSnackbar(
                                                        err.localizedMessage ?: "Verification cancelled"
                                                    )
                                                }
                                        }
                                    },
                                    onDismissDeleteReauth = gameViewModel::clearDeleteReauthPrompt,
                                    adConsentState = adConsentState,
                                    isTestAdsMode = adMobManager.config.isTestMode,
                                    onOpenAdPrivacyOptions = {
                                        val activity = context.findActivity()
                                        if (activity == null) {
                                            scope.launch { snackbarHostState.showSnackbar(privacyUnavailableMsg) }
                                        } else {
                                            adMobManager.showPrivacyOptions(activity) { updated ->
                                                scope.launch {
                                                    val msg = if (!updated.privacyOptionsRequired && updated.lastError != null) {
                                                        privacyUnavailableMsg
                                                    } else {
                                                        privacyUpdatedMsg
                                                    }
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        }
                                    },
                                    onlinePlayersCount = liveOnlineCount,
                                    onlineUserIds = liveOnlineUserIds,
                                    onOpenOnlineLobby = {
                                        navController.navigate(ROUTE_LOBBY) {
                                            launchSingleTop = true
                                        }
                                    },
                                    isOwnerAdmin = isOwnerAdmin,
                                    appConfig = appConfig,
                                    isSavingOwnerConfig = isBusy,
                                    onSaveOwnerConfig = gameViewModel::saveOwnerAppConfig
                                )
                            }

                            composable(ROUTE_BATTLE) {
                                BattleScreen(
                                    battleViewModel = battleViewModel,
                                    onRematch = {
                                        val pendingAd = gameViewModel.consumePendingLoserInterstitial()
                                        if (pendingAd != null) {
                                            adMobManager.setActiveGameplay(false)
                                            adMobManager.maybeShowLoserInterstitial(
                                                activity = context.findActivity(),
                                                outcome = MatchAdOutcome(
                                                    matchId = pendingAd.matchId,
                                                    mode = pendingAd.mode,
                                                    isMatchCompleted = true,
                                                    isWinner = false,
                                                    isDrawOrDispute = false,
                                                    isInActiveGameplay = false
                                                )
                                            ) {
                                                launchOfflineBattle(GameMode.VS_AI)
                                            }
                                        } else {
                                            launchOfflineBattle(GameMode.VS_AI)
                                        }
                                    },
                                    onExitBattle = {
                                        battleViewModel.forfeitActiveOnlineMatch()
                                        battleViewModel.stopBattle()
                                        adMobManager.setActiveGameplay(false)
                                        gameViewModel.clearActiveOnlineMatch()
                                        val pendingAd = gameViewModel.consumePendingLoserInterstitial()
                                        if (pendingAd != null) {
                                            navController.navigate(ROUTE_HUB) {
                                                popUpTo(ROUTE_HUB) { inclusive = false }
                                                launchSingleTop = true
                                            }
                                            adMobManager.maybeShowLoserInterstitial(
                                                activity = context.findActivity(),
                                                outcome = MatchAdOutcome(
                                                    matchId = pendingAd.matchId,
                                                    mode = pendingAd.mode,
                                                    isMatchCompleted = true,
                                                    isWinner = false,
                                                    isDrawOrDispute = false,
                                                    isInActiveGameplay = false
                                                )
                                            ) {
                                                navController.navigate(ROUTE_LOSER_COUNTDOWN) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        } else {
                                            navController.navigate(ROUTE_HUB) {
                                                popUpTo(ROUTE_HUB) { inclusive = false }
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
