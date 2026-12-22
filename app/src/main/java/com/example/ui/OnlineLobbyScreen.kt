package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AnimalId
import com.example.model.ChallengeInvite
import com.example.model.GameMode
import com.example.model.ModerationStatus
import com.example.model.OnlineMatch
import com.example.model.PresenceEntry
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
import com.example.viewmodel.PrivateRoomResultState
import com.example.viewmodel.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OnlineLobbyScreen(
    currentUid: String,
    onlinePlayersState: UiState<List<PresenceEntry>>,
    incomingInvites: List<ChallengeInvite>,
    waitingMatch: OnlineMatch?,
    isBusy: Boolean,
    onStartRanked: () -> Unit,
    onStartCasual: () -> Unit,
    onCreatePrivateRoom: () -> Unit,
    onJoinPrivateRoom: (String) -> Unit,
    onSendChallenge: (PresenceEntry) -> Unit,
    onRespondInvite: (ChallengeInvite, Boolean) -> Unit,
    onCancelWaiting: () -> Unit,
    modifier: Modifier = Modifier,
    moderationStatus: ModerationStatus = ModerationStatus(),
    privateRoomResult: PrivateRoomResultState? = null,
    onDismissPrivateRoomResult: () -> Unit = {},
    onReturnHubFromPrivateResult: () -> Unit = {}
) {
    var showJoinDialog by remember { mutableStateOf(false) }
    var roomCodeInput by remember { mutableStateOf("") }

    val selfInBattle = (onlinePlayersState as? UiState.Success)?.data
        ?.firstOrNull { it.userId == currentUid }
        ?.status == "in_battle"
    val rankedRestricted = moderationStatus.rankedRestricted &&
        (moderationStatus.cooldownUntilMs == null || moderationStatus.cooldownUntilMs > System.currentTimeMillis())

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianArena),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "ONLINE 1 VS 1 MATCHMAKING",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ArcadeAmber,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = CrimsonStrike.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CrimsonStrike)
                ) {
                    Text(
                        text = stringResource(R.string.abo_ranked_pre_season_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = CrimsonStrike,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Text(
                "Strictly 2 fighters per match • Ranked: ${stringResource(R.string.abo_ranked_equal_stats_note)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Ranked Moderation Cooldown / Warning Banner
        if (rankedRestricted || moderationStatus.disputeNotice) {
            item {
                val untilFormatted = moderationStatus.cooldownUntilMs?.let { ms ->
                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
                } ?: "later"
                val headline = if (rankedRestricted) {
                    stringResource(R.string.abo_moderation_cooldown_banner, untilFormatted)
                } else {
                    stringResource(R.string.abo_moderation_warning_banner)
                }
                val accent = if (rankedRestricted) CrimsonStrike else ArcadeAmber
                Card(
                    colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.14f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, accent, RoundedCornerShape(14.dp))
                        .testTag("lobby_moderation_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(headline, style = MaterialTheme.typography.labelLarge, color = Color.White)
                            if (moderationStatus.reasonSummary.isNotBlank()) {
                                Text(
                                    moderationStatus.reasonSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!moderationStatus.caseReferenceId.isNullOrBlank() && moderationStatus.supportContact.isNotBlank()) {
                                Text(
                                    "Appeal: ${moderationStatus.supportContact} (${moderationStatus.caseReferenceId})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArcadeAmber
                                )
                            }
                        }
                    }
                }
            }
        }

        // Private Room Post-Match Result Card (never auto-queues into public matchmaking)
        if (privateRoomResult != null) {
            item {
                val accentColor = when {
                    privateRoomResult.isDrawOrDispute -> ArcadeAmber
                    privateRoomResult.isWinner -> EmeraldOnline
                    else -> CobaltGuard
                }
                val headline = when {
                    privateRoomResult.isDrawOrDispute && privateRoomResult.finishReason == "disputed" ->
                        stringResource(R.string.abo_private_result_disputed)
                    privateRoomResult.isDrawOrDispute ->
                        stringResource(R.string.abo_private_result_draw)
                    privateRoomResult.isWinner ->
                        stringResource(R.string.abo_private_result_victory)
                    else ->
                        stringResource(R.string.abo_private_result_defeat)
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(2.dp, accentColor, RoundedCornerShape(18.dp))
                        .testTag("private_room_result_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleLarge,
                            color = accentColor,
                            modifier = Modifier.testTag("private_room_result_title")
                        )
                        Text(
                            text = "vs ${privateRoomResult.opponentName} • Score ${privateRoomResult.p1Rounds}-${privateRoomResult.p2Rounds} • +${privateRoomResult.coinsEarned} Coins • +${privateRoomResult.xpEarned} XP",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        Text(
                            text = stringResource(R.string.abo_private_result_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onDismissPrivateRoomResult()
                                    onCreatePrivateRoom()
                                },
                                enabled = !isBusy && waitingMatch == null && !selfInBattle,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ArcadeAmber,
                                    contentColor = ObsidianArena
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("private_result_new_room_button")
                            ) {
                                Text("NEW ROOM")
                            }
                            OutlinedButton(
                                onClick = onReturnHubFromPrivateResult,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("private_result_return_hub_button")
                            ) {
                                Text("HUB")
                            }
                            TextButton(
                                onClick = onDismissPrivateRoomResult,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("private_result_dismiss_button")
                            ) {
                                Text("CLOSE")
                            }
                        }
                    }
                }
            }
        }

        // Waiting Match / Room Card
        if (waitingMatch != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1A2538)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(2.dp, SolarGold, RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = SolarGold, modifier = Modifier.size(30.dp))
                        Text(
                            text = if (waitingMatch.roomCode != null) "PRIVATE ROOM: ${waitingMatch.roomCode}" else "SEARCHING FOR 1v1 OPPONENT...",
                            style = MaterialTheme.typography.titleLarge,
                            color = SolarGold
                        )
                        Text(
                            text = if (waitingMatch.roomCode != null) "Share this code with your challenger (Max 2 players)" else "Mode: ${waitingMatch.mode.uppercase()} • Stage: ${waitingMatch.stage}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White
                        )
                        OutlinedButton(
                            onClick = onCancelWaiting,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cancel_matchmaking_button")
                        ) {
                            Text("CANCEL SEARCH")
                        }
                    }
                }
            }
        }

        // Quick Matchmaking & Private Room Controls
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onStartRanked,
                    enabled = !isBusy && waitingMatch == null && !selfInBattle && !rankedRestricted,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonStrike, contentColor = Color.White),
                    modifier = Modifier.weight(1f).height(52.dp).testTag("queue_ranked_button")
                ) {
                    Icon(Icons.Default.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("RANKED 1v1")
                }
                Button(
                    onClick = onStartCasual,
                    enabled = !isBusy && waitingMatch == null && !selfInBattle,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldOnline, contentColor = ObsidianArena),
                    modifier = Modifier.weight(1f).height(52.dp).testTag("queue_casual_button")
                ) {
                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CASUAL 1v1")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onCreatePrivateRoom,
                    enabled = !isBusy && waitingMatch == null && !selfInBattle,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("create_room_button")
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CREATE ROOM")
                }
                OutlinedButton(
                    onClick = { showJoinDialog = true },
                    enabled = !isBusy && waitingMatch == null && !selfInBattle,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("join_room_button")
                ) {
                    Text("JOIN BY CODE")
                }
            }
        }

        // Incoming Invitations
        if (incomingInvites.isNotEmpty()) {
            item {
                Text("CHALLENGE INVITATIONS", style = MaterialTheme.typography.titleMedium, color = EmeraldOnline)
            }
            items(incomingInvites, key = { it.id }) { invite ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EmeraldOnline, RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AnimalPortraitCanvas(
                            animalId = AnimalId.fromWire(invite.fromAnimal),
                            modifier = Modifier.size(48.dp).clip(CircleShape).background(ObsidianArena)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(invite.fromName, style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text("Stage: ${invite.stage} • ELO ${invite.fromRank}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            onClick = { onRespondInvite(invite, true) },
                            enabled = !selfInBattle,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldOnline, contentColor = ObsidianArena),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("FIGHT")
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = { onRespondInvite(invite, false) }, modifier = Modifier.height(48.dp)) {
                            Text("NO", color = CrimsonStrike)
                        }
                    }
                }
            }
        }

        item {
            val activeOnlineCount = (onlinePlayersState as? UiState.Success)?.data
                ?.count { it.status != "offline" }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "GLOBAL ONLINE PLAYERS",
                    style = MaterialTheme.typography.titleLarge,
                    color = ArcadeAmber,
                    modifier = Modifier.weight(1f)
                )
                if (activeOnlineCount != null) {
                    Spacer(Modifier.width(8.dp))
                    OnlineNowPill(
                        onlineCount = activeOnlineCount,
                        label = "ONLINE NOW",
                        testTag = "lobby_online_count_pill"
                    )
                }
            }
        }

        when (onlinePlayersState) {
            is UiState.Loading -> item {
                Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArcadeAmber)
                }
            }
            is UiState.Error -> item {
                Text(onlinePlayersState.message, color = CrimsonStrike, style = MaterialTheme.typography.bodyMedium)
            }
            is UiState.Success -> {
                val others = onlinePlayersState.data.filter { it.userId != currentUid }
                if (others.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().border(1.dp, SteelBorder, RoundedCornerShape(16.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp).fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.Public, contentDescription = null, tint = CobaltGuard, modifier = Modifier.size(36.dp))
                                Spacer(Modifier.height(8.dp))
                                Text("No other challengers online right now", style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text(
                                    "Tap Ranked 1v1, Casual 1v1, or Create Room to open a match slot.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(others, key = { it.userId }) { player ->
                        val isInBattle = player.status == "in_battle"
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    val playerAnimal = AnimalId.fromWire(player.animalId)
                                    if (AnimalSpriteCache.supportsSprites(playerAnimal)) {
                                        Image(
                                            painter = painterResource(
                                                id = AnimalSpriteCache.resolveDrawableRes(playerAnimal, SpriteAnimKey.PORTRAIT)
                                            ),
                                            contentDescription = "${player.displayName} ${playerAnimal.displayName}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(CircleShape)
                                                .background(ObsidianArena)
                                                .border(1.5.dp, if (isInBattle) ArcadeAmber else EmeraldOnline, CircleShape)
                                        )
                                    } else {
                                        AnimalPortraitCanvas(
                                            animalId = playerAnimal,
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(CircleShape)
                                                .background(ObsidianArena)
                                                .border(1.5.dp, if (isInBattle) ArcadeAmber else EmeraldOnline, CircleShape)
                                        )
                                    }
                                    // Green online status dot or orange in-battle dot
                                    Box(
                                        modifier = Modifier
                                            .size(13.dp)
                                            .clip(CircleShape)
                                            .background(if (isInBattle) ArcadeAmber else EmeraldOnline)
                                            .border(2.dp, CharcoalPanel, CircleShape)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(player.displayName, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                    Text(
                                        "${AnimalId.fromWire(player.animalId).displayName} • LVL ${player.level} • ELO ${player.rankPoints}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = if (isInBattle) "IN BATTLE (LOCKED)" else "ONLINE • READY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isInBattle) ArcadeAmber else EmeraldOnline
                                    )
                                }
                                Button(
                                    onClick = { onSendChallenge(player) },
                                    enabled = !isInBattle && !selfInBattle && waitingMatch == null && !isBusy,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ArcadeAmber,
                                        contentColor = ObsidianArena
                                    ),
                                    modifier = Modifier.height(48.dp).testTag("challenge_${player.userId}")
                                ) {
                                    Icon(Icons.Default.SportsMma, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isInBattle) "BUSY" else "1v1")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJoinDialog) {
        AlertDialog(
            onDismissRequest = { showJoinDialog = false },
            containerColor = CharcoalPanel,
            title = { Text("Join Private 1v1 Room", color = ArcadeAmber) },
            text = {
                OutlinedTextField(
                    value = roomCodeInput,
                    onValueChange = { roomCodeInput = it.uppercase().take(8) },
                    label = { Text("Room Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("room_code_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showJoinDialog = false
                        onJoinPrivateRoom(roomCodeInput)
                    },
                    enabled = roomCodeInput.trim().length >= 4
                ) {
                    Text("JOIN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJoinDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }
}

@Composable
fun WinnerWaitingNextOpponentScreen(
    streakWins: Int,
    defeatedOpponentName: String,
    mode: GameMode,
    waitingMatch: OnlineMatch?,
    onCancelAndReturnHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianArena)
            .padding(20.dp)
            .testTag("winner_waiting_screen"),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, SolarGold, RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = EmeraldOnline.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, EmeraldOnline)
                ) {
                    Text(
                        text = "VICTORY • WIN STREAK: $streakWins",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldOnline,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Text(
                    text = "CHAMPION STANDING BY",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SolarGold
                )

                Text(
                    text = "You defeated $defeatedOpponentName. Automatically searching for your next 1v1 challenger...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )

                CircularProgressIndicator(
                    color = ArcadeAmber,
                    modifier = Modifier.size(44.dp)
                )

                Text(
                    text = if (waitingMatch != null) {
                        "Queue Active • ${mode.title} • Stage: ${waitingMatch.stage}"
                    } else {
                        "Connecting to ${mode.title} Queue..."
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = ArcadeAmber,
                    modifier = Modifier.testTag("winner_queue_status_text")
                )

                Spacer(Modifier.height(6.dp))

                OutlinedButton(
                    onClick = onCancelAndReturnHub,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("winner_cancel_search_button")
                ) {
                    Text("CANCEL SEARCH & RETURN HOME")
                }
            }
        }
    }
}
