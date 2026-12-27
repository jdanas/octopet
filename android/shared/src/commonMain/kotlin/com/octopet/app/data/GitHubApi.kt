package com.octopet.app.data

import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// Uses the engine each platform puts on the classpath: OkHttp on Android, URLSession on iOS.
val client = HttpClient()

// Uses `viewer` so no username is needed — works with both PAT and OAuth tokens
private val QUERY = """
    query(${"$"}from: DateTime!, ${"$"}to: DateTime!, ${"$"}monthFrom: DateTime!, ${"$"}monthTo: DateTime!) {
      viewer {
        databaseId
        name
        login
        createdAt
        contributionsCollection(from: ${"$"}from, to: ${"$"}to) {
          totalCommitContributions
          totalPullRequestContributions
          totalIssueContributions
          restrictedContributionsCount
          contributionCalendar {
            totalContributions
            weeks {
              contributionDays {
                contributionCount
                date
              }
            }
          }
        }
        thisMonth: contributionsCollection(from: ${"$"}monthFrom, to: ${"$"}monthTo) {
          totalPullRequestContributions
          totalIssueContributions
          totalPullRequestReviewContributions
        }
      }
    }
""".trimIndent()

data class GitHubData(
    val accountId: Long? = null,
    val username: String,
    val displayName: String,
    val joinedAt: String,
    val totalContributions: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val todayCount: Int,
    val thisWeekCount: Int,
    val thisMonthCount: Int,
    val commits: Int,
    val prs: Int,
    val issues: Int,
    // Opened since the 1st of the current calendar month, in the device time zone.
    val prsThisMonth: Int,
    val issuesThisMonth: Int,
    val reviewsThisMonth: Int,
    val grid: List<List<Int>>,
    val recentActivity: List<ActivityItem> = emptyList(),
    // Sum of contributions made on/after the user's Octopet sign-up date.
    val petContributions: Int = 0,
)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    // accessEnded: GitHub no longer accepts the token, so only signing in again helps.
    data class Error(val message: String, val accessEnded: Boolean = false) : ApiResult<Nothing>()
}

private val JOINED_FORMAT = LocalDate.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    year()
}

internal fun deviceTimeZone(): TimeZone = TimeZoneContext.System.currentTimeZone()

internal fun today(): LocalDate = Clock.System.now().toLocalDateTime(deviceTimeZone()).date

/** Midnight on the 1st of [now]'s calendar month in [zone]. */
internal fun startOfMonth(now: Instant, zone: TimeZone): Instant {
    val date = now.toLocalDateTime(zone).date
    return LocalDate(date.year, date.month, 1).atStartOfDayIn(zone)
}

internal class GitHubException(message: String, val status: Int? = null) : Exception(message)

/** Days in a row with contributions. Today only counts once it has some, and never breaks the run. */
internal fun currentStreak(days: Map<LocalDate, Int>, today: LocalDate): Int {
    fun active(daysAgo: Int) = (days[today.minus(daysAgo, DateTimeUnit.DAY)] ?: 0) > 0
    val latest = if (active(0)) 0 else 1
    return generateSequence(latest) { it + 1 }.takeWhile(::active).count()
}

/**
 * POSTs a GraphQL query and returns its `data` object. Throws on any failure, with a message that
 * says [what] was being fetched and the reason GitHub gave.
 */
internal suspend fun postGraphQl(
    token: String,
    what: String,
    query: String,
    variables: JsonObject = JsonObject(emptyMap()),
    http: HttpClient = client,
): JsonObject {
    val body = buildJsonObject {
        put("query", query)
        put("variables", variables)
    }
    val response = http.post("https://api.github.com/graphql") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(body.toString())
    }
    if (!response.status.isSuccess()) {
        val status = response.status.value
        val reason = try {
            Json.parseToJsonElement(response.bodyAsText()).jsonObject.stringOrNull("message")
        } catch (e: IllegalArgumentException) { null } // The body wasn't a JSON object.
        throw GitHubException("HTTP $status while loading $what" + reason?.let { ": $it" }.orEmpty(), status)
    }

    val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
    root["errors"]?.let { errors ->
        throw GitHubException(errors.jsonArray.first().jsonObject.stringOrNull("message") ?: "API error")
    }
    return root.obj("data")
}

