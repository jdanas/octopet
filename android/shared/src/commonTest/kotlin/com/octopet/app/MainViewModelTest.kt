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
import kotlinx.datetime.LocalDate

class MainViewModelTest {

    private class FakeStore(var token: String? = "t") : PetStore {
        val pets = mutableMapOf<String, PetProfile>()
        val goalsByUser = mutableMapOf<String, List<Goal>>()
        val ledgers = mutableMapOf<String, XpLedger>()
        val seenByUser = mutableMapOf<String, Seen>()
        val accountUsernames = mutableMapOf<Long, String>()

        var goals: List<Goal>?
            get() = goalsByUser["octo"]
            set(value) { if (value == null) goalsByUser.remove("octo") else goalsByUser["octo"] = value }
        var seen: Seen?
            get() = seenByUser["octo"]
            set(value) { if (value == null) seenByUser.remove("octo") else seenByUser["octo"] = value }
        var savedSnapshot: Snapshot? = null

        override suspend fun token() = token
        override suspend fun petProfile(username: String) = pets[username]
        override suspend fun saveCredentials(username: String, token: String) { this.token = token }
        override suspend fun saveAccount(accountId: Long, username: String) {
            if (accountId <= 0L || username.isBlank()) return
            val previous = accountUsernames[accountId]
            if (previous != null && previous != username) {
                pets.remove(previous)?.let { pets[username] = it }
                goalsByUser.remove(previous)?.let { goalsByUser[username] = it }
                ledgers.remove(previous)?.let { ledgers[username] = it }
                seenByUser.remove(previous)?.let { seenByUser[username] = it }
                savedSnapshot?.takeIf { it.username == previous }?.let {
                    savedSnapshot = it.copy(username = username)
                }
            }
            accountUsernames[accountId] = username
        }
        override suspend fun savePetProfile(username: String, profile: PetProfile) { pets[username] = profile }
        override suspend fun goals(username: String) = goalsByUser[username]
        override suspend fun saveGoals(username: String, goals: List<Goal>) { goalsByUser[username] = goals }
        override suspend fun xpLedger(username: String) = ledgers[username]
        override suspend fun saveXpLedger(username: String, ledger: XpLedger) { ledgers[username] = ledger }
        override suspend fun seen(username: String) = seenByUser[username]
        override suspend fun saveSeen(username: String, seen: Seen) { seenByUser[username] = seen }
        override suspend fun snapshot() = savedSnapshot
        override suspend fun saveSnapshot(snapshot: Snapshot) { savedSnapshot = snapshot }
        override suspend fun signOut() {
            token = null
            savedSnapshot = null
        }
    }

    private var login = "octo"
    private var accountId: Long? = null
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
            else -> respond(contributions(login, ++loads, today, accountId))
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
    private fun viewModel(
        store: PetStore = this.store,
        http: HttpClient = this.http,
        currentDate: () -> LocalDate = { today() },
    ) = MainViewModel(store, http, clock, currentDate).also { viewModels += it }

    private suspend fun MainViewModel.close() = viewModelScope.coroutineContext.job.cancelAndJoin()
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

