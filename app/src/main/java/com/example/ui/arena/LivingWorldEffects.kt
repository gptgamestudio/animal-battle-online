package com.example.ui.arena

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import com.example.battle.BattlePhase
import com.example.battle.BattleState
import com.example.battle.FighterActionState
import com.example.battle.FighterRuntimeState
import com.example.model.AnimalId
import com.example.model.ArenaStage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class ArenaEffectsQuality {
    STANDARD,
    LOW
}

@Composable
fun rememberArenaEffectsQuality(context: Context = LocalContext.current): ArenaEffectsQuality {
    return remember(context) {
        detectArenaEffectsQuality(context)
    }
}

fun detectArenaEffectsQuality(context: Context?): ArenaEffectsQuality {
    val isLowRam = runCatching {
        val am = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    }.getOrDefault(false)
    val lowCpu = runCatching {
        Runtime.getRuntime().availableProcessors() <= 4
    }.getOrDefault(false)
    return if (isLowRam || lowCpu) ArenaEffectsQuality.LOW else ArenaEffectsQuality.STANDARD
}

enum class AmbientAuraStyle {
    SOLAR_RAYS,
    EMBER_WISPS,
    EARTH_MOTES,
    FURY_STEAM,
    LIGHTNING_ARCS,
    AQUA_MIST,
    LUNAR_SHARDS,
    SHADOW_SMOKE,
    TIDAL_SPRAY,
    IRON_SPARKS
}

data class FighterIdleProfile(
    val animalId: AnimalId,
    val breathRate: Float,
    val breathAmpX: Float,
    val breathAmpY: Float,
    val bobAmp: Float,
    val stanceShiftAmp: Float,
    val stanceShiftRate: Float,
    val headBobAmp: Float,
    val headTiltAmpDeg: Float,
    val tailSwayRate: Float,
    val tailSwayAmp: Float,
    val earFlickRate: Float,
    val clothWindAmp: Float,
    val auraColorHex: Long,
    val secondaryAuraColorHex: Long,
    val auraStyle: AmbientAuraStyle,
    val blinkIntervalSec: Float,
    val blinkDurationSec: Float
)

