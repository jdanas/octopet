package com.octopet.app

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import com.octopet.app.data.PetProfile
import com.octopet.app.data.XpLedger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

class DataStorePetStoreTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val store = DataStorePetStore(context)
    private val pet = PetProfile(LocalDate(2026, 3, 4), variantSeed = 42)

    @BeforeTest fun setUp() = runBlocking {
        context.dataStore.edit { it.clear() }
        Unit
    }

    @AfterTest fun tearDown() = runBlocking {
        context.dataStore.edit { it.clear() }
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
}
