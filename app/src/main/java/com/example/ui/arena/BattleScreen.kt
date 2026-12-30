package com.example.ui.arena

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.battle.BattlePhase
import com.example.battle.BattleState
import com.example.battle.FighterActionState
import com.example.battle.FighterRuntimeState
import com.example.battle.MatchOutcomeSummary
import com.example.battle.ProjectileWave
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.GameMode
import com.example.ui.theme.ArcadeAmber
import com.example.ui.theme.CharcoalPanel
import com.example.ui.theme.CobaltGuard
import com.example.ui.theme.CrimsonStrike
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.HealthGreen
import com.example.ui.theme.HealthRed
import com.example.ui.theme.HealthYellow
import com.example.ui.theme.ObsidianArena
import com.example.ui.theme.SolarGold
import com.example.ui.theme.SteelBorder
import com.example.viewmodel.BattleViewModel
import com.example.viewmodel.PressedActionButtons
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class ArenaViewportMetrics(
    val groundY: Float,
    val scale: Float,
    val jumpLiftScale: Float,
    val horizontalMarginPx: Float
)

fun computeArenaViewportMetrics(
    arenaWidthPx: Float,
    arenaHeightPx: Float,
    topHudHeightPx: Float
): ArenaViewportMetrics {
    val safeW = arenaWidthPx.coerceAtLeast(1f)
    val safeH = arenaHeightPx.coerceAtLeast(1f)
    val groundY = safeH * ARENA_GROUND_FRACTION
    val safeTopHud = topHudHeightPx.coerceIn(0f, groundY * 0.45f)
    val playableBand = (groundY - safeTopHud).coerceAtLeast(safeH * 0.35f)
    val maxScaleForFloorMargin = ((safeH - groundY - 4f) / 24f).coerceAtLeast(0.45f)
    val standingTargetPx = playableBand * 0.65f
    val scale = min(standingTargetPx / 132f, maxScaleForFloorMargin).coerceIn(0.48f, 2.05f)
    val availableJumpHeadroom = (playableBand - (132f * scale) - 8f).coerceAtLeast(18f)
    val jumpLiftScale = min(scale * 0.74f, availableJumpHeadroom / 140f).coerceAtLeast(0.18f)
    val horizontalMarginPx = (64f * scale).coerceAtMost(safeW * 0.11f)
    return ArenaViewportMetrics(
        groundY = groundY,
        scale = scale,
        jumpLiftScale = jumpLiftScale,
        horizontalMarginPx = horizontalMarginPx
    )
}

fun formatMatchClock(secondsRemaining: Float): String {
    val totalSecs = ceil(secondsRemaining.toDouble()).toInt().coerceAtLeast(0)
    val mins = totalSecs / 60
    val secs = totalSecs % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}

