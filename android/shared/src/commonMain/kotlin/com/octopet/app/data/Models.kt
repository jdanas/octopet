package com.octopet.app.data

import kotlinx.datetime.LocalDate

/** Made at the first sign-in and kept across sign-outs. */
data class PetProfile(
    val signupDate: LocalDate,
    val variantSeed: Long,
)

enum class PetStage(val label: String, val minContribs: Int) {
    EGG("egg", 0),
    SPROUT("sprout", 10),
    HATCHLING("hatchling", 50),
    FLEDGLING("fledgling", 200),
    ELDER("elder", 500);

    val title get() = "Stage ${ordinal + 1} · $label"
    val next get() = entries.getOrNull(ordinal + 1)

    fun progressTo(next: PetStage, contributions: Int): Float =
        (contributions - minContribs).toFloat() / (next.minContribs - minContribs)
}

enum class PetMood { HAPPY, NEUTRAL, HUNGRY, SLEEPING, EXCITED }

fun stageForContribs(total: Int): PetStage =
    PetStage.entries.lastOrNull { total >= it.minContribs } ?: PetStage.EGG

data class User(
    val username: String,
    val displayName: String,
    val joinedAt: String,
) {
    val firstName get() = displayName.substringBefore(" ")
}

data class Stats(
    val totalContributions: Int = 0,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val thisWeek: Int = 0,
    val thisMonth: Int = 0,
    val commits: Int = 0,
    val prs: Int = 0,
    val issues: Int = 0,
    // This calendar month. `prs` and `issues` above cover the last 12 months.
    val prsThisMonth: Int = 0,
    val issuesThisMonth: Int = 0,
    val reviewsThisMonth: Int = 0,
)

/** What a goal can count. Saved by [name], so renaming an entry loses people's goals. */
enum class GoalKind(val label: String, val unit: String, val period: String, val suggestedTarget: Int) {
    WEEK_CONTRIBUTIONS("Weekly contributions", "contributions", "last 7 days", 40),
    STREAK("Streak", "days", "in a row", 30),
    MONTH_PRS("Pull requests", "PRs", "this month", 8),
    MONTH_ISSUES("Issues opened", "issues", "this month", 10),
    MONTH_REVIEWS("Code reviews", "reviews", "this month", 5);

    fun progress(stats: Stats): Int = when (this) {
        WEEK_CONTRIBUTIONS -> stats.thisWeek
        STREAK             -> stats.currentStreak
        MONTH_PRS          -> stats.prsThisMonth
        MONTH_ISSUES       -> stats.issuesThisMonth
        MONTH_REVIEWS      -> stats.reviewsThisMonth
    }
}

data class Goal(val kind: GoalKind, val target: Int)

val DEFAULT_GOALS = listOf(
    GoalKind.WEEK_CONTRIBUTIONS, GoalKind.STREAK, GoalKind.MONTH_PRS, GoalKind.MONTH_ISSUES,
).map { Goal(it, it.suggestedTarget) }

fun List<Goal>.with(goal: Goal): List<Goal> =
    if (any { it.kind == goal.kind }) map { if (it.kind == goal.kind) goal else it } else this + goal

internal fun List<Goal>.encode(): String = joinToString(",") { "${it.kind.name}=${it.target}" }

/** Skips anything it can't read, such as a kind saved by a newer version. */
internal fun decodeGoals(text: String): List<Goal> = text.split(",").mapNotNull { entry ->
    val kind   = GoalKind.entries.find { it.name == entry.substringBefore("=") }
    val target = entry.substringAfter("=").toIntOrNull()
    if (kind != null && target != null && target > 0) Goal(kind, target) else null
}

enum class BadgeIcon(val emoji: String) {
    SEED("🌱"), FLAME("🔥"), FLAME2("💥"), TROPHY("🏆"), MERGE("⟲"), MOON("🌙"), GLOBE("🌐"),
    LIGHTNING("⚡"), SUN("☀️"), CROWN("👑"), HEART("❤️"), EYE("👁")
}

data class Badge(
    val id: String,
    val name: String,
    val desc: String,
    val icon: BadgeIcon,
    val earned: Boolean,
    val date: String? = null,
    // GitHub hasn't given enough data yet to say whether this is earned.
    val unchecked: Boolean = false,
)

sealed interface BadgesState {
    data object Loading : BadgesState
    data class Loaded(val badges: List<Badge>) : BadgesState
    data class Failed(val message: String) : BadgesState
}

enum class ActivityKind { COMMIT, PR, ISSUE }

data class ActivityItem(
    val kind: ActivityKind,
    val repo: String,
    val message: String,
    val timeAgo: String,
)

data class AppState(
    val stage: PetStage = PetStage.EGG,
    val mood: PetMood = PetMood.HAPPY,
    val stats: Stats = Stats(),
    // Since the Octopet sign-up. The stage depends on this, so older work never hatches the egg.
    val petContributions: Int = 0,
    // Picks the pet's colors. 0 is the default palette.
    val variantSeed: Long = 0L,
)
