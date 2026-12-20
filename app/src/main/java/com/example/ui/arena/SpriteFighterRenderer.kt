package com.example.ui.arena

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.ConcurrentHashMap
import com.example.R
import com.example.battle.AttackVariant
import com.example.battle.FighterActionState
import com.example.battle.FighterRuntimeState
import com.example.model.AnimalId
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SPRITE_CELL_PX = 256
private const val SPRITE_BASELINE_FRACTION = 234f / 256f

enum class SpriteAnimKey {
    PORTRAIT,
    IDLE,
    WALK_FORWARD,
    WALK_BACK,
    RUN_DASH,
    JUMP,
    BASIC_1,
    BASIC_2,
    SKILL_1,
    SKILL_2,
    BLOCK,
    DODGE,
    HIT,
    KO_DEFEAT,
    VICTORY,
    SUPER
}

data class SpriteStripAsset(
    val bitmap: ImageBitmap,
    val frameCount: Int,
    val cellSizePx: Int
)

class AnimalSpriteCache(private val resources: Resources) {
    private val cache = ConcurrentHashMap<Pair<AnimalId, SpriteAnimKey>, SpriteStripAsset>()
    private val missingKeys = ConcurrentHashMap.newKeySet<Pair<AnimalId, SpriteAnimKey>>()

    fun stripFor(animalId: AnimalId, key: SpriteAnimKey): SpriteStripAsset? {
        if (animalId != AnimalId.LION && animalId != AnimalId.ELEPHANT) return null
        val cacheKey = animalId to key
        cache[cacheKey]?.let { return it }
        if (missingKeys.contains(cacheKey)) return null

        synchronized(this) {
            cache[cacheKey]?.let { return it }
            if (missingKeys.contains(cacheKey)) return null
            val resId = resolveDrawableRes(animalId, key)
            val loaded = decodeStrip(resId)
            if (loaded != null) {
                cache[cacheKey] = loaded
            } else {
                missingKeys.add(cacheKey)
            }
            return loaded
        }
    }

    /** Clears strong map references without calling recycle(), avoiding premature-recycle crashes. */
    fun clearReferencesSafely() {
        cache.clear()
        missingKeys.clear()
    }

    fun cachedEntryCount(): Int = cache.size

    fun estimatedBytes(): Long = cache.values.sumOf {
        it.bitmap.width.toLong() * it.bitmap.height.toLong() * 4L
    }

    private fun decodeStrip(@DrawableRes resId: Int): SpriteStripAsset? = runCatching {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeResource(resources, resId, opts) ?: return null
        val cell = bmp.height.coerceAtLeast(1)
        val frames = (bmp.width / cell).coerceAtLeast(1)
        SpriteStripAsset(
            bitmap = bmp.asImageBitmap(),
            frameCount = frames,
            cellSizePx = cell
        )
    }.getOrNull()

    companion object {
        @Volatile
        private var sharedInstance: AnimalSpriteCache? = null
        @Volatile
        private var registeredTrimCallbacks = false

        fun getShared(context: Context): AnimalSpriteCache {
            val appCtx = context.applicationContext ?: context
            sharedInstance?.let { return it }
            return synchronized(this) {
                sharedInstance?.let { return@synchronized it }
                val instance = AnimalSpriteCache(appCtx.resources)
                sharedInstance = instance
                if (!registeredTrimCallbacks) {
                    registeredTrimCallbacks = true
                    runCatching {
                        appCtx.registerComponentCallbacks(object : ComponentCallbacks2 {
                            override fun onTrimMemory(level: Int) {
                                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                                    level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
                                ) {
                                    sharedInstance?.clearReferencesSafely()
                                }
                            }
                            override fun onConfigurationChanged(newConfig: Configuration) = Unit
                            @Suppress("OVERRIDE_DEPRECATION")
                            override fun onLowMemory() {
                                sharedInstance?.clearReferencesSafely()
                            }
                        })
                    }
                }
                instance
            }
        }

        fun supportsSprites(animalId: AnimalId): Boolean =
            animalId == AnimalId.LION || animalId == AnimalId.ELEPHANT

