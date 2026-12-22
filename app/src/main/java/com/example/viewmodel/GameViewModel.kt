package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.battle.MatchOutcomeSummary
import com.example.data.GameRepositoryContract
import com.example.data.ReauthRequiredException
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AppConfig
import com.example.model.ArenaAutoSelector
import com.example.model.ArenaStage
import com.example.model.BattleRecord
import com.example.model.ChallengeInvite
import com.example.model.GameMode
import com.example.model.LeaderboardEntry
import com.example.model.ModerationStatus
import com.example.model.OnlineMatch
import com.example.model.PresenceEntry
import com.example.model.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class WinnerQueueState(
    val completedMatchId: String,
    val streakWins: Int,
    val defeatedOpponentName: String,
    val mode: GameMode
)

data class PrivateRoomResultState(
    val completedMatchId: String,
    val isWinner: Boolean,
    val isDrawOrDispute: Boolean,
    val finishReason: String,
    val opponentName: String,
    val p1Rounds: Int,
    val p2Rounds: Int,
    val coinsEarned: Int,
    val xpEarned: Int
)

data class ResumedOnlineSession(
    val match: OnlineMatch,
    val epoch: Long,
    val minSeq: Long,
    val serverNowMs: Long
)

data class PendingLoserInterstitialEvent(
    val matchId: String,
    val mode: GameMode
)

