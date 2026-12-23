@file:OptIn(ExperimentalCoroutinesApi::class)

package com.octopet.app

import com.octopet.app.data.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout

class MainViewModelTest {

    private class FakeStore(var token: String? = "t") : PetStore {
        val pets = mutableMapOf<String, PetProfile>()
        override suspend fun token() = token
        override suspend fun petProfile(username: String) = pets[username]
        override suspend fun saveCredentials(username: String, token: String) { this.token = token }
        override suspend fun savePetProfile(username: String, profile: PetProfile) { pets[username] = profile }
        var goals: List<Goal>? = null
        override suspend fun goals(username: String) = goals
        override suspend fun saveGoals(username: String, goals: List<Goal>) { this.goals = goals }
        override suspend fun signOut() { token = null }
    }

    private var login = "octo"
    private var status = HttpStatusCode.OK
    private var loads = 0
    private val clock = TestTimeSource()
    private val store = FakeStore()
    private val http = HttpClient(MockEngine { request ->
        val body = request.body.toByteArray().decodeToString()
        when {
            "thisMonth" !in body -> respond("", HttpStatusCode.NotFound)
            status != HttpStatusCode.OK -> respond("", status).also { loads++ }
            else -> respond(contributions(login, ++loads))
        }
    })

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    // Requests run on real threads, so this waits in real time rather than in a test's virtual
    // time. The test shares one main thread with the view model, like the app does.
    private fun onMain(test: suspend () -> Unit) = runBlocking {
        Dispatchers.setMain(coroutineContext[ContinuationInterceptor] as CoroutineDispatcher)
        test()
    }

    private suspend fun MainViewModel.until(done: (UiState) -> Boolean) = withTimeout(10.seconds) { state.first(done) }
    private fun loaded(total: Int): (UiState) -> Boolean =
        { !it.isLoading && !it.isRefreshing && it.appState.stats.totalContributions == total }

    @Test fun petSurvivesSigningOut() = onMain {
        val seed = MainViewModel(store, http, clock).run {
            val seed = until(loaded(1)).appState.variantSeed
            signOut()
            until { !it.onboarded }
            seed
        }
        assertNull(store.token)

        store.token = "t"
        assertEquals(seed, MainViewModel(store, http, clock).until(loaded(2)).appState.variantSeed)

        login = "someone-else"
        MainViewModel(store, http, clock).until(loaded(3))
        assertEquals(setOf("octo", "someone-else"), store.pets.keys, "each account has its own pet")
    }

    @Test fun reopeningRefreshesOnlyStaleData() = onMain {
        val vm = MainViewModel(store, http, clock)
        vm.until(loaded(1))
        vm.onResume()
        assertEquals(1, loads)
        clock += 2.minutes
        vm.onResume()
        vm.until(loaded(2))
    }

    @Test fun failedRefreshKeepsTheDataOnScreen() = onMain {
        val vm = MainViewModel(store, http, clock)
        vm.until(loaded(1))
        status = HttpStatusCode.BadGateway
        vm.refresh()
        val state = vm.until { it.refreshError != null }
        assertEquals("HTTP 502 while loading contributions", state.refreshError)
        assertNull(state.error)
        assertTrue(loaded(1)(state))
    }

    @Test fun goalsAreRemembered() = onMain {
        val vm = MainViewModel(store, http, clock)
        assertEquals(DEFAULT_GOALS, vm.until(loaded(1)).goals)
        vm.setGoals(DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 5)))
        val again = MainViewModel(store, http, clock).until(loaded(2)).goals
        assertEquals(DEFAULT_GOALS.map { it.kind }, again.map { it.kind })
        assertEquals(5, again.single { it.kind == GoalKind.STREAK }.target)
    }

    @Test fun savedGoalsSurviveUnknownKinds() {
        val goals = DEFAULT_GOALS.with(Goal(GoalKind.MONTH_REVIEWS, 12))
        assertEquals(goals, decodeGoals(goals.encode()))
        assertEquals(emptyList(), decodeGoals(emptyList<Goal>().encode()))
        assertEquals(listOf(Goal(GoalKind.STREAK, 7)), decodeGoals("STREAK=7,FROM_THE_FUTURE=3,MONTH_PRS=0"))
    }

    @Test fun revokedAccessOffersSignInAndKeepsThePet() = onMain {
        val vm = MainViewModel(store, http, clock)
        vm.until(loaded(1))
        status = HttpStatusCode.Unauthorized
        vm.refresh()
        assertTrue(vm.until { it.error != null }.accessEnded)
        assertEquals(setOf("octo"), store.pets.keys)
    }
}

private fun contributions(login: String, total: Int) = """
{"data":{"viewer":{"name":null,"login":"$login","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
  "totalCommitContributions":0,"totalPullRequestContributions":0,"totalIssueContributions":0,
  "contributionCalendar":{"totalContributions":$total,"weeks":[]}},
  "thisMonth":{"totalPullRequestContributions":0,"totalIssueContributions":0,"totalPullRequestReviewContributions":0}}}}
"""
