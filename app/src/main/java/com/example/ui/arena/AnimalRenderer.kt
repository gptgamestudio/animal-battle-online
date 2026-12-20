package com.example.ui.arena

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.example.battle.AttackVariant
import com.example.battle.FighterActionState
import com.example.battle.FighterRuntimeState
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalSpec
import com.example.model.accentColor
import com.example.model.primaryColor
import com.example.model.secondaryColor
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AnimalPortraitCanvas(
    animalId: AnimalId,
    modifier: Modifier = Modifier,
    facingRight: Boolean = true,
    action: FighterActionState = FighterActionState.IDLE,
    animTimeSec: Float = 0f,
    spriteCache: AnimalSpriteCache? = null
) {
    val spec = AnimalCatalog.byId(animalId)
    val resolvedCache = when {
        !AnimalSpriteCache.supportsSprites(animalId) -> null
        spriteCache != null -> spriteCache
        else -> rememberAnimalSpriteCache()
    }

    Canvas(modifier = modifier) {
        if (resolvedCache != null && drawSpritePortrait(animalId, resolvedCache, facingRight)) {
            return@Canvas
        }
        val cx = size.width * 0.5f
        val groundY = size.height * 0.86f
        val scale = (size.minDimension / 120f).coerceAtLeast(0.4f)
        drawAnimalCharacter(
            spec = spec,
            centerX = cx,
            groundY = groundY,
            scale = scale,
            facingRight = facingRight,
            action = action,
            actionProgress = 0.5f,
            animTimeSec = animTimeSec,
            isInvuln = false
        )
    }
}

fun DrawScope.drawFighterInArena(
    fighter: FighterRuntimeState,
    arenaWidthPx: Float,
    groundYPx: Float,
    scale: Float,
    animTimeSec: Float,
    jumpLiftScale: Float = scale * 0.72f,
    horizontalMarginPx: Float = 0f,
    spriteCache: AnimalSpriteCache? = null,
    quality: ArenaEffectsQuality = ArenaEffectsQuality.STANDARD,
    isPreFight: Boolean = false,
    visualOffsetXPx: Float = 0f,
    scratchPath: Path? = null
) {
    val usableWidth = (arenaWidthPx - 2f * horizontalMarginPx).coerceAtLeast(1f)
    val px = horizontalMarginPx + (fighter.x / 1000f) * usableWidth + visualOffsetXPx
    val py = groundYPx - fighter.y * jumpLiftScale
    val progress = if (fighter.actionDurationSec > 0f) {
        (fighter.actionTimerSec / fighter.actionDurationSec).coerceIn(0f, 1f)
    } else 0f
    val profile = fighterIdleProfile(fighter.animalId)
    val breathPulse = if (fighter.action == FighterActionState.IDLE) {
        1f + sin(animTimeSec * profile.breathRate) * 0.04f
    } else 1f

    // Ground contact shadow (breathes subtly in idle & shrinks cleanly on jump)
    val shadowScale = (1f - (fighter.y / 360f)).coerceIn(0.42f, 1f) * breathPulse
    drawOval(
        color = Color(0x88000000),
        topLeft = Offset(px - 44f * scale * shadowScale, groundYPx - 10f * scale),
        size = Size(88f * scale * shadowScale, 20f * scale)
    )

    // Species-specific ambient aura & drifting energy motes
    val isSuperActive = fighter.action == FighterActionState.SPECIAL_ATTACK ||
        fighter.action == FighterActionState.FINISHER
    drawFighterAmbientAura(
        animalId = fighter.animalId,
        px = px,
        py = py,
        groundYPx = groundYPx,
        scale = scale,
        animTimeSec = animTimeSec,
        superMeter = fighter.superMeter,
        quality = quality,
        isPreFight = isPreFight,
        isSuperActive = isSuperActive,
        scratchPath = scratchPath
    )

    if (spriteCache != null &&
        AnimalSpriteCache.supportsSprites(fighter.animalId) &&
        drawSpriteFighterInArena(
            fighter = fighter,
            spriteCache = spriteCache,
            px = px,
            py = py,
            groundYPx = groundYPx,
            scale = scale,
            animTimeSec = animTimeSec,
            quality = quality,
            isPreFight = isPreFight,
            scratchPath = scratchPath
        )
    ) {
        return
    }

    // Dodge, Run/Dash & Skill-2 rush afterimages (procedural fighters)
    if (fighter.action == FighterActionState.DODGE ||
        fighter.action == FighterActionState.RUN_DASH ||
        (fighter.action == FighterActionState.SKILL_2 &&
            (fighter.animalId == AnimalId.TIGER || fighter.animalId == AnimalId.WOLF ||
                fighter.animalId == AnimalId.BLACK_PANTHER || fighter.animalId == AnimalId.RHINOCEROS)) ||
        (fighter.action == FighterActionState.SPECIAL_ATTACK &&
            (fighter.animalId == AnimalId.TIGER || fighter.animalId == AnimalId.WOLF || fighter.animalId == AnimalId.BLACK_PANTHER))
    ) {
        val dir = if (fighter.facingRight) -1f else 1f
        for (ghost in 1..2) {
            drawAnimalCharacter(
                spec = fighter.stats.spec,
                centerX = px + dir * ghost * 28f * scale,
                groundY = py,
                scale = scale,
                facingRight = fighter.facingRight,
                action = fighter.action,
                actionProgress = progress,
                animTimeSec = animTimeSec,
                isInvuln = true,
                alphaOverride = 0.25f / ghost,
                isCrouching = fighter.isCrouching,
                attackVariant = fighter.attackVariant,
                lastHitHeavy = fighter.lastHitHeavy,
                landingTimerSec = fighter.landingTimerSec,
                knockdownRecoverySec = fighter.knockdownRecoverySec,
                idleCycleSec = fighter.idleCycleSec,
                armorHitsRemaining = fighter.armorHitsRemaining,
                guardBroken = fighter.guardBroken,
                scratchPath = scratchPath
            )
        }
    }

    drawAnimalCharacter(
        spec = fighter.stats.spec,
        centerX = px,
        groundY = py,
        scale = scale,
        facingRight = fighter.facingRight,
        action = fighter.action,
        actionProgress = progress,
        animTimeSec = animTimeSec,
        isInvuln = fighter.invulnSec > 0f,
        isCrouching = fighter.isCrouching,
        attackVariant = fighter.attackVariant,
        lastHitHeavy = fighter.lastHitHeavy,
        landingTimerSec = fighter.landingTimerSec,
        knockdownRecoverySec = fighter.knockdownRecoverySec,
        idleCycleSec = fighter.idleCycleSec,
        armorHitsRemaining = fighter.armorHitsRemaining,
        guardBroken = fighter.guardBroken,
        scratchPath = scratchPath
    )
}

