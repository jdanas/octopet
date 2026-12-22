package com.octopet.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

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
    http: OkHttpClient = client,
): ApiResult<List<Badge>> = withContext(Dispatchers.IO) {
    try {
        val totals = postGraphQl(
            token,
            BADGE_TOTALS_QUERY,
            JSONObject()
                .put("publicWork", "author:$login is:public")
                .put("reviews", "is:pr reviewed-by:$login -author:$login"),
            http,
        )
        val viewer = totals.getJSONObject("viewer")

        val yearsJson = viewer.getJSONObject("contributionsCollection").getJSONArray("contributionYears")
        val years     = (0 until yearsJson.length()).map { yearsJson.getInt(it) }
        val days      = mutableMapOf<String, Int>()
        for (chunk in years.chunked(YEARS_PER_QUERY)) {
            ensureActive()
            val calendars = postGraphQl(token, calendarQuery(chunk), http = http).getJSONObject("viewer")
            for (year in chunk) addDays(calendars.getJSONObject("y$year"), days)
        }

        val languages = buildSet {
            for (field in listOf("repositories", "repositoriesContributedTo")) {
                val nodes = viewer.getJSONObject(field).getJSONArray("nodes")
                for (i in 0 until nodes.length()) {
                    nodes.optJSONObject(i)?.optJSONObject("primaryLanguage")?.let { add(it.getString("name")) }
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
            ensureActive()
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
                    mergedPrs           = viewer.getJSONObject("pullRequests").getInt("totalCount"),
                    reviewedPrs         = totals.getJSONObject("reviews").getInt("issueCount"),
                    publicContributions = publicCommits + totals.getJSONObject("publicWork").getInt("issueCount"),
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

private fun addDays(collection: JSONObject, into: MutableMap<String, Int>) {
    val weeks = collection.getJSONObject("contributionCalendar").getJSONArray("weeks")
    for (w in 0 until weeks.length()) {
        val days = weeks.getJSONObject(w).getJSONArray("contributionDays")
        for (d in 0 until days.length()) {
            val day = days.getJSONObject(d)
            into[day.getString("date")] = day.getInt("contributionCount")
        }
    }
}

private class CommitPage(val total: Int, val authoredAt: List<String>)

private fun searchCommits(
    query: String,
    token: String,
    http: OkHttpClient,
    page: Int = 1,
    perPage: Int = COMMITS_PER_PAGE,
    newestFirst: Boolean = false,
): CommitPage {
    val url = "https://api.github.com/search/commits".toHttpUrl().newBuilder()
        .addQueryParameter("q", query)
        .addQueryParameter("sort", "author-date")
        .addQueryParameter("order", if (newestFirst) "desc" else "asc")
        .addQueryParameter("per_page", "$perPage")
        .addQueryParameter("page", "$page")
        .build()
    val request = Request.Builder()
        .url(url)
        .addHeader("Authorization", "Bearer $token")
        .addHeader("Accept", "application/vnd.github+json")
        .build()

    http.newCall(request).execute().use { response ->
        // GitHub answers 422 when the author has nothing searchable.
        if (response.code == 422) return CommitPage(0, emptyList())
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        val root  = JSONObject(response.body?.string() ?: throw IOException("Empty response"))
        val items = root.getJSONArray("items")
        return CommitPage(
            total = root.getInt("total_count"),
            authoredAt = (0 until items.length()).map {
                items.getJSONObject(it).getJSONObject("commit").getJSONObject("author").getString("date")
            },
        )
    }
}
