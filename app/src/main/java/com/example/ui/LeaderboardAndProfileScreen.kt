package com.example.ui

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PrivacyTip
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.OwnerAccess
import com.example.model.AnimalId
import com.example.model.AppConfig
import com.example.model.ArenaStage
import com.example.model.BattleRecord
import com.example.model.GameMode
import com.example.model.LeaderboardEntry
import com.example.model.UserProfile
import com.example.ui.arena.AnimalPortraitCanvas
import com.example.ui.components.OnlineNowPill
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.CrimsonStrike
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SolarGold
import com.example.ui.theme.SteelBorder
import com.example.ads.ConsentUiState
import com.example.viewmodel.UiState

@Composable
fun LeaderboardAndProfileScreen(
    profile: UserProfile,
    leaderboardState: UiState<List<LeaderboardEntry>>,
    battleHistoryState: UiState<List<BattleRecord>>,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
    isDeletingAccount: Boolean = false,
    needsDeleteReauth: Boolean = false,
    onDeleteAccount: (String) -> Unit = {},
    onReauthenticateForDelete: () -> Unit = {},
    onDismissDeleteReauth: () -> Unit = {},
    adConsentState: ConsentUiState = ConsentUiState(),
    isTestAdsMode: Boolean = true,
    onOpenAdPrivacyOptions: () -> Unit = {},
    onlinePlayersCount: Int? = null,
    onlineUserIds: Set<String> = emptySet(),
    onOpenOnlineLobby: () -> Unit = {},
    isOwnerAdmin: Boolean = false,
    appConfig: AppConfig = AppConfig(),
    isSavingOwnerConfig: Boolean = false,
    onSaveOwnerConfig: (Boolean, Boolean, Boolean) -> Unit = { _, _, _ -> }
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianArena)
            .padding(16.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(Icons.Default.EmojiEvents, contentDescription = null) },
                modifier = Modifier.testTag("tab_leaderboard")
            ) {
                Text("Leaderboard")
            }
            SegmentedButton(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(Icons.Default.History, contentDescription = null) },
                modifier = Modifier.testTag("tab_profile_history")
            ) {
                Text("Profile & History")
            }
        }

        if (onlinePlayersCount != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GLOBAL PLAYERS & RANKS",
                    style = MaterialTheme.typography.labelLarge,
                    color = ArcadeAmber,
                    modifier = Modifier.weight(1f)
                )
                OnlineNowPill(
                    onlineCount = onlinePlayersCount,
                    label = "ONLINE NOW",
                    testTag = "leaderboard_online_count_pill",
                    onClick = onOpenOnlineLobby
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (selectedTab == 0) {
            LeaderboardTab(profile.userId, leaderboardState, onlineUserIds)
        } else {
            ProfileAndHistoryTab(
                profile = profile,
                historyState = battleHistoryState,
                isDeletingAccount = isDeletingAccount,
                needsDeleteReauth = needsDeleteReauth,
                onSignOut = onSignOut,
                onDeleteAccount = onDeleteAccount,
                onReauthenticateForDelete = onReauthenticateForDelete,
                onDismissDeleteReauth = onDismissDeleteReauth,
                adConsentState = adConsentState,
                isTestAdsMode = isTestAdsMode,
                onOpenAdPrivacyOptions = onOpenAdPrivacyOptions,
                isOwnerAdmin = isOwnerAdmin,
                appConfig = appConfig,
                isSavingOwnerConfig = isSavingOwnerConfig,
                onSaveOwnerConfig = onSaveOwnerConfig
            )
        }
    }
}