fun DrawScope.drawAnimalCharacter(
    spec: AnimalSpec,
    centerX: Float,
    groundY: Float,
    scale: Float,
    facingRight: Boolean,
    action: FighterActionState,
    actionProgress: Float,
    animTimeSec: Float,
    isInvuln: Boolean,
    alphaOverride: Float = 1f,
    isCrouching: Boolean = false,
    attackVariant: AttackVariant = AttackVariant.NEUTRAL,
    lastHitHeavy: Boolean = false,
    landingTimerSec: Float = 0f,
    knockdownRecoverySec: Float = 0f,
    idleCycleSec: Float = 0f,
    armorHitsRemaining: Int = 0,
    guardBroken: Boolean = false,
    scratchPath: Path? = null
) {
    val dir = if (facingRight) 1f else -1f
    val profile = fighterIdleProfile(spec.id)
    // F5 fix: continuous clock avoids 1-frame phase jump when entering/leaving IDLE
    val personalityT = animTimeSec + spec.id.ordinal * 0.73f
    val secondaryPhase = personalityT * profile.stanceShiftRate + spec.id.ordinal * 1.13f
    val breathWave = sin(personalityT * profile.breathRate)
    val microBreath = sin(personalityT * profile.breathRate * 0.52f + 0.8f) * 0.35f
    val combinedBreath = if (action == FighterActionState.IDLE && !isCrouching) breathWave + microBreath else 0f
    val stanceShiftX = if (action == FighterActionState.IDLE && !isCrouching) {
        sin(secondaryPhase) * profile.stanceShiftAmp * scale
    } else 0f
    val bob = when (action) {
        FighterActionState.IDLE -> (breathWave * profile.bobAmp + microBreath * 1.4f) * scale
        FighterActionState.WALK_FORWARD, FighterActionState.WALK_BACK -> sin(animTimeSec * 12f) * 5.5f * scale
        FighterActionState.RUN_DASH -> sin(animTimeSec * 20f) * 6.5f * scale
        FighterActionState.VICTORY -> -kotlin.math.abs(sin(animTimeSec * 7f)) * 14f * scale
        else -> 0f
    }

    val isLowStrike = isCrouching || (
        (action == FighterActionState.NORMAL_ATTACK || action == FighterActionState.HEAVY_ATTACK) &&
            attackVariant == AttackVariant.LOW
        )
    val landingFactor = (landingTimerSec / 0.14f).coerceIn(0f, 1f)
    val scaleXSquash = when {
        isLowStrike -> 1.10f
        landingFactor > 0f -> 1f + landingFactor * 0.11f
        else -> 1f + combinedBreath * profile.breathAmpX * 0.5f
    }
    val scaleYSquash = when {
        isLowStrike -> 0.74f
        landingFactor > 0f -> 1f - landingFactor * 0.13f
        else -> 1f - combinedBreath * profile.breathAmpY * 0.45f
    }

    val leanDeg = when (action) {
        FighterActionState.IDLE -> sin(secondaryPhase * 0.85f) * (profile.headTiltAmpDeg * 0.7f)
        FighterActionState.WALK_FORWARD -> 9f
        FighterActionState.WALK_BACK -> -7f
        FighterActionState.RUN_DASH -> 26f
        FighterActionState.NORMAL_ATTACK -> when (attackVariant) {
            AttackVariant.FORWARD -> 22f * sin(actionProgress * Math.PI).toFloat()
            AttackVariant.BACK_COUNTER -> -10f + 22f * sin(actionProgress * Math.PI).toFloat()
            AttackVariant.LOW -> 18f * sin(actionProgress * Math.PI).toFloat()
            else -> 14f * sin(actionProgress * Math.PI).toFloat()
        }
        FighterActionState.HEAVY_ATTACK -> when (attackVariant) {
            AttackVariant.FORWARD -> 28f * sin(actionProgress * Math.PI).toFloat()
            AttackVariant.LOW -> 16f * sin(actionProgress * Math.PI).toFloat()
            AttackVariant.BACK_COUNTER -> -12f + 24f * sin(actionProgress * Math.PI).toFloat()
            else -> 22f * sin(actionProgress * Math.PI).toFloat()
        }
        FighterActionState.JUMP_ATTACK -> when (attackVariant) {
            AttackVariant.AERIAL_FORWARD -> 34f * sin(actionProgress * Math.PI).toFloat()
            AttackVariant.AERIAL_BACK -> -20f * sin(actionProgress * Math.PI).toFloat()
            else -> 28f * sin(actionProgress * Math.PI).toFloat()
        }
        FighterActionState.SKILL_1 -> when (spec.id) {
            AnimalId.WOLF -> -14f * sin(actionProgress * Math.PI).toFloat()
            AnimalId.GORILLA, AnimalId.HIPPOPOTAMUS -> 16f * sin(actionProgress * Math.PI).toFloat()
            AnimalId.CROCODILE -> 24f * sin(actionProgress * Math.PI * 2f).toFloat()
            else -> 18f * sin(actionProgress * Math.PI).toFloat()
        }
        FighterActionState.SKILL_2 -> when (spec.id) {
            AnimalId.CROCODILE -> (actionProgress * 720f)
            AnimalId.RHINOCEROS -> 32f
            AnimalId.TIGER, AnimalId.BLACK_PANTHER, AnimalId.WOLF -> 28f
            else -> 22f * sin(actionProgress * Math.PI).toFloat()
        }
        FighterActionState.SPECIAL_ATTACK, FighterActionState.FINISHER -> 26f
        FighterActionState.DODGE -> 28f
        FighterActionState.HIT_STUN -> if (lastHitHeavy) -30f else -14f
        FighterActionState.KNOCKDOWN -> {
            val rise = (knockdownRecoverySec / 0.35f).coerceIn(0f, 1f)
            if (rise > 0f) -82f * rise else -82f
        }
        FighterActionState.DEFEAT -> -82f
        else -> 0f
    }

    val alpha = if (isInvuln && alphaOverride == 1f) 0.65f else alphaOverride
    val bodyColor = when {
        guardBroken && (animTimeSec * 20f).toInt() % 2 == 0 -> Color(0xFFEF4444)
        action == FighterActionState.HIT_STUN && (animTimeSec * 30f).toInt() % 2 == 0 -> Color.White
        else -> spec.primaryColor
    }

    val baseY = if (action == FighterActionState.KNOCKDOWN || action == FighterActionState.DEFEAT) {
        val rise = (knockdownRecoverySec / 0.35f).coerceIn(0f, 1f)
        groundY - (22f * (if (action == FighterActionState.KNOCKDOWN && rise > 0f) rise else 1f)) * scale
    } else {
        groundY + bob
    }

    withTransform({
        translate(left = centerX + stanceShiftX, top = baseY)
        scale(scaleX = dir * scale * scaleXSquash, scaleY = scale * scaleYSquash, pivot = Offset.Zero)
        rotate(degrees = leanDeg, pivot = Offset(0f, -45f))
    }) {
        // Wind-swept cloth sash / battle strap ornament responding to wind & motion
        drawClothSashRibbon(
            anchorX = -12f,
            anchorY = -66f,
            dir = 1f,
            color = spec.secondaryColor,
            accentColor = spec.accentColor,
            profile = profile,
            t = personalityT,
            alpha = alpha,
            isMovingFast = action == FighterActionState.RUN_DASH ||
                action == FighterActionState.DODGE ||
                action == FighterActionState.SKILL_2,
            scratchPath = scratchPath
        )

        // Tail (species-specific sway speed & extra whip angle for Crocodile Armored Tail Whip)
        drawAnimalTail(spec, action, personalityT, alpha, scratchPath)

        // Back leg & front leg (micro fighting-stance weight shift + extended kicks)
        val stride = when (action) {
            FighterActionState.WALK_FORWARD, FighterActionState.WALK_BACK -> sin(animTimeSec * 12f) * 14f
            FighterActionState.RUN_DASH -> sin(animTimeSec * 22f) * 24f
            FighterActionState.IDLE -> sin(secondaryPhase) * 2.6f
            else -> 0f
        }

        drawLimb(Offset(-14f, -34f), Offset(-18f - stride, -2f), 14f, spec.secondaryColor.copy(alpha = alpha))
        if (action == FighterActionState.HEAVY_ATTACK ||
            action == FighterActionState.JUMP_ATTACK ||
            (action == FighterActionState.SKILL_2 && spec.id == AnimalId.WOLF)
        ) {
            val kickExt = sin(actionProgress * Math.PI).toFloat()
            val kickY = when {
                action == FighterActionState.JUMP_ATTACK -> -52f
                attackVariant == AttackVariant.LOW -> -14f
                else -> -68f * kickExt
            }
            val legEnd = Offset(20f + 46f * kickExt, kickY)
            drawLimb(Offset(12f, -38f), legEnd, 16f, bodyColor.copy(alpha = alpha))
        } else {
            drawLimb(Offset(14f, -34f), Offset(18f + stride, -2f), 15f, bodyColor.copy(alpha = alpha))
        }

        // Muscular 3D-shaded torso
        val torsoWidth = when (spec.id) {
            AnimalId.ELEPHANT, AnimalId.HIPPOPOTAMUS, AnimalId.RHINOCEROS -> 66f
            AnimalId.GRIZZLY_BEAR, AnimalId.GORILLA -> 62f
            AnimalId.CROCODILE -> 64f
            else -> 52f
        }
        val torsoHeight = when (spec.id) {
            AnimalId.CROCODILE -> 40f
            AnimalId.ELEPHANT, AnimalId.HIPPOPOTAMUS -> 56f
            else -> 52f
        }
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(bodyColor.copy(alpha = alpha), spec.secondaryColor.copy(alpha = alpha)),
                startY = -88f,
                endY = -28f
            ),
            topLeft = Offset(-torsoWidth * 0.5f, -32f - torsoHeight),
            size = Size(torsoWidth, torsoHeight),
            cornerRadius = CornerRadius(22f, 22f)
        )
        drawRoundRect(
            color = spec.accentColor.copy(alpha = 0.28f * alpha),
            topLeft = Offset(-torsoWidth * 0.45f, -30f - torsoHeight),
            size = Size(torsoWidth * 0.9f, torsoHeight * 0.45f),
            cornerRadius = CornerRadius(18f, 18f)
        )

        // Distinct species-specific head & crest/mane/horns/tusks
        drawAnimalHead(spec, action, personalityT, alpha, scratchPath)

        // Striking arm / claw / fist
        val strikeReach = when (action) {
            FighterActionState.NORMAL_ATTACK -> (if (attackVariant == AttackVariant.FORWARD) 56f else 46f) * sin(actionProgress * Math.PI).toFloat()
            FighterActionState.JUMP_ATTACK -> 42f * sin(actionProgress * Math.PI).toFloat()
            FighterActionState.HEAVY_ATTACK -> 22f
            FighterActionState.SKILL_1 -> 52f * sin(actionProgress * Math.PI).toFloat()
            FighterActionState.SKILL_2 -> 60f * sin(actionProgress * Math.PI).toFloat()
            FighterActionState.SPECIAL_ATTACK, FighterActionState.FINISHER -> 58f
            FighterActionState.VICTORY -> -10f
            else -> 0f
        }
        val armEndY = when {
            action == FighterActionState.VICTORY -> -116f - sin(animTimeSec * 8f) * 8f
            action == FighterActionState.BLOCK -> -74f
            action == FighterActionState.JUMP_ATTACK -> -92f
            action == FighterActionState.HEAVY_ATTACK -> -78f
            action == FighterActionState.NORMAL_ATTACK && attackVariant == AttackVariant.LOW -> -32f
            action == FighterActionState.SKILL_1 && spec.id == AnimalId.GORILLA -> -34f
            action == FighterActionState.SKILL_1 && spec.id == AnimalId.HIPPOPOTAMUS -> -26f
            action == FighterActionState.SKILL_2 && spec.id == AnimalId.GORILLA -> -72f
            else -> -62f
        }
        val armStart = Offset(12f, -68f)
        val armEnd = Offset(28f + strikeReach, armEndY)
        drawLimb(armStart, armEnd, 14f, bodyColor.copy(alpha = alpha))

        // Speed lines during RUN_DASH
        if (action == FighterActionState.RUN_DASH) {
            for (i in 0..2) {
                drawLine(
                    color = spec.accentColor.copy(alpha = 0.65f * alpha),
                    start = Offset(-62f - i * 10f, -72f + i * 20f),
                    end = Offset(-22f, -72f + i * 20f),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }
        }

        // Attack energy arc for Punch / Kick / Jump Attack / Super
        if (action == FighterActionState.NORMAL_ATTACK ||
            action == FighterActionState.HEAVY_ATTACK ||
            action == FighterActionState.JUMP_ATTACK ||
            action == FighterActionState.SPECIAL_ATTACK ||
            action == FighterActionState.FINISHER
        ) {
            val arcColor = if (action == FighterActionState.FINISHER) Color(0xFFFFD54F) else spec.accentColor
            val topY = if (attackVariant == AttackVariant.LOW) -58f else -108f
            drawArc(
                color = arcColor.copy(alpha = 0.85f),
                startAngle = if (action == FighterActionState.JUMP_ATTACK) -95f else -65f,
                sweepAngle = 125f,
                useCenter = false,
                topLeft = Offset(12f, topY),
                size = Size(68f + strikeReach * 0.5f, 76f),
                style = Stroke(width = if (action == FighterActionState.NORMAL_ATTACK) 7f else 12f, cap = StrokeCap.Round)
            )
        }

        // Dedicated SKILL_1 & SKILL_2 VFX for all 8 procedural fighters
        if (action == FighterActionState.SKILL_1 || action == FighterActionState.SKILL_2) {
            drawProceduralSkillVfx(spec, action, actionProgress, animTimeSec, armorHitsRemaining)
        }

        // Block energy barrier (cracks red when guardBroken)
        if (action == FighterActionState.BLOCK) {
            drawArc(
                brush = Brush.verticalGradient(listOf(Color(0xCC38BDF8), Color(0x440284C7))),
                startAngle = -75f,
                sweepAngle = 150f,
                useCenter = false,
                topLeft = Offset(4f, -112f),
                size = Size(54f, 102f),
                style = Stroke(width = 8f, cap = StrokeCap.Round)
            )
        } else if (guardBroken) {
            for (i in 0..3) {
                val a = animTimeSec * 9f + i * 1.57f
                drawCircle(
                    color = Color(0xFFEF4444),
                    radius = 4f,
                    center = Offset(cos(a) * 28f, -112f + sin(a) * 9f)
                )
            }
        }

        // Unique per-animal Super Attack aura & signature VFX
        if (action == FighterActionState.SPECIAL_ATTACK || action == FighterActionState.FINISHER) {
            drawAnimalSuperAura(spec, actionProgress, animTimeSec)
        }

        // Victory crown gleam or Defeat dizzy stars
        if (action == FighterActionState.VICTORY) {
            for (i in 0..2) {
                val angle = animTimeSec * 4f + i * 2.1f
                drawCircle(
                    color = Color(0xFFFFD54F),
                    radius = 4.5f,
                    center = Offset(cos(angle) * 34f, -124f + sin(angle) * 8f)
                )
            }
        } else if (action == FighterActionState.DEFEAT || action == FighterActionState.KNOCKDOWN) {
            for (i in 0..2) {
                val angle = animTimeSec * 6f + i * 2.09f
                drawCircle(
                    color = Color(0xFFFACC15),
                    radius = 4f,
                    center = Offset(28f + cos(angle) * 18f, -110f + sin(angle) * 7f)
                )
            }
        }
    }
}

