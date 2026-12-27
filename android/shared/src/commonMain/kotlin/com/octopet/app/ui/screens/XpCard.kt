package com.octopet.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.*
import com.octopet.app.ui.components.*
import com.octopet.app.ui.theme.*
import kotlinx.coroutines.delay

private const val GAIN_SHOWN_MS = 6000L

@Composable
fun XpCard(xp: XpProgress?, gain: XpGain?, failed: Boolean, onGainShown: () -> Unit) {
    LaunchedEffect(gain) {
        if (gain != null) {
            delay(GAIN_SHOWN_MS)
            onGainShown()
        }
    }
    OctoCard(Modifier.screenWidth()) {
        if (xp == null) {
            CardTitle("Commit XP")
            Spacer(Modifier.height(6.dp))
            Note(if (failed) "Couldn't score your commits. Pull down to try again." else "Scoring your commits…")
            return@OctoCard
        }
        LevelProgress(xp.total, gained = gain?.xp ?: 0)
        AnimatedVisibility(gain != null) {
            // Keeps the words while the banner closes.
            val last = remember { mutableStateOf(gain) }
            if (gain != null) last.value = gain
            last.value?.let { GainBanner(it) }
        }
        Spacer(Modifier.height(10.dp))
        if (xp.recent.isEmpty()) {
            Note(if (failed) "Couldn't check for new commits. Pull down to try again." else "Push a commit to earn XP. Bigger, more useful commits earn more.")
        }
        CommitList(xp.recent)
    }
}

/** Counts up from the old total. A component of its own, so that counting redraws only this part of the card. */
@Composable
private fun LevelProgress(total: Int, gained: Int) {
    var target by remember { mutableIntStateOf(total - gained) }
    LaunchedEffect(total) { target = total }
    val shown = XpProgress(animateIntAsState(target, tween(1200)).value)

    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Lavender), contentAlignment = Alignment.Center) {
                MonoText("${shown.level}", 18.sp, color = Paper, weight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text("Level ${shown.level}", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                MonoText("${shown.levelSize - shown.intoLevel} XP to level ${shown.level + 1}", 12.sp)
            }
            MonoText("${shown.total} XP", 13.sp, color = InkSoft, weight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        OctoProgressBar(shown.intoLevel.toFloat() / shown.levelSize, Lavender)
    }
}

@Composable
private fun CommitList(commits: List<ScoredCommit>) {
    var openCommit by remember { mutableStateOf<String?>(null) }
    commits.forEachIndexed { i, commit ->
        if (i > 0) HorizontalDivider(color = PaperLine)
        CommitRow(commit, open = openCommit == commit.id) {
            openCommit = if (openCommit == commit.id) null else commit.id
        }
    }
}

@Composable
private fun GainBanner(gain: XpGain) {
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ButterSoft)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (gain.newLevel != null) {
            Text("Level up! You reached level ${gain.newLevel}", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "+${gain.xp} XP from ${gain.commits} new ${if (gain.commits == 1) "commit" else "commits"}",
            color = InkSoft, fontSize = 13.sp,
        )
    }
}

@Composable
private fun CommitRow(commit: ScoredCommit, open: Boolean, onClick: () -> Unit) {
    val rating = ratingFor(commit.xp)
    val (tint, ink) = when (rating) {
        CommitRating.SMALL -> PaperDeep to InkSoft
        CommitRating.SOLID -> MossSoft to MossDeep
        CommitRating.BIG   -> LavenderSoft to Ink
        CommitRating.EPIC  -> Butter to Ink
    }
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "See how this was scored", onClick = onClick).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(commit.title, color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                MonoText("${commit.repo} · ${commit.timeAgo} ago", 11.sp, maxLines = 1)
            }
            Text(
                rating.label,
                modifier = Modifier.clip(CircleShape).background(tint).padding(horizontal = 8.dp, vertical = 3.dp),
                color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            )
            StatNumber("+${commit.xp}", 14.sp)
        }
        AnimatedVisibility(open) {
            Text(commit.score.explain(), Modifier.padding(top = 4.dp), color = InkSoft, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

private fun CommitScore.explain(): String = when (kind) {
    CommitKind.MERGE -> "$baseXp for a merge. The commits in it earned their own XP."
    else -> listOfNotNull(
        "$baseXp for the commit",
        "${kind.xp} for ${kind.reason}".takeIf { kind.xp > 0 },
        "$sizeXp for its size ($lines lines)".takeIf { sizeXp > 0 },
    ).joinToString(" + ")
}
