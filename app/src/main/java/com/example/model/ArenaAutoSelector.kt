package com.example.model

import kotlin.random.Random

/**
 * Automatically selects the best battle arena for a 1v1 fight using each fighter's
 * signature habitats plus variety rotation across enabled stages.
 *
 * Always returns one of the 6 valid wire [ArenaStage] values so Firestore rules
 * and Cloud Functions stay 100% compatible with zero schema changes.
 */
object ArenaAutoSelector {

    private val homeArenasByAnimal: Map<AnimalId, List<ArenaStage>> = mapOf(
        AnimalId.LION to listOf(ArenaStage.SAVANNA, ArenaStage.DESERT),
        AnimalId.TIGER to listOf(ArenaStage.JUNGLE, ArenaStage.VOLCANO),
        AnimalId.ELEPHANT to listOf(ArenaStage.SAVANNA, ArenaStage.ISLAND),
        AnimalId.GRIZZLY_BEAR to listOf(ArenaStage.ICE, ArenaStage.JUNGLE),
        AnimalId.GORILLA to listOf(ArenaStage.JUNGLE, ArenaStage.ISLAND),
        AnimalId.CROCODILE to listOf(ArenaStage.ISLAND, ArenaStage.JUNGLE),
        AnimalId.WOLF to listOf(ArenaStage.ICE, ArenaStage.DESERT),
        AnimalId.BLACK_PANTHER to listOf(ArenaStage.JUNGLE, ArenaStage.VOLCANO),
        AnimalId.HIPPOPOTAMUS to listOf(ArenaStage.ISLAND, ArenaStage.SAVANNA),
        AnimalId.RHINOCEROS to listOf(ArenaStage.SAVANNA, ArenaStage.DESERT)
    )

    fun parseAllowedStages(wireStages: List<String>?): List<ArenaStage> {
        if (wireStages.isNullOrEmpty()) return ArenaStage.entries
        val parsed = wireStages
            .mapNotNull { raw -> ArenaStage.entries.firstOrNull { it.name == raw } }
            .distinct()
        return parsed.ifEmpty { ArenaStage.entries }
    }

    fun homeArenasFor(animalId: AnimalId): List<ArenaStage> =
        homeArenasByAnimal[animalId] ?: listOf(ArenaStage.SAVANNA)

    fun pickBattleArena(
        p1Animal: AnimalId,
        p2Animal: AnimalId? = null,
        lastStage: ArenaStage? = null,
        allowedStages: List<ArenaStage> = ArenaStage.entries,
        random: Random = Random.Default
    ): ArenaStage {
        val enabled = allowedStages.distinct().ifEmpty { ArenaStage.entries }
        if (enabled.size == 1) return enabled.first()

        val candidateHomes = buildList {
            addAll(homeArenasFor(p1Animal))
            if (p2Animal != null) {
                addAll(homeArenasFor(p2Animal))
            }
        }.distinct().filter { it in enabled }

        // 75% habitat match for fighter immersion, 25% surprise rotation across any enabled arena
        val basePool = if (candidateHomes.isNotEmpty() && random.nextFloat() < 0.75f) {
            candidateHomes
        } else {
            enabled
        }

        val withoutRepeat = if (lastStage != null) basePool.filter { it != lastStage } else basePool
        val finalPool = withoutRepeat.ifEmpty {
            enabled.filter { it != lastStage }.ifEmpty { enabled }
        }
        return finalPool[random.nextInt(finalPool.size)]
    }
}
