package com.octopet.app.ui.creature

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.ui.theme.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Drawn in a 200×200 space and scaled to the canvas. PetAnimator decides the motion.

private const val GROUND = 176f

internal fun DrawScope.drawPet(pet: PetAnimator, stage: PetStage, mood: PetMood, v: OctoVariant) {
    val build = BUILDS[stage]
    if (stage == PetStage.SPROUT) {
        drawOval(Color(0xFF6B5437).copy(alpha = 0.4f), topLeft = Offset(50f, 153f), size = Size(100f, 24f))
    } else {
        // The shadow stays on the ground and shrinks as the pet leaves it.
        val w = (build?.let { it.halfWidth * 1.7f } ?: 84f) * (1f + pet.height / 140f)
        drawOval(Color.Black.copy(alpha = 0.1f), topLeft = Offset(100f - w / 2f, GROUND - 5f), size = Size(w, 11f))
    }
    pet.particles.forEach { if (it.kind == ParticleKind.INK) drawParticle(it) }
    if (pet.growGlow > 0.01f) {
        val g = pet.growGlow
        drawCircle(CrownGoldLight.copy(alpha = g * 0.30f), radius = 56f + g * 34f, center = Offset(100f, 112f))
        drawCircle(v.belly.copy(alpha = g * 0.40f), radius = 38f + g * 24f, center = Offset(100f, 112f))
    }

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
    drawPath(EGG_LINES, EggShellDark, style = line(1.5f))
    val spot = EggShellDark.copy(alpha = 0.4f)
    drawCircle(spot, radius = 4f, center = Offset(85f, 130f))
    drawCircle(spot, radius = 3f, center = Offset(115f, 140f))
    drawCircle(spot, radius = 2.5f, center = Offset(105f, 85f))
    if (crack <= 0f) return
    // The crack grows from the middle to both sides, and light comes through as it widens.
    clipRect(left = 100f - 57f * crack, right = 100f + 57f * crack) {
        drawPath(HATCH_CRACK, EggShellDark, style = line(3f + 5f * crack))
        drawPath(HATCH_CRACK, CrownGoldLight, style = line(1f + 3.5f * crack))
    }
}

private fun Path.polyline(vararg points: Float) {
    moveTo(points[0], points[1])
    for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
}

private val EGG_LINES = Path().apply {
    polyline(75f, 90f, 85f, 100f, 80f, 110f, 92f, 120f)
    polyline(120f, 85f, 115f, 95f, 125f, 105f)
}

private val HATCH_CRACK = Path().apply {
    polyline(47f, 101f, 58f, 92f, 68f, 106f, 80f, 94f, 91f, 109f, 102f, 95f, 113f, 108f, 124f, 93f, 135f, 105f, 144f, 95f, 153f, 101f)
    polyline(80f, 94f, 74f, 80f, 80f, 71f)
    polyline(113f, 108f, 121f, 121f, 115f, 133f)
}

private fun DrawScope.drawSprout(pet: PetAnimator, mood: PetMood, v: OctoVariant) {
    val sway = sin(pet.phase) * 1.8f
    val stem = Path().apply { moveTo(100f, 168f); quadraticTo(100f, 145f, 100f + sway, 128f) }
    drawPath(stem, v.bodyDark, style = line(8f))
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
) {
    val middle = top + (bottom - top) * 0.47f
    val body = Path().apply {
        val l = 100f - halfWidth
        val r = 100f + halfWidth
        moveTo(l, middle)
        quadraticTo(l, top, 100f, top)
        quadraticTo(r, top, r, middle)
        quadraticTo(r, bottom - 4f, 100f, bottom)
        quadraticTo(l, bottom - 4f, l, middle)
        close()
    }
}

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

    // The face, belly and crown shift with the gaze, which reads as the head turning.
    val turnX = pet.gazeX.value
    if (b.legs > 4) drawCrown(pet.stage, v, turnX * 2.5f)
    drawPath(b.body, v.body)
    val belly = b.halfWidth * 0.7f
    drawOval(v.belly, topLeft = Offset(100f - belly + turnX * 3f, b.middle - 8f), size = Size(belly * 2f, b.bottom - b.middle + 2f))
    drawFace(pet, mood, v, 100f, b.faceY, b.eyeGap, b.eye, turnBy = 6f)
}

private val SPIKES = Path().apply {
    polyline(80f, 60f, 85f, 42f, 94f, 56f)
    polyline(92f, 58f, 100f, 36f, 108f, 58f)
    polyline(106f, 56f, 115f, 42f, 120f, 60f)
}

private val CROWN = Path().apply { polyline(74f, 56f, 79f, 30f, 88f, 43f, 100f, 26f, 112f, 43f, 121f, 30f, 126f, 56f) }

private fun DrawScope.drawCrown(stage: PetStage, v: OctoVariant, dx: Float) = translate(left = dx) {
    if (stage == PetStage.FLEDGLING) {
        drawPath(SPIKES, v.bodyDark)
    } else {
        drawPath(CROWN, CrownGold)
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

    val leg = Path()
    val back = FloatArray(2 * (LEG_POINTS + 1))
    var x = rootX
    var y = rootY
    var tip = 0f
    var sucker = Offset.Unspecified
    for (i in 0..LEG_POINTS) {
        val p = i / LEG_POINTS.toFloat()
        val a = (angle + curl * p * p) * PI.toFloat() / 180f
        val dx = sin(a)
        val dy = cos(a)
        tip = b.legWidth / 2f * (1f - 0.5f * p)
        if (i == 0) leg.moveTo(x + dy * tip, y - dx * tip) else leg.lineTo(x + dy * tip, y - dx * tip)
        back[2 * i] = x - dy * tip
        back[2 * i + 1] = y + dx * tip
        if (i == LEG_POINTS * 3 / 4) sucker = Offset(x, y)
        if (i < LEG_POINTS) {
            x += dx * length / LEG_POINTS
            y += dy * length / LEG_POINTS
        }
    }
    for (i in LEG_POINTS downTo 0) leg.lineTo(back[2 * i], back[2 * i + 1])
    leg.close()
    drawPath(leg, color)
    drawCircle(color, radius = tip, center = Offset(x, y))
    if (suckers != null) {
        drawCircle(suckers, radius = 2.2f, center = sucker)
        drawCircle(suckers, radius = 1.8f, center = Offset(x, y))
    }
}

private const val LEG_POINTS = 12

internal fun line(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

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
