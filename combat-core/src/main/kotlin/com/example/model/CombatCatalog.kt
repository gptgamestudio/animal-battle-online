package com.example.model

enum class AnimalId(val displayName: String) {
    LION("Lion"),
    TIGER("Tiger"),
    ELEPHANT("Elephant"),
    GRIZZLY_BEAR("Grizzly Bear"),
    GORILLA("Gorilla"),
    CROCODILE("Crocodile"),
    WOLF("Wolf"),
    BLACK_PANTHER("Black Panther"),
    HIPPOPOTAMUS("Hippopotamus"),
    RHINOCEROS("Rhinoceros");

    companion object {
        fun fromWire(raw: String?): AnimalId =
            entries.firstOrNull { it.name == raw } ?: LION
    }
}

enum class ArenaStage(
    val title: String,
    val subtitle: String,
    val skyTopHex: Long,
    val skyBottomHex: Long,
    val floorColorHex: Long,
    val accentColorHex: Long
) {
    SAVANNA(
        title = "Savanna Sunset",
        subtitle = "Dusty Golden Plains",
        skyTopHex = 0xFF431618L,
        skyBottomHex = 0xFFD97706L,
        floorColorHex = 0xFF5C3A21L,
        accentColorHex = 0xFFFFB300L
    ),
    JUNGLE(
        title = "Emerald Jungle",
        subtitle = "Ancient Canopy Ruins",
        skyTopHex = 0xFF062C22L,
        skyBottomHex = 0xFF15803DL,
        floorColorHex = 0xFF283D28L,
        accentColorHex = 0xFF4ADE80L
    ),
    ICE(
        title = "Glacial Cavern",
        subtitle = "Aurora Frost Peak",
        skyTopHex = 0xFF08203EL,
        skyBottomHex = 0xFF0284C7L,
        floorColorHex = 0xFF1E3A5FL,
        accentColorHex = 0xFF38BDF8L
    ),
    VOLCANO(
        title = "Obsidian Volcano",
        subtitle = "Molten Magma Crag",
        skyTopHex = 0xFF1C0909L,
        skyBottomHex = 0xFFB91C1CL,
        floorColorHex = 0xFF2B2121L,
        accentColorHex = 0xFFFF5722L
    ),
    DESERT(
        title = "Scorched Desert",
        subtitle = "Sun-Baked Canyon",
        skyTopHex = 0xFF451A03L,
        skyBottomHex = 0xFFEAB308L,
        floorColorHex = 0xFF784B2AL,
        accentColorHex = 0xFFFDE047L
    ),
    ISLAND(
        title = "Stormy Island",
        subtitle = "Tidal Cliffside Pier",
        skyTopHex = 0xFF0B2545L,
        skyBottomHex = 0xFF0D9488L,
        floorColorHex = 0xFF334155L,
        accentColorHex = 0xFF2DD4BFL
    );

    companion object {
        fun fromWire(raw: String?): ArenaStage =
            entries.firstOrNull { it.name == raw } ?: SAVANNA
    }
}

enum class GameMode(val title: String, val subtitle: String, val online: Boolean) {
    VS_AI("Player vs AI", "Arcade 1v1 against smart CPU", false),
    ONLINE_RANKED("Online 1v1 Ranked", "Climb the global ELO ladder", true),
    ONLINE_CASUAL("Online 1v1 Casual", "Quick 1v1 matchmaking", true),
    PRIVATE_ROOM("Private 1v1 Room", "Room code or challenge invite", true),
    TRAINING("Training Mode", "Practice combos & specials", false);

    companion object {
        fun fromWire(raw: String?): GameMode =
            entries.firstOrNull { it.name == raw } ?: VS_AI
    }
}

enum class AiDifficulty(val label: String, val reactionDelayFrames: Int, val aggressiveness: Float) {
    EASY("Easy", 24, 0.45f),
    NORMAL("Normal", 12, 0.72f),
    HARD("Hard", 5, 0.92f)
}

data class AnimalSpec(
    val id: AnimalId,
    val title: String,
    val archetype: String,
    val baseHp: Int,
    val baseAttack: Int,
    val baseDefense: Int,
    val baseSpeed: Int,
    val jumpForce: Float,
    val specialName: String,
    val specialDescription: String,
    val finisherName: String,
    val comboStyle: String,
    val primaryColorHex: Long,
    val secondaryColorHex: Long,
    val accentColorHex: Long,
    val unlockCost: Int,
    val basic1Name: String = "Punch",
    val basic2Name: String = "Kick",
    val skill1Name: String? = null,
    val skill1Description: String? = null,
    val skill2Name: String? = null,
    val skill2Description: String? = null
)