@Composable
fun BattleScreen(
    battleViewModel: BattleViewModel,
    onRematch: () -> Unit,
    onExitBattle: () -> Unit
) {
    val state by battleViewModel.battleState.collectAsStateWithLifecycle()
    val outcome by battleViewModel.outcomeSummary.collectAsStateWithLifecycle()
    val isPaused by battleViewModel.isPaused.collectAsStateWithLifecycle()
    val animTime by battleViewModel.animTimeSec.collectAsStateWithLifecycle()
    val pressedButtons by battleViewModel.pressedButtons.collectAsStateWithLifecycle()
    val joystickVector by battleViewModel.joystickVector.collectAsStateWithLifecycle()
    val vmNotice by battleViewModel.superNoticeBanner.collectAsStateWithLifecycle()

    BackHandler {
        if (outcome == null) {
            battleViewModel.togglePause()
        } else {
            onExitBattle()
        }
    }

    val battle = state ?: return

    val (shakeX, shakeY) = computeDampedCameraShakeOffset(battle.screenShake, animTime)
    val activeNotice = vmNotice?.takeIf { it.isNotBlank() } ?: battle.superNoticeText
    val isPreFight = battle.phase == BattlePhase.WAITING_FOR_PLAYERS ||
        battle.phase == BattlePhase.VS_SPLASH ||
        battle.phase == BattlePhase.ROUND_INTRO ||
        battle.phase == BattlePhase.COUNTDOWN

    var topHudHeightPx by remember { mutableIntStateOf(0) }
    var arenaWidthPx by remember { mutableIntStateOf(1) }
    var arenaHeightPx by remember { mutableIntStateOf(1) }
    val spriteCache = rememberAnimalSpriteCache()
    val effectsQuality = rememberArenaEffectsQuality()
    val canvasScratch = rememberArenaCanvasScratch()

    val targetCamera = computeArcadeCamera(
        battle = battle,
        arenaWidthPx = arenaWidthPx.toFloat(),
        arenaHeightPx = arenaHeightPx.toFloat(),
        isPreFight = isPreFight
    )
    val smoothCamZoom by animateFloatAsState(
        targetValue = targetCamera.zoom,
        animationSpec = tween(durationMillis = 120, easing = LinearOutSlowInEasing),
        label = "camera_zoom"
    )
    val smoothCamPanX by animateFloatAsState(
        targetValue = targetCamera.panXPx,
        animationSpec = tween(durationMillis = 110, easing = LinearOutSlowInEasing),
        label = "camera_pan_x"
    )
    val smoothCamPanY by animateFloatAsState(
        targetValue = targetCamera.panYPx,
        animationSpec = tween(durationMillis = 110, easing = LinearOutSlowInEasing),
        label = "camera_pan_y"
    )

    // F3 & F4 fix: smooth monotonic entrance glide using phaseTimerSec (replays on rematch/rounds 2-3)
    val targetEntranceFrac = computePreFightEntranceFraction(
        phase = battle.phase,
        phaseBannerText = battle.phaseBannerText,
        animTimeSec = animTime,
        phaseTimerSec = battle.phaseTimerSec
    )
    val smoothEntranceFrac by animateFloatAsState(
        targetValue = targetEntranceFrac,
        animationSpec = tween(
            durationMillis = if (isPreFight) 650 else 0,
            easing = LinearOutSlowInEasing
        ),
        label = "entrance_frac"
    )
    val effectiveEntranceFrac = if (isPreFight) smoothEntranceFrac else 0f

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianArena)
    ) {
        val shortLandscape = maxHeight < 460.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Arena + HUD (strictly clipped above the control deck so shakes/sprites never bleed)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .testTag("battle_arena_viewport")
            ) {
                // Dynamic arcade camera + damped screen shake inside graphicsLayer (zero black seams)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged {
                            arenaWidthPx = it.width.coerceAtLeast(1)
                            arenaHeightPx = it.height.coerceAtLeast(1)
                        }
                        .graphicsLayer {
                            val extraX = (abs(shakeX) * 2.4f) / size.width.coerceAtLeast(1f)
                            val extraY = (abs(shakeY) * 2.4f) / size.height.coerceAtLeast(1f)
                            val effectiveScale = smoothCamZoom + maxOf(extraX, extraY)
                            val maxTx = (size.width * (effectiveScale - 1f)) * 0.5f
                            val maxTy = (size.height * (effectiveScale - 1f)) * 0.5f
                            scaleX = effectiveScale
                            scaleY = effectiveScale
                            translationX = (smoothCamPanX + shakeX.toFloat()).coerceIn(-maxTx, maxTx)
                            translationY = (smoothCamPanY + shakeY.toFloat()).coerceIn(-maxTy, maxTy)
                        }
                        .clipToBounds()
                ) {
                    StageBackdrop(
                        stage = battle.stage,
                        animTimeSec = animTime,
                        modifier = Modifier.fillMaxSize(),
                        quality = effectsQuality
                    )

                    // Fighters + Living Reactions + Animal Super Waves + Sparks Canvas
                    Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
                        val w = size.width
                        val h = size.height
                        val metrics = computeArenaViewportMetrics(w, h, topHudHeightPx.toFloat())
                        val usableWidth = (w - 2f * metrics.horizontalMarginPx).coerceAtLeast(1f)
                        val maxEntranceOffset = w * 0.18f
                        val p1EntranceOffset = -maxEntranceOffset * effectiveEntranceFrac
                        val p2EntranceOffset = maxEntranceOffset * effectiveEntranceFrac

                        // F1 fix: Super vignette & speed lines draw strictly BEHIND both fighters
                        drawSuperBackdropVfx(
                            battle = battle,
                            metrics = metrics,
                            animTimeSec = animTime,
                            quality = effectsQuality,
                            p1VisualOffsetPx = p1EntranceOffset,
                            p2VisualOffsetPx = p2EntranceOffset
                        )

                        // High-speed arcade afterimage trails behind fast/skill/super fighters
                        drawFighterSpeedAfterimages(
                            fighter = battle.p1,
                            arenaWidthPx = w,
                            groundYPx = metrics.groundY,
                            scale = metrics.scale,
                            jumpLiftScale = metrics.jumpLiftScale,
                            horizontalMarginPx = metrics.horizontalMarginPx,
                            animTimeSec = animTime,
                            quality = effectsQuality,
                            visualOffsetXPx = p1EntranceOffset
                        )
                        drawFighterSpeedAfterimages(
                            fighter = battle.p2,
                            arenaWidthPx = w,
                            groundYPx = metrics.groundY,
                            scale = metrics.scale,
                            jumpLiftScale = metrics.jumpLiftScale,
                            horizontalMarginPx = metrics.horizontalMarginPx,
                            animTimeSec = animTime,
                            quality = effectsQuality,
                            visualOffsetXPx = p2EntranceOffset
                        )

                        drawFighterInArena(
                            fighter = battle.p1,
                            arenaWidthPx = w,
                            groundYPx = metrics.groundY,
                            scale = metrics.scale,
                            animTimeSec = animTime,
                            jumpLiftScale = metrics.jumpLiftScale,
                            horizontalMarginPx = metrics.horizontalMarginPx,
                            spriteCache = spriteCache,
                            quality = effectsQuality,
                            isPreFight = isPreFight,
                            visualOffsetXPx = p1EntranceOffset,
                            scratchPath = canvasScratch.primaryPath
                        )
                        drawFighterInArena(
                            fighter = battle.p2,
                            arenaWidthPx = w,
                            groundYPx = metrics.groundY,
                            scale = metrics.scale,
                            animTimeSec = animTime,
                            jumpLiftScale = metrics.jumpLiftScale,
                            horizontalMarginPx = metrics.horizontalMarginPx,
                            spriteCache = spriteCache,
                            quality = effectsQuality,
                            isPreFight = isPreFight,
                            visualOffsetXPx = p2EntranceOffset,
                            scratchPath = canvasScratch.primaryPath
                        )

                        drawArenaGroundReactions(
                            battle = battle,
                            metrics = metrics,
                            animTimeSec = animTime,
                            quality = effectsQuality,
                            p1VisualOffsetPx = p1EntranceOffset,
                            p2VisualOffsetPx = p2EntranceOffset
                        )

                        for (proj in battle.projectiles) {
                            drawAnimalSuperProjectile(
                                proj = proj,
                                w = w,
                                groundY = metrics.groundY,
                                scale = metrics.scale,
                                t = animTime,
                                jumpLiftScale = metrics.jumpLiftScale,
                                horizontalMarginPx = metrics.horizontalMarginPx
                            )
                        }

                        for (spark in battle.sparks) {
                            val sx = metrics.horizontalMarginPx + (spark.x / 1000f) * usableWidth
                            val sy = metrics.groundY - spark.y * metrics.jumpLiftScale
                            val ratio = (spark.lifeSec / spark.maxLifeSec).coerceIn(0f, 1f)
                            val r = spark.radius * metrics.scale * (1.28f - ratio * 0.36f)
                            drawImpactBurstAndRings(
                                center = Offset(sx, sy),
                                radius = r,
                                color = Color(spark.colorHex),
                                ratio = ratio,
                                isBlockSpark = spark.isBlockSpark,
                                scale = metrics.scale
                            )
                        }
                    }

                    // Floating Damage / Combo / Super Name Callouts (high-contrast arcade pills)
                    if (battle.callouts.isNotEmpty()) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp)
                        ) {
                            val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                            val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                            battle.callouts.forEach { callout ->
                                val xFrac = (callout.x / 1000f).coerceIn(0.08f, 0.78f)
                                val yFrac = (ARENA_GROUND_FRACTION - 0.14f - (callout.y / 380f) * 0.45f)
                                    .coerceIn(0.24f, ARENA_GROUND_FRACTION - 0.08f)
                                val calloutColor = Color(callout.colorHex)
                                Surface(
                                    color = ObsidianArena.copy(alpha = 0.76f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.2.dp, calloutColor.copy(alpha = 0.85f)),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .offset {
                                            IntOffset(
                                                x = (xFrac * maxW * 0.86f).roundToInt(),
                                                y = (yFrac * maxH).roundToInt()
                                            )
                                        }
                                ) {
                                    Text(
                                        text = callout.text,
                                        color = calloutColor,
                                        style = MaterialTheme.typography.titleLarge.copy(
                                            fontSize = (14.5f * callout.scale).coerceIn(13f, 24f).sp,
                                            fontWeight = FontWeight.Black
                                        ),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Upper HUD: P1 HP (left), 5:00 Clock (center), AI/P2 HP (right) — anchored steady above arena
                ArcadeTopHud(
                    battle = battle,
                    animTime = animTime,
                    spriteCache = spriteCache,
                    onPause = { battleViewModel.togglePause() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .onSizeChanged { topHudHeightPx = it.height }
                )

                // Insufficient Energy Notification ("NEED 50% SUPER")
                if (activeNotice.isNotBlank()) {
                    Surface(
                        color = Color(0xEE7F1D1D),
                        shape = RoundedCornerShape(999.dp),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, CrimsonStrike),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 74.dp)
                            .testTag("super_insufficient_notice")
                    ) {
                        Text(
                            text = activeNotice,
                            style = MaterialTheme.typography.labelLarge,
                            color = SolarGold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                // Training Mode Helper Bar
                if (battle.mode == GameMode.TRAINING) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = battle.trainingDummyAutoBlock,
                            onClick = { battleViewModel.toggleTrainingAutoBlock() },
                            label = { Text("Dummy Block", style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("training_dummy_block_chip")
                        )
                        Surface(
                            color = CharcoalPanel.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, SteelBorder)
                        ) {
                            Text(
                                text = "COMBO: ${battle.p1.comboCount}  |  DMG: ${battle.p1.totalDamageDealt}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SolarGold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        IconButton(
                            onClick = { battleViewModel.resetTrainingPositions() },
                            modifier = Modifier
                                .size(48.dp)
                                .background(CharcoalPanel.copy(alpha = 0.88f), CircleShape)
                                .testTag("training_reset_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reset Training", tint = ArcadeAmber)
                        }
                    }
                }

                // Dramatic Center Phase Banner ("WAITING FOR PLAYERS", "1..5", "FIGHT!", "K.O.!", "TIME OVER!")
                if ((battle.phase != BattlePhase.FIGHTING && battle.phase != BattlePhase.MATCH_OVER) || battle.fightBannerTimerSec > 0f) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isPreFight) {
                            PreFightVsBadge(
                                p1Name = battle.p1.name,
                                p2Name = battle.p2.name,
                                stageTitle = battle.stage.title
                            )
                        }
                        PhaseSplashBanner(
                            title = battle.phaseBannerText,
                            subtitle = battle.phaseSubText
                        )
                    }
                }
            }

            val controlsLocked = battle.phase == BattlePhase.WAITING_FOR_PLAYERS || battle.phase == BattlePhase.COUNTDOWN

            val forwardSign = if (battle.p2.x >= battle.p1.x) 1f else -1f
            val holdingForward = (joystickVector.first * forwardSign) > 0.35f

            // Bottom Touchscreen Fighting Control Deck
            ArcadeControlsDeck(
                p1 = battle.p1,
                controlsLocked = controlsLocked,
                shortLandscape = shortLandscape,
                pressedButtons = pressedButtons,
                joystickVector = joystickVector,
                holdingForward = holdingForward,
                onJoystickChanged = battleViewModel::onJoystickChanged,
                onButtonAChanged = battleViewModel::onButtonAPressedChanged,
                onButtonBChanged = battleViewModel::onButtonBPressedChanged,
                onButtonCChanged = battleViewModel::onButtonCPressedChanged,
                onButtonDChanged = battleViewModel::onButtonDPressedChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF141923), ObsidianArena))
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = if (shortLandscape) 4.dp else 8.dp)
            )
        }

        // Pause / Exit / Resume Overlay + Active Animal Move Guide
        if (isPaused && outcome == null) {
            BattlePauseOverlay(
                battle = battle,
                onResume = { battleViewModel.togglePause() },
                onExit = onExitBattle
            )
        }

        // Post-Match Victory / Defeat Overlay
        outcome?.let { summary ->
            MatchResultOverlay(
                battle = battle,
                summary = summary,
                allowRematch = !battle.mode.online && battle.mode != GameMode.TRAINING,
                onRematch = onRematch,
                onExit = onExitBattle
            )
        }
    }
}

