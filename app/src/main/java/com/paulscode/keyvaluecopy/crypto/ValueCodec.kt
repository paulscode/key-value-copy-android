package com.paulscode.keyvaluecopy.crypto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Base64
import javax.crypto.SecretKey

/**
 * Encode/decode entry values to the server's `ValueBlob` shape (API.md §4.4):
 * `{ iv: [12 bytes], ct: [ciphertext‖tag] }`, byte arrays as JSON int arrays. Also
 * honors the web app's `{ _b64: "…" }` plaintext fallback on read. Encryption uses
 * the vault e2e key via [VaultCrypto], so values round-trip with the web UI.
 */
class ValueCodec(private val key: SecretKey) {

    fun encrypt(plaintext: String): JsonElement {
        val (iv, ct) = VaultCrypto.encrypt(key, plaintext)
        return JsonObject(mapOf("iv" to iv.toJsonArray(), "ct" to ct.toJsonArray()))
    }

    fun decrypt(value: JsonElement): String {
        val obj = value.jsonObject
        obj["_b64"]?.let { // web fallback: base64 of UTF-8 plaintext, not encrypted
            return String(Base64.getDecoder().decode(it.jsonPrimitive.content), Charsets.UTF_8)
        }
        val iv = obj.getValue("iv").jsonArray.toByteArray()
        val ct = obj.getValue("ct").jsonArray.toByteArray()
        return VaultCrypto.decrypt(key, iv, ct)
    }

    private fun ByteArray.toJsonArray(): JsonArray =
        JsonArray(map { JsonPrimitive(it.toInt() and 0xFF) })

    private fun JsonArray.toByteArray(): ByteArray =
        ByteArray(size) { this[it].jsonPrimitive.int.toByte() }

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }

        /** Build a codec from the stored e2e JWK JSON (`{kty:"oct", k:"…"}`). */
        fun fromJwkJson(jwkJson: String): ValueCodec {
            val k = JSON.parseToJsonElement(jwkJson).jsonObject
                .getValue("k").jsonPrimitive.content
            return ValueCodec(VaultCrypto.importKey(k))
        }
    }
}
