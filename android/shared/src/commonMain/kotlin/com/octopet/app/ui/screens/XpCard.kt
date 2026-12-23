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
import com.octopet.app.ui.components.OctoCard
import com.octopet.app.ui.components.OctoProgressBar
import com.octopet.app.ui.theme.*
import kotlinx.coroutines.delay

private const val GAIN_SHOWN_MS = 6000L

/** The level, how far the next one is, and what the latest commits earned. */
@Composable
fun XpCard(
    xp: XpProgress?,
    gain: XpGain?,
    failed: Boolean,
    onGainShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(gain) {
        if (gain != null) {
            delay(GAIN_SHOWN_MS)
            onGainShown()
        }
    }
    OctoCard(modifier = modifier.fillMaxWidth()) {
        if (xp == null) {
            Text("Commit XP", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Note(if (failed) "Couldn't score your commits. Pull down to try again." else "Scoring your commits…")
            return@OctoCard
        }

        // Counts up from the old total, so new XP is seen arriving.
        var target by remember { mutableIntStateOf(xp.total - (gain?.xp ?: 0)) }
        LaunchedEffect(xp.total) { target = xp.total }
        val shown = XpProgress(animateIntAsState(target, tween(1200)).value)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Lavender), contentAlignment = Alignment.Center) {
                Text("${shown.level}", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
            }
            Column(Modifier.weight(1f)) {
                Text("Level ${shown.level}", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${shown.levelSize - shown.intoLevel} XP to level ${shown.level + 1}",
                    color = InkMuted, fontSize = 12.sp, fontFamily = JetBrainsMono,
                )
            }
            Text("${shown.total} XP", color = InkSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = JetBrainsMono)
        }
        Spacer(Modifier.height(10.dp))
        OctoProgressBar(value = shown.intoLevel.toFloat() / shown.levelSize, color = Lavender)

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
        var openCommit by remember { mutableStateOf<String?>(null) }
        xp.recent.forEachIndexed { i, commit ->
            if (i > 0) HorizontalDivider(color = PaperLine, thickness = 1.dp)
            CommitRow(commit, open = openCommit == commit.id) {
                openCommit = if (openCommit == commit.id) null else commit.id
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, color = InkMuted, fontSize = 13.sp, lineHeight = 19.sp)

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
                Text(
                    "${commit.repo} · ${commit.timeAgo} ago",
                    color = InkMuted, fontSize = 11.sp, fontFamily = JetBrainsMono,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                rating.label,
                modifier = Modifier.clip(CircleShape).background(tint).padding(horizontal = 8.dp, vertical = 3.dp),
                color = ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            )
            Text("+${commit.xp}", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono)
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