private fun DrawScope.drawAnimalSuperProjectile(
    proj: ProjectileWave,
    w: Float,
    groundY: Float,
    scale: Float,
    t: Float,
    jumpLiftScale: Float = scale * 0.72f,
    horizontalMarginPx: Float = 0f
) {
    val usableWidth = (w - 2f * horizontalMarginPx).coerceAtLeast(1f)
    val px = horizontalMarginPx + (proj.x / 1000f) * usableWidth
    val py = groundY - proj.y * jumpLiftScale
    val color = Color(proj.colorHex)
    val baseRadius = (proj.radius * 0.45f) * scale
    when {
        proj.isGroundWave -> {
            val waveW = baseRadius * 2.2f
            val accentStroke = when (proj.animalId) {
                AnimalId.GORILLA -> Color(0xFF38BDF8)
                AnimalId.HIPPOPOTAMUS -> Color(0xFF2DD4BF)
                else -> Color(0xFFFEF08A)
            }
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, color, Color.Transparent),
                    center = Offset(px, groundY - 6f * scale),
                    radius = baseRadius * 1.5f
                ),
                topLeft = Offset(px - waveW * 0.5f, groundY - 20f * scale),
                size = Size(waveW, 26f * scale)
            )
            drawArc(
                color = accentStroke,
                startAngle = 190f,
                sweepAngle = 160f,
                useCenter = false,
                topLeft = Offset(px - waveW * 0.44f, groundY - 28f * scale),
                size = Size(waveW * 0.88f, 24f * scale),
                style = Stroke(width = 4.5f * scale, cap = StrokeCap.Round)
            )
            if (proj.animalId == AnimalId.HIPPOPOTAMUS) {
                // Extra water splash droplets rising from tidal wave
                for (d in -1..1) {
                    drawCircle(
                        color = Color(0xFF99F6E4).copy(alpha = 0.85f),
                        radius = 4.5f * scale,
                        center = Offset(px + d * 12f * scale, groundY - (26f + kotlin.math.abs(sin(t * 14f + d)) * 12f) * scale)
                    )
                }
            } else if (proj.animalId == AnimalId.GORILLA) {
                // Electric zigzag crest on Chestquake wave
                drawLine(
                    color = Color(0xFFE0F2FE),
                    start = Offset(px - 10f * scale, groundY - 12f * scale),
                    end = Offset(px, groundY - 30f * scale),
                    strokeWidth = 3.5f * scale,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFE0F2FE),
                    start = Offset(px, groundY - 30f * scale),
                    end = Offset(px + 10f * scale, groundY - 14f * scale),
                    strokeWidth = 3.5f * scale,
                    cap = StrokeCap.Round
                )
            }
        }
        proj.animalId == AnimalId.LION -> {
            for (ring in 1..3) {
                drawCircle(
                    color = color.copy(alpha = 0.85f / ring),
                    radius = baseRadius * (0.55f * ring),
                    center = Offset(px, py),
                    style = Stroke(width = 5f * scale)
                )
            }
        }
        proj.animalId == AnimalId.WOLF -> {
            // Layered frost-blue sonic howl crescents
            val forward = proj.vx >= 0f
            for (ring in 0..1) {
                val shift = (if (forward) -1f else 1f) * ring * 10f * scale
                drawArc(
                    color = if (ring == 0) Color(0xFFE0F2FE) else color,
                    startAngle = if (forward) -70f else 110f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(px + shift - baseRadius, py - baseRadius),
                    size = Size(baseRadius * 2f, baseRadius * 2f),
                    style = Stroke(width = (8f - ring * 3f) * scale, cap = StrokeCap.Round)
                )
            }
        }
        proj.animalId == AnimalId.ELEPHANT || proj.animalId == AnimalId.GORILLA -> {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, color, Color.Transparent),
                    center = Offset(px, groundY - 8f * scale),
                    radius = baseRadius * 1.9f
                ),
                topLeft = Offset(px - baseRadius * 1.6f, groundY - 26f * scale),
                size = Size(baseRadius * 3.2f, 34f * scale)
            )
        }
        else -> {
            when (proj.animalId) {
                AnimalId.BLACK_PANTHER -> {
                    drawArc(
                        color = color,
                        startAngle = if (proj.vx > 0f) -75f else 105f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(px - baseRadius, py - baseRadius),
                        size = Size(baseRadius * 2f, baseRadius * 2f),
                        style = Stroke(width = 10f * scale, cap = StrokeCap.Round)
                    )
                }
                AnimalId.TIGER -> {
                    // Blazing triple claw wave
                    for (i in -1..1) {
                        drawLine(
                            color = color,
                            start = Offset(px - 18f * scale, py + i * 11f * scale),
                            end = Offset(px + 22f * scale, py + i * 11f * scale - 8f * scale),
                            strokeWidth = 6f * scale,
                            cap = StrokeCap.Round
                        )
                    }
                }
                AnimalId.RHINOCEROS -> {
                    val dir = if (proj.vx > 0f) 1f else -1f
                    drawLine(
                        color = color,
                        start = Offset(px - dir * 32f * scale, py + 12f * scale),
                        end = Offset(px + dir * 28f * scale, py - 24f * scale),
                        strokeWidth = 11f * scale,
                        cap = StrokeCap.Round
                    )
                }
                else -> {
                    val pulse = 1f + 0.14f * sin(t * 18f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, color, Color.Transparent),
                            center = Offset(px, py),
                            radius = baseRadius * 1.45f * pulse
                        ),
                        radius = baseRadius * 1.45f * pulse,
                        center = Offset(px, py)
                    )
                }
            }
        }
    }
}

