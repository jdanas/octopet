package com.octopet.app.data

/** What Octopet remembers between launches. Each platform keeps it in its own storage. */
interface PetStore {
    /** The saved GitHub token, or null when signed out. */
    suspend fun token(): String?

    /** The pet that belongs to this GitHub account, or null if it has never signed in here. */
    suspend fun petProfile(username: String): PetProfile?

    suspend fun saveCredentials(username: String, token: String)

    /**
     * Remembers [accountId] for [username]. If that ID was saved under another username, moves the
     * pet, goals, XP, celebrations and snapshot to [username] and deletes the old username's copies.
     */
    suspend fun saveAccount(accountId: Long, username: String) {}

    suspend fun savePetProfile(username: String, profile: PetProfile)

    /** The goals this account chose, or null if it never changed them. */
    suspend fun goals(username: String): List<Goal>?

    suspend fun saveGoals(username: String, goals: List<Goal>)

    /** The XP this account's commits have earned, or null if they have never been scored here. */
    suspend fun xpLedger(username: String): XpLedger?

    suspend fun saveXpLedger(username: String, ledger: XpLedger)

    /** What this account's pet has already celebrated, or null if nothing was saved yet. */
    suspend fun seen(username: String): Seen?

    suspend fun saveSeen(username: String, seen: Seen)

    /** The last saved snapshot for the signed-in account, or null if none was saved or it is damaged. */
    suspend fun snapshot(): Snapshot?

    suspend fun saveSnapshot(snapshot: Snapshot)

    /** Forgets the token and the username. Pets, goals and XP stay, so signing in again brings them back. */
    suspend fun signOut()
}
