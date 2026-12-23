package com.octopet.app

import com.octopet.app.data.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import kotlin.test.*
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class CommitXpTest {

    @Test fun readsTheKindFromTheMessage() {
        val expected = mapOf(
            "feat: badges" to CommitKind.FEATURE,
            "fix(home)!: crash" to CommitKind.FIX,
            "Add badges" to CommitKind.FEATURE,
            "Fixed the egg" to CommitKind.FIX,
            "Home: add badges" to CommitKind.FEATURE,
            "perf: draw less" to CommitKind.IMPROVEMENT,
            "docs: add a guide" to CommitKind.DOCS,
            "chore: add lockfile" to CommitKind.OTHER,
            "Address feedback" to CommitKind.OTHER,
            "wip" to CommitKind.OTHER,
            "" to CommitKind.OTHER,
        )
        assertEquals(expected, expected.mapValues { commitKind(it.key) })
    }

    @Test fun biggerCommitsEarnMoreUpToALimit() {
        fun xp(kind: CommitKind, lines: Int) = CommitScore(kind, lines).xp
        assertEquals(listOf(10, 15, 20, 35, 40, 40), listOf(9, 10, 39, 319, 320, Int.MAX_VALUE).map { xp(CommitKind.OTHER, it) })
        assertEquals(60, xp(CommitKind.FEATURE, 5000))
        assertEquals(10, xp(CommitKind.MERGE, 5000))
        assertEquals(CommitRating.EPIC, ratingFor(60))
        assertEquals(CommitRating.SMALL, ratingFor(10))
    }

    @Test fun eachLevelTakesMoreXp() {
        assertEquals(listOf(0, 100, 300, 600), (1..4).map(::xpForLevel))
        assertEquals(listOf(1, 1, 2, 2, 3), listOf(0, 99, 100, 299, 300).map(::levelForXp))
    }

    @Test fun ledgerSurvivesStorage() {
        val ledger = XpLedger(mapOf("abc" to 45, "def" to 10), LocalDate(2026, 3, 4))
        assertEquals(ledger, decodeLedger(ledger.encode()))
        assertEquals(ledger.copy(earned = emptyMap()), decodeLedger(ledger.copy(earned = emptyMap()).encode()))
        assertNull(decodeLedger("nonsense"))
    }

    @Test fun scoresCommitsAcrossPagesAndMerges() = runTest {
        val http = HttpClient(MockEngine { request ->
            val body = request.body.toByteArray().decodeToString()
            respond(when {
                "commitContributionsByRepository" in body -> REPOSITORIES
                "associatedPullRequests" in body          -> PULL_REQUESTS
                "\"after\":\"p2\"" in body                -> history(next = null, commit("old", "wip", 1, "01"))
                else -> history(
                    "p2",
                    commit("fix", "fix: egg", 40, "02"),
                    commit("theirs", "Merge pull request #1 from claude/x", 100, "05", parents = 2),
                    commit("mine", "Merge pull request #2 from octo/y", 100, "04", parents = 2),
                    commit("local", "Merge branch 'z'", 100, "03", parents = 2),
                )
            })
        })
        val before = XpLedger(mapOf("old" to 99, "gone" to 7), LocalDate(2026, 3, 1))

        val result = syncXp(
            "token", LocalDate(2026, 1, 1), before, http,
            today = LocalDate(2026, 3, 6), now = Instant.parse("2026-03-06T10:00:00Z"),
        )

        val sync = assertIs<ApiResult.Success<XpSync>>(result).data
        assertEquals(
            listOf(
                "Add the pet" to 10 + 20 + 25, // Someone else's commits, so the merge earns the full score.
                "Fix the egg" to 10,           // Holds the user's own "fix" commit, which earned its own XP.
                "Merge branch 'z'" to 10,
                "fix: egg" to 10 + 15 + 15,
                "wip" to 99,                   // Keeps what it earned before.
            ),
            sync.recent.map { it.title to it.xp },
        )
        assertEquals(LocalDate(2026, 3, 6), sync.ledger.syncedOn)
        assertEquals(55 + 10 + 10 + 40 + 99 + 7, sync.ledger.total)
    }
}

private const val REPOSITORIES = """{"data":{"viewer":{"id":"U1","contributionsCollection":{
  "commitContributionsByRepository":[{"repository":{"id":"R1","name":"pet"}}]}}}}"""

private const val PULL_REQUESTS = """{"data":{"nodes":[
  {"id":"theirs","associatedPullRequests":{"nodes":[{"title":"Add the pet","additions":150,"deletions":10,
    "commits":{"nodes":[{"commit":{"oid":"bot"}}]}}]}},
  {"id":"mine","associatedPullRequests":{"nodes":[{"title":"Fix the egg","additions":40,"deletions":0,
    "commits":{"nodes":[{"commit":{"oid":"fix"}}]}}]}},
  {"id":"local","associatedPullRequests":{"nodes":[]}}, null]}}"""

private fun commit(id: String, title: String, lines: Int, day: String, parents: Int = 1) =
    """{"id":"$id","oid":"$id","messageHeadline":"$title","committedDate":"2026-03-${day}T10:00:00Z",
       "additions":$lines,"deletions":0,"parents":{"totalCount":$parents}}"""

private fun history(next: String?, vararg commits: String) =
    """{"data":{"node":{"defaultBranchRef":{"target":{"history":{
       "pageInfo":{"hasNextPage":${next != null},"endCursor":${next?.let { "\"$it\"" }}},
       "nodes":[${commits.joinToString(",")}]}}}}}}"""
