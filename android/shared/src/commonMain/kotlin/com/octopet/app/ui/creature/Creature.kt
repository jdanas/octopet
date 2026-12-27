package com.octopet.app.ui.creature

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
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
import com.octopet.app.ui.theme.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// All drawing uses a 200×200 virtual coordinate space (matching the SVG viewBox),
// scaled to the canvas at draw time. PetAnimator decides the motion.

// ── Mystery-box palettes ─────────────────────────────────────
// One palette per "species" the egg can hatch into. Picked deterministically
// from the user's variantSeed at sign-up. The egg itself is identical across
// palettes — the surprise is revealed only when it hatches.

data class OctoVariant(
    val name: String,
    val body: Color,
    val bodyDark: Color,
    val belly: Color,
    val cheek: Color,
)

internal val PALETTES = listOf(
    OctoVariant("Moss", Color(0xFF6B9E4F), Color(0xFF4A7A36), Color(0xFFC8E0A8), Color(0xFFF5A9A0)),
    OctoVariant("Coral", Color(0xFFD96B4A), Color(0xFFA34B30), Color(0xFFFAE3DA), Color(0xFFFFC9A8)),
    OctoVariant("Lavender", Color(0xFF9278D4), Color(0xFF6B539E), Color(0xFFEDE7FA), Color(0xFFF5A9A0)),
    OctoVariant("Sky", Color(0xFF5A8FB8), Color(0xFF3F6C8E), Color(0xFFD4E8F3), Color(0xFFF5A9A0)),
    OctoVariant("Rose", Color(0xFFD86B8E), Color(0xFFA34B68), Color(0xFFFAD9E3), Color(0xFFFAC4D2)),
    OctoVariant("Sand", Color(0xFFC9A050), Color(0xFF8E6F2E), Color(0xFFFAF1D6), Color(0xFFF5A9A0)),
    OctoVariant("Mint", Color(0xFF52B79A), Color(0xFF347D67), Color(0xFFD2EFE3), Color(0xFFF5A9A0)),
    OctoVariant("Slate", Color(0xFF6E7A8A), Color(0xFF4A5563), Color(0xFFDDE3EB), Color(0xFFF5A9A0)),
)

private val DefaultVariant = PALETTES[0]

fun variantFor(seed: Long): OctoVariant {
    if (seed == 0L) return DefaultVariant
    return PALETTES[kotlin.random.Random(seed).nextInt(PALETTES.size)]
}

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
        pet.frame // Redraw on every step.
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

// ── Drawing ──────────────────────────────────────────────────

private const val GROUND = 176f

private fun DrawScope.drawPet(pet: PetAnimator, stage: PetStage, mood: PetMood, v: OctoVariant) {
    val build = BUILDS[stage]
    if (stage == PetStage.SPROUT) {
        drawOval(Color(0xFF6B5437).copy(alpha = 0.4f), topLeft = Offset(50f, 153f), size = Size(100f, 24f))
    } else {
        // The shadow stays on the ground and shrinks as the pet leaves it.
        val w = (build?.let { it.halfWidth * 1.7f } ?: 84f) * (1f + pet.height / 140f)
        drawOval(Color.Black.copy(alpha = 0.1f), topLeft = Offset(100f - w / 2f, GROUND - 5f), size = Size(w, 11f))
    }
    // Ink hangs behind the pet, everything else floats in front.
    pet.particles.forEach { if (it.kind == ParticleKind.INK) drawParticle(it) }

    val stretch = (pet.squash.value + sin(pet.time * if (pet.asleep) 1.7f else 2.6f) * 0.018f).coerceIn(-0.4f, 0.4f)
    withTransform({
        translate(left = pet.shakeX, top = pet.height)
        rotate(pet.lean.value + pet.rock, pivot = Offset(100f, GROUND))
        // Wider when it is squashed and thinner when it stretches, so it keeps its volume.
        scale(scaleX = (1f - stretch * 0.7f) * pet.scale, scaleY = (1f + stretch) * pet.scale, pivot = Offset(100f, GROUND))
        rotate(pet.turn, pivot = Offset(100f, 112f))
    }) {
        when {
            stage == PetStage.EGG -> drawEgg(pet.crack)
            build == null -> drawSprout(pet, mood, v)
            else -> drawOcto(build, pet, mood, v)
        }
    }

    pet.particles.forEach { if (it.kind != ParticleKind.INK) drawParticle(it) }
    if (pet.reaction == PetReaction.DIZZY && build != null) {
        for (i in 0 until 3) {
            val a = pet.time * 5f + i * 2f * PI.toFloat() / 3f
            drawStar(100f + pet.lean.value * 1.8f + cos(a) * 44f, build.top - 4f + sin(a) * 9f, 6f, a, 1f)
        }
    }
}

