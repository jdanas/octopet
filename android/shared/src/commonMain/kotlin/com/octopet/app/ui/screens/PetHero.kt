package com.octopet.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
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
private const val GROW_SPEECH_MS = 3800L
private const val SETTLE_MS = 700L

private val HeroShape = RoundedCornerShape(28.dp)
private val HeroGlow = Brush.verticalGradient(listOf(MossSoft, Paper))

/** Not a data class, so that saying the same thing twice restarts the timer. */
private class Reply(val text: String, val millis: Long = 2800)

private data class HeldStage(val stage: PetStage, val contributions: Int)

@Composable
internal fun PetHero(
    state: AppState,
    name: String,
    scroll: ScrollState,
    celebration: Celebration?,
    levelUp: Int?,
    onCelebrationShown: () -> Unit,
    onShowCard: () -> Unit,
) {
    var held by remember { mutableStateOf<HeldStage?>(null) }
    var revealed by remember { mutableStateOf<Celebration?>(null) }
    val pendingGrowth = celebration?.takeIf { !it.hatched && it.previousStage != null && it != revealed }
    val activeHold = held ?: pendingGrowth?.let { news ->
        val oldStage = news.previousStage!!
        HeldStage(
            stage = oldStage,
            contributions = (state.petContributions - news.newContributions).coerceAtLeast(oldStage.minContribs),
        )
    }
    val displayedStage = activeHold?.stage ?: state.stage
    val displayedContributions = activeHold?.contributions ?: state.petContributions

    val pet = remember { PetAnimator(displayedStage, state.mood) }
    var reply by remember { mutableStateOf<Reply?>(null) }
    LaunchedEffect(reply) {
        delay(reply?.millis ?: return@LaunchedEffect)
        reply = null
    }
    CelebrationEffects(
        pet = pet,
        stage = state.stage,
        petContributions = state.petContributions,
        scroll = scroll,
        celebration = celebration,
        levelUp = levelUp,
        onCelebrationShown = onCelebrationShown,
        onHoldStage = { held = it },
        onRevealGrowth = { news ->
            revealed = news
            held = null
        },
        say = { reply = it },
    )

    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .clip(HeroShape)
            .background(HeroGlow)
            .border(1.dp, PaperLine, HeroShape)
            .padding(20.dp),
    ) {
        SpreadRow {
            StageBadge(displayedStage)
            Text(
                "Pet card",
                modifier = Modifier
                    .panel(Color.White, CircleShape)
                    .clickable(role = Role.Button, onClick = onShowCard)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            OctoPet(
                stage = displayedStage,
                mood = state.mood,
                size = 180.dp,
                variantSeed = state.variantSeed,
                interactive = true,
                onReaction = { reply = Reply(it.line(name)) },
                pet = pet,
            )
        }
        SpeechBubble(usual = state.mood.line, message = reply?.text ?: state.mood.line)
        displayedStage.next?.let { next ->
            Spacer(Modifier.height(16.dp))
            SpreadRow {
                MonoText("$displayedContributions / ${next.minContribs}", 12.sp)
                MonoText("→ ${next.label}", 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            OctoProgressBar(displayedStage.progressTo(next, displayedContributions))
        }
    }
}

@Composable
private fun CelebrationEffects(
    pet: PetAnimator,
    stage: PetStage,
    petContributions: Int,
    scroll: ScrollState,
    celebration: Celebration?,
    levelUp: Int?,
    onCelebrationShown: () -> Unit,
    onHoldStage: (HeldStage?) -> Unit,
    onRevealGrowth: (Celebration) -> Unit,
    say: (Reply) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val latestStage by rememberUpdatedState(stage)
    val latestContributions by rememberUpdatedState(petContributions)
    // Outlives the effect below, which restarts when the celebration is marked as shown.
    val scope = rememberCoroutineScope()
    // Scoring commits takes longer than loading, so a level-up can arrive while the pet is still eating or cheering.
    val turn = remember { Mutex() }

    fun perform(act: suspend () -> Unit) = scope.launch {
        turn.withLock {
            scroll.animateScrollTo(0)
            act()
        }
    }
    suspend fun cheer(line: String) {
        pet.cheer()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        say(Reply(line, CHEER_MS))
        delay(CHEER_MS)
    }

    LaunchedEffect(celebration) {
        val news = celebration ?: return@LaunchedEffect
        val oldStage = news.previousStage?.takeIf { !news.hatched }
        if (oldStage != null) {
            onHoldStage(
                HeldStage(
                    stage = oldStage,
                    contributions = (latestContributions - news.newContributions).coerceAtLeast(oldStage.minContribs),
                ),
            )
        }
        perform {
            delay(SETTLE_MS)
            if (news.newContributions > 0) {
                val seconds = pet.munch(news.newContributions)
                say(Reply(if (news.newContributions == 1) "Yum! A new contribution." else "Yum! ${news.newContributions} new contributions.", 3400))
                delay((seconds * 1000).toLong())
            }
            if (oldStage != null) {
                val chargeSeconds = pet.prepareGrowth()
                delay((chargeSeconds * 1000).toLong())
                val targetStage = latestStage
                onRevealGrowth(news)
                val revealSeconds = pet.finishGrowth(targetStage)
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                say(Reply(targetStage.growthLine(), GROW_SPEECH_MS))
                onCelebrationShown()
                delay((revealSeconds * 1000).toLong())
            }
            if (news.goals.isNotEmpty()) cheer(news.goals.cheerLine())
        }
        if (oldStage == null) {
            delay(SETTLE_MS)
            onCelebrationShown()
        }
    }
    LaunchedEffect(levelUp) {
        val level = levelUp ?: return@LaunchedEffect
        delay(SETTLE_MS)
        perform { cheer("Level $level! Your commits made me stronger.") }
    }
}

@Composable
private fun SpeechBubble(usual: String, message: String) {
    Box(
        Modifier.fillMaxWidth().panel(Color.White, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Keeps the bubble as tall as the usual message, so a shorter reply doesn't move the page.
        SpeechText(usual, Modifier.alpha(0f).clearAndSetSemantics {})
        AnimatedContent(
            targetState = message,
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.9f)) togetherWith fadeOut() using SizeTransform(clip = false) },
            contentAlignment = Alignment.Center,
        ) { SpeechText(it) }
    }
}