fun fighterIdleProfile(animalId: AnimalId): FighterIdleProfile = when (animalId) {
    AnimalId.LION -> FighterIdleProfile(
        animalId = AnimalId.LION,
        breathRate = 2.9f,
        breathAmpX = 0.018f,
        breathAmpY = 0.026f,
        bobAmp = 3.2f,
        stanceShiftAmp = 2.4f,
        stanceShiftRate = 1.15f,
        headBobAmp = 1.6f,
        headTiltAmpDeg = 2.2f,
        tailSwayRate = 3.4f,
        tailSwayAmp = 9.0f,
        earFlickRate = 0.9f,
        clothWindAmp = 12.0f,
        auraColorHex = 0xFFFDE047,
        secondaryAuraColorHex = 0xFFF59E0B,
        auraStyle = AmbientAuraStyle.SOLAR_RAYS,
        blinkIntervalSec = 4.2f,
        blinkDurationSec = 0.14f
    )
    AnimalId.TIGER -> FighterIdleProfile(
        animalId = AnimalId.TIGER,
        breathRate = 4.4f,
        breathAmpX = 0.022f,
        breathAmpY = 0.030f,
        bobAmp = 4.5f,
        stanceShiftAmp = 3.8f,
        stanceShiftRate = 1.95f,
        headBobAmp = 2.2f,
        headTiltAmpDeg = 3.6f,
        tailSwayRate = 5.6f,
        tailSwayAmp = 11.5f,
        earFlickRate = 1.7f,
        clothWindAmp = 14.0f,
        auraColorHex = 0xFFFB923C,
        secondaryAuraColorHex = 0xFFEF4444,
        auraStyle = AmbientAuraStyle.EMBER_WISPS,
        blinkIntervalSec = 3.5f,
        blinkDurationSec = 0.11f
    )
    AnimalId.ELEPHANT -> FighterIdleProfile(
        animalId = AnimalId.ELEPHANT,
        breathRate = 2.1f,
        breathAmpX = 0.024f,
        breathAmpY = 0.018f,
        bobAmp = 2.0f,
        stanceShiftAmp = 1.6f,
        stanceShiftRate = 0.72f,
        headBobAmp = 1.1f,
        headTiltAmpDeg = 1.4f,
        tailSwayRate = 2.2f,
        tailSwayAmp = 6.0f,
        earFlickRate = 0.65f,
        clothWindAmp = 9.0f,
        auraColorHex = 0xFFFEF08A,
        secondaryAuraColorHex = 0xFF38BDF8,
        auraStyle = AmbientAuraStyle.EARTH_MOTES,
        blinkIntervalSec = 5.1f,
        blinkDurationSec = 0.18f
    )
    AnimalId.GRIZZLY_BEAR -> FighterIdleProfile(
        animalId = AnimalId.GRIZZLY_BEAR,
        breathRate = 3.2f,
        breathAmpX = 0.028f,
        breathAmpY = 0.026f,
        bobAmp = 3.9f,
        stanceShiftAmp = 2.8f,
        stanceShiftRate = 1.05f,
        headBobAmp = 1.9f,
        headTiltAmpDeg = 2.8f,
        tailSwayRate = 2.6f,
        tailSwayAmp = 4.2f,
        earFlickRate = 1.1f,
        clothWindAmp = 10.5f,
        auraColorHex = 0xFFEF4444,
        secondaryAuraColorHex = 0xFFF97316,
        auraStyle = AmbientAuraStyle.FURY_STEAM,
        blinkIntervalSec = 4.6f,
        blinkDurationSec = 0.15f
    )
    AnimalId.GORILLA -> FighterIdleProfile(
        animalId = AnimalId.GORILLA,
        breathRate = 3.5f,
        breathAmpX = 0.027f,
        breathAmpY = 0.028f,
        bobAmp = 4.2f,
        stanceShiftAmp = 3.5f,
        stanceShiftRate = 1.48f,
        headBobAmp = 2.0f,
        headTiltAmpDeg = 3.1f,
        tailSwayRate = 3.0f,
        tailSwayAmp = 5.0f,
        earFlickRate = 1.25f,
        clothWindAmp = 11.0f,
        auraColorHex = 0xFF38BDF8,
        secondaryAuraColorHex = 0xFF93C5FD,
        auraStyle = AmbientAuraStyle.LIGHTNING_ARCS,
        blinkIntervalSec = 3.9f,
        blinkDurationSec = 0.13f
    )
    AnimalId.CROCODILE -> FighterIdleProfile(
        animalId = AnimalId.CROCODILE,
        breathRate = 2.5f,
        breathAmpX = 0.020f,
        breathAmpY = 0.017f,
        bobAmp = 2.4f,
        stanceShiftAmp = 2.2f,
        stanceShiftRate = 0.92f,
        headBobAmp = 1.4f,
        headTiltAmpDeg = 1.9f,
        tailSwayRate = 4.1f,
        tailSwayAmp = 12.5f,
        earFlickRate = 0.78f,
        clothWindAmp = 8.5f,
        auraColorHex = 0xFFA3E635,
        secondaryAuraColorHex = 0xFF14B8A6,
        auraStyle = AmbientAuraStyle.AQUA_MIST,
        blinkIntervalSec = 5.8f,
        blinkDurationSec = 0.16f
    )
    AnimalId.WOLF -> FighterIdleProfile(
        animalId = AnimalId.WOLF,
        breathRate = 4.9f,
        breathAmpX = 0.019f,
        breathAmpY = 0.027f,
        bobAmp = 4.0f,
        stanceShiftAmp = 3.6f,
        stanceShiftRate = 1.82f,
        headBobAmp = 2.4f,
        headTiltAmpDeg = 4.0f,
        tailSwayRate = 5.2f,
        tailSwayAmp = 10.5f,
        earFlickRate = 2.1f,
        clothWindAmp = 15.5f,
        auraColorHex = 0xFF7DD3FC,
        secondaryAuraColorHex = 0xFFE0F2FE,
        auraStyle = AmbientAuraStyle.LUNAR_SHARDS,
        blinkIntervalSec = 3.7f,
        blinkDurationSec = 0.10f
    )
    AnimalId.BLACK_PANTHER -> FighterIdleProfile(
        animalId = AnimalId.BLACK_PANTHER,
        breathRate = 5.1f,
        breathAmpX = 0.017f,
        breathAmpY = 0.025f,
        bobAmp = 3.6f,
        stanceShiftAmp = 4.2f,
        stanceShiftRate = 2.15f,
        headBobAmp = 1.8f,
        headTiltAmpDeg = 3.4f,
        tailSwayRate = 6.2f,
        tailSwayAmp = 13.0f,
        earFlickRate = 2.4f,
        clothWindAmp = 16.5f,
        auraColorHex = 0xFFC084FC,
        secondaryAuraColorHex = 0xFF6366F1,
        auraStyle = AmbientAuraStyle.SHADOW_SMOKE,
        blinkIntervalSec = 3.2f,
        blinkDurationSec = 0.09f
    )
    AnimalId.HIPPOPOTAMUS -> FighterIdleProfile(
        animalId = AnimalId.HIPPOPOTAMUS,
        breathRate = 2.3f,
        breathAmpX = 0.029f,
        breathAmpY = 0.021f,
        bobAmp = 2.5f,
        stanceShiftAmp = 1.9f,
        stanceShiftRate = 0.84f,
        headBobAmp = 1.3f,
        headTiltAmpDeg = 1.7f,
        tailSwayRate = 2.9f,
        tailSwayAmp = 6.8f,
        earFlickRate = 1.4f,
        clothWindAmp = 9.5f,
        auraColorHex = 0xFF2DD4BF,
        secondaryAuraColorHex = 0xFF38BDF8,
        auraStyle = AmbientAuraStyle.TIDAL_SPRAY,
        blinkIntervalSec = 4.9f,
        blinkDurationSec = 0.17f
    )
    AnimalId.RHINOCEROS -> FighterIdleProfile(
        animalId = AnimalId.RHINOCEROS,
        breathRate = 2.7f,
        breathAmpX = 0.025f,
        breathAmpY = 0.022f,
        bobAmp = 2.8f,
        stanceShiftAmp = 2.1f,
        stanceShiftRate = 0.96f,
        headBobAmp = 1.5f,
        headTiltAmpDeg = 2.4f,
        tailSwayRate = 3.3f,
        tailSwayAmp = 5.5f,
        earFlickRate = 1.55f,
        clothWindAmp = 10.0f,
        auraColorHex = 0xFFFB7185,
        secondaryAuraColorHex = 0xFFFDE68A,
        auraStyle = AmbientAuraStyle.IRON_SPARKS,
        blinkIntervalSec = 4.4f,
        blinkDurationSec = 0.13f
    )
}

