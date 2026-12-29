package com.octopet.app.data

/** What the pet has already reacted to, saved so that work done while the app was closed still counts as new. */
data class Seen(val petContributions: Int, val reachedGoals: Set<GoalKind>)

data class Celebration(
    val newContributions: Int,
    val goals: List<Goal>,
    /** The egg opened, which gets a screen of its own before anything else. */
    val hatched: Boolean = false,
    /** The stage the pet grew out of (sprout onward), so Home shows it while eating before the change. */
    val previousStage: PetStage? = null,
)

fun reachedGoals(goals: List<Goal>, stats: Stats): List<Goal> = goals.filter { it.kind.progress(stats) >= it.target }

fun seenNow(goals: List<Goal>, state: AppState) =
    Seen(state.petContributions, reachedGoals(goals, state.stats).map { it.kind }.toSet())

/**
 * What is new since [before], or null for nothing. The first time, [before] is null and nothing is new, because
 * the goals were reached before the pet was watching. A goal that is no longer reached, such as in a new month,
 * can be celebrated again.
 */
fun celebrationSince(before: Seen?, goals: List<Goal>, state: AppState): Celebration? {
    if (before == null) return null
    val more = (state.petContributions - before.petContributions).coerceAtLeast(0)
    val reached = reachedGoals(goals, state.stats).filter { it.kind !in before.reachedGoals }
    val beforeStage = stageForContribs(before.petContributions)
    val hatched = beforeStage == PetStage.EGG && state.stage != PetStage.EGG
    val previousStage = beforeStage.takeIf { !hatched && it != PetStage.EGG && state.stage > it }
    return if (more == 0 && reached.isEmpty() && !hatched && previousStage == null) {
        null
    } else {
        Celebration(more, reached, hatched, previousStage)
    }
}

internal fun Seen.encode(): String = "$petContributions;${reachedGoals.joinToString(",") { it.name }}"

internal fun decodeSeen(text: String): Seen? {
    val count = text.substringBefore(";").toIntOrNull() ?: return null
    val names = text.substringAfter(";", "").split(",")
    return Seen(count, GoalKind.entries.filter { it.name in names }.toSet())
}
