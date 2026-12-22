package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.ArenaStage
import com.example.model.UserProfile
import com.example.model.accentColor
import com.example.model.primaryColor
import com.example.model.skyBottom
import com.example.model.skyTop
import com.example.ui.arena.AnimalPortraitCanvas
import com.example.ui.arena.AnimalSpriteCache
import com.example.ui.arena.SpriteAnimKey
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.CobaltGuard
import com.example.ui.theme.CrimsonStrike
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SolarGold
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelSurface

@Composable
fun FighterSelectScreen(
    profile: UserProfile,
    inspectedAnimal: AnimalId,
    selectedStage: ArenaStage,
    selectedDifficulty: AiDifficulty,
    onInspectAnimal: (AnimalId) -> Unit,
    onSelectFighter: (AnimalId) -> Unit,
    onUnlockFighter: (AnimalId) -> Unit,
    onUpgradeStat: (AnimalId, String) -> Unit,
    onSelectStage: (ArenaStage) -> Unit,
    onSelectDifficulty: (AiDifficulty) -> Unit,
    onStartAiBattle: () -> Unit,
    onStartTraining: () -> Unit,
    modifier: Modifier = Modifier,
    onFightOnline: () -> Unit = {},
    onlinePlayersCount: Int? = null,
    autoArenaEnabled: Boolean = true,
    onToggleAutoArena: (Boolean) -> Unit = {}
) {
    val activeAnimal = AnimalId.fromWire(profile.selectedAnimal)
    val spec = AnimalCatalog.byId(inspectedAnimal)
    val isUnlocked = profile.hasUnlocked(inspectedAnimal)
    val isSelected = activeAnimal == inspectedAnimal
    val upgrades = profile.upgradesFor(inspectedAnimal)
    val computed = profile.computedStatsFor(inspectedAnimal)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianArena)
            .testTag("fighter_select_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .border(1.dp, ArcadeAmber.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .testTag("fighter_roster_hero_banner")
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        painter = painterResource(id = R.drawable.fighter_roster_showcase_1797895854961),
                        contentDescription = "Animal Battle Online fighter lineup showcase",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x330B0E14),
                                        Color(0xCC0B0E14)
                                    )
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "10 WILD FIGHTERS",
                                style = MaterialTheme.typography.headlineMedium,
                                color = ArcadeAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Select, unlock, and upgrade your 1v1 champion",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = CharcoalPanel.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(999.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, ArcadeAmber)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.MonetizationOn, contentDescription = null, tint = SolarGold, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${profile.coins}", style = MaterialTheme.typography.labelLarge, color = SolarGold)
                            }
                        }
                    }
                }
            }
        }

        // 10-Animal Horizontal Selector Strip
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(AnimalCatalog.all, key = { it.id.name }) { animal ->
                    val unlocked = profile.hasUnlocked(animal.id)
                    val chosen = activeAnimal == animal.id
                    val inspecting = inspectedAnimal == animal.id
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (inspecting) SteelSurface else CharcoalPanel
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .width(106.dp)
                            .border(
                                width = if (inspecting) 2.dp else 1.dp,
                                color = when {
                                    chosen -> EmeraldOnline
                                    inspecting -> ArcadeAmber
                                    else -> SteelBorder
                                },
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable { onInspectAnimal(animal.id) }
                            .testTag("fighter_card_${animal.id.name}")
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                if (AnimalSpriteCache.supportsSprites(animal.id)) {
                                    Image(
                                        painter = painterResource(
                                            id = AnimalSpriteCache.resolveDrawableRes(animal.id, SpriteAnimKey.PORTRAIT)
                                        ),
                                        contentDescription = "${animal.id.displayName} portrait",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianArena)
                                    )
                                } else {
                                    AnimalPortraitCanvas(
                                        animalId = animal.id,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(ObsidianArena)
                                    )
                                }
                                if (!unlocked) {
                                    Icon(Icons.Default.Lock, contentDescription = "Locked", tint = ArcadeAmber, modifier = Modifier.size(18.dp))
                                } else if (chosen) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = EmeraldOnline, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = animal.id.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (unlocked) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (unlocked) "LVL ${profile.upgradesFor(animal.id).totalLevel}" else "${animal.unlockCost} C",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (unlocked) SolarGold else ArcadeAmber
                            )
                        }
                    }
                }
            }
        }

        // Inspected Animal Details & Upgrade Panel
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, spec.accentColor.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (AnimalSpriteCache.supportsSprites(inspectedAnimal)) {
                            Image(
                                painter = painterResource(
                                    id = AnimalSpriteCache.resolveDrawableRes(inspectedAnimal, SpriteAnimKey.PORTRAIT)
                                ),
                                contentDescription = "${inspectedAnimal.displayName} portrait",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(ObsidianArena)
                                    .border(1.5.dp, spec.primaryColor, RoundedCornerShape(16.dp))
                            )
                        } else {
                            AnimalPortraitCanvas(
                                animalId = inspectedAnimal,
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(ObsidianArena)
                                    .border(1.5.dp, spec.primaryColor, RoundedCornerShape(16.dp))
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(inspectedAnimal.displayName.uppercase(), style = MaterialTheme.typography.headlineMedium, color = Color.White)
                            Text("${spec.title} • ${spec.archetype}", style = MaterialTheme.typography.bodyMedium, color = spec.accentColor)
                            Spacer(Modifier.height(4.dp))
                            if (spec.skill1Name != null || spec.skill2Name != null) {
                                Text(
                                    text = "Basics: ${spec.basic1Name} • ${spec.basic2Name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.testTag("fighter_basics_text")
                                )
                                spec.skill1Name?.let { skill1 ->
                                    Text(
                                        text = "Skill 1 (Fwd+C): $skill1",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ArcadeAmber,
                                        modifier = Modifier.testTag("fighter_skill1_text")
                                    )
                                }
                                spec.skill2Name?.let { skill2 ->
                                    Text(
                                        text = "Skill 2 (Fwd+B): $skill2",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CobaltGuard,
                                        modifier = Modifier.testTag("fighter_skill2_text")
                                    )
                                }
                                Text("Super (A+B): ${spec.specialName}", style = MaterialTheme.typography.labelMedium, color = SolarGold)
                            } else {
                                Text("Special: ${spec.specialName}", style = MaterialTheme.typography.labelMedium, color = SolarGold)
                                Text("Finisher: ${spec.finisherName}", style = MaterialTheme.typography.labelMedium, color = CrimsonStrike)
                            }
                            Text(spec.comboStyle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // Stat Upgrade Bars
                    StatUpgradeRow(
                        label = "Health (HP)",
                        valueText = "${computed.maxHp}",
                        progress = (computed.maxHp / 2100f).coerceIn(0f, 1f),
                        level = upgrades.hpLevel,
                        canUpgrade = isUnlocked && upgrades.hpLevel < 10 && profile.coins >= AnimalCatalog.upgradeCost(upgrades.hpLevel),
                        cost = AnimalCatalog.upgradeCost(upgrades.hpLevel),
                        barColor = EmeraldOnline,
                        testTag = "upgrade_hp_button",
                        onUpgrade = { onUpgradeStat(inspectedAnimal, "hp") }
                    )
                    StatUpgradeRow(
                        label = "Attack Power",
                        valueText = "${computed.attack}",
                        progress = (computed.attack / 190f).coerceIn(0f, 1f),
                        level = upgrades.atkLevel,
                        canUpgrade = isUnlocked && upgrades.atkLevel < 10 && profile.coins >= AnimalCatalog.upgradeCost(upgrades.atkLevel),
                        cost = AnimalCatalog.upgradeCost(upgrades.atkLevel),
                        barColor = CrimsonStrike,
                        testTag = "upgrade_atk_button",
                        onUpgrade = { onUpgradeStat(inspectedAnimal, "atk") }
                    )
                    StatUpgradeRow(
                        label = "Defense",
                        valueText = "${computed.defense}",
                        progress = (computed.defense / 165f).coerceIn(0f, 1f),
                        level = upgrades.defLevel,
                        canUpgrade = isUnlocked && upgrades.defLevel < 10 && profile.coins >= AnimalCatalog.upgradeCost(upgrades.defLevel),
                        cost = AnimalCatalog.upgradeCost(upgrades.defLevel),
                        barColor = CobaltGuard,
                        testTag = "upgrade_def_button",
                        onUpgrade = { onUpgradeStat(inspectedAnimal, "def") }
                    )
                    StatUpgradeRow(
                        label = "Speed",
                        valueText = "${computed.speed}",
                        progress = (computed.speed / 165f).coerceIn(0f, 1f),
                        level = upgrades.spdLevel,
                        canUpgrade = isUnlocked && upgrades.spdLevel < 10 && profile.coins >= AnimalCatalog.upgradeCost(upgrades.spdLevel),
                        cost = AnimalCatalog.upgradeCost(upgrades.spdLevel),
                        barColor = ArcadeAmber,
                        testTag = "upgrade_spd_button",
                        onUpgrade = { onUpgradeStat(inspectedAnimal, "spd") }
                    )

                    if (!isUnlocked) {
                        Button(
                            onClick = { onUnlockFighter(inspectedAnimal) },
                            enabled = profile.coins >= spec.unlockCost,
                            colors = ButtonDefaults.buttonColors(containerColor = ArcadeAmber, contentColor = ObsidianArena),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("unlock_fighter_button")
                        ) {
                            Text("UNLOCK ${inspectedAnimal.displayName.uppercase()} (${spec.unlockCost} COINS)")
                        }
                    } else if (!isSelected) {
                        Button(
                            onClick = { onSelectFighter(inspectedAnimal) },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldOnline, contentColor = ObsidianArena),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("select_fighter_button")
                        ) {
                            Text("SET AS ACTIVE FIGHTER")
                        }
                    } else {
                        Surface(
                            color = EmeraldOnline.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "ACTIVE CHAMPION SELECTED",
                                style = MaterialTheme.typography.labelLarge,
                                color = EmeraldOnline,
                                modifier = Modifier.padding(12.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // 6-Arena Side-View Stage Picker (Auto by default)
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (autoArenaEnabled) "FIGHTING ARENA (AUTO)" else "SELECT BATTLE ARENA",
                        style = MaterialTheme.typography.titleLarge,
                        color = ArcadeAmber,
                        modifier = Modifier.weight(1f)
                    )
                    if (autoArenaEnabled) {
                        Surface(
                            color = EmeraldOnline.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(999.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldOnline)
                        ) {
                            Text(
                                text = "APP PICKS",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldOnline,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item(key = "AUTO_ARENA") {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (autoArenaEnabled) EmeraldOnline.copy(alpha = 0.18f) else CharcoalPanel
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .width(136.dp)
                                .border(
                                    width = if (autoArenaEnabled) 2.dp else 1.dp,
                                    color = if (autoArenaEnabled) EmeraldOnline else SteelBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onToggleAutoArena(true) }
                                .testTag("stage_card_AUTO")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(EmeraldOnline, CobaltGuard, ArcadeAmber)
                                            )
                                        )
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("Auto Arena", style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                                Text("Smart fighter match", style = MaterialTheme.typography.labelSmall, color = EmeraldOnline, maxLines = 1)
                            }
                        }
                    }
                    items(ArenaStage.entries, key = { it.name }) { stage ->
                        val chosen = !autoArenaEnabled && stage == selectedStage
                        Card(
                            colors = CardDefaults.cardColors(containerColor = stage.skyTop),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .width(136.dp)
                                .border(if (chosen) 2.dp else 1.dp, if (chosen) SolarGold else SteelBorder, RoundedCornerShape(14.dp))
                                .clickable { onSelectStage(stage) }
                                .testTag("stage_card_${stage.name}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                                listOf(stage.skyTop, stage.skyBottom, stage.accentColor)
                                            )
                                        )
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(stage.title, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1)
                                Text(stage.subtitle, style = MaterialTheme.typography.labelSmall, color = stage.accentColor, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // AI Difficulty & Instant Fight Launch
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("AI DIFFICULTY", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiDifficulty.entries.forEach { diff ->
                        FilterChip(
                            selected = diff == selectedDifficulty,
                            onClick = { onSelectDifficulty(diff) },
                            label = { Text(diff.label) },
                            modifier = Modifier.testTag("difficulty_${diff.name}")
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onStartAiBattle,
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonStrike, contentColor = Color.White),
                        modifier = Modifier.weight(1f).height(52.dp).testTag("fight_ai_button")
                    ) {
                        Icon(Icons.Default.SportsMma, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("FIGHT 1v1 AI")
                    }
                    OutlinedButton(
                        onClick = onStartTraining,
                        modifier = Modifier.weight(1f).height(52.dp).testTag("start_training_button")
                    ) {
                        Text("TRAINING")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onFightOnline,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldOnline,
                        contentColor = ObsidianArena
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("fight_online_button")
                ) {
                    Icon(Icons.Default.Public, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (onlinePlayersCount != null) {
                            "FIGHT ONLINE ($onlinePlayersCount ONLINE)"
                        } else {
                            "FIGHT ONLINE"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun StatUpgradeRow(
    label: String,
    valueText: String,
    progress: Float,
    level: Int,
    canUpgrade: Boolean,
    cost: Int,
    barColor: Color,
    testTag: String,
    onUpgrade: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("$label (Lv.$level)", style = MaterialTheme.typography.labelMedium, color = Color.White)
                Text(valueText, style = MaterialTheme.typography.labelLarge, color = barColor)
            }
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                color = barColor,
                trackColor = SteelSurface
            )
        }
        Button(
            onClick = onUpgrade,
            enabled = canUpgrade,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(48.dp).testTag(testTag)
        ) {
            Icon(Icons.Default.Add, contentDescription = "Upgrade $label", modifier = Modifier.size(16.dp))
            Text(if (level >= 10) "MAX" else "$cost", style = MaterialTheme.typography.labelMedium)
        }
    }
}