        @DrawableRes
        fun resolveDrawableRes(animalId: AnimalId, key: SpriteAnimKey): Int = when (animalId) {
            AnimalId.LION -> when (key) {
                SpriteAnimKey.PORTRAIT -> R.drawable.lion_portrait
                SpriteAnimKey.IDLE -> R.drawable.lion_idle
                SpriteAnimKey.WALK_FORWARD -> R.drawable.lion_walk_fwd
                SpriteAnimKey.WALK_BACK -> R.drawable.lion_walk_back
                SpriteAnimKey.RUN_DASH -> R.drawable.lion_run_dash
                SpriteAnimKey.JUMP -> R.drawable.lion_jump
                SpriteAnimKey.BASIC_1 -> R.drawable.lion_basic1_solar_fist
                SpriteAnimKey.BASIC_2 -> R.drawable.lion_basic2_rising_kick
                SpriteAnimKey.SKILL_1 -> R.drawable.lion_skill1_royal_roar
                SpriteAnimKey.SKILL_2 -> R.drawable.lion_skill2_lion_pounce
                SpriteAnimKey.BLOCK -> R.drawable.lion_block
                SpriteAnimKey.DODGE -> R.drawable.lion_dodge
                SpriteAnimKey.HIT -> R.drawable.lion_hit
                SpriteAnimKey.KO_DEFEAT -> R.drawable.lion_ko_defeat
                SpriteAnimKey.VICTORY -> R.drawable.lion_victory
                SpriteAnimKey.SUPER -> R.drawable.lion_super_solar_cataclysm
            }
            AnimalId.ELEPHANT -> when (key) {
                SpriteAnimKey.PORTRAIT -> R.drawable.elephant_portrait
                SpriteAnimKey.IDLE -> R.drawable.elephant_idle
                SpriteAnimKey.WALK_FORWARD -> R.drawable.elephant_walk_fwd
                SpriteAnimKey.WALK_BACK -> R.drawable.elephant_walk_back
                SpriteAnimKey.RUN_DASH -> R.drawable.elephant_run_dash
                SpriteAnimKey.JUMP -> R.drawable.elephant_jump
                SpriteAnimKey.BASIC_1 -> R.drawable.elephant_basic1_trunk_smash
                SpriteAnimKey.BASIC_2 -> R.drawable.elephant_basic2_titan_knuckle
                SpriteAnimKey.SKILL_1 -> R.drawable.elephant_skill1_earth_stomp
                SpriteAnimKey.SKILL_2 -> R.drawable.elephant_skill2_titan_charge
                SpriteAnimKey.BLOCK -> R.drawable.elephant_block
                SpriteAnimKey.DODGE -> R.drawable.elephant_dodge
                SpriteAnimKey.HIT -> R.drawable.elephant_hit
                SpriteAnimKey.KO_DEFEAT -> R.drawable.elephant_ko_defeat
                SpriteAnimKey.VICTORY -> R.drawable.elephant_victory
                SpriteAnimKey.SUPER -> R.drawable.elephant_super_worldbreaker_stampede
            }
            else -> R.drawable.lion_portrait
        }
    }
}

@Composable
fun rememberAnimalSpriteCache(context: Context = LocalContext.current): AnimalSpriteCache {
    return remember(context.applicationContext) { AnimalSpriteCache.getShared(context) }
}

fun DrawScope.drawSpritePortrait(
    animalId: AnimalId,
    spriteCache: AnimalSpriteCache,
    facingRight: Boolean
): Boolean {
    val portrait = spriteCache.stripFor(animalId, SpriteAnimKey.PORTRAIT) ?: return false
    val dstSize = size.minDimension.roundToInt().coerceAtLeast(1)
    val left = ((size.width - dstSize) * 0.5f).roundToInt()
    val top = ((size.height - dstSize) * 0.5f).roundToInt()
    withTransform({
        if (!facingRight) {
            scale(scaleX = -1f, scaleY = 1f, pivot = Offset(size.width * 0.5f, size.height * 0.5f))
        }
    }) {
        drawImage(
            image = portrait.bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(portrait.cellSizePx, portrait.cellSizePx),
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(dstSize, dstSize)
        )
    }
    return true
}