@Composable
private fun ArcadeTopHud(
    battle: BattleState,
    animTime: Float,
    spriteCache: AnimalSpriteCache,
    onPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Player 1 HUD (Upper Left)
            FighterHudSide(
                fighter = battle.p1,
                roundWins = battle.p1RoundWins,
                alignLeft = true,
                animTime = animTime,
                spriteCache = spriteCache,
                barTestTag = "p1_health_bar",
                modifier = Modifier.weight(1f)
            )

            // Center 5-Minute Match Timer
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 6.dp)
            ) {
                Surface(
                    color = CharcoalPanel.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        2.dp,
                        if (battle.roundTimerSec <= 30f && battle.mode != GameMode.TRAINING) CrimsonStrike else ArcadeAmber
                    )
                ) {
                    Text(
                        text = if (battle.mode == GameMode.TRAINING) "∞" else formatMatchClock(battle.roundTimerSec),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black),
                        color = if (battle.roundTimerSec <= 30f && battle.mode != GameMode.TRAINING) CrimsonStrike else SolarGold,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .testTag("match_timer_text")
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "R${battle.roundNumber}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color.White
                    )
                    if (battle.mode.online) {
                        Surface(
                            color = EmeraldOnline.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(0.8.dp, EmeraldOnline)
                        ) {
                            Text(
                                text = "LIVE",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, fontWeight = FontWeight.Black),
                                color = EmeraldOnline,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            // AI / Player 2 HUD (Upper Right)
            FighterHudSide(
                fighter = battle.p2,
                roundWins = battle.p2RoundWins,
                alignLeft = false,
                animTime = animTime,
                spriteCache = spriteCache,
                barTestTag = "p2_health_bar",
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = onPause,
                modifier = Modifier
                    .size(48.dp)
                    .background(CharcoalPanel.copy(alpha = 0.85f), CircleShape)
                    .border(1.2.dp, ArcadeAmber.copy(alpha = 0.72f), CircleShape)
                    .testTag("pause_battle_button")
            ) {
                Icon(Icons.Default.Pause, contentDescription = "Pause Battle", tint = SolarGold)
            }
        }
    }
}

