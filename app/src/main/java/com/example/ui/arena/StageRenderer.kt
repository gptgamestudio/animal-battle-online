package com.example.ui.arena

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.model.ArenaStage
import com.example.model.accentColor
import com.example.model.floorColor
import com.example.model.skyBottom
import com.example.model.skyTop
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

const val ARENA_GROUND_FRACTION = 0.84f

private val BACKDROP_VIGNETTE_COLORS = listOf(Color(0x4D000000), Color.Transparent, Color(0x61000000))
private val WATERFALL_GRADIENT_COLORS = listOf(Color(0x99CCFBF1), Color(0xAA2DD4BF), Color(0x7799F6E4))
private val DESERT_SUN_COLORS = listOf(Color(0xFFFEF08A), Color(0xFFF59E0B), Color.Transparent)
private val ISLAND_MOON_COLORS = listOf(Color(0xFFCCFBF1), Color(0xFF0D9488), Color.Transparent)
private val ISLAND_OCEAN_COLORS = listOf(Color(0xFF0D9488), Color(0xFF0F766E), Color(0xFF115E59))
private val DESERT_GUST_COLORS = listOf(Color.Transparent, Color(0x40FDBA74), Color.Transparent)

@Composable
fun StageBackdrop(
    stage: ArenaStage,
    animTimeSec: Float,
    modifier: Modifier = Modifier,
    quality: ArenaEffectsQuality = ArenaEffectsQuality.STANDARD
) {
    val scratch = rememberArenaCanvasScratch()
    Box(modifier = modifier.clipToBounds()) {
        val drawableRes = when (stage) {
            ArenaStage.SAVANNA -> R.drawable.img_arena_savanna_1797064619317
            ArenaStage.VOLCANO -> R.drawable.img_arena_volcano_1797064616999
            ArenaStage.ICE -> R.drawable.img_arena_ice_1797064617686
            else -> null
        }

        if (drawableRes != null) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = stage.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val groundY = h * ARENA_GROUND_FRACTION

            if (drawableRes == null) {
                drawProceduralStage(stage, w, h, groundY, animTimeSec, quality, scratch.primaryPath)
            } else {
                // Subtle vignette & atmospheric depth rim to anchor fighters
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = BACKDROP_VIGNETTE_COLORS,
                        startY = 0f,
                        endY = h
                    )
                )
            }

            // Independent living environmental layers over ALL 6 arenas
            drawLivingArenaLayers(stage, w, h, groundY, animTimeSec, quality, scratch.primaryPath)

            // Colorful arcade spotlights, center emblem & glowing corner boundary rails
            drawArenaSpotlightAndRails(stage, w, h, groundY, animTimeSec, quality, scratch.primaryPath)

            // Dual-layer glowing stage floor horizon line
            drawLine(
                color = stage.accentColor.copy(alpha = 0.58f),
                start = Offset(0f, groundY),
                end = Offset(w, groundY),
                strokeWidth = 5f
            )
            drawLine(
                color = Color.White.copy(alpha = 0.35f),
                start = Offset(0f, groundY),
                end = Offset(w, groundY),
                strokeWidth = 1.6f
            )

            // Ambient foreground particles (embers, snow, dust, fireflies, sand, spray)
            drawStageParticles(stage, w, h, groundY, animTimeSec, quality)
        }
    }
}

