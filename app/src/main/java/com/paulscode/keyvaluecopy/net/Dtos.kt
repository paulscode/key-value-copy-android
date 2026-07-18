package com.paulscode.keyvaluecopy.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Wire shapes for the device-sync API (see API.md). `value` blobs are kept as raw
 * [JsonElement] so ciphertext passes through the transport untouched — decryption
 * lives in the crypto layer, not here.
 */

/** Pairing payload — QR / `POST /api/keys`. server_id and null fields omitted from QR. */
@Serializable
data class PairingPayload(
    val v: Int = 1,
    @SerialName("server_id") val serverId: String? = null,
    @SerialName("enroll_code") val enrollCode: String,
    @SerialName("enroll_exp") val enrollExp: Long? = null,
    @SerialName("onion_url") val onionUrl: String? = null,
    @SerialName("lan_url") val lanUrl: String? = null,
    @SerialName("lan_ip") val lanIp: String? = null,
    @SerialName("ca_sha256") val caSha256: String? = null,
)

@Serializable
data class PairRequest(
    @SerialName("enroll_code") val enrollCode: String,
    val label: String,
)

@Serializable
data class PairResponse(
    @SerialName("api_key") val apiKey: String,
    @SerialName("key_id") val keyId: String,
    @SerialName("e2e_key") val e2eKey: JsonElement,
    @SerialName("ca_pem") val caPem: String? = null,
)

@Serializable
data class BootstrapResponse(
    @SerialName("server_id") val serverId: String,
    @SerialName("e2e_key_mode") val e2eKeyMode: String? = null,
    @SerialName("vault_created") val vaultCreated: Long? = null,
    @SerialName("server_hlc") val serverHlc: String? = null,
    @SerialName("protocol_version") val protocolVersion: Int = 1,
)

@Serializable
data class EnrollmentResponse(
    @SerialName("onion_url") val onionUrl: String? = null,
    @SerialName("lan_url") val lanUrl: String? = null,
    @SerialName("lan_ip") val lanIp: String? = null,
    @SerialName("ca_sha256") val caSha256: String? = null,
    @SerialName("ca_pem") val caPem: String? = null,
    @SerialName("request_origin") val requestOrigin: String? = null,
    val source: String? = null,
)

/** A local edit to push. `value` is a `{iv,ct}` blob (or null for a delete). */
@Serializable
data class Change(
    val id: String,
    val key: String,
    val value: JsonElement? = null,
    val order: Long,
    @SerialName("base_rev") val baseRev: Int,
    val hlc: String,
    val deleted: Boolean = false,
)

@Serializable
data class SyncRequest(
    val since: Long,
    @SerialName("device_hlc") val deviceHlc: String,
    val changes: List<Change> = emptyList(),
)

@Serializable
data class AppliedResult(
    val id: String,
    val rev: Int,
    val result: String, // ok | conflict | duplicate
)

/** Server-authoritative entry (API.md §4.4). */
@Serializable
data class Entry(
    val id: String,
    val key: String,
    val value: JsonElement? = null,
    val order: Long,
    val created: Long,
    val rev: Int,
    val hlc: String,
    val deleted: Boolean = false,
    val conflict: JsonElement? = null,
)

@Serializable
data class SyncResponse(
    val applied: List<AppliedResult> = emptyList(),
    val changes: List<Entry> = emptyList(),
    @SerialName("new_since") val newSince: Long,
    @SerialName("server_hlc") val serverHlc: String? = null,
)

@Serializable
data class ChangesResponse(
    val changes: List<Entry> = emptyList(),
    @SerialName("new_since") val newSince: Long,
)
