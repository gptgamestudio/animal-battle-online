package com.example.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.battle.AiFighterController
import com.example.battle.AttackVariant
import com.example.battle.BattleEngine
import com.example.battle.BattleInputState
import com.example.battle.BattlePhase
import com.example.battle.BattleState
import com.example.battle.FighterActionState
import com.example.battle.MatchOutcomeSummary
import com.example.data.GameRepository
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.OnlineMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PressedActionButtons(
    val a: Boolean = false,
    val b: Boolean = false,
    val c: Boolean = false,
    val d: Boolean = false
)

/**
 * Option 6B Stat Resolution:
 * - Ranked 1v1 strictly uses base stats (zero upgrades, even if upgrade maps are present).
 * - Casual & Private Room read explicitly from p1Upgrades / p2Upgrades snapshots.
 * - Never infer stats from damaged HP fields.
 */
fun resolveOnlineFighterStats(match: OnlineMatch): Pair<FighterComputedStats, FighterComputedStats> {
    val p1Animal = AnimalId.fromWire(match.player1Animal)
    val p2Animal = AnimalId.fromWire(match.player2Animal)
    val isRanked = match.mode == "ranked"
    val p1Upgrades = if (isRanked) AnimalUpgradeLevels() else AnimalUpgradeLevels.fromMap(match.p1Upgrades, p1Animal)
    val p2Upgrades = if (isRanked) AnimalUpgradeLevels() else AnimalUpgradeLevels.fromMap(match.p2Upgrades, p2Animal)
    return FighterComputedStats(AnimalCatalog.byId(p1Animal), p1Upgrades) to
        FighterComputedStats(AnimalCatalog.byId(p2Animal), p2Upgrades)
}