fun DrawScope.drawSpriteFighterInArena(
    fighter: FighterRuntimeState,
    spriteCache: AnimalSpriteCache,
    px: Float,
    py: Float,
    groundYPx: Float,
    scale: Float,
    animTimeSec: Float,
    quality: ArenaEffectsQuality = ArenaEffectsQuality.STANDARD,
    isPreFight: Boolean = false,
    scratchPath: Path? = null
): Boolean {
    val animKey = mapActionToSpriteKey(fighter.action)
    val strip = spriteCache.stripFor(fighter.animalId, animKey) ?: return false
    val progress = if (fighter.actionDurationSec > 0f) {
        (fighter.actionTimerSec / fighter.actionDurationSec).coerceIn(0f, 1f)
    } else 0f
    val profile = fighterIdleProfile(fighter.animalId)
    // F5 fix: continuous clock prevents 1-frame phase jump when entering/leaving IDLE
    val personalityT = animTimeSec + fighter.animalId.ordinal * 0.73f

    val frameIdx = selectSpriteFrameIndex(
        action = fighter.action,
        frameCount = strip.frameCount,
        progress = progress,
        vy = fighter.vy,
        animTimeSec = animTimeSec
    )

    // Keep standing sprite height faithful to Phase 2B arena viewport metrics (Lion ~174, Elephant ~186)
    val baseCellHeight = if (fighter.animalId == AnimalId.ELEPHANT) 186f else 174f
    val drawSize = (baseCellHeight * scale).roundToInt().coerceAtLeast(16)
    val baseAlpha = if (fighter.invulnSec > 0f) 0.72f else 1f
    val hitFlash = fighter.action == FighterActionState.HIT_STUN && (animTimeSec * 28f).toInt() % 2 == 0
    val armorTint = fighter.action == FighterActionState.SKILL_2 && fighter.armorHitsRemaining > 0
    val guardBreakTint = fighter.guardBroken && (animTimeSec * 20f).toInt() % 2 == 0
    val tintFilter = when {
        guardBreakTint -> ColorFilter.tint(Color(0x88EF4444), BlendMode.SrcAtop)
        hitFlash -> ColorFilter.tint(Color.White.copy(alpha = if (fighter.lastHitHeavy) 0.80f else 0.58f), BlendMode.SrcAtop)
        armorTint -> ColorFilter.tint(Color(0x5538BDF8), BlendMode.SrcAtop)
        else -> null
    }

    // Multi-harmonic species idle breathing, stance sway, crouch posture & landing squash
    val isLowAction = fighter.isCrouching || (
        (fighter.action == FighterActionState.NORMAL_ATTACK || fighter.action == FighterActionState.HEAVY_ATTACK) &&
            fighter.attackVariant == AttackVariant.LOW
        )
    val landingFactor = (fighter.landingTimerSec / 0.14f).coerceIn(0f, 1f)
    val breathWave = if (fighter.action == FighterActionState.IDLE && !isLowAction) {
        sin(personalityT * profile.breathRate) + sin(personalityT * profile.breathRate * 0.47f + 0.9f) * 0.32f
    } else 0f
    val stanceShiftX = if (fighter.action == FighterActionState.IDLE && !isLowAction) {
        sin(personalityT * profile.stanceShiftRate + fighter.animalId.ordinal * 0.9f) * profile.stanceShiftAmp * scale
    } else 0f
    val renderScaleX = when {
        isLowAction -> 1.07f
        landingFactor > 0f -> 1f + landingFactor * 0.09f
        else -> 1f - breathWave * profile.breathAmpX * 0.65f
    }
    val renderScaleY = when {
        isLowAction -> 0.78f
        landingFactor > 0f -> 1f - landingFactor * 0.11f
        else -> 1f + breathWave * profile.breathAmpY
    }

    // Wind-reactive battle cloth/mane accent ribbon trailing behind the fighter
    val sashColor = if (fighter.animalId == AnimalId.LION) Color(0xFFD97706) else Color(0xFF0284C7)
    val sashAccent = Color(profile.auraColorHex)
    val dir = if (fighter.facingRight) 1f else -1f
    if (quality == ArenaEffectsQuality.STANDARD || isPreFight || fighter.action == FighterActionState.RUN_DASH) {
        drawClothSashRibbon(
            anchorX = px + stanceShiftX - dir * 16f * scale,
            anchorY = py - 92f * scale,
            dir = dir,
            color = sashColor,
            accentColor = sashAccent,
            profile = profile,
            t = personalityT,
            alpha = baseAlpha * 0.85f,
            isMovingFast = fighter.action == FighterActionState.RUN_DASH ||
                fighter.action == FighterActionState.DODGE ||
                fighter.action == FighterActionState.SKILL_2,
            scale = scale * 0.92f,
            scratchPath = scratchPath
        )
    }

    // Dodge & Run/Dash ghost afterimages
    if (fighter.action == FighterActionState.DODGE ||
        fighter.action == FighterActionState.RUN_DASH ||
        (fighter.action == FighterActionState.SKILL_2 && fighter.animalId == AnimalId.LION)
    ) {
        val trailDir = if (fighter.facingRight) -1f else 1f
        for (ghost in 1..2) {
            drawSingleSpriteCell(
                strip = strip,
                frameIndex = frameIdx,
                centerX = px + trailDir * ghost * 24f * scale,
                footY = py,
                drawSizePx = drawSize,
                facingRight = fighter.facingRight,
                tiltDeg = if (fighter.action == FighterActionState.RUN_DASH) 7f else 0f,
                alpha = 0.28f / ghost,
                colorFilter = null,
                scaleXFactor = renderScaleX,
                scaleYFactor = renderScaleY
            )
        }
    }

    val motionTilt = when (fighter.action) {
        FighterActionState.IDLE -> if (!isLowAction) {
            sin(personalityT * profile.stanceShiftRate * 0.85f) * profile.headTiltAmpDeg * 0.8f
        } else 0f
        FighterActionState.JUMP_ATTACK -> when (fighter.attackVariant) {
            AttackVariant.AERIAL_FORWARD -> 20f * sin(progress * Math.PI).toFloat()
            AttackVariant.AERIAL_BACK -> -14f * sin(progress * Math.PI).toFloat()
            else -> 16f * sin(progress * Math.PI).toFloat()
        }
        FighterActionState.NORMAL_ATTACK, FighterActionState.HEAVY_ATTACK -> when (fighter.attackVariant) {
            AttackVariant.FORWARD -> 9f * sin(progress * Math.PI).toFloat()
            AttackVariant.BACK_COUNTER -> -8f * sin(progress * Math.PI).toFloat()
            AttackVariant.LOW -> 6f * sin(progress * Math.PI).toFloat()
            else -> 0f
        }
        FighterActionState.RUN_DASH -> 7f
        FighterActionState.HIT_STUN -> if (fighter.lastHitHeavy) -15f else -6f
        FighterActionState.KNOCKDOWN -> {
            val rise = (fighter.knockdownRecoverySec / 0.35f).coerceIn(0f, 1f)
            if (rise > 0f) -26f * rise else -6f
        }
        else -> 0f
    }

    drawSingleSpriteCell(
        strip = strip,
        frameIndex = frameIdx,
        centerX = px + stanceShiftX,
        footY = py,
        drawSizePx = drawSize,
        facingRight = fighter.facingRight,
        tiltDeg = motionTilt,
        alpha = baseAlpha,
        colorFilter = tintFilter,
        scaleXFactor = renderScaleX,
        scaleYFactor = renderScaleY
    )

    // Separate Canvas VFX layers matching Lion & Elephant moveset visual identity
    drawSpriteCharacterVfx(
        fighter = fighter,
        px = px + stanceShiftX,
        py = py,
        groundYPx = groundYPx,
        scale = scale,
        progress = progress,
        animTimeSec = animTimeSec
    )
    return true
}