private val SUPER_VIGNETTE_COLORS = listOf(Color.Transparent, Color(0x660B0E14), Color(0x99020617))

/**
 * Per-composition scratch paths to avoid per-frame [Path] allocations during Canvas drawing
 * without sharing mutable state across composables or threads.
 */
class ArenaCanvasScratch {
    val primaryPath = Path()
    val secondaryPath = Path()
}

@Composable
fun rememberArenaCanvasScratch(): ArenaCanvasScratch = remember { ArenaCanvasScratch() }

/**
 * Pure visual-only horizontal slide offset during pre-fight entrance.
 * Returns strictly 0f during [BattlePhase.FIGHTING], [BattlePhase.ROUND_KO], and
 * [BattlePhase.MATCH_OVER] so deterministic hitboxes, AI distances, and online sync
 * coordinates in [BattleEngine] are never altered.
 *
 * Uses [phaseTimerSec] for [BattlePhase.VS_SPLASH] and [BattlePhase.ROUND_INTRO] so
 * rematches and Rounds 2–3 always replay the entrance glide cleanly without depending
 * on global [animTimeSec].
 */
fun computePreFightEntranceOffsetPx(
    phase: BattlePhase,
    phaseBannerText: String,
    animTimeSec: Float,
    arenaWidthPx: Float,
    isPlayer1: Boolean,
    phaseTimerSec: Float = 0f
): Float {
    val slideFraction = computePreFightEntranceFraction(
        phase = phase,
        phaseBannerText = phaseBannerText,
        animTimeSec = animTimeSec,
        phaseTimerSec = phaseTimerSec
    )
    val safeWidth = arenaWidthPx.coerceAtLeast(1f)
    val maxOffset = safeWidth * 0.18f
    val dir = if (isPlayer1) -1f else 1f
    return dir * maxOffset * slideFraction.coerceIn(0f, 1f)
}

fun computePreFightEntranceFraction(
    phase: BattlePhase,
    phaseBannerText: String,
    animTimeSec: Float,
    phaseTimerSec: Float = 0f
): Float = when (phase) {
    BattlePhase.WAITING_FOR_PLAYERS -> {
        // Hold fighters in poised entrance readiness matching Countdown "5" so there is zero snap-out
        0.78f + 0.03f * sin(animTimeSec * 1.8f)
    }
    BattlePhase.VS_SPLASH -> {
        val duration = 1.5f
        val progress = if (phaseTimerSec > 0f) {
            ((duration - phaseTimerSec) / duration).coerceIn(0f, 1f)
        } else {
            (animTimeSec / 0.9f).coerceIn(0f, 1f)
        }
        val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        0.85f * (1f - eased) + 0.36f * eased
    }
    BattlePhase.ROUND_INTRO -> {
        val duration = 1.15f
        val progress = if (phaseTimerSec > 0f) {
            ((duration - phaseTimerSec) / duration).coerceIn(0f, 1f)
        } else {
            (animTimeSec / 1.1f).coerceIn(0f, 1f)
        }
        val glide = (progress / 0.78f).coerceIn(0f, 1f)
        val eased = 1f - (1f - glide) * (1f - glide) * (1f - glide)
        0.42f * (1f - eased)
    }
    BattlePhase.COUNTDOWN -> {
        val count = phaseBannerText.trim().toIntOrNull()
        when {
            count == null -> 0f
            count >= 5 -> 0.78f
            count == 4 -> 0.50f
            count == 3 -> 0.28f
            count == 2 -> 0.10f
            else -> 0f
        }
    }
    BattlePhase.FIGHTING, BattlePhase.MATCH_OVER, BattlePhase.ROUND_KO -> 0f
}

/**
 * Subtle, controlled camera shake clamped safely to avoid jarring HUD or viewport shifts.
 */
fun computeDampedCameraShakeOffset(
    screenShake: Float,
    animTimeSec: Float
): Pair<Int, Int> {
    if (screenShake <= 0.4f) return 0 to 0
    val magnitude = screenShake.coerceAtMost(14f)
    val x = (sin(animTimeSec * 92f) * magnitude).roundToInt()
    val y = (cos(animTimeSec * 74f) * magnitude * 0.55f).roundToInt()
    return x to y
}

