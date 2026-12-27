package com.octopet.app.data

/** What the badge rules look at, for the whole account history. Dates are ISO "yyyy-MM-dd" strings. */
data class BadgeHistory(
    val dailyContributions: Map<String, Int>,
    val mergedPrs: Int,
    val reviewedPrs: Int,
    val publicContributions: Int,
    val languages: Set<String>,
    // Local date of the first commit found in each time window, or null if there is none.
    val firstNightCommit: String?,
    val firstEarlyCommit: String?,
    val petSignupDate: String,
    // False while the slow commit searches are still running, or if GitHub refused them.
    val publicCommitsCounted: Boolean = true,
    val commitsScanned: Boolean = true,
)

// Git writes the time in the author's own time zone, as in 2026-03-20T02:35:26+08:00, so the hour is used as it is.
internal fun isNightCommit(authoredAt: String) = hourOf(authoredAt) < 4
internal fun isEarlyCommit(authoredAt: String) = hourOf(authoredAt) in 4..5
private fun hourOf(timestamp: String) = timestamp.substring(11, 13).toInt()

/** Days since 1970-01-01 for an ISO date, so consecutive days differ by exactly 1. */
internal fun epochDay(date: String): Int {
    val (year, month, day) = date.split("-").map { it.toInt() }
    val y = if (month <= 2) year - 1 else year
    val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
    return 365 * y + y / 4 - y / 100 + y / 400 + dayOfYear - 719_468
}

internal val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

internal fun badgeDate(date: String): String {
    val (year, month, day) = date.split("-").map { it.toInt() }
    return "${MONTHS[month - 1]} $day, $year"
}

internal fun dateTotalReached(days: Map<String, Int>, target: Int): String? {
    var total = 0
    for ((date, count) in days.entries.sortedBy { it.key }) {
        total += count
        if (total >= target) return date
    }
    return null
}

internal fun dateStreakReached(days: Map<String, Int>, length: Int): String? {
    var run = 0
    var previous: Int? = null
    for ((date, count) in days.entries.sortedBy { it.key }) {
        if (count == 0) continue
        val day = epochDay(date)
        run = if (previous == day - 1) run + 1 else 1
        previous = day
        if (run >= length) return date
    }
    return null
}

fun computeBadges(h: BadgeHistory): List<Badge> {
    val days    = h.dailyContributions
    val petDays = days.filterKeys { it >= h.petSignupDate }

    fun dated(id: String, name: String, desc: String, icon: BadgeIcon, date: String?) =
        Badge(id, name, desc, icon, earned = date != null, date = date?.let(::badgeDate))

    fun counted(id: String, name: String, desc: String, icon: BadgeIcon, count: Int, target: Int) =
        Badge(id, name, desc, icon, earned = count >= target)

    fun Badge.uncheckedUnless(done: Boolean) = copy(unchecked = !earned && !done)

    return listOf(
        dated("first_commit",  "First Commit",      "Made your first contribution",    BadgeIcon.SEED,      dateTotalReached(days, 1)),
        dated("week_streak",   "Week Warrior",      "7 days in a row",                 BadgeIcon.FLAME,     dateStreakReached(days, 7)),
        dated("twenty_streak", "Consistency Champ", "20 day streak",                   BadgeIcon.FLAME2,    dateStreakReached(days, 20)),
        dated("century",       "Century Club",      "100 contributions",               BadgeIcon.TROPHY,    dateTotalReached(days, 100)),
        counted("pr_pro",      "PR Pro",            "Merged 25 pull requests",         BadgeIcon.MERGE,     h.mergedPrs, 25),
        dated("night_owl",     "Night Owl",         "Commit between midnight and 4am", BadgeIcon.MOON,      h.firstNightCommit).uncheckedUnless(h.commitsScanned),
        counted("open_source", "Open Source Hero",  "10 contributions to public repos", BadgeIcon.HEART,    h.publicContributions, 10).uncheckedUnless(h.publicCommitsCounted),
        counted("polyglot",    "Polyglot",          "Contribute in 5 languages",       BadgeIcon.GLOBE,     h.languages.size, 5),
        dated("marathon",      "Marathon",          "50 day streak",                   BadgeIcon.LIGHTNING, dateStreakReached(days, 50)),
        dated("early_bird",    "Early Bird",        "Commit between 4am and 6am",      BadgeIcon.SUN,       h.firstEarlyCommit).uncheckedUnless(h.commitsScanned),
        dated("elder",         "Elder Pet",         "Hatch all 5 pet stages",          BadgeIcon.CROWN,     dateTotalReached(petDays, PetStage.ELDER.minContribs)),
        counted("reviewer",    "Code Reviewer",     "Review 20 PRs",                   BadgeIcon.EYE,       h.reviewedPrs, 20),
    )
}