private fun DrawScope.drawSingleSpriteCell(
    strip: SpriteStripAsset,
    frameIndex: Int,
    centerX: Float,
    footY: Float,
    drawSizePx: Int,
    facingRight: Boolean,
    tiltDeg: Float,
    alpha: Float,
    colorFilter: ColorFilter?,
    scaleXFactor: Float = 1f,
    scaleYFactor: Float = 1f
) {
    val safeFrame = frameIndex.coerceIn(0, strip.frameCount - 1)
    val srcOffset = IntOffset(safeFrame * strip.cellSizePx, 0)
    val srcSize = IntSize(strip.cellSizePx, strip.cellSizePx)
    val dstLeft = (centerX - drawSizePx * 0.5f).roundToInt()
    val dstTop = (footY - drawSizePx * SPRITE_BASELINE_FRACTION).roundToInt()

    withTransform({
        scale(
            scaleX = (if (facingRight) 1f else -1f) * scaleXFactor,
            scaleY = scaleYFactor,
            pivot = Offset(centerX, footY)
        )
        if (abs(tiltDeg) > 0.1f) {
            rotate(degrees = tiltDeg, pivot = Offset(centerX, footY - drawSizePx * 0.45f))
        }
    }) {
        drawImage(
            image = strip.bitmap,
            srcOffset = srcOffset,
            srcSize = srcSize,
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(drawSizePx, drawSizePx),
            alpha = alpha,
            colorFilter = colorFilter
        )
    }
}