private fun DrawScope.drawEgg(crack: Float) {
    drawOval(EggShell, topLeft = Offset(45f, 42f), size = Size(110f, 136f))
    val crack1 = Path().apply { moveTo(75f, 90f); lineTo(85f, 100f); lineTo(80f, 110f); lineTo(92f, 120f) }
    drawPath(crack1, EggShellDark, style = line(1.5f))
    val crack2 = Path().apply { moveTo(120f, 85f); lineTo(115f, 95f); lineTo(125f, 105f) }
    drawPath(crack2, EggShellDark, style = line(1.5f))
    drawCircle(EggShellDark.copy(alpha = 0.4f), radius = 4f, center = Offset(85f, 130f))
    drawCircle(EggShellDark.copy(alpha = 0.4f), radius = 3f, center = Offset(115f, 140f))
    drawCircle(EggShellDark.copy(alpha = 0.4f), radius = 2.5f, center = Offset(105f, 85f))
    if (crack <= 0f) return
    // The crack grows from the middle to both sides, and light comes through as it widens.
    clipRect(left = 100f - 57f * crack, right = 100f + 57f * crack) {
        drawPath(HATCH_CRACK, EggShellDark, style = line(3f + 5f * crack))
        drawPath(HATCH_CRACK, CrownGoldLight, style = line(1f + 3.5f * crack))
    }
}

private val HATCH_CRACK = Path().apply {
    moveTo(47f, 101f)
    for ((x, y) in listOf(58f to 92f, 68f to 106f, 80f to 94f, 91f to 109f, 102f to 95f, 113f to 108f, 124f to 93f, 135f to 105f, 144f to 95f, 153f to 101f)) lineTo(x, y)
    moveTo(80f, 94f); lineTo(74f, 80f); lineTo(80f, 71f)
    moveTo(113f, 108f); lineTo(121f, 121f); lineTo(115f, 133f)
}

private fun DrawScope.drawSprout(pet: PetAnimator, mood: PetMood, v: OctoVariant) {
    val sway = sin(pet.phase) * 1.8f
    val stem = Path().apply { moveTo(100f, 168f); quadraticTo(100f, 145f, 100f + sway, 128f) }
    drawPath(stem, v.bodyDark, style = line(8f))
    // The leaves are its arms.
    fun leaf(side: Float, raised: Float) {
        val wave = sin(pet.phase + 0.6f * side) * 4f + raised * sin(pet.time * 14f) * 14f
        withTransform({ rotate(-side * (raised * 55f + wave), pivot = Offset(100f + sway + side * 18f, 112f)) }) {
            drawOval(v.body, topLeft = Offset(100f + sway + (if (side < 0) -46f else 10f), 101f), size = Size(36f, 18f))
        }
    }
    leaf(-1f, pet.leftArm.value)
    leaf(1f, pet.rightArm.value)
    drawOval(v.body, topLeft = Offset(72f + sway, 89f), size = Size(56f, 52f))
    drawOval(v.belly, topLeft = Offset(80f + sway + pet.gazeX.value, 105f), size = Size(40f, 30f))
    drawFace(pet, mood, v, x = 100f + sway, y = 110f, eyeGap = 9f, eye = 4f, turnBy = 3f)
}

