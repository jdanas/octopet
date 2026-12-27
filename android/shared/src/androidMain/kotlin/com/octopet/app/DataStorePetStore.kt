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
import com.octopet.app.data.Snapshot
import com.octopet.app.data.XpLedger
import com.octopet.app.data.decodeGoals
import com.octopet.app.data.decodeLedger
import com.octopet.app.data.decodeSeen
import com.octopet.app.data.decodeSnapshot
import com.octopet.app.data.encode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore("octopet_prefs")
internal val Context.secretsDataStore: DataStore<Preferences> by preferencesDataStore("octopet_secrets")

private val KEY_USERNAME         = stringPreferencesKey("github_username")
private val KEY_USER_ID          = longPreferencesKey("github_user_id")
private val KEY_LEGACY_TOKEN     = stringPreferencesKey("github_token")
private val KEY_SNAPSHOT         = stringPreferencesKey("pet_snapshot")
internal val KEY_ENCRYPTED_TOKEN = stringPreferencesKey("github_token_enc")

private fun accountUsernameKey(accountId: Long) = stringPreferencesKey("account_username/$accountId")
private fun goalsKey(username: String)          = stringPreferencesKey("goals/$username")
private fun xpKey(username: String)             = stringPreferencesKey("xp/$username")
private fun seenKey(username: String)           = stringPreferencesKey("seen/$username")
// The suffix is "/<username>". Without it, they hold the single pet saved by earlier versions.
private fun signupDateKey(suffix: String)       = stringPreferencesKey("pet_signup_date$suffix")
private fun variantSeedKey(suffix: String)      = longPreferencesKey("pet_variant_seed$suffix")

class DataStorePetStore internal constructor(
    private val context: Context,
    private val vault: TokenCipher,
) : PetStore {

    constructor(context: Context) : this(context, TokenVault())

    private val tokenLock = Mutex()
    private var inMemoryToken: String? = null
    private var persistedToken: String? = null

    override suspend fun token(): String? = tokenLock.withLock {
        inMemoryToken?.let { return@withLock it }

        val legacyToken = context.dataStore.data.first()[KEY_LEGACY_TOKEN]?.takeIf { it.isNotEmpty() }
        val existingEncrypted = context.secretsDataStore.data.first()[KEY_ENCRYPTED_TOKEN]?.takeIf { it.isNotEmpty() }

        if (legacyToken != null) {
            val alreadyMigrated = existingEncrypted?.let(vault::decrypt)?.takeIf { it.isNotEmpty() }
            if (alreadyMigrated != null) {
                context.dataStore.edit { it.remove(KEY_LEGACY_TOKEN) }
                persistedToken = alreadyMigrated
                return@withLock alreadyMigrated
            }
            val encrypted = vault.encrypt(legacyToken)
            if (encrypted != null) {
                context.secretsDataStore.edit { it[KEY_ENCRYPTED_TOKEN] = encrypted }
                context.dataStore.edit { it.remove(KEY_LEGACY_TOKEN) }
                persistedToken = legacyToken
            } else {
                inMemoryToken = legacyToken
            }
            return@withLock legacyToken
        }

        val decrypted = existingEncrypted?.let(vault::decrypt)?.takeIf { it.isNotEmpty() }
        if (decrypted != null) {
            persistedToken = decrypted
        }
        decrypted
    }

    override suspend fun petProfile(username: String): PetProfile? =
        context.dataStore.edit { prefs ->
            prefs.assignOldPet(prefs[KEY_USERNAME]?.ifEmpty { null } ?: username)
        }.readPet("/$username")

    override suspend fun saveCredentials(username: String, token: String) {
        tokenLock.withLock {
            val alreadySaved = persistedToken == token &&
                !context.secretsDataStore.data.first()[KEY_ENCRYPTED_TOKEN].isNullOrEmpty()
            if (!alreadySaved) {
                val encrypted = vault.encrypt(token)
                if (encrypted != null) {
                    context.secretsDataStore.edit { it[KEY_ENCRYPTED_TOKEN] = encrypted }
                    persistedToken = token
                    inMemoryToken = null
                } else {
                    context.secretsDataStore.edit { it.remove(KEY_ENCRYPTED_TOKEN) }
                    persistedToken = null
                    inMemoryToken = token
                }
            }
            context.dataStore.edit { prefs ->
                prefs[KEY_USERNAME] = username
                prefs.remove(KEY_LEGACY_TOKEN)
            }
        }
    }

    override suspend fun saveAccount(accountId: Long, username: String) {
        if (accountId <= 0L || username.isBlank()) return
        context.dataStore.edit { prefs ->
            prefs[KEY_USERNAME]?.ifEmpty { null }?.let { prefs.assignOldPet(it) }
            val previousUsername = prefs[accountUsernameKey(accountId)]?.ifBlank { null }
                ?: if (prefs[KEY_USER_ID] == accountId) prefs[KEY_USERNAME]?.ifBlank { null } else null
            if (previousUsername != null && previousUsername != username) {
                prefs.moveAccountData(from = previousUsername, to = username)
            }
            prefs[accountUsernameKey(accountId)] = username
            prefs[KEY_USER_ID] = accountId
            prefs[KEY_USERNAME] = username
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

    override suspend fun snapshot(): Snapshot? =
        context.dataStore.data.first()[KEY_SNAPSHOT]?.let(::decodeSnapshot)

    override suspend fun saveSnapshot(snapshot: Snapshot) {
        context.dataStore.edit { it[KEY_SNAPSHOT] = snapshot.encode() }
    }

    override suspend fun signOut() {
        tokenLock.withLock {
            inMemoryToken = null
            persistedToken = null
            context.secretsDataStore.edit { it.clear() }
            context.dataStore.edit { prefs ->
                prefs[KEY_USERNAME]?.ifEmpty { null }?.let { prefs.assignOldPet(it) }
                prefs.remove(KEY_USERNAME)
                prefs.remove(KEY_USER_ID)
                prefs.remove(KEY_LEGACY_TOKEN)
                prefs.remove(KEY_SNAPSHOT)
            }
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

private fun MutablePreferences.moveAccountData(from: String, to: String) {
    readPet("/$from")?.let { writePet("/$to", it) }
    remove(signupDateKey("/$from"))
    remove(variantSeedKey("/$from"))

    this[goalsKey(from)]?.let { this[goalsKey(to)] = it }
    remove(goalsKey(from))

    this[xpKey(from)]?.let { this[xpKey(to)] = it }
    remove(xpKey(from))

    this[seenKey(from)]?.let { this[seenKey(to)] = it }
    remove(seenKey(from))

    this[KEY_SNAPSHOT]?.let(::decodeSnapshot)?.takeIf { it.username == from }?.let { snap ->
        this[KEY_SNAPSHOT] = snap.copy(username = to).encode()
    }
}