    @Test fun crossingNextStageBoundaryReportsPreviousStageOnce() = onMain {
        store.pets["octo"] = PetProfile(today(), variantSeed = 1)
        store.goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 51))
        today = 49
        val initial = viewModel()
        assertNull(initial.until(loaded(1)).celebration)
        assertEquals(PetStage.SPROUT, initial.state.value.appState.stage)
        initial.close()

        // Crossing 49 -> 50 moves from sprout to hatchling without hatching the egg again.
        today = 50
        val boundary = viewModel()
        assertEquals(
            Celebration(newContributions = 1, goals = emptyList(), hatched = false, previousStage = PetStage.SPROUT),
            boundary.until(loaded(2)).celebration,
        )
        boundary.close()

        // Crossing 49 -> 52 with a goal reached reports growth alongside the goal, and plays once after reopening.
        today = 52
        val vm = viewModel()
        assertEquals(
            Celebration(newContributions = 3, goals = store.goals!!, hatched = false, previousStage = PetStage.SPROUT),
            vm.until(loaded(3)).celebration,
        )
        vm.celebrationShown()
        yield()
        vm.until { it.celebration == null }
        vm.close()

        val reopened = viewModel()
        val afterReopen = reopened.until(loaded(4))
        assertEquals(PetStage.HATCHLING, afterReopen.appState.stage)
        assertNull(afterReopen.celebration, "growth celebration must not repeat after reopening")
    }

    @Test fun noStageChangeReportsNoPreviousStage() = onMain {
        store.pets["octo"] = PetProfile(today(), variantSeed = 1)
        today = 50
        val vm = viewModel()
        vm.until(loaded(1))

        today = 55
        vm.refresh()
        assertEquals(
            Celebration(newContributions = 5, goals = emptyList(), hatched = false, previousStage = null),
            vm.until(loaded(2)).celebration,
        )
        vm.celebrationShown()
        vm.refresh()
        assertNull(vm.until(loaded(3)).celebration)
    }

    @Test fun firstDayHatchAboveSproutDoesNotAlsoReportGrowth() = onMain {
        today = 60
        val state = viewModel().until(loaded(1))
        assertEquals(PetStage.HATCHLING, state.appState.stage)
        assertEquals(
            Celebration(newContributions = 60, goals = emptyList(), hatched = true, previousStage = null),
            state.celebration,
        )
    }

    @Test fun passingSeveralStagesAtOnceGoesStraightToNewest() = onMain {
        store.pets["octo"] = PetProfile(today(), variantSeed = 1)
        today = 49
        val initial = viewModel()
        initial.until(loaded(1))
        initial.close()

        today = 210
        val vm = viewModel()
        val state = vm.until(loaded(2))
        assertEquals(PetStage.FLEDGLING, state.appState.stage)
        assertEquals(
            Celebration(newContributions = 161, goals = emptyList(), hatched = false, previousStage = PetStage.SPROUT),
            state.celebration,
        )
        vm.celebrationShown()
        yield()
        vm.close()

        val reopened = viewModel()
        assertNull(reopened.until(loaded(3)).celebration)

        // Jumping all the way to elder also reports the single previous stage directly.
        val elder = AppState(stage = PetStage.ELDER, petContributions = 520)
        assertEquals(
            Celebration(newContributions = 471, goals = emptyList(), hatched = false, previousStage = PetStage.SPROUT),
            celebrationSince(Seen(49, emptySet()), emptyList(), elder),
        )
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

    @Test fun theDemoSavesNothingAndLeadsBackToSignIn() = onMain {
        store.token = null
        val vm = viewModel()
        vm.startDemo()
        assertTrue(vm.state.value.demo)
        vm.setGoals(listOf(Goal(GoalKind.STREAK, 3)))
        assertEquals(3, vm.state.value.goals.single().target)
        vm.refresh()
        vm.onResume()
        assertFalse(vm.state.value.isRefreshing)

        vm.leaveDemo()
        assertEquals(UiState(introSeen = true), vm.state.value)
        assertNull(store.goals)
        assertNull(store.savedSnapshot)
        assertTrue(store.pets.isEmpty())
        assertEquals(0, loads)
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

    private fun sampleSnapshot(
        savedOn: LocalDate = LocalDate(2026, 12, 25),
        todayCount: Int = 4,
        currentStreak: Int = 12,
        thisWeek: Int = 14,
        petContributions: Int = 84,
        totalContributions: Int = 180,
    ) = Snapshot(
        username = "octo",
        displayName = "Riley Chen",
        joinedAt = "Mar 2023",
        stats = Stats(
            totalContributions = totalContributions,
            currentStreak = currentStreak,
            longestStreak = 24,
            thisWeek = thisWeek,
            thisMonth = 52,
            commits = 150,
            prs = 18,
            issues = 12,
            prsThisMonth = 3,
            issuesThisMonth = 2,
            reviewsThisMonth = 5,
        ),
        todayCount = todayCount,
        petContributions = petContributions,
        grid = listOf(listOf(1, 2, 3, 4, 5, 6, 7)),
        savedOn = savedOn,
    )

    @Test fun snapshotRoundTripsAndIgnoresDamagedData() {
        val snap = sampleSnapshot()
        val encoded = snap.encode()
        assertEquals(snap, decodeSnapshot(encoded))
        assertEquals("25 Dec", formatSnapshotDate(LocalDate(2026, 12, 25)))
        assertEquals("5 Jan", formatSnapshotDate(LocalDate(2026, 1, 5)))
        assertEquals(
            "Couldn't reach GitHub. Showing your pet from 25 Dec.",
            offlineMessage(LocalDate(2026, 12, 25)),
        )
        assertFalse("recentActivity" in encoded, "snapshot must leave recent activity out")

        for (bad in listOf(
            "",
            "not json",
            "{}",
            """{"v":2,"username":"octo","displayName":"Riley"}""",
            encoded.replace("\"username\":\"octo\"", "\"username\":\"\""),
            encoded.replace("\"savedOn\":\"2026-12-25\"", "\"savedOn\":\"not-a-date\""),
            encoded.replace("\"todayCount\":4", "\"todayCount\":-1"),
            encoded.replace("\"username\":\"octo\"", "\"username\":123"),
        )) {
            assertNull(decodeSnapshot(bad), "expected damaged snapshot to be ignored: $bad")
        }
    }

    @Test fun savedSnapshotOpensImmediatelyAndUpdatesWhenRefreshFinishes() = onMain {
        val initial = viewModel()
        initial.until(loaded(1))
        val saved = assertNotNull(store.savedSnapshot, "successful load must save a snapshot")
        assertEquals("octo", saved.username)
        assertEquals(1, saved.stats.totalContributions)

        val releaseNetwork = CompletableDeferred<Unit>()
        val slowHttp = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) return@MockEngine respond("", HttpStatusCode.NotFound)
            releaseNetwork.await()
            respond(contributions(login, ++loads, today))
        })
        try {
            val reopened = viewModel(http = slowHttp)
            val restored = reopened.until { it.onboarded && !it.isLoading && it.user != null }
            assertEquals("octo", restored.user?.username)
            assertEquals(1, restored.appState.stats.totalContributions)
            assertEquals(DataFreshness.Cached(saved.savedOn, offline = false), restored.freshness)
            assertTrue(restored.activity.isEmpty(), "snapshot must not restore recent activity")

            releaseNetwork.complete(Unit)
            val fresh = reopened.until { it.freshness == DataFreshness.Live && it.appState.stats.totalContributions == 2 }
            assertEquals(2, fresh.appState.stats.totalContributions)
            assertEquals(2, store.savedSnapshot?.stats?.totalContributions)
        } finally {
            releaseNetwork.complete(Unit)
        }
    }

    @Test fun sameAccountIdWithNewUsernameMovesPetGoalsXpCelebrationsAndSnapshot() = onMain {
        accountId = 101L
        today = 12
        commits = List(4) { "feat: part $it" }
        val customGoals = DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 5))

        val first = viewModel()
        first.until { loaded(1)(it) && it.xp?.total == 120 }
        first.setGoals(customGoals)
        first.hatchingShown()
        first.celebrationShown()
        first.refresh()
        first.until { loaded(2)(it) && it.celebration == null }
        first.close()
        val originalPet = assertNotNull(store.pets["octo"])
        val originalSeen = assertNotNull(store.seenByUser["octo"])
        assertEquals("octo", store.savedSnapshot?.username)

        // Rename while still signed in with a saved P5 snapshot.
        login = "octo-renamed"
        commits = emptyList()
        val reopened = viewModel()
        val moved = reopened.until { it.freshness == DataFreshness.Live && loaded(3)(it) && it.xp != null }
        assertEquals("octo-renamed", moved.user?.username)
        assertEquals(originalPet.variantSeed, moved.appState.variantSeed)
        assertEquals(originalPet, store.pets["octo-renamed"])
        assertNull(store.pets["octo"], "old username must not keep a reachable pet copy")
        assertEquals(customGoals, moved.goals)
        assertEquals(customGoals, store.goalsByUser["octo-renamed"])
        assertNull(store.goalsByUser["octo"])
        assertEquals(120, moved.xp?.total)
        assertEquals(120, store.ledgers["octo-renamed"]?.total)
        assertNull(store.ledgers["octo"])
        assertNull(moved.celebration, "moved celebrations must not replay or re-hatch")
        assertEquals(originalSeen, store.seenByUser["octo-renamed"])
        assertNull(store.seenByUser["octo"])
        assertEquals("octo-renamed", store.savedSnapshot?.username)

        // Sign out, rename again, and sign back in with the same GitHub ID.
        reopened.signOut()
        reopened.until { !it.onboarded }
        reopened.close()
        store.token = "t"
        login = "octo-after-signout"
        val signedIn = viewModel()
        val afterSignIn = signedIn.until { loaded(4)(it) && it.xp != null }
        assertEquals("octo-after-signout", afterSignIn.user?.username)
        assertEquals(originalPet.variantSeed, afterSignIn.appState.variantSeed)
        assertEquals(originalPet, store.pets["octo-after-signout"])
        assertNull(store.pets["octo-renamed"])
        assertEquals(customGoals, afterSignIn.goals)
        assertNull(store.goalsByUser["octo-renamed"])
        assertEquals(120, afterSignIn.xp?.total)
        assertNull(store.ledgers["octo-renamed"])
        assertNull(afterSignIn.celebration)
        assertEquals(originalSeen, store.seenByUser["octo-after-signout"])
        assertNull(store.seenByUser["octo-renamed"])
    }

    @Test fun sameAccountIdWithSameUsernameLeavesDataInPlace() = onMain {
        accountId = 101L
        today = 12
        commits = List(4) { "feat: part $it" }
        val customGoals = DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 5))

        val first = viewModel()
        first.until { loaded(1)(it) && it.xp?.total == 120 }
        first.setGoals(customGoals)
        first.hatchingShown()
        first.celebrationShown()
        first.refresh()
        first.until { loaded(2)(it) && it.celebration == null }
        first.close()
        val originalPet = assertNotNull(store.pets["octo"])
        val originalSeen = assertNotNull(store.seenByUser["octo"])

        val again = viewModel()
        val state = again.until { it.freshness == DataFreshness.Live && loaded(3)(it) && it.xp != null }
        assertEquals(originalPet, store.pets["octo"])
        assertEquals(setOf("octo"), store.pets.keys)
        assertEquals(customGoals, state.goals)
        assertEquals(120, state.xp?.total)
        assertNull(state.celebration)
        assertEquals(originalSeen, store.seenByUser["octo"])
        assertEquals("octo", store.savedSnapshot?.username)
    }

    @Test fun differentAccountIdDoesNotInheritOldPet() = onMain {
        accountId = 101L
        today = 12
        commits = List(4) { "feat: part $it" }
        val customGoals = DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 5))

        val first = viewModel()
        first.until { loaded(1)(it) && it.xp?.total == 120 }
        first.setGoals(customGoals)
        first.hatchingShown()
        first.celebrationShown()
        first.refresh()
        first.until { loaded(2)(it) && it.celebration == null }
        val octoPet = assertNotNull(store.pets["octo"])
        val octoSeen = assertNotNull(store.seenByUser["octo"])

        first.signOut()
        first.until { !it.onboarded }
        first.close()
        store.token = "t"
        login = "someone-else"
        accountId = 202L
        today = 0
        commits = emptyList()

        val other = viewModel()
        val state = other.until { loaded(3)(it) && it.xp != null }
        assertEquals("someone-else", state.user?.username)
        assertEquals(setOf("octo", "someone-else"), store.pets.keys)
        assertEquals(octoPet, store.pets["octo"], "first account must keep its pet")
        assertNotEquals(octoPet, store.pets["someone-else"], "different account must not inherit the old pet")
        assertEquals(DEFAULT_GOALS, state.goals)
        assertEquals(customGoals, store.goalsByUser["octo"])
        assertEquals(0, state.xp?.total)
        assertEquals(120, store.ledgers["octo"]?.total)
        assertEquals(octoSeen, store.seenByUser["octo"])
    }

    @Test fun oldInstallWithoutAccountIdSavesIdWithoutCreatingNewEgg() = onMain {
        val existingPet = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L)
        val customGoals = DEFAULT_GOALS.with(Goal(GoalKind.STREAK, 9))
        val existingLedger = XpLedger(mapOf("a1b2c3d4e5f6" to 150), LocalDate(2026, 3, 4))
        val existingSeen = Seen(60, setOf(GoalKind.WEEK_CONTRIBUTIONS))
        store.pets["octo"] = existingPet
        store.goalsByUser["octo"] = customGoals
        store.ledgers["octo"] = existingLedger
        store.seenByUser["octo"] = existingSeen
        store.savedSnapshot = sampleSnapshot(petContributions = 60)

        accountId = 101L
        today = 60
        commits = emptyList()
        val first = viewModel()
        val loadedFirst = first.until { it.freshness == DataFreshness.Live && loaded(1)(it) && it.xp != null }
        first.close()
        assertEquals(existingPet.variantSeed, loadedFirst.appState.variantSeed, "must keep existing pet without creating a new egg")
        assertEquals(existingPet, store.pets["octo"])
        assertEquals("octo", store.accountUsernames[101L], "must save the GitHub account ID")

        // A later rename now moves that existing pet, goals, XP, seen, and snapshot.
        login = "octo-renamed"
        val renamed = viewModel()
        val loadedRenamed = renamed.until { it.freshness == DataFreshness.Live && loaded(2)(it) && it.xp != null }
        assertEquals("octo-renamed", loadedRenamed.user?.username)
        assertEquals(existingPet.variantSeed, loadedRenamed.appState.variantSeed)
        assertEquals(existingPet, store.pets["octo-renamed"])
        assertNull(store.pets["octo"])
        assertEquals(customGoals, loadedRenamed.goals)
        assertNull(store.goalsByUser["octo"])
        assertEquals(150, loadedRenamed.xp?.total)
        assertNull(store.ledgers["octo"])
        assertNull(loadedRenamed.celebration)
        assertNull(store.seenByUser["octo"])
        assertEquals("octo-renamed", store.savedSnapshot?.username)
    }

    @Test fun firstSignInWithoutSnapshotShowsLoadingScreen() = onMain {
        val releaseNetwork = CompletableDeferred<Unit>()
        val slowHttp = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) return@MockEngine respond("", HttpStatusCode.NotFound)
            releaseNetwork.await()
            respond(contributions(login, ++loads, today))
        })
        try {
            val vm = viewModel(http = slowHttp)
            val waiting = vm.until { it.onboarded && it.isLoading }
            assertNull(waiting.user, "must not show sample user before real data arrives")
            assertEquals(DataFreshness.Live, waiting.freshness)
            releaseNetwork.complete(Unit)
            vm.until(loaded(1))
        } finally {
            releaseNetwork.complete(Unit)
        }
    }

    @Test fun oldSnapshotCountsTodayAsZeroForMood() = onMain {
        val dec24 = LocalDate(2026, 12, 24)
        val dec25 = LocalDate(2026, 12, 25)
        store.pets["octo"] = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L)

        // Same day keeps today's count (8 -> EXCITED).
        assertEquals(PetMood.EXCITED, sampleSnapshot(savedOn = dec24, todayCount = 8, currentStreak = 3, thisWeek = 10).moodOn(dec24))
        // Earlier day treats today as 0: streak > 0 -> NEUTRAL, no streak & no week -> SLEEPING, no streak & week > 0 -> HUNGRY.
        assertEquals(PetMood.NEUTRAL, sampleSnapshot(savedOn = dec24, todayCount = 8, currentStreak = 3, thisWeek = 10).moodOn(dec25))
        assertEquals(PetMood.SLEEPING, sampleSnapshot(savedOn = dec24, todayCount = 8, currentStreak = 0, thisWeek = 0).moodOn(dec25))
        assertEquals(PetMood.HUNGRY, sampleSnapshot(savedOn = dec24, todayCount = 8, currentStreak = 0, thisWeek = 4).moodOn(dec25))

        val releaseNetwork = CompletableDeferred<Unit>()
        val blockingHttp = HttpClient(MockEngine {
            releaseNetwork.await()
            respond("", HttpStatusCode.ServiceUnavailable)
        })
        try {
            store.savedSnapshot = sampleSnapshot(savedOn = dec24, todayCount = 8, currentStreak = 3, thisWeek = 10)
            val vm = viewModel(http = blockingHttp, currentDate = { dec25 })
            val restored = vm.until { it.onboarded && !it.isLoading && it.user != null }
            assertEquals(PetMood.NEUTRAL, restored.appState.mood, "old snapshot must not praise yesterday's commits")
        } finally {
            releaseNetwork.complete(Unit)
        }
    }

    @Test fun failedRefreshAfterRestoreKeepsPetAndShowsOfflineMessage() = onMain {
        val dec25 = LocalDate(2026, 12, 25)
        store.pets["octo"] = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L)
        store.savedSnapshot = sampleSnapshot(savedOn = dec25)
        val failingHttp = HttpClient(MockEngine { throw IllegalStateException("No network") })

        val vm = viewModel(http = failingHttp, currentDate = { LocalDate(2026, 12, 27) })
        val state = vm.until { it.freshness == DataFreshness.Cached(dec25, offline = true) }
        assertNull(state.error)
        assertFalse(state.accessEnded)
        assertFalse(state.isLoading)
        assertEquals("Riley Chen", state.user?.displayName)
        assertEquals(84, state.appState.petContributions)
        assertEquals(42L, state.appState.variantSeed)
        assertEquals("Couldn't reach GitHub. Showing your pet from 25 Dec.", offlineMessage(dec25))
    }

    @Test fun revokedAccessAfterRestoreShowsSignInMessage() = onMain {
        val dec25 = LocalDate(2026, 12, 25)
        store.pets["octo"] = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42L)
        store.savedSnapshot = sampleSnapshot(savedOn = dec25)
        status = HttpStatusCode.Unauthorized

        val vm = viewModel(currentDate = { LocalDate(2026, 12, 27) })
        val state = vm.until { it.error != null }
        assertTrue(state.accessEnded, "revoked access must still show sign-in message")
        assertEquals(setOf("octo"), store.pets.keys, "pet must be kept")
    }

    @Test fun signingOutRemovesSnapshotAndNextLaunchShowsLoading() = onMain {
        val vm = viewModel()
        vm.until(loaded(1))
        assertNotNull(store.savedSnapshot)

        vm.signOut()
        vm.until { !it.onboarded }
        assertNull(store.savedSnapshot, "sign-out must remove the saved snapshot")

        store.token = "t"
        val releaseNetwork = CompletableDeferred<Unit>()
        val blockingHttp = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) return@MockEngine respond("", HttpStatusCode.NotFound)
            releaseNetwork.await()
            respond(contributions(login, ++loads, today))
        })
        try {
            val next = viewModel(http = blockingHttp)
            val loading = next.until { it.onboarded && it.isLoading }
            assertNull(loading.user)
            releaseNetwork.complete(Unit)
            next.until(loaded(2))
        } finally {
            releaseNetwork.complete(Unit)
        }
    }

    @Test fun newWorkIsCelebratedOnceAfterRestore() = onMain {
        store.goals = listOf(Goal(GoalKind.WEEK_CONTRIBUTIONS, 5))
        today = 3
        viewModel().until(loaded(1))
        assertEquals(Seen(3, emptySet()), store.seen)

        // Even if a snapshot already holds unseen contributions, restoring it must neither celebrate nor mark seen.
        store.savedSnapshot = sampleSnapshot(petContributions = 6, thisWeek = 6, totalContributions = 1)
        val releaseNetwork = CompletableDeferred<Unit>()
        today = 6
        val gatingHttp = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            if ("thisMonth" !in body) return@MockEngine respond("", HttpStatusCode.NotFound)
            releaseNetwork.await()
            respond(contributions(login, ++loads, today))
        })
        try {
            val vm = viewModel(http = gatingHttp)
            val restored = vm.until { it.onboarded && !it.isLoading && it.user != null }
            assertNull(restored.celebration, "snapshot restore must never start a celebration")
            assertEquals(Seen(3, emptySet()), store.seen, "snapshot restore must never mark work as seen")

            releaseNetwork.complete(Unit)
            val fresh = vm.until { it.freshness == DataFreshness.Live && it.appState.stats.totalContributions == 2 }
            assertEquals(Celebration(3, store.goals!!), fresh.celebration)

            vm.celebrationShown()
            vm.until { it.celebration == null }

            // Next launch restores and refreshes without celebrating a second time.
            val again = viewModel()
            val after = again.until { it.freshness == DataFreshness.Live && it.appState.stats.totalContributions == 3 }
            assertNull(after.celebration)
        } finally {
            releaseNetwork.complete(Unit)
        }
    }
}

