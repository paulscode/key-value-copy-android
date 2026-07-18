package com.paulscode.keyvaluecopy.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * At-rest wrapping for the two device secrets (plan §3). The imported vault JWK
 * can't be hardware-*bound*, so each secret is encrypted with a hardware-backed
 * Keystore AES-GCM key and the ciphertext is stored in prefs.
 *
 * Both wrapping keys use `setUnlockedDeviceRequired(true)` (usable while the
 * device is unlocked, no per-use biometric) so background sync can read the
 * api_key. The e2e_key is only ever *unwrapped in the foreground* after the app
 * lock, but its wrapping key needs no separate auth binding for that — the app
 * lock gates when we choose to decrypt it, keeping background sync prompt-free.
 */
class SecretStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("kvc_secrets", Context.MODE_PRIVATE)
    private val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    fun putApiKey(value: String) = wrapAndStore(KEY_API, value)
    fun getApiKey(): String? = loadAndUnwrap(KEY_API)

    fun putE2eKeyJwk(jwkJson: String) = wrapAndStore(KEY_E2E, jwkJson)
    fun getE2eKeyJwk(): String? = loadAndUnwrap(KEY_E2E)

    fun hasApiKey(): Boolean = prefs.contains("$KEY_API.ct")

    /** Wipe on unpair. Keystore keys are deleted too so nothing is recoverable. */
    fun clear() {
        prefs.edit().clear().apply()
        runCatching { ks.deleteEntry(KEY_API) }
        runCatching { ks.deleteEntry(KEY_E2E) }
    }

    private fun wrapAndStore(alias: String, plaintext: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, wrappingKey(alias))
        }
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("$alias.iv", b64(cipher.iv))
            .putString("$alias.ct", b64(ct))
            .apply()
    }

    private fun loadAndUnwrap(alias: String): String? {
        val iv = prefs.getString("$alias.iv", null) ?: return null
        val ct = prefs.getString("$alias.ct", null) ?: return null
        val key = (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(iv)))
        }
        return String(cipher.doFinal(unb64(ct)), Charsets.UTF_8)
    }

    private fun wrappingKey(alias: String): SecretKey {
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUnlockedDeviceRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_API = "kvc_apikey_wrap"
        const val KEY_E2E = "kvc_e2e_wrap"
    }
}
