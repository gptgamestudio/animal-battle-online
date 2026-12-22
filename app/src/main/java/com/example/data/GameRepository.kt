package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.battle.FighterActionState
import com.example.battle.MatchOutcomeSummary
import com.example.model.AnimalId
import com.example.model.AppConfig
import com.example.model.ArenaStage
import com.example.model.BattleRecord
import com.example.model.ChallengeInvite
import com.example.model.GameMode
import com.example.model.LeaderboardEntry
import com.example.model.ModerationStatus
import com.example.model.OnlineMatch
import com.example.model.PresenceEntry
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlin.math.max
import kotlin.math.min

data class ActiveMatchCheckResult(
    val active: Boolean,
    val match: OnlineMatch? = null,
    val serverNowMs: Long? = null,
    val finishedMatch: OnlineMatch? = null
)

data class AcquiredSessionEpoch(
    val resumed: Boolean,
    val epoch: Long? = null,
    val minSeq: Long? = null,
    val match: OnlineMatch? = null,
    val serverNowMs: Long? = null,
    val finishedMatch: OnlineMatch? = null
)

data class HeartbeatResult(
    val active: Boolean,
    val action: String,
    val serverNowMs: Long
)

data class RoundKoReportResult(
    val status: String,
    val waitMs: Long? = null,
    val retryAfterMs: Long? = null,
    val roundNumber: Int? = null
)

data class TimeOverClaimResult(
    val status: String,
    val remainingMs: Long? = null,
    val retryAfterMs: Long? = null,
    val roundNumber: Int? = null
)

data class DisconnectClaimResult(
    val status: String,
    val remainingGraceMs: Long? = null
)

data class AccountDeletionResult(
    val deleted: Boolean,
    val battlesDeleted: Long,
    val authUserDeleted: Boolean
)

class ReauthRequiredException(message: String = "Recent Google verification required.") : Exception(message)

