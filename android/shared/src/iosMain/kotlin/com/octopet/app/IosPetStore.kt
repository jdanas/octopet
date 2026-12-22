@file:OptIn(ExperimentalSettingsImplementation::class)

package com.octopet.app

import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStore
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings
import com.russhwolf.settings.NSUserDefaultsSettings
import com.russhwolf.settings.Settings
import kotlinx.datetime.LocalDate
import platform.Foundation.NSUserDefaults

private const val KEY_TOKEN        = "github_token"
private const val KEY_SIGNED_IN    = "signed_in"
private const val KEY_USERNAME     = "github_username"
private const val KEY_SIGNUP_DATE  = "pet_signup_date"
private const val KEY_VARIANT_SEED = "pet_variant_seed"

/** Keeps the GitHub token in the Keychain and everything else in UserDefaults. */
class IosPetStore(
    private val secrets: Settings = KeychainSettings(service = "com.jdanas.octopet"),
    private val prefs: Settings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults),
) : PetStore {

    // The Keychain outlives the app when it is deleted, but UserDefaults does not. The flag keeps
    // a reinstall from signing in with a leftover token.
    override suspend fun token(): String? =
        if (prefs.getBoolean(KEY_SIGNED_IN, false)) secrets.getStringOrNull(KEY_TOKEN) else null

    override suspend fun petProfile(): PetProfile? {
        val date = prefs.getStringOrNull(KEY_SIGNUP_DATE)?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        val seed = prefs.getLongOrNull(KEY_VARIANT_SEED)
        return if (date != null && seed != null) PetProfile(date, seed) else null
    }

    override suspend fun saveCredentials(username: String, token: String) {
        secrets.putString(KEY_TOKEN, token)
        prefs.putString(KEY_USERNAME, username)
        prefs.putBoolean(KEY_SIGNED_IN, true)
    }

    override suspend fun savePetProfile(profile: PetProfile) {
        prefs.putString(KEY_SIGNUP_DATE, profile.signupDate.toString())
        prefs.putLong(KEY_VARIANT_SEED, profile.variantSeed)
    }

    override suspend fun clear() {
        listOf(KEY_SIGNED_IN, KEY_USERNAME, KEY_SIGNUP_DATE, KEY_VARIANT_SEED).forEach(prefs::remove)
        secrets.remove(KEY_TOKEN)
    }
}
