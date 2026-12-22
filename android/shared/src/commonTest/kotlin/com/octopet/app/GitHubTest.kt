package com.octopet.app

import com.octopet.app.data.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class GitHubTest {

    @Test
    fun readsContributions() = runTest {
        val http = HttpClient(MockEngine { request ->
            respond(if (request.url.encodedPath == "/graphql") CONTRIBUTIONS else EVENTS)
        })

        val result = fetchGitHubData("token", LocalDate(2026, 3, 3), http, today = LocalDate(2026, 3, 4))

        val data = assertIs<ApiResult.Success<GitHubData>>(result).data
        assertEquals("octo", data.displayName, "falls back to the login when the name is null")
        assertEquals("Mar 2023", data.joinedAt)
        assertEquals(listOf(listOf(5, 0), listOf(2, 3)), data.grid)
        assertEquals(2, data.currentStreak)
        assertEquals(2, data.longestStreak)
        assertEquals(3, data.todayCount)
        assertEquals(10, data.thisWeekCount)
        assertEquals(1, data.prsThisMonth)
        assertEquals(5, data.petContributions, "only counts days since sign-up")
        assertEquals(
            listOf(ActivityKind.COMMIT to "Pushed commits", ActivityKind.PR to "Add badges"),
            data.recentActivity.map { it.kind to it.message },
        )
    }

    @Test
    fun reportsGraphQlErrors() = runTest {
        val http = HttpClient(MockEngine { respond("""{"errors":[{"message":"Bad query"}]}""") })
        val result = fetchGitHubData("token", LocalDate(2026, 3, 3), http)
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
{"data":{"viewer":{"name":null,"login":"octo","createdAt":"2023-03-09T10:00:00Z","contributionsCollection":{
  "totalCommitContributions":7,"totalPullRequestContributions":2,"totalIssueContributions":1,"restrictedContributionsCount":0,
  "contributionCalendar":{"totalContributions":10,"weeks":[
    {"contributionDays":[{"contributionCount":5,"date":"2026-03-01"},{"contributionCount":0,"date":"2026-03-02"}]},
    {"contributionDays":[{"contributionCount":2,"date":"2026-03-03"},{"contributionCount":3,"date":"2026-03-04"}]}
  ]}},"thisMonth":{"totalPullRequestContributions":1,"totalIssueContributions":0}}}}
"""

private const val EVENTS = """
[{"type":"PushEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T10:00:00Z","payload":{}},
 {"type":"WatchEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T10:00:00Z","payload":{}},
 {"type":"PullRequestEvent","repo":{"name":"octo/pet"},"created_at":"2026-03-04T09:00:00Z","payload":{"pull_request":{"title":"Add badges"}}}]
"""
