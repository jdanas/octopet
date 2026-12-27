package com.octopet.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.octopet.app.data.*
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

enum class OAuthStep { IDLE, REQUESTING, AWAITING_AUTH, FETCHING_DATA }

data class UiState(
    val onboarded: Boolean        = false,
    // Shows made-up data. Nothing in it is saved or sent.
    val demo: Boolean             = false,
    val introSeen: Boolean        = false,
    val isLoading: Boolean        = false,
    val error: String?            = null,
    // GitHub stopped accepting the saved sign-in, so retrying can't help.
    val accessEnded: Boolean      = false,
    val isRefreshing: Boolean     = false,
    val refreshError: String?     = null,
    val freshness: DataFreshness  = DataFreshness.Live,
    val appState: AppState        = AppState(),
    val user: User?               = null,
    val grid: List<List<Int>>     = emptyList(),
    val activity: List<ActivityItem> = emptyList(),
    val goals: List<Goal>         = DEFAULT_GOALS,
    val badges: BadgesState       = BadgesState.Loading,
    // Null until the commits have been scored once.
    val xp: XpProgress?           = null,
    val xpGain: XpGain?           = null,
    val xpFailed: Boolean         = false,
    val celebration: Celebration? = null,
    val oauthStep: OAuthStep      = OAuthStep.IDLE,
    val userCode: String          = "",
    val verificationUri: String   = "https://github.com/login/device",
)

// Reopening the app sooner than this keeps what is on screen.
private val STALE_AFTER = 1.minutes

