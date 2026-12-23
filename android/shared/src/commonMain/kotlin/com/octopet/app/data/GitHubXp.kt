package com.octopet.app.data

import io.ktor.client.HttpClient
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

private const val RECENT_SHOWN = 5
private const val PULL_REQUESTS_PER_QUERY = 20
// A commit made on a branch only counts once it is merged, so look back further than the last check.
private const val LOOK_BACK_DAYS = 30
// The longest span GitHub accepts for contributionsCollection.
private const val MAX_DAYS = 364

// GraphQL returns the size of many commits at once. The REST API needs a request for each commit,
// and its commit search is refused after a few calls in a row.
internal val XP_REPOSITORIES_QUERY = """
    query(${"$"}from: DateTime!, ${"$"}to: DateTime!) {
      viewer {
        id
        contributionsCollection(from: ${"$"}from, to: ${"$"}to) {
          commitContributionsByRepository(maxRepositories: 100) { repository { id name } }
        }
      }
    }
""".trimIndent()

internal val XP_COMMITS_QUERY = """
    query(${"$"}repo: ID!, ${"$"}author: ID!, ${"$"}since: GitTimestamp!, ${"$"}after: String) {
      node(id: ${"$"}repo) {
        ... on Repository {
          defaultBranchRef {
            target {
              ... on Commit {
                history(first: 50, after: ${"$"}after, since: ${"$"}since, author: {id: ${"$"}author}) {
                  pageInfo { hasNextPage endCursor }
                  nodes { id oid messageHeadline committedDate additions deletions parents { totalCount } }
                }
              }
            }
          }
        }
      }
    }
""".trimIndent()

internal val XP_PULL_REQUESTS_QUERY = """
    query(${"$"}merges: [ID!]!) {
      nodes(ids: ${"$"}merges) {
        ... on Commit {
          id
          associatedPullRequests(first: 1) {
            nodes { title additions deletions commits(first: 100) { nodes { commit { oid } } } }
          }
        }
      }
    }
""".trimIndent()

class XpSync(val ledger: XpLedger, val recent: List<ScoredCommit>)

/**
 * Scores the user's commits on default branches since [signupDate], and adds the ones [ledger]
 * doesn't have yet. Commits already in it keep the XP they earned.
 */
suspend fun syncXp(
    token: String,
    signupDate: LocalDate,
    ledger: XpLedger?,
    http: HttpClient = client,
    today: LocalDate = today(),
    now: Instant = Clock.System.now(),
): ApiResult<XpSync> = withContext(Dispatchers.Default) {
    try {
        val since = maxOf(
            signupDate,
            today.minus(MAX_DAYS, DateTimeUnit.DAY),
            ledger?.syncedOn?.minus(LOOK_BACK_DAYS, DateTimeUnit.DAY) ?: signupDate,
        ).atStartOfDayIn(deviceTimeZone())

        val commits = fetchCommits(token, since, now, http)
        val merged  = fetchMergedPullRequests(token, commits.filter { it.isMerge }, http)
        val earned  = ledger?.earned.orEmpty().toMutableMap()
        val mine    = commits.mapTo(earned.keys.toMutableSet()) { ledgerKey(it.oid) }

        val scored = commits.map { commit ->
            // Merging a pull request is worth what's in it, unless the user's own commits in it earn XP already.
            val pr    = merged[commit.id]?.takeIf { pr -> pr.commits.none { ledgerKey(it) in mine } }
            val title = merged[commit.id]?.title ?: commit.title
            val score = when {
                pr != null     -> CommitScore(commitKind(pr.title), pr.lines)
                commit.isMerge -> CommitScore(CommitKind.MERGE, commit.lines)
                else           -> CommitScore(commitKind(commit.title), commit.lines)
            }
            val xp = earned.getOrPut(ledgerKey(commit.oid)) { score.xp }
            ScoredCommit(commit.oid, title, commit.repo, score, xp, relativeTime(commit.committedAt, now))
        }
        ApiResult.Success(XpSync(XpLedger(earned, today), scored.take(RECENT_SHOWN)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ApiResult.Error(e.message ?: "Unknown error", accessEnded = (e as? GitHubException)?.status == 401)
    }
}

private class Commit(
    val id: String,
    val oid: String,
    val repo: String,
    val title: String,
    val committedAt: String,
    val lines: Int,
    val isMerge: Boolean,
)

/** Newest first. */
private suspend fun fetchCommits(token: String, since: Instant, now: Instant, http: HttpClient): List<Commit> {
    val viewer = postGraphQl(token, "your repositories", XP_REPOSITORIES_QUERY, buildJsonObject {
        put("from", since.toString())
        put("to", now.toString())
    }, http).obj("viewer")

    val commits = mutableListOf<Commit>()
    for (entry in viewer.obj("contributionsCollection").getValue("commitContributionsByRepository").jsonArray) {
        val repo = entry.jsonObject.obj("repository")
        var after: String? = null
        do {
            val history = postGraphQl(token, "commits", XP_COMMITS_QUERY, buildJsonObject {
                put("repo", repo.string("id"))
                put("author", viewer.string("id"))
                put("since", since.toString())
                put("after", after)
            }, http).objOrNull("node")?.objOrNull("defaultBranchRef")?.objOrNull("target")?.objOrNull("history") ?: break

            for (node in history.getValue("nodes").jsonArray) {
                val commit = node.jsonObject
                commits += Commit(
                    id          = commit.string("id"),
                    oid         = commit.string("oid"),
                    repo        = repo.string("name"),
                    title       = commit.string("messageHeadline"),
                    committedAt = commit.string("committedDate"),
                    lines       = commit.changedLines(),
                    isMerge     = commit.obj("parents").primitive("totalCount").int > 1,
                )
            }
            val page = history.obj("pageInfo")
            after = page.stringOrNull("endCursor")
        } while (page.primitive("hasNextPage").boolean)
    }
    // The same commit can be in two repositories.
    return commits.distinctBy { it.oid }.sortedByDescending { Instant.parse(it.committedAt) }
}

private class MergedPullRequest(val title: String, val lines: Int, val commits: List<String>)

/** The pull request behind each merge commit, by the commit's node id. Merges made without one are left out. */
private suspend fun fetchMergedPullRequests(
    token: String,
    merges: List<Commit>,
    http: HttpClient,
): Map<String, MergedPullRequest> = buildMap {
    for (chunk in merges.chunked(PULL_REQUESTS_PER_QUERY)) {
        val variables = buildJsonObject {
            put("merges", JsonArray(chunk.map { JsonPrimitive(it.id) }))
        }
        for (node in postGraphQl(token, "pull requests", XP_PULL_REQUESTS_QUERY, variables, http).getValue("nodes").jsonArray) {
            val commit = node as? JsonObject ?: continue
            val pr = commit.objOrNull("associatedPullRequests")?.getValue("nodes")?.jsonArray?.firstOrNull()?.jsonObject ?: continue
            put(commit.string("id"), MergedPullRequest(
                title   = pr.string("title"),
                lines   = pr.changedLines(),
                commits = pr.obj("commits").getValue("nodes").jsonArray.map { it.jsonObject.obj("commit").string("oid") },
            ))
        }
    }
}

private fun JsonObject.changedLines() = primitive("additions").int + primitive("deletions").int
