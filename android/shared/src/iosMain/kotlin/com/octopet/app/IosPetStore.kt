@file:OptIn(ExperimentalSettingsImplementation::class)

package com.octopet.app

import com.octopet.app.data.Goal
import com.octopet.app.data.PetProfile
import com.octopet.app.data.PetStore
import com.octopet.app.data.Seen
import com.octopet.app.data.Snapshot
import com.octopet.app.data.XpLedger
import com.octopet.app.data.decodeGoals
import com.octopet.app.data.decodeLedger
import com.octopet.app.data.decodeSeen
import com.octopet.app.data.decodeSnapshot
import com.octopet.app.data.encode
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings
import com.russhwolf.settings.NSUserDefaultsSettings
import com.russhwolf.settings.Settings
import kotlinx.datetime.LocalDate
import platform.Foundation.NSUserDefaults

private const val KEY_TOKEN            = "github_token"
private const val KEY_SIGNED_IN        = "signed_in"
private const val KEY_USERNAME         = "github_username"
private const val KEY_USER_ID          = "github_user_id"
private const val KEY_SNAPSHOT         = "pet_snapshot"
// Followed by "/<accountId>".
private const val KEY_ACCOUNT_USERNAME = "account_username"
// Followed by "/<username>".
private const val KEY_GOALS            = "goals"
private const val KEY_XP               = "xp"
private const val KEY_SEEN             = "seen"
// Followed by "/<username>". Without it, they hold the single pet saved by earlier versions.
private const val KEY_SIGNUP_DATE      = "pet_signup_date"
private const val KEY_VARIANT_SEED     = "pet_variant_seed"

/** Keeps the GitHub token in the Keychain and everything else in UserDefaults. */
class IosPetStore(
    private val secrets: Settings = KeychainSettings(service = "com.jdanas.octopet"),
    private val prefs: Settings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults),
) : PetStore {

    // The Keychain outlives the app when it is deleted, but UserDefaults does not. The flag keeps
    // a reinstall from signing in with a leftover token.
    override suspend fun token(): String? =
        if (prefs.getBoolean(KEY_SIGNED_IN, false)) secrets.getStringOrNull(KEY_TOKEN) else null

    override suspend fun petProfile(username: String): PetProfile? {
        assignOldPet(prefs.getStringOrNull(KEY_USERNAME)?.ifEmpty { null } ?: username)
        return readPet("/$username")
    }

    override suspend fun saveCredentials(username: String, token: String) {
        secrets.putString(KEY_TOKEN, token)
        prefs.putString(KEY_USERNAME, username)
        prefs.putBoolean(KEY_SIGNED_IN, true)
    }

    override suspend fun saveAccount(accountId: Long, username: String) {
        if (accountId <= 0L || username.isBlank()) return
        prefs.getStringOrNull(KEY_USERNAME)?.ifEmpty { null }?.let { assignOldPet(it) }
        val previousUsername = prefs.getStringOrNull("$KEY_ACCOUNT_USERNAME/$accountId")?.ifBlank { null }
            ?: if (prefs.getLongOrNull(KEY_USER_ID) == accountId) {
                prefs.getStringOrNull(KEY_USERNAME)?.ifBlank { null }
            } else {
                null
            }
        if (previousUsername != null && previousUsername != username) {
            moveAccountData(from = previousUsername, to = username)
        }
        prefs.putString("$KEY_ACCOUNT_USERNAME/$accountId", username)
        prefs.putLong(KEY_USER_ID, accountId)
        prefs.putString(KEY_USERNAME, username)
    }

    override suspend fun savePetProfile(username: String, profile: PetProfile) {
        prefs.putString("$KEY_SIGNUP_DATE/$username", profile.signupDate.toString())
        prefs.putLong("$KEY_VARIANT_SEED/$username", profile.variantSeed)
    }

    override suspend fun goals(username: String): List<Goal>? =
        prefs.getStringOrNull("$KEY_GOALS/$username")?.let(::decodeGoals)

    override suspend fun saveGoals(username: String, goals: List<Goal>) =
        prefs.putString("$KEY_GOALS/$username", goals.encode())

    override suspend fun xpLedger(username: String): XpLedger? =
        prefs.getStringOrNull("$KEY_XP/$username")?.let(::decodeLedger)

    override suspend fun saveXpLedger(username: String, ledger: XpLedger) =
        prefs.putString("$KEY_XP/$username", ledger.encode())

    override suspend fun seen(username: String): Seen? =
        prefs.getStringOrNull("$KEY_SEEN/$username")?.let(::decodeSeen)

    override suspend fun saveSeen(username: String, seen: Seen) =
        prefs.putString("$KEY_SEEN/$username", seen.encode())

    override suspend fun snapshot(): Snapshot? =
        prefs.getStringOrNull(KEY_SNAPSHOT)?.let(::decodeSnapshot)

    override suspend fun saveSnapshot(snapshot: Snapshot) =
        prefs.putString(KEY_SNAPSHOT, snapshot.encode())

    override suspend fun signOut() {
        prefs.getStringOrNull(KEY_USERNAME)?.ifEmpty { null }?.let { assignOldPet(it) }
        listOf(KEY_SIGNED_IN, KEY_USERNAME, KEY_USER_ID, KEY_SNAPSHOT).forEach(prefs::remove)
        secrets.remove(KEY_TOKEN)
    }

    private fun readPet(suffix: String): PetProfile? {
        val date = prefs.getStringOrNull(KEY_SIGNUP_DATE + suffix)?.let { LocalDate.Formats.ISO.parseOrNull(it) }
        val seed = prefs.getLongOrNull(KEY_VARIANT_SEED + suffix)
        return if (date != null && seed != null) PetProfile(date, seed) else null
    }

    /** Gives the pet saved by earlier versions, which kept only one, to the account that owns it. */
    private suspend fun assignOldPet(owner: String) {
        val pet = readPet("") ?: return
        savePetProfile(owner, pet)
        listOf(KEY_SIGNUP_DATE, KEY_VARIANT_SEED).forEach(prefs::remove)
    }

    private suspend fun moveAccountData(from: String, to: String) {
        readPet("/$from")?.let { savePetProfile(to, it) }
        prefs.getStringOrNull("$KEY_GOALS/$from")?.let { prefs.putString("$KEY_GOALS/$to", it) }
        prefs.getStringOrNull("$KEY_XP/$from")?.let { prefs.putString("$KEY_XP/$to", it) }
        prefs.getStringOrNull("$KEY_SEEN/$from")?.let { prefs.putString("$KEY_SEEN/$to", it) }
        prefs.getStringOrNull(KEY_SNAPSHOT)?.let(::decodeSnapshot)?.takeIf { it.username == from }?.let { snap ->
            prefs.putString(KEY_SNAPSHOT, snap.copy(username = to).encode())
        }
        listOf(
            "$KEY_SIGNUP_DATE/$from",
            "$KEY_VARIANT_SEED/$from",
            "$KEY_GOALS/$from",
            "$KEY_XP/$from",
            "$KEY_SEEN/$from",
        ).forEach(prefs::remove)
    }
}