private fun DrawScope.drawProceduralStage(
    stage: ArenaStage,
    w: Float,
    h: Float,
    groundY: Float,
    t: Float,
    quality: ArenaEffectsQuality,
    scratchPath: Path
) {
    // Sky gradient
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(stage.skyTop, stage.skyBottom),
            startY = 0f,
            endY = groundY
        ),
        size = Size(w, groundY)
    )

    when (stage) {
        ArenaStage.JUNGLE -> {
            // Shifting volumetric light rays through canopy
            val rayCount = if (quality == ArenaEffectsQuality.LOW) 2 else 4
            for (i in 0 until rayCount) {
                val beamX = w * (0.14f + i * 0.24f) + sin(t * 0.45f + i * 1.1f) * 18f
                val pulse = 0.09f + 0.05f * absSin(t * 0.8f + i)
                scratchPath.reset()
                scratchPath.moveTo(beamX - 28f, 0f)
                scratchPath.lineTo(beamX + 36f, 0f)
                scratchPath.lineTo(beamX + 132f, groundY)
                scratchPath.lineTo(beamX - 18f, groundY)
                scratchPath.close()
                drawPath(
                    path = scratchPath,
                    color = Color(0xFFA7F3D0).copy(alpha = pulse)
                )
            }
            // Distant temple ruins & jungle cliffs
            drawRect(color = Color(0xFF064E3B), topLeft = Offset(w * 0.05f, groundY - h * 0.44f), size = Size(w * 0.11f, h * 0.44f))
            drawRect(color = Color(0xFF064E3B), topLeft = Offset(w * 0.82f, groundY - h * 0.48f), size = Size(w * 0.12f, h * 0.48f))
            // Ancient temple silhouette with animated waterfall cascade
            drawRect(color = Color(0xFF0F3D2E), topLeft = Offset(w * 0.31f, groundY - h * 0.33f), size = Size(w * 0.38f, h * 0.33f))
            drawRect(color = Color(0xFF052E16), topLeft = Offset(w * 0.39f, groundY - h * 0.22f), size = Size(w * 0.22f, h * 0.22f))
            // Animated cascading waterfall strip inside center arch
            val wfLeft = w * 0.455f
            val wfWidth = w * 0.09f
            val wfTop = groundY - h * 0.28f
            val wfHeight = h * 0.28f
            drawRect(
                brush = Brush.verticalGradient(
                    colors = WATERFALL_GRADIENT_COLORS,
                    startY = wfTop,
                    endY = groundY
                ),
                topLeft = Offset(wfLeft, wfTop),
                size = Size(wfWidth, wfHeight)
            )
            val streakCount = if (quality == ArenaEffectsQuality.LOW) 3 else 6
            for (s in 0 until streakCount) {
                val sx = wfLeft + wfWidth * ((s + 0.5f) / streakCount)
                val fall = ((t * 1.4f + s * 0.27f) % 1f)
                val sy = wfTop + fall * (wfHeight - 22f)
                drawLine(
                    color = Color.White.copy(alpha = 0.55f),
                    start = Offset(sx, sy),
                    end = Offset(sx, (sy + 26f).coerceAtMost(groundY)),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
            // Waterfall mist pool at base
            for (m in 0..3) {
                val mx = wfLeft + wfWidth * (m / 3f) + sin(t * 1.6f + m) * 10f
                val mr = 24f + 8f * absSin(t * 1.4f + m * 0.9f)
                drawCircle(
                    color = Color(0x44CCFBF1),
                    radius = mr,
                    center = Offset(mx, groundY - 4f)
                )
            }
        }
        ArenaStage.DESERT -> {
            // Blazing desert sun with subtle shimmer halo
            val sunCenter = Offset(w * 0.72f, h * 0.23f)
            val sunPulse = 1f + 0.05f * sin(t * 1.8f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = DESERT_SUN_COLORS,
                    center = sunCenter,
                    radius = h * 0.29f * sunPulse
                ),
                radius = h * 0.29f * sunPulse,
                center = sunCenter
            )
            // Far dunes
            scratchPath.reset()
            scratchPath.moveTo(0f, groundY)
            scratchPath.lineTo(0f, groundY - h * 0.28f)
            scratchPath.quadraticTo(w * 0.24f, groundY - h * 0.40f, w * 0.52f, groundY - h * 0.22f)
            scratchPath.quadraticTo(w * 0.78f, groundY - h * 0.36f, w, groundY - h * 0.24f)
            scratchPath.lineTo(w, groundY)
            scratchPath.close()
            drawPath(path = scratchPath, color = Color(0xFFD97706).copy(alpha = 0.75f))
            // Foreground dunes
            scratchPath.reset()
            scratchPath.moveTo(0f, groundY)
            scratchPath.lineTo(0f, groundY - h * 0.19f)
            scratchPath.quadraticTo(w * 0.28f, groundY - h * 0.30f, w * 0.58f, groundY - h * 0.14f)
            scratchPath.quadraticTo(w * 0.82f, groundY - h * 0.25f, w, groundY - h * 0.16f)
            scratchPath.lineTo(w, groundY)
            scratchPath.close()
            drawPath(path = scratchPath, color = Color(0xFFB45309))
            // Sandstone monoliths
            drawRect(color = Color(0xFF78350F), topLeft = Offset(w * 0.11f, groundY - h * 0.34f), size = Size(w * 0.08f, h * 0.34f))
            drawRect(color = Color(0xFF78350F), topLeft = Offset(w * 0.85f, groundY - h * 0.29f), size = Size(w * 0.07f, h * 0.29f))
        }
        ArenaStage.ISLAND -> {
            // Tropical moon / storm break glow
            val moonCenter = Offset(w * 0.5f, h * 0.21f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = ISLAND_MOON_COLORS,
                    center = moonCenter,
                    radius = h * 0.25f
                ),
                radius = h * 0.25f,
                center = moonCenter
            )
            // Deep ocean horizon base
            drawRect(
                brush = Brush.verticalGradient(
                    colors = ISLAND_OCEAN_COLORS,
                    startY = groundY - h * 0.18f,
                    endY = groundY
                ),
                topLeft = Offset(0f, groundY - h * 0.18f),
                size = Size(w, h * 0.18f)
            )
            // Moonlight shimmer reflection on ocean surface
            for (r in 0..4) {
                val ry = groundY - h * (0.15f - r * 0.03f)
                val rw = (w * 0.18f - r * 14f) + sin(t * 2.8f + r * 1.4f) * 18f
                drawLine(
                    color = Color(0x55CCFBF1),
                    start = Offset(w * 0.5f - rw * 0.5f, ry),
                    end = Offset(w * 0.5f + rw * 0.5f, ry),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
            // Rolling layered ocean wave crests
            for (layer in 0..1) {
                val waveShift = sin(t * (2.0f + layer * 0.6f) + layer) * 18f
                val waveY = groundY - h * (0.13f - layer * 0.055f)
                val waveColor = if (layer == 0) Color(0x885EEAD4) else Color(0xBB99F6E4)
                for (i in -1..6) {
                    val wx = (w / 5.5f) * i + waveShift
                    drawArc(
                        color = waveColor,
                        startAngle = 195f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(wx - 48f, waveY),
                        size = Size(96f, 22f),
                        style = Stroke(width = if (layer == 0) 3.5f else 4.5f, cap = StrokeCap.Round)
                    )
                }
            }
        }
        else -> Unit
    }

    // Fighting stage floor with 3D perspective tiles
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(stage.floorColor, stage.floorColor.copy(alpha = 0.68f), Color(0xFF0B0E14)),
            startY = groundY,
            endY = h
        ),
        topLeft = Offset(0f, groundY),
        size = Size(w, h - groundY)
    )
    for (i in 1..7) {
        val px = w * (i / 8f)
        drawLine(
            color = Color.White.copy(alpha = 0.08f),
            start = Offset(px, groundY),
            end = Offset(px + (px - w * 0.5f) * 0.45f, h),
            strokeWidth = 2f
        )
    }
}

