package com.paulscode.keyvaluecopy.crypto

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM value crypto, byte-identical with the web app / server contract
 * (see API.md §6): 12-byte IV, 128-bit tag appended to the ciphertext, and a
 * JWK `oct`/base64url key. Pure JVM (no Android deps) so it unit-tests locally.
 */
object VaultCrypto {
    private const val IV_LEN = 12
    private const val TAG_BITS = 128

    /** Import the vault key from its JWK `k` (base64url, 32 bytes → AES-256). */
    fun importKey(jwkK: String): SecretKey {
        val padded = jwkK.padEnd((jwkK.length + 3) / 4 * 4, '=')
        return SecretKeySpec(Base64.getUrlDecoder().decode(padded), "AES")
    }

    /** Decrypt `{iv, ct}` (ct = ciphertext‖tag) → UTF-8 plaintext. */
    fun decrypt(key: SecretKey, iv: ByteArray, ct: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return String(c.doFinal(ct), Charsets.UTF_8)
    }

    /** Encrypt plaintext → (iv, ct = ciphertext‖tag) with a fresh random IV. */
    fun encrypt(key: SecretKey, plaintext: String): Pair<ByteArray, ByteArray> {
        val iv = ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return iv to c.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    }
}
