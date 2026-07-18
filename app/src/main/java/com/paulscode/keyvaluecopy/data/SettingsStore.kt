package com.paulscode.keyvaluecopy.data

import android.content.Context
import com.paulscode.keyvaluecopy.net.ServerEndpoints
import java.util.UUID

/**
 * Non-secret persistent state (plan §3): endpoints, server_id, the stable device
 * node_id, and the sync `since` cursor. Secrets live in [com.paulscode.keyvaluecopy.crypto.SecretStore].
 */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("kvc_settings", Context.MODE_PRIVATE)

    /** Stable random node id for the HLC; generated once, persisted forever. */
    val nodeId: String
        get() = prefs.getString("node_id", null) ?: newNodeId()

    private fun newNodeId(): String {
        val id = UUID.randomUUID().toString().take(8)
        prefs.edit().putString("node_id", id).apply()
        return id
    }

    var serverId: String?
        get() = prefs.getString("server_id", null)
        set(v) { prefs.edit().putString("server_id", v).apply() }

    var deviceLabel: String?
        get() = prefs.getString("device_label", null)
        set(v) { prefs.edit().putString("device_label", v).apply() }

    /** Highest change-log seq applied; next `since` (plan §7). */
    var since: Long
        get() = prefs.getLong("since", 0)
        set(v) { prefs.edit().putLong("since", v).apply() }

    /** Persisted HLC state so the clock stays monotonic across launches (§7). */
    var hlcState: Pair<Long, Long>
        get() = prefs.getLong("hlc_p", 0) to prefs.getLong("hlc_c", 0)
        set(v) { prefs.edit().putLong("hlc_p", v.first).putLong("hlc_c", v.second).apply() }

    var endpoints: ServerEndpoints
        get() = ServerEndpoints(
            onionUrl = prefs.getString("onion_url", null),
            lanUrl = prefs.getString("lan_url", null),
            lanIp = prefs.getString("lan_ip", null),
            caPem = prefs.getString("ca_pem", null),
            caSha256 = prefs.getString("ca_sha256", null),
        )
        set(v) {
            prefs.edit()
                .putString("onion_url", v.onionUrl)
                .putString("lan_url", v.lanUrl)
                .putString("lan_ip", v.lanIp)
                .putString("ca_pem", v.caPem)
                .putString("ca_sha256", v.caSha256)
                .apply()
        }

    val isPaired: Boolean get() = prefs.contains("server_id")

    fun clear() = prefs.edit().clear().apply()
}