private fun DrawScope.drawLivingArenaLayers(
    stage: ArenaStage,
    w: Float,
    h: Float,
    groundY: Float,
    t: Float,
    quality: ArenaEffectsQuality,
    scratchPath: Path
) {
    when (stage) {
        ArenaStage.SAVANNA -> {
            drawDriftingClouds(w, h, t, Color(0x30FEF3C7), if (quality == ArenaEffectsQuality.LOW) 2 else 4, 0.025f)
            // Swaying acacia tree silhouettes framing far left & right edges
            drawSwayingTree(w * 0.07f, groundY, h * 0.34f, t, Color(0x66451A03), 1.0f)
            drawSwayingTree(w * 0.93f, groundY, h * 0.30f, t + 1.4f, Color(0x66451A03), -0.9f)
            // Moving savanna tall grass tufts along the horizon line
            val blades = if (quality == ArenaEffectsQuality.LOW) 14 else 28
            for (i in 0 until blades) {
                val gx = (w / blades) * i + 6f
                val sway = sin(t * 2.1f + i * 0.65f) * (6f + (i % 3) * 3f)
                val bladeH = 14f + (i % 4) * 5f
                drawLine(
                    color = if (i % 2 == 0) Color(0x88CA8A04) else Color(0x77A16207),
                    start = Offset(gx, groundY + 2f),
                    end = Offset(gx + sway, groundY - bladeH),
                    strokeWidth = 2.6f,
                    cap = StrokeCap.Round
                )
            }
        }
        ArenaStage.JUNGLE -> {
            // Swaying foreground canopy vines with leaf clusters
            val vines = if (quality == ArenaEffectsQuality.LOW) 4 else 6
            for (v in 0 until vines) {
                val vx = w * (0.06f + v * (0.88f / (vines - 1).coerceAtLeast(1)))
                val sway = sin(t * 1.35f + v * 0.9f) * 14f
                val len = h * (0.20f + (v % 3) * 0.06f)
                scratchPath.reset()
                scratchPath.moveTo(vx, 0f)
                scratchPath.quadraticTo(vx + sway * 0.45f, len * 0.55f, vx + sway, len)
                drawPath(
                    path = scratchPath,
                    color = Color(0xFF14532D),
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )
                drawCircle(color = Color(0xFF166534), radius = 7f, center = Offset(vx + sway, len))
                drawCircle(color = Color(0xFF15803D), radius = 5f, center = Offset(vx + sway * 0.65f + 7f, len * 0.65f))
            }
            // Gently swaying jungle ferns near arena corners
            val fronds = if (quality == ArenaEffectsQuality.LOW) 6 else 12
            for (i in 0 until fronds) {
                val leftSide = i < fronds / 2
                val idx = if (leftSide) i else i - fronds / 2
                val baseX = if (leftSide) w * 0.02f + idx * 14f else w * 0.98f - idx * 14f
                val sway = sin(t * 1.8f + i * 0.8f) * 8f
                drawLine(
                    color = Color(0xAA166534),
                    start = Offset(baseX, groundY + 4f),
                    end = Offset(baseX + (if (leftSide) 16f else -16f) + sway, groundY - 26f - (idx % 3) * 8f),
                    strokeWidth = 4f,
                    cap = StrokeCap.Round
                )
            }
        }
        ArenaStage.ICE -> {
            // Subtle shimmering aurora ribbon in upper sky
            scratchPath.reset()
            scratchPath.moveTo(0f, h * 0.16f + sin(t * 0.7f) * 12f)
            scratchPath.cubicTo(
                w * 0.30f, h * 0.08f + cos(t * 0.9f) * 18f,
                w * 0.70f, h * 0.24f + sin(t * 0.6f) * 16f,
                w, h * 0.14f + cos(t * 0.8f) * 14f
            )
            drawPath(
                path = scratchPath,
                color = Color(0x2867E8F9),
                style = Stroke(width = 24f, cap = StrokeCap.Round)
            )
            // Drifting icy ground mist banks
            val banks = if (quality == ArenaEffectsQuality.LOW) 2 else 4
            for (b in 0 until banks) {
                val bx = ((t * (18f + b * 7f) + b * (w * 0.31f)) % (w + 180f)) - 90f
                val by = groundY - 8f + sin(t * 1.1f + b) * 5f
                drawOval(
                    color = Color(0x2AE0F2FE),
                    topLeft = Offset(bx - 90f, by - 14f),
                    size = Size(180f, 28f)
                )
            }
            // Subtle frozen ice gleam sweeping across floor
            val sheenX = ((t * 95f) % (w + 160f)) - 80f
            drawLine(
                color = Color(0x33BAE6FD),
                start = Offset(sheenX, groundY),
                end = Offset(sheenX - 42f, h),
                strokeWidth = 22f
            )
        }
        ArenaStage.VOLCANO -> {
            // Glowing animated lava flow veins along horizon & floor rim
            val pulse = 0.55f + 0.35f * sin(t * 2.6f)
            for (v in 0..2) {
                val flowShift = (t * (38f + v * 12f)) % w
                val vy = groundY + 6f + v * 12f
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFFFF6D00).copy(alpha = 0.38f * pulse),
                            Color(0xFFFEF08A).copy(alpha = 0.55f * pulse),
                            Color.Transparent
                        ),
                        startX = flowShift - 110f,
                        endX = flowShift + 110f
                    ),
                    start = Offset(0f, vy),
                    end = Offset(w, vy),
                    strokeWidth = (4.5f - v * 0.8f)
                )
            }
            // Rising volcanic smoke plumes
            val plumes = if (quality == ArenaEffectsQuality.LOW) 2 else 4
            for (p in 0 until plumes) {
                val progress = ((t * 0.20f + p * 0.27f) % 1f)
                val px = w * (0.16f + p * 0.23f) + sin(t * 1.1f + p) * 20f
                val py = groundY - progress * groundY * 0.92f
                drawCircle(
                    color = Color(0xFF1C1917).copy(alpha = (1f - progress) * 0.34f),
                    radius = 28f + progress * 46f,
                    center = Offset(px, py)
                )
            }
            // Undulating heat distortion haze ribbons
            if (quality == ArenaEffectsQuality.STANDARD) {
                for (r in 0..2) {
                    val ry = groundY - 26f - r * 32f
                    scratchPath.reset()
                    scratchPath.moveTo(0f, ry)
                    for (seg in 1..6) {
                        val sx = (w / 6f) * seg
                        val sy = ry + sin(t * 3.8f + seg * 1.3f + r) * 6f
                        scratchPath.lineTo(sx, sy)
                    }
                    drawPath(
                        path = scratchPath,
                        color = Color(0x1EFEB272),
                        style = Stroke(width = 7f, cap = StrokeCap.Round)
                    )
                }
            }
        }
        ArenaStage.DESERT -> {
            drawDriftingClouds(w, h, t, Color(0x28FDE68A), if (quality == ArenaEffectsQuality.LOW) 2 else 3, 0.045f)
            // Sweeping wind-blown sand storm curtains across arena
            val gusts = if (quality == ArenaEffectsQuality.LOW) 3 else 6
            for (g in 0 until gusts) {
                val progress = ((t * (0.28f + (g % 3) * 0.09f) + g * 0.19f) % 1.25f) - 0.12f
                val gx = progress * w
                val gy = groundY - 12f - (g % 4) * (groundY * 0.18f)
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = DESERT_GUST_COLORS,
                        startX = gx - 85f,
                        endX = gx + 85f
                    ),
                    start = Offset(gx - 85f, gy),
                    end = Offset(gx + 85f, gy - 8f),
                    strokeWidth = 6f + (g % 3) * 3f,
                    cap = StrokeCap.Round
                )
            }
            // Heat haze shimmer above dunes
            if (quality == ArenaEffectsQuality.STANDARD) {
                for (r in 0..1) {
                    val ry = groundY - 34f - r * 38f
                    scratchPath.reset()
                    scratchPath.moveTo(0f, ry)
                    for (seg in 1..6) {
                        scratchPath.lineTo((w / 6f) * seg, ry + sin(t * 3.1f + seg * 1.1f + r * 2f) * 5f)
                    }
                    drawPath(
                        path = scratchPath,
                        color = Color(0x22FEF08A),
                        style = Stroke(width = 6f, cap = StrokeCap.Round)
                    )
                }
            }
        }
        ArenaStage.ISLAND -> {
            drawDriftingClouds(w, h, t, Color(0x32E2E8F0), if (quality == ArenaEffectsQuality.LOW) 2 else 4, 0.032f)
            // Swaying curved tropical palm trees framing left & right cliffs
            drawSwayingPalmTree(w * 0.08f, groundY, h * 0.40f, t, 1f, scratchPath)
            drawSwayingPalmTree(w * 0.92f, groundY, h * 0.37f, t + 1.1f, -1f, scratchPath)
            // Rising sea spray puffs near wave crests
            val sprays = if (quality == ArenaEffectsQuality.LOW) 3 else 6
            for (s in 0 until sprays) {
                val cycle = ((t * 0.9f + s * 0.37f) % 1f)
                val sx = w * (0.12f + s * 0.15f) + sin(t * 2f + s) * 10f
                val sy = groundY - h * 0.06f - cycle * 26f
                drawCircle(
                    color = Color(0xFFCCFBF1).copy(alpha = (1f - cycle) * 0.45f),
                    radius = 5f + cycle * 9f,
                    center = Offset(sx, sy)
                )
            }
        }
    }
}