@Composable
private fun LeaderboardTab(
    currentUid: String,
    leaderboardState: UiState<List<LeaderboardEntry>>,
    onlineUserIds: Set<String>
) {
    when (leaderboardState) {
        is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = ArcadeAmber)
        }
        is UiState.Error -> Text(leaderboardState.message, color = CrimsonStrike)
        is UiState.Success -> {
            if (leaderboardState.data.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No ranked matches recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    itemsIndexed(leaderboardState.data, key = { _, e -> e.userId }) { idx, entry ->
                        val isMe = entry.userId == currentUid
                        val rankNum = idx + 1
                        val rankColor = when (rankNum) {
                            1 -> SolarGold
                            2 -> Color(0xFFE2E8F0)
                            3 -> Color(0xFFFB923C)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isMe) Color(0xFF1E293B) else CharcoalPanel
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, if (isMe) ArcadeAmber else SteelBorder, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "#$rankNum",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = rankColor,
                                    modifier = Modifier.width(44.dp)
                                )
                                val isOnlineNow = entry.userId in onlineUserIds
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    AnimalPortraitCanvas(
                                        animalId = AnimalId.fromWire(entry.favoriteAnimal),
                                        modifier = Modifier.size(44.dp).clip(CircleShape).background(ObsidianArena)
                                    )
                                    if (isOnlineNow) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(EmeraldOnline)
                                                .border(2.dp, if (isMe) Color(0xFF1E293B) else CharcoalPanel, CircleShape)
                                                .testTag("leaderboard_online_dot_${entry.userId}")
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.displayName, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                    Text(
                                        text = buildString {
                                            append("LVL ${entry.level} • ${entry.wins}W-${entry.losses}L")
                                            if (isOnlineNow) append(" • ONLINE")
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isOnlineNow) EmeraldOnline else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("${entry.rankPoints} ELO", style = MaterialTheme.typography.titleLarge, color = SolarGold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileAndHistoryTab(
    profile: UserProfile,
    historyState: UiState<List<BattleRecord>>,
    isDeletingAccount: Boolean,
    needsDeleteReauth: Boolean,
    onSignOut: () -> Unit,
    onDeleteAccount: (String) -> Unit,
    onReauthenticateForDelete: () -> Unit,
    onDismissDeleteReauth: () -> Unit,
    adConsentState: ConsentUiState,
    isTestAdsMode: Boolean,
    onOpenAdPrivacyOptions: () -> Unit,
    isOwnerAdmin: Boolean,
    appConfig: AppConfig,
    isSavingOwnerConfig: Boolean,
    onSaveOwnerConfig: (Boolean, Boolean, Boolean) -> Unit
) {
    val totalMatches = (profile.wins + profile.losses).coerceAtLeast(1L)
    val winRate = ((profile.wins * 100L) / totalMatches).toInt()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteConfirmInput by remember { mutableStateOf("") }
    val requiredPhrase = stringResource(R.string.abo_delete_account_confirm_word)

    LazyColumn(
        modifier = Modifier.testTag("profile_history_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, SteelBorder, RoundedCornerShape(18.dp))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AnimalPortraitCanvas(
                            animalId = AnimalId.fromWire(profile.selectedAnimal),
                            modifier = Modifier.size(64.dp).clip(CircleShape).background(ObsidianArena)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.displayName, style = MaterialTheme.typography.headlineMedium, color = Color.White)
                            Text(
                                "Level ${profile.level} • ${profile.rankPoints} ELO • ${profile.coins} Coins",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SolarGold
                            )
                            Text(
                                "${profile.wins} Wins • ${profile.losses} Losses ($winRate% Win Rate)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        enabled = !isDeletingAccount,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("SIGN OUT")
                    }

                    OutlinedButton(
                        onClick = {
                            deleteConfirmInput = ""
                            showDeleteDialog = true
                        },
                        enabled = !isDeletingAccount,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonStrike),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CrimsonStrike.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("delete_account_button")
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isDeletingAccount) {
                                stringResource(R.string.abo_delete_account_in_progress)
                            } else {
                                stringResource(R.string.abo_delete_account_button).uppercase()
                            }
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SteelBorder, RoundedCornerShape(16.dp))
                    .testTag("ad_privacy_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.PrivacyTip,
                            contentDescription = null,
                            tint = ArcadeAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.abo_ads_privacy_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }
                    Text(
                        text = if (isTestAdsMode) {
                            stringResource(R.string.abo_ads_privacy_test_notice)
                        } else {
                            stringResource(R.string.abo_ads_privacy_live_notice)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ArcadeAmber
                    )
                    val consentDetail = when {
                        !adConsentState.canRequestAds -> stringResource(R.string.abo_ads_privacy_no_consent_status)
                        adConsentState.nonPersonalizedAdsOnly -> stringResource(R.string.abo_ads_privacy_npa_status)
                        else -> stringResource(R.string.abo_ads_privacy_personalized_status)
                    }
                    Text(
                        text = consentDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onOpenAdPrivacyOptions,
                        enabled = !adConsentState.isUpdating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("ad_privacy_options_button")
                    ) {
                        Text(stringResource(R.string.abo_ads_privacy_options_button))
                    }
                }
            }
        }

        if (isOwnerAdmin) {
            item {
                var autoArenaDraft by remember(appConfig.autoArenaDefault) { mutableStateOf(appConfig.autoArenaDefault) }
                var newFeaturesDraft by remember(appConfig.newFeaturesEnabled) { mutableStateOf(appConfig.newFeaturesEnabled) }
                var maintenanceDraft by remember(appConfig.maintenanceMode) { mutableStateOf(appConfig.maintenanceMode) }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, EmeraldOnline.copy(alpha = 0.75f), RoundedCornerShape(16.dp))
                        .testTag("owner_controls_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.AdminPanelSettings,
                                contentDescription = null,
                                tint = EmeraldOnline,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "OWNER CONTROLS (VERIFIED)",
                                style = MaterialTheme.typography.titleMedium,
                                color = EmeraldOnline
                            )
                        }
                        Text(
                            text = "Authorized account: ${OwnerAccess.OWNER_EMAIL}. Writes are enforced by Firestore security rules.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto Arena Default", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            Switch(
                                checked = autoArenaDraft,
                                onCheckedChange = { autoArenaDraft = it },
                                modifier = Modifier.testTag("owner_toggle_auto_arena")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("New Features Enabled", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            Switch(
                                checked = newFeaturesDraft,
                                onCheckedChange = { newFeaturesDraft = it },
                                modifier = Modifier.testTag("owner_toggle_new_features")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Maintenance Mode", style = MaterialTheme.typography.bodyMedium, color = Color.White)
                            Switch(
                                checked = maintenanceDraft,
                                onCheckedChange = { maintenanceDraft = it },
                                modifier = Modifier.testTag("owner_toggle_maintenance")
                            )
                        }
                        Button(
                            onClick = {
                                onSaveOwnerConfig(autoArenaDraft, newFeaturesDraft, maintenanceDraft)
                            },
                            enabled = !isSavingOwnerConfig,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = EmeraldOnline,
                                contentColor = ObsidianArena
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("owner_save_config_button")
                        ) {
                            Text(if (isSavingOwnerConfig) "SAVING..." else "SAVE OWNER CONFIG")
                        }
                    }
                }
            }
        }

        item {
            Text("RECENT 1 VS 1 BATTLES", style = MaterialTheme.typography.titleLarge, color = ArcadeAmber)
        }

        when (historyState) {
            is UiState.Loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ArcadeAmber)
                }
            }
            is UiState.Error -> item {
                Text(historyState.message, color = CrimsonStrike)
            }
            is UiState.Success -> {
                if (historyState.data.isEmpty()) {
                    item {
                        Text(
                            "No 1v1 matches completed yet. Enter the arena!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    items(historyState.data, key = { it.id }) { rec ->
                        val won = rec.result == "WIN"
                        val isDraw = rec.result == "DRAW"
                        val isDisputed = rec.result == "DISPUTED"
                        val badgeColor = when {
                            won -> EmeraldOnline
                            isDraw || isDisputed -> ArcadeAmber
                            else -> CrimsonStrike
                        }
                        val badgeLabel = when {
                            isDraw -> stringResource(R.string.abo_history_result_draw)
                            isDisputed -> stringResource(R.string.abo_history_result_disputed)
                            else -> rec.result
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().border(1.dp, SteelBorder, RoundedCornerShape(14.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = badgeColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        badgeLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = badgeColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${AnimalId.fromWire(rec.playerAnimal).displayName} vs ${rec.opponentName} (${AnimalId.fromWire(rec.opponentAnimal).displayName})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White
                                    )
                                    Text(
                                        "${GameMode.fromWire(rec.mode).title} • ${ArenaStage.fromWire(rec.stage).title} • ${rec.roundsScore}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("+${rec.coinsEarned} C", style = MaterialTheme.typography.labelLarge, color = SolarGold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) showDeleteDialog = false },
            containerColor = CharcoalPanel,
            title = {
                Text(
                    stringResource(R.string.abo_delete_account_title),
                    color = CrimsonStrike
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(R.string.abo_delete_account_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                    OutlinedTextField(
                        value = deleteConfirmInput,
                        onValueChange = { deleteConfirmInput = it.trim().uppercase().take(12) },
                        label = { Text(stringResource(R.string.abo_delete_account_input_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("delete_account_confirm_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteAccount(deleteConfirmInput)
                    },
                    enabled = deleteConfirmInput == requiredPhrase && !isDeletingAccount,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonStrike, contentColor = Color.White),
                    modifier = Modifier.height(48.dp).testTag("delete_account_confirm_button")
                ) {
                    Text(stringResource(R.string.abo_delete_account_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    enabled = !isDeletingAccount,
                    modifier = Modifier.height(48.dp).testTag("delete_account_cancel_button")
                ) {
                    Text(stringResource(R.string.abo_delete_account_cancel))
                }
            },
            modifier = Modifier.testTag("delete_account_dialog")
        )
    }

    if (needsDeleteReauth) {
        AlertDialog(
            onDismissRequest = onDismissDeleteReauth,
            containerColor = CharcoalPanel,
            title = { Text(stringResource(R.string.abo_delete_account_title), color = ArcadeAmber) },
            text = {
                Text(
                    stringResource(R.string.abo_delete_account_reauth_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White
                )
            },
            confirmButton = {
                Button(
                    onClick = onReauthenticateForDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonStrike, contentColor = Color.White),
                    modifier = Modifier.height(48.dp).testTag("delete_reauth_confirm_button")
                ) {
                    Text(stringResource(R.string.abo_delete_account_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissDeleteReauth,
                    modifier = Modifier.height(48.dp).testTag("delete_reauth_cancel_button")
                ) {
                    Text(stringResource(R.string.abo_delete_account_cancel))
                }
            },
            modifier = Modifier.testTag("delete_reauth_dialog")
        )
    }
}
