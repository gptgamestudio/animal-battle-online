package com.example

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBarItem
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.example.model.AiDifficulty
import com.example.model.AnimalCatalog
import com.example.model.AnimalId
import com.example.model.AnimalUpgradeLevels
import com.example.model.ArenaStage
import com.example.model.FighterComputedStats
import com.example.model.GameMode
import com.example.model.OnlineMatch
import com.example.model.UserProfile
import com.example.ui.AuthScreen
import com.example.ui.FighterSelectScreen
import com.example.ui.HomeHubScreen
import com.example.ui.WinnerWaitingNextOpponentScreen
import com.example.ui.arena.BattleScreen
import com.example.ui.theme.AnimalBattleTheme
import com.example.viewmodel.BattleViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Animal Battle Online", appName)
    }

    @Test
    fun `auth screen renders Google Sign-In button and title`() {
        composeTestRule.setContent {
            AnimalBattleTheme {
                AuthScreen(onAuthSuccess = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("ANIMAL BATTLE").assertIsDisplayed()
        composeTestRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
    }

    @Test
    fun `home hub renders all 5 1v1 game modes`() {
        val profile = UserProfile(
            userId = "test_uid",
            displayName = "TestChamp",
            coins = 450L,
            level = 3L,
            rankPoints = 1120L,
            selectedAnimal = AnimalId.LION.name
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = profile,
                    incomingInvites = emptyList(),
                    onStartMode = {},
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        listOf(
            "mode_vs_ai",
            "mode_online_ranked",
            "mode_online_casual",
            "mode_private_room",
            "mode_training"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag("home_hub_list").performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
    fun `home hub on narrow 320dp screen shows real Lion portrait, horizontal badges, and scrolls cleanly above bottom nav`() {
        val profile = UserProfile(
            userId = "test_uid",
            displayName = "SuperChampionshipPlayerName",
            coins = 999999L,
            level = 24L,
            rankPoints = 1850L,
            wins = 42L,
            losses = 11L,
            selectedAnimal = AnimalId.LION.name
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                androidx.compose.material3.Scaffold(
                    bottomBar = {
                        androidx.compose.foundation.layout.Column(
                            modifier = androidx.compose.ui.Modifier
                                .testTag("home_bottom_nav_container")
                        ) {
                            androidx.compose.material3.NavigationBar {
                                NavigationBarItem(
                                    selected = true,
                                    onClick = {},
                                    icon = {},
                                    label = { androidx.compose.material3.Text("Hub") }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = {},
                                    label = { androidx.compose.material3.Text("Fighters") }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = {},
                                    label = { androidx.compose.material3.Text("Online") }
                                )
                                NavigationBarItem(
                                    selected = false,
                                    onClick = {},
                                    icon = {},
                                    label = { androidx.compose.material3.Text("Ranks") }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    HomeHubScreen(
                        profile = profile,
                        incomingInvites = emptyList(),
                        onStartMode = {},
                        onOpenRoster = {},
                        onRespondInvite = { _, _ -> },
                        modifier = androidx.compose.ui.Modifier.padding(innerPadding)
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Profile card & currency pill do not overflow or clip outside card
        val profileCardBounds = composeTestRule.onNodeWithTag("home_profile_card").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val coinBounds = composeTestRule.onNodeWithTag("home_currency_pill").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Currency pill must stay inside profile card right edge", coinBounds.right <= profileCardBounds.right + 1f)
        assertTrue("Currency pill must stay wide enough for text", coinBounds.width > coinBounds.height)

        // 2. Lion active fighter card displays real existing Lion sprite portrait image inside card bounds
        val fighterCardBounds = composeTestRule.onNodeWithTag("active_fighter_card").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val portraitBounds = composeTestRule.onNodeWithTag("active_fighter_portrait", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        composeTestRule.onNodeWithTag("active_fighter_sprite_image", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("Portrait must stay inside active fighter card", portraitBounds.right <= fighterCardBounds.right + 1f)
        assertTrue("Portrait must stay inside active fighter bottom", portraitBounds.bottom <= fighterCardBounds.bottom + 1f)

        // 3. Every game-mode badge renders horizontally (width > height, never stacked vertically)
        val modes = listOf(
            "mode_vs_ai",
            "mode_online_ranked",
            "mode_online_casual",
            "mode_private_room",
            "mode_training"
        )
        modes.forEach { tag ->
            composeTestRule.onNodeWithTag("home_hub_list").performScrollToNode(hasTestTag(tag))
            composeTestRule.waitForIdle()
            val cardBounds = composeTestRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val titleBounds = composeTestRule.onNodeWithTag("${tag}_title", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val badgeNode = composeTestRule.onNodeWithTag("${tag}_badge", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val badgeBounds = badgeNode.boundsInRoot
            val textLayouts = mutableListOf<TextLayoutResult>()
            val gotLayout = badgeNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(textLayouts) == true
            assertTrue("$tag badge text layout result should be available", gotLayout && textLayouts.isNotEmpty())
            val layout = textLayouts.first()
            assertEquals("$tag badge must render on a single horizontal line", 1, layout.lineCount)
            assertTrue(
                "$tag badge must receive generous horizontal width on 320dp (maxWidth=${layout.layoutInput.constraints.maxWidth})",
                layout.layoutInput.constraints.maxWidth >= 150
            )
            assertTrue(
                "$tag badge (top=${badgeBounds.top}) should sit cleanly below title (bottom=${titleBounds.bottom}) on 320dp",
                badgeBounds.top >= titleBounds.bottom - 1f
            )
            assertTrue("$tag badge must stay within card bounds", badgeBounds.left >= cardBounds.left && badgeBounds.right <= cardBounds.right + 1f)
        }

        // 4. Last game-mode card scrolls completely above fixed bottom navigation bar
        val bottomNavBounds = composeTestRule.onNodeWithTag("home_bottom_nav_container").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        composeTestRule.onNodeWithTag("home_hub_list").performScrollToNode(hasTestTag("mode_training"))
        composeTestRule.waitForIdle()
        val trainingBounds = composeTestRule.onNodeWithTag("mode_training").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Last card (bottom=${trainingBounds.bottom}) must clear bottom nav (top=${bottomNavBounds.top})",
            trainingBounds.bottom <= bottomNavBounds.top + 1f
        )
    }

    @Test
    fun `home hub falls back to procedural portrait canvas for non-sprite fighter`() {
        val profile = UserProfile(
            userId = "test_uid",
            displayName = "TigerFan",
            selectedAnimal = AnimalId.TIGER.name
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = profile,
                    incomingInvites = emptyList(),
                    onStartMode = {},
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("active_fighter_portrait", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("active_fighter_sprite_image", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w480dp-h800dp-mdpi")
    fun `home hub on wide 480dp screen places game mode badges horizontally beside titles without clipping`() {
        val profile = UserProfile(
            userId = "test_uid",
            displayName = "WideArenaPlayer",
            coins = 1200L,
            level = 10L,
            rankPoints = 1500L,
            selectedAnimal = AnimalId.LION.name
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                HomeHubScreen(
                    profile = profile,
                    incomingInvites = emptyList(),
                    onStartMode = {},
                    onOpenRoster = {},
                    onRespondInvite = { _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        listOf(
            "mode_vs_ai",
            "mode_online_ranked",
            "mode_online_casual",
            "mode_private_room",
            "mode_training"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag("home_hub_list").performScrollToNode(hasTestTag(tag))
            composeTestRule.waitForIdle()
            val cardBounds = composeTestRule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val titleBounds = composeTestRule.onNodeWithTag("${tag}_title", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val badgeNode = composeTestRule.onNodeWithTag("${tag}_badge", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val badgeBounds = badgeNode.boundsInRoot
            val textLayouts = mutableListOf<TextLayoutResult>()
            val gotLayout = badgeNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(textLayouts) == true
            assertTrue("$tag badge text layout result should be available", gotLayout && textLayouts.isNotEmpty())
            assertEquals("$tag badge must render on a single horizontal line", 1, textLayouts.first().lineCount)
            assertTrue(
                "$tag badge (left=${badgeBounds.left}) must sit to the right of title (right=${titleBounds.right})",
                badgeBounds.left >= titleBounds.right - 1f
            )
            assertTrue("$tag badge must stay within card right edge", badgeBounds.right <= cardBounds.right + 1f)
        }
    }

    @Test
    fun `fighter select screen displays roster and fighting launch buttons`() {
        val profile = UserProfile(userId = "test_uid", displayName = "TestChamp")
        composeTestRule.setContent {
            AnimalBattleTheme {
                FighterSelectScreen(
                    profile = profile,
                    inspectedAnimal = AnimalId.LION,
                    selectedStage = ArenaStage.SAVANNA,
                    selectedDifficulty = AiDifficulty.NORMAL,
                    onInspectAnimal = {},
                    onSelectFighter = {},
                    onUnlockFighter = {},
                    onUpgradeStat = { _, _ -> },
                    onSelectStage = {},
                    onSelectDifficulty = {},
                    onStartAiBattle = {},
                    onStartTraining = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fighter_card_LION").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fighter_card_TIGER").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fighter_select_list").performScrollToNode(hasTestTag("fight_ai_button"))
        composeTestRule.onNodeWithTag("fight_ai_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("start_training_button").assertIsDisplayed()
    }

    @Test
    fun `battle screen renders top HUD with 5-00 timer, bottom center Super meter, left joystick, and exact cross A B C D circles`() {
        val vm = BattleViewModel()
        vm.startOfflineBattle(
            mode = GameMode.VS_AI,
            stage = ArenaStage.VOLCANO,
            p1Name = "LionKing",
            p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels()),
            p2Name = "RhinoAI",
            p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.RHINOCEROS), AnimalUpgradeLevels()),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                BattleScreen(
                    battleViewModel = vm,
                    onRematch = {},
                    onExitBattle = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Upper HP bars & 5:00 countdown
        composeTestRule.onNodeWithTag("p1_health_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("p2_health_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("match_timer_text").assertIsDisplayed().assertTextEquals("5:00")

        // Left joystick & bottom center Super Power meter
        composeTestRule.onNodeWithTag("movement_joystick").assertIsDisplayed()
        composeTestRule.onNodeWithTag("super_power_meter").assertIsDisplayed()
        composeTestRule.onNodeWithTag("super_power_percent_text").assertTextEquals("0%")

        // Verify all 4 circular buttons in exact CROSS formation: C above, A left, B right, D below
        val nodeC = composeTestRule.onNodeWithTag("btn_action_c").assertIsDisplayed()
        val nodeA = composeTestRule.onNodeWithTag("btn_action_a").assertIsDisplayed()
        val nodeB = composeTestRule.onNodeWithTag("btn_action_b").assertIsDisplayed()
        val nodeD = composeTestRule.onNodeWithTag("btn_action_d").assertIsDisplayed()

        val boundsC = nodeC.fetchSemanticsNode().boundsInRoot
        val boundsA = nodeA.fetchSemanticsNode().boundsInRoot
        val boundsB = nodeB.fetchSemanticsNode().boundsInRoot
        val boundsD = nodeD.fetchSemanticsNode().boundsInRoot

        // Equal circular width == height across all 4
        assertEquals(boundsC.width, boundsC.height, 1.5f)
        assertEquals(boundsC.width, boundsA.width, 1.5f)
        assertEquals(boundsC.width, boundsB.width, 1.5f)
        assertEquals(boundsC.width, boundsD.width, 1.5f)

        // Exact Cross Geometry:
        // C centered above D; A and B horizontally aligned in middle at equal distance from center
        assertEquals(boundsC.center.x, boundsD.center.x, 2f)
        assertEquals(boundsA.center.y, boundsB.center.y, 2f)
        assertTrue(boundsC.center.y < boundsA.center.y)
        assertTrue(boundsD.center.y > boundsA.center.y)
        assertTrue(boundsA.center.x < boundsC.center.x)
        assertTrue(boundsB.center.x > boundsC.center.x)
        val leftDist = boundsC.center.x - boundsA.center.x
        val rightDist = boundsB.center.x - boundsC.center.x
        assertTrue(abs(leftDist - rightDist) <= 2f)

        // Ensure no overlaps between any pair of circular buttons
        assertTrue(!boundsC.overlaps(boundsA))
        assertTrue(!boundsC.overlaps(boundsB))
        assertTrue(!boundsD.overlaps(boundsA))
        assertTrue(!boundsD.overlaps(boundsB))
        assertTrue(!boundsA.overlaps(boundsB))

        // Phase 2B: Verify arena viewport stays strictly above controls with zero overlap
        val arenaBounds = composeTestRule.onNodeWithTag("battle_arena_viewport").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val joystickBounds = composeTestRule.onNodeWithTag("movement_joystick").fetchSemanticsNode().boundsInRoot
        val crossBounds = composeTestRule.onNodeWithTag("action_buttons_cross").fetchSemanticsNode().boundsInRoot
        assertTrue(arenaBounds.bottom <= joystickBounds.top + 1f)
        assertTrue(arenaBounds.bottom <= crossBounds.top + 1f)

        vm.stopBattle()
    }

    @Test
    fun `joystick drag, individual buttons, multitouch A plus B, and NEED 50 SUPER notice work in Training Mode`() {
        var fakeClock = 100L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.SAVANNA,
            p1Name = "Panther",
            p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.BLACK_PANTHER), AnimalUpgradeLevels()),
            p2Name = "Dummy",
            p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.ELEPHANT), AnimalUpgradeLevels()),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                BattleScreen(
                    battleViewModel = vm,
                    onRematch = {},
                    onExitBattle = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("match_timer_text").assertTextEquals("∞")

        // Drag virtual joystick to the right, then release
        composeTestRule.onNodeWithTag("movement_joystick").performTouchInput {
            down(center)
            moveTo(center + Offset(width * 0.4f, 0f))
        }
        composeTestRule.waitForIdle()
        assertTrue(vm.joystickVector.value.first > 0.3f)
        composeTestRule.onNodeWithTag("movement_joystick").performTouchInput { up() }
        composeTestRule.waitForIdle()
        assertEquals(0f, vm.joystickVector.value.first, 0.01f)

        // Tap A+B together with two distinct pointers while at 0% -> shows NEED 50% SUPER banner
        composeTestRule.onNodeWithTag("btn_action_a").performTouchInput { down(pointerId = 0, center) }
        fakeClock = 150L
        composeTestRule.onNodeWithTag("btn_action_b").performTouchInput { down(pointerId = 1, center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("super_insufficient_notice").assertIsDisplayed()
        composeTestRule.onNodeWithText("NEED 50% SUPER").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_action_a").performTouchInput { up(pointerId = 0) }
        composeTestRule.onNodeWithTag("btn_action_b").performTouchInput { up(pointerId = 1) }

        // Charge Super Power to 50% -> displays A+B READY! indicator
        vm.setDebugSuperMeterForTesting(50)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("super_power_percent_text").assertTextEquals("50%")
        composeTestRule.onNodeWithText("A+B READY!").assertIsDisplayed()

        // Press C (Punch) and D (Dodge) individually
        composeTestRule.onNodeWithTag("btn_action_c").performTouchInput { down(center); up() }
        composeTestRule.onNodeWithTag("btn_action_d").performTouchInput { down(center); up() }
        composeTestRule.waitForIdle()

        vm.stopBattle()
    }

    @Test
    fun `online battle shows WAITING FOR PLAYERS, synchronized 1 to 5 then FIGHT countdown`() {
        val vm = BattleViewModel()
        val match = OnlineMatch(
            id = "online_countdown_match",
            mode = "casual",
            stage = "SAVANNA",
            player1Uid = "p1_uid",
            player1Name = "Alice",
            player1Animal = "LION",
            player2Uid = "p2_uid",
            player2Name = "Bob",
            player2Animal = "WOLF",
            memberUids = listOf("p1_uid", "p2_uid"),
            status = "active"
        )
        vm.startOnlineBattle(match, "p1_uid", onMatchFinished = {})

        composeTestRule.setContent {
            AnimalBattleTheme {
                BattleScreen(
                    battleViewModel = vm,
                    onRematch = {},
                    onExitBattle = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("countdown_banner_text").assertTextEquals("WAITING FOR PLAYERS")

        vm.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 200L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("countdown_banner_text").assertTextEquals("1")

        vm.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 2300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("countdown_banner_text").assertTextEquals("3")

        vm.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 4200L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("countdown_banner_text").assertTextEquals("5")

        vm.syncOnlineCountdownForTesting(bothReady = true, elapsedSinceStartMs = 5100L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("countdown_banner_text").assertTextEquals("FIGHT!")

        vm.stopBattle()
    }

    @Test
    fun `winner waiting next opponent screen renders streak and cancel search returns home`() {
        var cancelClicked = false
        val queued = OnlineMatch(
            id = "next_match_99",
            mode = "ranked",
            stage = "VOLCANO",
            player1Uid = "winner_uid",
            player1Name = "Alice",
            player1Animal = "LION",
            status = "waiting"
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                WinnerWaitingNextOpponentScreen(
                    streakWins = 2,
                    defeatedOpponentName = "Bob",
                    mode = GameMode.ONLINE_RANKED,
                    waitingMatch = queued,
                    onCancelAndReturnHub = { cancelClicked = true }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("winner_waiting_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("VICTORY • WIN STREAK: 2").assertIsDisplayed()
        composeTestRule.onNodeWithText("CHAMPION STANDING BY").assertIsDisplayed()
        composeTestRule.onNodeWithTag("winner_queue_status_text").assertTextEquals("Queue Active • Online 1v1 Ranked • Stage: VOLCANO")
        composeTestRule.onNodeWithTag("winner_cancel_search_button").performClick()
        assertTrue(cancelClicked)
    }

    @Test
    fun `lion and elephant sprite battle screen renders cleanly and handles Forward plus C and Forward plus B skills`() {
        var fakeClock = 500L
        val vm = BattleViewModel(clockMs = { fakeClock })
        vm.startOfflineBattle(
            mode = GameMode.TRAINING,
            stage = ArenaStage.ISLAND,
            p1Name = "LionKing",
            p1Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.LION), AnimalUpgradeLevels()),
            p2Name = "ElephantDummy",
            p2Stats = FighterComputedStats(AnimalCatalog.byId(AnimalId.ELEPHANT), AnimalUpgradeLevels()),
            aiDifficulty = AiDifficulty.NORMAL,
            onMatchFinished = {}
        )
        composeTestRule.setContent {
            AnimalBattleTheme {
                BattleScreen(
                    battleViewModel = vm,
                    onRematch = {},
                    onExitBattle = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("battle_arena_viewport").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_action_c").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_action_b").assertIsDisplayed()

        fun pumpUntil(timeoutMs: Long, predicate: () -> Boolean) {
            val deadlineNs = System.nanoTime() + timeoutMs * 1_000_000L
            while (!predicate()) {
                if (System.nanoTime() >= deadlineNs) {
                    val cur = vm.battleState.value
                    throw AssertionError("Timed out after ${timeoutMs}ms (phase=${cur?.phase}, p1Action=${cur?.p1?.action}, timer=${cur?.phaseTimerSec})")
                }
                Thread.sleep(18L)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(20L, java.util.concurrent.TimeUnit.MILLISECONDS)
                composeTestRule.waitForIdle()
            }
        }

        // Wait for ROUND_INTRO (1.2s) to transition into FIGHTING so combat inputs are unlocked
        pumpUntil(4000L) {
            vm.battleState.value?.phase == com.example.battle.BattlePhase.FIGHTING
        }

        // Hold Forward actively and press C -> Royal Roar (SKILL_1)
        vm.onJoystickChanged(0.75f, 0f)
        composeTestRule.onNodeWithTag("btn_action_c").performTouchInput { down(center); up() }
        pumpUntil(2000L) {
            vm.battleState.value?.p1?.action == com.example.battle.FighterActionState.SKILL_1
        }
        assertEquals(com.example.battle.FighterActionState.SKILL_1, vm.battleState.value?.p1?.action)

        // Wait for SKILL_1 recovery to finish while Forward remains actively held, then press B -> Lion Pounce (SKILL_2)
        pumpUntil(2000L) {
            vm.battleState.value?.p1?.action != com.example.battle.FighterActionState.SKILL_1
        }
        fakeClock = 1200L
        assertEquals(0.75f, vm.joystickVector.value.first, 0.01f)
        composeTestRule.onNodeWithTag("btn_action_b").performTouchInput { down(center); up() }
        pumpUntil(2000L) {
            vm.battleState.value?.p1?.action == com.example.battle.FighterActionState.SKILL_2
        }
        assertEquals(com.example.battle.FighterActionState.SKILL_2, vm.battleState.value?.p1?.action)

        vm.stopBattle()
    }

    @Test
    fun `fighter select screen displays Lion and Elephant Skill 1 and Skill 2 moves while preserving non-prototype layout`() {
        val profile = UserProfile(userId = "test_uid", displayName = "TestChamp")
        composeTestRule.setContent {
            AnimalBattleTheme {
                FighterSelectScreen(
                    profile = profile,
                    inspectedAnimal = AnimalId.ELEPHANT,
                    selectedStage = ArenaStage.ISLAND,
                    selectedDifficulty = AiDifficulty.NORMAL,
                    onInspectAnimal = {},
                    onSelectFighter = {},
                    onUnlockFighter = {},
                    onUpgradeStat = { _, _ -> },
                    onSelectStage = {},
                    onSelectDifficulty = {},
                    onStartAiBattle = {},
                    onStartTraining = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fighter_basics_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fighter_skill1_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fighter_skill2_text").assertIsDisplayed()
        composeTestRule.onNodeWithText("Skill 1 (Fwd+C): Earth Stomp").assertIsDisplayed()
        composeTestRule.onNodeWithText("Skill 2 (Fwd+B): Titan Charge").assertIsDisplayed()
    }
}