private fun DrawScope.drawAnimalSuperAura(
    spec: AnimalSpec,
    progress: Float,
    animTimeSec: Float
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(spec.accentColor.copy(alpha = 0.62f), Color.Transparent),
            center = Offset(0f, -64f),
            radius = 84f
        ),
        radius = 84f,
        center = Offset(0f, -64f)
    )
    when (spec.id) {
        AnimalId.LION -> {
            // Solar Roar golden halo rays
            for (i in 0..7) {
                val angle = i * (Math.PI / 4.0) + animTimeSec * 3f
                drawLine(
                    color = Color(0xFFFDE047),
                    start = Offset(cos(angle).toFloat() * 34f, -72f + sin(angle).toFloat() * 34f),
                    end = Offset(cos(angle).toFloat() * 68f, -72f + sin(angle).toFloat() * 68f),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round
                )
            }
        }
        AnimalId.TIGER -> {
            // Triple blazing fang claw slash marks
            for (i in -1..1) {
                drawLine(
                    color = Color(0xFFFF5722),
                    start = Offset(10f, -86f + i * 16f),
                    end = Offset(86f, -54f + i * 16f),
                    strokeWidth = 7f,
                    cap = StrokeCap.Round
                )
            }
        }
        AnimalId.ELEPHANT -> {
            // Ivory Trunk Slam seismic concentric rings at ground
            drawOval(
                color = Color(0xFFFEF08A).copy(alpha = 0.8f),
                topLeft = Offset(-64f, -14f),
                size = Size(136f, 26f),
                style = Stroke(width = 6f)
            )
        }
        AnimalId.GRIZZLY_BEAR -> {
            // Berserk Maul crimson heavy paw arcs
            drawArc(
                color = Color(0xFFEF4444),
                startAngle = -90f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(-10f, -120f),
                size = Size(92f, 110f),
                style = Stroke(width = 14f, cap = StrokeCap.Round)
            )
        }
        AnimalId.GORILLA -> {
            // Thunder Chest Smash cyan electric bolts
            drawLine(color = Color(0xFF38BDF8), start = Offset(0f, -110f), end = Offset(34f, -64f), strokeWidth = 6f)
            drawLine(color = Color(0xFF38BDF8), start = Offset(34f, -64f), end = Offset(16f, -12f), strokeWidth = 6f)
        }
        AnimalId.CROCODILE -> {
            // Armored Tail Whip emerald spiral ring
            drawCircle(
                color = Color(0xFFA3E635),
                radius = 58f,
                center = Offset(0f, -46f),
                style = Stroke(width = 7f)
            )
        }
        AnimalId.WOLF -> {
            // Lunar Howl frost crescent streaks
            for (i in 0..2) {
                drawLine(
                    color = Color(0xFF7DD3FC),
                    start = Offset(-36f, -92f + i * 22f),
                    end = Offset(66f, -92f + i * 22f),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round
                )
            }
        }
        AnimalId.BLACK_PANTHER -> {
            // Phantom Shadow twin violet crescent blades
            drawArc(
                color = Color(0xFFC084FC),
                startAngle = -55f,
                sweepAngle = 115f,
                useCenter = false,
                topLeft = Offset(16f, -116f),
                size = Size(84f, 88f),
                style = Stroke(width = 10f, cap = StrokeCap.Round)
            )
        }
        AnimalId.HIPPOPOTAMUS -> {
            // Tidal Jaw Chomp surging aqua barrier dome
            drawCircle(
                color = Color(0xFF2DD4BF).copy(alpha = 0.78f),
                radius = 64f,
                center = Offset(8f, -56f),
                style = Stroke(width = 9f)
            )
        }
        AnimalId.RHINOCEROS -> {
            // Horn Uppercut scarlet upward spear trail
            drawLine(
                color = Color(0xFFF43F5E),
                start = Offset(18f, -38f),
                end = Offset(78f, -126f - progress * 24f),
                strokeWidth = 10f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawProceduralSkillVfx(
    spec: AnimalSpec,
    action: FighterActionState,
    progress: Float,
    animTimeSec: Float,
    armorHitsRemaining: Int
) {
    val isSkill1 = action == FighterActionState.SKILL_1
    when (spec.id) {
        AnimalId.TIGER -> if (isSkill1) {
            for (i in -1..1) {
                drawLine(
                    color = Color(0xFFFF7043).copy(alpha = 0.9f),
                    start = Offset(16f, -84f + i * 16f),
                    end = Offset(78f + progress * 22f, -58f + i * 14f),
                    strokeWidth = 6f,
                    cap = StrokeCap.Round
                )
            }
        } else {
            for (i in 0..2) {
                drawLine(
                    color = Color(0xFFFDBA74).copy(alpha = 0.85f - i * 0.2f),
                    start = Offset(-36f - i * 12f, -70f + i * 18f),
                    end = Offset(52f, -60f + i * 10f),
                    strokeWidth = 5.5f,
                    cap = StrokeCap.Round
                )
            }
        }
        AnimalId.GRIZZLY_BEAR -> if (isSkill1) {
            drawArc(
                color = Color(0xFFF59E0B).copy(alpha = 0.85f),
                startAngle = -60f,
                sweepAngle = 120f,
                useCenter = false,
                topLeft = Offset(4f, -108f),
                size = Size(84f, 88f),
                style = Stroke(width = 11f, cap = StrokeCap.Round)
            )
        } else {
            drawLine(Color(0xFFEF4444), Offset(18f, -102f), Offset(76f, -38f), strokeWidth = 10f, cap = StrokeCap.Round)
            drawLine(Color(0xFFFCA5A5), Offset(22f, -38f), Offset(74f, -96f), strokeWidth = 8f, cap = StrokeCap.Round)
        }
        AnimalId.GORILLA -> if (isSkill1) {
            val rx = 38f + progress * 56f
            drawOval(
                color = Color(0xFF38BDF8).copy(alpha = (1f - progress * 0.65f)),
                topLeft = Offset(-rx, -16f),
                size = Size(rx * 2f, 24f),
                style = Stroke(width = 6f)
            )
        } else {
            val fx = 52f + progress * 24f
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.White, Color(0xFF38BDF8), Color.Transparent), Offset(fx, -68f), 34f),
                radius = 34f,
                center = Offset(fx, -68f)
            )
        }
        AnimalId.CROCODILE -> if (isSkill1) {
            drawArc(
                color = Color(0xFFA3E635).copy(alpha = 0.9f),
                startAngle = -45f,
                sweepAngle = 160f,
                useCenter = false,
                topLeft = Offset(-36f, -72f),
                size = Size(124f, 68f),
                style = Stroke(width = 9f, cap = StrokeCap.Round)
            )
        } else if (armorHitsRemaining > 0) {
            drawCircle(
                color = Color(0xCC38BDF8),
                radius = 52f,
                center = Offset(0f, -52f),
                style = Stroke(width = 7f)
            )
        }
        AnimalId.WOLF -> if (isSkill1) {
            for (r in 0..2) {
                drawArc(
                    color = Color(0xFF7DD3FC).copy(alpha = 0.85f - r * 0.22f),
                    startAngle = -65f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(18f + r * 14f, -112f),
                    size = Size(44f + r * 18f, 64f),
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )
            }
        } else {
            drawArc(
                color = Color(0xFF38BDF8),
                startAngle = -80f,
                sweepAngle = 135f,
                useCenter = false,
                topLeft = Offset(8f, -98f),
                size = Size(76f, 76f),
                style = Stroke(width = 8f, cap = StrokeCap.Round)
            )
        }
        AnimalId.BLACK_PANTHER -> if (isSkill1) {
            for (i in 0..1) {
                drawLine(
                    color = Color(0xFFC084FC),
                    start = Offset(18f, -94f + i * 26f),
                    end = Offset(82f, -44f + i * 18f),
                    strokeWidth = 7f,
                    cap = StrokeCap.Round
                )
            }
        } else {
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0x88C084FC), Color.Transparent), Offset(0f, -60f), 68f),
                radius = 68f,
                center = Offset(0f, -60f)
            )
        }
        AnimalId.HIPPOPOTAMUS -> if (isSkill1) {
            val rx = 44f + progress * 52f
            drawOval(
                color = Color(0xFF2DD4BF).copy(alpha = (1f - progress * 0.6f)),
                topLeft = Offset(-rx, -16f),
                size = Size(rx * 2f, 26f),
                style = Stroke(width = 6.5f)
            )
        } else {
            drawCircle(
                color = Color(0xFF2DD4BF).copy(alpha = 0.78f),
                radius = 58f + sin(animTimeSec * 16f) * 4f,
                center = Offset(12f, -54f),
                style = Stroke(width = 8f)
            )
        }
        AnimalId.RHINOCEROS -> if (isSkill1) {
            drawLine(
                color = Color(0xFFF43F5E),
                start = Offset(22f, -70f),
                end = Offset(88f, -108f),
                strokeWidth = 9f,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = Color(0xFFFDA4AF).copy(alpha = 0.8f * (1f - progress * 0.5f)),
                radius = 22f + progress * 24f,
                center = Offset(80f, -98f),
                style = Stroke(width = 5f)
            )
        } else {
            drawArc(
                color = Color(0xFFFB7185),
                startAngle = -55f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(-20f, -102f),
                size = Size(106f, 84f),
                style = Stroke(width = 9f, cap = StrokeCap.Round)
            )
        }
        else -> Unit
    }
}

