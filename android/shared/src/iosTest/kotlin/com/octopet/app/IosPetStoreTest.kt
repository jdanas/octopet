package com.octopet.app

import com.octopet.app.data.Goal
import com.octopet.app.data.GoalKind
import com.octopet.app.data.PetProfile
import com.octopet.app.data.Seen
import com.octopet.app.data.Snapshot
import com.octopet.app.data.Stats
import com.octopet.app.data.XpLedger
import com.russhwolf.settings.NSUserDefaultsSettings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import platform.Foundation.NSUserDefaults

class IosPetStoreTest {

    private val suite = "octopet-test"
    private val defaults = NSUserDefaults(suiteName = suite)
    private val prefs = NSUserDefaultsSettings(defaults)
    private val store = IosPetStore(secrets = prefs, prefs = prefs)
    private val pet = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42)

    @AfterTest fun tearDown() = defaults.removePersistentDomainForName(suite)

    private fun saveLikeTheFirstVersion() {
        prefs.putString("github_username", "octo")
        prefs.putString("pet_signup_date", "2026-03-04")
        prefs.putLong("pet_variant_seed", 42)
    }

    @Test fun updatingTheAppKeepsThePet() = runTest {
        saveLikeTheFirstVersion()
        assertEquals(pet, store.petProfile("octo"))
        assertNull(store.petProfile("someone-else"))
    }

    @Test fun signingOutKeepsTheXp() = runTest {
        val ledger = XpLedger(mapOf("0a1b2c3d4e5f" to 45), LocalDate(2026, 3, 4))
        store.saveXpLedger("octo", ledger)
        store.signOut()
        assertEquals(ledger, store.xpLedger("octo"))
        assertNull(store.xpLedger("someone-else"))
    }

    @Test fun signingOutKeepsThePetForItsOwner() = runTest {
        saveLikeTheFirstVersion()
        store.saveCredentials("octo", "token")
        store.signOut()
        assertNull(store.token())
        store.saveCredentials("", "other token")
        assertNull(store.petProfile("someone-else"))
        assertEquals(pet, store.petProfile("octo"))
    }

    private fun sampleSnapshot() = Snapshot(
        username = "octo",
        displayName = "Riley Chen",
        joinedAt = "Mar 2023",
        stats = Stats(
            totalContributions = 180,
            currentStreak = 12,
            longestStreak = 24,
            thisWeek = 14,
            thisMonth = 52,
            commits = 150,
            prs = 18,
            issues = 12,
            prsThisMonth = 3,
            issuesThisMonth = 2,
            reviewsThisMonth = 5,
        ),
        todayCount = 4,
        petContributions = 84,
        grid = listOf(listOf(0, 1, 2, 3, 4, 5, 6)),
        savedOn = LocalDate(2026, 12, 25),
    )

    @Test fun snapshotIsSavedRestoredAndRemovedOnSignOut() = runTest {
        val snap = sampleSnapshot()
        store.savePetProfile("octo", pet)
        store.saveSnapshot(snap)
        assertEquals(snap, store.snapshot())

        store.signOut()
        assertNull(store.snapshot(), "sign-out must remove the saved snapshot")
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun damagedSnapshotIsIgnoredAndKeepsPet() = runTest {
        store.savePetProfile("octo", pet)
        prefs.putString("pet_snapshot", "{not valid json")
        assertNull(store.snapshot())
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun sameAccountIdWithNewUsernameMovesDataAndSnapshotAndDeletesOldCopies() = runTest {
        val goals = listOf(Goal(GoalKind.STREAK, 14), Goal(GoalKind.MONTH_PRS, 6))
        val ledger = XpLedger(mapOf("0a1b2c3d4e5f" to 75), LocalDate(2026, 3, 4))
        val seen = Seen(84, setOf(GoalKind.STREAK))
        val snap = sampleSnapshot()

        store.saveAccount(101L, "octo")
        store.savePetProfile("octo", pet)
        store.saveGoals("octo", goals)
        store.saveXpLedger("octo", ledger)
        store.saveSeen("octo", seen)
        store.saveSnapshot(snap)

        store.saveAccount(101L, "octo-new")

        assertEquals(pet, store.petProfile("octo-new"))
        assertEquals(goals, store.goals("octo-new"))
        assertEquals(ledger, store.xpLedger("octo-new"))
        assertEquals(seen, store.seen("octo-new"))
        assertEquals(snap.copy(username = "octo-new"), store.snapshot())

        assertNull(store.petProfile("octo"), "old username must not keep a reachable pet copy")
        assertNull(store.goals("octo"))
        assertNull(store.xpLedger("octo"))
        assertNull(store.seen("octo"))

        // Calling saveAccount again with the same ID and new username is idempotent.
        store.saveAccount(101L, "octo-new")
        assertEquals(pet, store.petProfile("octo-new"))
        assertEquals(snap.copy(username = "octo-new"), store.snapshot())

        // Renaming after sign-out still moves the account data.
        store.signOut()
        assertNull(prefs.getLongOrNull("github_user_id"))
        store.saveAccount(101L, "octo-after-signout")
        assertEquals(pet, store.petProfile("octo-after-signout"))
        assertEquals(goals, store.goals("octo-after-signout"))
        assertEquals(ledger, store.xpLedger("octo-after-signout"))
        assertEquals(seen, store.seen("octo-after-signout"))
        assertNull(store.petProfile("octo-new"))
        assertNull(store.goals("octo-new"))
        assertNull(store.xpLedger("octo-new"))
        assertNull(store.seen("octo-new"))
    }

    @Test fun sameAccountIdWithSameUsernameLeavesDataInPlace() = runTest {
        val goals = listOf(Goal(GoalKind.STREAK, 14))
        val ledger = XpLedger(mapOf("0a1b2c3d4e5f" to 75), LocalDate(2026, 3, 4))
        val seen = Seen(84, setOf(GoalKind.STREAK))
        val snap = sampleSnapshot()

        store.saveAccount(101L, "octo")
        store.savePetProfile("octo", pet)
        store.saveGoals("octo", goals)
        store.saveXpLedger("octo", ledger)
        store.saveSeen("octo", seen)
        store.saveSnapshot(snap)

        store.saveAccount(101L, "octo")

        assertEquals(pet, store.petProfile("octo"))
        assertEquals(goals, store.goals("octo"))
        assertEquals(ledger, store.xpLedger("octo"))
        assertEquals(seen, store.seen("octo"))
        assertEquals(snap, store.snapshot())
    }

    @Test fun differentAccountIdDoesNotInheritOldPet() = runTest {
        val goals = listOf(Goal(GoalKind.STREAK, 14))
        val ledger = XpLedger(mapOf("0a1b2c3d4e5f" to 75), LocalDate(2026, 3, 4))
        val seen = Seen(84, setOf(GoalKind.STREAK))
        val snap = sampleSnapshot()

        store.saveAccount(101L, "octo")
        store.savePetProfile("octo", pet)
        store.saveGoals("octo", goals)
        store.saveXpLedger("octo", ledger)
        store.saveSeen("octo", seen)
        store.saveSnapshot(snap)

        store.saveAccount(202L, "other")

        assertNull(store.petProfile("other"))
        assertNull(store.goals("other"))
        assertNull(store.xpLedger("other"))
        assertNull(store.seen("other"))
        assertEquals(pet, store.petProfile("octo"))
        assertEquals(goals, store.goals("octo"))
        assertEquals(ledger, store.xpLedger("octo"))
        assertEquals(seen, store.seen("octo"))
        assertEquals(snap, store.snapshot(), "another account must not take over the old snapshot")
    }

    @Test fun missingAccountIdOnOldInstallSavesIdWithoutWipingPet() = runTest {
        val goals = listOf(Goal(GoalKind.STREAK, 14))
        val ledger = XpLedger(mapOf("0a1b2c3d4e5f" to 75), LocalDate(2026, 3, 4))
        val seen = Seen(84, setOf(GoalKind.STREAK))
        val snap = sampleSnapshot()

        // Existing install: username and per-user data exist, but no account ID was saved yet.
        store.saveCredentials("octo", "octopet_test_token_old_install")
        store.savePetProfile("octo", pet)
        store.saveGoals("octo", goals)
        store.saveXpLedger("octo", ledger)
        store.saveSeen("octo", seen)
        store.saveSnapshot(snap)

        store.saveAccount(101L, "octo")

        assertEquals(pet, store.petProfile("octo"))
        assertEquals(goals, store.goals("octo"))
        assertEquals(ledger, store.xpLedger("octo"))
        assertEquals(seen, store.seen("octo"))
        assertEquals(snap, store.snapshot())
        assertEquals(101L, prefs.getLongOrNull("github_user_id"))

        // A later rename now moves all existing data to the new username.
        store.saveAccount(101L, "octo-renamed")
        assertEquals(pet, store.petProfile("octo-renamed"))
        assertEquals(goals, store.goals("octo-renamed"))
        assertEquals(ledger, store.xpLedger("octo-renamed"))
        assertEquals(seen, store.seen("octo-renamed"))
        assertEquals(snap.copy(username = "octo-renamed"), store.snapshot())
        assertNull(store.petProfile("octo"))
        assertNull(store.goals("octo"))
        assertNull(store.xpLedger("octo"))
        assertNull(store.seen("octo"))
    }
}
