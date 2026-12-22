package com.octopet.app.data

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class BadgesTest {

    private val start = LocalDate.of(2025, 12, 20)
    private fun day(n: Int) = start.plusDays(n.toLong()).toString()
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
        var date = LocalDate.of(1999, 12, 1)
        while (date.year < 2101) {
            assertEquals(date.toEpochDay(), epochDay(date.toString()).toLong())
            date = date.plusDays(1)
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
        val now = ZonedDateTime.parse("2026-12-01T00:30:00+08:00[Asia/Singapore]")
        assertEquals("2026-11-30T16:00:00Z", startOfMonth(now).toString())
    }

    @Test fun `fetch combines every year and both ends of a long commit history`() = runBlocking {
        val urls = mutableListOf<String>()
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
                "is%3Apublic" in url -> """{"total_count":6,"items":[]}"""
                "order=desc" in url -> commits("2026-05-02T05:10:00.000+08:00")
                else -> commits("2026-01-02T01:10:00.000+08:00")
            }
        }
        val badges = (fetchBadges("someone", "t", day(0), http) as ApiResult.Success).data
        assertEquals(
            listOf("first_commit", "week_streak", "pr_pro", "night_owl", "open_source", "early_bird"),
            badges.filter { it.earned }.map { it.id },
        )
        assertEquals("Dec 28, 2025", badges.badge("first_commit").date)
        assertEquals("Jan 3, 2026", badges.badge("week_streak").date)
        assertEquals("Jan 2, 2026", badges.badge("night_owl").date)
        assertEquals("May 2, 2026", badges.badge("early_bird").date)
        assertEquals(12, urls.count { "search/commits" in it })
    }

    @Test fun `a failed request is an error, not a set of locked badges`() = runBlocking {
        val http = fakeGitHub { _, _ -> """{"errors":[{"message":"Bad things"}]}""" }
        assertEquals(ApiResult.Error("Bad things"), fetchBadges("someone", "t", day(0), http))
    }

    private fun commits(date: String) =
        """{"total_count":1500,"items":[{"commit":{"author":{"date":"$date"}}}]}"""

    private fun calendar(from: String, days: Int): String {
        val list = (0 until days).joinToString(",") {
            """{"date":"${LocalDate.parse(from).plusDays(it.toLong())}","contributionCount":1}"""
        }
        return """{"contributionCalendar":{"weeks":[{"contributionDays":[$list]}]}}"""
    }

    private fun fakeGitHub(answer: (url: String, body: String) -> String) = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request()
            val body = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer(request.url.toString(), body).toResponseBody("application/json".toMediaType()))
                .build()
        }
        .build()
}
