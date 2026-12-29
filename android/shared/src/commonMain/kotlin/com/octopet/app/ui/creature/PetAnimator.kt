package com.octopet.app.ui.creature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * What the pet does when someone touches it, or when there is something to celebrate. [seconds] is how long it
 * lasts; petting lasts as long as the finger, and [MUNCH] ends sooner when there are few bites.
 */
enum class PetReaction(val seconds: Float) {
    HOP(1.1f),
    FLIP(1.15f),
    WAVE(1.6f),
    GIGGLE(1.1f),
    INK(1.2f),
    DIZZY(2.8f),
    PETTED(Float.POSITIVE_INFINITY),
    PEEK(1.8f),
    WAKE(1.1f),
    EGG_ROCK(1.2f),
    EGG_HOP(1f),
    EGG_CRACK(0.9f),
    MUNCH(3.1f),
    CHEER(3.4f),
    GROW_CHARGE(2.2f),
    GROW_REVEAL(1.8f),
}

internal enum class Eyes { OPEN, WIDE, SMILING, CLOSED, PEEKING, DIZZY }
internal enum class Mouth { SMILE, FLAT, SAD, LAUGH, ROUND, ASLEEP }
internal enum class ParticleKind { HEART, STAR, INK, CHIP, SHELL, ZZZ, BITE, CONFETTI }

internal class Particle(
    val kind: ParticleKind,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val size: Float,
    val seconds: Float,
    val tint: Int = 0,
) {
    var age = 0f
    val life get() = (age / seconds).coerceIn(0f, 1f)
}

/** A value that chases its target with some overshoot, so a change of mind never makes the pet jump. */
internal class Spring(private val stiffness: Float, private val damping: Float) {
    var value = 0f
        private set
    var velocity = 0f

    fun step(target: Float, dt: Float) {
        velocity += ((target - value) * stiffness - velocity * damping) * dt
        value += velocity * dt
    }
}

/**
 * Decides how the pet moves, without drawing it. Positions use the 200×200 drawing space.
 * Call [step] on every frame.
 */