private fun contributions(login: String, total: Int, today: Int, accountId: Long? = null): String {
    val idField = accountId?.let { """"databaseId":$it,""" }.orEmpty()
    return """
{"data":{"viewer":{$idField"name":null,"login":"$login","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
  "totalCommitContributions":0,"totalPullRequestContributions":0,"totalIssueContributions":0,
  "contributionCalendar":{"totalContributions":$total,"weeks":[{"contributionDays":[{"date":"${today()}","contributionCount":$today}]}]}},
  "thisMonth":{"totalPullRequestContributions":0,"totalIssueContributions":0,"totalPullRequestReviewContributions":0}}}}
"""
}

private const val XP_REPOSITORIES = """{"data":{"viewer":{"id":"U1","contributionsCollection":{
  "commitContributionsByRepository":[{"repository":{"id":"R1","name":"pet"}}]}}}}"""

/** Every commit is too small for a size bonus. */
private fun xpCommits(titles: List<String>): String {
    val nodes = titles.joinToString(",") {
        """{"id":"$it","oid":"${it.hashCode()}","messageHeadline":"$it","committedDate":"2026-03-04T10:00:00Z","additions":1,"deletions":0,"parents":{"totalCount":1}}"""
    }
    return """{"data":{"node":{"defaultBranchRef":{"target":{"history":{"pageInfo":{"hasNextPage":false,"endCursor":null},"nodes":[$nodes]}}}}}}"""
}
