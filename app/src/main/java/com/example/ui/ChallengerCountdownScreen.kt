package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.CrimsonStrike
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SolarGold
import kotlinx.coroutines.delay

const val LOSER_CHALLENGER_WAIT_SECONDS = 5

/**
 * Shown immediately AFTER a losing player finishes (or skips) the loser-only interstitial ad.
 * Counts down 5 -> 4 -> 3 -> 2 -> 1 seconds waiting for another online challenger.
 * If no online challenger joins when the countdown reaches 0, [onAutoLaunchAiChallenger] fires
 * automatically so an AI animal fighter challenges the player right away.
 */
@Composable
fun LoserChallengerCountdownScreen(
    playerAnimal: AnimalId,
    countdownSeconds: Int = LOSER_CHALLENGER_WAIT_SECONDS,
    onlinePlayersCount: Int? = null,
    onAutoLaunchAiChallenger: () -> Unit,
    onCancelAndReturnHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeStart = countdownSeconds.coerceAtLeast(1)
    var remainingSec by remember(safeStart) { mutableIntStateOf(safeStart) }
    val spec = AnimalCatalog.byId(playerAnimal)
    val accent = Color(spec.accentColorHex)

    BackHandler {
        onCancelAndReturnHome()
    }

    LaunchedEffect(safeStart) {
        remainingSec = safeStart
        while (remainingSec > 0) {
            delay(1_000L)
            remainingSec -= 1
        }
        onAutoLaunchAiChallenger()
    }

    val ringProgress by animateFloatAsState(
        targetValue = (remainingSec.toFloat() / safeStart.toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320),
        label = "loser_countdown_ring"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        CrimsonStrike.copy(alpha = 0.22f),
                        Color(0xFF101726),
                        ObsidianArena
                    )
                )
            )
            .padding(20.dp)
            .testTag("loser_challenger_countdown_screen"),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(2.dp, accent, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = ArcadeAmber.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ArcadeAmber)
                ) {
                    Text(
                        text = if (onlinePlayersCount != null && onlinePlayersCount > 0) {
                            "WAIT FOR ANOTHER CHALLENGER • $onlinePlayersCount ONLINE"
                        } else {
                            "WAIT FOR ANOTHER CHALLENGER"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                        color = SolarGold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Text(
                    text = "NEXT FIGHT IN...",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Box(
                    modifier = Modifier
                        .size(136.dp)
                        .clip(CircleShape)
                        .background(ObsidianArena),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        progress = { ringProgress },
                        color = if (remainingSec <= 2) CrimsonStrike else SolarGold,
                        trackColor = Color(0xFF1E293B),
                        strokeWidth = 8.dp,
                        modifier = Modifier.fillMaxSize().padding(6.dp)
                    )
                    Text(
                        text = remainingSec.coerceAtLeast(0).toString(),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 54.sp,
                            fontWeight = FontWeight.Black
                        ),
                        color = if (remainingSec <= 2) CrimsonStrike else SolarGold,
                        modifier = Modifier.testTag("loser_countdown_number")
                    )
                }

                Text(
                    text = "If no online challenger arrives when the timer hits 0, an AI animal fighter will automatically challenge your ${playerAnimal.displayName}!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(4.dp))

                Button(
                    onClick = onAutoLaunchAiChallenger,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldOnline,
                        contentColor = ObsidianArena
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("loser_fight_ai_now_button")
                ) {
                    Text("FIGHT AI CHALLENGER NOW", fontWeight = FontWeight.Black)
                }

                OutlinedButton(
                    onClick = onCancelAndReturnHome,
                    border = BorderStroke(1.2.dp, CrimsonStrike.copy(alpha = 0.8f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("loser_countdown_cancel_button")
                ) {
                    Text("CANCEL & RETURN HOME", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
