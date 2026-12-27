package com.octopet.app.data

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val SNAPSHOT_VERSION = 1

/**
 * The last GitHub data shown for the signed-in account, kept so the app can open straight to the
 * pet. Recent activity is left out because it holds private repository names and commit titles.
 */
data class Snapshot(
    val username: String,
    val displayName: String,
    val joinedAt: String,
    val stats: Stats,
    val todayCount: Int,
    val petContributions: Int,
    val grid: List<List<Int>>,
    val savedOn: LocalDate,
) {
    /** On an earlier day's snapshot, today's contributions count as 0 so the pet doesn't praise yesterday's work. */
    fun moodOn(today: LocalDate): PetMood = moodFor(
        todayCount = if (savedOn == today) todayCount else 0,
        currentStreak = stats.currentStreak,
        thisWeek = stats.thisWeek,
    )
}

/** Whether Home is showing fresh GitHub data or a saved snapshot while refreshing behind it. */
sealed interface DataFreshness {
    data object Live : DataFreshness
    data class Cached(val savedOn: LocalDate, val offline: Boolean = false) : DataFreshness
}

private val SNAPSHOT_MONTHS = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

/** Formats a date like 2026-12-25 as "25 Dec". */
internal fun formatSnapshotDate(date: LocalDate): String {
    val (_, month, day) = date.toString().split("-").map { it.toInt() }
    return "$day ${SNAPSHOT_MONTHS[month - 1]}"
}

internal fun offlineMessage(savedOn: LocalDate): String =
    "Couldn't reach GitHub. Showing your pet from ${formatSnapshotDate(savedOn)}."

internal fun moodFor(todayCount: Int, currentStreak: Int, thisWeek: Int): PetMood = when {
    todayCount >= 6                     -> PetMood.EXCITED
    todayCount > 0                      -> PetMood.HAPPY
    currentStreak > 0                   -> PetMood.NEUTRAL
    thisWeek == 0 && currentStreak == 0 -> PetMood.SLEEPING
    else                                -> PetMood.HUNGRY
}

internal fun Snapshot.encode(): String = buildJsonObject {
    put("v", SNAPSHOT_VERSION)
    put("username", username)
    put("displayName", displayName)
    put("joinedAt", joinedAt)
    put("savedOn", savedOn.toString())
    put("todayCount", todayCount)
    put("petContributions", petContributions)
    put("totalContributions", stats.totalContributions)
    put("currentStreak", stats.currentStreak)
    put("longestStreak", stats.longestStreak)
    put("thisWeek", stats.thisWeek)
    put("thisMonth", stats.thisMonth)
    put("commits", stats.commits)
    put("prs", stats.prs)
    put("issues", stats.issues)
    put("prsThisMonth", stats.prsThisMonth)
    put("issuesThisMonth", stats.issuesThisMonth)
    put("reviewsThisMonth", stats.reviewsThisMonth)
    put("grid", JsonArray(grid.map { week -> JsonArray(week.map(::JsonPrimitive)) }))
}.toString()

internal fun decodeSnapshot(text: String): Snapshot? {
    val root = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        null
    } ?: return null

    fun str(key: String): String? =
        (root[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun nonNegInt(key: String): Int? =
        (root[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it >= 0 }

    if (nonNegInt("v") != SNAPSHOT_VERSION) return null
    val username = str("username")?.takeIf { it.isNotBlank() } ?: return null
    val displayName = str("displayName")?.takeIf { it.isNotBlank() } ?: return null
    val joinedAt = str("joinedAt") ?: return null
    val savedOn = str("savedOn")?.let { LocalDate.Formats.ISO.parseOrNull(it) } ?: return null
    val todayCount = nonNegInt("todayCount") ?: return null
    val petContributions = nonNegInt("petContributions") ?: return null

    val stats = Stats(
        totalContributions = nonNegInt("totalContributions") ?: return null,
        currentStreak      = nonNegInt("currentStreak") ?: return null,
        longestStreak      = nonNegInt("longestStreak") ?: return null,
        thisWeek           = nonNegInt("thisWeek") ?: return null,
        thisMonth          = nonNegInt("thisMonth") ?: return null,
        commits            = nonNegInt("commits") ?: return null,
        prs                = nonNegInt("prs") ?: return null,
        issues             = nonNegInt("issues") ?: return null,
        prsThisMonth       = nonNegInt("prsThisMonth") ?: return null,
        issuesThisMonth    = nonNegInt("issuesThisMonth") ?: return null,
        reviewsThisMonth   = nonNegInt("reviewsThisMonth") ?: return null,
    )

    val gridJson = root["grid"] as? JsonArray ?: return null
    val grid = gridJson.map { weekEl ->
        val weekArr = weekEl as? JsonArray ?: return null
        weekArr.map { dayEl ->
            (dayEl as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it >= 0 } ?: return null
        }
    }

    return Snapshot(
        username = username,
        displayName = displayName,
        joinedAt = joinedAt,
        stats = stats,
        todayCount = todayCount,
        petContributions = petContributions,
        grid = grid,
        savedOn = savedOn,
    )
}