fun isFighterBlinking(profile: FighterIdleProfile, t: Float): Boolean {
    if (profile.blinkIntervalSec <= 0f) return false
    val phase = ((t % profile.blinkIntervalSec) + profile.blinkIntervalSec) % profile.blinkIntervalSec
    return phase >= (profile.blinkIntervalSec - profile.blinkDurationSec)
}

fun DrawScope.drawClothSashRibbon(
    anchorX: Float,
    anchorY: Float,
    dir: Float,
    color: Color,
    accentColor: Color,
    profile: FighterIdleProfile,
    t: Float,
    alpha: Float,
    isMovingFast: Boolean,
    scale: Float = 1f,
    scratchPath: Path? = null
) {
    val windBoost = if (isMovingFast) 1.85f else 1.0f
    val amp = profile.clothWindAmp * windBoost * scale
    val wave1 = sin(t * 4.2f + profile.breathRate * 0.5f) * amp * 0.35f
    val wave2 = sin(t * 5.1f - 1.2f) * amp * 0.65f
    val tailLen = (if (isMovingFast) 42f else 28f) * scale
    val backX = -dir

    val path = scratchPath?.apply { reset() } ?: Path()
    path.moveTo(anchorX, anchorY - 4f * scale)
    path.cubicTo(
        anchorX + backX * tailLen * 0.4f, anchorY - 2f * scale + wave1,
        anchorX + backX * tailLen * 0.78f, anchorY + 8f * scale + wave2,
        anchorX + backX * tailLen, anchorY + 14f * scale + wave2 * 1.15f
    )
    path.lineTo(anchorX + backX * (tailLen - 4f * scale), anchorY + 21f * scale + wave2 * 1.1f)
    path.cubicTo(
        anchorX + backX * tailLen * 0.7f, anchorY + 15f * scale + wave2 * 0.9f,
        anchorX + backX * tailLen * 0.35f, anchorY + 6f * scale + wave1 * 0.8f,
        anchorX, anchorY + 4f * scale
    )
    path.close()
    drawPath(path = path, color = color.copy(alpha = 0.82f * alpha))
    drawLine(
        color = accentColor.copy(alpha = 0.55f * alpha),
        start = Offset(anchorX + backX * 2f * scale, anchorY),
        end = Offset(anchorX + backX * tailLen * 0.85f, anchorY + 13f * scale + wave2),
        strokeWidth = 2.0f * scale,
        cap = StrokeCap.Round
    )
}

fun DrawScope.drawFighterAmbientAura(
    animalId: AnimalId,
    px: Float,
    py: Float,
    groundYPx: Float,
    scale: Float,
    animTimeSec: Float,
    superMeter: Int,
    quality: ArenaEffectsQuality,
    isPreFight: Boolean,
    isSuperActive: Boolean = false,
    scratchPath: Path? = null
) {
    val profile = fighterIdleProfile(animalId)
    val primary = Color(profile.auraColorHex)
    val secondary = Color(profile.secondaryAuraColorHex)
    val superReady = superMeter >= 50
    val powerBoost = when {
        isSuperActive -> 1.65f
        superReady -> 1.32f
        isPreFight -> 1.15f
        else -> 0.85f
    }
    val pulse = 0.5f + 0.5f * sin(animTimeSec * (2.6f + profile.breathRate * 0.35f))
    val baseRadius = (62f + pulse * 10f) * scale * (if (isSuperActive) 1.35f else 1f)

    // Soft ambient vertical aura glow anchored behind torso
    val auraCenter = Offset(px, py - 68f * scale)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                primary.copy(alpha = (0.14f + pulse * 0.08f) * powerBoost.coerceAtMost(1.4f)),
                secondary.copy(alpha = (0.06f + pulse * 0.04f) * powerBoost.coerceAtMost(1.3f)),
                Color.Transparent
            ),
            center = auraCenter,
            radius = baseRadius
        ),
        radius = baseRadius,
        center = auraCenter
    )

    // Subtle ground energy ring
    val ringAlpha = (if (superReady) 0.34f else 0.16f) * (0.75f + 0.25f * pulse)
    val ringScale = 0.94f + pulse * 0.1f
    drawOval(
        color = primary.copy(alpha = ringAlpha),
        topLeft = Offset(px - 44f * scale * ringScale, groundYPx - 9f * scale),
        size = Size(88f * scale * ringScale, 18f * scale),
        style = Stroke(width = (if (superReady) 3.0f else 1.8f) * scale)
    )

    val moteCount = when {
        quality == ArenaEffectsQuality.LOW -> if (superReady || isSuperActive) 4 else 2
        isSuperActive -> 9
        superReady -> 7
        isPreFight -> 6
        else -> 4
    }
    for (i in 0 until moteCount) {
        val seed = i * 1.91f + animalId.ordinal * 0.73f
        val cycle = ((animTimeSec * (0.48f + (i % 3) * 0.12f) + seed) % 1f)
        val driftX = sin(animTimeSec * 2.4f + seed * 2f) * (24f + (i % 3) * 9f) * scale
        val mx = px + driftX
        val my = py - (12f + cycle * 124f) * scale
        val fade = sin(cycle * PI).toFloat().coerceIn(0f, 1f) * (if (superReady) 0.85f else 0.58f)
        val moteColor = if (i % 2 == 0) primary else secondary

        when (profile.auraStyle) {
            AmbientAuraStyle.SOLAR_RAYS, AmbientAuraStyle.IRON_SPARKS -> {
                drawLine(
                    color = moteColor.copy(alpha = fade),
                    start = Offset(mx, my + 8f * scale),
                    end = Offset(mx, my - 4f * scale),
                    strokeWidth = 2.6f * scale,
                    cap = StrokeCap.Round
                )
            }
            AmbientAuraStyle.LIGHTNING_ARCS -> {
                val zig = (if (i % 2 == 0) 6f else -6f) * scale
                drawLine(
                    color = moteColor.copy(alpha = fade),
                    start = Offset(mx - zig * 0.5f, my + 7f * scale),
                    end = Offset(mx + zig * 0.5f, my),
                    strokeWidth = 2.2f * scale,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color.White.copy(alpha = fade * 0.85f),
                    start = Offset(mx + zig * 0.5f, my),
                    end = Offset(mx - zig * 0.3f, my - 8f * scale),
                    strokeWidth = 1.6f * scale,
                    cap = StrokeCap.Round
                )
            }
            AmbientAuraStyle.SHADOW_SMOKE, AmbientAuraStyle.FURY_STEAM, AmbientAuraStyle.AQUA_MIST -> {
                drawCircle(
                    color = moteColor.copy(alpha = fade * 0.65f),
                    radius = (4.0f + (1f - cycle) * 4.5f) * scale,
                    center = Offset(mx, my)
                )
            }
            AmbientAuraStyle.LUNAR_SHARDS -> {
                val s = 4.2f * scale
                val shardPath = scratchPath?.apply { reset() } ?: Path()
                shardPath.moveTo(mx, my - s)
                shardPath.lineTo(mx + s * 0.65f, my)
                shardPath.lineTo(mx, my + s)
                shardPath.lineTo(mx - s * 0.65f, my)
                shardPath.close()
                drawPath(path = shardPath, color = moteColor.copy(alpha = fade))
            }
            else -> {
                drawCircle(
                    color = moteColor.copy(alpha = fade),
                    radius = (2.8f + (i % 2) * 1.4f) * scale,
                    center = Offset(mx, my)
                )
            }
        }
    }
}

