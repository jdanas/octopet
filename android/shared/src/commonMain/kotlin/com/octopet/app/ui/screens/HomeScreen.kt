package com.octopet.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.*
import com.octopet.app.ui.components.*
import com.octopet.app.ui.creature.OctoPet
import com.octopet.app.ui.creature.PetAnimator
import com.octopet.app.ui.creature.PetReaction
import com.octopet.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val CHEER_MS = 5000L

@Composable
fun HomeScreen(
    state: AppState,
    grid: List<List<Int>>,
    user: User = MockData.user,
    activity: List<ActivityItem>,
    freshness: DataFreshness = DataFreshness.Live,
    xpCard: @Composable () -> Unit = {},
    celebration: Celebration? = null,
    onCelebrationShown: () -> Unit = {},
    levelUp: Int? = null,
    onShowCard: () -> Unit = {},
) {
    val stageIdx = PetStage.entries.indexOf(state.stage)
    val nextStage = PetStage.entries.getOrNull(stageIdx + 1)
    // Progress toward the next stage is measured against post-signup contributions —
    // historical commits don't pre-hatch the egg.
    val progress = if (nextStage != null) {
        ((state.petContributions - state.stage.minContribs).toFloat() /
                (nextStage.minContribs - state.stage.minContribs))
            .coerceIn(0f, 1f)
    } else 1f

    val speechMessage = mapOf(
        PetMood.HAPPY    to "Just shipped some commits. I feel great!",
        PetMood.NEUTRAL  to "Hey — show me some code today?",
        PetMood.HUNGRY   to "I'm getting hungry... feed me commits!",
        PetMood.SLEEPING to "zzz... code a bit, I'll wake up.",
        PetMood.EXCITED  to "LET'S GO! You're on fire today!",
    )[state.mood] ?: ""

    // What the pet says about being touched or fed, for a moment.
    var reply by remember { mutableStateOf<Reply?>(null) }
    LaunchedEffect(reply) {
        delay(reply?.millis ?: return@LaunchedEffect)
        reply = null
    }

    val scroll = rememberScrollState()
    val pet = remember { PetAnimator(state.stage, state.mood) }
    val haptics = LocalHapticFeedback.current
    // Outlives the effect below, which restarts when the celebration is marked as shown.
    val scope = rememberCoroutineScope()
    // Scoring commits takes longer than loading, so a level-up can arrive while the pet is still eating or cheering.
    val stage = remember { Mutex() }
    suspend fun celebrate(line: String) {
        pet.cheer()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        reply = Reply(line, CHEER_MS)
        delay(CHEER_MS)
    }
    LaunchedEffect(celebration) {
        val news = celebration ?: return@LaunchedEffect
        delay(700) // Let the screen settle first.
        scope.launch {
            stage.withLock {
                scroll.animateScrollTo(0)
                if (news.newContributions > 0) {
                    val seconds = pet.munch(news.newContributions)
                    reply = Reply(if (news.newContributions == 1) "Yum! A new contribution." else "Yum! ${news.newContributions} new contributions.", 3400)
                    delay((seconds * 1000).toLong())
                }
                if (news.goals.isNotEmpty()) celebrate(news.goals.cheerLine())
            }
        }
        onCelebrationShown()
    }

    LaunchedEffect(levelUp) {
        val level = levelUp ?: return@LaunchedEffect
        delay(700)
        scope.launch {
            stage.withLock {
                scroll.animateScrollTo(0)
                celebrate("Level $level! Your commits made me stronger.")
            }
        }
    }

    val recentGrid = grid.takeLast(20)

    PaperBg {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .systemBarsPadding()
                .padding(bottom = 100.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "@${user.username}",
                        color = InkMuted,
                        fontFamily = JetBrainsMono,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = "Hey, ${user.displayName.split(" ").first()}",
                        color = Ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.5).sp,
                    )
                }
            }

            if (freshness is DataFreshness.Cached && freshness.offline) {
                Row(
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ButterSoft)
                        .border(1.dp, PaperLine, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = offlineMessage(freshness.savedOn),
                        color = InkSoft,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            // Pet hero card
            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(listOf(MossSoft, Paper))
                    )
                    .border(1.dp, PaperLine, RoundedCornerShape(28.dp))
                    .padding(20.dp),
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StageBadge(stage = state.stage.label, stageIndex = stageIdx)
                        Text(
                            text = "Pet card",
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(1.dp, PaperLine, CircleShape)
                                .clickable(role = Role.Button, onClick = onShowCard)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            color = Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        OctoPet(
                            stage = state.stage,
                            mood = state.mood,
                            size = 180.dp,
                            variantSeed = state.variantSeed,
                            interactive = true,
                            onReaction = { reply = Reply(it.line(user.displayName.split(" ").first())) },
                            pet = pet,
                        )
                    }

                    // Speech bubble
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(1.dp, PaperLine, RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Keeps the bubble as tall as the usual message, so a shorter reply doesn't move the page.
                        SpeechText(speechMessage, Modifier.alpha(0f).clearAndSetSemantics {})
                        AnimatedContent(
                            targetState = reply?.text ?: speechMessage,
                            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith fadeOut() using SizeTransform(clip = false) },
                            contentAlignment = Alignment.Center,
                        ) { message ->
                            SpeechText(message)
                        }
                    }

                    // Evolution progress
                    if (nextStage != null) {
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${state.petContributions} / ${nextStage.minContribs}",
                                color = InkMuted,
                                fontFamily = JetBrainsMono,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = "→ ${nextStage.label}",
                                color = InkMuted,
                                fontFamily = JetBrainsMono,
                                fontSize = 12.sp,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OctoProgressBar(value = progress, color = Moss)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            xpCard()

            Spacer(Modifier.height(12.dp))

            // Stat row
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OctoCard(
                    modifier = Modifier.weight(1f),
                    tone = CardTone.CORAL,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🔥", fontSize = 16.sp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Streak",
                            color = InkSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.4.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${state.stats.currentStreak}",
                            color = Ink,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = JetBrainsMono,
                        )
                        Text(
                            text = " days",
                            color = InkMuted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                OctoCard(
                    modifier = Modifier.weight(1f),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⬤", fontSize = 10.sp, color = MossDeep)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "This week",
                            color = InkSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.4.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${state.stats.thisWeek}",
                        color = Ink,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMono,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Heatmap card
            OctoCard(modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Last 20 weeks", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${state.stats.totalContributions} total",
                        color = InkMuted,
                        fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Heatmap(grid = recentGrid, gap = 3.dp)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("less", color = InkMuted, fontSize = 10.sp, fontFamily = JetBrainsMono)
                    Spacer(Modifier.width(4.dp))
                    listOf(Heat0, Heat1, Heat2, Heat3, Heat4).forEach { c ->
                        Spacer(Modifier.width(2.dp))
                        Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("more", color = InkMuted, fontSize = 10.sp, fontFamily = JetBrainsMono)
                }
            }

            Spacer(Modifier.height(12.dp))

            // Activity feed
            OctoCard(modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Text(
                    "Recent activity",
                    color = Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(10.dp))
                if (activity.isEmpty()) {
                    val emptyText = when (freshness) {
                        DataFreshness.Live ->
                            "Nothing here yet. Push a commit or open a pull request, and it will show up here."
                        is DataFreshness.Cached -> if (freshness.offline) {
                            "Couldn't reach GitHub to load recent activity."
                        } else {
                            "Checking GitHub…"
                        }
                    }
                    Text(
                        emptyText,
                        color = InkMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
                activity.forEachIndexed { i, item ->
                    if (i > 0) HorizontalDivider(color = PaperLine, thickness = 1.dp)
                    ActivityRow(item)
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val (bg, emoji) = when (item.kind) {
            ActivityKind.COMMIT -> MossSoft to "●"
            ActivityKind.PR     -> LavenderSoft to "⟲"
            ActivityKind.ISSUE  -> CoralSoft to "◎"
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            Text(emoji, fontSize = 14.sp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.message,
                color = Ink,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                "${item.repo} · ${item.timeAgo} ago",
                color = InkMuted,
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun SpeechText(message: String, modifier: Modifier = Modifier) {
    Text(
        text = "\"$message\"",
        modifier = modifier,
        color = Ink,
        fontSize = 14.sp,
        fontStyle = FontStyle.Italic,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** Not a data class, so that saying the same thing twice restarts the timer. */
private class Reply(val text: String, val millis: Long = 2800)

private fun List<Goal>.cheerLine(): String = singleOrNull()?.let {
    val period = if (it.kind == GoalKind.WEEK_CONTRIBUTIONS) "in the ${it.kind.period}" else it.kind.period
    "Goal reached! ${it.target} ${it.kind.unit} $period."
}
    ?: "You reached $size goals! Look at you go!"

private fun PetReaction.line(name: String): String = when (this) {
    PetReaction.HOP      -> "Boing!"
    PetReaction.FLIP     -> "Did you see that flip?"
    PetReaction.WAVE     -> "Hi, $name!"
    PetReaction.GIGGLE   -> "Hehe, that tickles!"
    PetReaction.INK      -> "Oops. I inked a little."
    PetReaction.DIZZY    -> "Whoa... the room is spinning."
    PetReaction.PETTED   -> "Mmm, right there."
    PetReaction.PEEK     -> "Five more minutes..."
    PetReaction.WAKE     -> "I'm up! I'm up!"
    PetReaction.EGG_ROCK -> "Something moved in there!"
    PetReaction.EGG_HOP  -> "It knocked back!"
    PetReaction.EGG_CRACK -> "Crack!"
    PetReaction.MUNCH    -> "Yum!"
    PetReaction.CHEER    -> "We did it!"
}
