@file:OptIn(ExperimentalTestApi::class)

package com.octopet.app

import android.util.Log
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.PetProfile
import com.octopet.app.data.Snapshot
import com.octopet.app.data.Stats
import com.octopet.app.data.encode
import com.octopet.app.data.today
import com.octopet.app.ui.theme.OctopetTheme
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class SavedPetPerfTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext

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

    @Test
    fun savedPetDisplaysBeforeDelayedNetworkAnswers() {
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
            savedOn = LocalDate(2026, 12, 25),
        )
        runBlocking {
            val seedStore = DataStorePetStore(context)
            seedStore.saveCredentials("octo", "octopet_test_token_perf_saved_pet")
            seedStore.savePetProfile("octo", PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L))
            seedStore.saveSnapshot(snap)
            // Also persist the snapshot key directly so trunk runs have the exact same on-disk state.
            context.dataStore.edit { prefs ->
                prefs[stringPreferencesKey("pet_snapshot")] = snap.encode()
            }
        }

        val slowHttp = HttpClient(MockEngine { request ->
            delay(5_000)
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) {
                respond("", HttpStatusCode.NotFound)
            } else {
                respond(
                    """
                    {"data":{"viewer":{"name":"Riley Chen","login":"octo","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
                      "totalCommitContributions":150,"totalPullRequestContributions":18,"totalIssueContributions":12,
                      "contributionCalendar":{"totalContributions":185,"weeks":[{"contributionDays":[{"date":"${today()}","contributionCount":84}]}]}},
                      "thisMonth":{"totalPullRequestContributions":3,"totalIssueContributions":2,"totalPullRequestReviewContributions":5}}}}
                    """.trimIndent(),
                )
            }
        })

        runComposeUiTest {
            mainClock.autoAdvance = false
            var createdVm: MainViewModel? = null
            try {
                val startNs = System.nanoTime()
                setContent {
                    val vm = remember {
                        MainViewModel(DataStorePetStore(context), slowHttp).also { createdVm = it }
                    }
                    OctopetTheme { OctopetApp(vm) }
                }
                waitUntil(timeoutMillis = 15_000) {
                    mainClock.advanceTimeBy(50)
                    onAllNodesWithText("Hey, Riley").fetchSemanticsNodes().isNotEmpty() &&
                        onAllNodesWithContentDescription("Your octopet").fetchSemanticsNodes().isNotEmpty()
                }
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                val line = String.format(Locale.US, "saved_pet_open_probe elapsed_ms=%.1f", elapsedMs)
                Log.i("OctopetPerf", line)
                println("OctopetPerf: $line")
                assertTrue(
                    elapsedMs < 1000.0,
                    "Pet took ${String.format(Locale.US, "%.1f", elapsedMs)}ms to display with saved snapshot (budget < 1000ms)",
                )
            } finally {
                createdVm?.viewModelScope?.coroutineContext?.job?.cancel()
            }
        }
    }
}