/** How an octopus stage is built. Later stages are larger, and grow spikes and then a crown. */
private class Build(
    val halfWidth: Float,
    val top: Float,
    val bottom: Float,
    val legs: Int,
    val legLength: Float,
    val legWidth: Float,
    val eyeGap: Float,
    val eye: Float,
    val faceY: Float,
)

private val BUILDS = mapOf(
    PetStage.HATCHLING to Build(47f, 62f, 156f, legs = 4, legLength = 36f, legWidth = 17f, eyeGap = 16f, eye = 6.5f, faceY = 103f),
    PetStage.FLEDGLING to Build(56f, 52f, 158f, legs = 5, legLength = 42f, legWidth = 18f, eyeGap = 19f, eye = 7.5f, faceY = 99f),
    PetStage.ELDER     to Build(61f, 44f, 160f, legs = 5, legLength = 46f, legWidth = 20f, eyeGap = 21f, eye = 8f, faceY = 99f),
)

private fun DrawScope.drawOcto(b: Build, pet: PetAnimator, mood: PetMood, v: OctoVariant) {
    val behind = lerp(v.body, v.bodyDark, 0.55f)
    for (i in 0 until b.legs - 1) drawLeg(b, pet, (i + 0.5f) / (b.legs - 1) * 2f - 1f, i + 0.5f, 0f, behind, null)
    for (i in 0 until b.legs) {
        val raised = when (i) {
            0 -> pet.leftArm.value
            b.legs - 1 -> pet.rightArm.value
            else -> 0f
        }
        drawLeg(b, pet, i / (b.legs - 1f) * 2f - 1f, i.toFloat(), raised, v.body, v.bodyDark)
    }

    val middle = b.top + (b.bottom - b.top) * 0.47f
    val l = 100f - b.halfWidth
    val r = 100f + b.halfWidth
    val body = Path().apply {
        moveTo(l, middle)
        quadraticTo(l, b.top, 100f, b.top)
        quadraticTo(r, b.top, r, middle)
        quadraticTo(r, b.bottom - 4f, 100f, b.bottom)
        quadraticTo(l, b.bottom - 4f, l, middle)
        close()
    }
    // The face, belly and crown shift with the gaze, which reads as the head turning.
    val turnX = pet.gazeX.value
    if (b.legs > 4) drawCrown(pet.stage, v, turnX * 2.5f)
    drawPath(body, v.body)
    val belly = b.halfWidth * 0.7f
    drawOval(v.belly, topLeft = Offset(100f - belly + turnX * 3f, middle - 8f), size = Size(belly * 2f, b.bottom - middle + 2f))
    drawFace(pet, mood, v, 100f, b.faceY, b.eyeGap, b.eye, turnBy = 6f)
}

private fun DrawScope.drawCrown(stage: PetStage, v: OctoVariant, dx: Float) = withTransform({ translate(dx, 0f) }) {
    if (stage == PetStage.FLEDGLING) {
        val spikes = Path().apply {
            moveTo(80f, 60f); lineTo(85f, 42f); lineTo(94f, 56f); close()
            moveTo(92f, 58f); lineTo(100f, 36f); lineTo(108f, 58f); close()
            moveTo(106f, 56f); lineTo(115f, 42f); lineTo(120f, 60f); close()
        }
        drawPath(spikes, v.bodyDark)
    } else {
        val crown = Path().apply {
            moveTo(74f, 56f); lineTo(79f, 30f); lineTo(88f, 43f); lineTo(100f, 26f); lineTo(112f, 43f); lineTo(121f, 30f); lineTo(126f, 56f)
            close()
        }
        drawPath(crown, CrownGold)
        drawCircle(CrownGoldLight, radius = 3f, center = Offset(100f, 36f))
        drawCircle(CrownGoldLight, radius = 2f, center = Offset(83f, 41f))
        drawCircle(CrownGoldLight, radius = 2f, center = Offset(117f, 41f))
    }
}

