@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import android.os.ParcelFileDescriptor
import android.view.Choreographer
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.ActivityItem
import com.octopet.app.data.ActivityKind
import com.octopet.app.data.AppState
import com.octopet.app.data.BadgeHistory
import com.octopet.app.data.BadgesState
import com.octopet.app.data.CommitKind
import com.octopet.app.data.CommitScore
import com.octopet.app.data.MockData
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.data.ScoredCommit
import com.octopet.app.data.XpProgress
import com.octopet.app.data.computeBadges
import com.octopet.app.ui.theme.OctopetTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test

class AndroidScreensTest {

    @Test
    fun captureMainScreens() = runComposeUiTest {
        // The pet animates forever, so advance the test clock by a fixed step before each shot.
        mainClock.autoAdvance = false
        val score = CommitScore(CommitKind.FEATURE, lines = 85)
        val badges = computeBadges(
            BadgeHistory(
                dailyContributions = mapOf("2026-03-01" to 50, "2026-03-02" to 60),
                mergedPrs = MockData.stats.prs,
                reviewedPrs = MockData.stats.reviewsThisMonth,
                publicContributions = 15,
                languages = setOf("Kotlin", "Swift", "TypeScript", "Python", "Go"),
                firstNightCommit = "2026-03-10",
                firstEarlyCommit = null,
                petSignupDate = "2026-03-01",
            ),
        )
        val state = UiState(
            onboarded = true,
            appState = AppState(
                stage = PetStage.HATCHLING,
                mood = PetMood.HAPPY,
                stats = MockData.stats,
                petContributions = 84,
                variantSeed = 42L,
            ),
            user = MockData.user,
            grid = MockData.generateContributionGrid(),
            activity = listOf(
                ActivityItem(ActivityKind.COMMIT, "octopet", "feat: wire bundled fonts", "2h"),
                ActivityItem(ActivityKind.PR, "octopet", "Add Android emulator checks", "1d"),
            ),
            badges = BadgesState.Loaded(badges),
            xp = XpProgress(
                total = 420,
                recent = listOf(ScoredCommit("a1b2c3d", "feat: wire bundled fonts", "octopet", score, score.xp, "2h")),
            ),
        )

        setContent {
            OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
        }

        fun awaitNextFrame() {
            val drawn = CountDownLatch(1)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                Choreographer.getInstance().postFrameCallback {
                    Choreographer.getInstance().postFrameCallback {
                        drawn.countDown()
                    }
                }
            }
            drawn.await(5, TimeUnit.SECONDS)
        }

        fun capture(name: String) {
            mainClock.advanceTimeBy(500)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            awaitNextFrame()
            // Give SurfaceFlinger time to present the frame on software-rendered CI emulators.
            Thread.sleep(800)
            val pfd = InstrumentationRegistry.getInstrumentation()
                .uiAutomation
                .executeShellCommand("screencap -p /sdcard/Download/$name.png")
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        }

        mainClock.advanceTimeBy(500)
        onNodeWithText("Hey, Riley").assertIsDisplayed()
        capture("home")

        onNodeWithText("Goals").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Your targets").assertIsDisplayed()
        capture("goals")

        onNodeWithText("Badges").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Century Club").assertIsDisplayed()
        capture("badges")

        onNodeWithText("Profile").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("@octocoder").assertIsDisplayed()
        capture("profile")
    }
}
