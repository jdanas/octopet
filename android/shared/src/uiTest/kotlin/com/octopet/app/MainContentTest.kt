@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.octopet.app.data.AppState
import com.octopet.app.data.BadgesState
import com.octopet.app.data.Badge
import com.octopet.app.data.BadgeIcon
import com.octopet.app.data.Celebration
import com.octopet.app.data.CommitKind
import com.octopet.app.data.CommitScore
import com.octopet.app.data.DataFreshness
import com.octopet.app.data.Goal
import com.octopet.app.data.GoalKind
import com.octopet.app.data.DemoData
import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStage
import com.octopet.app.data.PetStore
import com.octopet.app.data.ScoredCommit
import com.octopet.app.data.Seen
import com.octopet.app.data.Snapshot
import com.octopet.app.data.Stats
import com.octopet.app.data.XpGain
import com.octopet.app.data.XpLedger
import com.octopet.app.data.XpProgress
import com.octopet.app.data.today
import com.octopet.app.ui.creature.PetAnimator
import com.octopet.app.ui.screens.OnboardingScreen
import com.octopet.app.ui.screens.HatchScreen
import com.octopet.app.ui.screens.PICTURE_WIDTH
import com.octopet.app.ui.theme.OctopetTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.job
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MainContentTest {

    @Test
    fun everyTabOpens() = runComposeUiTest {
        // The pet animates forever, so the test must not wait for the screen to go idle.
        mainClock.autoAdvance = false
        val badge = Badge("century", "Century Club", "100 contributions", BadgeIcon.TROPHY, earned = true)
        val state = UiState(onboarded = true, user = DemoData.user, badges = BadgesState.Loaded(listOf(badge)))
        setContent {
            OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
        }

        fun open(tab: String, expected: String) {
            onNodeWithText(tab).performClick()
            mainClock.advanceTimeBy(500)
            onNodeWithText(expected).assertIsDisplayed()
        }

        onNodeWithText("Hey, Riley").assertIsDisplayed()
        open("Goals", "Your targets")
        open("Badges", "Century Club")
        open("Profile", "@demo")
    }

    @Test
    fun theDemoOpensFromSignInAndLeadsBackToIt() = runComposeUiTest {
        mainClock.autoAdvance = false
        var state by mutableStateOf(UiState())
        setContent {
            OctopetTheme {
                if (state.onboarded) MainContent(state, onRetryBadges = {}, onSignOut = { state = UiState(introSeen = true) })
                else OnboardingScreen(state, onStartOAuth = {}, onStartDemo = { state = demoState() })
            }
        }
        fun tap(label: String) {
            mainClock.advanceTimeBy(500)
            onNodeWithText(label).performClick()
            mainClock.advanceTimeBy(500)
        }

        tap("Skip intro")
        tap("Try the demo")
        onNodeWithText("Hey, Riley").assertIsDisplayed()
        tap("Connect GitHub")
        onNodeWithText("Try the demo").assertIsDisplayed()
    }

    @Test
    fun thePetAnswersATap() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            OctopetTheme { MainContent(UiState(onboarded = true, user = DemoData.user), onRetryBadges = {}, onSignOut = {}) }
        }

        // AppState starts as an egg.
        onNodeWithContentDescription("Your egg").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Something moved in there!", substring = true).assertIsDisplayed()
    }

    @Test
    fun aCommitExplainsItsXp() = runComposeUiTest {
        mainClock.autoAdvance = false
        val score = CommitScore(CommitKind.FIX, lines = 40)
        val xp = XpProgress(140, listOf(ScoredCommit("abc", "fix: egg", "pet", score, score.xp, "2h")))
        setContent {
            OctopetTheme { MainContent(UiState(onboarded = true, user = DemoData.user, xp = xp), onRetryBadges = {}, onSignOut = {}) }
        }

        // performScrollTo() rejects autoAdvance = false on Android, so drag smoothly without flinging.
        mainClock.advanceTimeBy(500)
        onRoot().performTouchInput {
            val startY = bottom * 0.72f
            val endY = bottom * 0.35f
            down(Offset(centerX, startY))
            for (i in 1..10) {
                moveTo(Offset(centerX, startY + (endY - startY) * i / 10f))
                advanceEventTime(20)
            }
            advanceEventTime(200)
            up()
        }
        mainClock.advanceTimeBy(500)
        onNodeWithText("Level 2").assertIsDisplayed()
        onNodeWithText("fix: egg").assertIsDisplayed().performClick()
        mainClock.advanceTimeBy(1000)
        onNodeWithText("10 for the commit + 15 for a fix + 15 for its size (40 lines)").assertExists()
    }

    @Test
    fun theEggHatchesUnderTheFingerAndLeadsToTheCard() = runComposeUiTest {
        mainClock.autoAdvance = false
        var state by mutableStateOf(
            UiState(
                onboarded = true,
                user = DemoData.user,
                appState = AppState(stage = PetStage.SPROUT, petContributions = 12),
                celebration = Celebration(3, emptyList(), hatched = true),
            ),
        )
        setContent {
            OctopetTheme {
                MainContent(state, onRetryBadges = {}, onSignOut = {}, onHatchingShown = { state = state.copy(celebration = null) })
            }
        }

        mainClock.advanceTimeBy(500)
        repeat(PetAnimator.CRACKS_TO_HATCH) {
            onNodeWithContentDescription("Your egg").performClick()
            mainClock.advanceTimeBy(300)
        }
        mainClock.advanceTimeBy(3000)
        onNodeWithText("It hatched!").assertIsDisplayed()
        onNodeWithText("Meet your Moss octopet, one of 8 colors.").assertIsDisplayed()

        onNodeWithText("See its pet card").performClick()
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Moss octopet").assertIsDisplayed()
        onNodeWithContentDescription("Close").performClick()
        mainClock.advanceTimeBy(1000)
        onNodeWithText("Hey, Riley").assertIsDisplayed()
    }

    @Test
    fun hatchingFitsALandscapeScreen() = runComposeUiTest {
        mainClock.autoAdvance = false
        val state = AppState(stage = PetStage.SPROUT)
        setContent {
            OctopetTheme { Box(Modifier.size(640.dp, 320.dp)) { HatchScreen(state, onShowCard = {}, onDone = {}) } }
        }
        mainClock.advanceTimeBy(14_000)
        onNodeWithText("It hatched!").assertIsDisplayed()
        val bottom = onNodeWithText("Go to Home").getUnclippedBoundsInRoot().bottom
        assertTrue(bottom <= 320.dp, "ends at $bottom")
    }

    @Test
    fun theEggOpensWithoutBeingTouched() = runComposeUiTest {
        mainClock.autoAdvance = false
        val state = UiState(
            onboarded = true,
            user = DemoData.user,
            appState = AppState(stage = PetStage.SPROUT),
            celebration = Celebration(3, emptyList(), hatched = true),
        )
        setContent {
            OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
        }
        mainClock.advanceTimeBy(14_000)
        onNodeWithText("It hatched!").assertIsDisplayed()
    }

    @Test
    fun theCardIsSharedAsAPicture() = runComposeUiTest {
        mainClock.autoAdvance = false
        val shared = mutableListOf<ImageBitmap>()
        val state = UiState(onboarded = true, user = DemoData.user, appState = AppState(stage = PetStage.HATCHLING, petContributions = 84))
        setContent {
            OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}, sharer = { shared += it }) }
        }

        onNodeWithText("Pet card").performClick()
        mainClock.advanceTimeBy(1000)
        onNodeWithText("raised by @demo").assertIsDisplayed()
        // The test clock doesn't draw. There is no picture until the screen has really drawn a frame, so keep asking.
        waitUntil(timeoutMillis = 10_000) {
            onNodeWithText("Share").performClick()
            mainClock.advanceTimeBy(100)
            shared.isNotEmpty()
        }
        val picture = shared.first().readable()
        assertTrue(picture.width == PICTURE_WIDTH && picture.height > picture.width, "${picture.width} x ${picture.height}")
        // Not blank: the top is the pet's belly color, and the pet itself is in the middle.
        val pixels = picture.toPixelMap()
        assertEquals(1f, pixels[0, 0].alpha)
        assertNotEquals(pixels[0, picture.height / 2], pixels[picture.width / 2, picture.height / 2])
    }

    @Test
    fun signOutDialogLinksToGitHubAccessWithoutSigningOut() = runComposeUiTest {
        mainClock.autoAdvance = false
        val opened = mutableListOf<String>()
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        var signOuts = 0
        setContent {
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                OctopetTheme {
                    MainContent(
                        UiState(onboarded = true, user = DemoData.user),
                        onRetryBadges = {},
                        onSignOut = { signOuts++ },
                    )
                }
            }
        }

        onNodeWithText("Profile").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithContentDescription("Sign out").performClick()
        mainClock.advanceTimeBy(500)

        onNodeWithText("Sign out?").assertIsDisplayed()
        onNodeWithText(
            "Octopet stays connected to your GitHub account until you remove it there.",
        ).assertIsDisplayed()

        onNodeWithText("Manage on GitHub").assertIsDisplayed().performClick()
        mainClock.advanceTimeBy(500)
        assertEquals(
            listOf("https://github.com/settings/connections/applications/Ov23liaP6lM1pGCnQl17"),
            opened,
        )
        assertEquals(0, signOuts)

        onNodeWithText("Sign out").performClick()
        mainClock.advanceTimeBy(500)
        assertEquals(1, signOuts)
    }

    @Test
    fun onboardingCopyCodeButtonIsFullyDisplayedAt360x640() = runComposeUiTest {
        mainClock.autoAdvance = false
        val state = UiState(
            onboarded = false,
            oauthStep = OAuthStep.AWAITING_AUTH,
            userCode = "ABCD-1234",
            verificationUri = "https://github.com/login/device",
        )
        setContent {
            OctopetTheme {
                Box(Modifier.testTag("viewport").size(width = 360.dp, height = 640.dp)) {
                    OnboardingScreen(uiState = state, onStartOAuth = {})
                }
            }
        }

        mainClock.advanceTimeBy(500)
        onNodeWithText("Skip intro").performClick()
        mainClock.advanceTimeBy(500)

        val viewport = onNodeWithTag("viewport").getUnclippedBoundsInRoot()
        val button = onNodeWithText("Copy code and open GitHub ↗")
        button.assertIsDisplayed()
        val buttonBounds = button.getUnclippedBoundsInRoot()
        val buttonHeight = buttonBounds.bottom - buttonBounds.top
        assertTrue(
            buttonBounds.top >= viewport.top && buttonBounds.bottom <= viewport.bottom,
            "Expected button $buttonBounds to fit inside viewport $viewport",
        )
        assertTrue(
            buttonHeight >= 48.dp,
            "Expected full button height (>= 48.dp), got $buttonHeight ($buttonBounds in $viewport)",
        )
    }

    @Test
    fun activityCardShowsCheckingGitHubWhileSnapshotRefreshes() = runComposeUiTest {
        mainClock.autoAdvance = false
        val state = UiState(
            onboarded = true,
            user = DemoData.user,
            freshness = DataFreshness.Cached(LocalDate(2026, 12, 25), offline = false),
            activity = emptyList(),
        )
        setContent {
            OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
        }

        mainClock.advanceTimeBy(500)
        onNodeWithText("Checking GitHub…").assertExists()
        onNodeWithText("Nothing here yet", substring = true).assertDoesNotExist()
    }

    @Test
    fun savedPetOpensOfflineWithMessageWhenNetworkFails() = runComposeUiTest {
        mainClock.autoAdvance = false
        val savedDate = LocalDate(2026, 12, 25)
        val snap = Snapshot(
            username = "octo",
            displayName = "Riley Chen",
            joinedAt = "Mar 2023",
            stats = Stats(
                totalContributions = 180,
                currentStreak = 12,
                longestStreak = 24,
                thisWeek = 14,
                thisMonth = 52,
                commits = 150,
                prs = 18,
                issues = 12,
                prsThisMonth = 3,
                issuesThisMonth = 2,
                reviewsThisMonth = 5,
            ),
            todayCount = 4,
            petContributions = 84,
            grid = List(20) { List(7) { 2 } },
            savedOn = savedDate,
        )
        val offlineStore = object : PetStore {
            override suspend fun token() = "octopet_test_token_offline"
            override suspend fun petProfile(username: String) = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L)
            override suspend fun saveCredentials(username: String, token: String) {}
            override suspend fun saveAccount(accountId: Long, username: String) {}
            override suspend fun savePetProfile(username: String, profile: PetProfile) {}
            override suspend fun goals(username: String) = null
            override suspend fun saveGoals(username: String, goals: List<Goal>) {}
            override suspend fun xpLedger(username: String) = null
            override suspend fun saveXpLedger(username: String, ledger: XpLedger) {}
            override suspend fun seen(username: String) = null
            override suspend fun saveSeen(username: String, seen: Seen) {}
            override suspend fun snapshot() = snap
            override suspend fun saveSnapshot(snapshot: Snapshot) {}
            override suspend fun signOut() {}
        }
        val failingHttp = HttpClient(MockEngine { throw IllegalStateException("Offline") })
        val vm = MainViewModel(offlineStore, failingHttp, currentDate = { LocalDate(2026, 12, 27) })
        try {
            setContent {
                OctopetTheme { OctopetApp(vm) }
            }
            waitUntil(timeoutMillis = 10_000) {
                mainClock.advanceTimeBy(100)
                onAllNodesWithText("Couldn't reach GitHub. Showing your pet from 25 Dec.").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("Hey, Riley").assertIsDisplayed()
            onNodeWithContentDescription("Your octopet").assertIsDisplayed()
            onNodeWithText("Couldn't reach GitHub. Showing your pet from 25 Dec.").assertIsDisplayed()
            onNodeWithText("Could not fetch data").assertDoesNotExist()
            onNodeWithText("Nothing here yet", substring = true).assertDoesNotExist()
        } finally {
            vm.viewModelScope.coroutineContext.job.cancel()
        }
    }

    @Test
    fun growingShowsOldStageWhileEatingThenNewStageAndDoesNotRepeat() = runComposeUiTest {
        mainClock.autoAdvance = false
        val signup = today()
        val growthStore = object : PetStore {
            var savedSeen: Seen? = Seen(49, emptySet())
            var savedSnap: Snapshot? = null
            override suspend fun token() = "octopet_test_token_growth_ui"
            override suspend fun petProfile(username: String) = PetProfile(signup, variantSeed = 42L)
            override suspend fun saveCredentials(username: String, token: String) {}
            override suspend fun saveAccount(accountId: Long, username: String) {}
            override suspend fun savePetProfile(username: String, profile: PetProfile) {}
            override suspend fun goals(username: String) = null
            override suspend fun saveGoals(username: String, goals: List<Goal>) {}
            override suspend fun xpLedger(username: String) = null
            override suspend fun saveXpLedger(username: String, ledger: XpLedger) {}
            override suspend fun seen(username: String) = savedSeen
            override suspend fun saveSeen(username: String, seen: Seen) { savedSeen = seen }
            override suspend fun snapshot() = savedSnap
            override suspend fun saveSnapshot(snapshot: Snapshot) { savedSnap = snapshot }
            override suspend fun signOut() {}
        }
        val mockHttp = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) return@MockEngine respond("", HttpStatusCode.NotFound)
            respond(
                """
                {"data":{"viewer":{"name":"Riley Chen","login":"octo","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
                  "totalCommitContributions":52,"totalPullRequestContributions":0,"totalIssueContributions":0,
                  "contributionCalendar":{"totalContributions":52,"weeks":[{"contributionDays":[{"date":"$signup","contributionCount":52}]}]}},
                  "thisMonth":{"totalPullRequestContributions":0,"totalIssueContributions":0,"totalPullRequestReviewContributions":0}}}}
                """.trimIndent(),
            )
        })

        var activeVm by mutableStateOf(MainViewModel(growthStore, mockHttp, currentDate = { signup }))
        var reopenedVm: MainViewModel? = null
        try {
            setContent {
                OctopetTheme { key(activeVm) { OctopetApp(activeVm) } }
            }
            waitUntil(timeoutMillis = 10_000) {
                mainClock.advanceTimeBy(50)
                onAllNodesWithText("Hey, Riley").fetchSemanticsNodes().isNotEmpty()
            }

            // Old stage, badge, and progress bar stay on screen while the pet eats.
            onNodeWithText("Stage 2 · sprout").assertIsDisplayed()
            onNodeWithText("49 / 50").assertIsDisplayed()
            onNodeWithText("→ hatchling").assertIsDisplayed()
            onNodeWithText("Stage 3 · hatchling").assertDoesNotExist()

            // Advance past settle (700ms) into eating, then through growth reveal.
            var sawEating = false
            var revealed = false
            for (step in 1..200) {
                mainClock.advanceTimeBy(50)
                if (!sawEating && onAllNodesWithText("Yum! 3 new contributions.", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                    sawEating = true
                    onNodeWithText("Stage 2 · sprout").assertIsDisplayed()
                }
                if (onAllNodesWithText("Stage 3 · hatchling").fetchSemanticsNodes().isNotEmpty()) {
                    revealed = true
                    break
                }
            }
            assertTrue(sawEating, "expected pet to eat while still showing sprout")
            assertTrue(revealed, "expected pet to reveal Stage 3 · hatchling after growing")
            // Let the speech bubble fade-in settle.
            mainClock.advanceTimeBy(300)
            onNodeWithText("Stage 2 · sprout").assertDoesNotExist()
            onNodeWithText("Stage 3 · hatchling").assertIsDisplayed()
            onNodeWithText("52 / 200").assertIsDisplayed()
            onNodeWithText("→ fledgling").assertIsDisplayed()
            onNodeWithText("I grew into a hatchling!", substring = true).assertIsDisplayed()

            // Wait for saveSeen to persist, then reopen and confirm no repeat.
            waitUntil(timeoutMillis = 5_000) {
                mainClock.advanceTimeBy(50)
                growthStore.savedSeen?.petContributions == 52
            }
            activeVm.viewModelScope.coroutineContext.job.cancel()
            val second = MainViewModel(growthStore, mockHttp, currentDate = { signup })
            reopenedVm = second
            activeVm = second

            waitUntil(timeoutMillis = 10_000) {
                mainClock.advanceTimeBy(50)
                onAllNodesWithText("Stage 3 · hatchling").fetchSemanticsNodes().isNotEmpty()
            }
            repeat(60) {
                mainClock.advanceTimeBy(100)
                onNodeWithText("Stage 2 · sprout").assertDoesNotExist()
                onNodeWithText("I grew into a hatchling!", substring = true).assertDoesNotExist()
            }
            onNodeWithText("Stage 3 · hatchling").assertIsDisplayed()
            onNodeWithText("52 / 200").assertIsDisplayed()
        } finally {
            activeVm.viewModelScope.coroutineContext.job.cancel()
            reopenedVm?.viewModelScope?.coroutineContext?.job?.cancel()
        }
    }

    @Test
    fun goalsAndLevelUpWaitForGrowthCelebration() = runComposeUiTest {
        mainClock.autoAdvance = false
        var state by mutableStateOf(
            UiState(
                onboarded = true,
                user = DemoData.user,
                appState = AppState(stage = PetStage.HATCHLING, petContributions = 52),
                celebration = Celebration(
                    newContributions = 3,
                    goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 10)),
                    previousStage = PetStage.SPROUT,
                ),
                xpGain = XpGain(xp = 90, commits = 3, newLevel = 3),
            ),
        )
        setContent {
            OctopetTheme {
                MainContent(
                    state,
                    onRetryBadges = {},
                    onSignOut = {},
                    onCelebrationShown = { state = state.copy(celebration = null) },
                )
            }
        }

        onNodeWithText("Stage 2 · sprout").assertIsDisplayed()
        onNodeWithText("Stage 3 · hatchling").assertDoesNotExist()

        var sawGrowth = false
        var sawGoal = false
        var sawLevel = false
        for (step in 1..450) {
            mainClock.advanceTimeBy(50)
            if (!sawGrowth && onAllNodesWithText("I grew into a hatchling!", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                sawGrowth = true
                onNodeWithText("Stage 3 · hatchling").assertIsDisplayed()
                onNodeWithText("Goal reached!", substring = true).assertDoesNotExist()
                onNodeWithText("Level 3!", substring = true).assertDoesNotExist()
            }
            if (sawGrowth && !sawGoal && onAllNodesWithText("Goal reached!", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                sawGoal = true
                onNodeWithText("Level 3!", substring = true).assertDoesNotExist()
            }
            if (sawGoal && onAllNodesWithText("Level 3!", substring = true).fetchSemanticsNodes().isNotEmpty()) {
                sawLevel = true
                break
            }
        }
        assertTrue(sawGrowth, "expected growth line after eating")
        assertTrue(sawGoal, "expected goal cheer after growth")
        assertTrue(sawLevel, "expected level-up cheer after goal")
    }
}
