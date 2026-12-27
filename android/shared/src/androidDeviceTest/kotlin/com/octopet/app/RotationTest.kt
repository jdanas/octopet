@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.MockData
import com.octopet.app.ui.screens.OnboardingScreen
import com.octopet.app.ui.theme.OctopetTheme
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class RotationTest {

    private companion object {
        const val COMPOSE_VIEW_ID = 0x10042
    }

    private fun runWithRecreatedActivity(
        content: @Composable () -> Unit,
        beforeRecreate: androidx.compose.ui.test.ComposeUiTest.() -> Unit,
        afterRecreate: androidx.compose.ui.test.ComposeUiTest.() -> Unit,
    ) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val resumed = AtomicReference(CountDownLatch(1))
        val currentActivity = AtomicReference<ComponentActivity?>(null)
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity.javaClass == ComponentActivity::class.java) {
                    val composeView = ComposeView(activity).apply {
                        id = COMPOSE_VIEW_ID
                        setContent(content)
                    }
                    activity.setContentView(composeView)
                }
            }

            override fun onActivityStarted(activity: Activity) {}

            override fun onActivityResumed(activity: Activity) {
                if (activity.javaClass == ComponentActivity::class.java) {
                    currentActivity.set(activity as ComponentActivity)
                    resumed.get().countDown()
                }
            }

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }

        app.registerActivityLifecycleCallbacks(callbacks)
        try {
            runComposeUiTest {
                mainClock.autoAdvance = false
                assertTrue(resumed.get().await(15, TimeUnit.SECONDS), "Initial activity did not resume")
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                mainClock.advanceTimeBy(500)

                beforeRecreate()

                val recreated = CountDownLatch(1)
                resumed.set(recreated)
                val previous = checkNotNull(currentActivity.get()) { "Missing resumed activity before recreate" }
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    previous.recreate()
                }
                assertTrue(recreated.await(15, TimeUnit.SECONDS), "Activity did not finish recreating")
                val next = checkNotNull(currentActivity.get()) { "Missing resumed activity after recreate" }
                assertNotSame(previous, next, "Expected a new Activity instance after recreate()")

                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                mainClock.advanceTimeBy(500)

                afterRecreate()
            }
        } finally {
            app.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }

    @Test
    fun selectedTabSurvivesActivityRecreation() {
        val state = UiState(onboarded = true, user = MockData.user)
        runWithRecreatedActivity(
            content = {
                OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
            },
            beforeRecreate = {
                onNodeWithText("Hey, Riley").assertIsDisplayed()
                onNodeWithText("Goals").performClick()
                mainClock.advanceTimeBy(500)
                onNodeWithText("Your targets").assertIsDisplayed()
            },
            afterRecreate = {
                onNodeWithText("Your targets").assertIsDisplayed()
            },
        )
    }

    @Test
    fun thePetCardSurvivesActivityRecreation() {
        val state = UiState(onboarded = true, user = MockData.user)
        runWithRecreatedActivity(
            content = {
                OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
            },
            beforeRecreate = {
                onNodeWithText("Pet card").performClick()
                mainClock.advanceTimeBy(1000)
                onNodeWithText("raised by @octocoder").assertIsDisplayed()
            },
            afterRecreate = {
                onNodeWithText("raised by @octocoder").assertExists()
            },
        )
    }

    @Test
    fun onboardingStepSurvivesActivityRecreation() {
        val state = UiState(onboarded = false)
        runWithRecreatedActivity(
            content = {
                OctopetTheme { OnboardingScreen(uiState = state, onStartOAuth = {}) }
            },
            beforeRecreate = {
                onNodeWithText("Meet your\nOcto-pet.").assertIsDisplayed()
                onNodeWithText("Skip intro").performClick()
                mainClock.advanceTimeBy(500)
                onNodeWithText("Connect\nGitHub").assertIsDisplayed()
            },
            afterRecreate = {
                onNodeWithText("Connect\nGitHub").assertIsDisplayed()
            },
        )
    }
}
