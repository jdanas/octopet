package com.octopet.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.octopet.app.data.Goal
import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStore
import com.octopet.app.data.Seen
import com.octopet.app.data.XpLedger
import com.octopet.app.data.decodeGoals
import com.octopet.app.data.decodeLedger
import com.octopet.app.data.decodeSeen
import com.octopet.app.data.encode
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore("octopet_prefs")

private val KEY_USERNAME     = stringPreferencesKey("github_username")
private val KEY_TOKEN        = stringPreferencesKey("github_token")

private fun goalsKey(username: String)     = stringPreferencesKey("goals/$username")
private fun xpKey(username: String)        = stringPreferencesKey("xp/$username")
private fun seenKey(username: String)      = stringPreferencesKey("seen/$username")
// The suffix is "/<username>". Without it, they hold the single pet saved by earlier versions.
private fun signupDateKey(suffix: String)  = stringPreferencesKey("pet_signup_date$suffix")
private fun variantSeedKey(suffix: String) = longPreferencesKey("pet_variant_seed$suffix")

class DataStorePetStore(private val context: Context) : PetStore {

    override suspend fun token(): String? =
        context.dataStore.data.first()[KEY_TOKEN]?.takeIf { it.isNotEmpty() }

    override suspend fun petProfile(username: String): PetProfile? =
        context.dataStore.edit { prefs ->
            prefs.assignOldPet(prefs[KEY_USERNAME]?.ifEmpty { null } ?: username)
        }.readPet("/$username")

    override suspend fun saveCredentials(username: String, token: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USERNAME] = username
            prefs[KEY_TOKEN]    = token
        }
    }

    override suspend fun savePetProfile(username: String, profile: PetProfile) {
        context.dataStore.edit { it.writePet("/$username", profile) }
    }

    override suspend fun goals(username: String): List<Goal>? =
        context.dataStore.data.first()[goalsKey(username)]?.let(::decodeGoals)

    override suspend fun saveGoals(username: String, goals: List<Goal>) {
        context.dataStore.edit { it[goalsKey(username)] = goals.encode() }
    }

    override suspend fun xpLedger(username: String): XpLedger? =
        context.dataStore.data.first()[xpKey(username)]?.let(::decodeLedger)

    override suspend fun saveXpLedger(username: String, ledger: XpLedger) {
        context.dataStore.edit { it[xpKey(username)] = ledger.encode() }
    }

    override suspend fun seen(username: String): Seen? =
        context.dataStore.data.first()[seenKey(username)]?.let(::decodeSeen)

    override suspend fun saveSeen(username: String, seen: Seen) {
        context.dataStore.edit { it[seenKey(username)] = seen.encode() }
    }

    override suspend fun signOut() {
        context.dataStore.edit { prefs ->
            prefs[KEY_USERNAME]?.ifEmpty { null }?.let { prefs.assignOldPet(it) }
            prefs.remove(KEY_USERNAME)
            prefs.remove(KEY_TOKEN)
        }
    }
}

private fun Preferences.readPet(suffix: String): PetProfile? {
    val date = this[signupDateKey(suffix)]?.let { LocalDate.Formats.ISO.parseOrNull(it) }
    val seed = this[variantSeedKey(suffix)]
    return if (date != null && seed != null) PetProfile(date, seed) else null
}

private fun MutablePreferences.writePet(suffix: String, pet: PetProfile) {
    this[signupDateKey(suffix)]  = pet.signupDate.toString()
    this[variantSeedKey(suffix)] = pet.variantSeed
}

/** Gives the pet saved by earlier versions, which kept only one, to the account that owns it. */
private fun MutablePreferences.assignOldPet(owner: String) {
    val pet = readPet("") ?: return
    writePet("/$owner", pet)
    remove(signupDateKey(""))
    remove(variantSeedKey(""))
}