private fun stageDustColor(stage: ArenaStage): Color = when (stage) {
    ArenaStage.SAVANNA -> Color(0xFFE7C57D)
    ArenaStage.JUNGLE -> Color(0xFF99F6E4)
    ArenaStage.ICE -> Color(0xFFE0F2FE)
    ArenaStage.VOLCANO -> Color(0xFFFB923C)
    ArenaStage.DESERT -> Color(0xFFFCD34D)
    ArenaStage.ISLAND -> Color(0xFFCCFBF1)
}

/**
 * F1 fix: Draws the cinematic Super Attack backdrop vignette and radial speed lines
 * strictly BEHIND both fighters so neither sprite is darkened or obscured.
 */
fun DrawScope.drawSuperBackdropVfx(
    battle: BattleState,
    metrics: ArenaViewportMetrics,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    p1VisualOffsetPx: Float = 0f,
    p2VisualOffsetPx: Float = 0f
) {
    val p1Super = battle.p1.action == FighterActionState.SPECIAL_ATTACK ||
        battle.p1.action == FighterActionState.FINISHER
    val p2Super = battle.p2.action == FighterActionState.SPECIAL_ATTACK ||
        battle.p2.action == FighterActionState.FINISHER
    if (!p1Super && !p2Super) return

    val w = size.width
    val h = size.height
    val usableWidth = (w - 2f * metrics.horizontalMarginPx).coerceAtLeast(1f)
    val scale = metrics.scale
    val focalFighter = if (p1Super) battle.p1 else battle.p2
    val focalOffset = if (p1Super) p1VisualOffsetPx else p2VisualOffsetPx
    val fx = metrics.horizontalMarginPx + (focalFighter.x / 1000f) * usableWidth + focalOffset
    val fy = metrics.groundY - 76f * scale
    val superAccent = Color(fighterIdleProfile(focalFighter.animalId).auraColorHex)

    drawRect(
        brush = Brush.radialGradient(
            colors = SUPER_VIGNETTE_COLORS,
            center = Offset(fx, fy),
            radius = max(w, h) * 0.72f
        )
    )
    val lineCount = if (quality == ArenaEffectsQuality.LOW) 8 else 14
    for (i in 0 until lineCount) {
        val angle = i * (2.0 * PI / lineCount) + animTimeSec * 3.8f
        val rIn = 82f * scale + (i % 3) * 18f * scale
        val rOut = max(w, h) * 0.55f
        drawLine(
            color = superAccent.copy(alpha = 0.28f + 0.14f * abs(sin(animTimeSec * 9f + i))),
            start = Offset(fx + cos(angle).toFloat() * rIn, fy + sin(angle).toFloat() * rIn),
            end = Offset(fx + cos(angle).toFloat() * rOut, fy + sin(angle).toFloat() * rOut),
            strokeWidth = (if (i % 2 == 0) 4.0f else 2.0f) * scale,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Draws foreground ground-contact combat reactions (landing dust/splash puffs, floor shockwaves,
 * entrance slide dust, and heavy-hit flying debris). Always call AFTER fighters are drawn.
 */
fun DrawScope.drawArenaGroundReactions(
    battle: BattleState,
    metrics: ArenaViewportMetrics,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    p1VisualOffsetPx: Float = 0f,
    p2VisualOffsetPx: Float = 0f
) {
    val w = size.width
    val usableWidth = (w - 2f * metrics.horizontalMarginPx).coerceAtLeast(1f)
    val scale = metrics.scale
    val dustBase = stageDustColor(battle.stage)

    drawFighterGroundReactions(
        fighter = battle.p1,
        px = metrics.horizontalMarginPx + (battle.p1.x / 1000f) * usableWidth + p1VisualOffsetPx,
        groundY = metrics.groundY,
        scale = scale,
        dustColor = dustBase,
        animTimeSec = animTimeSec,
        quality = quality,
        entranceActive = abs(p1VisualOffsetPx) > 6f * scale
    )
    drawFighterGroundReactions(
        fighter = battle.p2,
        px = metrics.horizontalMarginPx + (battle.p2.x / 1000f) * usableWidth + p2VisualOffsetPx,
        groundY = metrics.groundY,
        scale = scale,
        dustColor = dustBase,
        animTimeSec = animTimeSec,
        quality = quality,
        entranceActive = abs(p2VisualOffsetPx) > 6f * scale
    )

    // Heavy hit / skill impact shockwave & debris flying off stage floor
    if (battle.screenShake > 1.8f) {
        val intensity = (battle.screenShake / 14f).coerceIn(0f, 1f)
        val midX = metrics.horizontalMarginPx + (((battle.p1.x + battle.p2.x) * 0.5f) / 1000f) * usableWidth
        val shockW = (76f + (1f - intensity) * 110f) * scale
        drawOval(
            color = dustBase.copy(alpha = 0.50f * intensity),
            topLeft = Offset(midX - shockW * 0.5f, metrics.groundY - 11f * scale),
            size = Size(shockW, 22f * scale),
            style = Stroke(width = (4.5f * intensity + 1.5f) * scale)
        )
        val debrisCount = if (quality == ArenaEffectsQuality.LOW) 4 else 8
        for (i in 0 until debrisCount) {
            val side = if (i % 2 == 0) 1f else -1f
            val spread = (18f + (i / 2) * 16f + (1f - intensity) * 44f) * scale
            val lift = (sin((1f - intensity * 0.6f) * PI).toFloat() * (14f + (i % 3) * 12f)) * scale
            val dx = midX + side * spread
            val dy = metrics.groundY - 4f * scale - lift
            drawCircle(
                color = dustBase.copy(alpha = 0.72f * intensity),
                radius = (2.8f + (i % 3) * 1.4f) * scale,
                center = Offset(dx, dy)
            )
        }
    }
}

/** Convenience wrapper calling both Super backdrop VFX and ground reactions. */
fun DrawScope.drawArenaCombatReactions(
    battle: BattleState,
    metrics: ArenaViewportMetrics,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    p1VisualOffsetPx: Float = 0f,
    p2VisualOffsetPx: Float = 0f
) {
    drawSuperBackdropVfx(battle, metrics, animTimeSec, quality, p1VisualOffsetPx, p2VisualOffsetPx)
    drawArenaGroundReactions(battle, metrics, animTimeSec, quality, p1VisualOffsetPx, p2VisualOffsetPx)
}

private fun DrawScope.drawFighterGroundReactions(
    fighter: FighterRuntimeState,
    px: Float,
    groundY: Float,
    scale: Float,
    dustColor: Color,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    entranceActive: Boolean
) {
    // Jump takeoff or landing dust puffs
    val landingFactor = (fighter.landingTimerSec / 0.14f).coerceIn(0f, 1f)
    if (landingFactor > 0f) {
        val spread = (1f - landingFactor) * 52f * scale + 18f * scale
        val puffCount = if (quality == ArenaEffectsQuality.LOW) 2 else 4
        for (i in 0 until puffCount) {
            val side = if (i % 2 == 0) -1f else 1f
            val offsetDist = spread * (0.65f + (i / 2) * 0.45f)
            drawCircle(
                color = dustColor.copy(alpha = landingFactor * 0.58f),
                radius = (11f + (1f - landingFactor) * 12f) * scale,
                center = Offset(px + side * offsetDist, groundY - 6f * scale - (i / 2) * 6f * scale)
            )
        }
        drawOval(
            color = dustColor.copy(alpha = landingFactor * 0.48f),
            topLeft = Offset(px - spread * 1.15f, groundY - 9f * scale),
            size = Size(spread * 2.3f, 18f * scale),
            style = Stroke(width = 3.2f * scale)
        )
    }

    // Heavy / skill slam floor crack glow
    if (fighter.action == FighterActionState.HEAVY_ATTACK ||
        fighter.action == FighterActionState.SKILL_1 ||
        fighter.action == FighterActionState.SPECIAL_ATTACK ||
        fighter.action == FighterActionState.FINISHER
    ) {
        val p = if (fighter.actionDurationSec > 0f) {
            (fighter.actionTimerSec / fighter.actionDurationSec).coerceIn(0f, 1f)
        } else 0f
        if (p in 0.22f..0.78f && fighter.y < 16f) {
            val wave = ((p - 0.22f) / 0.56f).coerceIn(0f, 1f)
            val accent = Color(fighterIdleProfile(fighter.animalId).auraColorHex)
            drawOval(
                color = accent.copy(alpha = (1f - wave) * 0.52f),
                topLeft = Offset(px - (38f + wave * 58f) * scale, groundY - 9f * scale),
                size = Size((76f + wave * 116f) * scale, 18f * scale),
                style = Stroke(width = 3.8f * scale)
            )
        }
    }

    // Running or pre-fight entrance trailing dust puffs
    if (entranceActive || fighter.action == FighterActionState.RUN_DASH) {
        val trailDir = if (fighter.facingRight) -1f else 1f
        val puffCount = if (quality == ArenaEffectsQuality.LOW) 2 else 3
        for (i in 0 until puffCount) {
            val cycle = ((animTimeSec * 4.5f + i * 0.33f) % 1f)
            drawCircle(
                color = dustColor.copy(alpha = (1f - cycle) * 0.42f),
                radius = (5f + cycle * 9f) * scale,
                center = Offset(
                    px + trailDir * (16f + cycle * 38f) * scale,
                    groundY - (4f + cycle * 12f) * scale
                )
            )
        }
    }
}

/**
 * Draws sweeping colorful stadium spotlight beams, subtle center emblem, and glowing left/right
 * boundary rails so the 2D fighting stage feels like a high-energy arcade arena.
 */
fun DrawScope.drawArenaSpotlightAndRails(
    stage: ArenaStage,
    w: Float,
    h: Float,
    groundY: Float,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    scratchPath: Path? = null
) {
    val accent = Color(stage.accentColorHex)
    val railPulse = 0.42f + 0.25f * abs(sin(animTimeSec * 2.2f))

    // Left & right sweeping diagonal spotlight beams behind fighters
    val beamCount = if (quality == ArenaEffectsQuality.LOW) 2 else 3
    for (i in 0 until beamCount) {
        val originX = when (i) {
            0 -> w * 0.16f
            1 -> w * 0.84f
            else -> w * 0.50f
        }
        val sweep = sin(animTimeSec * (0.55f + i * 0.18f) + i * 1.9f) * w * 0.12f
        val topHalf = 18f + i * 4f
        val bottomHalf = 74f + i * 12f
        val targetX = originX + sweep
        val beamColor = if (i % 2 == 0) accent else Color.White
        val path = scratchPath?.apply { reset() } ?: Path()
        path.moveTo(originX - topHalf, 0f)
        path.lineTo(originX + topHalf, 0f)
        path.lineTo(targetX + bottomHalf, groundY)
        path.lineTo(targetX - bottomHalf, groundY)
        path.close()
        drawPath(
            path = path,
            brush = Brush.verticalGradient(
                colors = listOf(
                    beamColor.copy(alpha = 0.11f),
                    beamColor.copy(alpha = 0.04f),
                    Color.Transparent
                ),
                startY = 0f,
                endY = groundY
            )
        )
    }

    // Center fighting ring floor emblem (subtle glowing diamond oval)
    drawOval(
        color = accent.copy(alpha = 0.16f * railPulse + 0.08f),
        topLeft = Offset(w * 0.5f - 108f, groundY - 8f),
        size = Size(216f, 22f),
        style = Stroke(width = 2.6f)
    )

    // Left & right glowing arena corner boundary energy rails
    val railHeight = h * 0.42f
    for (isLeft in listOf(true, false)) {
        val edgeX = if (isLeft) 4f else w - 4f
        drawLine(
            color = accent.copy(alpha = railPulse),
            start = Offset(edgeX, groundY),
            end = Offset(edgeX, (groundY - railHeight).coerceAtLeast(0f)),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = railPulse * 0.55f),
            start = Offset(edgeX, groundY),
            end = Offset(edgeX, (groundY - railHeight * 0.65f).coerceAtLeast(0f)),
            strokeWidth = 2f,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Draws vibrant arcade speed-lines and translucent neon afterimage silhouettes behind fast-moving,
 * dashing, dodging, skill, or super-attacking animal fighters.
 */
fun DrawScope.drawFighterSpeedAfterimages(
    fighter: FighterRuntimeState,
    arenaWidthPx: Float,
    groundYPx: Float,
    scale: Float,
    jumpLiftScale: Float,
    horizontalMarginPx: Float,
    animTimeSec: Float,
    quality: ArenaEffectsQuality,
    visualOffsetXPx: Float = 0f
) {
    val isHighEnergyAction = fighter.action == FighterActionState.RUN_DASH ||
        fighter.action == FighterActionState.DODGE ||
        fighter.action == FighterActionState.SKILL_1 ||
        fighter.action == FighterActionState.SKILL_2 ||
        fighter.action == FighterActionState.SPECIAL_ATTACK ||
        fighter.action == FighterActionState.FINISHER ||
        fighter.action == FighterActionState.JUMP_ATTACK ||
        abs(fighter.vx) > 220f
    if (!isHighEnergyAction) return

    val profile = fighterIdleProfile(fighter.animalId)
    val primary = Color(profile.auraColorHex)
    val secondary = Color(profile.secondaryAuraColorHex)
    val usableWidth = (arenaWidthPx - 2f * horizontalMarginPx).coerceAtLeast(1f)
    val px = horizontalMarginPx + (fighter.x / 1000f) * usableWidth + visualOffsetXPx
    val py = groundYPx - fighter.y * jumpLiftScale
    val trailDir = when {
        fighter.vx > 20f -> -1f
        fighter.vx < -20f -> 1f
        fighter.facingRight -> -1f
        else -> 1f
    }
    val ghostCount = if (quality == ArenaEffectsQuality.LOW) 2 else 3
    val isSuper = fighter.action == FighterActionState.SPECIAL_ATTACK ||
        fighter.action == FighterActionState.FINISHER

    for (i in 1..ghostCount) {
        val alpha = ((0.34f - i * 0.08f) * if (isSuper) 1.35f else 1f).coerceIn(0.06f, 0.45f)
        val gx = px + trailDir * (i * 22f * scale)
        val gy = py - 66f * scale
        val gw = (if (isSuper) 62f else 52f) * scale
        val gh = (if (isSuper) 118f else 104f) * scale
        drawOval(
            brush = Brush.verticalGradient(
                colors = listOf(
                    (if (i % 2 == 1) primary else secondary).copy(alpha = alpha),
                    secondary.copy(alpha = alpha * 0.45f),
                    Color.Transparent
                ),
                startY = gy - gh * 0.5f,
                endY = gy + gh * 0.5f
            ),
            topLeft = Offset(gx - gw * 0.5f, gy - gh * 0.5f),
            size = Size(gw, gh)
        )
    }

    // Crisp horizontal arcade motion streaks
    val streakCount = if (quality == ArenaEffectsQuality.LOW) 2 else 4
    for (s in 0 until streakCount) {
        val yOffset = (26f + s * 28f) * scale
        val flicker = 0.45f + 0.55f * abs(sin(animTimeSec * 22f + s * 1.4f))
        val len = (54f + (s % 2) * 26f) * scale * (if (isSuper) 1.35f else 1f)
        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    primary.copy(alpha = 0.72f * flicker),
                    Color.Transparent
                ),
                startX = px,
                endX = px + trailDir * len
            ),
            start = Offset(px + trailDir * 8f * scale, py - yOffset),
            end = Offset(px + trailDir * len, py - yOffset),
            strokeWidth = (if (isSuper) 4.2f else 2.8f) * scale,
            cap = StrokeCap.Round
        )
    }
}

/**
 * Draws a bright arcade starburst + expanding shockwave ring for hit and block impacts.
 */
fun DrawScope.drawImpactBurstAndRings(
    center: Offset,
    radius: Float,
    color: Color,
    ratio: Float,
    isBlockSpark: Boolean,
    scale: Float
) {
    val clamped = ratio.coerceIn(0f, 1f)
    if (isBlockSpark) {
        // Hexagonal/concentric energy guard shield ripple
        drawCircle(
            color = color.copy(alpha = clamped * 0.9f),
            radius = radius,
            center = center,
            style = Stroke(width = 6f * scale.coerceAtLeast(0.7f))
        )
        drawCircle(
            color = Color.White.copy(alpha = clamped * 0.7f),
            radius = radius * 0.65f,
            center = center,
            style = Stroke(width = 3f * scale.coerceAtLeast(0.7f))
        )
        return
    }

    // Bright radial core flare
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = clamped),
                color.copy(alpha = clamped * 0.92f),
                Color.Transparent
            ),
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )

    // Expanding outer impact ring
    val ringRadius = radius * (1.15f + (1f - clamped) * 0.65f)
    drawCircle(
        color = color.copy(alpha = clamped * 0.78f),
        radius = ringRadius,
        center = center,
        style = Stroke(width = (3.5f * clamped + 1.2f) * scale.coerceAtLeast(0.7f))
    )

    // 8-point comic starburst spikes
    val spikeCount = 8
    for (i in 0 until spikeCount) {
        val angle = i * (2.0 * PI / spikeCount) + (1f - clamped) * 0.45
        val rInner = radius * 0.25f
        val rOuter = radius * (if (i % 2 == 0) 1.55f else 1.05f)
        drawLine(
            color = (if (i % 2 == 0) Color.White else color).copy(alpha = clamped * 0.95f),
            start = Offset(
                center.x + cos(angle).toFloat() * rInner,
                center.y + sin(angle).toFloat() * rInner
            ),
            end = Offset(
                center.x + cos(angle).toFloat() * rOuter,
                center.y + sin(angle).toFloat() * rOuter
            ),
            strokeWidth = (if (i % 2 == 0) 4.2f else 2.6f) * scale.coerceAtLeast(0.7f),
            cap = StrokeCap.Round
        )
    }
}