private fun DrawScope.drawSpriteCharacterVfx(
    fighter: FighterRuntimeState,
    px: Float,
    py: Float,
    groundYPx: Float,
    scale: Float,
    progress: Float,
    animTimeSec: Float
) {
    val dir = if (fighter.facingRight) 1f else -1f

    // Defensive guard barrier
    if (fighter.action == FighterActionState.BLOCK) {
        val barrierX = px + dir * 32f * scale
        drawArc(
            brush = Brush.verticalGradient(listOf(Color(0xCC38BDF8), Color(0x440284C7))),
            startAngle = if (fighter.facingRight) -70f else 110f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(barrierX - 24f * scale, py - 118f * scale),
            size = Size(48f * scale, 102f * scale),
            style = Stroke(width = 7f * scale, cap = StrokeCap.Round)
        )
        return
    }

    if (fighter.animalId == AnimalId.LION) {
        when (fighter.action) {
            FighterActionState.NORMAL_ATTACK -> if (progress in 0.18f..0.78f) {
                val fx = px + dir * 56f * scale
                val fy = py - 84f * scale
                val r = 24f * scale * sin(((progress - 0.18f) / 0.60f) * Math.PI).toFloat().coerceAtLeast(0.2f)
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color.White, Color(0xFFFDE047), Color.Transparent), Offset(fx, fy), r),
                    radius = r,
                    center = Offset(fx, fy)
                )
            }
            FighterActionState.HEAVY_ATTACK -> if (progress in 0.25f..0.82f) {
                drawArc(
                    color = Color(0xFFF59E0B).copy(alpha = 0.88f),
                    startAngle = if (fighter.facingRight) -85f else 95f,
                    sweepAngle = 125f,
                    useCenter = false,
                    topLeft = Offset(px - 22f * scale, py - 140f * scale),
                    size = Size(92f * scale, 96f * scale),
                    style = Stroke(width = 9f * scale, cap = StrokeCap.Round)
                )
            }
            FighterActionState.JUMP_ATTACK -> if (progress in 0.18f..0.85f) {
                drawArc(
                    color = Color(0xFFFDE047).copy(alpha = 0.90f),
                    startAngle = if (fighter.facingRight) -65f else 115f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(px - 24f * scale, py - 122f * scale),
                    size = Size(86f * scale, 82f * scale),
                    style = Stroke(width = 8f * scale, cap = StrokeCap.Round)
                )
            }
            FighterActionState.SKILL_1 -> if (progress in 0.22f..0.85f) {
                val waveT = ((progress - 0.22f) / 0.63f).coerceIn(0f, 1f)
                for (ring in 0..2) {
                    val rx = px + dir * (38f + waveT * 54f + ring * 16f) * scale
                    val ry = py - 92f * scale
                    drawCircle(
                        color = Color(0xFFFDE047).copy(alpha = (1f - waveT) * (0.85f - ring * 0.2f)),
                        radius = (18f + waveT * 26f + ring * 8f) * scale,
                        center = Offset(rx, ry),
                        style = Stroke(width = 4.5f * scale)
                    )
                }
            }
            FighterActionState.SKILL_2 -> if (progress in 0.22f..0.75f) {
                for (i in 0..2) {
                    drawLine(
                        color = Color(0xFFF97316).copy(alpha = 0.78f - i * 0.2f),
                        start = Offset(px - dir * (16f + i * 18f) * scale, py - (52f + i * 14f) * scale),
                        end = Offset(px + dir * 48f * scale, py - (62f + i * 10f) * scale),
                        strokeWidth = 6f * scale,
                        cap = StrokeCap.Round
                    )
                }
            }
            FighterActionState.SPECIAL_ATTACK, FighterActionState.FINISHER -> {
                val auraR = 86f * scale
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x99FDE047), Color(0x44F59E0B), Color.Transparent),
                        center = Offset(px, py - 74f * scale),
                        radius = auraR
                    ),
                    radius = auraR,
                    center = Offset(px, py - 74f * scale)
                )
                for (i in 0..7) {
                    val angle = i * (Math.PI / 4.0) + animTimeSec * 4.5f
                    drawLine(
                        color = Color(0xFFFDE047).copy(alpha = 0.85f),
                        start = Offset(px + cos(angle).toFloat() * 34f * scale, py - 74f * scale + sin(angle).toFloat() * 34f * scale),
                        end = Offset(px + cos(angle).toFloat() * 72f * scale, py - 74f * scale + sin(angle).toFloat() * 72f * scale),
                        strokeWidth = 4.5f * scale,
                        cap = StrokeCap.Round
                    )
                }
            }
            else -> Unit
        }
    } else if (fighter.animalId == AnimalId.ELEPHANT) {
        when (fighter.action) {
            FighterActionState.NORMAL_ATTACK -> if (progress in 0.22f..0.78f) {
                val fx = px + dir * 64f * scale
                val fy = py - 72f * scale
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color.White, Color(0xFFFEF08A), Color.Transparent), Offset(fx, fy), 28f * scale),
                    radius = 28f * scale,
                    center = Offset(fx, fy)
                )
            }
            FighterActionState.HEAVY_ATTACK -> if (progress in 0.25f..0.78f) {
                val fx = px + dir * 60f * scale
                val fy = py - 84f * scale
                drawCircle(
                    color = Color(0xFFFBBF24).copy(alpha = 0.85f),
                    radius = 26f * scale,
                    center = Offset(fx, fy),
                    style = Stroke(width = 6f * scale)
                )
            }
            FighterActionState.JUMP_ATTACK -> if (progress in 0.18f..0.85f) {
                drawArc(
                    color = Color(0xFFFEF08A).copy(alpha = 0.88f),
                    startAngle = if (fighter.facingRight) -65f else 115f,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(px - 26f * scale, py - 124f * scale),
                    size = Size(88f * scale, 84f * scale),
                    style = Stroke(width = 9f * scale, cap = StrokeCap.Round)
                )
            }
            FighterActionState.SKILL_1 -> if (progress in 0.28f..0.90f) {
                val ringT = ((progress - 0.28f) / 0.62f).coerceIn(0f, 1f)
                val rx = (46f + ringT * 62f) * scale
                drawOval(
                    color = Color(0xFFFEF08A).copy(alpha = 0.85f * (1f - ringT * 0.6f)),
                    topLeft = Offset(px - rx, groundYPx - 16f * scale),
                    size = Size(rx * 2f, 24f * scale),
                    style = Stroke(width = 6f * scale)
                )
            }
            FighterActionState.SKILL_2 -> {
                if (fighter.armorHitsRemaining > 0 && progress in 0.26f..0.66f) {
                    drawArc(
                        color = Color(0xCC38BDF8),
                        startAngle = if (fighter.facingRight) -75f else 105f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(px + dir * 10f * scale - 44f * scale, py - 122f * scale),
                        size = Size(88f * scale, 108f * scale),
                        style = Stroke(width = 8f * scale, cap = StrokeCap.Round)
                    )
                }
            }
            FighterActionState.SPECIAL_ATTACK, FighterActionState.FINISHER -> {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x8838BDF8), Color(0x44FEF08A), Color.Transparent),
                        center = Offset(px, py - 76f * scale),
                        radius = 92f * scale
                    ),
                    radius = 92f * scale,
                    center = Offset(px, py - 76f * scale)
                )
                drawOval(
                    color = Color(0xFFFEF08A).copy(alpha = 0.85f),
                    topLeft = Offset(px - 74f * scale, groundYPx - 16f * scale),
                    size = Size(148f * scale, 26f * scale),
                    style = Stroke(width = 6f * scale)
                )
            }
            else -> Unit
        }
    }
}

