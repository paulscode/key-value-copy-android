package com.paulscode.keyvaluecopy

import com.paulscode.keyvaluecopy.crypto.VaultCrypto
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Blocking crypto-interop test. A value produced by the Python reference client
 * (which matches the web app's Web Crypto) must decrypt here, and a value we
 * encrypt must round-trip — proving the Kotlin/JVM AES-GCM + JWK conventions
 * match the rest of the system. Runs on the local JVM (no device needed).
 */
class VaultCryptoInteropTest {

    // Vector from internal_docs/reference_client.py (vault key = raw bytes 0..31).
    private val jwkK = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
    private val iv = intsToBytes(110, 125, 226, 78, 150, 30, 137, 205, 149, 5, 12, 125)
    private val ct = intsToBytes(
        148, 115, 179, 123, 241, 74, 135, 143, 231, 36, 132, 120, 177, 163, 159, 140,
        46, 180, 157, 237, 96, 215, 172, 97, 89, 203, 255, 38, 112, 63, 192, 116, 47, 66,
    )

    @Test
    fun decrypts_value_from_reference_client() {
        val key = VaultCrypto.importKey(jwkK)
        assertEquals("interop ✓ secret", VaultCrypto.decrypt(key, iv, ct))
    }

    @Test
    fun round_trips_unicode() {
        val key = VaultCrypto.importKey(jwkK)
        val pt = "p@ss 🔐 wörd"
        val (iv2, ct2) = VaultCrypto.encrypt(key, pt)
        assertEquals(pt, VaultCrypto.decrypt(key, iv2, ct2))
    }

    private fun intsToBytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
}