/** One tentacle. [side] runs from -1 on the left to 1 on the right, and [raised] lifts it like an arm. */
private fun DrawScope.drawLeg(b: Build, pet: PetAnimator, side: Float, index: Float, raised: Float, color: Color, suckers: Color?) {
    val up = raised.coerceIn(0f, 1.2f)
    val ripple = sin(pet.phase + index * 0.9f)
    val spread = pet.legSpread.value
    val hello = up * sin(pet.time * 13f) * 16f
    val rootX = 100f + side * (b.halfWidth * 0.72f + up * b.halfWidth * 0.1f)
    val rootY = b.bottom - 14f - abs(side) * 8f - up * 24f
    // Degrees from straight down, outwards.
    val angle = side * (26f + spread * 26f + up * 96f) + ripple * 4f + side * hello
    val curl = side * (52f + spread * 30f - up * 30f) + ripple * 12f + side * hello * 1.5f
    val length = b.legLength * (1f - abs(side) * 0.06f + up * 0.25f)

    val outer = ArrayList<Offset>(LEG_POINTS + 1)
    val inner = ArrayList<Offset>(LEG_POINTS + 1)
    var x = rootX
    var y = rootY
    var tip = 0f
    val dots = ArrayList<Offset>(2)
    for (i in 0..LEG_POINTS) {
        val p = i / LEG_POINTS.toFloat()
        val a = (angle + curl * p * p) * PI.toFloat() / 180f
        val dx = sin(a)
        val dy = cos(a)
        val half = b.legWidth / 2f * (1f - 0.5f * p)
        outer += Offset(x + dy * half, y - dx * half)
        inner += Offset(x - dy * half, y + dx * half)
        if (i == LEG_POINTS * 3 / 4 || i == LEG_POINTS) dots += Offset(x, y)
        tip = half
        if (i < LEG_POINTS) {
            x += dx * length / LEG_POINTS
            y += dy * length / LEG_POINTS
        }
    }
    val leg = Path().apply {
        moveTo(outer[0].x, outer[0].y)
        outer.forEach { lineTo(it.x, it.y) }
        inner.asReversed().forEach { lineTo(it.x, it.y) }
        close()
    }
    drawPath(leg, color)
    drawCircle(color, radius = tip, center = Offset(x, y))
    if (suckers != null) dots.forEachIndexed { i, at -> drawCircle(suckers, radius = 2.2f - i * 0.4f, center = at) }
}

private const val LEG_POINTS = 12

// ── Face ─────────────────────────────────────────────────────

