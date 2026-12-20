package com.example

import com.example.battle.BattleEngine
import com.example.battle.BattlePhase
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.OnlineMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase3BR1SecurityAlignmentTest {

    private fun resolveWorkspaceFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: throw AssertionError("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun `online match model supports optional invitedUid binding`() {
        val match = OnlineMatch(
            id = "room_INV123",
            mode = "private",
            roomCode = "INV123",
            invitedUid = "bob_uid_202",
            player1Uid = "alice_uid_101"
        )
        assertEquals("bob_uid_202", match.invitedUid)
    }

    @Test
    fun `time_over transition preserves zero roundTimerSec at MATCH_OVER for P-01 detection`() {
        val engine = BattleEngine()
        var state = engine.createInitialBattle(
            mode = GameMode.ONLINE_RANKED,
            stage = ArenaStage.SAVANNA,
            p1Name = "LionP1",
            p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels()),
            p2Name = "TigerP2",
            p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.TIGER), AnimalUpgradeLevels()),
            requireOnlineSync = false,
            skipSplash = true
        ).copy(
            phase = BattlePhase.FIGHTING,
            roundNumber = 3,
            p1RoundWins = 1,
            p2RoundWins = 1,
            roundTimerSec = 0.01f
        )

        // Advance past timer expiry into ROUND_KO then MATCH_OVER
        repeat(150) {
            if (state.phase == BattlePhase.MATCH_OVER) return@repeat
            state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        }
        assertEquals(BattlePhase.MATCH_OVER, state.phase)
        assertTrue("roundTimerSec must remain <= 0f at MATCH_OVER so time_over finishReason is detected", state.roundTimerSec <= 0f)
    }

    @Test
    fun `matchmaking query, composite index, and private presence rules stay aligned`() {
        val repoText = resolveWorkspaceFile("app/src/main/java/com/example/data/GameRepository.kt").readText()
        val matchmakingTs = resolveWorkspaceFile("functions-animal-battle/src/modules/matchmaking.ts").readText()
        val indexText = resolveWorkspaceFile("firestore.indexes.json").readText()
        val firebaseText = resolveWorkspaceFile("firebase.json").readText()

        assertTrue(repoText.contains("aboFindOrCreatePublicMatch"))
        assertTrue(repoText.contains("aboSendChallengeInvite"))
        assertTrue(matchmakingTs.contains(".where(\"status\", \"==\", \"waiting\")"))
        assertTrue(matchmakingTs.contains(".where(\"mode\", \"==\", wireMode)"))
        assertTrue(indexText.contains("\"fieldPath\": \"status\""))
        assertTrue(indexText.contains("\"fieldPath\": \"mode\""))
        assertTrue(indexText.contains("\"fieldPath\": \"memberUids\""))
        assertTrue(firebaseText.contains("\"indexes\": \"firestore.indexes.json\""))
    }

    @Test
    fun `best-of-3 round 1 timeout awards round 1 and resets round 2 and round 3 timers to 300 seconds`() {
        assertEquals(300f, BattleEngine.ROUND_DURATION_SEC, 0.001f)
        val engine = BattleEngine()
        val p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels())
        val p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.TIGER), AnimalUpgradeLevels())

        // Round 1 timeout: P1 leads in HP -> awards Round 1 (1-0) and resets Round 2 timer to 300s
        var state = engine.createInitialBattle(
            mode = GameMode.ONLINE_RANKED,
            stage = ArenaStage.SAVANNA,
            p1Name = "LionP1",
            p1Stats = p1Stats,
            p2Name = "TigerP2",
            p2Stats = p2Stats,
            requireOnlineSync = false,
            skipSplash = true
        ).copy(
            phase = BattlePhase.FIGHTING,
            roundNumber = 1,
            p1RoundWins = 0,
            p2RoundWins = 0,
            roundTimerSec = 0.01f
        ).let { s ->
            s.copy(p2 = s.p2.copy(hp = (s.p2.maxHp * 0.5f).toInt()))
        }

        state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals("TIME OVER!", state.phaseBannerText)
        assertEquals(1, state.p1RoundWins)
        assertEquals(0, state.p2RoundWins)

        // Advance past ROUND_KO (1.9s) into Round 2 intro -> timer resets to full 300s
        repeat(120) {
            if (state.roundNumber == 2) return@repeat
            state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        }
        assertEquals(2, state.roundNumber)
        assertEquals(BattlePhase.ROUND_INTRO, state.phase)
        assertEquals(300f, state.roundTimerSec, 0.001f)

        // Round 2 timeout with P2 higher HP% -> ties 1-1 and resets Round 3 timer to 300s
        state = state.copy(
            phase = BattlePhase.FIGHTING,
            roundTimerSec = 0.01f,
            p1 = state.p1.copy(hp = (state.p1.maxHp * 0.4f).toInt()),
            p2 = state.p2.copy(hp = state.p2.maxHp)
        )
        state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        assertEquals(BattlePhase.ROUND_KO, state.phase)
        assertEquals(1, state.p1RoundWins)
        assertEquals(1, state.p2RoundWins)

        repeat(120) {
            if (state.roundNumber == 3) return@repeat
            state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        }
        assertEquals(3, state.roundNumber)
        assertEquals(BattlePhase.ROUND_INTRO, state.phase)
        assertEquals(300f, state.roundTimerSec, 0.001f)

        // Round 3 timeout -> transitions to MATCH_OVER with roundTimerSec <= 0f
        state = state.copy(
            phase = BattlePhase.FIGHTING,
            roundTimerSec = 0.01f,
            p1 = state.p1.copy(hp = state.p1.maxHp),
            p2 = state.p2.copy(hp = (state.p2.maxHp * 0.3f).toInt())
        )
        repeat(140) {
            if (state.phase == BattlePhase.MATCH_OVER) return@repeat
            state = engine.step(state, 0.02f, com.example.battle.BattleInputState(), com.example.battle.BattleInputState())
        }
        assertEquals(BattlePhase.MATCH_OVER, state.phase)
        assertEquals(2, state.p1RoundWins)
        assertEquals(1, state.p2RoundWins)
        assertTrue(state.roundTimerSec <= 0f)
    }

    @Test
    fun `firestore rules enforce R2 server-authoritative locks on matches and profiles`() {
        val rulesText = resolveWorkspaceFile("firestore.rules").readText()
        assertTrue(rulesText.contains("match /matches/{matchId}"))
        assertTrue(rulesText.contains("allow create: if false"))
        assertTrue(rulesText.contains("canUpdateActiveSlotAsP1"))
        assertTrue(rulesText.contains("canUpdateActiveSlotAsP2"))
        assertTrue(rulesText.contains("match /users/{userId}"))
        assertTrue(rulesText.contains("match /leaderboard/{userId}"))
        assertTrue(rulesText.contains("match /invites/{inviteId}"))
    }
}
