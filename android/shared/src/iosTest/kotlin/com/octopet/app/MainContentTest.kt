@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.octopet.app.data.BadgesState
import com.octopet.app.data.Badge
import com.octopet.app.data.BadgeIcon
import com.octopet.app.data.MockData
import com.octopet.app.ui.theme.OctopetTheme
import kotlin.test.Test

class MainContentTest {

    @Test
    fun everyTabOpens() = runComposeUiTest {
        // The pet animates forever, so the test must not wait for the screen to go idle.
        mainClock.autoAdvance = false
        val badge = Badge("century", "Century Club", "100 contributions", BadgeIcon.TROPHY, earned = true)
        val state = UiState(onboarded = true, user = MockData.user, badges = BadgesState.Loaded(listOf(badge)))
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
        open("Profile", "@octocoder")
    }

    @Test
    fun thePetAnswersATap() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            OctopetTheme { MainContent(UiState(onboarded = true, user = MockData.user), onRetryBadges = {}, onSignOut = {}) }
        }

        // AppState starts as an egg.
        onNodeWithContentDescription("Your egg").performClick()
        mainClock.advanceTimeBy(500)
        onNodeWithText("Something moved in there!", substring = true).assertIsDisplayed()
    }
}
