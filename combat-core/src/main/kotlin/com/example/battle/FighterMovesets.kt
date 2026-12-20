package com.example.battle

import com.example.model.AnimalId

/**
 * Pure-Kotlin per-animal combat definitions for all 10 fighters.
 * Centralizes Skill 1, Skill 2, normal/heavy frame timings, reach, armor,
 * projectile, guard-break, grapple, and multi-hit rules so BattleEngine
 * remains compact, deterministic, and balanced across the full roster.
 */
data class SkillMoveSpec(
    val durationSec: Float,
    val cooldownSec: Float,
    val activeStartProgress: Float,
    val activeEndProgress: Float,
    val reach: Float,
    val maxHeight: Float,
    val damageMultiplier: Float,
    val knockback: Float,
    val launchY: Float,
    val dashSpeedPxPerSec: Float = 0f,
    val hopVy: Float = 0f,
    val armorHits: Int = 0,
    val breaksGuard: Boolean = false,
    val isGrappleThrow: Boolean = false,
    val maxHits: Int = 1,
    val spawnsProjectile: Boolean = false,
    val projectileIsGroundWave: Boolean = false,
    val projectileSpeed: Float = 520f,
    val projectileRadius: Float = 62f,
    val projectileLifeSec: Float = 0.65f,
    val projectileColorHex: Long = 0xFFFDE047L,
    val projectileSpawnTimeSec: Float = 0.14f,
    val blinkDistance: Float = 0f
)

data class NormalMoveSpec(
    val durationSec: Float,
    val cooldownSec: Float,
    val forwardVx: Float,
    val activeStartProgress: Float,
    val activeEndProgress: Float,
    val reach: Float,
    val maxHeight: Float,
    val damageMultiplier: Float,
    val knockback: Float,
    val launchY: Float
)

data class FighterMoveProfile(
    val id: AnimalId,
    val punch: NormalMoveSpec,
    val kick: NormalMoveSpec,
    val skill1: SkillMoveSpec,
    val skill2: SkillMoveSpec,
    val superDurationSec: Float,
    val superDashVx: Float,
    val superLaunchVy: Float,
    val superBlinkDistance: Float = 0f
)

object FighterMovesets {

    private val defaultPunch = NormalMoveSpec(
        durationSec = 0.25f,
        cooldownSec = 0.20f,
        forwardVx = 95f,
        activeStartProgress = 0.18f,
        activeEndProgress = 0.70f,
        reach = 106f,
        maxHeight = 104f,
        damageMultiplier = 0.75f,
        knockback = 115f,
        launchY = 0f
    )

    private val defaultKick = NormalMoveSpec(
        durationSec = 0.42f,
        cooldownSec = 0.52f,
        forwardVx = 145f,
        activeStartProgress = 0.28f,
        activeEndProgress = 0.78f,
        reach = 132f,
        maxHeight = 104f,
        damageMultiplier = 1.28f,
        knockback = 285f,
        launchY = 230f
    )

