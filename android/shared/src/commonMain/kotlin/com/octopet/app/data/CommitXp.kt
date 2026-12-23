package com.octopet.app.data

import kotlinx.datetime.LocalDate

// How commits turn into XP, and XP into levels. Plain rules only: GitHubXp.kt fetches the commits.

private const val BASE_XP = 10
private const val SIZE_STEP_XP = 5
private const val MAX_SIZE_XP = 30

/** What a commit does, read from its message. */
enum class CommitKind(val reason: String, val xp: Int) {
    FEATURE("a feature", 20),
    FIX("a fix", 15),
    IMPROVEMENT("an improvement", 10),
    DOCS("docs", 5),
    OTHER("a change", 0),
    // The commits it brings in already earned their own XP.
    MERGE("a merge", 0),
}

enum class CommitRating(val label: String, val minXp: Int) {
    SMALL("Small", 0),
    SOLID("Solid", 20),
    BIG("Big", 35),
    EPIC("Epic", 55),
}

data class CommitScore(val kind: CommitKind, val lines: Int) {
    val baseXp get() = BASE_XP
    val sizeXp = if (kind == CommitKind.MERGE) 0 else sizeXp(lines)
    val xp = BASE_XP + kind.xp + sizeXp
}

fun ratingFor(xp: Int): CommitRating = CommitRating.entries.last { xp >= it.minXp }

/** 5 XP at 10 changed lines and 5 more each time that doubles, so a huge generated file can't win. */
private fun sizeXp(lines: Int): Int =
    generateSequence(10L) { it * 2 }.takeWhile { lines >= it }.take(MAX_SIZE_XP / SIZE_STEP_XP).count() * SIZE_STEP_XP

private val CONVENTIONAL_PREFIX = Regex("""^(\w+)(\([^)]*\))?!?:\s*""")

private val KIND_WORDS = mapOf(
    CommitKind.FEATURE     to "feat feature add adds added implement implements implemented introduce introduces create creates support",
    CommitKind.FIX         to "fix fixes fixed bugfix hotfix resolve resolves resolved correct prevent",
    CommitKind.IMPROVEMENT to "refactor perf test tests improve improves improved optimize optimise simplify speed",
    CommitKind.DOCS        to "docs doc document readme",
).flatMap { (kind, words) -> words.split(" ").map { it to kind } }.toMap()

/** Understands "feat: badges" and "fix(home)!: crash", and plain messages that start with a verb, like "Add badges". */
fun commitKind(message: String): CommitKind {
    val title  = message.trim()
    val prefix = CONVENTIONAL_PREFIX.find(title)
    val words  = listOfNotNull(
        prefix?.groupValues?.get(1),
        // A prefix that names no kind may be a place, as in "Home: add badges". "chore: add" stays a chore.
        title.removePrefix(prefix?.value.orEmpty()).takeWhile { it.isLetter() }
            .takeIf { prefix == null || prefix.groupValues[1].lowercase() !in ROUTINE_TYPES },
    )
    return words.firstNotNullOfOrNull { KIND_WORDS[it.lowercase()] } ?: CommitKind.OTHER
}

private val ROUTINE_TYPES = setOf("chore", "ci", "build", "style", "revert")

// ── Levels ───────────────────────────────────────────────────

/** Total XP needed to be at [level]. Level 2 takes 100, and each level after takes 100 more than the last. */
fun xpForLevel(level: Int): Int = 50 * level * (level - 1)

fun levelForXp(xp: Int): Int = generateSequence(1) { it + 1 }.first { xp < xpForLevel(it + 1) }

// ── What has been earned ─────────────────────────────────────

/**
 * The XP each commit earned, by short commit id. Kept so that XP never goes down, even if a
 * repository disappears or the rules change, and so that new commits can be told from old ones.
 */
data class XpLedger(val earned: Map<String, Int>, val syncedOn: LocalDate) {
    val total get() = earned.values.sum()
}

internal fun ledgerKey(commitId: String) = commitId.take(12)

/** For storage, such as "2026-03-04;0a1b2c3d4e5f=45,1a2b3c4d5e6f=10". */
internal fun XpLedger.encode(): String = "$syncedOn;" + earned.entries.joinToString(",") { "${it.key}=${it.value}" }

internal fun decodeLedger(text: String): XpLedger? {
    val syncedOn = LocalDate.Formats.ISO.parseOrNull(text.substringBefore(";")) ?: return null
    val earned = text.substringAfter(";").split(",").mapNotNull { entry ->
        entry.substringAfter("=", "").toIntOrNull()?.let { entry.substringBefore("=") to it }
    }
    return XpLedger(earned.toMap(), syncedOn)
}

/** A commit as shown in the app. */
data class ScoredCommit(
    val id: String,
    val title: String,
    val repo: String,
    val score: CommitScore,
    // What it earned at the time, which later changes to the rules don't alter.
    val xp: Int,
    val timeAgo: String,
)

/** New XP since the last check. [newLevel] is set when it was enough to level up. */
data class XpGain(val xp: Int, val commits: Int, val newLevel: Int?)

data class XpProgress(
    val total: Int,
    // Newest first. Empty until GitHub answers.
    val recent: List<ScoredCommit> = emptyList(),
) {
    val level = levelForXp(total)
    val intoLevel = total - xpForLevel(level)
    val levelSize = xpForLevel(level + 1) - xpForLevel(level)
}