private fun DrawScope.drawDriftingClouds(
    w: Float,
    h: Float,
    t: Float,
    color: Color,
    count: Int,
    speed: Float
) {
    for (i in 0 until count) {
        val x = ((t * w * speed * (0.8f + (i % 3) * 0.25f) + i * (w / count)) % (w + 180f)) - 90f
        val y = h * (0.12f + (i % 3) * 0.08f)
        val cw = 96f + (i % 2) * 38f
        val ch = 26f + (i % 3) * 6f
        drawOval(color = color, topLeft = Offset(x - cw * 0.5f, y - ch * 0.5f), size = Size(cw, ch))
        drawOval(color = color, topLeft = Offset(x - cw * 0.25f, y - ch * 0.85f), size = Size(cw * 0.65f, ch * 0.8f))
    }
}

private fun DrawScope.drawSwayingTree(
    baseX: Float,
    groundY: Float,
    height: Float,
    t: Float,
    color: Color,
    leanDir: Float
) {
    val sway = sin(t * 1.15f) * 8f
    val topX = baseX + leanDir * 18f + sway
    val topY = groundY - height
    drawLine(
        color = color,
        start = Offset(baseX, groundY),
        end = Offset(topX, topY),
        strokeWidth = 9f,
        cap = StrokeCap.Round
    )
    // Flat savanna acacia canopy silhouette
    drawOval(
        color = color,
        topLeft = Offset(topX - 54f, topY - 16f),
        size = Size(108f, 26f)
    )
    drawOval(
        color = color,
        topLeft = Offset(topX - 32f, topY - 28f),
        size = Size(68f, 20f)
    )
}