data class AnimalUpgradeLevels(
    val hpLevel: Int = 0,
    val atkLevel: Int = 0,
    val defLevel: Int = 0,
    val spdLevel: Int = 0
) {
    val totalLevel: Int get() = 1 + hpLevel + atkLevel + defLevel + spdLevel

    companion object {
        fun fromMap(map: Map<String, Long>?, animalId: AnimalId): AnimalUpgradeLevels {
            if (map.isNullOrEmpty()) return AnimalUpgradeLevels()
            fun readStat(key: String): Int =
                (map[key] ?: map["${animalId.name}_$key"] ?: 0L).toInt().coerceIn(0, 10)
            return AnimalUpgradeLevels(
                hpLevel = readStat("hp"),
                atkLevel = readStat("atk"),
                defLevel = readStat("def"),
                spdLevel = readStat("spd")
            )
        }
    }
}

data class FighterComputedStats(
    val spec: AnimalSpec,
    val upgrades: AnimalUpgradeLevels
) {
    val maxHp: Int get() = spec.baseHp + upgrades.hpLevel * 85
    val attack: Int get() = spec.baseAttack + upgrades.atkLevel * 8
    val defense: Int get() = spec.baseDefense + upgrades.defLevel * 6
    val speed: Int get() = spec.baseSpeed + upgrades.spdLevel * 6
    val moveSpeedPxPerSec: Float get() = 240f + speed * 2.4f
}

