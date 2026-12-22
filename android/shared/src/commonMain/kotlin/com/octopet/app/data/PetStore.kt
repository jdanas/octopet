package com.octopet.app.data

/** What Octopet remembers between launches. Each platform keeps it in its own storage. */
interface PetStore {
    /** The saved GitHub token, or null when signed out. */
    suspend fun token(): String?

    /** The pet rolled at sign-up, or null before the first sign-in. */
    suspend fun petProfile(): PetProfile?

    suspend fun saveCredentials(username: String, token: String)

    suspend fun savePetProfile(profile: PetProfile)

    /** Signs out: forgets the token, the username and the pet. */
    suspend fun clear()
}