private fun line(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawFace(pet: PetAnimator, mood: PetMood, v: OctoVariant, x: Float, y: Float, eyeGap: Float, eye: Float, turnBy: Float) {
    val cx = x + pet.gazeX.value * turnBy
    val cy = y + pet.gazeY.value * turnBy * 0.6f
    val u = eye / 6f

    val blush = pet.blush.value.coerceIn(0f, 1f)
    if (blush > 0.02f) {
        drawCircle(v.cheek.copy(alpha = blush), radius = 5.5f * u, center = Offset(cx - eyeGap - 10f * u, cy + 13f * u))
        drawCircle(v.cheek.copy(alpha = blush), radius = 5.5f * u, center = Offset(cx + eyeGap + 10f * u, cy + 13f * u))
    }
    drawEye(pet, cx - eyeGap, cy, eye, side = -1f)
    drawEye(pet, cx + eyeGap, cy, eye, side = 1f)
    if (mood == PetMood.HUNGRY && pet.eyes == Eyes.OPEN) {
        for (side in listOf(-1f, 1f)) {
            drawLine(Ink, Offset(cx + side * (eyeGap - 4f * u), cy - 12f * u), Offset(cx + side * (eyeGap + 5f * u), cy - 9f * u), 2f * u, StrokeCap.Round)
        }
    }
    drawMouth(pet.mouth, cx, cy + 17f * u, u)
}

private fun DrawScope.drawEye(pet: PetAnimator, cx: Float, cy: Float, r: Float, side: Float) {
    fun arc(bend: Float) = drawPath(
        Path().apply { moveTo(cx - r, cy); quadraticTo(cx, cy + r * bend, cx + r, cy) }, Ink, style = line(r * 0.38f),
    )
    val open = when (pet.eyes) {
        Eyes.SMILING -> return arc(-1.6f)
        Eyes.CLOSED -> return arc(1f)
        Eyes.PEEKING -> if (side < 0) return arc(1f) else 0.6f
        Eyes.DIZZY -> {
            val swirl = Path()
            for (i in 0..26) {
                val a = side * (i * 0.5f + pet.time * 7f)
                val d = r * 1.15f * i / 26f
                if (i == 0) swirl.moveTo(cx, cy) else swirl.lineTo(cx + cos(a) * d, cy + sin(a) * d)
            }
            return drawPath(swirl, Ink, style = line(r * 0.26f))
        }
        Eyes.WIDE -> 1f
        Eyes.OPEN -> 1f - pet.blink
    }
    if (open < 0.25f) return arc(0.3f)
    val size = if (pet.eyes == Eyes.WIDE) r * 1.18f else r
    val x = cx + pet.gazeX.value * r * 0.25f
    val y = cy + pet.gazeY.value * r * 0.2f
    drawOval(Ink, topLeft = Offset(x - size, y - size * open), size = Size(size * 2f, size * 2f * open))
    drawCircle(Color.White, radius = size * 0.36f * open, center = Offset(x + size * 0.32f, y - size * 0.36f * open))
    drawCircle(Color.White.copy(alpha = 0.8f), radius = size * 0.16f * open, center = Offset(x - size * 0.35f, y + size * 0.36f * open))
}

private fun DrawScope.drawMouth(mouth: Mouth, cx: Float, cy: Float, u: Float) {
    fun arc(width: Float, bend: Float) = drawPath(
        Path().apply { moveTo(cx - width * u, cy); quadraticTo(cx, cy + bend * u, cx + width * u, cy) }, Ink, style = line(2.1f * u),
    )
    when (mouth) {
        Mouth.SMILE -> arc(8f, 9f)
        Mouth.FLAT -> arc(6f, 1.5f)
        Mouth.SAD -> arc(7f, -7f)
        Mouth.ASLEEP -> arc(4f, 4f)
        Mouth.ROUND -> drawOval(Ink, topLeft = Offset(cx - 4f * u, cy - 4f * u), size = Size(8f * u, 10f * u))
        Mouth.LAUGH -> {
            val open = Path().apply {
                moveTo(cx - 9f * u, cy - 2f * u)
                quadraticTo(cx, cy, cx + 9f * u, cy - 2f * u)
                cubicTo(cx + 8f * u, cy + 13f * u, cx - 8f * u, cy + 13f * u, cx - 9f * u, cy - 2f * u)
                close()
            }
            drawPath(open, Ink)
            drawOval(Coral, topLeft = Offset(cx - 4.5f * u, cy + 3.5f * u), size = Size(9f * u, 4.5f * u))
        }
    }
}

// ── Particles ────────────────────────────────────────────────

private val BITES = listOf(Heat3, Heat2, Heat4)
private val CONFETTI = listOf(Coral, Butter, Moss, Lavender)

private fun DrawScope.drawParticle(p: Particle) {
    // Pops in, then fades out over the last 40%.
    val r = p.size * (p.life / 0.12f).coerceAtMost(1f)
    val alpha = ((1f - p.life) / 0.4f).coerceIn(0f, 1f)
    when (p.kind) {
        ParticleKind.INK -> drawCircle(Color(0xFF3A3550).copy(alpha = alpha * 0.55f), radius = r * (0.6f + p.life), center = Offset(p.x, p.y))
        ParticleKind.CHIP -> drawCircle(EggShellDark.copy(alpha = alpha), radius = r, center = Offset(p.x, p.y))
        ParticleKind.SHELL -> withTransform({ rotate(p.age * (if (p.tint % 2 == 0) 340f else -260f) + p.tint * 50f, pivot = Offset(p.x, p.y)) }) {
            val piece = Path().apply {
                moveTo(p.x - r, p.y + r * 0.3f)
                lineTo(p.x - r * 0.4f, p.y - r * 0.8f)
                lineTo(p.x + r * 0.7f, p.y - r * (0.5f + p.tint % 3 * 0.15f))
                lineTo(p.x + r, p.y + r * 0.4f)
                lineTo(p.x + r * 0.2f, p.y + r * 0.2f)
                lineTo(p.x - r * 0.3f, p.y + r * 0.8f)
                close()
            }
            drawPath(piece, (if (p.tint % 3 == 0) EggShellDark else EggShell).copy(alpha = alpha))
        }
        ParticleKind.HEART -> {
            val x = p.x + sin(p.age * 5f) * 3f
            val heart = Path().apply {
                moveTo(x, p.y + r)
                cubicTo(x - r * 1.9f, p.y - r * 0.2f, x - r * 0.8f, p.y - r * 1.4f, x, p.y - r * 0.4f)
                cubicTo(x + r * 0.8f, p.y - r * 1.4f, x + r * 1.9f, p.y - r * 0.2f, x, p.y + r)
                close()
            }
            drawPath(heart, Color(0xFFE8607A).copy(alpha = alpha))
        }
        ParticleKind.BITE -> withTransform({ rotate(p.age * 260f, pivot = Offset(p.x, p.y)) }) {
            // A square from the contribution calendar.
            drawRoundRect(BITES[p.tint % BITES.size], Offset(p.x - r, p.y - r), Size(r * 2f, r * 2f), CornerRadius(r * 0.45f))
        }
        ParticleKind.CONFETTI -> withTransform({ rotate(p.age * 300f + p.tint * 40f, pivot = Offset(p.x, p.y)) }) {
            // Narrows and widens, as paper does when it flutters.
            val w = r * (0.25f + 0.75f * abs(cos(p.age * 7f + p.tint)))
            drawRect(CONFETTI[p.tint % CONFETTI.size].copy(alpha = alpha), Offset(p.x - w / 2f, p.y - r * 0.8f), Size(w, r * 1.6f))
        }
        ParticleKind.STAR -> drawStar(p.x, p.y, r, p.age * 4f, alpha)
        ParticleKind.ZZZ -> {
            val z = Path().apply {
                moveTo(p.x - r / 2f, p.y - r / 2f); lineTo(p.x + r / 2f, p.y - r / 2f)
                lineTo(p.x - r / 2f, p.y + r / 2f); lineTo(p.x + r / 2f, p.y + r / 2f)
            }
            drawPath(z, Ink.copy(alpha = alpha * 0.5f), style = line(1.8f))
        }
    }
}

private fun DrawScope.drawStar(x: Float, y: Float, r: Float, spin: Float, alpha: Float) {
    val star = Path()
    for (i in 0 until 10) {
        val a = spin + i * PI.toFloat() / 5f
        val d = if (i % 2 == 0) r else r * 0.48f
        if (i == 0) star.moveTo(x + sin(a) * d, y - cos(a) * d) else star.lineTo(x + sin(a) * d, y - cos(a) * d)
    }
    star.close()
    drawPath(star, CrownGold.copy(alpha = alpha))
}
