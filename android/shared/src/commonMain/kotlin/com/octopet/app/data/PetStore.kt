package com.octopet.app.data

/** What Octopet remembers between launches. Each platform keeps it in its own storage. */
interface PetStore {
    /** The saved GitHub token, or null when signed out. */
    suspend fun token(): String?

    /** The pet that belongs to this GitHub account, or null if it has never signed in here. */
    suspend fun petProfile(username: String): PetProfile?

    suspend fun saveCredentials(username: String, token: String)

    suspend fun savePetProfile(username: String, profile: PetProfile)

    /** Forgets the token and the username. Pets stay, so signing in again brings them back. */
    suspend fun signOut()
}