internal class PetAnimator(
    var stage: PetStage,
    var mood: PetMood,
    private val random: Random = Random.Default,
) {
    /** Reading this while drawing redraws the pet after every [step]. */
    var frame by mutableLongStateOf(0L)
        private set

    val squash = Spring(300f, 12f)
    val lean = Spring(130f, 9f)
    val gazeX = Spring(170f, 22f)
    val gazeY = Spring(170f, 22f)
    val leftArm = Spring(150f, 15f)
    val rightArm = Spring(150f, 15f)
    val legSpread = Spring(130f, 9f)
    val blush = Spring(60f, 15f)
    val particles = mutableListOf<Particle>()
    /** Below zero is off the ground. */
    var height = 0f
        private set
    var turn = 0f
        private set
    var shakeX = 0f
        private set
    var rock = 0f
        private set
    var phase = 0f
        private set
    var time = 0f
        private set
    /** 0 is open, 1 is closed. */
    var blink = 0f
        private set
    /** How far the egg has cracked open, from 0 to 1. */
    var crack = 0f
        private set
    /** Below 1 only while the pet pops out of its egg or into a new stage. */
    var scale = 1f
        private set
    /** Warm aura intensity behind the pet while growing, from 0 to 1. */
    var growGlow = 0f
        private set

    val asleep get() = mood == PetMood.SLEEPING && awakeUntil <= time
    val eyes: Eyes
        get() = when (reaction) {
            PetReaction.HOP, PetReaction.FLIP, PetReaction.WAVE, PetReaction.GIGGLE, PetReaction.PETTED,
            PetReaction.CHEER, PetReaction.GROW_REVEAL -> Eyes.SMILING
            PetReaction.MUNCH -> if (elapsed > lastBiteAt) Eyes.SMILING else Eyes.WIDE
            PetReaction.INK, PetReaction.WAKE, PetReaction.GROW_CHARGE -> Eyes.WIDE
            PetReaction.DIZZY -> Eyes.DIZZY
            PetReaction.PEEK -> Eyes.PEEKING
            else -> when {
                asleep -> Eyes.CLOSED
                mood == PetMood.EXCITED -> Eyes.WIDE
                else -> Eyes.OPEN
            }
        }
    val mouth: Mouth
        get() = when (reaction) {
            PetReaction.HOP, PetReaction.FLIP, PetReaction.WAVE, PetReaction.GIGGLE, PetReaction.CHEER,
            PetReaction.GROW_REVEAL -> Mouth.LAUGH
            PetReaction.MUNCH -> when {
                elapsed > lastBiteAt + 0.45f -> Mouth.SMILE
                elapsed > lastBiteAt + 0.08f || elapsed > BITE_SECONDS && (elapsed - BITE_SECONDS).mod(BITE_EVERY) in 0.05f..0.13f -> Mouth.FLAT
                else -> Mouth.LAUGH
            }
            PetReaction.PETTED -> Mouth.SMILE
            PetReaction.INK, PetReaction.WAKE, PetReaction.DIZZY, PetReaction.GROW_CHARGE -> Mouth.ROUND
            else -> when {
                asleep -> Mouth.ASLEEP
                mood == PetMood.HAPPY -> Mouth.SMILE
                mood == PetMood.EXCITED -> Mouth.LAUGH
                mood == PetMood.HUNGRY -> Mouth.SAD
                else -> Mouth.FLAT
            }
        }

    var reaction: PetReaction? = null
        private set

    private var elapsed = 0f
    private var jumps = 0
    private var bites = 0
    private var bitesTaken = 0
    private var bitesThrown = 0
    private val length get() = if (reaction == PetReaction.MUNCH) lastBiteAt + 1.2f else reaction?.seconds ?: 0f
    private val lastBiteAt get() = BITE_SECONDS + (bites - 1) * BITE_EVERY
    private var speed = 0f
    private var turnSeconds = 0f
    private var turnElapsed = 0f
    private var turnDirection = 1f
    private var touch: Pair<Float, Float>? = null
    private var awakeUntil = 0f
    private var combo = 0
    private var lastTap = -10f
    private var bag = mutableListOf<PetReaction>()
    private var greeted = false
    private var lastTrick: PetReaction? = null
    private var nextBlink = 1.5f
    private var blinkElapsed = BLINK_SECONDS
    private var nextIdle = 2f
    private var idleGaze = 0f to 0f
    private var idleGazeUntil = 0f
    private var nextParticle = 0f
    private var cracks = 0
    private var pulses = 0
    private var sincePop = Float.POSITIVE_INFINITY

    // A sprout is planted in the soil, so it stretches instead of leaving the ground.
    private val rooted get() = stage == PetStage.SPROUT
    private val jumpPower
        get() = when (stage) {
            PetStage.EGG -> 0.6f
            PetStage.ELDER -> 0.85f
            else -> 1f
        }

    fun crackEgg() {
        cracks = (cracks + 1).coerceAtMost(CRACKS_TO_HATCH)
        start(PetReaction.EGG_CRACK)
        squash.velocity -= 2f
        repeat(4 + cracks * 2) {
            emit(ParticleKind.CHIP, 100f + spread(45f), 100f, spread(120f), -60f - random.nextFloat() * 70f, 2.5f + random.nextFloat() * 2.5f, 0.8f)
        }
    }

    fun hatch(into: PetStage) {
        stage = into
        cracks = 0
        crack = 0f
        sincePop = 0f
        scale = 0f
        cheer()
        repeat(SHELL_PIECES) { i ->
            val a = 2f * PI.toFloat() * i / SHELL_PIECES
            emit(
                ParticleKind.SHELL, 100f + cos(a) * 40f, 108f + sin(a) * 50f,
                cos(a) * (130f + random.nextFloat() * 110f), sin(a) * 120f - 170f - random.nextFloat() * 90f,
                9f + random.nextFloat() * 8f, 1.3f, i,
            )
        }
    }

    /** Builds up anticipation on the old stage before growing. Returns how many seconds that takes. */
    fun prepareGrowth(): Float {
        wake()
        start(PetReaction.GROW_CHARGE)
        pulses = 0
        return length
    }

    /** Pops the pet into [into] with stars and confetti. Returns how many seconds the reveal lasts. */
    fun finishGrowth(into: PetStage): Float {
        wake()
        stage = into
        sincePop = 0f
        scale = 0f
        growGlow = 1f
        start(PetReaction.GROW_REVEAL)
        growthBurst()
        return length
    }

    /** Eats a bite for each new contribution, up to a handful. Returns how many seconds that takes. */
    fun munch(contributions: Int): Float {
        wake()
        start(PetReaction.MUNCH)
        bites = contributions.coerceIn(1, MAX_BITES)
        bitesTaken = 0
        bitesThrown = 0
        return length
    }

    fun cheer() {
        wake()
        start(PetReaction.CHEER)
    }

    private fun wake() {
        if (asleep) awakeUntil = time + AWAKE_SECONDS
    }

    /** The finger is down, and it isn't known yet if this is a tap, a hold or a scroll. */
    fun press(x: Float, y: Float) { touch = x to y }

    fun release() {
        touch = null
        if (reaction == PetReaction.PETTED) {
            finish()
            jump(0.5f)
        }
    }

    /** Returns the reaction it starts, or null if the pet only squishes because it is busy with the last one. */
    fun tap(x: Float, y: Float): PetReaction? {
        touch = null
        squash.velocity -= 3f
        lean.velocity += (100f - x).coerceIn(-60f, 60f) * 1.4f
        combo = if (time - lastTap < COMBO_SECONDS) combo + 1 else 1
        lastTap = time

        val next = when {
            stage == PetStage.EGG -> if (busy()) null else if (lastTrick == PetReaction.EGG_ROCK) PetReaction.EGG_HOP else PetReaction.EGG_ROCK
            asleep -> if (reaction == PetReaction.PEEK) PetReaction.WAKE else PetReaction.PEEK
            reaction == PetReaction.DIZZY -> null
            combo >= DIZZY_TAPS -> PetReaction.DIZZY
            busy() -> null
            else -> nextTrick()
        } ?: return null
        turnDirection = if (x < 100f) 1f else -1f
        start(next)
        return next
    }

    /** Starts petting. The pet follows the finger with [petMove] until [release]. An egg has nobody to pet yet. */
    fun pet(x: Float, y: Float): PetReaction? {
        petMove(x, y)
        if (stage == PetStage.EGG) return null
        wake()
        start(PetReaction.PETTED)
        return PetReaction.PETTED
    }

    fun petMove(x: Float, y: Float) { touch = x to y }

    private fun busy(): Boolean = reaction != null && elapsed < length * 0.7f

    private fun nextTrick(): PetReaction {
        val tricks = if (rooted) ROOTED_TRICKS else TRICKS
        if (!greeted) {
            greeted = true
            bag = (tricks - PetReaction.WAVE).shuffled(random).toMutableList()
            return PetReaction.WAVE
        }
        if (bag.isEmpty()) {
            bag = tricks.shuffled(random).toMutableList()
            if (bag.first() == lastTrick) bag.add(bag.removeAt(0))
        }
        return bag.removeAt(0)
    }

    private fun start(next: PetReaction) {
        reaction = next
        lastTrick = next
        elapsed = 0f
        jumps = 0
        nextParticle = 0f
        if (next == PetReaction.WAKE) awakeUntil = time + AWAKE_SECONDS
        if (next == PetReaction.DIZZY) combo = 0
    }

    private fun finish() {
        reaction = null
        nextIdle = 1.5f
    }

    fun step(seconds: Float) {
        // After a pause, such as the app coming back, carry on instead of catching up.
        val dt = seconds.coerceIn(0f, 1f / 20f)
        time += dt
        elapsed += dt
        if (reaction != null && elapsed >= length) finish()

        val t = elapsed
        var squashTo = if (touch != null) -0.09f else 0f
        var leanTo = 0f
        var gaze = if (time < idleGazeUntil) idleGaze else 0f to 0f
        var left = 0f
        var right = 0f
        var blushTo = when {
            mood == PetMood.HAPPY || mood == PetMood.EXCITED || stage == PetStage.ELDER -> 0.65f
            else -> 0f
        }
        touch?.let { (x, y) -> gaze = ((x - 100f) / 60f).coerceIn(-1f, 1f) to ((y - 100f) / 60f).coerceIn(-1f, 1f) }
        shakeX = 0f
        rock = 0f

        when (reaction) {
            PetReaction.HOP -> {
                if (jumps == 0) squashTo = -0.16f
                jumpAt(0, 0.1f, 1f)
                if (height == 0f && jumps == 1) jumpAt(1, 0.5f, 0.6f)
                if (height < 0f) { left = 0.8f; right = 0.8f }
                blushTo = 0.8f
            }
            PetReaction.FLIP -> {
                if (jumps == 0) squashTo = -0.22f
                if (jumpAt(0, 0.14f, 1.25f)) {
                    turnElapsed = 0f
                    turnSeconds = 2f * JUMP_SPEED * 1.25f * jumpPower / GRAVITY
                }
                blushTo = 0.8f
            }
            PetReaction.WAVE -> {
                right = 1f
                leanTo = -5f
                gaze = 0.25f to -0.2f
                blushTo = 0.8f
            }
            PetReaction.GIGGLE -> {
                val fade = 1f - t / PetReaction.GIGGLE.seconds
                shakeX = sin(t * 42f) * 3.2f * fade
                squashTo = abs(sin(t * 21f)) * 0.07f - 0.05f
                left = 0.25f; right = 0.25f
                blushTo = 1f
            }
            PetReaction.INK -> {
                if (jumps == 0) squashTo = -0.18f
                if (jumpAt(0, 0.12f, 0.9f)) repeat(11) { squirt() }
                left = 0.5f; right = 0.5f
            }
            PetReaction.DIZZY -> {
                leanTo = sin(t * 4.6f) * 10f * (1f - t / PetReaction.DIZZY.seconds * 0.6f)
                gaze = cos(t * 4.6f) * 0.6f to sin(t * 4.6f) * 0.4f
            }
            PetReaction.PETTED -> {
                leanTo = gaze.first * 7f
                squashTo = -0.05f + sin(t * 7f) * 0.025f
                left = 0.15f; right = 0.15f
                blushTo = 1f
                if (t >= nextParticle) {
                    nextParticle = t + 0.32f
                    emit(ParticleKind.HEART, 100f + spread(55f), 62f, spread(12f), -34f, 6f + random.nextFloat() * 4f, 1.5f)
                }
            }
            PetReaction.PEEK -> gaze = 0.4f to -0.3f
            PetReaction.WAKE -> {
                jumpAt(0, 0.03f, 0.7f)
                squashTo = 0.06f
                left = 0.6f; right = 0.6f
            }
            PetReaction.EGG_ROCK -> rock = sin(t * 15f) * 13f * exp(-t * 2.6f)
            PetReaction.EGG_HOP -> {
                if (jumpAt(0, 0.05f, 1f) || (height == 0f && jumpAt(1, 0.45f, 0.6f))) {
                    repeat(3) { emit(ParticleKind.CHIP, 100f + spread(35f), 80f, spread(60f), -70f, 2.5f + random.nextFloat() * 2f, 0.7f) }
                }
                rock = sin(t * 20f) * 4f * (1f - t)
            }
            PetReaction.EGG_CRACK -> rock = sin(t * 26f) * (5f + cracks * 4f) * exp(-t * 3.2f)
            PetReaction.MUNCH -> {
                if (bitesThrown < bites && t >= bitesThrown * BITE_EVERY) {
                    val side = if (bitesThrown % 2 == 0) 1f else -1f
                    val fromX = 100f + side * 85f
                    emit(ParticleKind.BITE, fromX, 20f, (100f - fromX) / BITE_SECONDS, (MOUTH_Y - 20f) / BITE_SECONDS, 7f, BITE_SECONDS, bitesThrown)
                    bitesThrown++
                }
                if (bitesTaken < bites && t >= BITE_SECONDS + bitesTaken * BITE_EVERY) {
                    bitesTaken++
                    squash.velocity -= 1.9f
                }
                if (t < lastBiteAt) gaze = (if (bitesTaken % 2 == 0) 0.6f else -0.6f) to -0.7f
                left = 0.3f; right = 0.3f
                blushTo = 0.9f
                if (jumps == 0 && t > lastBiteAt + 0.5f) jumpAt(0, 0f, 0.6f)
            }
            PetReaction.CHEER -> {
                if (jumps == 0) squashTo = -0.18f
                if (height == 0f) for ((i, at) in CHEER_JUMPS.withIndex()) {
                    if (jumpAt(i, at, if (i == 0) 1.15f else 0.9f) && i % 2 == 0) confetti()
                }
                left = 1f; right = 1f
                blushTo = 1f
            }
            PetReaction.GROW_CHARGE -> {
                val p = (t / PetReaction.GROW_CHARGE.seconds).coerceIn(0f, 1f)
                if (pulses < GROW_PULSES.size && t >= GROW_PULSES[pulses]) {
                    pulses++
                    squash.velocity -= 2.0f + pulses * 0.4f
                    repeat(4) {
                        emit(
                            ParticleKind.STAR,
                            100f + spread(48f),
                            120f + spread(32f),
                            spread(75f),
                            -70f - random.nextFloat() * 55f,
                            4f + random.nextFloat() * 2.5f,
                            0.85f,
                        )
                    }
                }
                val pausing = t >= 1.75f
                shakeX = if (pausing) 0f else sin(t * 46f) * (1.2f + 4.2f * p)
                squashTo = if (pausing) -0.24f else -0.05f - 0.14f * p
                left = if (pausing) 0.15f else 0.3f + 0.5f * p
                right = left
                blushTo = 0.9f
                growGlow = (p * 1.15f).coerceIn(0f, 1f)
            }
            PetReaction.GROW_REVEAL -> {
                if (height == 0f) {
                    jumpAt(0, 0.05f, 1.1f)
                    jumpAt(1, 0.78f, 0.85f)
                }
                left = 1f; right = 1f
                blushTo = 1f
                growGlow = (1f - t / 0.9f).coerceIn(0f, 1f)
            }
            null -> idle(dt)
        }

        if (reaction != PetReaction.GROW_CHARGE && reaction != PetReaction.GROW_REVEAL) {
            growGlow = (growGlow - dt * 3f).coerceAtLeast(0f)
        }

        fall(dt)
        turnStep(dt)
        blinkStep(dt)
        crack = minOf(crack + dt * 1.6f, cracks / CRACKS_TO_HATCH.toFloat())
        sincePop += dt
        scale = popOut(sincePop / POP_SECONDS)

        squash.step(squashTo, dt)
        lean.step(leanTo, dt)
        gazeX.step(gaze.first, dt)
        gazeY.step(gaze.second, dt)
        leftArm.step(left, dt)
        rightArm.step(right, dt)
        // Tentacles drag behind the body: together on the way up, wide on the way down.
        legSpread.step((speed / JUMP_SPEED).coerceIn(-1f, 1f), dt)
        blush.step(blushTo, dt)

        val pace = when {
            asleep -> 1.6f
            reaction == PetReaction.PETTED || mood == PetMood.EXCITED -> 5f
            else -> 2.8f
        }
        // 4π so that parts moving at half the phase don't skip when it wraps.
        phase = (phase + pace * dt) % (4f * PI.toFloat())

        val each = particles.iterator()
        while (each.hasNext()) {
            val p = each.next()
            p.age += dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            if (p.kind == ParticleKind.CHIP || p.kind == ParticleKind.STAR) p.vy += 220f * dt
            if (p.kind == ParticleKind.SHELL) p.vy += 620f * dt
            if (p.kind == ParticleKind.CONFETTI) { p.vx *= 1f - 1.3f * dt; p.vy += (340f - p.vy * 1.3f) * dt }
            if (p.kind == ParticleKind.INK) { p.vx *= 1f - 3f * dt; p.vy *= 1f - 3f * dt }
            if (p.age >= p.seconds) each.remove()
        }
        frame++
    }

    private fun idle(dt: Float) {
        if (asleep) {
            if (stage != PetStage.EGG && time >= nextParticle) {
                nextParticle = time + 1.5f
                emit(ParticleKind.ZZZ, 146f, 66f, 7f, -15f, 6f + random.nextFloat() * 3f, 2.6f)
            }
            return
        }
        nextIdle -= dt
        if (nextIdle > 0f || touch != null) return
        nextIdle = 2.2f + random.nextFloat() * 3f
        when {
            stage == PetStage.EGG -> lean.velocity += if (random.nextBoolean()) 45f else -45f
            mood == PetMood.EXCITED && random.nextFloat() < 0.6f -> jump(0.55f)
            random.nextFloat() < 0.75f -> {
                idleGaze = (if (random.nextBoolean()) 0.9f else -0.9f) to spread(0.5f)
                idleGazeUntil = time + 0.8f + random.nextFloat()
            }
            else -> squash.velocity += 1.6f
        }
    }

    /** Runs jump number [index] of this reaction once, at [at] seconds. Returns true on the frame it takes off. */
    private fun jumpAt(index: Int, at: Float, power: Float): Boolean {
        if (jumps != index || elapsed < at) return false
        jumps++
        jump(power)
        return true
    }

    private fun jump(power: Float) {
        if (rooted) {
            squash.velocity += 4f * power
            return
        }
        speed = -JUMP_SPEED * power * jumpPower
        height = minOf(height, -0.01f)
        squash.velocity += 2.2f * power
    }

    private fun fall(dt: Float) {
        if (height >= 0f) return
        speed += GRAVITY * dt
        height += speed * dt
        if (height < 0f) return
        squash.velocity -= speed / JUMP_SPEED * 3.2f
        height = 0f
        speed = 0f
    }

    private fun turnStep(dt: Float) {
        if (turnSeconds == 0f) return
        turnElapsed += dt
        val p = (turnElapsed / turnSeconds).coerceIn(0f, 1f)
        turn = 360f * turnDirection * p * p * (3f - 2f * p)
        if (p < 1f) return
        turn = 0f
        turnSeconds = 0f
        repeat(7) { emit(ParticleKind.STAR, 100f + spread(50f), 150f, spread(110f), -90f - random.nextFloat() * 60f, 4f + random.nextFloat() * 3f, 0.8f) }
    }

    private fun blinkStep(dt: Float) {
        nextBlink -= dt
        if (nextBlink <= 0f) {
            blinkElapsed = 0f
            nextBlink = if (random.nextFloat() < 0.2f) 0.28f else 1.8f + random.nextFloat() * 3.5f
        }
        blinkElapsed += dt
        blink = if (blinkElapsed < BLINK_SECONDS) sin(blinkElapsed / BLINK_SECONDS * PI.toFloat()) else 0f
    }

    private fun popOut(progress: Float): Float {
        val left = 1f - progress.coerceIn(0f, 1f)
        return 1f - left * left * (2.7f * left - 1.7f)
    }

    private fun squirt() =
        emit(ParticleKind.INK, 100f + spread(18f), 158f, spread(260f), random.nextFloat() * 60f - 25f, 7f + random.nextFloat() * 8f, 1.1f)

    private fun confetti() = repeat(34) { i ->
        val side = if (i % 2 == 0) 1f else -1f
        emit(
            ParticleKind.CONFETTI, 100f - side * 85f, 165f,
            side * (random.nextFloat() * 300f - 110f), -260f - random.nextFloat() * 330f,
            4.5f + random.nextFloat() * 3f, 2f + random.nextFloat() * 0.6f, i / 2,
        )
    }

    private fun growthBurst() {
        repeat(12) { i ->
            val a = 2f * PI.toFloat() * i / 12f
            emit(
                ParticleKind.STAR,
                100f + cos(a) * 28f,
                112f + sin(a) * 28f,
                cos(a) * (110f + random.nextFloat() * 75f),
                sin(a) * 100f - 110f - random.nextFloat() * 60f,
                5f + random.nextFloat() * 3f,
                1.0f,
            )
        }
        repeat(20) { i ->
            val side = if (i % 2 == 0) 1f else -1f
            emit(
                ParticleKind.CONFETTI,
                100f - side * 55f,
                135f,
                side * (random.nextFloat() * 220f - 70f),
                -210f - random.nextFloat() * 240f,
                4.5f + random.nextFloat() * 2.5f,
                1.5f + random.nextFloat() * 0.4f,
                i / 2,
            )
        }
    }

    private fun emit(kind: ParticleKind, x: Float, y: Float, vx: Float, vy: Float, size: Float, seconds: Float, tint: Int = 0) {
        if (particles.size < MAX_PARTICLES) particles += Particle(kind, x, y, vx, vy, size, seconds, tint)
    }

    private fun spread(by: Float) = (random.nextFloat() * 2f - 1f) * by

    companion object {
        const val DIZZY_TAPS = 7
        const val COMBO_SECONDS = 0.6f
        const val AWAKE_SECONDS = 12f
        const val CRACKS_TO_HATCH = 3
        private const val SHELL_PIECES = 16
        private const val POP_SECONDS = 0.5f
        private const val BLINK_SECONDS = 0.17f
        private const val GRAVITY = 1300f
        private const val JUMP_SPEED = 310f
        private const val MAX_PARTICLES = 90
        private const val MAX_BITES = 6
        private const val BITE_EVERY = 0.28f
        private const val BITE_SECONDS = 0.5f
        private const val MOUTH_Y = 120f
        private val CHEER_JUMPS = listOf(0.15f, 0.8f, 1.45f, 2.1f)
        private val GROW_PULSES = listOf(0.15f, 0.80f, 1.40f)
        private val TRICKS = listOf(PetReaction.HOP, PetReaction.FLIP, PetReaction.WAVE, PetReaction.GIGGLE, PetReaction.INK)
        private val ROOTED_TRICKS = listOf(PetReaction.HOP, PetReaction.WAVE, PetReaction.GIGGLE)
    }
}
