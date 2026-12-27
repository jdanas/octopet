package com.octopet.app

import com.octopet.app.data.*

/** A signed-in screen filled with [DemoData], so people and app reviewers can look around without a GitHub account. */
internal fun demoState(): UiState {
    fun commit(id: String, title: String, lines: Int, timeAgo: String): ScoredCommit {
        val score = CommitScore(commitKind(title), lines)
        return ScoredCommit(id, title, "pixel-garden", score, score.xp, timeAgo)
    }
    val badges = computeBadges(
        BadgeHistory(
            dailyContributions  = mapOf("2026-03-02" to 60, "2026-03-03" to 60),
            mergedPrs           = DemoData.stats.prs,
            reviewedPrs         = DemoData.stats.reviewsThisMonth,
            publicContributions = 15,
            languages           = setOf("Kotlin", "Swift", "TypeScript", "Python", "Go"),
            firstNightCommit    = "2026-03-10",
            firstEarlyCommit    = null,
            petSignupDate       = "2026-03-01",
        ),
    )
    return UiState(
        onboarded = true,
        demo      = true,
        user      = DemoData.user,
        grid      = DemoData.generateContributionGrid(),
        appState  = AppState(
            stage            = stageForContribs(DEMO_CONTRIBUTIONS),
            mood             = PetMood.HAPPY,
            stats            = DemoData.stats,
            petContributions = DEMO_CONTRIBUTIONS,
            variantSeed      = 42L,
        ),
        activity  = listOf(
            ActivityItem(ActivityKind.COMMIT, "pixel-garden", "feat: water the plants at night", "2h"),
            ActivityItem(ActivityKind.PR, "pixel-garden", "Add a weather forecast", "1d"),
            ActivityItem(ActivityKind.ISSUE, "pixel-garden", "Sunflowers grow sideways", "3d"),
        ),
        badges    = BadgesState.Loaded(badges),
        xp        = XpProgress(
            total  = 420,
            recent = listOf(
                commit("d1", "feat: water the plants at night", 85, "2h"),
                commit("d2", "fix: stop the rain from freezing", 24, "1d"),
                commit("d3", "docs: explain the seasons", 12, "2d"),
            ),
        ),
    )
}

private const val DEMO_CONTRIBUTIONS = 84
