package com.example.ui.arena

import com.example.battle.BattleState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dynamic 2.5D arcade camera transform applied strictly to the battle world layer
 * (stage backdrop, corner rails, fighters, projectiles, sparks, callouts) while keeping
 * top HP/timer HUD and bottom controls steady.
 */
data class ArenaCameraState(
    val zoom: Float,
    val panXPx: Float,
    val panYPx: Float
)

/**
 * Computes smooth, seam-free arcade camera framing for 1v1 fights:
 * - Zooms in smoothly (up to ~1.20x) during close-range footsies/combos.
 * - Zooms out to 1.00x (with tiny safe overscan when airborne) as fighters separate
 *   across the full end-to-end stage ([BattleEngine.STAGE_LEFT]..[BattleEngine.STAGE_RIGHT]).
 * - Pans horizontally toward the midpoint between both fighters.
 * - Pans vertically upward when one or BOTH fighters jump high, keeping jump arcs framed.
 * - Strictly clamps translation inside the scaled viewport bounds so zero black edges appear.
 */
fun computeArcadeCamera(
    battle: BattleState,
    arenaWidthPx: Float,
    arenaHeightPx: Float,
    isPreFight: Boolean
): ArenaCameraState {
    val safeW = arenaWidthPx.coerceAtLeast(1f)
    val safeH = arenaHeightPx.coerceAtLeast(1f)

    if (isPreFight) {
        val preZoom = 1.05f
        return ArenaCameraState(zoom = preZoom, panXPx = 0f, panYPx = 0f)
    }

    val sepX = abs(battle.p1.x - battle.p2.x).coerceIn(0f, 1000f)
    val midX = ((battle.p1.x + battle.p2.x) * 0.5f).coerceIn(0f, 1000f)
    val maxAirY = max(battle.p1.y, battle.p2.y).coerceAtLeast(0f)
    val bothAirborne = battle.p1.y > 18f && battle.p2.y > 18f

    // 1. Distance-based zoom: close = 1.20x, far/corner-to-corner = 1.00x
    val distT = ((sepX - 210f) / 390f).coerceIn(0f, 1f)
    val baseZoom = 1.20f - distT * 0.20f

    // 2. Pull back gently on high/double jumps so both fighters stay framed cleanly
    val airPullback = ((maxAirY - 24f) / 220f).coerceIn(0f, 1f) * if (bothAirborne) 0.08f else 0.06f
    val airOverscan = if (maxAirY > 12f) {
        ((maxAirY - 12f) / 140f).coerceIn(0f, 1f) * if (bothAirborne) 0.10f else 0.06f
    } else 0f

    val zoom = max(baseZoom - airPullback, 1.00f + airOverscan).coerceIn(1.00f, 1.24f)

    // 3. Clamp pans strictly inside the scaled viewport so no dark seam can ever appear
    val maxPanX = (safeW * (zoom - 1f)) * 0.5f
    val maxPanY = (safeH * (zoom - 1f)) * 0.5f

    // Horizontal pan: shift opposite the midpoint offset from stage center (500)
    val normMidOffset = ((midX - 500f) / 500f).coerceIn(-1f, 1f)
    val desiredPanX = -normMidOffset * safeW * 0.36f * (zoom - 1f).coerceAtLeast(0f) * 2.4f
    val panXPx = desiredPanX.coerceIn(-maxPanX, maxPanX)

    // Vertical pan: lift camera up (positive translationY moves world DOWN so jumped fighters stay visible!)
    val jumpTrackWeight = if (bothAirborne) 0.98f else 0.65f
    val desiredPanY = ((maxAirY / 165f).coerceIn(0f, 1f)) * maxPanY * jumpTrackWeight
    val panYPx = min(desiredPanY, maxPanY).coerceIn(-maxPanY, maxPanY)

    return ArenaCameraState(
        zoom = zoom,
        panXPx = panXPx,
        panYPx = panYPx
    )
}