fun mapActionToSpriteKey(action: FighterActionState): SpriteAnimKey = when (action) {
    FighterActionState.IDLE -> SpriteAnimKey.IDLE
    FighterActionState.WALK_FORWARD -> SpriteAnimKey.WALK_FORWARD
    FighterActionState.WALK_BACK -> SpriteAnimKey.WALK_BACK
    FighterActionState.RUN_DASH -> SpriteAnimKey.RUN_DASH
    FighterActionState.JUMP, FighterActionState.JUMP_ATTACK -> SpriteAnimKey.JUMP
    FighterActionState.NORMAL_ATTACK -> SpriteAnimKey.BASIC_1
    FighterActionState.HEAVY_ATTACK -> SpriteAnimKey.BASIC_2
    FighterActionState.SKILL_1 -> SpriteAnimKey.SKILL_1
    FighterActionState.SKILL_2 -> SpriteAnimKey.SKILL_2
    FighterActionState.BLOCK -> SpriteAnimKey.BLOCK
    FighterActionState.DODGE -> SpriteAnimKey.DODGE
    FighterActionState.SPECIAL_ATTACK, FighterActionState.FINISHER -> SpriteAnimKey.SUPER
    FighterActionState.HIT_STUN -> SpriteAnimKey.HIT
    FighterActionState.KNOCKDOWN, FighterActionState.DEFEAT -> SpriteAnimKey.KO_DEFEAT
    FighterActionState.VICTORY -> SpriteAnimKey.VICTORY
}

