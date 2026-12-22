package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Fighter",
    val coins: Long = 300L,
    val xp: Long = 0L,
    val level: Long = 1L,
    val rankPoints: Long = 1000L,
    val wins: Long = 0L,
    val losses: Long = 0L,
    val selectedAnimal: String = AnimalId.LION.name,
    val unlockedAnimals: List<String> = listOf(
        AnimalId.LION.name,
        AnimalId.TIGER.name,
        AnimalId.WOLF.name
    ),
    val animalUpgrades: Map<String, Long> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun upgradesFor(animalId: AnimalId): AnimalUpgradeLevels = AnimalUpgradeLevels(
        hpLevel = (animalUpgrades["${animalId.name}_hp"] ?: 0L).toInt(),
        atkLevel = (animalUpgrades["${animalId.name}_atk"] ?: 0L).toInt(),
        defLevel = (animalUpgrades["${animalId.name}_def"] ?: 0L).toInt(),
        spdLevel = (animalUpgrades["${animalId.name}_spd"] ?: 0L).toInt()
    )

    fun computedStatsFor(animalId: AnimalId): FighterComputedStats =
        FighterComputedStats(AnimalCatalog.byId(animalId), upgradesFor(animalId))

    fun hasUnlocked(animalId: AnimalId): Boolean = unlockedAnimals.contains(animalId.name)
}

@Keep
@IgnoreExtraProperties
data class BattleRecord(
    @DocumentId val id: String = "",
    val playerAnimal: String = AnimalId.LION.name,
    val opponentName: String = "CPU",
    val opponentAnimal: String = AnimalId.TIGER.name,
    val stage: String = ArenaStage.SAVANNA.name,
    val mode: String = GameMode.VS_AI.name,
    val result: String = "WIN",
    val roundsScore: String = "2-0",
    val coinsEarned: Long = 0L,
    val xpEarned: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PresenceEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Fighter",
    val animalId: String = AnimalId.LION.name,
    val rankPoints: Long = 1000L,
    val level: Long = 1L,
    val status: String = "online",
    val lobbyVisible: Boolean = true,
    val currentMatchId: String? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChallengeInvite(
    @DocumentId val id: String = "",
    val fromUid: String = "",
    val fromName: String = "",
    val fromAnimal: String = AnimalId.LION.name,
    val fromRank: Long = 1000L,
    val toUid: String = "",
    val toName: String = "",
    val stage: String = ArenaStage.SAVANNA.name,
    val mode: String = "casual",
    val matchId: String = "",
    val status: String = "pending",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OnlineMatch(
    @DocumentId val id: String = "",
    val mode: String = "casual",
    val roomCode: String? = null,
    val invitedUid: String? = null,
    val stage: String = ArenaStage.SAVANNA.name,
    val player1Uid: String = "",
    val player1Name: String = "",
    val player1Animal: String = AnimalId.LION.name,
    val player1Level: Long = 1L,
    val player2Uid: String? = null,
    val player2Name: String? = null,
    val player2Animal: String? = null,
    val player2Level: Long? = null,
    val memberUids: List<String> = emptyList(),
    val status: String = "waiting",
    val roundNumber: Long = 1L,
    val p1RoundWins: Long = 0L,
    val p2RoundWins: Long = 0L,
    val p1Seq: Long = 0L,
    val p1Action: String = "IDLE",
    val p1X: Double = 220.0,
    val p1Y: Double = 0.0,
    val p1Hp: Long = 1050L,
    val p1Super: Long = 0L,
    val p2Seq: Long = 0L,
    val p2Action: String = "IDLE",
    val p2X: Double = 780.0,
    val p2Y: Double = 0.0,
    val p2Hp: Long = 1050L,
    val p2Super: Long = 0L,
    val p1Ready: Boolean = false,
    val p2Ready: Boolean = false,
    val countdownStartedAt: Timestamp? = null,
    val p1LastSeenAt: Timestamp? = null,
    val p2LastSeenAt: Timestamp? = null,
    val finishReason: String? = null,
    val winnerUid: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
    val schemaVersion: Long? = null,
    val p1Epoch: Long? = null,
    val p2Epoch: Long? = null,
    val enforceEpochInSync: Boolean? = null,
    val p1Upgrades: Map<String, Long>? = null,
    val p2Upgrades: Map<String, Long>? = null,
    val p1MaxHp: Long? = null,
    val p2MaxHp: Long? = null,
    val joinedAt: Timestamp? = null,
    val round1StartedAt: Timestamp? = null,
    val round2StartedAt: Timestamp? = null,
    val round3StartedAt: Timestamp? = null,
    val lastRoundOutcome: String? = null,
    val koEpoch: Long? = null,
    val koClaims: Map<String, Any?>? = null,
    val nextDeadlineAt: Timestamp? = null,
    val settledAt: Timestamp? = null,
    val serverP1Coins: Long? = null,
    val serverP2Coins: Long? = null,
    val serverP1Xp: Long? = null,
    val serverP2Xp: Long? = null,
    val serverP1RankDelta: Long? = null,
    val serverP2RankDelta: Long? = null
)

@Keep
@IgnoreExtraProperties
data class ModerationStatus(
    val rankedRestricted: Boolean = false,
    val cooldownUntilMs: Long? = null,
    val disputeNotice: Boolean = false,
    val caseReferenceId: String? = null,
    val reasonSummary: String = "",
    val supportContact: String = ""
)

@Keep
@IgnoreExtraProperties
data class LeaderboardEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Fighter",
    val favoriteAnimal: String = AnimalId.LION.name,
    val rankPoints: Long = 1000L,
    val wins: Long = 0L,
    val losses: Long = 0L,
    val level: Long = 1L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppConfig(
    val autoArenaDefault: Boolean = true,
    val allowedStages: List<String> = ArenaStage.entries.map { it.name },
    val newFeaturesEnabled: Boolean = true,
    val maintenanceMode: Boolean = false,
    val updatedByEmail: String = "gptgamestudioph@gmail.com",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

