@file:OptIn(ExperimentalCoroutinesApi::class)

package com.octopet.app

import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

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
        val ledgers = mutableMapOf<String, XpLedger>()
        override suspend fun xpLedger(username: String) = ledgers[username]
        override suspend fun saveXpLedger(username: String, ledger: XpLedger) { ledgers[username] = ledger }
        var seen: Seen? = null
        override suspend fun seen(username: String) = seen
        override suspend fun saveSeen(username: String, seen: Seen) { this.seen = seen }
        override suspend fun signOut() { token = null }
    }

    private var login = "octo"
    private var status = HttpStatusCode.OK
    private var loads = 0
    // Titles of the commits GitHub has, or null when it can't say.
    private var commits: List<String>? = null
    private var today = 0
    private val clock = TestTimeSource()
    private val store = FakeStore()
    private val http = HttpClient(MockEngine { request ->
        val body = request.body.toByteArray().decodeToString()
        when {
            "commitContributionsByRepository" in body && commits != null -> respond(XP_REPOSITORIES)
            "GitTimestamp" in body -> respond(xpCommits(commits.orEmpty()))
            "thisMonth" !in body -> respond("", HttpStatusCode.NotFound)
            status != HttpStatusCode.OK -> respond("", status).also { loads++ }
            else -> respond(contributions(login, ++loads, today))
        }
    })

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    // Requests run on real threads, so this waits in real time rather than in a test's virtual
    // time. The test shares one main thread with the view model, like the app does.
    private fun onMain(test: suspend () -> Unit) = runBlocking {
        Dispatchers.setMain(coroutineContext[ContinuationInterceptor] as CoroutineDispatcher)
        try {
            test()
        } finally {
            // One that is still loading would use Dispatchers.Main while the next test sets it, which fails that test.
            viewModels.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() }
        }
    }

    private val viewModels = mutableListOf<MainViewModel>()
    private fun viewModel(store: PetStore = this.store, http: HttpClient = this.http) =
        MainViewModel(store, http, clock).also { viewModels += it }

    private suspend fun MainViewModel.until(done: (UiState) -> Boolean) = withTimeout(10.seconds) { state.first(done) }
    private fun loaded(total: Int): (UiState) -> Boolean =
        { !it.isLoading && !it.isRefreshing && it.appState.stats.totalContributions == total }

    @Test fun petSurvivesSigningOut() = onMain {
        val seed = viewModel().run {
            val seed = until(loaded(1)).appState.variantSeed
            signOut()
            until { !it.onboarded }
            seed
        }
        assertNull(store.token)

        store.token = "t"
        assertEquals(seed, viewModel().until(loaded(2)).appState.variantSeed)

        login = "someone-else"
        viewModel().until(loaded(3))
        assertEquals(setOf("octo", "someone-else"), store.pets.keys, "each account has its own pet")
    }

    @Test fun reopeningRefreshesOnlyStaleData() = onMain {
        val vm = viewModel()
        vm.until(loaded(1))
        vm.onResume()
        assertEquals(1, loads)
        clock += 2.minutes
        vm.onResume()
        vm.until(loaded(2))
    }

    @Test fun failedRefreshKeepsTheDataOnScreen() = onMain {
        val vm = viewModel()
        vm.until(loaded(1))
        status = HttpStatusCode.BadGateway
        vm.refresh()
        val state = vm.until { it.refreshError != null }
        assertEquals("HTTP 502 while loading contributions", state.refreshError)
        assertNull(state.error)
        assertTrue(loaded(1)(state))
    }

    @Test fun goalsAreRemembered() = onMain {
        val vm = viewModel()
        assertEquals(DEFAULT_GOALS, vm.until(loaded(1)).goals)
        vm.setGoals(DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 5)))
        val again = viewModel().until(loaded(2)).goals
        assertEquals(DEFAULT_GOALS.map { it.kind }, again.map { it.kind })
        assertEquals(5, again.single { it.kind == GoalKind.STREAK }.target)
    }

    @Test fun newWorkIsCelebratedOnceEvenIfItCameWhileTheAppWasClosed() = onMain {
        store.goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 5))
        today = 3
        viewModel().run {
            assertNull(until(loaded(1)).celebration, "work from before the first look isn't new")
        }

        today = 6
        // Closed before Home could show it, so it is still waiting the next time.
        viewModel().until(loaded(2))
        val vm = viewModel()
        assertEquals(Celebration(3, store.goals!!), vm.until(loaded(3)).celebration)
        vm.celebrationShown()
        vm.until { it.celebration == null }
        vm.refresh()
        assertNull(vm.until(loaded(4)).celebration)
    }

    @Test fun theEggHatchesOnceAndGoalsWaitTheirTurn() = onMain {
        store.goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 11))
        today = 9
        val vm = viewModel()
        assertNull(vm.until(loaded(1)).celebration)

        today = 12
        vm.refresh()
        assertEquals(Celebration(3, store.goals!!, hatched = true), vm.until(loaded(2)).celebration)
        // Loading again while the egg is still on screen changes nothing.
        vm.refresh()
        assertEquals(true, vm.until(loaded(3)).celebration?.hatched)

        vm.hatchingShown()
        assertEquals(Celebration(0, store.goals!!), vm.state.value.celebration)
        // Closed before Home could celebrate the goal, which is all that is left the next time.
        val again = viewModel()
        assertEquals(Celebration(0, store.goals!!), again.until(loaded(4)).celebration)
        again.celebrationShown()
        again.refresh()
        assertNull(again.until(loaded(5)).celebration)
    }

    @Test fun anEggThatOpensOnTheFirstDayIsSeenHatching() = onMain {
        today = 10
        // Closed before it was watched to the end, so it still waits.
        viewModel().until(loaded(1))
        assertEquals(true, viewModel().until(loaded(2)).celebration?.hatched)
    }

    @Test fun aPetFromAnEarlierVersionDoesNotHatchAgain() = onMain {
        store.pets["octo"] = PetProfile(today(), variantSeed = 1)
        today = 60
        val state = viewModel().until(loaded(1))
        assertEquals(PetStage.HATCHLING, state.appState.stage)
        assertNull(state.celebration)
    }

    @Test fun loweringATargetIsNotAnAchievement() = onMain {
        store.goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 50))
        today = 3
        val vm = viewModel()
        vm.until(loaded(1))
        vm.setGoals(listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 2)))
        vm.refresh()
        assertNull(vm.until(loaded(2)).celebration)

        // Raising it again makes it something to reach.
        vm.setGoals(listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 4)))
        today = 4
        vm.refresh()
        assertEquals(listOf(GoalKind.WEEK_CONTRIBUTIONS), vm.until(loaded(3)).celebration?.goals?.map { it.kind })
    }

    @Test fun seenIsReadBack() {
        for (seen in listOf(Seen(12, setOf(GoalKind.STREAK, GoalKind.MONTH_PRS)), Seen(0, emptySet()))) {
            assertEquals(seen, decodeSeen(seen.encode()))
        }
        assertNull(decodeSeen(""))
        assertEquals(Seen(3, emptySet()), decodeSeen("3;FROM_THE_FUTURE"))
    }

    @Test fun savedGoalsSurviveUnknownKinds() {
        val goals = DEFAULT_GOALS.with(Goal(GoalKind.MONTH_REVIEWS, 12))
        assertEquals(goals, decodeGoals(goals.encode()))
        assertEquals(emptyList(), decodeGoals(emptyList<Goal>().encode()))
        assertEquals(listOf(Goal(GoalKind.STREAK, 7)), decodeGoals("STREAK=7,FROM_THE_FUTURE=3,MONTH_PRS=0"))
    }

    @Test fun newCommitsEarnXpOnce() = onMain {
        commits = List(4) { "feat: part $it" }
        val vm = viewModel()
        val first = vm.until { it.xp?.recent?.size == 4 }
        assertEquals(120, first.xp?.total)
        assertEquals(2, first.xp?.level)
        assertNull(first.xpGain, "the first scoring isn't news")

        commits = commits!! + List(6) { "feat: more $it" }
        vm.refresh()
        assertEquals(XpGain(xp = 180, commits = 6, newLevel = 3), vm.until { it.xpGain != null }.xpGain)
        vm.xpGainShown()

        // Losing commits, for example with a deleted repository, takes nothing away.
        commits = emptyList()
        vm.refresh()
        val after = vm.until { it.xp?.recent?.isEmpty() == true }
        assertEquals(300, after.xp?.total)
        assertNull(after.xpGain)
    }

    @Test fun failedScoringKeepsTheXp() = onMain {
        store.ledgers["octo"] = XpLedger(mapOf("a" to 130), today())
        val state = viewModel().until { it.xpFailed }
        assertEquals(130, state.xp?.total)
        assertEquals(130, store.ledgers["octo"]?.total)
    }

    @Test fun revokedAccessOffersSignInAndKeepsThePet() = onMain {
        val vm = viewModel()
        vm.until(loaded(1))
        status = HttpStatusCode.Unauthorized
        vm.refresh()
        assertTrue(vm.until { it.error != null }.accessEnded)
        assertEquals(setOf("octo"), store.pets.keys)
    }

    @Test fun signingOutWhileLoadIsSavingLeavesNoToken() = onMain {
        val saveEntered = CompletableDeferred<Unit>()
        val releaseSave = CompletableDeferred<Unit>()
        val saveFinished = CompletableDeferred<Unit>()
        val slowStore = object : PetStore by FakeStore() {
            var savedToken: String? = "t"
            override suspend fun token() = savedToken
            override suspend fun saveCredentials(username: String, token: String) {
                saveEntered.complete(Unit)
                withContext(NonCancellable) {
                    releaseSave.await()
                    savedToken = token
                    saveFinished.complete(Unit)
                }
            }
            override suspend fun signOut() { savedToken = null }
        }
        val vm = viewModel(slowStore)
        withTimeout(5.seconds) { saveEntered.await() }
        vm.signOut()
        repeat(5) { yield() }
        releaseSave.complete(Unit)
        withTimeout(5.seconds) { saveFinished.await() }
        vm.until { !it.onboarded }
        assertNull(slowStore.token())
    }

    @Test fun overlappingOAuthLeavesNoTokenAfterSignOut() = onMain {
        val oauthStore = FakeStore(token = null)
        val pollStarted = Channel<Unit>(capacity = Channel.UNLIMITED)
        val releasePolls = CompletableDeferred<Unit>()
        val tokenSaved = CompletableDeferred<String>()
        val watchingStore = object : PetStore by oauthStore {
            override suspend fun saveCredentials(username: String, token: String) {
                oauthStore.saveCredentials(username, token)
                tokenSaved.complete(token)
            }
        }
        val oauthHttp = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/login/device/code" -> respond(
                    """{"device_code":"dev","user_code":"ABCD-EFGH","verification_uri":"https://github.com/login/device","expires_in":900,"interval":0}""",
                )
                "/login/oauth/access_token" -> {
                    pollStarted.send(Unit)
                    releasePolls.await()
                    respond("""{"access_token":"late-token"}""")
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        })
        val vm = viewModel(watchingStore, oauthHttp)
        try {
            vm.startOAuth()
            vm.until { it.oauthStep == OAuthStep.AWAITING_AUTH }
            withTimeout(5.seconds) { pollStarted.receive() }
            vm.startOAuth()
            vm.until { it.oauthStep == OAuthStep.AWAITING_AUTH }
            vm.signOut()
            vm.until { it.oauthStep == OAuthStep.IDLE && it.userCode.isEmpty() }
            releasePolls.complete(Unit)
            val late = withTimeoutOrNull(2.seconds) { tokenSaved.await() }
            assertNull(late, "a cancelled OAuth job must not save a token after sign-out")
            assertNull(watchingStore.token())
        } finally {
            releasePolls.complete(Unit)
        }
    }
}