class BattleViewModel(
    private val repository: GameRepository? = null,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val wallClockMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    companion object {
        const val SIMULTANEOUS_TOLERANCE_MS = 120L
        const val HEARTBEAT_INTERVAL_MS = 2500L
        const val OPPONENT_DISCONNECT_TIMEOUT_MS = 13_500L
        const val ROUND_INTRO_BUDGET_MS = 3_050L
        const val COUNTDOWN_MS = 5_000L
    }

    private val engine = BattleEngine()
    private var aiController: AiFighterController? = null
    private var loopJob: Job? = null
    private var onlineSyncJob: Job? = null
    private var heartbeatJob: Job? = null
    private var noticeClearJob: Job? = null
    private var onlineMatchId: String? = null
    private var localUid: String? = null
    private var opponentUid: String? = null
    private var localIsPlayer1: Boolean = true
    private var lastSyncedSeq: Long = -1L
    private var outcomeReported: Boolean = false
    private var onMatchFinishedCallback: (MatchOutcomeSummary) -> Unit = {}

    // Online countdown, session epoch, disconnect & server-sync tracking
    private var bothPlayersReady: Boolean = false
    private var countdownStartedAtMs: Long? = null
    private var serverClockOffsetMs: Long = 0L
    private var clockOffsetCalibrated: Boolean = false
    private var lastReadySendWallMs: Long = 0L
    private var lastOpponentSeenSeqOrTs: Long = -1L
    private var lastOpponentHeardMonoMs: Long = 0L

    private var activeEpoch: Long? = null
    private var enforceEpochInSync: Boolean = false
    private var minSeqFloor: Long = 0L
    private var lastOppEpochSeen: Long = 0L
    private var lastOppSeqSeen: Long = -1L
    private var currentKoEpoch: Long = 1L
    private var reportedKoKey: String? = null
    private var lastKoAttemptWallMs: Long = 0L
    private var respondedDisputeKey: String? = null
    private var nextTimeOverClaimWallMs: Long = 0L
    private var nextDisconnectClaimWallMs: Long = 0L
    private var latestServerMatch: OnlineMatch? = null

    private val _battleState = MutableStateFlow<BattleState?>(null)
    val battleState: StateFlow<BattleState?> = _battleState.asStateFlow()

    private val _outcomeSummary = MutableStateFlow<MatchOutcomeSummary?>(null)
    val outcomeSummary: StateFlow<MatchOutcomeSummary?> = _outcomeSummary.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _animTimeSec = MutableStateFlow(0f)
    val animTimeSec: StateFlow<Float> = _animTimeSec.asStateFlow()

    private val _pressedButtons = MutableStateFlow(PressedActionButtons())
    val pressedButtons: StateFlow<PressedActionButtons> = _pressedButtons.asStateFlow()

    private val _joystickVector = MutableStateFlow(Pair(0f, 0f))
    val joystickVector: StateFlow<Pair<Float, Float>> = _joystickVector.asStateFlow()

    private val _superNoticeBanner = MutableStateFlow<String?>(null)
    val superNoticeBanner: StateFlow<String?> = _superNoticeBanner.asStateFlow()

    private var currentInput = BattleInputState()
    private var pendingJump = false
    private var pendingJumpAttack = false
    private var pendingNormal = false
    private var pendingHeavy = false
    private var pendingSpecial = false
    private var pendingDodge = false
    private var pendingSkill1 = false
    private var pendingSkill2 = false
    private var pendingRunDash = false
    private var pendingAttackVariant = AttackVariant.NEUTRAL

    private var joystickUpArmed = true
    private var forwardTapArmed = true
    private var forwardTapReleasedSinceMs = -10_000L
    private var lastForwardTapDir = 0
    private var lastPressAMs: Long = -10_000L
    private var lastPressBMs: Long = -10_000L

    fun activeOnlineMatchId(): String? = onlineMatchId

    fun startOfflineBattle(
        mode: GameMode,
        stage: ArenaStage,
        p1Name: String,
        p1Stats: FighterComputedStats,
        p2Name: String,
        p2Stats: FighterComputedStats,
        aiDifficulty: AiDifficulty,
        onMatchFinished: (MatchOutcomeSummary) -> Unit
    ) {
        stopBattle()
        onlineMatchId = null
        localUid = null
        opponentUid = null
        localIsPlayer1 = true
        outcomeReported = false
        resetOnlineSyncState()
        onMatchFinishedCallback = onMatchFinished
        _outcomeSummary.value = null
        _isPaused.value = false
        _superNoticeBanner.value = null
        _pressedButtons.value = PressedActionButtons()
        _joystickVector.value = Pair(0f, 0f)
        currentInput = BattleInputState()
        resetPendingActionFlags()

        aiController = if (mode == GameMode.VS_AI) AiFighterController(aiDifficulty) else null
        _battleState.value = engine.createInitialBattle(
            mode = mode,
            stage = stage,
            p1Name = p1Name,
            p1Stats = p1Stats,
            p2Name = p2Name,
            p2Stats = p2Stats,
            skipSplash = mode == GameMode.TRAINING,
            requireOnlineSync = false
        )
        startLoop()
    }

    fun startOnlineBattle(
        match: OnlineMatch,
        myUid: String,
        onMatchFinished: (MatchOutcomeSummary) -> Unit
    ) {
        if (onlineMatchId == match.id && _battleState.value != null) {
            onMatchFinishedCallback = onMatchFinished
            return
        }

        stopBattle()
        onlineMatchId = match.id
        localUid = myUid
        localIsPlayer1 = match.player1Uid == myUid
        opponentUid = if (localIsPlayer1) match.player2Uid else match.player1Uid
        outcomeReported = false
        resetOnlineSyncState()
        latestServerMatch = match
        onMatchFinishedCallback = onMatchFinished
        bothPlayersReady = match.p1Ready && match.p2Ready
        countdownStartedAtMs = match.countdownStartedAt?.toDate()?.time
        activeEpoch = if (localIsPlayer1) (match.p1Epoch ?: 1L) else (match.p2Epoch ?: 1L)
        enforceEpochInSync = match.enforceEpochInSync == true
        currentKoEpoch = match.koEpoch ?: 1L
        lastOpponentHeardMonoMs = clockMs()

        _outcomeSummary.value = null
        _isPaused.value = false
        _superNoticeBanner.value = null
        _pressedButtons.value = PressedActionButtons()
        _joystickVector.value = Pair(0f, 0f)
        currentInput = BattleInputState()
        resetPendingActionFlags()
        aiController = null

        val (p1Stats, p2Stats) = resolveOnlineFighterStats(match)
        val mode = when (match.mode) {
            "ranked" -> GameMode.ONLINE_RANKED
            "private" -> GameMode.PRIVATE_ROOM
            else -> GameMode.ONLINE_CASUAL
        }

        val initial = engine.createInitialBattle(
            mode = mode,
            stage = ArenaStage.fromWire(match.stage),
            p1Name = match.player1Name,
            p1Stats = p1Stats,
            p2Name = match.player2Name ?: "Challenger",
            p2Stats = p2Stats,
            requireOnlineSync = true
        )
        val syncedElapsed = countdownStartedAtMs?.let { (wallClockMs() + serverClockOffsetMs) - it }
        _battleState.value = engine.applySynchronizedCountdown(initial, bothPlayersReady, syncedElapsed)

        startOnlineObserver(match.id)
        startHeartbeatLoop(match.id)
        if (repository != null) {
            lastReadySendWallMs = wallClockMs()
            viewModelScope.launch {
                repository.markPlayerReadyAndStartCountdown(match.id, localIsPlayer1)
            }
        }
        startLoop()
    }

    fun resumeOnlineBattle(
        match: OnlineMatch,
        myUid: String,
        epoch: Long,
        minSeq: Long,
        serverNowMs: Long,
        onMatchFinished: (MatchOutcomeSummary) -> Unit
    ) {
        stopBattle()
        onlineMatchId = match.id
        localUid = myUid
        localIsPlayer1 = match.player1Uid == myUid
        opponentUid = if (localIsPlayer1) match.player2Uid else match.player1Uid
        outcomeReported = false
        resetOnlineSyncState()
        latestServerMatch = match
        onMatchFinishedCallback = onMatchFinished

        activeEpoch = epoch
        enforceEpochInSync = match.enforceEpochInSync == true
        minSeqFloor = minSeq
        lastSyncedSeq = (minSeq - 1L).coerceAtLeast(0L)
        currentKoEpoch = match.koEpoch ?: 1L
        bothPlayersReady = match.p1Ready && match.p2Ready &&
            match.memberUids.size == 2 && !match.player2Uid.isNullOrBlank()
        countdownStartedAtMs = match.countdownStartedAt?.toDate()?.time
        serverClockOffsetMs = serverNowMs - wallClockMs()
        clockOffsetCalibrated = true
        lastOpponentHeardMonoMs = clockMs()

        _outcomeSummary.value = null
        _isPaused.value = false
        _superNoticeBanner.value = null
        _pressedButtons.value = PressedActionButtons()
        _joystickVector.value = Pair(0f, 0f)
        currentInput = BattleInputState()
        resetPendingActionFlags()
        aiController = null

        val (p1Stats, p2Stats) = resolveOnlineFighterStats(match)
        val mode = when (match.mode) {
            "ranked" -> GameMode.ONLINE_RANKED
            "private" -> GameMode.PRIVATE_ROOM
            else -> GameMode.ONLINE_CASUAL
        }

        val round = match.roundNumber.toInt().coerceIn(1, 3)
        val remainingTimerSec = computeRemainingRoundSec(match, round, serverNowMs)

        val resumed = engine.createResumedOnlineBattle(
            mode = mode,
            stage = ArenaStage.fromWire(match.stage),
            p1Name = match.player1Name,
            p1Stats = p1Stats,
            p2Name = match.player2Name ?: "Challenger",
            p2Stats = p2Stats,
            roundNumber = round,
            p1RoundWins = match.p1RoundWins.toInt(),
            p2RoundWins = match.p2RoundWins.toInt(),
            p1Hp = match.p1Hp.toInt(),
            p2Hp = match.p2Hp.toInt(),
            p1Super = match.p1Super.toInt(),
            p2Super = match.p2Super.toInt(),
            p1X = match.p1X.toFloat(),
            p2X = match.p2X.toFloat(),
            baseSeq = minSeq,
            remainingTimerSec = remainingTimerSec
        )

        val effectiveElapsedMs = if (round > 1) {
            COUNTDOWN_MS + 1000L
        } else {
            countdownStartedAtMs?.let { serverNowMs - it }
        }
        _battleState.value = engine.applySynchronizedCountdown(resumed, bothPlayersReady, effectiveElapsedMs)

        startOnlineObserver(match.id)
        startHeartbeatLoop(match.id)
        if (!bothPlayersReady && repository != null) {
            lastReadySendWallMs = wallClockMs()
            viewModelScope.launch {
                repository.markPlayerReadyAndStartCountdown(match.id, localIsPlayer1)
            }
        }
        startLoop()
    }

    private fun computeRemainingRoundSec(match: OnlineMatch, round: Int, serverNowMs: Long): Float {
        val anchorMs: Long? = when (round) {
            1 -> (match.round1StartedAt ?: match.countdownStartedAt)?.toDate()?.time
            2 -> match.round2StartedAt?.toDate()?.time
            else -> match.round3StartedAt?.toDate()?.time
        }
        if (anchorMs == null) return BattleEngine.ROUND_DURATION_SEC
        val countdownOffset = if (round == 1) COUNTDOWN_MS else 0L
        val elapsedActiveMs = (serverNowMs - (anchorMs + countdownOffset + ROUND_INTRO_BUDGET_MS)).coerceAtLeast(0L)
        return (BattleEngine.ROUND_DURATION_SEC - elapsedActiveMs / 1000f).coerceIn(0.1f, BattleEngine.ROUND_DURATION_SEC)
    }

    private fun resetOnlineSyncState() {
        bothPlayersReady = false
        countdownStartedAtMs = null
        serverClockOffsetMs = 0L
        clockOffsetCalibrated = false
        lastReadySendWallMs = 0L
        lastOpponentSeenSeqOrTs = -1L
        lastOpponentHeardMonoMs = 0L
        lastSyncedSeq = -1L
        activeEpoch = null
        enforceEpochInSync = false
        minSeqFloor = 0L
        lastOppEpochSeen = 0L
        lastOppSeqSeen = -1L
        currentKoEpoch = 1L
        reportedKoKey = null
        lastKoAttemptWallMs = 0L
        respondedDisputeKey = null
        nextTimeOverClaimWallMs = 0L
        nextDisconnectClaimWallMs = 0L
        latestServerMatch = null
    }

    private fun startLoop() {
        loopJob = viewModelScope.launch {
            var lastNs = System.nanoTime()
            var syncAccumSec = 0f
            while (isActive) {
                delay(16L)
                val nowNs = System.nanoTime()
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.004f, 0.045f)
                lastNs = nowNs
                _animTimeSec.value += dt

                // Do not freeze remote-synced online match on pause toggle
                if (_isPaused.value && onlineMatchId == null) continue
                var current = _battleState.value ?: continue

                val activeMatchId = onlineMatchId
                if (activeMatchId != null &&
                    (current.phase == BattlePhase.WAITING_FOR_PLAYERS || current.phase == BattlePhase.COUNTDOWN)
                ) {
                    val elapsedMs = countdownStartedAtMs?.let { (wallClockMs() + serverClockOffsetMs) - it }
                    current = engine.applySynchronizedCountdown(current, bothPlayersReady, elapsedMs)
                }

                // Clear pending attack triggers when combat is locked; preserve buffered taps during brief hitStop frames
                val frameInput: BattleInputState
                if (!current.combatUnlocked) {
                    frameInput = BattleInputState()
                    pendingJump = false
                    pendingJumpAttack = false
                    pendingNormal = false
                    pendingHeavy = false
                    pendingSpecial = false
                    pendingDodge = false
                    pendingSkill1 = false
                    pendingSkill2 = false
                    pendingRunDash = false
                    pendingAttackVariant = AttackVariant.NEUTRAL
                } else if (current.hitStopSec > 0f) {
                    frameInput = currentInput
                } else {
                    frameInput = currentInput.copy(
                        jumpPressed = pendingJump,
                        jumpAttackPressed = pendingJumpAttack,
                        normalPressed = pendingNormal,
                        heavyPressed = pendingHeavy,
                        specialPressed = pendingSpecial,
                        dodgePressed = pendingDodge,
                        skill1Pressed = pendingSkill1,
                        skill2Pressed = pendingSkill2,
                        runDashPressed = pendingRunDash,
                        attackVariant = pendingAttackVariant
                    )
                    pendingJump = false
                    pendingJumpAttack = false
                    pendingNormal = false
                    pendingHeavy = false
                    pendingSpecial = false
                    pendingDodge = false
                    pendingSkill1 = false
                    pendingSkill2 = false
                    pendingRunDash = false
                    pendingAttackVariant = AttackVariant.NEUTRAL
                }

                val p1In = if (localIsPlayer1) frameInput else BattleInputState()
                val p2In = if (!localIsPlayer1) {
                    frameInput
                } else {
                    aiController?.decideInput(current) ?: BattleInputState()
                }

                val next = engine.step(current, dt, p1In, p2In)
                _battleState.value = next

                if (activeMatchId != null && repository != null) {
                    syncAccumSec += dt
                    val myFighter = if (localIsPlayer1) next.p1 else next.p2
                    val oppFighter = if (localIsPlayer1) next.p2 else next.p1
                    val outSeq = maxOf(next.matchSeq, minSeqFloor)
                    val importantEvent = myFighter.action == FighterActionState.NORMAL_ATTACK ||
                        myFighter.action == FighterActionState.HEAVY_ATTACK ||
                        myFighter.action == FighterActionState.JUMP_ATTACK ||
                        myFighter.action == FighterActionState.SKILL_1 ||
                        myFighter.action == FighterActionState.SKILL_2 ||
                        myFighter.action == FighterActionState.RUN_DASH ||
                        myFighter.action == FighterActionState.DODGE ||
                        myFighter.action == FighterActionState.SPECIAL_ATTACK ||
                        myFighter.action == FighterActionState.FINISHER ||
                        next.phase == BattlePhase.ROUND_KO ||
                        next.phase == BattlePhase.MATCH_OVER

                    if (syncAccumSec >= 0.09f || (importantEvent && outSeq != lastSyncedSeq)) {
                        syncAccumSec = 0f
                        lastSyncedSeq = outSeq
                        val epochToSend = if (enforceEpochInSync || activeEpoch != null) activeEpoch else null
                        launch {
                            repository.pushCombatSlotSync(
                                matchId = activeMatchId,
                                isPlayer1 = localIsPlayer1,
                                seq = outSeq,
                                action = myFighter.action,
                                x = myFighter.x,
                                y = myFighter.y,
                                hp = myFighter.hp,
                                superMeter = myFighter.superMeter,
                                epoch = epochToSend,
                                maxHp = myFighter.maxHp
                            )
                        }
                    }

                    // Server-Authoritative KO & Time-Over reporting (never write match outcome locally!)
                    if (!outcomeReported) {
                        val serverRound = (latestServerMatch?.roundNumber?.toInt() ?: next.roundNumber).coerceIn(1, 3)
                        val nowWall = wallClockMs()
                        val selfKo = myFighter.hp <= 0
                        val oppKo = oppFighter.hp <= 0

                        if (selfKo || oppKo) {
                            val claim = if (selfKo) "SELF_KO" else "OPPONENT_KO_CLAIMED"
                            val key = "$serverRound:$currentKoEpoch:$claim"
                            if (reportedKoKey != key && (nowWall - lastKoAttemptWallMs) >= 600L) {
                                lastKoAttemptWallMs = nowWall
                                launch {
                                    val res = repository.reportRoundKo(activeMatchId, serverRound, claim)
                                    if (res.isSuccess) {
                                        reportedKoKey = key
                                    }
                                }
                            }
                        } else if (next.mode != GameMode.TRAINING &&
                            next.roundTimerSec <= 0f &&
                            nowWall >= nextTimeOverClaimWallMs
                        ) {
                            nextTimeOverClaimWallMs = nowWall + 1_500L
                            launch {
                                repository.claimTimeOver(activeMatchId, serverRound)
                                    .onSuccess { res ->
                                        val waitMs = res.remainingMs ?: res.retryAfterMs
                                        if (waitMs != null && waitMs > 0L) {
                                            nextTimeOverClaimWallMs = wallClockMs() + waitMs.coerceAtLeast(1_000L)
                                        }
                                    }
                            }
                        }
                    }
                } else if (next.phase == BattlePhase.MATCH_OVER && !outcomeReported) {
                    emitOutcomeOnce(next, next.winnerSlot ?: 1, null, "ko")
                }
            }
        }
    }

    private fun startHeartbeatLoop(matchId: String) {
        val repo = repository ?: return
        heartbeatJob = viewModelScope.launch {
            while (isActive && !outcomeReported) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (outcomeReported) break
                val hbReqWall = wallClockMs()
                repo.pushHeartbeatWithServerTime(matchId)
                    .onSuccess { res ->
                        val midpoint = (hbReqWall + wallClockMs()) / 2L
                        serverClockOffsetMs = res.serverNowMs - midpoint
                        clockOffsetCalibrated = true
                    }

                val current = _battleState.value ?: continue
                if (current.phase == BattlePhase.FIGHTING ||
                    current.phase == BattlePhase.COUNTDOWN ||
                    current.phase == BattlePhase.WAITING_FOR_PLAYERS ||
                    current.phase == BattlePhase.ROUND_INTRO
                ) {
                    val elapsedSinceOpp = clockMs() - lastOpponentHeardMonoMs
                    val requiredTimeout = if (lastOpponentSeenSeqOrTs <= 0L) 18_500L else OPPONENT_DISCONNECT_TIMEOUT_MS
                    val nowWall = wallClockMs()
                    if (elapsedSinceOpp >= requiredTimeout && nowWall >= nextDisconnectClaimWallMs) {
                        nextDisconnectClaimWallMs = nowWall + 2_000L
                        repo.claimOpponentDisconnect(matchId)
                            .onSuccess { res ->
                                val grace = res.remainingGraceMs
                                if (grace != null && grace > 0L) {
                                    nextDisconnectClaimWallMs = wallClockMs() + grace.coerceAtLeast(1_000L)
                                }
                            }
                    }
                }
            }
        }
    }

    private fun startOnlineObserver(matchId: String) {
        val repo = repository ?: return
        onlineSyncJob = viewModelScope.launch {
            repo.observeMatch(matchId)
                .catch { e ->
                    if (e is CancellationException) throw e
                }
                .collect { remote ->
                    if (remote == null) return@collect
                    latestServerMatch = remote
                    opponentUid = if (localIsPlayer1) remote.player2Uid else remote.player1Uid
                    bothPlayersReady = remote.p1Ready && remote.p2Ready &&
                        remote.memberUids.size == 2 && !remote.player2Uid.isNullOrBlank()
                    enforceEpochInSync = remote.enforceEpochInSync == true
                    remote.koEpoch?.let { currentKoEpoch = it }

                    // Calibrate device vs Firebase server clock once from our confirmed server timestamp
                    val myLastSeen = if (localIsPlayer1) remote.p1LastSeenAt else remote.p2LastSeenAt
                    if (!clockOffsetCalibrated && myLastSeen != null && lastReadySendWallMs > 0L) {
                        clockOffsetCalibrated = true
                        val approxLocalAtCommit = (lastReadySendWallMs + wallClockMs()) / 2L
                        serverClockOffsetMs = myLastSeen.toDate().time - approxLocalAtCommit
                    }

                    remote.countdownStartedAt?.toDate()?.time?.let { ts ->
                        countdownStartedAtMs = ts
                    }

                    // If we see both players ready but countdownStartedAt wasn't stamped yet, request ready
                    if (remote.status == "active" && bothPlayersReady && countdownStartedAtMs == null) {
                        repo.markPlayerReadyAndStartCountdown(matchId, localIsPlayer1)
                    }

                    // Track opponent heartbeat / sequence progress for disconnect detection
                    val oppSeenTs = (if (localIsPlayer1) remote.p2LastSeenAt else remote.p1LastSeenAt)?.toDate()?.time
                    val oppSeq = if (localIsPlayer1) remote.p2Seq else remote.p1Seq
                    val oppEpoch = (if (localIsPlayer1) remote.p2Epoch else remote.p1Epoch) ?: 1L
                    val signal = (oppSeenTs ?: 0L) + oppSeq + (oppEpoch * 1_000_000L)
                    if (signal != lastOpponentSeenSeqOrTs) {
                        lastOpponentSeenSeqOrTs = signal
                        lastOpponentHeardMonoMs = clockMs()
                    }

                    var current = _battleState.value ?: return@collect

                    // 1. Terminal check BEFORE seq/epoch guard (matches settle even on same/old seq)
                    if (remote.status == "finished" && !outcomeReported) {
                        val winUid = remote.winnerUid
                        val winSlot = when {
                            winUid == null -> 0
                            winUid == remote.player1Uid -> 1
                            else -> 2
                        }
                        val reason = remote.finishReason ?: if (winSlot == 0) "draw" else "ko"
                        val finishedState = engine.applyAuthoritativeMatchFinish(
                            state = current,
                            winnerSlot = winSlot,
                            winnerUid = winUid,
                            p1RoundWins = remote.p1RoundWins.toInt(),
                            p2RoundWins = remote.p2RoundWins.toInt(),
                            finishReason = reason,
                            lastRoundOutcome = remote.lastRoundOutcome
                        )
                        _battleState.value = finishedState
                        emitOutcomeOnce(finishedState, winSlot, winUid, reason, remote)
                        return@collect
                    }

                    if (remote.status == "abandoned" && !outcomeReported) {
                        val fallbackWinnerUid = remote.winnerUid ?: opponentUid ?: localUid
                        val winSlot = when {
                            fallbackWinnerUid == null -> 0
                            fallbackWinnerUid == remote.player1Uid -> 1
                            else -> 2
                        }
                        val reason = remote.finishReason ?: "forfeit"
                        val finishedState = engine.applyAuthoritativeMatchFinish(
                            state = current,
                            winnerSlot = winSlot,
                            winnerUid = fallbackWinnerUid,
                            p1RoundWins = remote.p1RoundWins.toInt(),
                            p2RoundWins = remote.p2RoundWins.toInt(),
                            finishReason = reason,
                            lastRoundOutcome = remote.lastRoundOutcome
                        )
                        _battleState.value = finishedState
                        emitOutcomeOnce(finishedState, winSlot, fallbackWinnerUid, reason, remote)
                        return@collect
                    }

                    // 2. Server-authoritative Round Advancement check BEFORE seq guard
                    val remoteRound = remote.roundNumber.toInt().coerceIn(1, 3)
                    if (remoteRound > current.roundNumber) {
                        val resetTimer = computeRemainingRoundSec(remote, remoteRound, wallClockMs() + serverClockOffsetMs)
                        val resetState = current.copy(
                            p1 = current.p1.copy(
                                x = BattleEngine.P1_START_X,
                                y = 0f,
                                vx = 0f,
                                vy = 0f,
                                facingRight = true,
                                hp = current.p1.maxHp,
                                trailingHp = current.p1.maxHp.toFloat(),
                                action = FighterActionState.IDLE,
                                actionTimerSec = 0f,
                                actionDurationSec = 0f
                            ),
                            p2 = current.p2.copy(
                                x = BattleEngine.P2_START_X,
                                y = 0f,
                                vx = 0f,
                                vy = 0f,
                                facingRight = false,
                                hp = current.p2.maxHp,
                                trailingHp = current.p2.maxHp.toFloat(),
                                action = FighterActionState.IDLE,
                                actionTimerSec = 0f,
                                actionDurationSec = 0f
                            ),
                            roundNumber = remoteRound,
                            p1RoundWins = remote.p1RoundWins.toInt(),
                            p2RoundWins = remote.p2RoundWins.toInt(),
                            roundTimerSec = resetTimer,
                            phase = BattlePhase.ROUND_INTRO,
                            phaseBannerText = "ROUND $remoteRound",
                            phaseSubText = "GET READY!",
                            phaseTimerSec = 1.2f,
                            hitStopSec = 0f,
                            screenShake = 0f,
                            projectiles = emptyList(),
                            sparks = emptyList()
                        )
                        _battleState.value = resetState
                        reportedKoKey = null
                        respondedDisputeKey = null
                        lastOppSeqSeen = -1L
                        nextTimeOverClaimWallMs = 0L
                        return@collect
                    }

                    // 3. Auto-respond ALIVE or SELF_KO if opponent initiated OPPONENT_KO_CLAIMED dispute
                    val claimsMap = remote.koClaims
                    if (claimsMap != null) {
                        val claimRound = (claimsMap["round"] as? Number)?.toInt() ?: remoteRound
                        val oppClaimKey = if (localIsPlayer1) "p2Claim" else "p1Claim"
                        val myClaimKey = if (localIsPlayer1) "p1Claim" else "p2Claim"
                        val oppClaim = claimsMap[oppClaimKey] as? String
                        val myClaim = claimsMap[myClaimKey] as? String
                        if (claimRound == remoteRound && oppClaim == "OPPONENT_KO_CLAIMED" && myClaim == null) {
                            val myFighter = if (localIsPlayer1) current.p1 else current.p2
                            val ackClaim = if (myFighter.hp <= 0) "SELF_KO" else "ALIVE"
                            val ackKey = "$remoteRound:$currentKoEpoch:$ackClaim"
                            if (respondedDisputeKey != ackKey) {
                                respondedDisputeKey = ackKey
                                launch {
                                    repo.reportRoundKo(matchId, remoteRound, ackClaim)
                                }
                            }
                        }
                    }

                    // 4. Epoch & monotonic sequence guard for remote slot state updates
                    val isNewerEpoch = oppEpoch > lastOppEpochSeen
                    val isMonotonicSeq = oppEpoch == lastOppEpochSeen && oppSeq >= lastOppSeqSeen
                    if (!isNewerEpoch && !isMonotonicSeq) {
                        return@collect
                    }
                    lastOppEpochSeen = oppEpoch
                    lastOppSeqSeen = oppSeq

                    val remoteFighter = if (localIsPlayer1) current.p2 else current.p1
                    val remoteX = (if (localIsPlayer1) remote.p2X else remote.p1X).toFloat()
                    val remoteY = (if (localIsPlayer1) remote.p2Y else remote.p1Y).toFloat()
                    val remoteAction = FighterActionState.fromWire(if (localIsPlayer1) remote.p2Action else remote.p1Action)
                    val remoteHp = (if (localIsPlayer1) remote.p2Hp else remote.p1Hp).toInt().coerceIn(0, remoteFighter.maxHp)
                    val remoteSuper = (if (localIsPlayer1) remote.p2Super else remote.p1Super).toInt().coerceIn(0, 100)

                    val patchedHp = if (isNewerEpoch) remoteHp else minOf(remoteFighter.hp, remoteHp)
                    val patchedRemote = remoteFighter.copy(
                        x = (remoteFighter.x * 0.45f + remoteX * 0.55f),
                        y = (remoteFighter.y * 0.45f + remoteY * 0.55f),
                        action = remoteAction,
                        hp = patchedHp,
                        superMeter = remoteSuper
                    )
                    _battleState.value = if (localIsPlayer1) {
                        current.copy(p2 = patchedRemote)
                    } else {
                        current.copy(p1 = patchedRemote)
                    }
                }
        }
    }

    private fun emitOutcomeOnce(
        state: BattleState,
        winnerSlot: Int,
        authoritativeWinnerUid: String?,
        finishReason: String,
        serverMatch: OnlineMatch? = null
    ) {
        if (outcomeReported) return
        outcomeReported = true
        heartbeatJob?.cancel()

        val rawSummary = engine.buildOutcomeSummary(state.copy(winnerSlot = winnerSlot), state.mode)
        val isDrawOrDispute = winnerSlot == 0
        val localWon = !isDrawOrDispute && (
            authoritativeWinnerUid?.let { it == localUid }
                ?: if (localIsPlayer1) winnerSlot == 1 else winnerSlot == 2
            )

        val serverCoins = if (localIsPlayer1) serverMatch?.serverP1Coins else serverMatch?.serverP2Coins
        val serverXp = if (localIsPlayer1) serverMatch?.serverP1Xp else serverMatch?.serverP2Xp
        val serverRankDelta = if (localIsPlayer1) serverMatch?.serverP1RankDelta else serverMatch?.serverP2RankDelta

        val summary = rawSummary.copy(
            winnerSlot = winnerSlot,
            p1Won = localWon,
            p1Rounds = if (localIsPlayer1) rawSummary.p1Rounds else rawSummary.p2Rounds,
            p2Rounds = if (localIsPlayer1) rawSummary.p2Rounds else rawSummary.p1Rounds,
            maxCombo = if (localIsPlayer1) state.p1.maxComboAchieved else state.p2.maxComboAchieved,
            damageDealt = if (localIsPlayer1) state.p1.totalDamageDealt else state.p2.totalDamageDealt,
            coinsEarned = serverCoins?.toInt() ?: if (isDrawOrDispute && serverMatch == null) 0 else rawSummary.coinsEarned,
            xpEarned = serverXp?.toInt() ?: if (isDrawOrDispute && serverMatch == null) 0 else rawSummary.xpEarned,
            rankDelta = serverRankDelta?.toInt() ?: if (isDrawOrDispute) 0 else rawSummary.rankDelta,
            finishReason = finishReason,
            authoritativeWinnerUid = authoritativeWinnerUid,
            lastRoundOutcome = serverMatch?.lastRoundOutcome ?: state.authoritativeLastRoundOutcome
        )
        _outcomeSummary.value = summary
        onMatchFinishedCallback(summary)
    }

    /** Test/UI helper to apply authoritative online countdown or finish deterministically without network. */
    fun syncOnlineCountdownForTesting(bothReady: Boolean, elapsedSinceStartMs: Long?) {
        bothPlayersReady = bothReady
        countdownStartedAtMs = elapsedSinceStartMs?.let { wallClockMs() - it }
        val cur = _battleState.value ?: return
        _battleState.value = engine.applySynchronizedCountdown(cur, bothReady, elapsedSinceStartMs)
    }

    fun applyAuthoritativeOnlineResultForTesting(
        winnerUid: String?,
        p1RoundWins: Int,
        p2RoundWins: Int,
        finishReason: String = "ko",
        lastRoundOutcome: String? = null
    ) {
        val cur = _battleState.value ?: return
        val winnerSlot = when {
            winnerUid == null -> 0
            (winnerUid == localUid && localIsPlayer1) || (winnerUid != localUid && !localIsPlayer1) -> 1
            else -> 2
        }
        val finished = engine.applyAuthoritativeMatchFinish(
            state = cur,
            winnerSlot = winnerSlot,
            winnerUid = winnerUid,
            p1RoundWins = p1RoundWins,
            p2RoundWins = p2RoundWins,
            finishReason = finishReason,
            lastRoundOutcome = lastRoundOutcome
        )
        _battleState.value = finished
        emitOutcomeOnce(finished, winnerSlot, winnerUid, finishReason)
    }

    fun forfeitActiveOnlineMatch() {
        val activeId = onlineMatchId ?: return
        val repo = repository ?: return
        if (outcomeReported) return
        viewModelScope.launch {
            repo.forfeitMatch(activeId)
        }
    }

    private fun resetPendingActionFlags() {
        pendingJump = false
        pendingJumpAttack = false
        pendingNormal = false
        pendingHeavy = false
        pendingSpecial = false
        pendingDodge = false
        pendingSkill1 = false
        pendingSkill2 = false
        pendingRunDash = false
        pendingAttackVariant = AttackVariant.NEUTRAL
        joystickUpArmed = true
        forwardTapArmed = true
        forwardTapReleasedSinceMs = -10_000L
        lastForwardTapDir = 0
    }

    private fun forwardSignTowardOpponent(state: BattleState?): Int {
        val current = state ?: return if (localIsPlayer1) 1 else -1
        val local = if (localIsPlayer1) current.p1 else current.p2
        val opp = if (localIsPlayer1) current.p2 else current.p1
        return if (opp.x >= local.x) 1 else -1
    }

    private fun isHoldingForwardTowardOpponent(state: BattleState?): Boolean {
        val current = state ?: return false
        val forwardSign = forwardSignTowardOpponent(current)
        val joyX = _joystickVector.value.first
        val holdingRight = currentInput.moveRight || joyX > 0.35f
        val holdingLeft = currentInput.moveLeft || joyX < -0.35f
        return if (forwardSign > 0) holdingRight && !holdingLeft else holdingLeft && !holdingRight
    }

    private fun isHoldingBackTowardOpponent(state: BattleState?): Boolean {
        val current = state ?: return false
        val forwardSign = forwardSignTowardOpponent(current)
        val joyX = _joystickVector.value.first
        val holdingRight = currentInput.moveRight || joyX > 0.35f
        val holdingLeft = currentInput.moveLeft || joyX < -0.35f
        return if (forwardSign > 0) holdingLeft && !holdingRight else holdingRight && !holdingLeft
    }

    private fun isHoldingDown(): Boolean {
        return currentInput.moveDown || _joystickVector.value.second > 0.45f
    }

    private fun localFighter(state: BattleState?) =
        if (state == null) null else if (localIsPlayer1) state.p1 else state.p2

    /** Read-only snapshot of queued input + directional state for deterministic testing. */
    fun currentInputSnapshot(): BattleInputState = currentInput.copy(
        jumpPressed = pendingJump,
        jumpAttackPressed = pendingJumpAttack,
        normalPressed = pendingNormal,
        heavyPressed = pendingHeavy,
        specialPressed = pendingSpecial,
        dodgePressed = pendingDodge,
        skill1Pressed = pendingSkill1,
        skill2Pressed = pendingSkill2,
        runDashPressed = pendingRunDash,
        attackVariant = pendingAttackVariant
    )

    fun onJoystickChanged(xNorm: Float, yNorm: Float) {
        val cx = xNorm.coerceIn(-1f, 1f)
        val cy = yNorm.coerceIn(-1f, 1f)
        _joystickVector.value = Pair(cx, cy)
        currentInput = currentInput.copy(
            moveLeft = cx < -0.18f,
            moveRight = cx > 0.18f,
            moveDown = cy > 0.45f,
            moveUp = cy < -0.45f
        )
        // UP, UP+FORWARD, and UP+BACK trigger jump cleanly without firing accidental attacks
        if (cy < -0.62f && joystickUpArmed) {
            joystickUpArmed = false
            pendingJump = true
        } else if (cy > -0.38f) {
            joystickUpArmed = true
        }

        // Double-tap forward triggers Run / Dash for all 10 fighters
        val current = _battleState.value
        val forwardSign = forwardSignTowardOpponent(current)
        val now = clockMs()
        if (cx * forwardSign > 0.45f) {
            if (forwardTapArmed) {
                forwardTapArmed = false
                if ((now - forwardTapReleasedSinceMs) in 0L..280L && lastForwardTapDir == forwardSign) {
                    pendingRunDash = true
                    forwardTapReleasedSinceMs = -10_000L
                } else {
                    lastForwardTapDir = forwardSign
                }
            }
        } else if (kotlin.math.abs(cx) < 0.22f) {
            if (!forwardTapArmed) {
                forwardTapArmed = true
                forwardTapReleasedSinceMs = now
            }
        }
    }

    fun onButtonAPressedChanged(pressed: Boolean) {
        _pressedButtons.value = _pressedButtons.value.copy(a = pressed)
        if (!pressed) return
        val now = clockMs()
        lastPressAMs = now
        if ((now - lastPressBMs) in 0L..SIMULTANEOUS_TOLERANCE_MS) {
            triggerSuperActivationCheck()
        } else {
            val current = _battleState.value
            pendingJumpAttack = true
            pendingAttackVariant = when {
                isHoldingForwardTowardOpponent(current) -> AttackVariant.AERIAL_FORWARD
                isHoldingBackTowardOpponent(current) -> AttackVariant.AERIAL_BACK
                else -> AttackVariant.NEUTRAL
            }
        }
    }

    fun onButtonBPressedChanged(pressed: Boolean) {
        _pressedButtons.value = _pressedButtons.value.copy(b = pressed)
        if (!pressed) return
        val now = clockMs()
        lastPressBMs = now
        if ((now - lastPressAMs) in 0L..SIMULTANEOUS_TOLERANCE_MS) {
            triggerSuperActivationCheck()
        } else {
            val current = _battleState.value
            val local = localFighter(current)
            when {
                isHoldingForwardTowardOpponent(current) && (local?.skill2CooldownSec ?: 0f) <= 0f -> {
                    pendingSkill2 = true
                    pendingAttackVariant = AttackVariant.FORWARD
                }
                isHoldingForwardTowardOpponent(current) -> {
                    pendingHeavy = true
                    pendingAttackVariant = AttackVariant.FORWARD
                }
                isHoldingDown() -> {
                    pendingHeavy = true
                    pendingAttackVariant = AttackVariant.LOW
                }
                isHoldingBackTowardOpponent(current) -> {
                    pendingHeavy = true
                    pendingAttackVariant = AttackVariant.BACK_COUNTER
                }
                else -> {
                    pendingHeavy = true
                    pendingAttackVariant = AttackVariant.NEUTRAL
                }
            }
        }
    }

    fun onButtonCPressedChanged(pressed: Boolean) {
        _pressedButtons.value = _pressedButtons.value.copy(c = pressed)
        if (!pressed) return
        val current = _battleState.value
        val local = localFighter(current)
        when {
            isHoldingForwardTowardOpponent(current) && (local?.skill1CooldownSec ?: 0f) <= 0f -> {
                pendingSkill1 = true
                pendingAttackVariant = AttackVariant.FORWARD
            }
            isHoldingForwardTowardOpponent(current) -> {
                pendingNormal = true
                pendingAttackVariant = AttackVariant.FORWARD
            }
            isHoldingDown() -> {
                pendingNormal = true
                pendingAttackVariant = AttackVariant.LOW
            }
            isHoldingBackTowardOpponent(current) -> {
                pendingNormal = true
                pendingAttackVariant = AttackVariant.BACK_COUNTER
            }
            else -> {
                pendingNormal = true
                pendingAttackVariant = AttackVariant.NEUTRAL
            }
        }
    }

    fun onButtonDPressedChanged(pressed: Boolean) {
        _pressedButtons.value = _pressedButtons.value.copy(d = pressed)
        if (pressed) {
            pendingDodge = true
        }
    }

    private fun triggerSuperActivationCheck() {
        val current = _battleState.value
        val localFighter = if (current == null) null else if (localIsPlayer1) current.p1 else current.p2
        val meter = localFighter?.superMeter ?: 0
        if (meter >= BattleEngine.SUPER_ACTIVATION_COST) {
            pendingSpecial = true
            _superNoticeBanner.value = null
        } else {
            pendingSpecial = true // Engine will also emit NEED 50% SUPER on next step
            showSuperInsufficientNotice()
        }
    }

    private fun showSuperInsufficientNotice() {
        _superNoticeBanner.value = "NEED 50% SUPER"
        noticeClearJob?.cancel()
        noticeClearJob = viewModelScope.launch {
            delay(1400L)
            _superNoticeBanner.value = null
        }
    }

    /** Utility for deterministic testing & debugging of meter state on current battle. */
    fun setDebugSuperMeterForTesting(percent: Int) {
        val cur = _battleState.value ?: return
        val clamped = percent.coerceIn(0, 100)
        _battleState.value = if (localIsPlayer1) {
            cur.copy(p1 = cur.p1.copy(superMeter = clamped))
        } else {
            cur.copy(p2 = cur.p2.copy(superMeter = clamped))
        }
    }

    fun setMoveLeft(held: Boolean) {
        currentInput = currentInput.copy(moveLeft = held)
    }

    fun setMoveRight(held: Boolean) {
        currentInput = currentInput.copy(moveRight = held)
    }

    fun setBlockHeld(held: Boolean) {
        currentInput = currentInput.copy(blockHeld = held)
    }

    fun triggerJump() { pendingJump = true }
    fun triggerJumpAttack() { pendingJumpAttack = true }
    fun triggerNormalAttack() { pendingNormal = true }
    fun triggerHeavyAttack() { pendingHeavy = true }
    fun triggerSpecialAttack() { triggerSuperActivationCheck() }
    fun triggerDodge() { pendingDodge = true }
    fun triggerSkill1() { pendingSkill1 = true }
    fun triggerSkill2() { pendingSkill2 = true }
    fun triggerRunDash() { pendingRunDash = true }

    fun toggleTrainingAutoBlock() {
        val cur = _battleState.value ?: return
        _battleState.value = cur.copy(trainingDummyAutoBlock = !cur.trainingDummyAutoBlock)
    }

    fun resetTrainingPositions() {
        val cur = _battleState.value ?: return
        _battleState.value = cur.copy(
            p1 = cur.p1.copy(x = BattleEngine.P1_START_X, y = 0f, hp = cur.p1.maxHp, superMeter = 100),
            p2 = cur.p2.copy(x = BattleEngine.P2_START_X, y = 0f, hp = cur.p2.maxHp, superMeter = 100),
            projectiles = emptyList()
        )
    }

    fun togglePause() {
        _isPaused.value = !_isPaused.value
    }

    fun stopBattle() {
        loopJob?.cancel()
        loopJob = null
        onlineSyncJob?.cancel()
        onlineSyncJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        noticeClearJob?.cancel()
        noticeClearJob = null
    }

    override fun onCleared() {
        super.onCleared()
        stopBattle()
    }
}