/** [signupDate] gives the day the account with that login got its pet. */
suspend fun fetchGitHubData(
    token: String,
    http: HttpClient = client,
    today: LocalDate = today(),
    signupDate: suspend (login: String, accountId: Long?) -> LocalDate,
): ApiResult<GitHubData> =
    withContext(Dispatchers.Default) {
        try {
            // Rolling 12-month window — matches GitHub profile page
            val now = Clock.System.now()
            val windowStart = today.minus(364, DateTimeUnit.DAY)
            val variables = buildJsonObject {
                put("from", "${windowStart}T00:00:00Z")
                put("to",   "${today}T23:59:59Z")
                put("monthFrom", startOfMonth(now, deviceTimeZone()).toString())
                put("monthTo",   now.toString())
            }

            val user       = postGraphQl(token, "contributions", QUERY, variables, http).obj("viewer")
            val collection = user.obj("contributionsCollection")
            val thisMonth  = user.obj("thisMonth")
            val calendar   = collection.obj("contributionCalendar")
            val weeks      = calendar.getValue("weeks").jsonArray.map { week ->
                week.jsonObject.getValue("contributionDays").jsonArray.map { it.jsonObject }
            }

            // Flat day map (date → count) for streak/weekly calculations
            val dayMap = weeks.flatten().associate {
                LocalDate.parse(it.string("date")) to it.primitive("contributionCount").int
            }

            // Longest streak
            var longestStreak = 0
            var tempStreak    = 0
            for (date in dayMap.keys.sorted()) {
                if ((dayMap[date] ?: 0) > 0) tempStreak++ else tempStreak = 0
                if (tempStreak > longestStreak) longestStreak = tempStreak
            }

            fun countLastDays(days: Int) = (0 until days).sumOf { dayMap[today.minus(it, DateTimeUnit.DAY)] ?: 0 }

            val loginName = user.string("login")
            val accountId = user.longOrNull("databaseId")?.takeIf { it > 0L }

            // The pet keeps everything since sign-up, which can reach back past the 12-month window.
            val signedUp = signupDate(loginName, accountId)
            val petDays  = if (signedUp < windowStart) {
                fetchDays(token, (signedUp.year..windowStart.year).toList(), http) + dayMap
            } else dayMap

            ApiResult.Success(
                GitHubData(
                    accountId          = accountId,
                    username           = loginName,
                    displayName        = user.stringOrNull("name")?.ifBlank { null } ?: loginName,
                    joinedAt           = LocalDate.Formats.ISO.parseOrNull(user.string("createdAt").take(10))
                        ?.format(JOINED_FORMAT).orEmpty(),
                    totalContributions = calendar.primitive("totalContributions").int,
                    currentStreak      = currentStreak(dayMap, today),
                    longestStreak      = longestStreak,
                    todayCount         = countLastDays(1),
                    thisWeekCount      = countLastDays(7),
                    thisMonthCount     = countLastDays(30),
                    commits            = collection.primitive("totalCommitContributions").int,
                    prs                = collection.primitive("totalPullRequestContributions").int,
                    issues             = collection.primitive("totalIssueContributions").int,
                    prsThisMonth       = thisMonth.primitive("totalPullRequestContributions").int,
                    issuesThisMonth    = thisMonth.primitive("totalIssueContributions").int,
                    reviewsThisMonth   = thisMonth.primitive("totalPullRequestReviewContributions").int,
                    grid               = weeks.map { days -> days.map { it.primitive("contributionCount").int } },
                    recentActivity     = fetchRecentActivity(loginName, token, http),
                    // Contributions made on/after the Octopet sign-up date — historical commits don't count.
                    petContributions   = petDays.entries.sumOf { (date, count) -> if (date >= signedUp) count else 0 },
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(e.message ?: "Unknown error", accessEnded = (e as? GitHubException)?.status == 401)
        }
    }

/** Contributions per day for whole calendar [years]. */
internal suspend fun fetchDays(token: String, years: List<Int>, http: HttpClient): Map<LocalDate, Int> = buildMap {
    for (chunk in years.chunked(YEARS_PER_QUERY)) {
        val calendars = postGraphQl(token, "contribution history", calendarQuery(chunk), http = http).obj("viewer")
        for (year in chunk) {
            for (week in calendars.obj("y$year").obj("contributionCalendar").getValue("weeks").jsonArray) {
                for (day in week.jsonObject.getValue("contributionDays").jsonArray) {
                    put(LocalDate.parse(day.jsonObject.string("date")), day.jsonObject.primitive("contributionCount").int)
                }
            }
        }
    }
}

// ── Recent activity via REST Events API ─────────────────────────────────────

private const val ACTIVITY_SHOWN = 3
// GitHub also reports edits, labels and assignments, which aren't news.
private val SHOWN_ACTIONS = setOf("opened", "reopened", "closed", "merged")

internal suspend fun fetchRecentActivity(
    username: String,
    token: String,
    http: HttpClient = client,
): List<ActivityItem> {
    return try {
        val response = http.get("https://api.github.com/users/$username/events?per_page=100") {
            bearerAuth(token)
            accept(ContentType("application", "vnd.github+json"))
        }
        if (!response.status.isSuccess()) return emptyList()

        val now = Clock.System.now()
        Json.parseToJsonElement(response.bodyAsText()).jsonArray
            .mapNotNull { activityEvent(it.jsonObject) }
            // Opening and merging a pull request are two events, but one line is enough.
            .distinctBy { it.detailUrl ?: it }
            .take(ACTIVITY_SHOWN)
            .let { events ->
                coroutineScope { events.map { async { it.toItem(token, http, now) } }.awaitAll() }
            }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { emptyList() }
}

/** An event before its text is known, because GitHub leaves titles and commit messages out of events. */
private data class ActivityEvent(
    val kind: ActivityKind,
    val repo: String,
    val text: String?,
    val fallback: String,
    val detailUrl: String?,
    val createdAt: String,
) {
    suspend fun toItem(token: String, http: HttpClient, now: Instant) = ActivityItem(
        kind    = kind,
        repo    = repo.substringAfter("/"),
        message = text ?: detailUrl?.let { fetchText(it, token, http) } ?: fallback,
        timeAgo = relativeTime(createdAt, now),
    )

    private suspend fun fetchText(url: String, token: String, http: HttpClient): String? = try {
        val response = http.get(url) {
            bearerAuth(token)
            accept(ContentType("application", "vnd.github+json"))
        }
        if (!response.status.isSuccess()) null else {
            val detail = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            detail.stringOrNull("title") ?: detail.objOrNull("commit")?.stringOrNull("message")?.lines()?.first()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { null }
}

private fun activityEvent(event: JsonObject): ActivityEvent? {
    val repo    = event.objOrNull("repo")?.stringOrNull("name") ?: return null
    val payload = event.objOrNull("payload") ?: return null
    val created = event.stringOrNull("created_at").orEmpty()

    fun titled(kind: ActivityKind, key: String, name: String): ActivityEvent? {
        if (payload.stringOrNull("action") !in SHOWN_ACTIONS) return null
        val subject = payload.objOrNull(key) ?: return null
        val number  = subject.stringOrNull("number")
        return ActivityEvent(
            kind, repo, subject.stringOrNull("title"), if (number == null) name else "$name #$number",
            subject.stringOrNull("url"), created,
        )
    }
    return when (event.stringOrNull("type")) {
        "PushEvent" -> ActivityEvent(
            kind      = ActivityKind.COMMIT,
            repo      = repo,
            text      = null,
            fallback  = payload.stringOrNull("ref")?.let { "Pushed to ${it.removePrefix("refs/heads/")}" } ?: "Pushed commits",
            detailUrl = payload.stringOrNull("head")?.let { "https://api.github.com/repos/$repo/commits/$it" },
            createdAt = created,
        )
        "PullRequestEvent" -> titled(ActivityKind.PR, "pull_request", "Pull request")
        "IssuesEvent"      -> titled(ActivityKind.ISSUE, "issue", "Issue")
        else -> null
    }
}

internal fun relativeTime(iso: String, now: Instant): String {
    val minutes = (now - (Instant.parseOrNull(iso) ?: return "?")).inWholeMinutes
    return when {
        minutes < 60   -> "${minutes}m"
        minutes < 1440 -> "${minutes / 60}h"
        else           -> "${minutes / 1440}d"
    }
}

// ── JSON helpers ─────────────────────────────────────────────────────────────

internal fun JsonObject.obj(key: String): JsonObject = getValue(key).jsonObject
internal fun JsonObject.objOrNull(key: String): JsonObject? = get(key) as? JsonObject
internal fun JsonObject.primitive(key: String): JsonPrimitive = getValue(key).jsonPrimitive
internal fun JsonObject.string(key: String): String = primitive(key).content
internal fun JsonObject.stringOrNull(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.longOrNull(key: String): Long? =
    (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