private fun DrawScope.drawLimb(start: Offset, end: Offset, width: Float, color: Color) {
    drawLine(color = color, start = start, end = end, strokeWidth = width, cap = StrokeCap.Round)
    drawCircle(color = color, radius = width * 0.45f, center = end)
}

private fun DrawScope.drawAnimalTail(
    spec: AnimalSpec,
    action: FighterActionState,
    t: Float,
    alpha: Float,
    scratchPath: Path? = null
) {
    val profile = fighterIdleProfile(spec.id)
    val wag = sin(t * profile.tailSwayRate) * profile.tailSwayAmp +
        cos(t * profile.tailSwayRate * 0.43f) * (profile.tailSwayAmp * 0.25f)
    when (spec.id) {
        AnimalId.CROCODILE -> {
            val whipOffset = when (action) {
                FighterActionState.SPECIAL_ATTACK, FighterActionState.SKILL_1 -> -36f
                else -> wag
            }
            val tailPath = scratchPath?.apply { reset() } ?: Path()
            tailPath.moveTo(-26f, -44f)
            tailPath.lineTo(-76f, -36f + whipOffset)
            tailPath.lineTo(-26f, -28f)
            tailPath.close()
            drawPath(
                path = tailPath,
                color = spec.secondaryColor.copy(alpha = alpha)
            )
        }
        AnimalId.LION, AnimalId.TIGER, AnimalId.BLACK_PANTHER, AnimalId.WOLF -> {
            drawLine(
                color = spec.primaryColor.copy(alpha = alpha),
                start = Offset(-24f, -48f),
                end = Offset(-52f, -66f + wag),
                strokeWidth = if (spec.id == AnimalId.WOLF) 12f else 7f,
                cap = StrokeCap.Round
            )
            if (spec.id == AnimalId.LION) {
                drawCircle(color = spec.secondaryColor.copy(alpha = alpha), radius = 7f, center = Offset(-54f, -66f + wag))
            }
        }
        else -> {
            drawLine(
                color = spec.secondaryColor.copy(alpha = alpha),
                start = Offset(-28f, -52f),
                end = Offset(-44f, -42f + wag * 0.4f),
                strokeWidth = 6f,
                cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawAnimalHead(
    spec: AnimalSpec,
    action: FighterActionState,
    t: Float,
    alpha: Float,
    scratchPath: Path? = null
) {
    val profile = fighterIdleProfile(spec.id)
    val headBobY = if (action == FighterActionState.IDLE) sin(t * profile.breathRate - 0.5f) * profile.headBobAmp else 0f
    val headBobX = if (action == FighterActionState.IDLE) cos(t * profile.stanceShiftRate) * 1.1f else 0f
    val earFlick = sin(t * profile.earFlickRate * 2.1f) * 2.2f
    val headCenter = Offset(10f + headBobX, -96f + headBobY)
    val baseColor = spec.primaryColor.copy(alpha = alpha)
    val secColor = spec.secondaryColor.copy(alpha = alpha)

    when (spec.id) {
        AnimalId.LION -> {
            for (i in 0..9) {
                val a = (i / 10f) * (Math.PI * 2.0)
                drawCircle(
                    color = secColor,
                    radius = 12f,
                    center = Offset(headCenter.x + cos(a).toFloat() * 19f, headCenter.y + sin(a).toFloat() * 19f)
                )
            }
            drawCircle(color = baseColor, radius = 19f, center = headCenter)
        }
        AnimalId.TIGER -> {
            drawCircle(color = baseColor, radius = 20f, center = headCenter)
            drawCircle(color = baseColor, radius = 6f, center = Offset(headCenter.x - 10f, headCenter.y - 18f))
            drawLine(color = secColor, start = Offset(headCenter.x - 6f, headCenter.y - 12f), end = Offset(headCenter.x + 2f, headCenter.y - 6f), strokeWidth = 3.5f)
            drawLine(color = secColor, start = Offset(headCenter.x - 8f, headCenter.y), end = Offset(headCenter.x + 1f, headCenter.y + 3f), strokeWidth = 3.5f)
        }
        AnimalId.ELEPHANT -> {
            drawOval(color = secColor, topLeft = Offset(headCenter.x - 28f, headCenter.y - 22f), size = Size(24f, 34f))
            drawCircle(color = baseColor, radius = 22f, center = headCenter)
            val trunkLift = if (action == FighterActionState.VICTORY || action == FighterActionState.SPECIAL_ATTACK) -18f else 12f
            drawLine(
                color = baseColor,
                start = Offset(headCenter.x + 16f, headCenter.y + 2f),
                end = Offset(headCenter.x + 36f, headCenter.y + trunkLift),
                strokeWidth = 10f,
                cap = StrokeCap.Round
            )
            val tuskPath = scratchPath?.apply { reset() } ?: Path()
            tuskPath.moveTo(headCenter.x + 12f, headCenter.y + 10f)
            tuskPath.lineTo(headCenter.x + 40f, headCenter.y + 4f)
            tuskPath.lineTo(headCenter.x + 16f, headCenter.y + 17f)
            tuskPath.close()
            drawPath(
                path = tuskPath,
                color = Color(0xFFFEF9C3).copy(alpha = alpha)
            )
        }
        AnimalId.GRIZZLY_BEAR -> {
            drawCircle(color = baseColor, radius = 22f, center = headCenter)
            drawCircle(color = secColor, radius = 7f, center = Offset(headCenter.x - 10f, headCenter.y - 19f))
            drawCircle(color = Color(0xFFD97706).copy(alpha = alpha), radius = 10f, center = Offset(headCenter.x + 14f, headCenter.y + 6f))
        }
        AnimalId.GORILLA -> {
            drawCircle(color = baseColor, radius = 21f, center = headCenter)
            drawRoundRect(
                color = secColor,
                topLeft = Offset(headCenter.x + 2f, headCenter.y - 4f),
                size = Size(20f, 18f),
                cornerRadius = CornerRadius(6f, 6f)
            )
        }
        AnimalId.CROCODILE -> {
            drawRoundRect(
                color = baseColor,
                topLeft = Offset(headCenter.x - 16f, headCenter.y - 14f),
                size = Size(48f, 22f),
                cornerRadius = CornerRadius(10f, 10f)
            )
            for (s in 0..2) {
                drawCircle(color = spec.accentColor.copy(alpha = alpha), radius = 4f, center = Offset(headCenter.x - 8f + s * 9f, headCenter.y - 15f))
            }
            drawCircle(color = Color.White.copy(alpha = alpha), radius = 3f, center = Offset(headCenter.x + 22f, headCenter.y + 8f))
        }
        AnimalId.WOLF -> {
            drawCircle(color = baseColor, radius = 18f, center = headCenter)
            val wolfEarPath = scratchPath?.apply { reset() } ?: Path()
            wolfEarPath.moveTo(headCenter.x - 10f, headCenter.y - 10f)
            wolfEarPath.lineTo(headCenter.x - 16f, headCenter.y - 30f)
            wolfEarPath.lineTo(headCenter.x - 2f, headCenter.y - 15f)
            wolfEarPath.close()
            drawPath(
                path = wolfEarPath,
                color = secColor
            )
            drawRoundRect(
                color = Color(0xFFCBD5E1).copy(alpha = alpha),
                topLeft = Offset(headCenter.x + 10f, headCenter.y - 2f),
                size = Size(18f, 12f),
                cornerRadius = CornerRadius(5f, 5f)
            )
        }
        AnimalId.BLACK_PANTHER -> {
            drawCircle(color = baseColor, radius = 18f, center = headCenter)
            val pantherEarPath = scratchPath?.apply { reset() } ?: Path()
            pantherEarPath.moveTo(headCenter.x - 9f, headCenter.y - 12f)
            pantherEarPath.lineTo(headCenter.x - 14f, headCenter.y - 26f)
            pantherEarPath.lineTo(headCenter.x - 1f, headCenter.y - 15f)
            pantherEarPath.close()
            drawPath(
                path = pantherEarPath,
                color = spec.accentColor.copy(alpha = alpha * 0.7f)
            )
        }
        AnimalId.HIPPOPOTAMUS -> {
            drawCircle(color = baseColor, radius = 22f, center = headCenter)
            drawRoundRect(
                color = secColor,
                topLeft = Offset(headCenter.x + 4f, headCenter.y - 4f),
                size = Size(28f, 22f),
                cornerRadius = CornerRadius(8f, 8f)
            )
            drawCircle(color = Color.White.copy(alpha = alpha), radius = 3.5f, center = Offset(headCenter.x + 24f, headCenter.y + 15f))
        }
        AnimalId.RHINOCEROS -> {
            drawCircle(color = baseColor, radius = 21f, center = headCenter)
            drawRoundRect(
                color = secColor,
                topLeft = Offset(headCenter.x + 6f, headCenter.y - 6f),
                size = Size(24f, 18f),
                cornerRadius = CornerRadius(6f, 6f)
            )
            val hornPath = scratchPath?.apply { reset() } ?: Path()
            hornPath.moveTo(headCenter.x + 18f, headCenter.y - 4f)
            hornPath.lineTo(headCenter.x + 42f, headCenter.y - 24f)
            hornPath.lineTo(headCenter.x + 28f, headCenter.y - 2f)
            hornPath.close()
            drawPath(
                path = hornPath,
                color = Color(0xFFFDE68A).copy(alpha = alpha)
            )
        }
    }

    val eyeColor = if (action == FighterActionState.SPECIAL_ATTACK || action == FighterActionState.FINISHER) {
        Color(0xFFFFD54F)
    } else {
        spec.accentColor
    }
    val blinking = action == FighterActionState.IDLE && isFighterBlinking(profile, t)
    val eyeX = headCenter.x + 10f + if (action == FighterActionState.IDLE) sin(t * 0.9f) * 0.8f else 0f
    val eyeY = headCenter.y - 5f + earFlick * 0.08f
    if (blinking) {
        drawLine(
            color = eyeColor.copy(alpha = alpha * 0.85f),
            start = Offset(eyeX - 3.6f, eyeY),
            end = Offset(eyeX + 3.6f, eyeY),
            strokeWidth = 2.0f,
            cap = StrokeCap.Round
        )
    } else {
        drawCircle(color = eyeColor.copy(alpha = alpha), radius = 3.8f, center = Offset(eyeX, eyeY))
        drawCircle(color = Color.White.copy(alpha = alpha * 0.72f), radius = 1.3f, center = Offset(eyeX + 1.0f, eyeY - 1.0f))
    }
}