private fun contributions(login: String, total: Int, today: Int) = """
{"data":{"viewer":{"name":null,"login":"$login","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
  "totalCommitContributions":0,"totalPullRequestContributions":0,"totalIssueContributions":0,
  "contributionCalendar":{"totalContributions":$total,"weeks":[{"contributionDays":[{"date":"${today()}","contributionCount":$today}]}]}},
  "thisMonth":{"totalPullRequestContributions":0,"totalIssueContributions":0,"totalPullRequestReviewContributions":0}}}}
"""

private const val XP_REPOSITORIES = """{"data":{"viewer":{"id":"U1","contributionsCollection":{
  "commitContributionsByRepository":[{"repository":{"id":"R1","name":"pet"}}]}}}}"""

/** Every commit is too small for a size bonus. */
private fun xpCommits(titles: List<String>): String {
    val nodes = titles.joinToString(",") {
        """{"id":"$it","oid":"${it.hashCode()}","messageHeadline":"$it","committedDate":"2026-03-04T10:00:00Z","additions":1,"deletions":0,"parents":{"totalCount":1}}"""
    }
    return """{"data":{"node":{"defaultBranchRef":{"target":{"history":{"pageInfo":{"hasNextPage":false,"endCursor":null},"nodes":[$nodes]}}}}}}"""
}