class MainViewModel(
    private val store: PetStore,
    private val http: HttpClient = client,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val currentDate: () -> LocalDate = { today() },
) : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var loadJob: Job? = null
    private var badgesJob: Job? = null
    private var xpJob: Job? = null
    private var pet: PetProfile? = null
    private var lastLoad: TimeMark? = null
    // The contributions the badges on screen were worked out from.
    private var badgesGrid: List<List<Int>>? = null
    private var xpGrid: List<List<Int>>? = null

    init {
        loadJob = viewModelScope.launch {
            val token = store.token() ?: return@launch
            val saved = store.snapshot()
            if (saved != null) {
                restoreSnapshot(saved)
                load(token, keepOnError = true, quiet = true)
            } else {
                _state.update { it.copy(onboarded = true, isLoading = true) }
                load(token)
            }
        }
    }

    fun startOAuth() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(oauthStep = OAuthStep.REQUESTING, error = null) }
            when (val result = requestDeviceCode(http)) {
                is ApiResult.Error   -> failSignIn(result.message)
                is ApiResult.Success -> awaitAuthorization(result.data)
            }
        }
    }

    private fun failSignIn(message: String) =
        _state.update { it.copy(oauthStep = OAuthStep.IDLE, error = message) }

    private suspend fun awaitAuthorization(code: DeviceCodeResponse) {
        _state.update {
            it.copy(
                oauthStep       = OAuthStep.AWAITING_AUTH,
                userCode        = code.userCode,
                verificationUri = code.verificationUri,
            )
        }
        pollForToken(code.deviceCode, code.interval, code.expiresIn, http).collect { poll ->
            when (poll) {
                AuthPollResult.Pending    -> {}
                AuthPollResult.Expired    -> failSignIn("Code expired. Please try again.")
                is AuthPollResult.Error   -> failSignIn(poll.message)
                is AuthPollResult.Success -> {
                    _state.update { it.copy(oauthStep = OAuthStep.FETCHING_DATA, onboarded = true, isLoading = true) }
                    store.saveCredentials("", poll.token)
                    load(poll.token)
                }
            }
        }
    }

    fun startDemo() {
        loadJob?.cancel()
        _state.value = demoState()
    }

    fun leaveDemo() {
        _state.value = UiState(introSeen = true)
    }

    fun retry() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val token = store.token() ?: return@launch
            _state.update { it.copy(isLoading = true, error = null) }
            load(token)
        }
    }

    fun refresh() {
        if (_state.value.demo) return
        badgesGrid = null
        xpGrid = null
        _state.update {
            it.copy(
                isRefreshing = true,
                refreshError = null,
                freshness = (it.freshness as? DataFreshness.Cached)?.copy(offline = false) ?: it.freshness,
            )
        }
        // A load that is already running clears isRefreshing when it ends.
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch { reload(quiet = false) }
    }

    fun onResume() {
        if (loadJob?.isActive == true) return
        val stale = lastLoad?.let { it.elapsedNow() >= STALE_AFTER }
            ?: (_state.value.freshness is DataFreshness.Cached)
        if (!stale) return
        loadJob = viewModelScope.launch { reload(quiet = true) }
    }

    fun dismissRefreshError() = _state.update { it.copy(refreshError = null) }

    fun xpGainShown() = _state.update { it.copy(xpGain = null) }

    fun setGoals(goals: List<Goal>) {
        val before = _state.value
        val username = before.user?.username ?: return
        _state.update { it.copy(goals = goals) }
        if (before.demo) return
        viewModelScope.launch {
            store.saveGoals(username, goals)
            // Lowering a target below the current progress isn't an achievement, so it counts as seen.
            val seen = store.seen(username) ?: return@launch
            val changed = (goals - before.goals.toSet()).map { it.kind }.toSet()
            val reached = seenNow(goals, before.appState).reachedGoals intersect changed
            store.saveSeen(username, seen.copy(reachedGoals = seen.reachedGoals - changed + reached))
        }
    }

    fun celebrationShown() {
        val shown = _state.value
        val username = shown.user?.username ?: return
        _state.update { it.copy(celebration = null) }
        viewModelScope.launch { store.saveSeen(username, seenNow(shown.goals, shown.appState)) }
    }

    /** The hatching was watched to its end. Goals reached at the same time are still for Home to celebrate. */
    fun hatchingShown() {
        val shown = _state.value
        val username = shown.user?.username ?: return
        val celebration = shown.celebration?.takeIf { it.hatched } ?: return
        val rest = Celebration(newContributions = 0, goals = celebration.goals).takeIf { it.goals.isNotEmpty() }
        _state.update { it.copy(celebration = rest) }
        val waiting = celebration.goals.map { it.kind }.toSet()
        val seen = seenNow(shown.goals, shown.appState).let { it.copy(reachedGoals = it.reachedGoals - waiting) }
        viewModelScope.launch { store.saveSeen(username, seen) }
    }

    fun retryBadges() {
        viewModelScope.launch {
            val username = _state.value.user?.username ?: return@launch
            val token = store.token() ?: return@launch
            loadBadges(username, token, pet ?: return@launch)
        }
    }

    fun signOut() {
        val jobs = listOfNotNull(loadJob, badgesJob, xpJob)
        jobs.forEach { it.cancel() }
        loadJob = null
        badgesJob = null
        xpJob = null
        pet = null
        lastLoad = null
        badgesGrid = null
        xpGrid = null
        viewModelScope.launch {
            jobs.forEach { it.cancelAndJoin() }
            store.signOut()
            _state.value = UiState()
        }
    }

    private suspend fun ensurePetProfile(username: String): PetProfile =
        store.petProfile(username) ?: PetProfile(signupDate = currentDate(), variantSeed = Random.nextLong())
            .also { store.savePetProfile(username, it) }

    private suspend fun restoreSnapshot(saved: Snapshot) {
        val profile = store.petProfile(saved.username)
        val goals = store.goals(saved.username) ?: DEFAULT_GOALS
        val xp = store.xpLedger(saved.username)?.let { XpProgress(it.total) }
        pet = profile
        _state.update {
            it.copy(
                onboarded   = true,
                isLoading   = false,
                error       = null,
                accessEnded = false,
                freshness   = DataFreshness.Cached(saved.savedOn),
                user        = User(saved.username, saved.displayName, saved.joinedAt),
                grid        = saved.grid,
                activity    = emptyList(),
                goals       = goals,
                xp          = xp,
                appState    = AppState(
                    stage            = stageForContribs(saved.petContributions),
                    mood             = saved.moodOn(currentDate()),
                    stats            = saved.stats,
                    petContributions = saved.petContributions,
                    variantSeed      = profile?.variantSeed ?: 0L,
                ),
                celebration = null,
            )
        }
    }

    // Runs after the main load so the many extra requests badges need never hold up Home.
    private fun loadBadges(username: String, token: String, profile: PetProfile) {
        badgesJob?.cancel()
        val before = (_state.value.badges as? BadgesState.Loaded)?.badges.orEmpty().associateBy { it.id }
        if (before.isEmpty()) _state.update { it.copy(badges = BadgesState.Loading) }
        badgesJob = viewModelScope.launch {
            fetchBadges(username, token, profile.signupDate.toString(), http).flowOn(Dispatchers.Default).collect { result ->
                val badges = when (result) {
                    is ApiResult.Error   -> {
                        badgesGrid = null
                        if (before.isEmpty()) BadgesState.Failed(result.message) else return@collect
                    }
                    is ApiResult.Success -> BadgesState.Loaded(
                        result.data.map { if (it.unchecked) before[it.id] ?: it else it }
                    )
                }
                _state.update { it.copy(badges = badges) }
            }
        }
    }

    private fun loadXp(username: String, token: String, profile: PetProfile) {
        xpJob = viewModelScope.launch {
            val before = store.xpLedger(username)
            _state.update { it.copy(xp = it.xp ?: before?.let { ledger -> XpProgress(ledger.total) }, xpFailed = false) }
            when (val result = syncXp(token, profile.signupDate, before, http)) {
                is ApiResult.Error   -> {
                    xpGrid = null
                    _state.update { it.copy(xpFailed = true) }
                }
                is ApiResult.Success -> {
                    val ledger = result.data.ledger
                    store.saveXpLedger(username, ledger)
                    val now = XpProgress(ledger.total, result.data.recent)
                    val gain = before?.takeIf { ledger.total > it.total }?.let {
                        XpGain(
                            xp       = ledger.total - it.total,
                            commits  = ledger.earned.size - it.earned.size,
                            newLevel = now.level.takeIf { level -> level > levelForXp(it.total) },
                        )
                    }
                    _state.update { it.copy(xp = now, xpGain = gain ?: it.xpGain) }
                }
            }
        }
    }

    private suspend fun reload(quiet: Boolean) {
        val token = store.token() ?: return
        load(token, keepOnError = true, quiet = quiet)
    }

    /** With [keepOnError], a failure leaves the last data up, and [quiet] doesn't mention it either. */
    private suspend fun load(token: String, keepOnError: Boolean = false, quiet: Boolean = false) {
        lateinit var profile: PetProfile
        var newPet = false
        val fetched = fetchGitHubData(token, http, today = currentDate()) { login, accountId ->
            if (accountId != null) {
                val priorUser = _state.value.user?.username
                if (priorUser != null && priorUser != login) {
                    withContext(Dispatchers.Main) {
                        badgesJob?.cancelAndJoin()
                        xpJob?.cancelAndJoin()
                        badgesGrid = null
                        xpGrid = null
                    }
                }
                store.saveAccount(accountId, login)
            }
            newPet = store.petProfile(login) == null
            profile = ensurePetProfile(login)
            profile.signupDate
        }
        when (val result = fetched) {
            is ApiResult.Error   -> showLoadError(result, keepOnError, quiet)
            is ApiResult.Success -> showLoaded(token, result.data, profile, newPet)
        }
    }

    private fun showLoadError(error: ApiResult.Error, keepOnError: Boolean, quiet: Boolean) = _state.update {
        val freshness = it.freshness
        when {
            !keepOnError || error.accessEnded -> it.copy(
                isLoading    = false,
                isRefreshing = false,
                error        = error.message,
                accessEnded  = error.accessEnded,
                oauthStep    = OAuthStep.IDLE,
            )
            freshness is DataFreshness.Cached -> it.copy(
                isLoading    = false,
                isRefreshing = false,
                refreshError = null,
                freshness    = freshness.copy(offline = true),
            )
            else -> it.copy(isRefreshing = false, refreshError = if (quiet) null else error.message)
        }
    }

    private suspend fun showLoaded(token: String, data: GitHubData, profile: PetProfile, newPet: Boolean) {
        store.saveCredentials(data.username, token)
        store.saveSnapshot(
            Snapshot(
                username         = data.username,
                displayName      = data.displayName,
                joinedAt         = data.joinedAt,
                stats            = data.stats,
                todayCount       = data.todayCount,
                petContributions = data.petContributions,
                grid             = data.grid,
                savedOn          = currentDate(),
            ),
        )
        pet = profile
        val goals = store.goals(data.username) ?: DEFAULT_GOALS
        lastLoad = clock.markNow()
        val appState = AppState(
            stage            = stageForContribs(data.petContributions),
            mood             = moodFor(data.todayCount, data.stats.currentStreak, data.stats.thisWeek),
            stats            = data.stats,
            petContributions = data.petContributions,
            variantSeed      = profile.variantSeed,
        )
        val celebration = findCelebration(data.username, goals, appState, newPet)
        _state.update {
            it.copy(
                isLoading    = false,
                isRefreshing = false,
                refreshError = null,
                freshness    = DataFreshness.Live,
                error        = null,
                accessEnded  = false,
                oauthStep    = OAuthStep.IDLE,
                user         = User(data.username, data.displayName, data.joinedAt),
                grid         = data.grid,
                activity     = data.recentActivity,
                goals        = goals,
                appState     = appState,
                celebration  = celebration,
            )
        }
        // Checking badges takes minutes on long histories, so only do it when something changed.
        if (badgesGrid != data.grid && badgesJob?.isActive != true) {
            badgesGrid = data.grid
            loadBadges(data.username, token, profile)
        }
        if (xpGrid != data.grid && xpJob?.isActive != true) {
            xpGrid = data.grid
            loadXp(data.username, token, profile)
        }
    }

    private suspend fun findCelebration(username: String, goals: List<Goal>, appState: AppState, newPet: Boolean): Celebration? {
        val now = seenNow(goals, appState)
        // On a busy first day the egg opens right away, and that shouldn't go unseen.
        if (newPet && appState.stage != PetStage.EGG) store.saveSeen(username, now.copy(petContributions = 0))
        val celebration = celebrationSince(store.seen(username), goals, appState)
        if (celebration == null) store.saveSeen(username, now)
        return celebration
    }
}