@Composable
private fun FighterHudSide(
    fighter: FighterRuntimeState,
    roundWins: Int,
    alignLeft: Boolean,
    animTime: Float,
    spriteCache: AnimalSpriteCache,
    barTestTag: String,
    modifier: Modifier = Modifier
) {
    val spec = AnimalCatalog.byId(fighter.animalId)
    val signatureAccent = Color(spec.accentColorHex)
    val targetHpFraction = (fighter.hp.toFloat() / fighter.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
    val smoothHpFraction by animateFloatAsState(targetValue = targetHpFraction, label = "hp_smooth")
    val trailFraction = (fighter.trailingHp / fighter.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
    val isTakingHit = fighter.action == FighterActionState.HIT_STUN ||
        fighter.action == FighterActionState.KNOCKDOWN ||
        (trailFraction - smoothHpFraction) > 0.04f
    val barGradient = when {
        smoothHpFraction > 0.5f -> listOf(EmeraldOnline, HealthGreen)
        smoothHpFraction > 0.25f -> listOf(ArcadeAmber, HealthYellow)
        else -> listOf(CrimsonStrike, HealthRed)
    }

    Column(
        modifier = modifier,
        horizontalAlignment = if (alignLeft) Alignment.Start else Alignment.End
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (alignLeft) Arrangement.Start else Arrangement.End
        ) {
            if (alignLeft) {
                AnimalPortraitCanvas(
                    animalId = fighter.animalId,
                    facingRight = true,
                    animTimeSec = animTime,
                    spriteCache = spriteCache,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(CharcoalPanel)
                        .border(2.dp, signatureAccent, CircleShape)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = fighter.name.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Black),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!alignLeft) {
                Spacer(Modifier.width(5.dp))
                AnimalPortraitCanvas(
                    animalId = fighter.animalId,
                    facingRight = false,
                    animTimeSec = animTime,
                    spriteCache = spriteCache,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(CharcoalPanel)
                        .border(2.dp, signatureAccent, CircleShape)
                )
            }
        }

        Spacer(Modifier.height(3.dp))

        // Arcade health bar with delayed amber/white damage trail and hit flash rim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xE60B0F19))
                .border(
                    width = if (isTakingHit) 2.2.dp else 1.5.dp,
                    color = if (isTakingHit) Color.White else signatureAccent.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(6.dp)
                )
                .testTag(barTestTag)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(trailFraction)
                    .align(if (alignLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(listOf(CrimsonStrike, SolarGold.copy(alpha = 0.9f)))
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(smoothHpFraction)
                    .align(if (alignLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .background(Brush.horizontalGradient(barGradient))
            )
            // Subtle glossy top arcade sheen line
            Box(
                modifier = Modifier
                    .fillMaxWidth(smoothHpFraction)
                    .height(3.dp)
                    .align(if (alignLeft) Alignment.TopStart else Alignment.TopEnd)
                    .background(Color.White.copy(alpha = 0.35f))
            )
        }

        Spacer(Modifier.height(3.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!alignLeft && fighter.comboCount >= 2) {
                Surface(
                    color = signatureAccent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, signatureAccent)
                ) {
                    Text(
                        text = "${fighter.comboCount} HITS!",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Black),
                        color = SolarGold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
            for (r in 1..2) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (roundWins >= r) SolarGold else Color(0xFF334155))
                        .border(1.dp, if (roundWins >= r) Color.White else SteelBorder, CircleShape)
                )
            }
            if (alignLeft && fighter.comboCount >= 2) {
                Surface(
                    color = signatureAccent.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, signatureAccent)
                ) {
                    Text(
                        text = "${fighter.comboCount} HITS!",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Black),
                        color = SolarGold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PreFightVsBadge(
    p1Name: String,
    p2Name: String,
    stageTitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .testTag("pre_fight_vs_badge"),
        color = Color(0xCC0B0E14),
        shape = RoundedCornerShape(999.dp),
        border = androidx.compose.foundation.BorderStroke(1.5.dp, ArcadeAmber.copy(alpha = 0.85f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = p1Name.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = SolarGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                color = CrimsonStrike,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = "VS",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(
                text = p2Name.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "• ${stageTitle.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = ArcadeAmber.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PhaseSplashBanner(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 20.dp)
            .testTag("phase_splash_banner"),
        color = Color(0xDD0B0E14),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(2.dp, ArcadeAmber)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.displayLarge,
                color = SolarGold,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("countdown_banner_text")
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun ArcadeControlsDeck(
    p1: FighterRuntimeState,
    controlsLocked: Boolean,
    shortLandscape: Boolean,
    pressedButtons: PressedActionButtons,
    joystickVector: Pair<Float, Float>,
    holdingForward: Boolean,
    onJoystickChanged: (Float, Float) -> Unit,
    onButtonAChanged: (Boolean) -> Unit,
    onButtonBChanged: (Boolean) -> Unit,
    onButtonCChanged: (Boolean) -> Unit,
    onButtonDChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val compact = maxWidth < 380.dp
        val joystickSize = when {
            compact -> 88.dp
            shortLandscape -> 104.dp
            maxWidth >= 420.dp -> 122.dp
            else -> 108.dp
        }
        val actionButtonSize = when {
            compact -> 48.dp
            shortLandscape -> 50.dp
            maxWidth >= 420.dp -> 58.dp
            else -> 52.dp
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Circular Virtual Movement Joystick (8-direction analog)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                VirtualMovementJoystick(
                    diameter = joystickSize,
                    vector = joystickVector,
                    onVectorChanged = onJoystickChanged
                )
                Text(
                    text = "◄ GUARD • ▼ CROUCH",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            // Bottom Center: Horizontal Super Power Meter (0% -> 100%, 50% Ready indicator)
            SuperPowerMeterPanel(
                superMeter = p1.superMeter,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = if (compact) 4.dp else 8.dp)
            )

            // Right: Exact Cross Formation (C top, A middle-left, B middle-right, D bottom)
            CrossActionButtonsPad(
                buttonDiameter = actionButtonSize,
                controlsLocked = controlsLocked,
                pressedButtons = pressedButtons,
                holdingForward = holdingForward,
                superReady = p1.superMeter >= 50,
                skill1CooldownSec = p1.skill1CooldownSec,
                skill2CooldownSec = p1.skill2CooldownSec,
                dodgeCooldownSec = p1.dodgeCooldownSec,
                onButtonAChanged = onButtonAChanged,
                onButtonBChanged = onButtonBChanged,
                onButtonCChanged = onButtonCChanged,
                onButtonDChanged = onButtonDChanged
            )
        }
    }
}

@Composable
private fun VirtualMovementJoystick(
    diameter: Dp,
    vector: Pair<Float, Float>,
    onVectorChanged: (Float, Float) -> Unit
) {
    var localOffset by remember { mutableStateOf(Offset.Zero) }
    val activeOffset = if (localOffset != Offset.Zero) {
        localOffset
    } else {
        Offset(vector.first, vector.second)
    }

    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1E293B), Color(0xFF0F172A))
                )
            )
            .border(2.dp, ArcadeAmber.copy(alpha = 0.72f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val radius = (size.width / 2f) * 0.62f
                    val center = Offset(size.width / 2f, size.height / 2f)

                    fun emitNormalized(pos: Offset) {
                        val delta = pos - center
                        val dist = hypot(delta.x, delta.y).coerceAtLeast(0.001f)
                        val clampedDist = dist.coerceAtMost(radius)
                        val rawMag = clampedDist / radius
                        if (rawMag < 0.06f) {
                            localOffset = Offset.Zero
                            onVectorChanged(0f, 0f)
                            return
                        }
                        val nx = (delta.x / dist) * rawMag
                        val ny = (delta.y / dist) * rawMag
                        localOffset = Offset(nx, ny)
                        onVectorChanged(nx, ny)
                    }

                    emitNormalized(down.position)
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pointer = event.changes.firstOrNull { it.id == down.id }
                        if (pointer == null || !pointer.pressed) {
                            break
                        }
                        emitNormalized(pointer.position)
                    }
                    localOffset = Offset.Zero
                    onVectorChanged(0f, 0f)
                }
            }
            .testTag("movement_joystick"),
        contentAlignment = Alignment.Center
    ) {
        // Inner 8-direction guide ring, active sector indicator & cardinal arrows
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = size.minDimension * 0.34f,
                style = Stroke(width = 1.5f)
            )
            // Subtle 45-degree diagonal tick marks for 8-direction precision
            val rOuter = size.minDimension * 0.45f
            val rInner = size.minDimension * 0.38f
            val c = Offset(size.width / 2f, size.height / 2f)
            for (deg in listOf(45f, 135f, 225f, 315f)) {
                val rad = Math.toRadians(deg.toDouble())
                drawLine(
                    color = ArcadeAmber.copy(alpha = 0.38f),
                    start = Offset(c.x + cos(rad).toFloat() * rInner, c.y + sin(rad).toFloat() * rInner),
                    end = Offset(c.x + cos(rad).toFloat() * rOuter, c.y + sin(rad).toFloat() * rOuter),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round
                )
            }
            val mag = hypot(activeOffset.x, activeOffset.y)
            if (mag > 0.18f) {
                val angleDeg = Math.toDegrees(kotlin.math.atan2(activeOffset.y.toDouble(), activeOffset.x.toDouble())).toFloat()
                drawArc(
                    color = SolarGold.copy(alpha = 0.85f),
                    startAngle = angleDeg - 22f,
                    sweepAngle = 44f,
                    useCenter = false,
                    topLeft = Offset(3f, 3f),
                    size = Size(size.width - 6f, size.height - 6f),
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                )
            }
        }
        Text(
            text = "◄",
            color = if (activeOffset.x < -0.18f) SolarGold else ArcadeAmber.copy(alpha = 0.72f),
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 7.dp)
        )
        Text(
            text = "►",
            color = if (activeOffset.x > 0.18f) SolarGold else ArcadeAmber.copy(alpha = 0.72f),
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp)
        )
        Text(
            text = "▲",
            color = if (activeOffset.y < -0.45f) SolarGold else ArcadeAmber.copy(alpha = 0.62f),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 5.dp)
        )
        Text(
            text = "▼",
            color = if (activeOffset.y > 0.45f) SolarGold else ArcadeAmber.copy(alpha = 0.62f),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
        )

        // Thumb knob
        val knobSize = diameter * 0.42f
        val maxShiftPx = (diameter.value * 0.28f)
        Box(
            modifier = Modifier
                .offset(
                    x = (activeOffset.x * maxShiftPx).dp,
                    y = (activeOffset.y * maxShiftPx).dp
                )
                .size(knobSize)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(SolarGold, ArcadeAmber)
                    )
                )
                .border(2.dp, Color.White, CircleShape)
                .testTag("movement_joystick_knob")
        )
    }
}

