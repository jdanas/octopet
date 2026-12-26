package com.octopet.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val DEFAULT_KEY_ALIAS = "com.octopet.app.github_token"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_BITS = 128
private const val MIN_IV_BYTES = 12
private const val GCM_TAG_BYTES = 16
private const val FORMAT_VERSION: Byte = 1

internal interface TokenCipher {
    fun encrypt(plaintext: String): String?
    fun decrypt(ciphertext: String): String?
}

internal class TokenVault(
    private val alias: String = DEFAULT_KEY_ALIAS,
) : TokenCipher {

    override fun encrypt(plaintext: String): String? {
        val first = runCatching { encryptWith(getOrCreateKey(), plaintext) }
        if (first.isSuccess) return first.getOrNull()

        // Retry once with a fresh key if the existing Keystore entry became unusable.
        return runCatching {
            deleteKey()
            encryptWith(createKey(), plaintext)
        }.getOrNull()
    }

    override fun decrypt(ciphertext: String): String? = runCatching {
        val payload = Base64.decode(ciphertext, Base64.NO_WRAP)
        if (payload.size < 2 || payload[0] != FORMAT_VERSION) return@runCatching null
        val ivLen = payload[1].toInt() and 0xFF
        if (ivLen < MIN_IV_BYTES || payload.size < 2 + ivLen + GCM_TAG_BYTES) return@runCatching null

        val key = existingKey() ?: return@runCatching null
        val iv = payload.copyOfRange(2, 2 + ivLen)
        val encrypted = payload.copyOfRange(2 + ivLen, payload.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    private fun encryptWith(key: SecretKey, plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(2 + iv.size + encrypted.size)
        payload[0] = FORMAT_VERSION
        payload[1] = iv.size.toByte()
        iv.copyInto(payload, destinationOffset = 2)
        encrypted.copyInto(payload, destinationOffset = 2 + iv.size)
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun keyStore(): KeyStore =
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? =
        keyStore().getKey(alias, null) as? SecretKey

    private fun getOrCreateKey(): SecretKey =
        existingKey() ?: createKey()

    private fun createKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun deleteKey() {
        runCatching { keyStore().deleteEntry(alias) }
    }
}
