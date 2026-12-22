package com.octopet.app

import com.octopet.app.data.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus

class BadgesTest {

    private val start = LocalDate(2025, 12, 20)
    private fun day(n: Int) = start.plus(n, DateTimeUnit.DAY).toString()
    private fun run(length: Int, count: Int = 1) =
        (0 until length).associate { day(it) to count }

    private fun history(days: Map<String, Int> = emptyMap(), signup: String = day(0)) =
        BadgeHistory(days, 0, 0, 0, emptySet(), null, null, signup)

    private fun List<Badge>.badge(id: String) = single { it.id == id }

    @Test fun `new account has no badges`() {
        assertTrue(computeBadges(history()).none { it.earned })
    }

    @Test fun `streak needs consecutive days and may cross new year`() {
        assertNull(dateStreakReached(run(6), 7))
        assertNull(dateStreakReached(run(20) - day(3) - day(10) - day(16), 7))
        assertNull(dateStreakReached(run(20) + (day(6) to 0) + (day(13) to 0), 7))
        assertEquals("2026-01-08", dateStreakReached(run(20), 20))
    }

    @Test fun `epochDay matches the calendar`() {
        var date = LocalDate(1999, 12, 1)
        while (date.year < 2101) {
            assertEquals(date.toEpochDays(), epochDay(date.toString()).toLong())
            date = date.plus(1, DateTimeUnit.DAY)
        }
    }

    @Test fun `century is dated when the total reaches 100`() {
        assertFalse(computeBadges(history(run(9, 11))).badge("century").earned)
        val earned = computeBadges(history(run(10, 11))).badge("century")
        assertTrue(earned.earned)
        assertEquals("Dec 29, 2025", earned.date)
    }

    @Test fun `counted badges start exactly at their target`() {
        fun earned(prs: Int, reviews: Int, public: Int, languages: Int) = computeBadges(
            history().copy(
                mergedPrs = prs, reviewedPrs = reviews, publicContributions = public,
                languages = (1..languages).map { "L$it" }.toSet(),
            )
        ).filter { it.earned }.map { it.id }
        assertEquals(emptyList<String>(), earned(24, 19, 9, 4))
        assertEquals(listOf("pr_pro", "open_source", "polyglot", "reviewer"), earned(25, 20, 10, 5))
    }

    @Test fun `elder ignores contributions from before sign-up`() {
        val days = run(10, 100)
        assertTrue(computeBadges(history(days, signup = day(0))).badge("elder").earned)
        assertFalse(computeBadges(history(days, signup = day(6))).badge("elder").earned)
    }

    @Test fun `commit hour uses the time zone on the commit`() {
        // 18:30 UTC, but 2:30am where it was written.
        assertTrue(isNightCommit("2026-03-20T02:30:00.000+08:00"))
        assertTrue(isEarlyCommit("2026-03-20T04:00:00Z"))
        assertFalse(isNightCommit("2026-03-20T04:00:00Z"))
        assertFalse(isEarlyCommit("2026-03-20T06:00:00Z"))
    }

    @Test fun `month starts at local midnight on the 1st`() {
        val now = Instant.parse("2026-12-01T00:30:00+08:00")
        assertEquals("2026-11-30T16:00:00Z", startOfMonth(now, TimeZone.of("Asia/Singapore")).toString())
    }

