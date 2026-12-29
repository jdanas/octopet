package com.octopet.app

import com.octopet.app.data.PetMood
import com.octopet.app.data.PetStage
import com.octopet.app.ui.creature.PetAnimator
import com.octopet.app.ui.creature.PetReaction
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PetAnimatorTest {

    private fun pet(stage: PetStage = PetStage.HATCHLING, mood: PetMood = PetMood.HAPPY, seed: Int = 1) =
        PetAnimator(stage, mood, Random(seed))

    private fun PetAnimator.run(seconds: Float, eachStep: () -> Unit = {}) =
        repeat((seconds * 60).toInt()) { step(1 / 60f); eachStep() }

    @Test
    fun wavesFirstThenShowsEveryTrickWithoutRepeating() {
        val pet = pet()
        val seen = List(11) { pet.tap(100f, 100f).also { pet.run(2f) } }
        assertEquals(PetReaction.WAVE, seen.first())
        assertEquals(5, seen.take(5).toSet().size)
        seen.zipWithNext { a, b -> assertNotEquals(a, b) }
    }

    @Test
    fun manyQuickTapsMakeItDizzy() {
        val pet = pet()
        val reactions = List(PetAnimator.DIZZY_TAPS) { pet.tap(100f, 100f).also { pet.run(0.2f) } }
        assertEquals(PetReaction.DIZZY, reactions.last())
        assertNull(pet.tap(100f, 100f))
        pet.run(3f)
        assertNull(pet.reaction)
    }

    @Test
    fun aSleeperPeeksThenWakesThenFallsAsleepAgain() {
        val pet = pet(mood = PetMood.SLEEPING)
        assertEquals(PetReaction.PEEK, pet.tap(100f, 100f))
        assertTrue(pet.asleep)
        pet.run(0.5f)
        assertEquals(PetReaction.WAKE, pet.tap(100f, 100f))
        assertFalse(pet.asleep)
        pet.run(PetAnimator.AWAKE_SECONDS + 1f)
        assertTrue(pet.asleep)
    }

    @Test
    fun pettingLastsUntilTheFingerLifts() {
        val pet = pet()
        pet.press(140f, 100f)
        assertEquals(PetReaction.PETTED, pet.pet(140f, 100f))
        pet.run(5f)
        assertEquals(PetReaction.PETTED, pet.reaction)
        assertTrue(pet.gazeX.value > 0.3f)
        pet.release()
        assertNull(pet.reaction)
    }

    @Test
    fun aSleeperWakesUpToCelebrate() {
        val pet = pet(mood = PetMood.SLEEPING)
        pet.munch(3)
        assertFalse(pet.asleep)
        assertEquals(PetReaction.MUNCH, pet.reaction)
        pet.run(PetReaction.MUNCH.seconds + 0.1f)
        assertNull(pet.reaction)
        assertTrue(pet.particles.isEmpty(), "every bite was eaten")
    }

    @Test
    fun anEggOnlyRocksAndHops() {
        val pet = pet(PetStage.EGG)
        assertNull(pet.pet(100f, 100f))
        pet.release()
        val seen = List(4) { pet.tap(100f, 100f).also { pet.run(2f) } }
        assertEquals(setOf<PetReaction?>(PetReaction.EGG_ROCK, PetReaction.EGG_HOP), seen.toSet())
    }

    @Test
    fun anEggCracksOpenAndThePetJumpsOut() {
        val pet = pet(PetStage.EGG)
        var before = 0f
        repeat(PetAnimator.CRACKS_TO_HATCH) {
            pet.crackEgg()
            pet.run(1f)
            assertTrue(pet.crack > before)
            before = pet.crack
        }
        assertEquals(1f, pet.crack)

        pet.hatch(PetStage.SPROUT)
        assertEquals(0f, pet.scale)
        assertEquals(PetReaction.CHEER, pet.reaction)
        pet.run(1f)
        assertEquals(1f, pet.scale)
        pet.run(5f)
        assertNull(pet.reaction)
        assertTrue(pet.particles.isEmpty())
    }

    @Test
    fun growingChargesThenRevealsNewStageAndSettles() {
        val transitions = listOf(
            PetStage.SPROUT to PetStage.HATCHLING,
            PetStage.HATCHLING to PetStage.FLEDGLING,
            PetStage.FLEDGLING to PetStage.ELDER,
            PetStage.SPROUT to PetStage.ELDER,
        )
        for ((from, into) in transitions) {
            val pet = pet(from, PetMood.SLEEPING)
            val chargeSeconds = pet.prepareGrowth()
            assertFalse(pet.asleep)
            assertEquals(PetReaction.GROW_CHARGE, pet.reaction)
            assertTrue(chargeSeconds > 0f)
            pet.run(chargeSeconds * 0.9f) {
                assertEquals(0f, pet.height, "$from should stay grounded while charging")
                assertTrue(abs(pet.squash.value) < 0.45f)
            }
            assertTrue(pet.growGlow > 0.5f, "expected warm aura during charge")

            val revealSeconds = pet.finishGrowth(into)
            assertEquals(into, pet.stage)
            assertEquals(0f, pet.scale)
            assertEquals(PetReaction.GROW_REVEAL, pet.reaction)
            assertTrue(revealSeconds > 0f)
            assertTrue(pet.particles.isNotEmpty(), "expected celebratory particles on reveal")

            pet.run(1f)
            assertEquals(1f, pet.scale)
            pet.run(revealSeconds + 2.5f)
            assertNull(pet.reaction)
            assertEquals(0f, pet.growGlow)
            assertEquals(0f, pet.height)
            assertTrue(pet.particles.isEmpty(), "all growth particles should clear")
        }
    }

    /** Taps at random moments, on every stage and mood, never leave the pet in the air, stretched or off balance. */
    @Test
    fun alwaysSettlesAfterBeingPlayedWith() {
        for (stage in PetStage.entries) for (mood in PetMood.entries) {
            val random = Random(7)
            val pet = pet(stage, mood)
            repeat(60) {
                if (random.nextInt(5) == 0) { pet.pet(random.nextFloat() * 200f, 90f); pet.run(0.4f); pet.release() }
                else if (random.nextInt(5) == 0) pet.cheer()
                else if (random.nextInt(5) == 0) pet.munch(random.nextInt(12))
                else pet.tap(random.nextFloat() * 200f, 100f)
                pet.run(random.nextFloat()) {
                    assertTrue(abs(pet.squash.value) < 0.45f, "$stage $mood squash ${pet.squash.value}")
                    assertTrue(pet.height > -90f, "$stage $mood height ${pet.height}")
                    if (stage == PetStage.SPROUT) assertEquals(0f, pet.height)
                }
            }
            pet.mood = PetMood.NEUTRAL
            pet.run(4f)
            assertNull(pet.reaction)
            assertEquals(0f, pet.height)
            assertEquals(0f, pet.turn)
            assertTrue(abs(pet.lean.value) < 2f)
        }
    }
}
