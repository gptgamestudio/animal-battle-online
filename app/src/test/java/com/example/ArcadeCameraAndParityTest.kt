package com.example

import com.example.ads.AdConfig
import com.example.battle.BattleEngine
import com.example.battle.BattlePhase
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.ui.arena.computeArcadeCamera
import com.example.ui.arena.computeArenaViewportMetrics
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcadeCameraAndParityTest {

    private fun sampleBattle(
        p1X: Float,
        p2X: Float,
        p1Y: Float = 0f,
        p2Y: Float = 0f,
        phase: BattlePhase = BattlePhase.FIGHTING
    ) = BattleEngine().createInitialBattle(
        mode = GameMode.VS_AI,
        stage = ArenaStage.SAVANNA,
        p1Name = "Lion",
        p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels()),
        p2Name = "Elephant",
        p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.ELEPHANT), AnimalUpgradeLevels()),
        skipSplash = true
    ).let { base ->
        base.copy(
            phase = phase,
            p1 = base.p1.copy(x = p1X, y = p1Y),
            p2 = base.p2.copy(x = p2X, y = p2Y)
        )
    }

    @Test
    fun `camera zooms in close range and zooms out cleanly end to end`() {
        val w = 2400f
        val h = 760f
        val close = computeArcadeCamera(sampleBattle(p1X = 460f, p2X = 560f), w, h, isPreFight = false)
        val far = computeArcadeCamera(
            sampleBattle(p1X = BattleEngine.STAGE_LEFT, p2X = BattleEngine.STAGE_RIGHT),
            w,
            h,
            isPreFight = false
        )
        assertTrue("Close-range fight should zoom in (>1.12x), was ${close.zoom}", close.zoom > 1.12f)
        assertEquals("Corner-to-corner spread should frame full stage (1.00x)", 1.0f, far.zoom, 0.001f)
        assertEquals("Centered full stage should have zero X pan", 0f, far.panXPx, 0.001f)
    }

    @Test
    fun `camera tracks single jump and double jump while clamping strictly inside bounds`() {
        val w = 2400f
        val h = 760f
        val grounded = computeArcadeCamera(sampleBattle(460f, 560f, 0f, 0f), w, h, false)
        val singleJump = computeArcadeCamera(sampleBattle(460f, 560f, 150f, 0f), w, h, false)
        val doubleJump = computeArcadeCamera(sampleBattle(460f, 560f, 165f, 165f), w, h, false)
        val cornerDoubleJump = computeArcadeCamera(
            sampleBattle(BattleEngine.STAGE_LEFT, BattleEngine.STAGE_RIGHT, 160f, 160f),
            w,
            h,
            false
        )

        assertTrue("Single jump must lift camera upward", singleJump.panYPx > grounded.panYPx)
        assertTrue("Double jump must track at least as high as single jump", doubleJump.panYPx >= singleJump.panYPx)
        assertTrue("Corner double jump must still provide safe overscan", cornerDoubleJump.zoom > 1.0f)

        listOf(grounded, singleJump, doubleJump, cornerDoubleJump).forEach { cam ->
            val maxPanX = w * (cam.zoom - 1f) * 0.5f + 0.01f
            val maxPanY = h * (cam.zoom - 1f) * 0.5f + 0.01f
            assertTrue("panXPx out of seam-free bounds: ${cam.panXPx} vs $maxPanX", abs(cam.panXPx) <= maxPanX)
            assertTrue("panYPx out of seam-free bounds: ${cam.panYPx} vs $maxPanY", abs(cam.panYPx) <= maxPanY)
        }
    }

    @Test
    fun `camera pans horizontally toward corner skirmish without black seams`() {
        val w = 2400f
        val h = 760f
        val leftCorner = computeArcadeCamera(sampleBattle(120f, 220f), w, h, false)
        val rightCorner = computeArcadeCamera(sampleBattle(780f, 880f), w, h, false)
        assertTrue("Left corner action should shift world right (+panX)", leftCorner.panXPx > 0f)
        assertTrue("Right corner action should shift world left (-panX)", rightCorner.panXPx < 0f)
    }

    @Test
    fun `all 10 fighters have unique identities, valid stats, and shared super cost parity`() {
        assertEquals(10, AnimalCatalog.all.size)
        assertEquals(10, AnimalCatalog.all.map { it.specialName }.distinct().size)
        assertEquals(10, AnimalCatalog.all.map { it.primaryColorHex }.distinct().size)
        assertEquals(50, BattleEngine.SUPER_ACTIVATION_COST)
        assertEquals(20f, BattleEngine.SUPER_REGEN_INTERVAL_SEC, 0.001f)
        assertEquals(25, BattleEngine.SUPER_REGEN_AMOUNT)

        AnimalCatalog.all.forEach { spec ->
            assertTrue("${spec.id} baseHp must be >= 900", spec.baseHp >= 900)
            assertTrue("${spec.id} baseHp must be <= 1400", spec.baseHp <= 1400)
            assertTrue("${spec.id} jumpForce must be positive", spec.jumpForce > 500f)
            assertTrue("${spec.id} must have skill1Name", !spec.skill1Name.isNullOrBlank())
            assertTrue("${spec.id} must have skill2Name", !spec.skill2Name.isNullOrBlank())
        }
    }

    @Test
    fun `viewport fighter scale is arcade bold and fits phone landscape and admob constants are verified`() {
        val phoneLand = computeArenaViewportMetrics(arenaWidthPx = 2200f, arenaHeightPx = 680f, topHudHeightPx = 110f)
        val tabletLand = computeArenaViewportMetrics(arenaWidthPx = 2560f, arenaHeightPx = 1100f, topHudHeightPx = 130f)

        assertTrue("Phone landscape scale should be bold (>=1.4f)", phoneLand.scale >= 1.4f)
        assertTrue("Tablet landscape scale should be capped cleanly (<=2.05f)", tabletLand.scale <= 2.05f)
        assertTrue("Horizontal margin should reserve stage corner space", phoneLand.horizontalMarginPx > 0f)

        assertEquals("pub-9786472984542330", AdConfig.VERIFIED_PUBLISHER_ID)
        assertEquals("ca-app-pub-9786472984542330~4942492290", AdConfig.VERIFIED_APP_ID)
        assertEquals("ca-app-pub-9786472984542330/5708779058", AdConfig.VERIFIED_BANNER_AD_UNIT_ID)
        assertEquals("ca-app-pub-9786472984542330/1881214687", AdConfig.VERIFIED_INTERSTITIAL_AD_UNIT_ID)
    }
}
