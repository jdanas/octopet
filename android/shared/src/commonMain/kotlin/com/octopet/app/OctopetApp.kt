package com.octopet.app

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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

enum class Tab(val label: String, val icon: String) {
    HOME("Home", "⌂"), GOALS("Goals", "◎"), BADGES("Badges", "✦"), PROFILE("Profile", "○")
}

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
        !state.onboarded    -> OnboardingScreen(uiState = state, onStartOAuth = vm::startOAuth, onStartDemo = vm::startDemo)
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
            onSignOut = if (state.demo) vm::leaveDemo else vm::signOut,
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

    val user = state.user ?: return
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
            null -> TabScaffold(
                activeTab = activeTab,
                onTabSelected = { activeTabName = it.name },
                isRefreshing = state.isRefreshing,
                onRefresh = onRefresh,
                snackbar = snackbar,
                onLeaveDemo = onSignOut.takeIf { state.demo },
            ) {
                when (activeTab) {
                    Tab.HOME    -> HomeScreen(
                        state = state.appState,
                        grid = state.grid,
                        user = user,
                        activity = state.activity,
                        freshness = state.freshness,
                        celebration = state.celebration,
                        levelUp = state.xpGain?.newLevel,
                        onCelebrationShown = onCelebrationShown,
                        onShowCard = { openedName = Cover.CARD.name },
                        xpCard = { XpCard(state.xp, state.xpGain, state.xpFailed, onXpGainShown) },
                    )
                    Tab.GOALS   -> GoalsScreen(state.goals, state.appState.stats, onGoalsChange)
                    Tab.BADGES  -> BadgesScreen(state.badges, onRetryBadges)
                    Tab.PROFILE -> ProfileScreen(
                        state = state.appState,
                        grid = state.grid,
                        badges = state.badges,
                        user = user,
                        demo = state.demo,
                        onSignOut = onSignOut,
                        onShowCard = { openedName = Cover.CARD.name },
                        onReplayHatching = { openedName = Cover.HATCHING.name },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabScaffold(
    activeTab: Tab,
    onTabSelected: (Tab) -> Unit,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    snackbar: SnackbarHostState,
    onLeaveDemo: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                if (onLeaveDemo != null) DemoBar(onLeaveDemo)
                TabBar(activeTab, onTabSelected)
            }
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding()),
            content = content,
        )
    }
}

@Composable
private fun TabBar(activeTab: Tab, onTabSelected: (Tab) -> Unit) {
    NavigationBar(containerColor = Paper.copy(alpha = 0.94f), tonalElevation = 0.dp) {
        Tab.entries.forEach { tab ->
            val selected = tab == activeTab
            val color = if (selected) Ink else InkMuted
            NavigationBarItem(
                selected = selected,
                onClick = { onTabSelected(tab) },
                icon = { Text(tab.icon, fontSize = 20.sp, color = color) },
                label = {
                    Text(
                        tab.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = color,
                        letterSpacing = 0.2.sp,
                    )
                },
                colors = NavigationBarItemDefaults.colors(indicatorColor = MossSoft),
            )
        }
    }
}
