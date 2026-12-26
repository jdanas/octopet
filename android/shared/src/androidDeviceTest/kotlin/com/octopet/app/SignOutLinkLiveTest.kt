@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import android.os.ParcelFileDescriptor
import android.view.Choreographer
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.AppState
import com.octopet.app.data.MockData
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.ui.theme.OctopetTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SignOutLinkLiveTest {

    private fun shell(cmd: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation()
            .uiAutomation
            .executeShellCommand(cmd)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }

    private fun awaitNextFrame() {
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

    @Test
    fun tappingManageOnGitHubOpensBrowserAndKeepsUserSignedIn() = runComposeUiTest {
        mainClock.autoAdvance = false
        val state = UiState(
            onboarded = true,
            appState = AppState(
                stage = PetStage.HATCHLING,
                mood = PetMood.HAPPY,
                stats = MockData.stats,
                onboarded = true,
                petContributions = 84,
                variantSeed = 42L,
            ),
            user = MockData.user,
        )
        var signOuts = 0
        setContent {
            OctopetTheme {
                MainContent(state, onRetryBadges = {}, onSignOut = { signOuts++ })
            }
        }

        mainClock.advanceTimeBy(500)
        onNodeWithText("Profile").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("@octocoder").assertIsDisplayed()

        onNodeWithContentDescription("Sign out").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Sign out?").assertIsDisplayed()
        onNodeWithText(
            "Octopet stays connected to your GitHub account until you remove it there.",
        ).assertIsDisplayed()
        onNodeWithText("Manage on GitHub").assertIsDisplayed()

        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        awaitNextFrame()
        Thread.sleep(800)
        shell("screencap -p /sdcard/Download/sign-out-dialog.png")

        val testPkg = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        onNodeWithText("Manage on GitHub").performClick()
        mainClock.advanceTimeBy(500)

        var openedExpectedUrl = false
        var leftAppForBrowser = false
        var lastDump = ""
        for (attempt in 1..20) {
            Thread.sleep(500)
            val activities = shell("dumpsys activity activities")
            val recents = shell("dumpsys activity recents")
            lastDump = activities
            if ("/settings/connections/applications/" in activities ||
                "/settings/connections/applications/" in recents
            ) {
                openedExpectedUrl = true
            }
            val resumedLine = activities.lineSequence().firstOrNull { "topResumedActivity=" in it }
                ?: activities.lineSequence().firstOrNull { "mResumedActivity:" in it }
                ?: ""
            if (resumedLine.isNotEmpty() && testPkg !in resumedLine) {
                leftAppForBrowser = true
            }
            if (openedExpectedUrl && leftAppForBrowser) break
        }
        assertTrue(
            leftAppForBrowser,
            "Expected browser activity to open in foreground; dump:\n" +
                lastDump.lineSequence().filter { "ResumedActivity" in it || "VIEW" in it }.take(15).joinToString("\n"),
        )
        assertTrue(
            openedExpectedUrl,
            "Expected browser intent URI containing /settings/connections/applications/; dump:\n" +
                lastDump.lineSequence().filter { "VIEW" in it || "github" in it || "ResumedActivity" in it }.take(20).joinToString("\n"),
        )

        var returnedToApp = false
        for (attempt in 1..5) {
            shell("input keyevent KEYCODE_BACK")
            Thread.sleep(1000)
            val activities = shell("dumpsys activity activities")
            val resumedLine = activities.lineSequence().firstOrNull { "topResumedActivity=" in it }
                ?: activities.lineSequence().firstOrNull { "mResumedActivity:" in it }
                ?: ""
            if (testPkg in resumedLine) {
                returnedToApp = true
                break
            }
        }
        assertTrue(returnedToApp, "Expected pressing Back to return to Octopet")

        mainClock.advanceTimeBy(500)
        assertEquals(0, signOuts, "Opening Manage on GitHub must not sign out")
        onNodeWithText("Sign out?").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("@octocoder").assertIsDisplayed()
    }
}