private fun DrawScope.drawSwayingPalmTree(
    baseX: Float,
    groundY: Float,
    height: Float,
    t: Float,
    inwardDir: Float,
    scratchPath: Path
) {
    val sway = sin(t * 1.55f) * 11f
    val topX = baseX + inwardDir * 24f + sway
    val topY = groundY - height
    scratchPath.reset()
    scratchPath.moveTo(baseX, groundY)
    scratchPath.quadraticTo(baseX + inwardDir * 22f, groundY - height * 0.55f, topX, topY)
    drawPath(
        path = scratchPath,
        color = Color(0xFF0F172A),
        style = Stroke(width = 11f, cap = StrokeCap.Round)
    )
    // Animated palm fronds fanning outward
    for (f in 0..4) {
        val baseAngle = (-155f + f * 38f) * (PI / 180.0)
        val frondSway = sin(t * 2.1f + f * 0.7f) * 0.12f
        val endX = topX + cos(baseAngle + frondSway).toFloat() * 52f
        val endY = topY + sin(baseAngle + frondSway).toFloat() * 26f + 16f
        scratchPath.reset()
        scratchPath.moveTo(topX, topY)
        scratchPath.quadraticTo((topX + endX) * 0.5f, topY - 18f, endX, endY)
        drawPath(
            path = scratchPath,
            color = Color(0xFF0F2F2A),
            style = Stroke(width = 7f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawStageParticles(
    stage: ArenaStage,
    w: Float,
    h: Float,
    groundY: Float,
    t: Float,
    quality: ArenaEffectsQuality
) {
    val particleColor = when (stage) {
        ArenaStage.VOLCANO -> Color(0xFFFF6D00)
        ArenaStage.ICE -> Color(0xFFE0F2FE)
        ArenaStage.JUNGLE -> Color(0xFFA3E635)
        ArenaStage.SAVANNA -> Color(0xFFFDE047)
        ArenaStage.DESERT -> Color(0xFFFDBA74)
        ArenaStage.ISLAND -> Color(0xFF5EEAD4)
    }
    val count = if (quality == ArenaEffectsQuality.LOW) 10 else 22
    for (i in 0 until count) {
        val seed = i * 1.37f
        val speedX = when (stage) {
            ArenaStage.DESERT -> 0.14f + (i % 3) * 0.05f
            ArenaStage.ICE -> 0.05f + (i % 3) * 0.025f
            else -> 0.035f + (i % 3) * 0.02f
        }
        val xNorm = ((seed * 0.27f + t * speedX) % 1f)
        val yNorm = when (stage) {
            ArenaStage.VOLCANO, ArenaStage.JUNGLE -> 1f - ((seed * 0.31f + t * (0.11f + (i % 2) * 0.05f)) % 1f)
            ArenaStage.ICE -> ((seed * 0.41f + t * (0.13f + (i % 3) * 0.04f)) % 1f)
            ArenaStage.DESERT -> ((seed * 0.29f + sin(t * 2.2f + seed) * 0.06f + 1f) % 1f)
            else -> ((seed * 0.23f + sin(t + seed) * 0.12f + 1f) % 1f)
        }
        val px = xNorm * w
        val py = yNorm * groundY
        val radius = 2.0f + (i % 4) * 1.25f
        val alpha = 0.32f + 0.38f * absSin(t * 2.2f + seed)
        drawCircle(
            color = particleColor.copy(alpha = alpha),
            radius = radius,
            center = Offset(px, py)
        )
    }
}

private fun absSin(v: Float): Float {
    val s = sin(v)
    return if (s < 0f) -s else s
}
