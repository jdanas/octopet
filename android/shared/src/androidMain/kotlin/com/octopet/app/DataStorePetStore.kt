package com.octopet.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStore
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("octopet_prefs")

private val KEY_USERNAME     = stringPreferencesKey("github_username")
private val KEY_TOKEN        = stringPreferencesKey("github_token")
private val KEY_SIGNUP_DATE  = stringPreferencesKey("pet_signup_date")
private val KEY_VARIANT_SEED = longPreferencesKey("pet_variant_seed")

class DataStorePetStore(private val context: Context) : PetStore {

    override suspend fun token(): String? =
        context.dataStore.data.first()[KEY_TOKEN]?.takeIf { it.isNotEmpty() }

    override suspend fun petProfile(): PetProfile? {
        val prefs = context.dataStore.data.first()
        val date = prefs[KEY_SIGNUP_DATE]?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        val seed = prefs[KEY_VARIANT_SEED]
        return if (date != null && seed != null) PetProfile(date, seed) else null
    }

    override suspend fun saveCredentials(username: String, token: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USERNAME] = username
            prefs[KEY_TOKEN]    = token
        }
    }

    override suspend fun savePetProfile(profile: PetProfile) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SIGNUP_DATE]  = profile.signupDate.toString()
            prefs[KEY_VARIANT_SEED] = profile.variantSeed
        }
    }

    override suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }
}