@Composable
private fun SuperPowerMeterPanel(
    superMeter: Int,
    modifier: Modifier = Modifier
) {
    val clamped = superMeter.coerceIn(0, 100)
    val fillFraction by animateFloatAsState(targetValue = clamped / 100f, label = "super_meter_fill")
    val isReady = clamped >= 50

    Column(
        modifier = modifier.testTag("super_power_meter"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Surface(
            color = if (isReady) SolarGold.copy(alpha = 0.22f) else CharcoalPanel,
            shape = RoundedCornerShape(999.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isReady) SolarGold else SteelBorder
            ),
            modifier = Modifier.testTag("super_ready_indicator")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Bolt,
                    contentDescription = "Super Power",
                    tint = if (isReady) SolarGold else CobaltGuard,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = if (isReady) "A+B READY!" else "SUPER",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                    color = if (isReady) SolarGold else Color.White,
                    maxLines = 1
                )
            }
        }

        // Horizontal 0% -> 100% Bar with 50% threshold marker
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF0F172A))
                .border(
                    width = 1.5.dp,
                    color = if (isReady) SolarGold else SteelBorder,
                    shape = RoundedCornerShape(9.dp)
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fillFraction)
                    .background(
                        Brush.horizontalGradient(
                            colors = if (clamped >= 100) {
                                listOf(ArcadeAmber, SolarGold, Color.White)
                            } else if (isReady) {
                                listOf(CobaltGuard, ArcadeAmber, SolarGold)
                            } else {
                                listOf(Color(0xFF1D4ED8), CobaltGuard)
                            }
                        )
                    )
            )
            // Exact 50% threshold divider line
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.85f))
            )
            Text(
                text = "$clamped%",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.sp),
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("super_power_percent_text")
            )
        }

        Text(
            text = if (isReady) "A+B (-50%)" else "+25% / 20s",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/**
 * Exact approved CROSS formation for the 4 equal-diameter circular buttons:
 *            [ C ]
 *      [ A ]       [ B ]
 *            [ D ]
 */
@Composable
private fun CrossActionButtonsPad(
    buttonDiameter: Dp,
    controlsLocked: Boolean,
    pressedButtons: PressedActionButtons,
    holdingForward: Boolean,
    superReady: Boolean,
    skill1CooldownSec: Float,
    skill2CooldownSec: Float,
    dodgeCooldownSec: Float,
    onButtonAChanged: (Boolean) -> Unit,
    onButtonBChanged: (Boolean) -> Unit,
    onButtonCChanged: (Boolean) -> Unit,
    onButtonDChanged: (Boolean) -> Unit
) {
    val labelC = when {
        holdingForward && skill1CooldownSec > 0f -> "${"%.1f".format(skill1CooldownSec)}s"
        holdingForward -> "SK1"
        else -> "PUNCH"
    }
    val labelB = when {
        holdingForward && skill2CooldownSec > 0f -> "${"%.1f".format(skill2CooldownSec)}s"
        holdingForward -> "SK2"
        superReady -> "KICK/★"
        else -> "KICK"
    }
    Layout(
        modifier = Modifier.testTag("action_buttons_cross"),
        content = {
            // Child 0: C — Upper / Punch (or Forward + C = Skill 1)
            CircularArcadeActionButton(
                letter = "C",
                actionLabel = labelC,
                baseColor = if (holdingForward && skill1CooldownSec <= 0f) SolarGold else ArcadeAmber,
                isPressed = pressedButtons.c,
                enabled = !controlsLocked,
                highlighted = holdingForward && skill1CooldownSec <= 0f,
                diameter = buttonDiameter,
                testTag = "btn_action_c",
                onPressedChanged = { if (!controlsLocked) onButtonCChanged(it) else onButtonCChanged(false) }
            )
            // Child 1: A — Middle Left / Jump + Attack (A+B = Super when 50%+)
            CircularArcadeActionButton(
                letter = "A",
                actionLabel = if (superReady) "JMP/★" else "JMP+ATK",
                baseColor = CobaltGuard,
                isPressed = pressedButtons.a,
                enabled = !controlsLocked,
                highlighted = superReady,
                diameter = buttonDiameter,
                testTag = "btn_action_a",
                onPressedChanged = { if (!controlsLocked) onButtonAChanged(it) else onButtonAChanged(false) }
            )
            // Child 2: B — Middle Right / Kick (or Forward + B = Skill 2; A+B = Super when 50%+)
            CircularArcadeActionButton(
                letter = "B",
                actionLabel = labelB,
                baseColor = if (holdingForward && skill2CooldownSec <= 0f) Color(0xFFFB7185) else CrimsonStrike,
                isPressed = pressedButtons.b,
                enabled = !controlsLocked,
                highlighted = superReady || (holdingForward && skill2CooldownSec <= 0f),
                diameter = buttonDiameter,
                testTag = "btn_action_b",
                onPressedChanged = { if (!controlsLocked) onButtonBChanged(it) else onButtonBChanged(false) }
            )
            // Child 3: D — Bottom / Dodge
            CircularArcadeActionButton(
                letter = "D",
                actionLabel = if (dodgeCooldownSec > 0f) "${"%.1f".format(dodgeCooldownSec)}s" else "DODGE",
                baseColor = EmeraldOnline,
                isPressed = pressedButtons.d,
                enabled = !controlsLocked && dodgeCooldownSec <= 0f,
                highlighted = false,
                diameter = buttonDiameter,
                testTag = "btn_action_d",
                onPressedChanged = { if (!controlsLocked) onButtonDChanged(it) else onButtonDChanged(false) }
            )
        }
    ) { measurables, constraints ->
        val dPx = buttonDiameter.roundToPx()
        val fixedConstraints = constraints.copy(
            minWidth = dPx,
            maxWidth = dPx,
            minHeight = dPx,
            maxHeight = dPx
        )
        val placeableC = measurables[0].measure(fixedConstraints)
        val placeableA = measurables[1].measure(fixedConstraints)
        val placeableB = measurables[2].measure(fixedConstraints)
        val placeableD = measurables[3].measure(fixedConstraints)

        val offsetXPx = (dPx * 1.03f).roundToInt()
        val offsetYPx = (dPx * 0.90f).roundToInt()
        val totalWidth = dPx + offsetXPx * 2
        val totalHeight = dPx + offsetYPx * 2

        val centerTopLeftX = offsetXPx
        val centerTopLeftY = offsetYPx

        layout(totalWidth, totalHeight) {
            // Exact Cross Coordinates:
            // C = Top Center
            placeableC.placeRelative(x = centerTopLeftX, y = 0)
            // A = Middle Left, B = Middle Right (horizontally aligned with equal spacing)
            placeableA.placeRelative(x = centerTopLeftX - offsetXPx, y = centerTopLeftY)
            placeableB.placeRelative(x = centerTopLeftX + offsetXPx, y = centerTopLeftY)
            // D = Bottom Center
            placeableD.placeRelative(x = centerTopLeftX, y = centerTopLeftY + offsetYPx)
        }
    }
}

@Composable
private fun CircularArcadeActionButton(
    letter: String,
    actionLabel: String,
    baseColor: Color,
    isPressed: Boolean,
    enabled: Boolean,
    highlighted: Boolean = false,
    diameter: Dp,
    testTag: String,
    onPressedChanged: (Boolean) -> Unit
) {
    val scaleFactor by animateFloatAsState(targetValue = if (isPressed) 0.90f else 1f, label = "btn_scale_$letter")
    val effectiveColor = if (enabled) baseColor else Color(0xFF475569)
    val ringColor = when {
        isPressed -> Color.White
        highlighted && enabled -> SolarGold
        else -> effectiveColor
    }

    Box(
        modifier = Modifier
            .size(diameter)
            .scale(scaleFactor)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = if (isPressed) {
                        listOf(Color.White.copy(alpha = 0.90f), effectiveColor)
                    } else {
                        listOf(effectiveColor.copy(alpha = 0.95f), effectiveColor.copy(alpha = 0.48f))
                    }
                )
            )
            .border(if (highlighted && enabled) 3.dp else 2.5.dp, ringColor, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onPressedChanged(true)
                    waitForUpOrCancellation()
                    onPressedChanged(false)
                }
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = letter,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = if (isPressed) ObsidianArena else Color.White
            )
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = if (isPressed) ObsidianArena else Color.White.copy(alpha = 0.92f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MatchResultOverlay(
    battle: BattleState,
    summary: MatchOutcomeSummary,
    allowRematch: Boolean,
    onRematch: () -> Unit,
    onExit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC07090D)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .border(
                    2.dp,
                    when {
                        summary.winnerSlot == 0 -> ArcadeAmber
                        summary.p1Won -> EmeraldOnline
                        else -> CrimsonStrike
                    },
                    RoundedCornerShape(22.dp)
                )
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val isDrawOrDispute = summary.winnerSlot == 0
                val isRound3TieDecidedOnLead = !isDrawOrDispute && (
                    summary.lastRoundOutcome == "P1_WIN_HP_LEAD" ||
                        summary.lastRoundOutcome == "P2_WIN_HP_LEAD" ||
                        summary.lastRoundOutcome == "double_ko" ||
                        summary.lastRoundOutcome == "time_over_tie"
                    )
                val titleText = when {
                    isDrawOrDispute && summary.finishReason == "disputed" ->
                        androidx.compose.ui.res.stringResource(com.example.R.string.abo_match_result_disputed)
                    isDrawOrDispute ->
                        androidx.compose.ui.res.stringResource(com.example.R.string.abo_match_result_draw)
                    summary.p1Won -> "VICTORY!"
                    else -> "DEFEATED"
                }
                val titleColor = when {
                    isDrawOrDispute -> ArcadeAmber
                    summary.p1Won -> SolarGold
                    else -> CrimsonStrike
                }
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.displayMedium,
                    color = titleColor,
                    modifier = Modifier.testTag("match_result_title")
                )
                Text(
                    text = "${battle.p1.name} ${summary.p1Rounds} - ${summary.p2Rounds} ${battle.p2.name}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White
                )
                if (isRound3TieDecidedOnLead) {
                    Text(
                        text = androidx.compose.ui.res.stringResource(com.example.R.string.abo_round3_tie_lead),
                        style = MaterialTheme.typography.labelMedium,
                        color = ArcadeAmber,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("round3_tie_lead_banner")
                    )
                }

                Surface(
                    color = ObsidianArena,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RewardStatRow("Max Combo", "${summary.maxCombo} Hits")
                        RewardStatRow("Damage Dealt", "${summary.damageDealt}")
                        RewardStatRow("Coins Earned", "+${summary.coinsEarned}")
                        RewardStatRow("XP Earned", "+${summary.xpEarned}")
                        if (summary.rankDelta != 0) {
                            val sign = if (summary.rankDelta > 0) "+" else ""
                            RewardStatRow("Rank Points", "$sign${summary.rankDelta}")
                        }
                    }
                }

                if (allowRematch) {
                    Button(
                        onClick = onRematch,
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("rematch_button")
                    ) {
                        Text("REMATCH")
                    }
                }
                OutlinedButton(
                    onClick = onExit,
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("return_hub_button")
                ) {
                    Text("RETURN TO HUB")
                }
            }
        }
    }
}