object AnimalCatalog {
    val all: List<AnimalSpec> = listOf(
        AnimalSpec(
            id = AnimalId.LION,
            title = "Solar Thunder Martial Artist",
            archetype = "Balanced Mid-Range",
            baseHp = 1050,
            baseAttack = 92,
            baseDefense = 78,
            baseSpeed = 82,
            jumpForce = 760f,
            specialName = "Divine Solar Cataclysm",
            specialDescription = "Gathers radiant energy, surges forward, and unleashes a golden thunderburst.",
            finisherName = "Divine Solar Cataclysm",
            comboStyle = "Solar Fist -> Solar Fist -> Rising Kick | Royal Roar -> Lion Pounce",
            primaryColorHex = 0xFFE59A24L,
            secondaryColorHex = 0xFF7C2D12L,
            accentColorHex = 0xFFFDE047L,
            unlockCost = 0,
            basic1Name = "Solar Fist",
            basic2Name = "King's Rising Kick",
            skill1Name = "Royal Roar",
            skill1Description = "Focused roar-wave that pressures opponents; blockable or avoidable.",
            skill2Name = "Lion Pounce",
            skill2Description = "Forward leaping claw-and-shoulder strike; punishable if missed."
        ),
        AnimalSpec(
            id = AnimalId.TIGER,
            title = "The Savage Claw",
            archetype = "Rushdown Combo",
            baseHp = 980,
            baseAttack = 98,
            baseDefense = 68,
            baseSpeed = 94,
            jumpForce = 800f,
            specialName = "Berserker Fang Storm",
            specialDescription = "Lightning-fast claw barrage followed by an aerial pounce and devastating strike.",
            finisherName = "Berserker Fang Storm",
            comboStyle = "Double Razor Claw -> Double Razor Claw -> Spinning Kick -> Savage Rush",
            primaryColorHex = 0xFFF97316L,
            secondaryColorHex = 0xFF1E1B18L,
            accentColorHex = 0xFFFF5722L,
            unlockCost = 0,
            basic1Name = "Double Razor Claw",
            basic2Name = "Spinning Tiger Kick",
            skill1Name = "Razor Claws",
            skill1Description = "Rapid three-hit claw combination that shreds close-range foes.",
            skill2Name = "Savage Rush",
            skill2Description = "Multi-hit forward pounce blitz with relentless pressure."
        ),
        AnimalSpec(
            id = AnimalId.ELEPHANT,
            title = "Titan Grappler",
            archetype = "Heavy Powerhouse",
            baseHp = 1320,
            baseAttack = 104,
            baseDefense = 98,
            baseSpeed = 54,
            jumpForce = 640f,
            specialName = "Worldbreaker Stampede",
            specialDescription = "Ground-shaking charge sequence ending in a massive seismic shockwave.",
            finisherName = "Worldbreaker Stampede",
            comboStyle = "Titan Knuckle -> Trunk Smash | Earth Stomp -> Titan Charge",
            primaryColorHex = 0xFF64748BL,
            secondaryColorHex = 0xFF334155L,
            accentColorHex = 0xFFFEF08AL,
            unlockCost = 250,
            basic1Name = "Trunk Smash",
            basic2Name = "Titan Knuckle",
            skill1Name = "Earth Stomp",
            skill1Description = "Ground seismic wave that threatens nearby foes; jump or evade to dodge.",
            skill2Name = "Titan Charge",
            skill2Description = "Armored 1-hit forward charge with readable wind-up and recovery on block/whiff."
        ),
        AnimalSpec(
            id = AnimalId.GRIZZLY_BEAR,
            title = "The Berserker",
            archetype = "Power Bruiser",
            baseHp = 1220,
            baseAttack = 102,
            baseDefense = 88,
            baseSpeed = 66,
            jumpForce = 690f,
            specialName = "Absolute Bear Annihilation",
            specialDescription = "Grabs the opponent, lifts them high, and delivers a crushing ground slam.",
            finisherName = "Absolute Bear Annihilation",
            comboStyle = "Heavy Bear Punch -> Bear Grapple -> Heavy Maul",
            primaryColorHex = 0xFF92400EL,
            secondaryColorHex = 0xFF451A03L,
            accentColorHex = 0xFFFB923CL,
            unlockCost = 200,
            basic1Name = "Heavy Bear Punch",
            basic2Name = "Crushing Rear Kick",
            skill1Name = "Bear Grapple",
            skill1Description = "Close-range grapple that seizes and throws the opponent for heavy impact.",
            skill2Name = "Heavy Maul",
            skill2Description = "Repeated powerful paw strikes with crushing knockback."
        ),
        AnimalSpec(
            id = AnimalId.GORILLA,
            title = "The Thunder King",
            archetype = "Close-Range Power",
            baseHp = 1180,
            baseAttack = 100,
            baseDefense = 86,
            baseSpeed = 74,
            jumpForce = 750f,
            specialName = "Thunderstorm Impact",
            specialDescription = "Charges both fists and unleashes an explosive multi-hit combo with a final shockwave.",
            finisherName = "Thunderstorm Impact",
            comboStyle = "Thunder Straight -> Thunder Straight -> Thunder Punch",
            primaryColorHex = 0xFF3F3F46L,
            secondaryColorHex = 0xFF94A3B8L,
            accentColorHex = 0xFF38BDF8L,
            unlockCost = 300,
            basic1Name = "Thunder Straight",
            basic2Name = "Gorilla Front Kick",
            skill1Name = "Chestquake",
            skill1Description = "Powerful chest beat emitting a concussive electric shockwave.",
            skill2Name = "Thunder Punch",
            skill2Description = "Charged explosive fist rush with massive hitstop and knockback."
        ),
        AnimalSpec(
            id = AnimalId.CROCODILE,
            title = "The Death Roll",
            archetype = "Counter & Reach",
            baseHp = 1120,
            baseAttack = 94,
            baseDefense = 90,
            baseSpeed = 68,
            jumpForce = 670f,
            specialName = "Abyssal Death Spiral",
            specialDescription = "Powerful spinning attack followed by a devastating armored tail strike.",
            finisherName = "Abyssal Death Spiral",
            comboStyle = "Armored Jaw -> Heavy Tail Kick -> Razor Tail",
            primaryColorHex = 0xFF15803DL,
            secondaryColorHex = 0xFF064E3BL,
            accentColorHex = 0xFFA3E635L,
            unlockCost = 300,
            basic1Name = "Armored Jaw Strike",
            basic2Name = "Heavy Tail Kick",
            skill1Name = "Razor Tail",
            skill1Description = "Wide sweeping tail arc with extended horizontal reach.",
            skill2Name = "Death Roll",
            skill2Description = "Spinning armored body attack that absorbs 1 allowed hit during active frames."
        ),
        AnimalSpec(
            id = AnimalId.WOLF,
            title = "The Moon Phantom",
            archetype = "Fast Footsies",
            baseHp = 960,
            baseAttack = 90,
            baseDefense = 72,
            baseSpeed = 96,
            jumpForce = 810f,
            specialName = "Lunar Tempest",
            specialDescription = "Rapid spinning kicks followed by a moonlit energy strike.",
            finisherName = "Lunar Tempest",
            comboStyle = "Wolf Paw -> Spinning Moon Kick -> Phantom Kick",
            primaryColorHex = 0xFF94A3B8L,
            secondaryColorHex = 0xFF1E293BL,
            accentColorHex = 0xFF38BDF8L,
            unlockCost = 0,
            basic1Name = "Quick Wolf Paw",
            basic2Name = "Spinning Moon Kick",
            skill1Name = "Wolf Howl",
            skill1Description = "Piercing moonlit soundwave that staggers mid-range opponents.",
            skill2Name = "Phantom Kick",
            skill2Description = "Agile forward dash into a rapid multi-hit kicking combo."
        ),
        AnimalSpec(
            id = AnimalId.BLACK_PANTHER,
            title = "The Shadow Assassin",
            archetype = "Hyper Ninja",
            baseHp = 920,
            baseAttack = 96,
            baseDefense = 64,
            baseSpeed = 104,
            jumpForce = 840f,
            specialName = "Eclipse Phantom Rush",
            specialDescription = "Vanishes into shadows and unleashes a rapid series of precision strikes.",
            finisherName = "Eclipse Phantom Rush",
            comboStyle = "Shadow Claw -> Shadow Evasion -> Eclipse Dash",
            primaryColorHex = 0xFF1E1B4BL,
            secondaryColorHex = 0xFF09090BL,
            accentColorHex = 0xFFC084FCL,
            unlockCost = 400,
            basic1Name = "Shadow Claw Punch",
            basic2Name = "Phantom Side Kick",
            skill1Name = "Shadow Claw",
            skill1Description = "Fast double crescent slash with tight recovery.",
            skill2Name = "Eclipse Dash",
            skill2Description = "Stealthy forward shadow dash into a precision ambush strike."
        ),
        AnimalSpec(
            id = AnimalId.HIPPOPOTAMUS,
            title = "The Tidal Destroyer",
            archetype = "Armor Tank",
            baseHp = 1360,
            baseAttack = 95,
            baseDefense = 102,
            baseSpeed = 52,
            jumpForce = 620f,
            specialName = "Tsunami Devastation",
            specialDescription = "Massive forward charge with a water shockwave and crushing jaw finisher.",
            finisherName = "Tsunami Devastation",
            comboStyle = "Tidal Punch -> Crushing Kick -> Aqua Charge",
            primaryColorHex = 0xFF7E5A7BL,
            secondaryColorHex = 0xFF4A304DL,
            accentColorHex = 0xFF2DD4BFL,
            unlockCost = 350,
            basic1Name = "Tidal Heavy Punch",
            basic2Name = "Crushing Hippo Kick",
            skill1Name = "Water Shockwave",
            skill1Description = "Ground-based tidal impact wave; jump over to evade.",
            skill2Name = "Aqua Charge",
            skill2Description = "Unstoppable rushing body tackle with heavy knockback."
        ),
        AnimalSpec(
            id = AnimalId.RHINOCEROS,
            title = "The Iron Juggernaut",
            archetype = "Bull Charge",
            baseHp = 1260,
            baseAttack = 106,
            baseDefense = 96,
            baseSpeed = 70,
            jumpForce = 660f,
            specialName = "Apocalypse Horn Impact",
            specialDescription = "Charged horn gore launching foes skyward with an explosive impact.",
            finisherName = "Apocalypse Horn Impact",
            comboStyle = "Iron Fist -> Armor Breaker -> Meteor Charge",
            primaryColorHex = 0xFF57534EL,
            secondaryColorHex = 0xFF292524L,
            accentColorHex = 0xFFF43F5EL,
            unlockCost = 450,
            basic1Name = "Iron Fist Punch",
            basic2Name = "Heavy Rear Kick",
            skill1Name = "Armor Breaker",
            skill1Description = "Guard-breaking upward horn strike that shatters blocks.",
            skill2Name = "Meteor Charge",
            skill2Description = "High-impact head-down forward dash with explosive knockback."
        )
    )

    fun byId(id: AnimalId): AnimalSpec = all.first { it.id == id }

    fun upgradeCost(currentLevel: Int): Int = 80 + currentLevel * 65

    fun xpNeededForLevel(level: Int): Int = 120 + (level - 1) * 75
}
