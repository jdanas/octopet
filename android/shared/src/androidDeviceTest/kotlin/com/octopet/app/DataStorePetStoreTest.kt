package com.octopet.app

import android.util.Base64
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.Goal
import com.octopet.app.data.GoalKind
import com.octopet.app.data.PetProfile
import com.octopet.app.data.Seen
import com.octopet.app.data.Snapshot
import com.octopet.app.data.Stats
import com.octopet.app.data.XpLedger
import java.io.File
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class DataStorePetStoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val store = DataStorePetStore(context)
    private val pet = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42)

    @BeforeTest fun setUp() = runBlocking {
        context.dataStore.edit { it.clear() }
        context.secretsDataStore.edit { it.clear() }
        Unit
    }

    @AfterTest fun tearDown() = runBlocking {
        context.dataStore.edit { it.clear() }
        context.secretsDataStore.edit { it.clear() }
        Unit
    }

    private suspend fun saveLikeTheFirstVersion() {
        context.dataStore.edit { prefs ->
            prefs[stringPreferencesKey("github_username")] = "octo"
            prefs[stringPreferencesKey("pet_signup_date")] = "2026-03-04"
            prefs[longPreferencesKey("pet_variant_seed")] = 42L
        }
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

    private fun datastoreFiles(): List<File> =
        File(context.filesDir, "datastore").listFiles()?.filter { it.isFile }.orEmpty()

    private fun anyDatastoreFileContains(secret: String): Boolean {
        val needle = secret.toByteArray(Charsets.UTF_8)
        return datastoreFiles().any { file ->
            val bytes = file.readBytes()
            bytes.indices.any { i ->
                i + needle.size <= bytes.size && needle.indices.all { j -> bytes[i + j] == needle[j] }
            }
        }
    }

    @Test fun oldPlainTokenIsMovedAndPetIsUnchanged() = runTest {
        val legacyToken = "octopet_test_token_migration_001"
        saveLikeTheFirstVersion()
        context.dataStore.edit { prefs ->
            prefs[stringPreferencesKey("github_token")] = legacyToken
        }

        assertEquals(legacyToken, store.token())
        assertNull(
            context.dataStore.data.first()[stringPreferencesKey("github_token")],
            "legacy plain token should be removed from octopet_prefs",
        )
        assertFalse(
            anyDatastoreFileContains(legacyToken),
            "plaintext token must not remain in any datastore file",
        )
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun movingOldTokenTwiceGivesSameResult() = runTest {
        val legacyToken = "octopet_test_token_twice_002"
        saveLikeTheFirstVersion()
        context.dataStore.edit { prefs ->
            prefs[stringPreferencesKey("github_token")] = legacyToken
        }

        assertEquals(legacyToken, store.token())
        assertEquals(legacyToken, DataStorePetStore(context).token())

        // Simulate a crash after writing encrypted storage but before removing the legacy key.
        context.dataStore.edit { prefs ->
            prefs[stringPreferencesKey("github_token")] = legacyToken
        }
        assertEquals(legacyToken, DataStorePetStore(context).token())
        assertNull(context.dataStore.data.first()[stringPreferencesKey("github_token")])
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun signingOutLeavesNoTokenInEitherFile() = runTest {
        val secret = "octopet_test_token_signout_003"
        store.saveCredentials("octo", secret)
        assertNull(
            context.dataStore.data.first()[stringPreferencesKey("github_token")],
            "saveCredentials must not write plain token into octopet_prefs",
        )
        store.signOut()
        assertNull(store.token())
        assertNull(context.dataStore.data.first()[stringPreferencesKey("github_token")])
        assertTrue(context.secretsDataStore.data.first().asMap().isEmpty())
        assertFalse(anyDatastoreFileContains(secret))
    }

    @Test fun unreadableEncryptedDataGivesNullAndKeepsPet() = runTest {
        store.savePetProfile("octo", pet)
        context.secretsDataStore.edit { prefs ->
            prefs[KEY_ENCRYPTED_TOKEN] = "not-valid-base64!!!"
        }
        assertNull(DataStorePetStore(context).token())
        assertEquals(pet, store.petProfile("octo"))

        val bogusPayload = ByteArray(2 + 12 + 24) { it.toByte() }
        bogusPayload[0] = 1
        bogusPayload[1] = 12
        context.secretsDataStore.edit { prefs ->
            prefs[KEY_ENCRYPTED_TOKEN] = Base64.encodeToString(bogusPayload, Base64.NO_WRAP)
        }
        assertNull(DataStorePetStore(context).token())
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun failedEncryptionKeepsTokenInMemoryWithoutPlainText() = runTest {
        val secret = "octopet_test_token_mem_only_005"
        val failingVault = object : TokenCipher {
            override fun encrypt(plaintext: String): String? = null
            override fun decrypt(ciphertext: String): String? = null
        }
        val memStore = DataStorePetStore(context, failingVault)
        memStore.saveCredentials("octo", secret)

        assertEquals(secret, memStore.token())
        assertFalse(anyDatastoreFileContains(secret), "failed encryption must never write plain text")
        assertNull(DataStorePetStore(context).token(), "in-memory fallback does not persist across instances")

        memStore.signOut()
        assertNull(memStore.token())
    }

    @Test fun saveCredentialsSkipsReEncryptionWhenTokenUnchanged() = runTest {
        val secret = "octopet_test_token_skip_enc_006"
        var encryptCalls = 0
        val real = TokenVault()
        val countingVault = object : TokenCipher {
            override fun encrypt(plaintext: String): String? {
                encryptCalls++
                return real.encrypt(plaintext)
            }
            override fun decrypt(ciphertext: String): String? = real.decrypt(ciphertext)
        }
        val countedStore = DataStorePetStore(context, countingVault)
        countedStore.saveCredentials("", secret)
        countedStore.saveCredentials("octo", secret)
        assertEquals(1, encryptCalls)
        assertEquals(secret, DataStorePetStore(context).token())
    }

    @Test fun tokenReadLatencyProbe() = runBlocking {
        val secret = "octopet_test_token_perf_004"
        store.saveCredentials("octo", secret)

        val samplesMs = List(20) {
            val fresh = DataStorePetStore(context)
            val startNs = System.nanoTime()
            val read = fresh.token()
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
            assertEquals(secret, read)
            elapsedMs
        }
        val sorted = samplesMs.sorted()
        val medianMs = (sorted[9] + sorted[10]) / 2.0
        val line = String.format(
            Locale.US,
            "token_read_probe samples=20 min_ms=%.3f median_ms=%.3f max_ms=%.3f all=%s",
            sorted.first(),
            medianMs,
            sorted.last(),
            samplesMs.joinToString(",") { String.format(Locale.US, "%.2f", it) },
        )
        Log.i("OctopetPerf", line)
        println("OctopetPerf: $line")
        // Trunk median in CI run 51900123640 was 0.038 ms; budget is < trunk + 50 ms.
        assertTrue(medianMs < 50.038, "token() median ${medianMs}ms exceeded 50ms over trunk (0.038ms)")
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
        assertEquals(snap, DataStorePetStore(context).snapshot())

        store.signOut()
        assertNull(DataStorePetStore(context).snapshot(), "sign-out must remove the saved snapshot")
        assertEquals(pet, store.petProfile("octo"))
    }

    @Test fun damagedSnapshotIsIgnoredAndKeepsPet() = runTest {
        store.savePetProfile("octo", pet)
        context.dataStore.edit { prefs ->
            prefs[stringPreferencesKey("pet_snapshot")] = "{not valid json"
        }
        assertNull(DataStorePetStore(context).snapshot())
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

        DataStorePetStore(context).saveAccount(101L, "octo-new")

        val reloaded = DataStorePetStore(context)
        assertEquals(pet, reloaded.petProfile("octo-new"))
        assertEquals(goals, reloaded.goals("octo-new"))
        assertEquals(ledger, reloaded.xpLedger("octo-new"))
        assertEquals(seen, reloaded.seen("octo-new"))
        assertEquals(snap.copy(username = "octo-new"), reloaded.snapshot())

        assertNull(reloaded.petProfile("octo"), "old username must not keep a reachable pet copy")
        assertNull(reloaded.goals("octo"))
        assertNull(reloaded.xpLedger("octo"))
        assertNull(reloaded.seen("octo"))

        // Calling saveAccount again with the same ID and new username is idempotent.
        reloaded.saveAccount(101L, "octo-new")
        assertEquals(pet, reloaded.petProfile("octo-new"))
        assertEquals(snap.copy(username = "octo-new"), reloaded.snapshot())

        // Renaming after sign-out still moves the account data.
        reloaded.signOut()
        assertNull(context.dataStore.data.first()[longPreferencesKey("github_user_id")])
        DataStorePetStore(context).saveAccount(101L, "octo-after-signout")
        val afterSignOut = DataStorePetStore(context)
        assertEquals(pet, afterSignOut.petProfile("octo-after-signout"))
        assertEquals(goals, afterSignOut.goals("octo-after-signout"))
        assertEquals(ledger, afterSignOut.xpLedger("octo-after-signout"))
        assertEquals(seen, afterSignOut.seen("octo-after-signout"))
        assertNull(afterSignOut.petProfile("octo-new"))
        assertNull(afterSignOut.goals("octo-new"))
        assertNull(afterSignOut.xpLedger("octo-new"))
        assertNull(afterSignOut.seen("octo-new"))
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

        DataStorePetStore(context).saveAccount(101L, "octo")

        val reloaded = DataStorePetStore(context)
        assertEquals(pet, reloaded.petProfile("octo"))
        assertEquals(goals, reloaded.goals("octo"))
        assertEquals(ledger, reloaded.xpLedger("octo"))
        assertEquals(seen, reloaded.seen("octo"))
        assertEquals(snap, reloaded.snapshot())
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

        DataStorePetStore(context).saveAccount(202L, "other")

        val reloaded = DataStorePetStore(context)
        assertNull(reloaded.petProfile("other"))
        assertNull(reloaded.goals("other"))
        assertNull(reloaded.xpLedger("other"))
        assertNull(reloaded.seen("other"))
        assertEquals(pet, reloaded.petProfile("octo"))
        assertEquals(goals, reloaded.goals("octo"))
        assertEquals(ledger, reloaded.xpLedger("octo"))
        assertEquals(seen, reloaded.seen("octo"))
        assertEquals(snap, reloaded.snapshot(), "another account must not take over the old snapshot")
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

        DataStorePetStore(context).saveAccount(101L, "octo")

        val afterLink = DataStorePetStore(context)
        assertEquals(pet, afterLink.petProfile("octo"))
        assertEquals(goals, afterLink.goals("octo"))
        assertEquals(ledger, afterLink.xpLedger("octo"))
        assertEquals(seen, afterLink.seen("octo"))
        assertEquals(snap, afterLink.snapshot())
        assertEquals(101L, context.dataStore.data.first()[longPreferencesKey("github_user_id")])

        // A later rename now moves all existing data to the new username.
        afterLink.saveAccount(101L, "octo-renamed")
        val afterRename = DataStorePetStore(context)
        assertEquals(pet, afterRename.petProfile("octo-renamed"))
        assertEquals(goals, afterRename.goals("octo-renamed"))
        assertEquals(ledger, afterRename.xpLedger("octo-renamed"))
        assertEquals(seen, afterRename.seen("octo-renamed"))
        assertEquals(snap.copy(username = "octo-renamed"), afterRename.snapshot())
        assertNull(afterRename.petProfile("octo"))
        assertNull(afterRename.goals("octo"))
        assertNull(afterRename.xpLedger("octo"))
        assertNull(afterRename.seen("octo"))
    }
}