@Composable
private fun RewardStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, color = SolarGold)
    }
}

@Composable
private fun BattlePauseOverlay(
    battle: BattleState,
    onResume: () -> Unit,
    onExit: () -> Unit
) {
    val spec = AnimalCatalog.byId(battle.p1.animalId)
    val accent = Color(spec.accentColorHex)
    val isOnline = battle.mode.online
    var confirmForfeit by remember(battle.mode) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xCC060910))
            .testTag("battle_pause_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = CharcoalPanel),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 720.dp)
                .heightIn(max = 360.dp)
                .border(2.dp, accent, RoundedCornerShape(20.dp))
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val twoColumn = maxWidth >= 480.dp
                if (twoColumn) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PauseActionsColumn(
                            battle = battle,
                            isOnline = isOnline,
                            confirmForfeit = confirmForfeit,
                            onResume = onResume,
                            onRequestExit = {
                                if (isOnline && !confirmForfeit) confirmForfeit = true else onExit()
                            },
                            onCancelExit = { confirmForfeit = false },
                            modifier = Modifier.weight(0.46f)
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(220.dp)
                                .background(SteelBorder)
                        )
                        FighterMoveGuideColumn(
                            fighterName = battle.p1.name,
                            spec = spec,
                            accent = accent,
                            modifier = Modifier
                                .weight(0.54f)
                                .verticalScroll(rememberScrollState())
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PauseActionsColumn(
                            battle = battle,
                            isOnline = isOnline,
                            confirmForfeit = confirmForfeit,
                            onResume = onResume,
                            onRequestExit = {
                                if (isOnline && !confirmForfeit) confirmForfeit = true else onExit()
                            },
                            onCancelExit = { confirmForfeit = false },
                            modifier = Modifier.fillMaxWidth()
                        )
                        FighterMoveGuideColumn(
                            fighterName = battle.p1.name,
                            spec = spec,
                            accent = accent,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PauseActionsColumn(
    battle: BattleState,
    isOnline: Boolean,
    confirmForfeit: Boolean,
    onResume: () -> Unit,
    onRequestExit: () -> Unit,
    onCancelExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (isOnline) "MATCH MENU" else "PAUSED",
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Black),
            color = ArcadeAmber
        )
        Surface(
            color = (if (isOnline) CrimsonStrike else EmeraldOnline).copy(alpha = 0.16f),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, if (isOnline) CrimsonStrike else EmeraldOnline),
            modifier = Modifier.testTag("pause_mode_status_pill")
        ) {
            Text(
                text = if (isOnline) "ONLINE • Match stays live" else "OFFLINE • Timer frozen",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (isOnline) SolarGold else EmeraldOnline,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        Text(
            text = "${battle.stage.title} • ${battle.mode.title}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Button(
            onClick = onResume,
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldOnline, contentColor = ObsidianArena),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("resume_battle_button")
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("RESUME FIGHT", fontWeight = FontWeight.Black)
        }
        if (confirmForfeit) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancelExit,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("cancel_forfeit_button")
                ) {
                    Text("STAY")
                }
                Button(
                    onClick = onRequestExit,
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonStrike, contentColor = Color.White),
                    modifier = Modifier.weight(1.2f).height(48.dp).testTag("exit_battle_button")
                ) {
                    Text("FORFEIT", fontWeight = FontWeight.Bold)
                }
            }
        } else {
            OutlinedButton(
                onClick = onRequestExit,
                border = BorderStroke(1.5.dp, CrimsonStrike.copy(alpha = 0.85f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("exit_battle_button")
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ExitToApp,
                    contentDescription = null,
                    tint = CrimsonStrike,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isOnline) "LEAVE & FORFEIT" else "LEAVE ARENA",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FighterMoveGuideColumn(
    fighterName: String,
    spec: com.example.model.AnimalSpec,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.testTag("pause_move_guide"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${fighterName.uppercase()} MOVES",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = spec.archetype,
                    style = MaterialTheme.typography.labelSmall,
                    color = SolarGold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    maxLines = 1
                )
            }
        }
        MoveGuideRow(input = "C", name = spec.basic1Name, color = ArcadeAmber)
        MoveGuideRow(input = "B", name = spec.basic2Name, color = CrimsonStrike)
        MoveGuideRow(input = "FWD + C", name = spec.skill1Name ?: "Skill 1", color = SolarGold)
        MoveGuideRow(input = "FWD + B", name = spec.skill2Name ?: "Skill 2", color = Color(0xFFFB7185))
        MoveGuideRow(input = "A + B (50%)", name = spec.specialName, color = CobaltGuard)
        MoveGuideRow(input = "D / ◄", name = "Dodge / Guard • A = Jump+Atk", color = EmeraldOnline)
    }
}

@Composable
private fun MoveGuideRow(
    input: String,
    name: String,
    color: Color
) {
    Surface(
        color = ObsidianArena.copy(alpha = 0.78f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                color = color.copy(alpha = 0.22f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    text = input,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black, fontSize = 9.5.sp),
                    color = color,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    maxLines = 1
                )
            }
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