interface GameRepositoryContract {
    fun observeUserProfile(userId: String): Flow<UserProfile?>
    fun observeBattleHistory(userId: String): Flow<List<BattleRecord>>
    fun observeOnlinePlayers(): Flow<List<PresenceEntry>>
    fun observeIncomingInvites(userId: String): Flow<List<ChallengeInvite>>
    fun observeLeaderboard(): Flow<List<LeaderboardEntry>>
    fun observeMatch(matchId: String): Flow<OnlineMatch?>
    suspend fun ensureUserProfile(defaultDisplayName: String?): Result<UserProfile>
    suspend fun syncPresence(profile: UserProfile, status: String, currentMatchId: String?): Result<Unit>
    suspend fun selectAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit>
    suspend fun unlockAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit>
    suspend fun upgradeAnimalStat(profile: UserProfile, animalId: AnimalId, statKey: String): Result<Unit>
    suspend fun recordCompletedBattle(
        profile: UserProfile,
        playerAnimal: AnimalId,
        opponentName: String,
        opponentAnimal: AnimalId,
        stage: ArenaStage,
        mode: GameMode,
        summary: MatchOutcomeSummary
    ): Result<Unit>
    suspend fun findOrCreateMatchmaking(
        profile: UserProfile,
        mode: GameMode,
        stage: ArenaStage,
        excludeMatchId: String? = null
    ): Result<Pair<OnlineMatch, Boolean>>
    suspend fun createPrivateRoom(
        profile: UserProfile,
        stage: ArenaStage,
        invitedUid: String? = null
    ): Result<OnlineMatch>
    suspend fun joinPrivateRoom(profile: UserProfile, rawCode: String): Result<OnlineMatch>
    suspend fun sendChallengeInvite(
        profile: UserProfile,
        target: PresenceEntry,
        stage: ArenaStage
    ): Result<OnlineMatch>
    suspend fun respondToInvite(
        invite: ChallengeInvite,
        profile: UserProfile,
        accept: Boolean
    ): Result<OnlineMatch?>
    suspend fun abandonWaitingMatch(matchId: String, profile: UserProfile): Result<Unit>
    suspend fun getActiveMatch(): Result<ActiveMatchCheckResult>
    suspend fun acquireMatchSessionEpoch(matchId: String): Result<AcquiredSessionEpoch>
    suspend fun getModerationStatus(): Result<ModerationStatus>
    suspend fun deleteUserAccount(confirmationPhrase: String): Result<AccountDeletionResult>
    fun observeAppConfig(): Flow<AppConfig> = flowOf(AppConfig())
    suspend fun updateAppConfig(
        autoArenaDefault: Boolean,
        newFeaturesEnabled: Boolean,
        maintenanceMode: Boolean,
        allowedStages: List<ArenaStage> = ArenaStage.entries
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Owner config updates require live Firebase."))
}

class GameRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth? = null,
    private val functionsProvider: () -> FirebaseFunctions = { FirebaseFunctions.getInstance(DEFAULT_FUNCTIONS_REGION) }
) : GameRepositoryContract {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        auth = null,
        functionsProvider = {
            FirebaseFunctions.getInstance(
                context.applicationContext.getString(R.string.abo_functions_region)
            )
        }
    )

    companion object {
        const val DEFAULT_FUNCTIONS_REGION = "asia-east1"
    }

    private fun currentAuth(): FirebaseAuth = auth ?: Firebase.auth

    private fun requireUserId(): String {
        return currentAuth().currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeName(raw: String?): String {
        val cleaned = raw?.trim()?.take(36)
        return if (cleaned.isNullOrBlank()) "ApexFighter" else cleaned
    }

    private suspend fun callFunction(name: String, data: Map<String, Any?> = emptyMap()): Map<String, Any?> {
        val result = functionsProvider()
            .getHttpsCallable(name)
            .call(data)
            .await()
        val raw = result.getData() as? Map<*, *> ?: return emptyMap()
        val normalized = HashMap<String, Any?>(raw.size)
        for ((k, v) in raw) {
            if (k is String) normalized[k] = v
        }
        return normalized
    }

    override fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    override fun observeBattleHistory(userId: String): Flow<List<BattleRecord>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/battles"
        emitAll(
            db.collection("users").document(userId).collection("battles")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(25)
                .snapshots()
                .map { snap ->
                    snap.toObjects(BattleRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override fun observeOnlinePlayers(): Flow<List<PresenceEntry>> = flow {
        val uid = requireUserId()
        val path = "presence"
        emitAll(
            db.collection("presence")
                .whereEqualTo("lobbyVisible", true)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PresenceEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.rankPoints }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    override fun observeIncomingInvites(userId: String): Flow<List<ChallengeInvite>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "invites"
        emitAll(
            db.collection("invites")
                .whereEqualTo("toUid", userId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChallengeInvite::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.status == "pending" }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override fun observeLeaderboard(): Flow<List<LeaderboardEntry>> = flow {
        val uid = requireUserId()
        val path = "leaderboard"
        emitAll(
            db.collection("leaderboard")
                .whereGreaterThanOrEqualTo("rankPoints", 0)
                .orderBy("rankPoints", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snap ->
                    snap.toObjects(LeaderboardEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    override fun observeMatch(matchId: String): Flow<OnlineMatch?> = flow {
        val uid = requireUserId()
        val path = "matches/$matchId"
        emitAll(
            db.collection("matches").document(matchId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(OnlineMatch::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    override fun observeAppConfig(): Flow<AppConfig> = flow {
        val uid = requireUserId()
        val path = "appConfig/global"
        emitAll(
            db.collection("appConfig").document("global")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        AppConfig()
                    } else {
                        snap.toObject(AppConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: AppConfig()
                    }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, uid)
                    emit(AppConfig())
                }
        )
    }

    override suspend fun updateAppConfig(
        autoArenaDefault: Boolean,
        newFeaturesEnabled: Boolean,
        maintenanceMode: Boolean,
        allowedStages: List<ArenaStage>
    ): Result<Unit> {
        val user = currentAuth().currentUser
            ?: return Result.failure(IllegalStateException("Unauthenticated"))
        if (!OwnerAccess.isAuthorizedOwner(user)) {
            return Result.failure(SecurityException("Only the verified owner account (${OwnerAccess.OWNER_EMAIL}) can change app settings."))
        }
        val cleanStages = allowedStages.distinct().ifEmpty { ArenaStage.entries }.map { it.name }
        val payload = hashMapOf<String, Any>(
            "autoArenaDefault" to autoArenaDefault,
            "allowedStages" to cleanStages,
            "newFeaturesEnabled" to newFeaturesEnabled,
            "maintenanceMode" to maintenanceMode,
            "updatedByEmail" to OwnerAccess.OWNER_EMAIL,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        return try {
            db.collection("appConfig").document("global")
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFlowError(e, OperationType.UPDATE, "appConfig/global", user.uid)
            Result.failure(e)
        }
    }

    override suspend fun ensureUserProfile(defaultDisplayName: String?): Result<UserProfile> {
        val uid = currentAuth().currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        return try {
            val res = callFunction("aboEnsureProfile")
            val profileMap = res["profile"] as? Map<*, *>
            val parsed = if (profileMap != null) {
                parseUserProfile(uid, profileMap, defaultDisplayName)
            } else {
                val snap = db.collection("users").document(uid).get().await()
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: UserProfile(id = uid, userId = uid, displayName = sanitizeName(defaultDisplayName))
            }
            syncPresence(parsed, status = "online", currentMatchId = null)
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "aboEnsureProfile")
            Result.failure(e)
        }
    }

    /**
     * Presence updates are restricted by firestore.rules to ONLY ['status', 'lobbyVisible', 'updatedAt']
     * with status in ['online', 'offline'] and only when not locked in_battle by server.
     */
    override suspend fun syncPresence(profile: UserProfile, status: String, currentMatchId: String?): Result<Unit> {
        val uid = currentAuth().currentUser?.uid ?: return Result.failure(IllegalStateException("Unauthenticated"))
        if (status != "online" && status != "offline") {
            return Result.success(Unit)
        }
        val path = "presence/$uid"
        return try {
            val payload = mapOf(
                "status" to status,
                "lobbyVisible" to (status != "offline"),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("presence").document(uid).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.NOT_FOUND,
                FirebaseFirestoreException.Code.FAILED_PRECONDITION,
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                    Log.d("GameRepository", "Presence update skipped ($status) on $path: ${e.code}")
                    Result.success(Unit)
                }
                else -> {
                    handleFirestoreError(e, OperationType.UPDATE, path)
                    Result.failure(e)
                }
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun selectAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit> {
        return try {
            requireUserId()
            require(profile.hasUnlocked(animalId)) { "Animal must be unlocked before selection" }
            callFunction(
                "aboUpdateProfileCustomization",
                mapOf("selectedAnimal" to animalId.name)
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboUpdateProfileCustomization")
            Result.failure(e)
        }
    }

    suspend fun updateDisplayName(displayName: String): Result<String> {
        return try {
            requireUserId()
            val cleaned = sanitizeName(displayName)
            val res = callFunction(
                "aboUpdateProfileCustomization",
                mapOf("displayName" to cleaned)
            )
            Result.success((res["displayName"] as? String) ?: cleaned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboUpdateProfileCustomization")
            Result.failure(e)
        }
    }

    override suspend fun unlockAnimal(profile: UserProfile, animalId: AnimalId): Result<Unit> {
        return try {
            requireUserId()
            require(!profile.hasUnlocked(animalId)) { "Fighter already unlocked" }
            callFunction(
                "aboUnlockAnimal",
                mapOf("animalId" to animalId.name)
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboUnlockAnimal")
            Result.failure(e)
        }
    }

    override suspend fun upgradeAnimalStat(profile: UserProfile, animalId: AnimalId, statKey: String): Result<Unit> {
        return try {
            requireUserId()
            require(statKey in listOf("hp", "atk", "def", "spd")) { "Invalid stat key" }
            require(profile.hasUnlocked(animalId)) { "Unlock this fighter first" }
            callFunction(
                "aboUpgradeAnimalStat",
                mapOf("animalId" to animalId.name, "statKey" to statKey)
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboUpgradeAnimalStat")
            Result.failure(e)
        }
    }

    /**
     * Records offline VS_AI rewards via server callable aboRecordAiBattle.
     * Online modes (RANKED / CASUAL / PRIVATE_ROOM) are settled strictly server-side; never call this for online.
     */
    override suspend fun recordCompletedBattle(
        profile: UserProfile,
        playerAnimal: AnimalId,
        opponentName: String,
        opponentAnimal: AnimalId,
        stage: ArenaStage,
        mode: GameMode,
        summary: MatchOutcomeSummary
    ): Result<Unit> {
        if (mode != GameMode.VS_AI) return Result.success(Unit)
        return try {
            requireUserId()
            callFunction(
                "aboRecordAiBattle",
                mapOf(
                    "playerAnimal" to playerAnimal.name,
                    "opponentName" to sanitizeName(opponentName),
                    "opponentAnimal" to opponentAnimal.name,
                    "stage" to stage.name,
                    "won" to summary.p1Won,
                    "roundsScore" to "${summary.p1Rounds}-${summary.p2Rounds}",
                    "mode" to "VS_AI"
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "aboRecordAiBattle")
            Result.failure(e)
        }
    }

    suspend fun abandonStaleWaitingMatches(uid: String): Result<Unit> {
        // Server queue & room callables clean up stale waiting matches transactionally.
        return Result.success(Unit)
    }

    override suspend fun findOrCreateMatchmaking(
        profile: UserProfile,
        mode: GameMode,
        stage: ArenaStage,
        excludeMatchId: String?
    ): Result<Pair<OnlineMatch, Boolean>> {
        val wireMode = when (mode) {
            GameMode.ONLINE_RANKED -> "ranked"
            GameMode.ONLINE_CASUAL -> "casual"
            else -> return Result.failure(
                IllegalArgumentException("Public matchmaking only supports Ranked or Casual modes, not ${mode.name}.")
            )
        }
        val uid = requireUserId()
        return try {
            val res = callFunction(
                "aboFindOrCreatePublicMatch",
                mapOf(
                    "mode" to wireMode,
                    "stage" to stage.name,
                    "excludeMatchId" to excludeMatchId
                ).filterValues { it != null }
            )
            val matchId = (res["matchId"] as? String)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Matchmaking did not return a matchId"))
            val role = res["role"] as? String ?: "p1"
            val isP1 = role == "p1"
            val match = fetchMatchOrFallback(
                matchId = matchId,
                fallback = OnlineMatch(
                    id = matchId,
                    mode = wireMode,
                    stage = stage.name,
                    player1Uid = if (isP1) uid else "",
                    player1Name = if (isP1) sanitizeName(profile.displayName) else "",
                    player1Animal = if (isP1) AnimalId.fromWire(profile.selectedAnimal).name else AnimalId.LION.name,
                    player1Level = profile.level,
                    memberUids = listOf(uid),
                    status = if (isP1) "waiting" else "active"
                )
            )
            Result.success(match to isP1)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "aboFindOrCreatePublicMatch")
            Result.failure(e)
        }
    }

    override suspend fun createPrivateRoom(
        profile: UserProfile,
        stage: ArenaStage,
        invitedUid: String?
    ): Result<OnlineMatch> {
        val uid = requireUserId()
        return try {
            val payload = mutableMapOf<String, Any?>(
                "stage" to stage.name
            )
            if (!invitedUid.isNullOrBlank()) {
                payload["invitedUid"] = invitedUid
            }
            val res = callFunction("aboCreatePrivateRoom", payload)
            val matchId = (res["matchId"] as? String)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Failed to create private room"))
            val roomCode = res["roomCode"] as? String
            val match = fetchMatchOrFallback(
                matchId = matchId,
                fallback = OnlineMatch(
                    id = matchId,
                    mode = "private",
                    roomCode = roomCode,
                    invitedUid = invitedUid,
                    stage = stage.name,
                    player1Uid = uid,
                    player1Name = sanitizeName(profile.displayName),
                    player1Animal = AnimalId.fromWire(profile.selectedAnimal).name,
                    player1Level = profile.level,
                    memberUids = listOf(uid),
                    status = "waiting"
                )
            )
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "aboCreatePrivateRoom")
            Result.failure(e)
        }
    }

    override suspend fun joinPrivateRoom(profile: UserProfile, rawCode: String): Result<OnlineMatch> {
        val uid = requireUserId()
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        if (code.length < 4) return Result.failure(IllegalArgumentException("Enter a valid room code"))
        return try {
            val res = callFunction("aboJoinPrivateRoomByCode", mapOf("code" to code))
            val matchId = (res["matchId"] as? String)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Room $code could not be joined"))
            val match = fetchMatchOrFallback(
                matchId = matchId,
                fallback = OnlineMatch(
                    id = matchId,
                    mode = "private",
                    roomCode = code,
                    player2Uid = uid,
                    player2Name = sanitizeName(profile.displayName),
                    player2Animal = AnimalId.fromWire(profile.selectedAnimal).name,
                    player2Level = profile.level,
                    memberUids = listOf(uid),
                    status = "active"
                )
            )
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboJoinPrivateRoomByCode")
            Result.failure(e)
        }
    }

    override suspend fun sendChallengeInvite(
        profile: UserProfile,
        target: PresenceEntry,
        stage: ArenaStage
    ): Result<OnlineMatch> {
        val uid = requireUserId()
        if (target.userId == uid) return Result.failure(IllegalArgumentException("Cannot challenge yourself"))
        if (target.status == "in_battle") return Result.failure(IllegalStateException("${target.displayName} is currently in battle"))
        return try {
            val res = callFunction(
                "aboSendChallengeInvite",
                mapOf("targetUid" to target.userId, "stage" to stage.name)
            )
            val matchId = (res["matchId"] as? String)?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Invite did not return a matchId"))
            val match = fetchMatchOrFallback(
                matchId = matchId,
                fallback = OnlineMatch(
                    id = matchId,
                    mode = "private",
                    invitedUid = target.userId,
                    stage = stage.name,
                    player1Uid = uid,
                    player1Name = sanitizeName(profile.displayName),
                    player1Animal = AnimalId.fromWire(profile.selectedAnimal).name,
                    player1Level = profile.level,
                    memberUids = listOf(uid),
                    status = "waiting"
                )
            )
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "aboSendChallengeInvite")
            Result.failure(e)
        }
    }

    override suspend fun respondToInvite(
        invite: ChallengeInvite,
        profile: UserProfile,
        accept: Boolean
    ): Result<OnlineMatch?> {
        val uid = requireUserId()
        return try {
            val res = callFunction(
                "aboRespondToChallengeInvite",
                mapOf("inviteId" to invite.id, "accept" to accept)
            )
            if (!accept) return Result.success(null)
            val matchId = (res["matchId"] as? String)?.takeIf { it.isNotBlank() } ?: invite.matchId
            val match = fetchMatchOrFallback(
                matchId = matchId,
                fallback = OnlineMatch(
                    id = matchId,
                    mode = "private",
                    stage = invite.stage,
                    player2Uid = uid,
                    player2Name = sanitizeName(profile.displayName),
                    player2Animal = AnimalId.fromWire(profile.selectedAnimal).name,
                    player2Level = profile.level,
                    memberUids = listOf(invite.fromUid, uid),
                    status = "active"
                )
            )
            Result.success(match)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboRespondToChallengeInvite")
            Result.failure(e)
        }
    }

    suspend fun markPlayerReadyAndStartCountdown(matchId: String, isPlayer1: Boolean): Result<Unit> {
        return try {
            requireUserId()
            callFunction("aboMarkPlayerReady", mapOf("matchId" to matchId))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboMarkPlayerReady")
            Result.failure(e)
        }
    }

    suspend fun pushHeartbeatWithServerTime(matchId: String): Result<HeartbeatResult> {
        return try {
            requireUserId()
            val res = callFunction("aboHeartbeat", mapOf("matchId" to matchId))
            Result.success(
                HeartbeatResult(
                    active = (res["active"] as? Boolean) ?: false,
                    action = (res["action"] as? String) ?: "noop",
                    serverNowMs = (res["serverNowMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboHeartbeat")
            Result.failure(e)
        }
    }

    suspend fun pushHeartbeat(matchId: String, isPlayer1: Boolean): Result<Unit> =
        pushHeartbeatWithServerTime(matchId).map {}

    /**
     * Strictly writes ONLY caller combat telemetry fields allowed by R2 firestore.rules.
     * Round wins, roundNumber, status, winnerUid, and finishReason are server-authoritative only.
     */
    suspend fun pushCombatSlotSync(
        matchId: String,
        isPlayer1: Boolean,
        seq: Long,
        action: FighterActionState,
        x: Float,
        y: Float,
        hp: Int,
        superMeter: Int,
        epoch: Long? = null,
        maxHp: Int = 2210
    ): Result<Unit> {
        val path = "matches/$matchId"
        return try {
            requireUserId()
            val prefix = if (isPlayer1) "p1" else "p2"
            val clampedMaxHp = maxHp.coerceIn(1, 5000)
            val payload = mutableMapOf<String, Any>(
                "${prefix}Seq" to max(0L, seq),
                "${prefix}Action" to action.name,
                "${prefix}X" to x.toDouble().coerceIn(70.0, 930.0),
                "${prefix}Y" to y.toDouble().coerceIn(0.0, 1200.0),
                "${prefix}Hp" to hp.coerceIn(0, clampedMaxHp).toLong(),
                "${prefix}Super" to superMeter.coerceIn(0, 100).toLong(),
                "${prefix}LastSeenAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (epoch != null) {
                payload["${prefix}Epoch"] = epoch
            }
            db.collection("matches").document(matchId).update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                e.code == FirebaseFirestoreException.Code.FAILED_PRECONDITION
            ) {
                // Match likely settled or epoch rotated by reconnection on newer device
                Result.success(Unit)
            } else {
                handleFirestoreError(e, OperationType.UPDATE, path)
                Result.failure(e)
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun abandonWaitingMatch(matchId: String, profile: UserProfile): Result<Unit> {
        return try {
            requireUserId()
            callFunction("aboCancelWaitingMatch", mapOf("matchId" to matchId))
            syncPresence(profile, status = "online", currentMatchId = null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboCancelWaitingMatch")
            Result.failure(e)
        }
    }

    override suspend fun getActiveMatch(): Result<ActiveMatchCheckResult> {
        return try {
            requireUserId()
            val res = callFunction("aboGetActiveMatch")
            val active = (res["active"] as? Boolean) ?: false
            val activePair = onlineMatchFromDto(res["match"] as? Map<*, *>)
            val finishedPair = onlineMatchFromDto(res["finishedMatch"] as? Map<*, *>)
            Result.success(
                ActiveMatchCheckResult(
                    active = active,
                    match = activePair?.first,
                    serverNowMs = activePair?.second,
                    finishedMatch = finishedPair?.first
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "aboGetActiveMatch")
            Result.failure(e)
        }
    }

    override suspend fun acquireMatchSessionEpoch(matchId: String): Result<AcquiredSessionEpoch> {
        return try {
            requireUserId()
            val res = callFunction("aboAcquireMatchSessionEpoch", mapOf("matchId" to matchId))
            val resumed = (res["resumed"] as? Boolean) ?: false
            val activePair = onlineMatchFromDto(res["match"] as? Map<*, *>)
            val finishedPair = onlineMatchFromDto(res["finishedMatch"] as? Map<*, *>)
            Result.success(
                AcquiredSessionEpoch(
                    resumed = resumed,
                    epoch = (res["epoch"] as? Number)?.toLong(),
                    minSeq = (res["minSeq"] as? Number)?.toLong(),
                    match = activePair?.first,
                    serverNowMs = activePair?.second,
                    finishedMatch = finishedPair?.first
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboAcquireMatchSessionEpoch")
            Result.failure(e)
        }
    }

    suspend fun reportRoundKo(
        matchId: String,
        roundNumber: Int,
        claim: String
    ): Result<RoundKoReportResult> {
        return try {
            requireUserId()
            val res = callFunction(
                "aboReportRoundKo",
                mapOf(
                    "matchId" to matchId,
                    "roundNumber" to roundNumber.coerceIn(1, 3),
                    "claim" to claim
                )
            )
            Result.success(
                RoundKoReportResult(
                    status = (res["status"] as? String) ?: "recorded",
                    waitMs = (res["waitMs"] as? Number)?.toLong(),
                    retryAfterMs = (res["retryAfterMs"] as? Number)?.toLong(),
                    roundNumber = (res["roundNumber"] as? Number)?.toInt()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboReportRoundKo")
            Result.failure(e)
        }
    }

    suspend fun claimTimeOver(matchId: String, roundNumber: Int): Result<TimeOverClaimResult> {
        return try {
            requireUserId()
            val res = callFunction(
                "aboClaimTimeOver",
                mapOf(
                    "matchId" to matchId,
                    "roundNumber" to roundNumber.coerceIn(1, 3)
                )
            )
            Result.success(
                TimeOverClaimResult(
                    status = (res["status"] as? String) ?: "timer_pending",
                    remainingMs = (res["remainingMs"] as? Number)?.toLong(),
                    retryAfterMs = (res["retryAfterMs"] as? Number)?.toLong(),
                    roundNumber = (res["roundNumber"] as? Number)?.toInt()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboClaimTimeOver")
            Result.failure(e)
        }
    }

    suspend fun claimOpponentDisconnect(matchId: String): Result<DisconnectClaimResult> {
        return try {
            requireUserId()
            val res = callFunction("aboClaimOpponentDisconnect", mapOf("matchId" to matchId))
            Result.success(
                DisconnectClaimResult(
                    status = (res["status"] as? String) ?: "still_connected",
                    remainingGraceMs = (res["remainingGraceMs"] as? Number)?.toLong()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboClaimOpponentDisconnect")
            Result.failure(e)
        }
    }

    suspend fun forfeitMatch(matchId: String): Result<Unit> {
        return try {
            requireUserId()
            callFunction("aboForfeitMatch", mapOf("matchId" to matchId))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "aboForfeitMatch")
            Result.failure(e)
        }
    }

    override suspend fun getModerationStatus(): Result<ModerationStatus> {
        return try {
            requireUserId()
            val res = callFunction("aboGetModerationStatus")
            Result.success(parseModerationStatus(res))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "aboGetModerationStatus")
            Result.failure(e)
        }
    }

    override suspend fun deleteUserAccount(confirmationPhrase: String): Result<AccountDeletionResult> {
        return try {
            requireUserId()
            val res = callFunction(
                "aboDeleteUserAccount",
                mapOf("confirmationPhrase" to confirmationPhrase)
            )
            Result.success(
                AccountDeletionResult(
                    deleted = (res["deleted"] as? Boolean) == true,
                    battlesDeleted = (res["battlesDeleted"] as? Number)?.toLong() ?: 0L,
                    authUserDeleted = (res["authUserDeleted"] as? Boolean) == true
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFunctionsException) {
            val isReauth = e.code == FirebaseFunctionsException.Code.FAILED_PRECONDITION &&
                (e.message?.contains("REAUTH_REQUIRED", ignoreCase = true) == true ||
                    e.details?.toString()?.contains("REAUTH_REQUIRED", ignoreCase = true) == true)
            if (isReauth) {
                Result.failure(ReauthRequiredException())
            } else {
                handleFirestoreError(e, OperationType.DELETE, "aboDeleteUserAccount")
                Result.failure(e)
            }
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "aboDeleteUserAccount")
            Result.failure(e)
        }
    }

    private suspend fun fetchMatchOrFallback(matchId: String, fallback: OnlineMatch): OnlineMatch {
        return try {
            val snap = db.collection("matches").document(matchId).get().await()
            if (snap.exists()) {
                snap.toObject(OnlineMatch::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: fallback
            } else {
                fallback
            }
        } catch (_: Exception) {
            fallback
        }
    }

    private fun handleFlowError(error: Throwable, op: OperationType, path: String, expectedUid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && currentAuth().currentUser?.uid == expectedUid) {
            handleFirestoreError(ex, op, path)
        }
    }
}

internal fun parseModerationStatus(map: Map<*, *>): ModerationStatus =
    ModerationStatus(
        rankedRestricted = (map["rankedRestricted"] as? Boolean) == true,
        cooldownUntilMs = (map["cooldownUntilMs"] as? Number)?.toLong(),
        disputeNotice = (map["disputeNotice"] as? Boolean) == true,
        caseReferenceId = map["caseReferenceId"] as? String,
        reasonSummary = (map["reasonSummary"] as? String) ?: "",
        supportContact = (map["supportContact"] as? String) ?: ""
    )

internal fun onlineMatchFromDto(map: Map<*, *>?): Pair<OnlineMatch, Long?>? {
    if (map == null) return null
    fun msToTimestamp(key: String): Timestamp? {
        val ms = (map[key] as? Number)?.toLong() ?: return null
        return Timestamp(ms / 1000L, ((ms % 1000L) * 1_000_000L).toInt())
    }
    fun longMap(key: String): Map<String, Long>? {
        val raw = map[key] as? Map<*, *> ?: return null
        val out = LinkedHashMap<String, Long>(raw.size)
        for ((k, v) in raw) {
            if (k is String && v is Number) {
                out[k] = v.toLong()
            }
        }
        return out
    }
    val memberUids = (map["memberUids"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
    val serverNowMs = (map["serverNowMs"] as? Number)?.toLong()
    val match = OnlineMatch(
        id = (map["id"] as? String) ?: "",
        mode = (map["mode"] as? String) ?: "casual",
        roomCode = map["roomCode"] as? String,
        invitedUid = map["invitedUid"] as? String,
        stage = (map["stage"] as? String) ?: ArenaStage.SAVANNA.name,
        player1Uid = (map["player1Uid"] as? String) ?: "",
        player1Name = (map["player1Name"] as? String) ?: "",
        player1Animal = (map["player1Animal"] as? String) ?: AnimalId.LION.name,
        player1Level = (map["player1Level"] as? Number)?.toLong() ?: 1L,
        player2Uid = map["player2Uid"] as? String,
        player2Name = map["player2Name"] as? String,
        player2Animal = map["player2Animal"] as? String,
        player2Level = (map["player2Level"] as? Number)?.toLong(),
        memberUids = memberUids,
        status = (map["status"] as? String) ?: "waiting",
        roundNumber = (map["roundNumber"] as? Number)?.toLong() ?: 1L,
        p1RoundWins = (map["p1RoundWins"] as? Number)?.toLong() ?: 0L,
        p2RoundWins = (map["p2RoundWins"] as? Number)?.toLong() ?: 0L,
        p1Seq = (map["p1Seq"] as? Number)?.toLong() ?: 0L,
        p1Action = (map["p1Action"] as? String) ?: "IDLE",
        p1X = (map["p1X"] as? Number)?.toDouble() ?: 260.0,
        p1Y = (map["p1Y"] as? Number)?.toDouble() ?: 0.0,
        p1Hp = (map["p1Hp"] as? Number)?.toLong() ?: 1050L,
        p1Super = (map["p1Super"] as? Number)?.toLong() ?: 0L,
        p2Seq = (map["p2Seq"] as? Number)?.toLong() ?: 0L,
        p2Action = (map["p2Action"] as? String) ?: "IDLE",
        p2X = (map["p2X"] as? Number)?.toDouble() ?: 740.0,
        p2Y = (map["p2Y"] as? Number)?.toDouble() ?: 0.0,
        p2Hp = (map["p2Hp"] as? Number)?.toLong() ?: 1050L,
        p2Super = (map["p2Super"] as? Number)?.toLong() ?: 0L,
        p1Ready = (map["p1Ready"] as? Boolean) == true,
        p2Ready = (map["p2Ready"] as? Boolean) == true,
        countdownStartedAt = msToTimestamp("countdownStartedAtMs"),
        finishReason = map["finishReason"] as? String,
        winnerUid = map["winnerUid"] as? String,
        schemaVersion = (map["schemaVersion"] as? Number)?.toLong(),
        p1Epoch = (map["p1Epoch"] as? Number)?.toLong(),
        p2Epoch = (map["p2Epoch"] as? Number)?.toLong(),
        enforceEpochInSync = map["enforceEpochInSync"] as? Boolean,
        p1Upgrades = longMap("p1Upgrades"),
        p2Upgrades = longMap("p2Upgrades"),
        p1MaxHp = (map["p1MaxHp"] as? Number)?.toLong(),
        p2MaxHp = (map["p2MaxHp"] as? Number)?.toLong(),
        round1StartedAt = msToTimestamp("round1StartedAtMs"),
        round2StartedAt = msToTimestamp("round2StartedAtMs"),
        round3StartedAt = msToTimestamp("round3StartedAtMs"),
        lastRoundOutcome = map["lastRoundOutcome"] as? String,
        serverP1Coins = (map["serverP1Coins"] as? Number)?.toLong(),
        serverP2Coins = (map["serverP2Coins"] as? Number)?.toLong(),
        serverP1Xp = (map["serverP1Xp"] as? Number)?.toLong(),
        serverP2Xp = (map["serverP2Xp"] as? Number)?.toLong(),
        serverP1RankDelta = (map["serverP1RankDelta"] as? Number)?.toLong(),
        serverP2RankDelta = (map["serverP2RankDelta"] as? Number)?.toLong()
    )
    return match to serverNowMs
}

private fun parseUserProfile(uid: String, map: Map<*, *>, fallbackName: String?): UserProfile {
    val unlocked = (map["unlockedAnimals"] as? List<*>)?.mapNotNull { it as? String }
        ?: listOf(AnimalId.LION.name, AnimalId.TIGER.name, AnimalId.WOLF.name)
    val rawUpgrades = map["animalUpgrades"] as? Map<*, *>
    val upgrades = HashMap<String, Long>()
    if (rawUpgrades != null) {
        for ((k, v) in rawUpgrades) {
            if (k is String && v is Number) upgrades[k] = v.toLong()
        }
    }
    val rawName = (map["displayName"] as? String)?.trim()?.take(36)
    val displayName = if (!rawName.isNullOrBlank()) rawName else {
        fallbackName?.trim()?.take(36)?.takeIf { it.isNotBlank() } ?: "ApexFighter"
    }
    return UserProfile(
        id = uid,
        userId = (map["userId"] as? String) ?: uid,
        displayName = displayName,
        coins = (map["coins"] as? Number)?.toLong() ?: 300L,
        xp = (map["xp"] as? Number)?.toLong() ?: 0L,
        level = (map["level"] as? Number)?.toLong() ?: 1L,
        rankPoints = (map["rankPoints"] as? Number)?.toLong() ?: 1000L,
        wins = (map["wins"] as? Number)?.toLong() ?: 0L,
        losses = (map["losses"] as? Number)?.toLong() ?: 0L,
        selectedAnimal = (map["selectedAnimal"] as? String) ?: AnimalId.LION.name,
        unlockedAnimals = unlocked,
        animalUpgrades = upgrades
    )
}
