package com.octopet.app.data

import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val COMMITS_PER_PAGE = 100
// GitHub search never returns more than 1,000 results.
private const val MAX_COMMIT_PAGES = 10
// Each year is a full contribution calendar, so split long histories to keep queries cheap.
private const val YEARS_PER_QUERY = 5

internal val BADGE_TOTALS_QUERY = """
    query(${"$"}publicWork: String!, ${"$"}reviews: String!) {
      viewer {
        contributionsCollection { contributionYears }
        pullRequests(states: MERGED) { totalCount }
        repositories(first: 100, ownerAffiliations: OWNER, isFork: false, orderBy: {field: PUSHED_AT, direction: DESC}) {
          nodes { primaryLanguage { name } }
        }
        repositoriesContributedTo(first: 100, contributionTypes: [COMMIT, PULL_REQUEST]) {
          nodes { primaryLanguage { name } }
        }
      }
      publicWork: search(type: ISSUE, query: ${"$"}publicWork) { issueCount }
      reviews: search(type: ISSUE, query: ${"$"}reviews) { issueCount }
    }
""".trimIndent()

internal fun calendarQuery(years: List<Int>): String {
    val fields = years.joinToString("\n") { year ->
        """
        y$year: contributionsCollection(from: "$year-01-01T00:00:00Z", to: "$year-12-31T23:59:59Z") {
          contributionCalendar { weeks { contributionDays { contributionCount date } } }
        }
        """.trimIndent()
    }
    return "query { viewer {\n$fields\n} }"
}

suspend fun fetchBadges(
    login: String,
    token: String,
    petSignupDate: String,
    http: HttpClient = client,
): ApiResult<List<Badge>> = withContext(Dispatchers.Default) {
    try {
        val totals = postGraphQl(
            token,
            BADGE_TOTALS_QUERY,
            buildJsonObject {
                put("publicWork", "author:$login is:public")
                put("reviews", "is:pr reviewed-by:$login -author:$login")
            },
            http,
        )
        val viewer = totals.obj("viewer")

        val years     = viewer.obj("contributionsCollection").getValue("contributionYears").jsonArray
            .map { it.jsonPrimitive.int }
        val days      = mutableMapOf<String, Int>()
        for (chunk in years.chunked(YEARS_PER_QUERY)) {
            val calendars = postGraphQl(token, calendarQuery(chunk), http = http).obj("viewer")
            for (year in chunk) addDays(calendars.obj("y$year"), days)
        }

        val languages = buildSet {
            for (field in listOf("repositories", "repositoriesContributedTo")) {
                for (node in viewer.obj(field).getValue("nodes").jsonArray) {
                    (node as? JsonObject)?.objOrNull("primaryLanguage")?.let { add(it.string("name")) }
                }
            }
        }

        val publicCommits = searchCommits("author:$login is:public", token, http, perPage = 1).total

        // Oldest first, so the date shown is when the badge was first earned.
        var night: String? = null
        var early: String? = null
        fun scan(commits: List<String>) {
            if (night == null) night = commits.firstOrNull(::isNightCommit)?.take(10)
            if (early == null) early = commits.firstOrNull(::isEarlyCommit)?.take(10)
        }
        var total = 0
        for (page in 1..MAX_COMMIT_PAGES) {
            val result = searchCommits("author:$login", token, http, page = page)
            total = result.total
            scan(result.authoredAt)
            if ((night != null && early != null) || page * COMMITS_PER_PAGE >= total) break
        }
        // Past the search limit the oldest commits hide the newest, so look at those too.
        if ((night == null || early == null) && total > MAX_COMMIT_PAGES * COMMITS_PER_PAGE) {
            scan(searchCommits("author:$login", token, http, newestFirst = true).authoredAt.reversed())
        }

        ApiResult.Success(
            computeBadges(
                BadgeHistory(
                    dailyContributions  = days,
                    mergedPrs           = viewer.obj("pullRequests").primitive("totalCount").int,
                    reviewedPrs         = totals.obj("reviews").primitive("issueCount").int,
                    publicContributions = publicCommits + totals.obj("publicWork").primitive("issueCount").int,
                    languages           = languages,
                    firstNightCommit    = night,
                    firstEarlyCommit    = early,
                    petSignupDate       = petSignupDate,
                )
            )
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ApiResult.Error(e.message ?: "Unknown error")
    }
}

private fun addDays(collection: JsonObject, into: MutableMap<String, Int>) {
    for (week in collection.obj("contributionCalendar").getValue("weeks").jsonArray) {
        for (day in week.jsonObject.getValue("contributionDays").jsonArray) {
            into[day.jsonObject.string("date")] = day.jsonObject.primitive("contributionCount").int
        }
    }
}

private class CommitPage(val total: Int, val authoredAt: List<String>)

private suspend fun searchCommits(
    query: String,
    token: String,
    http: HttpClient,
    page: Int = 1,
    perPage: Int = COMMITS_PER_PAGE,
    newestFirst: Boolean = false,
): CommitPage {
    val response = http.get("https://api.github.com/search/commits") {
        parameter("q", query)
        parameter("sort", "author-date")
        parameter("order", if (newestFirst) "desc" else "asc")
        parameter("per_page", perPage)
        parameter("page", page)
        bearerAuth(token)
        accept(ContentType("application", "vnd.github+json"))
    }
    // GitHub answers 422 when the author has nothing searchable.
    if (response.status.value == 422) return CommitPage(0, emptyList())
    if (!response.status.isSuccess()) throw GitHubException("HTTP ${response.status.value}")

    val root = Json.parseToJsonElement(response.bodyAsText()).jsonObject
    return CommitPage(
        total = root.primitive("total_count").int,
        authoredAt = root.getValue("items").jsonArray.map {
            it.jsonObject.obj("commit").obj("author").string("date")
        },
    )
}