fun selectSpriteFrameIndex(
    action: FighterActionState,
    frameCount: Int,
    progress: Float,
    vy: Float,
    animTimeSec: Float
): Int {
    if (frameCount <= 1) return 0
    return when (action) {
        FighterActionState.IDLE -> ((animTimeSec * 7f).toInt() % frameCount)
        FighterActionState.WALK_FORWARD -> ((animTimeSec * 10f).toInt() % frameCount)
        FighterActionState.WALK_BACK -> ((animTimeSec * 9f).toInt() % frameCount)
        FighterActionState.RUN_DASH -> ((animTimeSec * 14f).toInt() % frameCount)
        FighterActionState.BLOCK -> ((animTimeSec * 6f).toInt() % frameCount)
        FighterActionState.VICTORY -> ((animTimeSec * 6f).toInt() % frameCount)
        FighterActionState.JUMP, FighterActionState.JUMP_ATTACK -> when {
            vy > 220f -> 0
            vy > -180f -> 1.coerceAtMost(frameCount - 1)
            else -> 2.coerceAtMost(frameCount - 1)
        }
        FighterActionState.KNOCKDOWN, FighterActionState.DEFEAT -> {
            (progress * frameCount).toInt().coerceIn(0, frameCount - 1)
        }
        else -> {
            (progress * frameCount).toInt().coerceIn(0, frameCount - 1)
        }
    }
}
