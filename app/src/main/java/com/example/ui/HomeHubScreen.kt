package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.ChallengeInvite
import com.example.model.GameMode
import com.example.model.ModerationStatus
import com.example.model.UserProfile
import com.example.ui.arena.AnimalPortraitCanvas
import com.example.ui.arena.AnimalSpriteCache
import com.example.ui.arena.SpriteAnimKey
import com.example.ui.components.OnlineNowPill
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.CobaltGuard
import com.example.ui.theme.CrimsonStrike
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SolarGold
import com.example.ui.theme.SteelBorder
import com.example.ui.theme.SteelSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeHubScreen(
    profile: UserProfile,
    incomingInvites: List<ChallengeInvite>,
    onStartMode: (GameMode) -> Unit,
    onOpenRoster: () -> Unit,
    onRespondInvite: (ChallengeInvite, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    moderationStatus: ModerationStatus = ModerationStatus(),
    onlinePlayersCount: Int? = null,
    onSelectFighter: (AnimalId) -> Unit = {},
    onInspectLockedFighter: (AnimalId) -> Unit = { onOpenRoster() }
) {
    val activeAnimal = AnimalId.fromWire(profile.selectedAnimal)
    val spec = AnimalCatalog.byId(activeAnimal)
    val computed = profile.computedStatsFor(activeAnimal)
    val xpNeeded = AnimalCatalog.xpNeededForLevel(profile.level.toInt()).coerceAtLeast(1)
    val xpProgress = (profile.xp.toFloat() / xpNeeded.toFloat()).coerceIn(0f, 1f)
    val rankedPreSeasonBadge = stringResource(R.string.abo_ranked_pre_season_badge)
    val rankedEqualStatsNote = stringResource(R.string.abo_ranked_equal_stats_note)

    val activeAnimalAccent = Color(spec.accentColorHex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        activeAnimalAccent.copy(alpha = 0.16f),
                        Color(0xFF111827),
                        ObsidianArena
                    )
                )
            )
    ) {
        val isNarrow = maxWidth < 360.dp
        val useStackedHeader = maxWidth < 420.dp
        val horizontalPad = if (isNarrow) 12.dp else 16.dp
        val sectionSpacing = if (isNarrow) 10.dp else 12.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_hub_list"),
            contentPadding = PaddingValues(
                start = horizontalPad,
                end = horizontalPad,
                top = 12.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(sectionSpacing)
        ) {
            // Profile Banner
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SteelBorder, RoundedCornerShape(18.dp))
                        .testTag("home_profile_card")
                ) {
                    Column(modifier = Modifier.padding(if (isNarrow) 12.dp else 14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.displayName,
                                    style = if (isNarrow) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("home_profile_name")
                                )
                                Text(
                                    text = "LVL ${profile.level}  •  ELO ${profile.rankPoints}  •  ${profile.wins}W-${profile.losses}L",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Surface(
                                color = ArcadeAmber.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, ArcadeAmber),
                                modifier = Modifier.testTag("home_currency_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MonetizationOn,
                                        contentDescription = "Coins",
                                        tint = SolarGold,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "${profile.coins}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = SolarGold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { xpProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = EmeraldOnline,
                            trackColor = SteelSurface
                        )
                    }
                }
            }

            // Moderation / Ranked Cooldown Banner
            if (moderationStatus.rankedRestricted || moderationStatus.disputeNotice) {
                item {
                    val formattedUntil = moderationStatus.cooldownUntilMs?.let { ms ->
                        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
                    } ?: "later"
                    val headline = if (moderationStatus.rankedRestricted) {
                        stringResource(R.string.abo_moderation_cooldown_banner, formattedUntil)
                    } else {
                        stringResource(R.string.abo_moderation_warning_banner)
                    }
                    val accent = if (moderationStatus.rankedRestricted) CrimsonStrike else ArcadeAmber
                    Card(
                        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.14f)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, accent, RoundedCornerShape(14.dp))
                            .testTag("home_moderation_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = headline,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (moderationStatus.reasonSummary.isNotBlank()) {
                                    Text(
                                        text = moderationStatus.reasonSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Incoming 1v1 Challenge Invitations
            if (incomingInvites.isNotEmpty()) {
                item {
                    val invite = incomingInvites.first()
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2438)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, EmeraldOnline, RoundedCornerShape(16.dp))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "1v1 CHALLENGE INVITE!",
                                style = MaterialTheme.typography.labelLarge,
                                color = EmeraldOnline,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${invite.fromName} (${AnimalId.fromWire(invite.fromAnimal).displayName} • ELO ${invite.fromRank}) challenges you!",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { onRespondInvite(invite, true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = EmeraldOnline,
                                        contentColor = ObsidianArena
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("accept_invite_button")
                                ) {
                                    Text("ACCEPT 1v1", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { onRespondInvite(invite, false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("decline_invite_button")
                                ) {
                                    Text("DECLINE", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            // Active Fighter Showcase Card
            item {
                val portraitSize = if (isNarrow) 94.dp else 116.dp
                val showcasePad = if (isNarrow) 12.dp else 16.dp
                val hasSpritePortrait = AnimalSpriteCache.supportsSprites(activeAnimal)

                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp)
                        .border(2.dp, activeAnimalAccent.copy(alpha = 0.85f), RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenRoster)
                        .testTag("active_fighter_card")
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hero_arcade_1797064617811),
                            contentDescription = null,
                            modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xF20B0E14),
                                            Color(0xCC0B0E14),
                                            activeAnimalAccent.copy(alpha = 0.24f)
                                        )
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(showcasePad),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "ACTIVE FIGHTER",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = activeAnimalAccent,
                                        maxLines = 1
                                    )
                                    Surface(
                                        color = ObsidianArena.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(0.8.dp, activeAnimalAccent.copy(alpha = 0.6f))
                                    ) {
                                        Text(
                                            text = "AUTO LANDSCAPE",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.82f),
                                            color = SolarGold,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = activeAnimal.displayName.uppercase(),
                                    style = if (isNarrow) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${spec.title} • ${spec.archetype}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SolarGold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = "HP ${computed.maxHp}  •  ATK ${computed.attack}  •  SPD ${computed.speed}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "SUPER: ${spec.specialName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = activeAnimalAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        tint = ArcadeAmber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "Tap to Select or Upgrade",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ArcadeAmber,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(portraitSize)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            colors = listOf(
                                                activeAnimalAccent.copy(alpha = 0.34f),
                                                CharcoalPanel.copy(alpha = 0.90f),
                                                ObsidianArena.copy(alpha = 0.96f)
                                            )
                                        )
                                    )
                                    .border(2.5.dp, activeAnimalAccent, CircleShape)
                                    .testTag("active_fighter_portrait"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (hasSpritePortrait) {
                                    Image(
                                        painter = painterResource(
                                            id = AnimalSpriteCache.resolveDrawableRes(
                                                activeAnimal,
                                                SpriteAnimKey.PORTRAIT
                                            )
                                        ),
                                        contentDescription = "${activeAnimal.displayName} portrait",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(4.dp)
                                            .graphicsLayer { scaleX = -1f }
                                            .testTag("active_fighter_sprite_image")
                                    )
                                } else {
                                    AnimalPortraitCanvas(
                                        animalId = activeAnimal,
                                        facingRight = false,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SELECT 1 VS 1 GAME MODE",
                        style = if (isNarrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        color = ArcadeAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (onlinePlayersCount != null) {
                        Spacer(Modifier.width(8.dp))
                        OnlineNowPill(
                            onlineCount = onlinePlayersCount,
                            label = "ONLINE",
                            testTag = "home_online_count_pill",
                            onClick = { onStartMode(GameMode.ONLINE_CASUAL) }
                        )
                    }
                }
            }

            // 5 Game Modes
            item {
                GameModeActionCard(
                    title = GameMode.VS_AI.title,
                    subtitle = "Best of 3 arcade fight vs smart CPU",
                    badge = "OFFLINE 1v1",
                    accent = ArcadeAmber,
                    icon = Icons.Default.SmartToy,
                    isNarrow = isNarrow,
                    useStackedHeader = useStackedHeader,
                    testTag = "mode_vs_ai",
                    onClick = { onStartMode(GameMode.VS_AI) }
                )
            }
            item {
                GameModeActionCard(
                    title = GameMode.ONLINE_RANKED.title,
                    subtitle = "Competitive 1v1 ELO • $rankedEqualStatsNote",
                    badge = rankedPreSeasonBadge,
                    accent = CrimsonStrike,
                    icon = Icons.Default.EmojiEvents,
                    isNarrow = isNarrow,
                    useStackedHeader = useStackedHeader,
                    testTag = "mode_online_ranked",
                    onClick = { onStartMode(GameMode.ONLINE_RANKED) }
                )
            }
            item {
                GameModeActionCard(
                    title = GameMode.ONLINE_CASUAL.title,
                    subtitle = "Unranked real-time 1v1 online battle",
                    badge = "CASUAL PVP",
                    accent = EmeraldOnline,
                    icon = Icons.Default.Public,
                    isNarrow = isNarrow,
                    useStackedHeader = useStackedHeader,
                    testTag = "mode_online_casual",
                    onClick = { onStartMode(GameMode.ONLINE_CASUAL) }
                )
            }
            item {
                GameModeActionCard(
                    title = GameMode.PRIVATE_ROOM.title,
                    subtitle = "Create a room code or invite an online friend",
                    badge = "FRIEND 1v1",
                    accent = CobaltGuard,
                    icon = Icons.Default.Lock,
                    isNarrow = isNarrow,
                    useStackedHeader = useStackedHeader,
                    testTag = "mode_private_room",
                    onClick = { onStartMode(GameMode.PRIVATE_ROOM) }
                )
            }
            item {
                GameModeActionCard(
                    title = GameMode.TRAINING.title,
                    subtitle = "Practice combos, specials & finishers with HP regen",
                    badge = "PRACTICE",
                    accent = Color(0xFFA855F7),
                    icon = Icons.Default.FitnessCenter,
                    isNarrow = isNarrow,
                    useStackedHeader = useStackedHeader,
                    testTag = "mode_training",
                    onClick = { onStartMode(GameMode.TRAINING) }
                )
            }

            // All 10 Selectable Animal Fighters — Vertical Movable Up & Down, Directly Clickable
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("home_fighter_section_header"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SELECT ANIMAL FIGHTER (10)",
                            style = if (isNarrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                            color = SolarGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Scroll up/down & tap any animal to equip or unlock",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenRoster,
                        border = BorderStroke(1.dp, ArcadeAmber.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("home_open_full_roster_button")
                    ) {
                        Text("UPGRADE", maxLines = 1, color = ArcadeAmber)
                    }
                }
            }

            items(
                items = AnimalCatalog.all,
                key = { it.id.name }
            ) { fighterSpec ->
                val isSelected = fighterSpec.id == activeAnimal
                val isUnlocked = profile.hasUnlocked(fighterSpec.id)
                val fighterStats = profile.computedStatsFor(fighterSpec.id)
                HomeFighterRowCard(
                    spec = fighterSpec,
                    maxHp = fighterStats.maxHp,
                    attack = fighterStats.attack,
                    speed = fighterStats.speed,
                    isSelected = isSelected,
                    isUnlocked = isUnlocked,
                    isNarrow = isNarrow,
                    onClick = {
                        if (isUnlocked) {
                            onSelectFighter(fighterSpec.id)
                        } else {
                            onInspectLockedFighter(fighterSpec.id)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun HomeFighterRowCard(
    spec: com.example.model.AnimalSpec,
    maxHp: Int,
    attack: Int,
    speed: Int,
    isSelected: Boolean,
    isUnlocked: Boolean,
    isNarrow: Boolean,
    onClick: () -> Unit
) {
    val accent = Color(spec.accentColorHex)
    val hasSprite = AnimalSpriteCache.supportsSprites(spec.id)
    val borderColor = when {
        isSelected -> EmeraldOnline
        isUnlocked -> accent.copy(alpha = 0.65f)
        else -> SteelBorder
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) Color(0xFF132620) else CharcoalPanel
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .border(if (isSelected) 2.dp else 1.2.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("home_fighter_card_${spec.id.name}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accent.copy(alpha = if (isSelected) 0.22f else 0.12f), Color.Transparent)
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to (if (isSelected) EmeraldOnline else accent),
                                0.018f to (if (isSelected) EmeraldOnline else accent),
                                0.0181f to Color.Transparent,
                                1.0f to Color.Transparent
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isNarrow) 52.dp else 60.dp)
                        .clip(CircleShape)
                        .background(ObsidianArena)
                        .border(2.dp, if (isSelected) EmeraldOnline else accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasSprite) {
                        Image(
                            painter = painterResource(
                                id = AnimalSpriteCache.resolveDrawableRes(spec.id, SpriteAnimKey.PORTRAIT)
                            ),
                            contentDescription = "${spec.id.displayName} fighter portrait",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(3.dp)
                        )
                    } else {
                        AnimalPortraitCanvas(
                            animalId = spec.id,
                            facingRight = true,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.id.displayName.uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${spec.archetype} • HP $maxHp • ATK $attack • SPD $speed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "SUPER: ${spec.specialName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Surface(
                    color = when {
                        isSelected -> EmeraldOnline.copy(alpha = 0.22f)
                        isUnlocked -> ArcadeAmber.copy(alpha = 0.18f)
                        else -> SteelSurface
                    },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isSelected -> EmeraldOnline
                            isUnlocked -> ArcadeAmber
                            else -> SteelBorder
                        }
                    ),
                    modifier = Modifier.testTag("home_fighter_status_${spec.id.name}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isSelected -> Icons.Default.CheckCircle
                                isUnlocked -> Icons.Default.SportsMma
                                else -> Icons.Default.Lock
                            },
                            contentDescription = null,
                            tint = when {
                                isSelected -> EmeraldOnline
                                isUnlocked -> SolarGold
                                else -> ArcadeAmber
                            },
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = when {
                                isSelected -> "ACTIVE"
                                isUnlocked -> "PICK"
                                else -> "${spec.unlockCost}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isSelected -> EmeraldOnline
                                isUnlocked -> SolarGold
                                else -> ArcadeAmber
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GameModeActionCard(
    title: String,
    subtitle: String,
    badge: String,
    accent: Color,
    icon: ImageVector,
    isNarrow: Boolean,
    useStackedHeader: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val iconBoxSize = if (isNarrow) 44.dp else 48.dp
    val iconGlyphSize = if (isNarrow) 24.dp else 26.dp
    val hPad = if (isNarrow) 12.dp else 16.dp

    Card(
        colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .border(1.5.dp, accent.copy(alpha = 0.62f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accent.copy(alpha = 0.16f), Color.Transparent)
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to accent,
                                0.018f to accent,
                                0.0181f to Color.Transparent,
                                1.0f to Color.Transparent
                            )
                        )
                    )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = hPad + 4.dp, end = hPad, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(iconBoxSize)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.22f))
                        .border(1.dp, accent.copy(alpha = 0.50f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(iconGlyphSize)
                )
            }
            Spacer(Modifier.width(if (isNarrow) 12.dp else 14.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (useStackedHeader) {
                    Text(
                        text = title,
                        style = if (isNarrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("${testTag}_title")
                    )
                    Spacer(Modifier.height(4.dp))
                    GameModeBadgePill(
                        badge = badge,
                        accent = accent,
                        testTag = "${testTag}_badge"
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${testTag}_title")
                        )
                        Spacer(Modifier.width(8.dp))
                        GameModeBadgePill(
                            badge = badge,
                            accent = accent,
                            testTag = "${testTag}_badge"
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
                Icon(
                    imageVector = Icons.Default.SportsMma,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun GameModeBadgePill(
    badge: String,
    accent: Color,
    testTag: String
) {
    Surface(
        color = accent.copy(alpha = 0.18f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, accent.copy(alpha = 0.40f))
    ) {
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 7.dp, vertical = 2.dp)
                .testTag(testTag)
        )
    }
}