@Composable
private fun SpeechText(message: String, modifier: Modifier = Modifier) =
    Text("\"$message\"", modifier, color = Ink, fontSize = 14.sp, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center)

private val PetMood.line: String
    get() = when (this) {
        PetMood.HAPPY    -> "Just shipped some commits. I feel great!"
        PetMood.NEUTRAL  -> "Hey, show me some code today?"
        PetMood.HUNGRY   -> "I'm getting hungry... feed me commits!"
        PetMood.SLEEPING -> "zzz... code a bit, I'll wake up."
        PetMood.EXCITED  -> "LET'S GO! You're on fire today!"
    }

private fun List<Goal>.cheerLine(): String {
    val goal = singleOrNull() ?: return "You reached $size goals! Look at you go!"
    val period = if (goal.kind == GoalKind.WEEK_CONTRIBUTIONS) "in the ${goal.kind.period}" else goal.kind.period
    return "Goal reached! ${goal.target} ${goal.kind.unit} $period."
}

private fun PetStage.growthLine(): String = when (this) {
    PetStage.EGG       -> "Something moved in there!"
    PetStage.SPROUT    -> "I'm a sprout now!"
    PetStage.HATCHLING -> "I grew into a hatchling!"
    PetStage.FLEDGLING -> "Look at me! I'm a fledgling now!"
    PetStage.ELDER     -> "An elder at last! Look how far we've come."
}

private fun PetReaction.line(name: String): String = when (this) {
    PetReaction.HOP         -> "Boing!"
    PetReaction.FLIP        -> "Did you see that flip?"
    PetReaction.WAVE        -> "Hi, $name!"
    PetReaction.GIGGLE      -> "Hehe, that tickles!"
    PetReaction.INK         -> "Oops. I inked a little."
    PetReaction.DIZZY       -> "Whoa... the room is spinning."
    PetReaction.PETTED      -> "Mmm, right there."
    PetReaction.PEEK        -> "Five more minutes..."
    PetReaction.WAKE        -> "I'm up! I'm up!"
    PetReaction.EGG_ROCK    -> "Something moved in there!"
    PetReaction.EGG_HOP     -> "It knocked back!"
    PetReaction.EGG_CRACK   -> "Crack!"
    PetReaction.MUNCH       -> "Yum!"
    PetReaction.CHEER       -> "We did it!"
    PetReaction.GROW_CHARGE -> "Whoa, I'm glowing!"
    PetReaction.GROW_REVEAL -> "Look how much I grew!"
}
