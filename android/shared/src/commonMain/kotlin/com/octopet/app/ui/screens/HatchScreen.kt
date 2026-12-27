package com.octopet.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.AppState
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.ui.components.PrimaryButton
import com.octopet.app.ui.components.QuietButton
import com.octopet.app.ui.creature.OctoPet
import com.octopet.app.ui.creature.PALETTES
import com.octopet.app.ui.creature.PetAnimator
import com.octopet.app.ui.creature.variantFor
import com.octopet.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The egg cracks by itself when nobody taps it, so nobody gets stuck here.
private const val FIRST_CRACK_MS = 5000L
private const val NEXT_CRACK_MS = 2500L
private const val LAST_CRACK_MS = 900L

@Composable
internal fun HatchScreen(
    state: AppState,
    onShowCard: () -> Unit,
    onDone: () -> Unit,
) {
    val variant = remember(state.variantSeed) { variantFor(state.variantSeed) }
    val haptics = LocalHapticFeedback.current
    var cracks by rememberSaveable { mutableIntStateOf(0) }
    var hatched by rememberSaveable { mutableStateOf(false) }
    val pet = remember { PetAnimator(if (hatched) state.stage else PetStage.EGG, PetMood.HAPPY) }

    fun crack() {
        if (cracks == PetAnimator.CRACKS_TO_HATCH) return
        cracks++
        pet.crackEgg()
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    LaunchedEffect(cracks) {
        if (hatched) return@LaunchedEffect
        when (cracks) {
            0 -> delay(FIRST_CRACK_MS)
            PetAnimator.CRACKS_TO_HATCH -> {
                delay(LAST_CRACK_MS)
                pet.hatch(state.stage)
                hatched = true
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                return@LaunchedEffect
            }
            else -> delay(NEXT_CRACK_MS)
        }
        crack()
    }

    val glow by animateColorAsState(if (hatched) variant.belly else ButterSoft, tween(700))
    BoxWithConstraints(Modifier.fillMaxSize().background(Paper).background(Brush.verticalGradient(listOf(glow, Paper)))) {
        val compact = maxHeight < 520.dp
        val petSize = if (compact) 100.dp else 260.dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .systemBarsPadding()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(Modifier)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HatchTitle(hatched, variant.name, compact)
                Spacer(Modifier.height(if (compact) 0.dp else 40.dp))
                Box(contentAlignment = Alignment.Center) {
                    Rays(shown = hatched, color = variant.body, size = petSize)
                    Box(
                        if (hatched) Modifier else Modifier
                            .semantics { contentDescription = "Your egg" }
                            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Crack", role = Role.Button) { crack() },
                    ) {
                        OctoPet(
                            stage = if (hatched) state.stage else PetStage.EGG,
                            mood = PetMood.HAPPY,
                            size = petSize,
                            variantSeed = state.variantSeed,
                            interactive = hatched,
                            pet = pet,
                        )
                    }
                }
            }
            // Takes its space from the start, so that the pet stays where it hatched.
            Box(Modifier.height(if (compact) 56.dp else 132.dp)) {
                this@Column.AnimatedVisibility(
                    visible = hatched,
                    enter = fadeIn(tween(400, delayMillis = 900)) + slideInVertically(tween(400, delayMillis = 900)) { it / 3 },
                ) {
                    if (compact) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { PrimaryButton("See its pet card", onClick = onShowCard) }
                            QuietButton("Go to Home", onClick = onDone)
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            PrimaryButton("See its pet card", onClick = onShowCard)
                            QuietButton("Go to Home", onClick = onDone)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HatchTitle(hatched: Boolean, color: String, compact: Boolean) {
    Crossfade(hatched) { done ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (done) "It hatched!" else "Your egg is moving",
                color = Ink,
                fontSize = if (compact) 24.sp else 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
            Text(
                if (done) "Meet your $color octopet, one of ${PALETTES.size} colors." else "Tap it to help it out.",
                color = InkSoft,
                fontSize = if (compact) 14.sp else 16.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Rays(shown: Boolean, color: Color, size: Dp) {
    val reach by animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 120f))
    val angle by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing)))
    // The beams are built once at full length, then only turned and scaled on each frame.
    Spacer(Modifier.size(size).drawWithCache {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val length = this.size.width * 0.85f
        val beams = beams(center, length)
        val light = Brush.radialGradient(listOf(color.copy(alpha = 0.32f), Color.Transparent), center, length)
        onDrawBehind {
            if (reach > 0f) rotate(angle) { scale(reach) { drawPath(beams, light) } }
        }
    })
}

private fun beams(center: Offset, length: Float) = Path().apply {
    val step = 2f * PI.toFloat() / RAYS
    fun edge(angle: Float) = lineTo(center.x + cos(angle) * length, center.y + sin(angle) * length)
    for (i in 0 until RAYS) {
        moveTo(center.x, center.y)
        edge(step * (i - 0.25f))
        edge(step * (i + 0.25f))
        close()
    }
}

private const val RAYS = 12
