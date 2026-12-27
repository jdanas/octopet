package com.octopet.app.ui.creature

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage

/**
 * The pet. With [interactive], it reacts to taps and to being petted, and tells [onReaction] what it does.
 * Pass [pet] to make it celebrate.
 */
@Composable
internal fun OctoPet(
    stage: PetStage,
    mood: PetMood,
    size: Dp = 180.dp,
    animated: Boolean = true,
    variantSeed: Long = 0L,
    interactive: Boolean = false,
    onReaction: (PetReaction) -> Unit = {},
    pet: PetAnimator = remember { PetAnimator(stage, mood) },
) {
    val variant = remember(variantSeed) { variantFor(variantSeed) }
    SideEffect {
        pet.stage = stage
        pet.mood = mood
    }

    if (animated) LaunchedEffect(pet) {
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            pet.step((now - last) / 1e9f)
            last = now
        }
    }

    val haptics = LocalHapticFeedback.current
    val report by rememberUpdatedState(onReaction)
    val touch = if (!interactive) Modifier else Modifier
        .semantics {
            contentDescription = if (stage == PetStage.EGG) "Your egg" else "Your octopet"
            onClick(label = "Play") {
                pet.tap(100f, 100f)?.let(report)
                true
            }
        }
        .pointerInput(pet) {
            playWith(
                pet,
                onTap = { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey) },
                onPet = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                onReaction = { report(it) },
            )
        }

    Canvas(modifier = Modifier.size(size).then(touch)) {
        pet.frame // Reading this redraws the pet on every step.
        scale(this.size.width / 200f, pivot = Offset.Zero) { drawPet(pet, stage, mood, variant) }
    }
}

private const val HOLD_MILLIS = 320L

private suspend fun PointerInputScope.playWith(
    pet: PetAnimator,
    onTap: () -> Unit,
    onPet: () -> Unit,
    onReaction: (PetReaction) -> Unit,
) = awaitEachGesture {
    fun Offset.inPet() = Offset(x / size.width * 200f, y / size.height * 200f)

    val down = awaitFirstDown()
    val at = down.position.inPet()
    pet.press(at.x, at.y)
    try {
        val held = try {
            // Null means that the finger is scrolling the page instead.
            val up = withTimeout(HOLD_MILLIS) { waitForUpOrCancellation() }
            if (up != null) {
                up.consume()
                onTap()
                pet.tap(at.x, at.y)?.let(onReaction)
            }
            false
        } catch (_: PointerEventTimeoutCancellationException) {
            true
        }
        if (held) {
            pet.pet(at.x, at.y)?.let {
                onPet()
                onReaction(it)
            }
            do {
                val event = awaitPointerEvent()
                // Consumed, so that petting doesn't scroll the page.
                event.changes.forEach { it.consume() }
                val finger = event.changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }
                finger?.position?.inPet()?.let { pet.petMove(it.x, it.y) }
            } while (finger != null)
        }
    } finally {
        pet.release()
    }
}
