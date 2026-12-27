package com.octopet.app

import com.octopet.app.data.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

class GitHubTest {

    @Test
    fun readsContributions() = runTest {
        val http = HttpClient(MockEngine { request ->
            when (val path = request.url.encodedPath) {
                "/graphql"                    -> respond(CONTRIBUTIONS)
                "/users/octo/events"          -> respond(EVENTS)
                "/repos/octo/pet/pulls/7"     -> respond("""{"title":"Add badges"}""")
                "/repos/octo/pet/commits/abc" -> respond("""{"commit":{"message":"Fix the egg\n\nDetails"}}""")
                "/repos/octo/pet/commits/gone" -> respond("", HttpStatusCode.NotFound)
                else -> error("Unexpected request: $path")
            }
        })

        var seenLogin: String? = null
        var seenAccountId: Long? = null
        val result = fetchGitHubData("token", http, today = LocalDate(2026, 3, 4)) { login, accountId ->
            seenLogin = login
            seenAccountId = accountId
            LocalDate(2026, 3, 3)
        }

        val data = assertIs<ApiResult.Success<GitHubData>>(result).data
        assertEquals("octo", seenLogin)
        assertEquals(101L, seenAccountId)
        assertEquals(101L, data.accountId)
        assertEquals("octo", data.displayName, "falls back to the login when the name is null")
        assertEquals("Mar 2023", data.joinedAt)
        assertEquals(listOf(listOf(5, 0), listOf(2, 3)), data.grid)
        assertEquals(2, data.stats.currentStreak)
        assertEquals(2, data.stats.longestStreak)
        assertEquals(3, data.todayCount)
        assertEquals(10, data.stats.thisWeek)
        assertEquals(1, data.stats.prsThisMonth)
        assertEquals(4, data.stats.reviewsThisMonth)
        assertEquals(5, data.petContributions, "only counts days since sign-up")
        assertEquals(
            listOf(ActivityKind.COMMIT to "Fix the egg", ActivityKind.PR to "Add badges", ActivityKind.COMMIT to "Pushed to main"),
            data.recentActivity.map { it.kind to it.message },
        )
    }

    @Test
    fun streakLastsUntilTheDayEnds() {
        val today = LocalDate(2026, 3, 4)
        fun streak(vararg counts: Int) = currentStreak(
            counts.reversed().withIndex().associate { (ago, n) -> today.minus(ago, DateTimeUnit.DAY) to n }, today,
        )
        assertEquals(3, streak(0, 1, 1, 1))
        assertEquals(2, streak(0, 1, 1, 0), "nothing yet today")
        assertEquals(0, streak(1, 1, 0, 0), "missed all of yesterday")
        assertEquals(0, streak())
    }

    @Test
    fun petKeepsContributionsOlderThanAYear() = runTest {
        val asked = mutableListOf<String>()
        val http = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            respond(when {
                request.url.encodedPath != "/graphql" -> "[]"
                "thisMonth" in body -> CONTRIBUTIONS
                else -> {
                    asked += Regex("y\\d{4}").findAll(body).map { it.value }
                    fun year(day: String, n: Int) =
                        """{"contributionCalendar":{"weeks":[{"contributionDays":[{"contributionCount":$n,"date":"$day"}]}]}}"""
                    """{"data":{"viewer":{"y2024":${year("2024-01-05", 100)},"y2025":${year("2025-01-05", 40)}}}}"""
                }
            })
        })
        val result = fetchGitHubData("token", http, today = LocalDate(2026, 3, 4)) { _, _ -> LocalDate(2024, 2, 1) }
        assertEquals(listOf("y2024", "y2025"), asked)
        assertEquals(50, assertIs<ApiResult.Success<GitHubData>>(result).data.petContributions)
    }

    @Test
    fun reportsGraphQlErrors() = runTest {
        val http = HttpClient(MockEngine { respond("""{"errors":[{"message":"Bad query"}]}""") })
        val result = fetchGitHubData("token", http) { _, _ -> LocalDate(2026, 3, 3) }
        assertEquals("Bad query", assertIs<ApiResult.Error>(result).message)
    }

    @Test
    fun signInSurvivesADroppedConnection() = runTest {
        var calls = 0
        val http = HttpClient(MockEngine {
            when (++calls) {
                1    -> throw IllegalStateException("The network connection was lost.")
                2    -> respond("""{"error":"authorization_pending"}""")
                else -> respond("""{"access_token":"abc"}""")
            }
        })
        val results = pollForToken("device", intervalSeconds = 5, expiresInSeconds = 900, http).toList()
        assertEquals("abc", assertIs<AuthPollResult.Success>(results.last()).token)
        assertEquals(3, results.size)
    }

    @Test
    fun formatsRelativeTime() {
        val now = Instant.parse("2026-03-04T12:00:00Z")
        assertEquals("5m", relativeTime("2026-03-04T11:55:00Z", now))
        assertEquals("3h", relativeTime("2026-03-04T09:00:00Z", now))
        assertEquals("2d", relativeTime("2026-03-02T09:00:00Z", now))
        assertEquals("?", relativeTime("", now))
    }
}

private const val CONTRIBUTIONS = """
{"data":{"viewer":{"databaseId":101,"name":null,"login":"octo","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
  "totalCommitContributions":7,"totalPullRequestContributions":2,"totalIssueContributions":1,"restrictedContributionsCount":0,
  "contributionCalendar":{"totalContributions":10,"weeks":[
    {"contributionDays":[{"contributionCount":5,"date":"2026-03-01"},{"contributionCount":0,"date":"2026-03-02"}]},
    {"contributionDays":[{"contributionCount":2,"date":"2026-03-03"},{"contributionCount":3,"date":"2026-03-04"}]}
  ]}},"thisMonth":{"totalPullRequestContributions":1,"totalIssueContributions":0,"totalPullRequestReviewContributions":4}}}}
"""

private const val EVENTS = """
[{"type":"PushEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T10:00:00Z","payload":{"ref":"refs/heads/main","head":"abc"}},
 {"type":"WatchEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T10:00:00Z","payload":{}},
 {"type":"PullRequestEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T09:00:00Z","payload":{"action":"merged","pull_request":{"number":7,"url":"https://api.github.com/repos/octo/pet/pulls/7"}}},
 {"type":"PullRequestEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T08:30:00Z","payload":{"action":"assigned","pull_request":{"number":6,"url":"https://api.github.com/repos/octo/pet/pulls/6"}}},
 {"type":"PullRequestEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T08:00:00Z","payload":{"action":"opened","pull_request":{"number":7,"url":"https://api.github.com/repos/octo/pet/pulls/7"}}},
 {"type":"PushEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T07:00:00Z","payload":{"ref":"refs/heads/main","head":"gone"}}]
"""