    private val profiles: Map<AnimalId, FighterMoveProfile> = mapOf(
        // Lion — exact verified prototype numbers preserved verbatim
        AnimalId.LION to FighterMoveProfile(
            id = AnimalId.LION,
            punch = defaultPunch,
            kick = defaultKick.copy(maxHeight = 148f),
            skill1 = SkillMoveSpec(
                durationSec = 0.46f,
                cooldownSec = 1.8f,
                activeStartProgress = 0.22f,
                activeEndProgress = 0.70f,
                reach = 108f,
                maxHeight = 120f,
                damageMultiplier = 0.92f,
                knockback = 210f,
                launchY = 120f,
                spawnsProjectile = true,
                projectileIsGroundWave = false,
                projectileSpeed = 560f,
                projectileRadius = 58f,
                projectileLifeSec = 0.72f,
                projectileColorHex = 0xFFFDE047L,
                projectileSpawnTimeSec = 0.14f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.52f,
                cooldownSec = 2.2f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.60f,
                reach = 124f,
                maxHeight = 120f,
                damageMultiplier = 1.18f,
                knockback = 260f,
                launchY = 170f,
                dashSpeedPxPerSec = 480f,
                hopVy = 190f
            ),
            superDurationSec = 0.54f,
            superDashVx = 210f,
            superLaunchVy = 0f
        ),

        // Tiger — fast 3-hit claw rush & multi-hit forward pounce
        AnimalId.TIGER to FighterMoveProfile(
            id = AnimalId.TIGER,
            punch = defaultPunch.copy(durationSec = 0.22f, cooldownSec = 0.18f, forwardVx = 115f, damageMultiplier = 0.76f),
            kick = defaultKick.copy(durationSec = 0.36f, cooldownSec = 0.46f, forwardVx = 165f, damageMultiplier = 1.24f),
            skill1 = SkillMoveSpec(
                durationSec = 0.46f,
                cooldownSec = 1.75f,
                activeStartProgress = 0.18f,
                activeEndProgress = 0.80f,
                reach = 120f,
                maxHeight = 112f,
                damageMultiplier = 0.42f,
                knockback = 130f,
                launchY = 60f,
                dashSpeedPxPerSec = 240f,
                maxHits = 3
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.48f,
                cooldownSec = 2.1f,
                activeStartProgress = 0.20f,
                activeEndProgress = 0.68f,
                reach = 124f,
                maxHeight = 118f,
                damageMultiplier = 0.64f,
                knockback = 225f,
                launchY = 150f,
                dashSpeedPxPerSec = 520f,
                hopVy = 150f,
                maxHits = 2
            ),
            superDurationSec = 0.50f,
            superDashVx = 560f,
            superLaunchVy = 90f
        ),

        // Elephant — exact verified prototype numbers preserved verbatim
        AnimalId.ELEPHANT to FighterMoveProfile(
            id = AnimalId.ELEPHANT,
            punch = NormalMoveSpec(
                durationSec = 0.32f,
                cooldownSec = 0.26f,
                forwardVx = 80f,
                activeStartProgress = 0.22f,
                activeEndProgress = 0.72f,
                reach = 128f,
                maxHeight = 104f,
                damageMultiplier = 0.92f,
                knockback = 215f,
                launchY = 0f
            ),
            kick = NormalMoveSpec(
                durationSec = 0.36f,
                cooldownSec = 0.46f,
                forwardVx = 115f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.74f,
                reach = 108f,
                maxHeight = 104f,
                damageMultiplier = 1.18f,
                knockback = 160f,
                launchY = 115f
            ),
            skill1 = SkillMoveSpec(
                durationSec = 0.52f,
                cooldownSec = 2.2f,
                activeStartProgress = 0.25f,
                activeEndProgress = 0.70f,
                reach = 120f,
                maxHeight = 104f,
                damageMultiplier = 1.05f,
                knockback = 200f,
                launchY = 220f,
                spawnsProjectile = true,
                projectileIsGroundWave = true,
                projectileSpeed = 480f,
                projectileRadius = 74f,
                projectileLifeSec = 0.64f,
                projectileColorHex = 0xFFFEF08AL,
                projectileSpawnTimeSec = 0.16f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.66f,
                cooldownSec = 2.6f,
                activeStartProgress = 0.28f,
                activeEndProgress = 0.64f,
                reach = 126f,
                maxHeight = 120f,
                damageMultiplier = 1.26f,
                knockback = 310f,
                launchY = 210f,
                dashSpeedPxPerSec = 440f,
                armorHits = 1
            ),
            superDurationSec = 0.62f,
            superDashVx = 180f,
            superLaunchVy = 340f
        ),

        // Grizzly Bear — grapple throw & heavy maul
        AnimalId.GRIZZLY_BEAR to FighterMoveProfile(
            id = AnimalId.GRIZZLY_BEAR,
            punch = defaultPunch.copy(durationSec = 0.29f, cooldownSec = 0.24f, reach = 114f, damageMultiplier = 0.86f, knockback = 165f),
            kick = defaultKick.copy(durationSec = 0.44f, cooldownSec = 0.54f, reach = 122f, damageMultiplier = 1.30f, knockback = 300f),
            skill1 = SkillMoveSpec(
                durationSec = 0.54f,
                cooldownSec = 2.3f,
                activeStartProgress = 0.22f,
                activeEndProgress = 0.62f,
                reach = 118f,
                maxHeight = 118f,
                damageMultiplier = 1.18f,
                knockback = 360f,
                launchY = 290f,
                dashSpeedPxPerSec = 210f,
                isGrappleThrow = true
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.56f,
                cooldownSec = 2.2f,
                activeStartProgress = 0.18f,
                activeEndProgress = 0.78f,
                reach = 124f,
                maxHeight = 116f,
                damageMultiplier = 0.68f,
                knockback = 240f,
                launchY = 140f,
                dashSpeedPxPerSec = 260f,
                maxHits = 2
            ),
            superDurationSec = 0.56f,
            superDashVx = 320f,
            superLaunchVy = 0f
        ),

        // Gorilla — chestquake shockwave & thunder punch rush
        AnimalId.GORILLA to FighterMoveProfile(
            id = AnimalId.GORILLA,
            punch = defaultPunch.copy(durationSec = 0.27f, cooldownSec = 0.22f, reach = 116f, damageMultiplier = 0.84f, knockback = 145f),
            kick = defaultKick.copy(durationSec = 0.40f, cooldownSec = 0.50f, reach = 126f, damageMultiplier = 1.26f),
            skill1 = SkillMoveSpec(
                durationSec = 0.50f,
                cooldownSec = 2.0f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.70f,
                reach = 118f,
                maxHeight = 120f,
                damageMultiplier = 0.96f,
                knockback = 230f,
                launchY = 240f,
                spawnsProjectile = true,
                projectileIsGroundWave = true,
                projectileSpeed = 520f,
                projectileRadius = 70f,
                projectileLifeSec = 0.60f,
                projectileColorHex = 0xFF38BDF8L,
                projectileSpawnTimeSec = 0.16f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.52f,
                cooldownSec = 2.2f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.68f,
                reach = 132f,
                maxHeight = 124f,
                damageMultiplier = 1.22f,
                knockback = 320f,
                launchY = 220f,
                dashSpeedPxPerSec = 420f
            ),
            superDurationSec = 0.58f,
            superDashVx = 300f,
            superLaunchVy = 410f
        ),

        // Crocodile — sweeping razor tail & 1-hit armored death roll
        AnimalId.CROCODILE to FighterMoveProfile(
            id = AnimalId.CROCODILE,
            punch = defaultPunch.copy(durationSec = 0.26f, cooldownSec = 0.22f, reach = 116f, damageMultiplier = 0.80f),
            kick = defaultKick.copy(durationSec = 0.40f, cooldownSec = 0.48f, reach = 138f, damageMultiplier = 1.22f),
            skill1 = SkillMoveSpec(
                durationSec = 0.46f,
                cooldownSec = 1.85f,
                activeStartProgress = 0.20f,
                activeEndProgress = 0.72f,
                reach = 152f,
                maxHeight = 104f,
                damageMultiplier = 1.04f,
                knockback = 270f,
                launchY = 140f,
                dashSpeedPxPerSec = 160f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.58f,
                cooldownSec = 2.4f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.66f,
                reach = 124f,
                maxHeight = 112f,
                damageMultiplier = 1.16f,
                knockback = 260f,
                launchY = 160f,
                dashSpeedPxPerSec = 440f,
                armorHits = 1
            ),
            superDurationSec = 0.52f,
            superDashVx = 460f,
            superLaunchVy = 0f
        ),

        // Wolf — howling wave & rapid phantom kick combo
        AnimalId.WOLF to FighterMoveProfile(
            id = AnimalId.WOLF,
            punch = defaultPunch.copy(durationSec = 0.22f, cooldownSec = 0.18f, forwardVx = 120f),
            kick = defaultKick.copy(durationSec = 0.36f, cooldownSec = 0.46f, forwardVx = 170f, maxHeight = 130f),
            skill1 = SkillMoveSpec(
                durationSec = 0.44f,
                cooldownSec = 1.85f,
                activeStartProgress = 0.22f,
                activeEndProgress = 0.68f,
                reach = 108f,
                maxHeight = 120f,
                damageMultiplier = 0.88f,
                knockback = 180f,
                launchY = 100f,
                spawnsProjectile = true,
                projectileIsGroundWave = false,
                projectileSpeed = 620f,
                projectileRadius = 56f,
                projectileLifeSec = 0.68f,
                projectileColorHex = 0xFF7DD3FCL,
                projectileSpawnTimeSec = 0.13f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.46f,
                cooldownSec = 2.0f,
                activeStartProgress = 0.18f,
                activeEndProgress = 0.74f,
                reach = 128f,
                maxHeight = 128f,
                damageMultiplier = 0.58f,
                knockback = 210f,
                launchY = 170f,
                dashSpeedPxPerSec = 520f,
                hopVy = 120f,
                maxHits = 2
            ),
            superDurationSec = 0.48f,
            superDashVx = 590f,
            superLaunchVy = 80f
        ),

        // Black Panther — fast double shadow claw & eclipse blink dash
        AnimalId.BLACK_PANTHER to FighterMoveProfile(
            id = AnimalId.BLACK_PANTHER,
            punch = defaultPunch.copy(durationSec = 0.21f, cooldownSec = 0.17f, forwardVx = 125f),
            kick = defaultKick.copy(durationSec = 0.35f, cooldownSec = 0.44f, forwardVx = 180f, damageMultiplier = 1.22f),
            skill1 = SkillMoveSpec(
                durationSec = 0.42f,
                cooldownSec = 1.65f,
                activeStartProgress = 0.16f,
                activeEndProgress = 0.76f,
                reach = 122f,
                maxHeight = 120f,
                damageMultiplier = 0.56f,
                knockback = 145f,
                launchY = 110f,
                dashSpeedPxPerSec = 280f,
                maxHits = 2
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.46f,
                cooldownSec = 2.0f,
                activeStartProgress = 0.18f,
                activeEndProgress = 0.62f,
                reach = 130f,
                maxHeight = 130f,
                damageMultiplier = 1.12f,
                knockback = 230f,
                launchY = 180f,
                dashSpeedPxPerSec = 480f,
                blinkDistance = 88f
            ),
            superDurationSec = 0.46f,
            superDashVx = 480f,
            superLaunchVy = 110f,
            superBlinkDistance = 110f
        ),

        // Hippopotamus — water shockwave & aqua charge
        AnimalId.HIPPOPOTAMUS to FighterMoveProfile(
            id = AnimalId.HIPPOPOTAMUS,
            punch = defaultPunch.copy(durationSec = 0.30f, cooldownSec = 0.25f, reach = 116f, damageMultiplier = 0.88f, knockback = 180f),
            kick = defaultKick.copy(durationSec = 0.44f, cooldownSec = 0.54f, reach = 118f, damageMultiplier = 1.26f),
            skill1 = SkillMoveSpec(
                durationSec = 0.54f,
                cooldownSec = 2.25f,
                activeStartProgress = 0.25f,
                activeEndProgress = 0.72f,
                reach = 120f,
                maxHeight = 104f,
                damageMultiplier = 1.02f,
                knockback = 240f,
                launchY = 180f,
                spawnsProjectile = true,
                projectileIsGroundWave = true,
                projectileSpeed = 460f,
                projectileRadius = 78f,
                projectileLifeSec = 0.70f,
                projectileColorHex = 0xFF2DD4BFL,
                projectileSpawnTimeSec = 0.17f
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.60f,
                cooldownSec = 2.4f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.66f,
                reach = 126f,
                maxHeight = 116f,
                damageMultiplier = 1.24f,
                knockback = 330f,
                launchY = 190f,
                dashSpeedPxPerSec = 420f
            ),
            superDurationSec = 0.60f,
            superDashVx = 340f,
            superLaunchVy = 0f
        ),

        // Rhinoceros — guard-breaking horn strike & meteor charge
        AnimalId.RHINOCEROS to FighterMoveProfile(
            id = AnimalId.RHINOCEROS,
            punch = defaultPunch.copy(durationSec = 0.28f, cooldownSec = 0.23f, reach = 118f, damageMultiplier = 0.86f, knockback = 160f),
            kick = defaultKick.copy(durationSec = 0.42f, cooldownSec = 0.52f, reach = 124f, damageMultiplier = 1.28f),
            skill1 = SkillMoveSpec(
                durationSec = 0.50f,
                cooldownSec = 2.2f,
                activeStartProgress = 0.22f,
                activeEndProgress = 0.68f,
                reach = 132f,
                maxHeight = 136f,
                damageMultiplier = 1.08f,
                knockback = 260f,
                launchY = 260f,
                dashSpeedPxPerSec = 190f,
                breaksGuard = true
            ),
            skill2 = SkillMoveSpec(
                durationSec = 0.58f,
                cooldownSec = 2.4f,
                activeStartProgress = 0.24f,
                activeEndProgress = 0.64f,
                reach = 134f,
                maxHeight = 120f,
                damageMultiplier = 1.28f,
                knockback = 340f,
                launchY = 240f,
                dashSpeedPxPerSec = 520f
            ),
            superDurationSec = 0.54f,
            superDashVx = 540f,
            superLaunchVy = 0f
        )
    )

    fun forAnimal(id: AnimalId): FighterMoveProfile =
        profiles[id] ?: error("Missing FighterMoveProfile for $id")
}