class GameViewModel(
    private val repository: GameRepositoryContract,
    val currentUserId: String
) : ViewModel() {

    val profileState: StateFlow<UiState<UserProfile>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile>> { profile ->
            if (profile != null) UiState.Success(profile) else UiState.Loading
        }
        .catch { err -> emit(toUiError(err, "Failed to load profile")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val onlinePlayersState: StateFlow<UiState<List<PresenceEntry>>> =
        wrapStream(repository.observeOnlinePlayers(), "Failed to load online lobby")

    val incomingInvitesState: StateFlow<UiState<List<ChallengeInvite>>> =
        wrapStream(repository.observeIncomingInvites(currentUserId), "Failed to load invites")

    val leaderboardState: StateFlow<UiState<List<LeaderboardEntry>>> =
        wrapStream(repository.observeLeaderboard(), "Failed to load leaderboard")

    val battleHistoryState: StateFlow<UiState<List<BattleRecord>>> =
        wrapStream(repository.observeBattleHistory(currentUserId), "Failed to load battle history")

    private val _selectedMode = MutableStateFlow(GameMode.VS_AI)
    val selectedMode: StateFlow<GameMode> = _selectedMode.asStateFlow()

    val appConfig: StateFlow<AppConfig> = repository.observeAppConfig()
        .catch { err ->
            if (err is CancellationException) throw err
            emit(AppConfig())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppConfig())

    private val _autoArenaEnabled = MutableStateFlow(true)
    val autoArenaEnabled: StateFlow<Boolean> = _autoArenaEnabled.asStateFlow()

    private val _selectedStage = MutableStateFlow(ArenaStage.SAVANNA)
    val selectedStage: StateFlow<ArenaStage> = _selectedStage.asStateFlow()

    private var lastAutoStage: ArenaStage? = null

    private val _selectedDifficulty = MutableStateFlow(AiDifficulty.NORMAL)
    val selectedDifficulty: StateFlow<AiDifficulty> = _selectedDifficulty.asStateFlow()

    private val _selectedCpuAnimal = MutableStateFlow(AnimalId.TIGER)
    val selectedCpuAnimal: StateFlow<AnimalId> = _selectedCpuAnimal.asStateFlow()

    private val _inspectedAnimal = MutableStateFlow(AnimalId.LION)
    val inspectedAnimal: StateFlow<AnimalId> = _inspectedAnimal.asStateFlow()

    private val _waitingMatch = MutableStateFlow<OnlineMatch?>(null)
    val waitingMatch: StateFlow<OnlineMatch?> = _waitingMatch.asStateFlow()

    private val _activeOnlineMatch = MutableStateFlow<OnlineMatch?>(null)
    val activeOnlineMatch: StateFlow<OnlineMatch?> = _activeOnlineMatch.asStateFlow()

    private val _resumedSession = MutableStateFlow<ResumedOnlineSession?>(null)
    val resumedSession: StateFlow<ResumedOnlineSession?> = _resumedSession.asStateFlow()

    private val _moderationStatus = MutableStateFlow(ModerationStatus())
    val moderationStatus: StateFlow<ModerationStatus> = _moderationStatus.asStateFlow()

    private val _isDeletingAccount = MutableStateFlow(false)
    val isDeletingAccount: StateFlow<Boolean> = _isDeletingAccount.asStateFlow()

    private val _needsDeleteReauth = MutableStateFlow(false)
    val needsDeleteReauth: StateFlow<Boolean> = _needsDeleteReauth.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _winnerQueueState = MutableStateFlow<WinnerQueueState?>(null)
    val winnerQueueState: StateFlow<WinnerQueueState?> = _winnerQueueState.asStateFlow()

    private val _privateRoomResultState = MutableStateFlow<PrivateRoomResultState?>(null)
    val privateRoomResultState: StateFlow<PrivateRoomResultState?> = _privateRoomResultState.asStateFlow()

    private val _loserReturnHomeEvent = MutableStateFlow<String?>(null)
    val loserReturnHomeEvent: StateFlow<String?> = _loserReturnHomeEvent.asStateFlow()

    private val _pendingLoserInterstitial = MutableStateFlow<PendingLoserInterstitialEvent?>(null)
    val pendingLoserInterstitial: StateFlow<PendingLoserInterstitialEvent?> = _pendingLoserInterstitial.asStateFlow()

    private var matchWatchJob: Job? = null
    private var inFlightMatchmaking = false
    private val processedCompletedMatchIds = mutableSetOf<String>()
    private var offlineMatchCounter = 0L
    private var currentWinStreak = 0

    fun ensureProfileInitialized(displayName: String?) {
        viewModelScope.launch {
            val res = repository.ensureUserProfile(displayName)
            res.onSuccess { prof ->
                _inspectedAnimal.value = AnimalId.fromWire(prof.selectedAnimal)
                refreshModerationStatus()
                checkAndRecoverActiveMatch()
            }.onFailure { e ->
                _statusBanner.value = e.localizedMessage ?: "Failed to initialize profile"
            }
        }
    }

    fun refreshModerationStatus() {
        viewModelScope.launch {
            repository.getModerationStatus()
                .onSuccess { status -> _moderationStatus.value = status }
        }
    }

    fun checkAndRecoverActiveMatch() {
        if (_activeOnlineMatch.value != null || _resumedSession.value != null) return
        viewModelScope.launch {
            repository.getActiveMatch()
                .onSuccess { check ->
                    val activeMatch = check.match
                    if (check.active && activeMatch != null) {
                        repository.acquireMatchSessionEpoch(activeMatch.id)
                            .onSuccess { acquired ->
                                val resumedMatch = acquired.match
                                if (acquired.resumed && resumedMatch != null &&
                                    acquired.epoch != null && acquired.minSeq != null
                                ) {
                                    _waitingMatch.value = null
                                    _winnerQueueState.value = null
                                    _privateRoomResultState.value = null
                                    _resumedSession.value = ResumedOnlineSession(
                                        match = resumedMatch,
                                        epoch = acquired.epoch,
                                        minSeq = acquired.minSeq,
                                        serverNowMs = acquired.serverNowMs ?: System.currentTimeMillis()
                                    )
                                } else {
                                    val finished = acquired.finishedMatch
                                    if (finished != null) {
                                        _statusBanner.value = buildFinishedNotice(finished)
                                    }
                                    refreshModerationStatus()
                                }
                            }
                    } else if (check.finishedMatch != null) {
                        _statusBanner.value = buildFinishedNotice(check.finishedMatch)
                        refreshModerationStatus()
                    }
                }
        }
    }

    private fun buildFinishedNotice(match: OnlineMatch): String {
        return when {
            match.finishReason == "disputed" -> "Previous match ended in a dispute."
            match.winnerUid == null -> "Previous match ended in a draw."
            match.winnerUid == currentUserId -> "Previous match settled: Victory!"
            else -> "Previous match settled: Defeat."
        }
    }

    fun setMode(mode: GameMode) {
        _selectedMode.value = mode
    }

    fun setAutoArenaEnabled(enabled: Boolean) {
        _autoArenaEnabled.value = enabled
    }

    fun setStage(stage: ArenaStage) {
        _autoArenaEnabled.value = false
        _selectedStage.value = stage
    }

    fun resolveBattleStage(p1Animal: AnimalId, p2Animal: AnimalId? = null): ArenaStage {
        if (!_autoArenaEnabled.value) return _selectedStage.value
        val allowed = ArenaAutoSelector.parseAllowedStages(appConfig.value.allowedStages)
        val picked = ArenaAutoSelector.pickBattleArena(
            p1Animal = p1Animal,
            p2Animal = p2Animal,
            lastStage = lastAutoStage,
            allowedStages = allowed
        )
        lastAutoStage = picked
        _selectedStage.value = picked
        return picked
    }

    fun saveOwnerAppConfig(
        autoArenaDefault: Boolean,
        newFeaturesEnabled: Boolean,
        maintenanceMode: Boolean
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val allowedStages = ArenaAutoSelector.parseAllowedStages(appConfig.value.allowedStages)
            repository.updateAppConfig(
                autoArenaDefault = autoArenaDefault,
                newFeaturesEnabled = newFeaturesEnabled,
                maintenanceMode = maintenanceMode,
                allowedStages = allowedStages
            ).onSuccess {
                _autoArenaEnabled.value = autoArenaDefault
                _statusBanner.value = "Owner settings saved to app config."
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Unable to save owner settings."
            }
            _isBusy.value = false
        }
    }

    fun setDifficulty(difficulty: AiDifficulty) {
        _selectedDifficulty.value = difficulty
    }

    fun setCpuAnimal(animalId: AnimalId) {
        _selectedCpuAnimal.value = animalId
    }

    fun setInspectedAnimal(animalId: AnimalId) {
        _inspectedAnimal.value = animalId
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun selectFighter(animalId: AnimalId) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            repository.selectAnimal(profile, animalId)
                .onSuccess { _statusBanner.value = "${animalId.displayName} selected for battle!" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Unable to select fighter" }
        }
    }

    fun unlockFighter(animalId: AnimalId) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            repository.unlockAnimal(profile, animalId)
                .onSuccess { _statusBanner.value = "Unlocked ${animalId.displayName}!" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Unlock failed" }
            _isBusy.value = false
        }
    }

    fun upgradeFighterStat(animalId: AnimalId, statKey: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            repository.upgradeAnimalStat(profile, animalId, statKey)
                .onSuccess {
                    val label = when (statKey) {
                        "hp" -> "HP"
                        "atk" -> "Attack"
                        "def" -> "Defense"
                        else -> "Speed"
                    }
                    _statusBanner.value = "Upgraded ${animalId.displayName} $label!"
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Upgrade failed" }
        }
    }

    fun startOnlineMatchmaking(mode: GameMode) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (mode != GameMode.ONLINE_RANKED && mode != GameMode.ONLINE_CASUAL) {
            _statusBanner.value = "Select Ranked 1v1 or Casual 1v1 for public matchmaking."
            return
        }
        if (mode == GameMode.ONLINE_RANKED && isRankedCooldownActive()) {
            _statusBanner.value = _moderationStatus.value.reasonSummary.ifBlank {
                "Ranked queue is temporarily on cooldown. Casual and Private matches remain available."
            }
            return
        }
        if (inFlightMatchmaking || _waitingMatch.value != null || _activeOnlineMatch.value != null || _resumedSession.value != null) {
            _statusBanner.value = "Already in a match or matchmaking queue."
            return
        }
        _privateRoomResultState.value = null
        inFlightMatchmaking = true
        _isBusy.value = true
        viewModelScope.launch {
            try {
                val chosenStage = resolveBattleStage(AnimalId.fromWire(profile.selectedAnimal))
                repository.findOrCreateMatchmaking(profile, mode, chosenStage)
                    .onSuccess { (match, _) ->
                        if (match.status == "active" && !match.player2Uid.isNullOrBlank()) {
                            _activeOnlineMatch.value = match
                        } else {
                            watchMatch(match.id)
                        }
                    }
                    .onFailure { err ->
                        _statusBanner.value = err.localizedMessage ?: "Matchmaking failed"
                        refreshModerationStatus()
                    }
            } finally {
                _isBusy.value = false
                inFlightMatchmaking = false
            }
        }
    }

    fun createPrivateRoom() {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (inFlightMatchmaking || _waitingMatch.value != null || _activeOnlineMatch.value != null || _resumedSession.value != null) {
            _statusBanner.value = "Already in a room or battle."
            return
        }
        _privateRoomResultState.value = null
        viewModelScope.launch {
            _isBusy.value = true
            val chosenStage = resolveBattleStage(AnimalId.fromWire(profile.selectedAnimal))
            repository.createPrivateRoom(profile, chosenStage)
                .onSuccess { match ->
                    watchMatch(match.id)
                }
                .onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Could not create room"
                }
            _isBusy.value = false
        }
    }

    fun joinPrivateRoom(code: String) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (inFlightMatchmaking || _waitingMatch.value != null || _activeOnlineMatch.value != null || _resumedSession.value != null) {
            _statusBanner.value = "Already in a room or battle."
            return
        }
        _privateRoomResultState.value = null
        viewModelScope.launch {
            _isBusy.value = true
            repository.joinPrivateRoom(profile, code)
                .onSuccess { match ->
                    _activeOnlineMatch.value = match
                }
                .onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Could not join room"
                }
            _isBusy.value = false
        }
    }

    fun sendChallenge(target: PresenceEntry) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        _privateRoomResultState.value = null
        viewModelScope.launch {
            _isBusy.value = true
            val chosenStage = resolveBattleStage(
                p1Animal = AnimalId.fromWire(profile.selectedAnimal),
                p2Animal = AnimalId.fromWire(target.animalId)
            )
            repository.sendChallengeInvite(profile, target, chosenStage)
                .onSuccess { match ->
                    _statusBanner.value = "Challenge sent to ${target.displayName}!"
                    watchMatch(match.id)
                }
                .onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Failed to send challenge"
                }
            _isBusy.value = false
        }
    }

    fun respondToInvite(invite: ChallengeInvite, accept: Boolean) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (accept) {
            _privateRoomResultState.value = null
        }
        viewModelScope.launch {
            repository.respondToInvite(invite, profile, accept)
                .onSuccess { match ->
                    if (accept && match != null) {
                        _activeOnlineMatch.value = match
                    }
                }
                .onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Invite action failed"
                }
        }
    }

    fun cancelWaitingMatch() {
        val waiting = _waitingMatch.value
        val profile = (profileState.value as? UiState.Success)?.data
        viewModelScope.launch {
            matchWatchJob?.cancel()
            if (waiting != null && profile != null) {
                repository.abandonWaitingMatch(waiting.id, profile)
            } else if (profile != null) {
                repository.syncPresence(profile, status = "online", currentMatchId = null)
            }
            _waitingMatch.value = null
            _winnerQueueState.value = null
        }
    }

    fun clearActiveOnlineMatch() {
        matchWatchJob?.cancel()
        _waitingMatch.value = null
        _activeOnlineMatch.value = null
        _resumedSession.value = null
        _winnerQueueState.value = null
        _privateRoomResultState.value = null
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            repository.syncPresence(profile, status = "online", currentMatchId = null)
        }
    }

    fun dismissPrivateRoomResult() {
        _privateRoomResultState.value = null
    }

    fun consumeLoserReturnHomeEvent() {
        _loserReturnHomeEvent.value = null
    }

    fun consumePendingLoserInterstitial(): PendingLoserInterstitialEvent? {
        val current = _pendingLoserInterstitial.value
        _pendingLoserInterstitial.value = null
        return current
    }

    fun requestAccountDeletion(
        confirmationPhrase: String,
        onDeleted: () -> Unit
    ) {
        if (_isDeletingAccount.value) return
        viewModelScope.launch {
            _isDeletingAccount.value = true
            _needsDeleteReauth.value = false
            repository.deleteUserAccount(confirmationPhrase)
                .onSuccess {
                    matchWatchJob?.cancel()
                    _waitingMatch.value = null
                    _activeOnlineMatch.value = null
                    _resumedSession.value = null
                    _winnerQueueState.value = null
                    _privateRoomResultState.value = null
                    onDeleted()
                }
                .onFailure { err ->
                    if (err is ReauthRequiredException) {
                        _needsDeleteReauth.value = true
                    } else {
                        _statusBanner.value = err.localizedMessage ?: "Account deletion failed"
                    }
                }
            _isDeletingAccount.value = false
        }
    }

    fun clearDeleteReauthPrompt() {
        _needsDeleteReauth.value = false
    }

    fun isRankedCooldownActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        val mod = _moderationStatus.value
        val until = mod.cooldownUntilMs
        return mod.rankedRestricted && (until == null || until > nowMs)
    }

    fun onBattleCompleted(
        playerAnimal: AnimalId,
        opponentName: String,
        opponentAnimal: AnimalId,
        stage: ArenaStage,
        mode: GameMode,
        summary: MatchOutcomeSummary,
        onlineMatchId: String? = null
    ) {
        val profile = (profileState.value as? UiState.Success)?.data ?: return
        if (onlineMatchId != null && !processedCompletedMatchIds.add(onlineMatchId)) {
            return
        }

        val isDrawOrDispute = summary.winnerSlot == 0
        val isWinner = !isDrawOrDispute &&
            (summary.authoritativeWinnerUid?.let { it == currentUserId } ?: summary.p1Won)

        viewModelScope.launch {
            if (onlineMatchId == null) {
                if (mode == GameMode.VS_AI && !isWinner && !isDrawOrDispute) {
                    offlineMatchCounter += 1L
                    _pendingLoserInterstitial.value = PendingLoserInterstitialEvent(
                        matchId = "vs_ai_${currentUserId}_${offlineMatchCounter}_${System.currentTimeMillis()}",
                        mode = mode
                    )
                } else {
                    _pendingLoserInterstitial.value = null
                }
                repository.recordCompletedBattle(
                    profile = profile,
                    playerAnimal = playerAnimal,
                    opponentName = opponentName,
                    opponentAnimal = opponentAnimal,
                    stage = stage,
                    mode = mode,
                    summary = summary
                ).onFailure {
                    _statusBanner.value = "Could not save match rewards: ${it.localizedMessage}"
                }
                repository.syncPresence(profile, status = "online", currentMatchId = null)
                return@launch
            }

            // Online match concluded: detach active match cleanly and refresh moderation status
            matchWatchJob?.cancel()
            _activeOnlineMatch.value = null
            _resumedSession.value = null
            _waitingMatch.value = null
            repository.syncPresence(profile, status = "online", currentMatchId = null)
            refreshModerationStatus()

            when (mode) {
                GameMode.PRIVATE_ROOM -> {
                    currentWinStreak = 0
                    _winnerQueueState.value = null
                    _loserReturnHomeEvent.value = null
                    _privateRoomResultState.value = PrivateRoomResultState(
                        completedMatchId = onlineMatchId,
                        isWinner = isWinner,
                        isDrawOrDispute = isDrawOrDispute,
                        finishReason = summary.finishReason,
                        opponentName = opponentName,
                        p1Rounds = summary.p1Rounds,
                        p2Rounds = summary.p2Rounds,
                        coinsEarned = summary.coinsEarned,
                        xpEarned = summary.xpEarned
                    )
                    if (!isWinner && !isDrawOrDispute) {
                        _pendingLoserInterstitial.value = PendingLoserInterstitialEvent(
                            matchId = onlineMatchId,
                            mode = mode
                        )
                    } else {
                        _pendingLoserInterstitial.value = null
                    }
                }
                GameMode.ONLINE_RANKED, GameMode.ONLINE_CASUAL -> {
                    _privateRoomResultState.value = null
                    if (isDrawOrDispute) {
                        currentWinStreak = 0
                        _winnerQueueState.value = null
                        _pendingLoserInterstitial.value = null
                        _loserReturnHomeEvent.value = if (summary.finishReason == "disputed") {
                            "Match disputed (${summary.p1Rounds}-${summary.p2Rounds}). Returned to Main Dashboard."
                        } else {
                            "Match draw (${summary.p1Rounds}-${summary.p2Rounds}). Returned to Main Dashboard."
                        }
                    } else if (isWinner) {
                        _pendingLoserInterstitial.value = null
                        if (inFlightMatchmaking || _winnerQueueState.value?.completedMatchId == onlineMatchId) {
                            return@launch
                        }
                        inFlightMatchmaking = true
                        currentWinStreak += 1
                        _winnerQueueState.value = WinnerQueueState(
                            completedMatchId = onlineMatchId,
                            streakWins = currentWinStreak,
                            defeatedOpponentName = opponentName,
                            mode = mode
                        )
                        try {
                            val nextStage = resolveBattleStage(playerAnimal)
                            repository.findOrCreateMatchmaking(
                                profile = profile,
                                mode = mode,
                                stage = nextStage,
                                excludeMatchId = onlineMatchId
                            ).onSuccess { (nextMatch, _) ->
                                watchMatch(nextMatch.id)
                            }.onFailure { err ->
                                _statusBanner.value = "Re-queue warning: ${err.localizedMessage}"
                            }
                        } finally {
                            inFlightMatchmaking = false
                        }
                    } else {
                        currentWinStreak = 0
                        _winnerQueueState.value = null
                        _pendingLoserInterstitial.value = PendingLoserInterstitialEvent(
                            matchId = onlineMatchId,
                            mode = mode
                        )
                        _loserReturnHomeEvent.value =
                            "Match complete (${summary.p1Rounds}-${summary.p2Rounds}). Returned to Main Dashboard."
                    }
                }
                GameMode.VS_AI, GameMode.TRAINING -> {
                    Log.w("GameVM", "Unexpected onlineMatchId=$onlineMatchId for offline mode=$mode")
                }
            }
        }
    }

    suspend fun prepareSignOut() {
        val waiting = _waitingMatch.value
        val profile = (profileState.value as? UiState.Success)?.data
        matchWatchJob?.cancel()
        if (waiting != null && profile != null) {
            repository.abandonWaitingMatch(waiting.id, profile)
        } else if (profile != null) {
            repository.syncPresence(profile, status = "offline", currentMatchId = null)
        }
    }

    private fun watchMatch(matchId: String) {
        matchWatchJob?.cancel()
        matchWatchJob = viewModelScope.launch {
            repository.observeMatch(matchId)
                .catch { err ->
                    val root = unwrapFirestoreError(err)
                    if (root == null && err is CancellationException) throw err
                    _statusBanner.value = (root ?: err).localizedMessage ?: "Match stream error"
                    _waitingMatch.value = null
                }
                .collect { match ->
                    when (match?.status) {
                        "waiting" -> _waitingMatch.value = match
                        "active" -> {
                            val hasTwoPlayers = !match.player2Uid.isNullOrBlank() &&
                                match.memberUids.size == 2 &&
                                match.player1Uid != match.player2Uid
                            if (hasTwoPlayers) {
                                _waitingMatch.value = null
                                _winnerQueueState.value = null
                                _activeOnlineMatch.value = match
                            }
                        }
                        "abandoned", "finished", null -> {
                            _waitingMatch.value = null
                        }
                    }
                }
        }
    }

    private fun <T> wrapStream(flow: Flow<T>, fallbackMsg: String): StateFlow<UiState<T>> =
        flow.map<T, UiState<T>> { UiState.Success(it) }
            .catch { err -> emit(toUiError(err, fallbackMsg)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private fun unwrapFirestoreError(err: Throwable): FirebaseFirestoreException? =
        generateSequence(err) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private fun toUiError(err: Throwable, fallbackMsg: String): UiState.Error {
        val firestoreError = unwrapFirestoreError(err)
        if (firestoreError == null && err is CancellationException) throw err
        val rootError = firestoreError ?: err
        Log.w("GameVM", fallbackMsg, rootError)
        return UiState.Error(rootError.localizedMessage ?: fallbackMsg)
    }

    fun pickRandomCpuAnimal(exclude: AnimalId): AnimalId =
        AnimalCatalog.all.map { it.id }.filter { it != exclude }.random()
}
