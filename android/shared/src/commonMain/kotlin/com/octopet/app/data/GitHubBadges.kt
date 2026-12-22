package com.octopet.app.data

import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.isSuccess
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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
private val SEARCH_PAUSE = 8.seconds
private val SEARCH_RETRY_WAIT = 60.seconds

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

/**
 * Emits the badges as soon as most of them are known, then again as the slow commit searches fill
 * in the rest. Badges that depend on an unfinished search are marked unchecked, never locked.
 */
fun fetchBadges(
    login: String,
    token: String,
    petSignupDate: String,
    http: HttpClient = client,
): Flow<ApiResult<List<Badge>>> = flow {
    var history = try {
        fetchHistory(login, token, petSignupDate, http)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emit(ApiResult.Error(e.message ?: "Unknown error"))
        return@flow
    }
    suspend fun update(next: BadgeHistory) {
        history = next
        emit(ApiResult.Success(computeBadges(next)))
    }
    update(history)

    val search = CommitSearch(token, http)

    val publicCommits = search.run("author:$login is:public", perPage = 1)?.total ?: return@flow
    update(history.copy(
        publicContributions  = history.publicContributions + publicCommits,
        publicCommitsCounted = true,
    ))

    // Oldest first, so the date shown is when the badge was first earned.
    fun scan(commits: List<String>) = history.copy(
        firstNightCommit = history.firstNightCommit ?: commits.firstOrNull(::isNightCommit)?.take(10),
        firstEarlyCommit = history.firstEarlyCommit ?: commits.firstOrNull(::isEarlyCommit)?.take(10),
    )
    fun foundBoth() = history.firstNightCommit != null && history.firstEarlyCommit != null

    var total = 0
    for (page in 1..MAX_COMMIT_PAGES) {
        val result = search.run("author:$login", page = page) ?: return@flow
        total = result.total
        val next = scan(result.authoredAt)
        if (next != history) update(next)
        if (foundBoth() || page * COMMITS_PER_PAGE >= total) break
    }
    // Past the search limit the oldest commits hide the newest, so look at those too.
    if (!foundBoth() && total > MAX_COMMIT_PAGES * COMMITS_PER_PAGE) {
        val newest = search.run("author:$login", newestFirst = true) ?: return@flow
        update(scan(newest.authoredAt.reversed()))
    }
    update(history.copy(commitsScanned = true))
}

/** Everything badges need except the commit searches. */
private suspend fun fetchHistory(
    login: String,
    token: String,
    petSignupDate: String,
    http: HttpClient,
): BadgeHistory {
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

    return BadgeHistory(
        dailyContributions   = days,
        mergedPrs            = viewer.obj("pullRequests").primitive("totalCount").int,
        reviewedPrs          = totals.obj("reviews").primitive("issueCount").int,
        publicContributions  = totals.obj("publicWork").primitive("issueCount").int,
        languages            = languages,
        firstNightCommit     = null,
        firstEarlyCommit     = null,
        petSignupDate        = petSignupDate,
        publicCommitsCounted = false,
        commitsScanned       = false,
    )
}

/**
 * Runs commit searches at a pace GitHub accepts. Back-to-back searches are refused with a 403
 * "secondary rate limit" after two or three requests, well before the documented 30 per minute.
 */
private class CommitSearch(private val token: String, private val http: HttpClient) {
    private var started = false
    private var retriesLeft = 5

    /** Null when GitHub kept refusing. */
    suspend fun run(
        query: String,
        page: Int = 1,
        perPage: Int = COMMITS_PER_PAGE,
        newestFirst: Boolean = false,
    ): CommitPage? {
        if (started) delay(SEARCH_PAUSE)
        started = true
        while (true) {
            try {
                return searchCommits(query, token, http, page, perPage, newestFirst)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Also covers requests iOS drops when the app goes to the background.
                if (retriesLeft-- == 0) return null
                delay(SEARCH_RETRY_WAIT)
            }
        }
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
    page: Int,
    perPage: Int,
    newestFirst: Boolean,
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
