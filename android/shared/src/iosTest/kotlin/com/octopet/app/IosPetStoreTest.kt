package com.octopet.app

import com.octopet.app.data.PetProfile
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
}
