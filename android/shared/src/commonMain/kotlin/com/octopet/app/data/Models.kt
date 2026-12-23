package com.octopet.app.data

import kotlinx.datetime.LocalDate

// ── Pet system ───────────────────────────────────────────────

enum class PetFamily { OCTO, ROBO, SLIME }

// Per-user mystery-box state. Created once at first OAuth sign-in and kept across sign-outs.
data class PetProfile(
    val signupDate: LocalDate,
    val variantSeed: Long,
)

enum class PetStage(val label: String, val minContribs: Int) {
    EGG("egg", 0),
    SPROUT("sprout", 10),
    HATCHLING("hatchling", 50),
    FLEDGLING("fledgling", 200),
    ELDER("elder", 500),
}

enum class PetMood { HAPPY, NEUTRAL, HUNGRY, SLEEPING, EXCITED }

fun stageForContribs(total: Int): PetStage =
    PetStage.entries.lastOrNull { total >= it.minContribs } ?: PetStage.EGG

val PetStage.moodMessage: Map<PetMood, String>
    get() = mapOf(
        PetMood.HAPPY    to "Just shipped some commits. I feel great!",
        PetMood.NEUTRAL  to "Hey — show me some code today?",
        PetMood.HUNGRY   to "I'm getting hungry... feed me commits!",
        PetMood.SLEEPING to "zzz... code a bit, I'll wake up.",
        PetMood.EXCITED  to "LET'S GO! You're on fire today!",
    )

// ── User & stats ─────────────────────────────────────────────

data class User(
    val username: String,
    val displayName: String,
    val joinedAt: String,
)

data class Stats(
    val totalContributions: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val thisWeek: Int,
    val thisMonth: Int,
    val commits: Int,
    val prs: Int,
    val issues: Int,
    // Current calendar month — `prs` and `issues` above cover the last 12 months.
    val prsThisMonth: Int,
    val issuesThisMonth: Int,
    val reviewsThisMonth: Int,
)

// ── Goals ────────────────────────────────────────────────────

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

/** At most one per [kind]. */
data class Goal(val kind: GoalKind, val target: Int)

val DEFAULT_GOALS = listOf(
    GoalKind.WEEK_CONTRIBUTIONS, GoalKind.STREAK, GoalKind.MONTH_PRS, GoalKind.MONTH_ISSUES,
).map { Goal(it, it.suggestedTarget) }

/** Adds [goal], or changes the target of the one with the same kind. */
fun List<Goal>.with(goal: Goal): List<Goal> =
    if (any { it.kind == goal.kind }) map { if (it.kind == goal.kind) goal else it } else this + goal

/** For storage, such as "STREAK=30,MONTH_PRS=8". */
internal fun List<Goal>.encode(): String = joinToString(",") { "${it.kind.name}=${it.target}" }

/** Skips anything it can't read, such as a kind saved by a newer version. */
internal fun decodeGoals(text: String): List<Goal> = text.split(",").mapNotNull { entry ->
    val kind   = GoalKind.entries.find { it.name == entry.substringBefore("=") }
    val target = entry.substringAfter("=").toIntOrNull()
    if (kind != null && target != null && target > 0) Goal(kind, target) else null
}

// ── Badges ───────────────────────────────────────────────────

enum class BadgeIcon {
    SEED, FLAME, FLAME2, TROPHY, MERGE, MOON, GLOBE,
    LIGHTNING, SUN, CROWN, HEART, EYE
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

// ── Activity feed ────────────────────────────────────────────

enum class ActivityKind { COMMIT, PR, ISSUE }

data class ActivityItem(
    val kind: ActivityKind,
    val repo: String,
    val message: String,
    val timeAgo: String,
)

// ── App state ────────────────────────────────────────────────

data class AppState(
    val family: PetFamily = PetFamily.OCTO,
    val stage: PetStage = PetStage.EGG,
    val mood: PetMood = PetMood.HAPPY,
    val stats: Stats = MockData.stats,
    val onboarded: Boolean = false,
    // Contributions made on/after the user's Octopet sign-up date — drives stage progression.
    val petContributions: Int = 0,
    // Seed for per-user color/accent variation. 0 = default palette.
    val variantSeed: Long = 0L,
)
