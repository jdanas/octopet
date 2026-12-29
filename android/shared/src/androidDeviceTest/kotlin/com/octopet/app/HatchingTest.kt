@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.AppState
import com.octopet.app.data.Celebration
import com.octopet.app.data.DemoData
import com.octopet.app.data.Goal
import com.octopet.app.data.GoalKind
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStage
import com.octopet.app.data.Seen
import com.octopet.app.data.today
import com.octopet.app.ui.theme.OctopetTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

class HatchingTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext

    @BeforeTest fun setUp() = runBlocking {
        context.dataStore.edit { it.clear() }
        context.secretsDataStore.edit { it.clear() }
        Unit
    }

    @AfterTest fun tearDown() = runBlocking {
        context.dataStore.edit { it.clear() }
        context.secretsDataStore.edit { it.clear() }
        Unit
    }

    private fun shell(command: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes().decodeToString() }
    }

    private fun awaitNextFrame() {
        val drawn = CountDownLatch(1)
        instrumentation.runOnMainSync {
            Choreographer.getInstance().postFrameCallback {
                Choreographer.getInstance().postFrameCallback { drawn.countDown() }
            }
        }
        drawn.await(5, TimeUnit.SECONDS)
    }

    private fun capture(name: String) {
        instrumentation.waitForIdleSync()
        awaitNextFrame()
        Thread.sleep(250)
        shell("screencap -p /sdcard/Download/$name.png")
    }

    private fun startRecording(name: String): Thread {
        val path = "/sdcard/Download/$name.mp4"
        val thread = Thread {
            try {
                val out = shell("screenrecord --time-limit 16 --bit-rate 4000000 $path")
                if (out.isNotBlank()) Log.i("OctopetPerf", "screenrecord($name): $out")
            } catch (t: Throwable) {
                Log.w("OctopetPerf", "screenrecord($name) failed: ${t.message}")
            }
        }
        thread.isDaemon = true
        thread.start()
        Thread.sleep(500)
        return thread
    }

    private fun stopRecording(thread: Thread) {
        shell("pkill -INT screenrecord")
        thread.join(8_000)
        Thread.sleep(400)
    }

    private fun parseGfxMetric(raw: String, regex: Regex): Double? =
        regex.find(raw)?.groupValues?.get(1)?.toDoubleOrNull()

    private fun recordGfxInfo(label: String, pkg: String): Pair<Int, Double> {
        val raw = shell("dumpsys gfxinfo $pkg")
        val totalFrames = parseGfxMetric(raw, Regex("""Total frames rendered:\s*(\d+)"""))?.toInt() ?: 0
        val p50 = parseGfxMetric(raw, Regex("""50th percentile:\s*(\d+(?:\.\d+)?)ms""")) ?: 0.0
        val p90 = parseGfxMetric(raw, Regex("""90th percentile:\s*(\d+(?:\.\d+)?)ms""")) ?: 0.0
        val p95 = parseGfxMetric(raw, Regex("""95th percentile:\s*(\d+(?:\.\d+)?)ms""")) ?: 0.0
        val p99 = parseGfxMetric(raw, Regex("""99th percentile:\s*(\d+(?:\.\d+)?)ms""")) ?: 0.0
        val line = String.format(
            Locale.US,
            "gfxinfo_%s pkg=%s total_frames=%d p50_ms=%.1f p90_ms=%.1f p95_ms=%.1f p99_ms=%.1f",
            label,
            pkg,
            totalFrames,
            p50,
            p90,
            p95,
            p99,
        )
        Log.i("OctopetPerf", line)
        println("OctopetPerf: $line")
        if (totalFrames == 0) {
            Log.i("OctopetPerf", "gfxinfo_raw_head=${raw.lines().take(25).joinToString(" | ")}")
        }
        return totalFrames to p95
    }

    @Test
    fun growthCelebrationRecordsVideoAndDoesNotRepeat() {
        val signup = today()
        runBlocking {
            val seedStore = DataStorePetStore(context)
            seedStore.saveCredentials("octo", "octopet_test_token_growth_001")
            seedStore.savePetProfile("octo", PetProfile(signup, variantSeed = 42L))
            // Last contribution count of SPROUT (stage 2: 10..49); weekly goal already reached at 49.
            seedStore.saveSeen("octo", Seen(49, setOf(GoalKind.WEEK_CONTRIBUTIONS)))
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

        runComposeUiTest {
            mainClock.autoAdvance = false
            var activeVm by mutableStateOf(MainViewModel(DataStorePetStore(context), mockHttp, currentDate = { signup }))
            var secondVm: MainViewModel? = null
            var recorder: Thread? = null
            try {
                setContent {
                    OctopetTheme { key(activeVm) { OctopetApp(activeVm) } }
                }
                waitUntil(timeoutMillis = 15_000) {
                    mainClock.advanceTimeBy(32)
                    onAllNodesWithText("Hey, Riley").fetchSemanticsNodes().isNotEmpty()
                }
                val sawOldStageFirst = onAllNodesWithText("Stage 2 · sprout").fetchSemanticsNodes().isNotEmpty()
                val sawNewStageImmediately = onAllNodesWithText("Stage 3 · hatchling").fetchSemanticsNodes().isNotEmpty()
                Log.i(
                    "OctopetPerf",
                    "growth_first_frame sawOldStageFirst=$sawOldStageFirst sawNewStageImmediately=$sawNewStageImmediately",
                )
                capture("growth-before")

                recorder = startRecording("growth-short")
                // Play ~6.6 seconds of animation at real-time pace (~30 fps) to capture eating + 2s growth + settle.
                val frameMs = 33L
                var capturedDuring = false
                for (step in 1..200) {
                    val t0 = System.nanoTime()
                    mainClock.advanceTimeBy(frameMs)
                    if (!capturedDuring && step == 105) {
                        capture("growth-during")
                        capturedDuring = true
                    }
                    val spent = (System.nanoTime() - t0) / 1_000_000L
                    if (spent < frameMs) Thread.sleep(frameMs - spent)
                }
                capture("growth-after")
                stopRecording(recorder!!)
                recorder = null

                assertTrue(
                    sawOldStageFirst && !sawNewStageImmediately,
                    "Expected old stage 'Stage 2 · sprout' before growth reveal (sawOldStageFirst=$sawOldStageFirst, sawNewStageImmediately=$sawNewStageImmediately)",
                )
                onNodeWithText("Stage 3 · hatchling").assertIsDisplayed()
                onNodeWithText("52 / 200").assertIsDisplayed()
                onNodeWithText("Stage 2 · sprout").assertDoesNotExist()

                // Second launch must show the new stage directly without repeating growth.
                waitUntil(timeoutMillis = 5_000) {
                    mainClock.advanceTimeBy(50)
                    runBlocking { DataStorePetStore(context).seen("octo")?.petContributions == 52 }
                }
                activeVm.viewModelScope.coroutineContext.job.cancel()
                secondVm = MainViewModel(DataStorePetStore(context), mockHttp, currentDate = { signup })
                activeVm = secondVm!!

                waitUntil(timeoutMillis = 15_000) {
                    mainClock.advanceTimeBy(50)
                    onAllNodesWithText("Stage 3 · hatchling").fetchSemanticsNodes().isNotEmpty()
                }
                repeat(40) {
                    mainClock.advanceTimeBy(100)
                    onNodeWithText("Stage 2 · sprout").assertDoesNotExist()
                    onNodeWithText("I grew into a hatchling!", substring = true).assertDoesNotExist()
                }
                capture("growth-relaunch")
                onNodeWithText("Stage 3 · hatchling").assertIsDisplayed()
                onNodeWithText("52 / 200").assertIsDisplayed()
            } finally {
                recorder?.let { stopRecording(it) }
                activeVm.viewModelScope.coroutineContext.job.cancel()
                secondVm?.viewModelScope?.coroutineContext?.job?.cancel()
            }
        }
    }

    @Test
    fun growthAnimationFrameTimeComparesWithinBudget() {
        val pkg = context.packageName
        fun measureP95(label: String, celebration: Celebration, settleFrames: Int, sampleFrames: Int): Double {
            var p95 = 0.0
            runComposeUiTest {
                mainClock.autoAdvance = false
                val state = UiState(
                    onboarded = true,
                    user = DemoData.user,
                    appState = AppState(
                        stage = PetStage.HATCHLING,
                        mood = PetMood.HAPPY,
                        stats = DemoData.stats,
                        petContributions = 52,
                        variantSeed = 42L,
                    ),
                    celebration = celebration,
                )
                setContent {
                    OctopetTheme { MainContent(state, onRetryBadges = {}, onSignOut = {}) }
                }
                repeat(settleFrames) {
                    mainClock.advanceTimeBy(16)
                    Thread.sleep(16)
                }
                shell("dumpsys gfxinfo $pkg reset")
                repeat(sampleFrames) {
                    val t0 = System.nanoTime()
                    mainClock.advanceTimeBy(16)
                    val spent = (System.nanoTime() - t0) / 1_000_000L
                    if (spent < 16) Thread.sleep(16 - spent)
                }
                val (frames, measured) = recordGfxInfo(label, pkg)
                assertTrue(frames >= 20, "expected >= 20 rendered frames in gfxinfo $label, got $frames")
                assertTrue(measured > 0.0, "expected positive 95th percentile frame time in gfxinfo $label, got $measured")
                p95 = measured
            }
            return p95
        }

        val baselineP95 = measureP95(
            label = "baseline",
            celebration = Celebration(
                newContributions = 3,
                goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 5)),
            ),
            settleFrames = 50,
            sampleFrames = 240,
        )
        // Skip SETTLE_MS (700ms) + 3-bite munch (~2260ms) so gfxinfo measures the growth change itself.
        val growthP95 = measureP95(
            label = "growth_short",
            celebration = Celebration(
                newContributions = 3,
                goals = emptyList(),
                previousStage = PetStage.SPROUT,
            ),
            settleFrames = 185,
            sampleFrames = 150,
        )
        val ratio = growthP95 / baselineP95
        val line = String.format(
            Locale.US,
            "gfxinfo_compare version=short baseline_p95_ms=%.1f growth_p95_ms=%.1f ratio=%.3f trunk_baseline_p95_ms=30.0",
            baselineP95,
            growthP95,
            ratio,
        )
        Log.i("OctopetPerf", line)
        println("OctopetPerf: $line")
        assertTrue(
            growthP95 <= baselineP95 * 1.25,
            "Growth P95 (${growthP95}ms) exceeded 1.25x eating+cheering baseline (${baselineP95}ms, ratio=$ratio)",
        )
    }
}
