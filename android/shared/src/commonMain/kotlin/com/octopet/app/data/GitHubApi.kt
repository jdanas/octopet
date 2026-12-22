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
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format
import kotlinx.datetime.format.char
import kotlinx.datetime.minus
import kotlinx.datetime.todayIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

// Uses the engine each platform puts on the classpath: OkHttp on Android, URLSession on iOS.
val client = HttpClient()

// Uses `viewer` so no username is needed — works with both PAT and OAuth tokens
private val QUERY = """
    query(${"$"}from: DateTime!, ${"$"}to: DateTime!) {
      viewer {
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
      }
    }
""".trimIndent()

data class GitHubData(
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
    val grid: List<List<Int>>,
    val recentActivity: List<ActivityItem> = emptyList(),
    // Sum of contributions made on/after the user's Octopet sign-up date.
    val petContributions: Int = 0,
)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val message: String) : ApiResult<Nothing>()
}

private val JOINED_FORMAT = LocalDate.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    year()
}

internal fun today(): LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())

suspend fun fetchGitHubData(
    token: String,
    signupDate: LocalDate,
    http: HttpClient = client,
    today: LocalDate = today(),
): ApiResult<GitHubData> =
    withContext(Dispatchers.Default) {
        try {
            // Rolling 12-month window — matches GitHub profile page
            val body = buildJsonObject {
                put("query", QUERY)
                putJsonObject("variables") {
                    put("from", "${today.minus(364, DateTimeUnit.DAY)}T00:00:00Z")
                    put("to",   "${today}T23:59:59Z")
                }
            }

            val response = http.post("https://api.github.com/graphql") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(body.toString())
            }
            if (!response.status.isSuccess()) return@withContext ApiResult.Error("HTTP ${response.status.value}")

            val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
            root["errors"]?.let { errors ->
                val msg = errors.jsonArray.first().jsonObject.stringOrNull("message") ?: "API error"
                return@withContext ApiResult.Error(msg)
            }

            val user       = root.obj("data").obj("viewer")
            val collection = user.obj("contributionsCollection")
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
            // Current streak (walk back from today)
            var currentStreak = 0
            while ((dayMap[today.minus(currentStreak, DateTimeUnit.DAY)] ?: 0) > 0) currentStreak++

            fun countLastDays(days: Int) = (0 until days).sumOf { dayMap[today.minus(it, DateTimeUnit.DAY)] ?: 0 }

            val loginName = user.string("login")

            ApiResult.Success(
                GitHubData(
                    username           = loginName,
                    displayName        = user.stringOrNull("name")?.ifBlank { null } ?: loginName,
                    joinedAt           = LocalDate.Formats.ISO.parseOrNull(user.string("createdAt").take(10))
                        ?.format(JOINED_FORMAT).orEmpty(),
                    totalContributions = calendar.primitive("totalContributions").int,
                    currentStreak      = currentStreak,
                    longestStreak      = longestStreak,
                    todayCount         = countLastDays(1),
                    thisWeekCount      = countLastDays(7),
                    thisMonthCount     = countLastDays(30),
                    commits            = collection.primitive("totalCommitContributions").int,
                    prs                = collection.primitive("totalPullRequestContributions").int,
                    issues             = collection.primitive("totalIssueContributions").int,
                    grid               = weeks.map { days -> days.map { it.primitive("contributionCount").int } },
                    recentActivity     = fetchRecentActivity(loginName, token, http),
                    // Contributions made on/after the Octopet sign-up date — historical commits don't count.
                    petContributions   = dayMap.entries.sumOf { (date, count) -> if (date >= signupDate) count else 0 },
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ApiResult.Error(e.message ?: "Unknown error")
        }
    }

// ── Recent activity via REST Events API ─────────────────────────────────────

internal suspend fun fetchRecentActivity(
    username: String,
    token: String,
    http: HttpClient = client,
): List<ActivityItem> {
    return try {
        val response = http.get("https://api.github.com/users/$username/events?per_page=30") {
            bearerAuth(token)
            accept(ContentType("application", "vnd.github+json"))
        }
        if (!response.status.isSuccess()) return emptyList()

        val now = Clock.System.now()
        Json.parseToJsonElement(response.bodyAsText()).jsonArray
            .mapNotNull { activityItem(it.jsonObject, now) }
            .take(5)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { emptyList() }
}

private fun activityItem(event: JsonObject, now: Instant): ActivityItem? {
    val repo    = event.objOrNull("repo")?.stringOrNull("name")?.substringAfter("/") ?: return null
    val payload = event.objOrNull("payload") ?: return null
    val timeAgo = relativeTime(event.stringOrNull("created_at").orEmpty(), now)

    return when (event.stringOrNull("type")) {
        "PushEvent" -> {
            val msg = payload["commits"]?.jsonArray?.firstOrNull()?.jsonObject?.stringOrNull("message")
                ?.lines()?.first()?.take(60) ?: "Pushed commits"
            ActivityItem(ActivityKind.COMMIT, repo, msg, timeAgo)
        }
        "PullRequestEvent" -> {
            val title = payload.objOrNull("pull_request")?.stringOrNull("title")?.take(60) ?: "Pull request"
            ActivityItem(ActivityKind.PR, repo, title, timeAgo)
        }
        "IssuesEvent" -> {
            val title = payload.objOrNull("issue")?.stringOrNull("title")?.take(60) ?: "Issue"
            ActivityItem(ActivityKind.ISSUE, repo, title, timeAgo)
        }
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
