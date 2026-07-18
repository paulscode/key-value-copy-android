package com.paulscode.keyvaluecopy.pairing

import com.paulscode.keyvaluecopy.crypto.SecretStore
import com.paulscode.keyvaluecopy.data.EntryDao
import com.paulscode.keyvaluecopy.data.SettingsStore
import com.paulscode.keyvaluecopy.data.toRow
import com.paulscode.keyvaluecopy.net.ApiException
import com.paulscode.keyvaluecopy.net.CaPinning
import com.paulscode.keyvaluecopy.net.PairRequest
import com.paulscode.keyvaluecopy.net.PairingPayload
import com.paulscode.keyvaluecopy.net.ServerEndpoints
import com.paulscode.keyvaluecopy.net.SyncRequest
import com.paulscode.keyvaluecopy.net.TorController
import com.paulscode.keyvaluecopy.net.TorStatus
import com.paulscode.keyvaluecopy.net.Transport
import com.paulscode.keyvaluecopy.sync.Hlc
import kotlinx.serialization.json.Json

/** Coarse progress for the pairing UI. */
enum class PairPhase { StartingTor, Claiming, StoringKeys, Bootstrapping, FirstSync, Done }

sealed interface PairResult {
    data class Progress(val phase: PairPhase) : PairResult
    data class Success(val serverId: String) : PairResult
    data class Failure(val message: String, val recoverable: Boolean) : PairResult
}

/**
 * Drives first-launch pairing (API.md §3, plan §6): parse payload → pair over Tor
 * → store the two secrets keystore-wrapped → verify+install ca_pem → bootstrap →
 * first full pull into Room. Pairing goes over Tor because LAN pinning needs the
 * ca_pem we're about to receive.
 */
class PairingCoordinator(
    private val transport: Transport,
    private val tor: TorController,
    private val secrets: SecretStore,
    private val settings: SettingsStore,
    private val dao: EntryDao,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) {
    /** Parse a scanned/typed QR string into a payload, or null if it isn't one. */
    fun parsePayload(text: String): PairingPayload? =
        runCatching { json.decodeFromString(PairingPayload.serializer(), text.trim()) }
            .getOrNull()
            ?.takeIf { it.enrollCode.isNotBlank() }

    /**
     * Run the full pairing pipeline, emitting progress via [onProgress] and
     * returning the terminal result. Safe to retry on a recoverable failure.
     */
    suspend fun pair(
        payload: PairingPayload,
        label: String,
        onProgress: (PairPhase) -> Unit = {},
    ): PairResult {
        // Endpoints for pairing: Tor first. LAN url/ip/fingerprint carried now;
        // ca_pem is filled in from the pair response below.
        transport.endpoints = ServerEndpoints(
            onionUrl = payload.onionUrl,
            lanUrl = payload.lanUrl,
            lanIp = payload.lanIp,
            caSha256 = payload.caSha256,
            caPem = null,
        )

        try {
            // Prefer LAN when reachable: capture + pin the root via the QR
            // fingerprint so we can pair over WiFi without waiting on Tor. Falls
            // back to Tor if LAN isn't reachable (or has no fingerprint to pin).
            onProgress(PairPhase.StartingTor)
            var lanReady = false
            if (payload.lanUrl != null && payload.caSha256 != null) {
                val pem = runCatching {
                    transport.acquireLanRootPem(payload.lanUrl, payload.caSha256)
                }.getOrNull()
                if (pem != null) {
                    transport.endpoints = transport.endpoints.copy(caPem = pem)
                    lanReady = true
                }
            }
            if (!lanReady && payload.onionUrl != null && tor.status.value != TorStatus.Ready) {
                tor.start()
            }

            onProgress(PairPhase.Claiming)
            val paired = transport.pair(PairRequest(payload.enrollCode, label))

            onProgress(PairPhase.StoringKeys)
            secrets.putApiKey(paired.apiKey)
            secrets.putE2eKeyJwk(paired.e2eKey.toString())

            // Prefer the CA from the pair response; else keep the one captured over
            // LAN. Verify whichever we use against the QR fingerprint (defense in
            // depth) so LAN pinning is trustworthy.
            val caPem = paired.caPem ?: transport.endpoints.caPem
            if (caPem != null && payload.caSha256 != null) {
                val cert = CaPinning.parsePem(caPem)
                if (!CaPinning.matchesFingerprint(cert, payload.caSha256)) {
                    return PairResult.Failure(
                        "Server certificate fingerprint did not match the QR code.",
                        recoverable = false,
                    )
                }
            }
            val endpoints = ServerEndpoints(
                onionUrl = payload.onionUrl,
                lanUrl = payload.lanUrl,
                lanIp = payload.lanIp,
                caSha256 = payload.caSha256,
                caPem = caPem,
            )
            settings.endpoints = endpoints
            settings.deviceLabel = label
            transport.endpoints = endpoints

            onProgress(PairPhase.Bootstrapping)
            val boot = transport.bootstrap()
            settings.serverId = boot.serverId

            onProgress(PairPhase.FirstSync)
            val hlc = Hlc(settings.nodeId).now()
            val resp = transport.sync(SyncRequest(since = 0, deviceHlc = hlc, changes = emptyList()))
            var local = 1024L
            dao.upsertAll(resp.changes.map { it.toRow(localOrder = local).also { local += 1024L } })
            settings.since = resp.newSince

            onProgress(PairPhase.Done)
            return PairResult.Success(boot.serverId)
        } catch (e: ApiException) {
            val msg = when (e.status) {
                401 -> "Pairing code is invalid, expired, or already used."
                403 -> "Device sync is turned off on the server."
                429 -> "Too many attempts — wait a bit and try again."
                else -> "Server error (${e.status})."
            }
            return PairResult.Failure(msg, recoverable = e.status == 429)
        } catch (e: Exception) {
            return PairResult.Failure(
                e.message ?: "Could not reach the server.",
                recoverable = true,
            )
        }
    }
}