    @Test fun `fetch combines every year and both ends of a long commit history`() = runTest {
        val urls = mutableListOf<Url>()
        val http = fakeGitHub { url, body ->
            urls += url
            when {
                "contributionYears" in body -> """{"data":{
                    "viewer":{
                      "contributionsCollection":{"contributionYears":[2026,2025]},
                      "pullRequests":{"totalCount":25},
                      "repositories":{"nodes":[{"primaryLanguage":{"name":"Kotlin"}},{"primaryLanguage":null},null]},
                      "repositoriesContributedTo":{"nodes":[{"primaryLanguage":{"name":"Kotlin"}}]}},
                    "publicWork":{"issueCount":4},"reviews":{"issueCount":0}}}"""
                "y2026" in body -> """{"data":{"viewer":{
                    "y2026":${calendar("2026-01-01", 3)},"y2025":${calendar("2025-12-28", 4)}}}}"""
                "is:public" in url.parameters["q"].orEmpty() -> """{"total_count":6,"items":[]}"""
                url.parameters["order"] == "desc" -> commits("2026-05-02T05:10:00.000+08:00")
                else -> commits("2026-01-02T01:10:00.000+08:00")
            }
        }
        val updates = fetchBadges("someone", "t", day(0), http).toList().map { (it as ApiResult.Success).data }
        // Everything that needs no commit search shows first.
        assertEquals(listOf("night_owl", "open_source", "early_bird"), updates.first().filter { it.unchecked }.map { it.id })
        val badges = updates.last()
        assertTrue(badges.none { it.unchecked })
        assertEquals(
            listOf("first_commit", "week_streak", "pr_pro", "night_owl", "open_source", "early_bird"),
            badges.filter { it.earned }.map { it.id },
        )
        assertEquals("Dec 28, 2025", badges.badge("first_commit").date)
        assertEquals("Jan 3, 2026", badges.badge("week_streak").date)
        assertEquals("Jan 2, 2026", badges.badge("night_owl").date)
        assertEquals("May 2, 2026", badges.badge("early_bird").date)
        assertEquals(12, urls.count { "search/commits" in it.encodedPath })
    }

    @Test fun `a failed request is an error and not a set of locked badges`() = runTest {
        val http = fakeGitHub { _, _ -> """{"errors":[{"message":"Bad things"}]}""" }
        assertEquals(listOf<ApiResult<List<Badge>>>(ApiResult.Error("Bad things")), fetchBadges("someone", "t", day(0), http).toList())
    }

    @Test fun `a refused request says what failed and why`() = runTest {
        val http = HttpClient(MockEngine { respond("""{"message":"Not Found"}""", HttpStatusCode.NotFound) })
        val error = fetchBadges("someone", "t", day(0), http).toList().single() as ApiResult.Error
        assertEquals("HTTP 404 while loading badge totals: Not Found", error.message)
    }

    // refusals: how many commit searches GitHub refuses before it answers again.
    private suspend fun badgesWhenRateLimited(refusals: Int): List<Badge> {
        var refused = 0
        val http = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            when {
                "contributionYears" in body -> respond("""{"data":{
                    "viewer":{
                      "contributionsCollection":{"contributionYears":[]},
                      "pullRequests":{"totalCount":25},
                      "repositories":{"nodes":[]},"repositoriesContributedTo":{"nodes":[]}},
                    "publicWork":{"issueCount":0},"reviews":{"issueCount":0}}}""")
                refused++ < refusals -> respond("", HttpStatusCode.Forbidden)
                else -> respond("""{"total_count":1,"items":[{"commit":{"author":{"date":"2026-01-02T01:10:00.000+08:00"}}}]}""")
            }
        })
        return (fetchBadges("someone", "t", day(0), http).toList().last() as ApiResult.Success).data
    }

    @Test fun `commit scan resumes after a rate limit`() = runTest {
        val badges = badgesWhenRateLimited(refusals = 3)
        assertTrue(badges.badge("night_owl").earned)
        assertTrue(badges.none { it.unchecked })
    }

    @Test fun `a refused commit scan keeps the other badges and locks nothing it could not check`() = runTest {
        val badges = badgesWhenRateLimited(refusals = 100)
        assertTrue(badges.badge("pr_pro").earned)
        assertEquals(listOf("night_owl", "open_source", "early_bird"), badges.filter { it.unchecked }.map { it.id })
    }

    private fun commits(date: String) =
        """{"total_count":1500,"items":[{"commit":{"author":{"date":"$date"}}}]}"""

    private fun calendar(from: String, days: Int): String {
        val list = (0 until days).joinToString(",") {
            """{"date":"${LocalDate.parse(from).plus(it, DateTimeUnit.DAY)}","contributionCount":1}"""
        }
        return """{"contributionCalendar":{"weeks":[{"contributionDays":[$list]}]}}"""
    }

    private fun fakeGitHub(answer: (url: Url, body: String) -> String) = HttpClient(MockEngine { request ->
        respond(answer(request.url, request.body.toByteArray().decodeToString()))
    })
}
