package com.octopet.app

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.octopet.app.data.*
import com.octopet.app.ui.screens.*
import com.octopet.app.ui.theme.*

enum class Tab { HOME, GOALS, BADGES, PROFILE }

/** Screens that cover the tabs. */
private enum class Cover { HATCHING, CARD }

@Composable
fun OctopetApp(store: PetStore, sharer: ImageSharer) {
    OctopetTheme {
        OctopetApp(viewModel { MainViewModel(store) }, sharer)
    }
}

@Composable
internal fun OctopetApp(vm: MainViewModel, sharer: ImageSharer = ImageSharer {}) {
    val state by vm.state.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }

    when {
        !state.onboarded    -> OnboardingScreen(uiState = state, onStartOAuth = vm::startOAuth)
        state.isLoading     -> LoadingScreen()
        state.error != null -> ErrorScreen(
            message = state.error!!,
            accessEnded = state.accessEnded,
            onRetry = vm::retry,
            onSignInAgain = vm::signOut,
        )
        state.user == null  -> LoadingScreen()
        else -> MainContent(
            state = state,
            onRetryBadges = vm::retryBadges,
            onSignOut = vm::signOut,
            onRefresh = vm::refresh,
            onRefreshErrorShown = vm::dismissRefreshError,
            onGoalsChange = vm::setGoals,
            onXpGainShown = vm::xpGainShown,
            onCelebrationShown = vm::celebrationShown,
            onHatchingShown = vm::hatchingShown,
            sharer = sharer,
        )
    }
}

@Composable
private fun LoadingScreen() {
    Box(Modifier.fillMaxSize().background(Paper), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CircularProgressIndicator(color = Ink, strokeWidth = 2.dp)
            Text("Waking your pet…", color = InkMuted, fontSize = 14.sp)
        }
    }
}

@Composable
internal fun ErrorScreen(
    message: String,
    accessEnded: Boolean,
    onRetry: () -> Unit,
    onSignInAgain: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Paper), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Text(
                if (accessEnded) "GitHub signed you out" else "Could not fetch data",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink,
            )
            Text(
                if (accessEnded) "Your pet is safe. Sign in again to see it." else message,
                fontSize = 13.sp,
                color = InkMuted,
            )
            Button(
                onClick = if (accessEnded) onSignInAgain else onRetry,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Paper),
            ) {
                Text(if (accessEnded) "Sign in again" else "Retry")
            }
            if (!accessEnded) {
                TextButton(onClick = onSignInAgain) { Text("Sign in again", color = InkMuted) }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun MainContent(
    state: UiState,
    onRetryBadges: () -> Unit,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit = {},
    onRefreshErrorShown: () -> Unit = {},
    onGoalsChange: (List<Goal>) -> Unit = {},
    onXpGainShown: () -> Unit = {},
    onCelebrationShown: () -> Unit = {},
    onHatchingShown: () -> Unit = {},
    sharer: ImageSharer = ImageSharer {},
) {
    var activeTabName by rememberSaveable { mutableStateOf(Tab.HOME.name) }
    val activeTab = Tab.entries.firstOrNull { it.name == activeTabName } ?: Tab.HOME
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.refreshError) {
        if (state.refreshError != null) {
            snackbar.showSnackbar("Couldn't refresh: ${state.refreshError}")
            onRefreshErrorShown()
        }
    }

    val user = state.user ?: MockData.user
    var openedName by rememberSaveable { mutableStateOf<String?>(null) }
    val opened = Cover.entries.firstOrNull { it.name == openedName }
    // The tabs aren't there while the egg hatches, so nothing on Home plays unseen behind it.
    val cover = if (state.celebration?.hatched == true) Cover.HATCHING else opened
    fun leaveHatching(next: Cover?) {
        openedName = next?.name
        onHatchingShown()
    }
    BackHandler(enabled = cover != null && cover == opened) { openedName = null }
    Crossfade(cover) { shown ->
        when (shown) {
            Cover.HATCHING -> HatchScreen(
                state = state.appState,
                onShowCard = { leaveHatching(Cover.CARD) },
                onDone = { leaveHatching(null) },
            )
            Cover.CARD -> PetCardScreen(
                state = state.appState,
                user = user,
                level = state.xp?.level,
                sharer = sharer,
                onClose = { openedName = null },
            )
            null -> Tabs(
                state, user, snackbar, activeTab, { activeTabName = it.name },
                onRetryBadges, onSignOut, onRefresh, onGoalsChange, onXpGainShown, onCelebrationShown,
                onOpen = { openedName = it.name },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(
    state: UiState,
    user: User,
    snackbar: SnackbarHostState,
    activeTab: Tab,
    onTabSelected: (Tab) -> Unit,
    onRetryBadges: () -> Unit,
    onSignOut: () -> Unit,
    onRefresh: () -> Unit,
    onGoalsChange: (List<Goal>) -> Unit,
    onXpGainShown: () -> Unit,
    onCelebrationShown: () -> Unit,
    onOpen: (Cover) -> Unit,
) {
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            OctopetTabBar(activeTab, onTabSelected)
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            when (activeTab) {
                Tab.HOME    -> HomeScreen(
                    state = state.appState,
                    grid = state.grid,
                    user = user,
                    activity = state.activity,
                    freshness = state.freshness,
                    xpCard = {
                        XpCard(state.xp, state.xpGain, state.xpFailed, onXpGainShown, Modifier.padding(horizontal = 16.dp))
                    },
                    celebration = state.celebration,
                    onCelebrationShown = onCelebrationShown,
                    levelUp = state.xpGain?.newLevel,
                    onShowCard = { onOpen(Cover.CARD) },
                )
                Tab.GOALS   -> GoalsScreen(state.goals, state.appState.stats, onGoalsChange)
                Tab.BADGES  -> BadgesScreen(state = state.badges, onRetry = onRetryBadges)
                Tab.PROFILE -> ProfileScreen(
                    state = state.appState,
                    badges = state.badges,
                    grid = state.grid,
                    user = user,
                    onSignOut = onSignOut,
                    onShowCard = { onOpen(Cover.CARD) },
                    onReplayHatching = { onOpen(Cover.HATCHING) },
                )
            }
        }
    }
}

@Composable
private fun OctopetTabBar(activeTab: Tab, onTabSelected: (Tab) -> Unit) {
    data class TabItem(val tab: Tab, val label: String, val icon: String)
    val tabs = listOf(
        TabItem(Tab.HOME,    "Home",    "⌂"),
        TabItem(Tab.GOALS,   "Goals",   "◎"),
        TabItem(Tab.BADGES,  "Badges",  "✦"),
        TabItem(Tab.PROFILE, "Profile", "○"),
    )

    NavigationBar(
        containerColor = Paper.copy(alpha = 0.94f),
        tonalElevation = 0.dp,
    ) {
        tabs.forEach { item ->
            val selected = activeTab == item.tab
            NavigationBarItem(
                selected = selected,
                onClick = { onTabSelected(item.tab) },
                icon = {
                    Text(item.icon, fontSize = 20.sp, color = if (selected) Ink else InkMuted)
                },
                label = {
                    Text(
                        item.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Ink else InkMuted,
                        letterSpacing = 0.2.sp,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Ink,
                    indicatorColor = MossSoft,
                ),
            )
        }
    }
}
