package com.paulscode.keyvaluecopy.data

import com.paulscode.keyvaluecopy.crypto.SecretStore
import com.paulscode.keyvaluecopy.crypto.ValueCodec
import com.paulscode.keyvaluecopy.sync.SyncEngine
import com.paulscode.keyvaluecopy.sync.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/** Conflict-bar actions, mirroring the web UI (plan §8). */
enum class ConflictAction { KeepThis, KeepOther, KeepBoth, Dismiss }

/**
 * The app's edit surface: optimistic local writes to Room (marked dirty), each
 * followed by a debounced sync. Values are encrypted with the vault e2e key
 * before they ever leave the crypto boundary, so the server only sees ciphertext.
 */
class VaultRepository(
    private val dao: EntryDao,
    private val engine: SyncEngine,
    private val secrets: SecretStore,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true }

    val entries: Flow<List<EntryRow>> = dao.liveEntries()
    val duplicateKeyed: Flow<List<EntryRow>> = dao.duplicateKeyed()
    val syncState: StateFlow<SyncState> = engine.state

    // Built lazily from the keystore-wrapped JWK; only touched in the foreground.
    private val codec: ValueCodec by lazy {
        ValueCodec.fromJwkJson(secrets.getE2eKeyJwk() ?: error("no e2e key"))
    }

    /** Decrypt a stored entry's value for display/copy. */
    fun reveal(row: EntryRow): String =
        if (row.value.isEmpty()) "" else codec.decrypt(json.parseToJsonElement(row.value))

    /** The winner id this conflict sibling points at (`conflict.of`), or null. */
    fun conflictOf(row: EntryRow): String? {
        val c = row.conflict ?: return null
        return runCatching {
            json.parseToJsonElement(c).jsonObject["of"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    /**
     * Resolve a conflict sibling, mirroring the web UI exactly (plan §8). Each
     * action is an ordinary dirty edit/delete that syncs — which also clears the
     * flag server-side. Robust to a missing/deleted "other" and nested rows.
     */
    suspend fun resolveConflict(id: String, action: ConflictAction) {
        val s = dao.byId(id) ?: return
        if (s.conflict == null) return
        val other = conflictOf(s)?.let { dao.byId(it) }
        val otherLive = other != null && !other.deleted

        when {
            action == ConflictAction.KeepThis && otherLive -> {
                // The original adopts this copy's value; drop this copy.
                dao.upsert(other!!.copy(value = s.value, hlc = engine.stamp(), conflict = null, dirty = true))
                dao.upsert(s.copy(deleted = true, hlc = engine.stamp(), dirty = true))
            }
            action == ConflictAction.KeepOther && otherLive -> {
                dao.upsert(s.copy(deleted = true, hlc = engine.stamp(), dirty = true))
            }
            else -> {
                // keep-both / dismiss / (keep-this|keep-other with no live other):
                // clear the flag so this becomes a normal standalone entry.
                dao.upsert(s.copy(conflict = null, hlc = engine.stamp(), dirty = true))
            }
        }
        scheduleSync()
    }

    suspend fun add(key: String, plaintext: String) {
        val id = UUID.randomUUID().toString()
        val order = (dao.maxOrder() ?: 0L) + 1024
        val localOrder = (dao.maxLocalOrder() ?: 0L) + 1024 // append at the bottom
        dao.upsert(
            EntryRow(
                id = id, key = key, value = codec.encrypt(plaintext).toString(),
                order = order, created = System.currentTimeMillis(), rev = 0,
                hlc = engine.stamp(), deleted = false, conflict = null, dirty = true,
                localOrder = localOrder,
            )
        )
        scheduleSync()
    }

    suspend fun edit(id: String, key: String, plaintext: String) {
        val row = dao.byId(id) ?: return
        dao.upsert(
            row.copy(
                key = key, value = codec.encrypt(plaintext).toString(),
                hlc = engine.stamp(), dirty = true,
            )
        )
        scheduleSync()
    }

    suspend fun delete(id: String) {
        val row = dao.byId(id) ?: return
        dao.upsert(row.copy(deleted = true, hlc = engine.stamp(), dirty = true))
        scheduleSync()
    }

    /**
     * Persist a new device-local arrangement. Local-only: it doesn't mark rows
     * dirty and never syncs, so reordering on this device won't disturb the web
     * UI or other devices.
     */
    suspend fun reorder(orderedIds: List<String>) {
        dao.applyLocalOrder(orderedIds)
    }

    /** Immediate sync (e.g. on foreground / pull-to-refresh). */
    fun syncNow() {
        scope.launch { engine.sync() }
    }

    // Coalesce bursts of edits into one push shortly after the last keystroke.
    private var debounce: Job? = null
    private fun scheduleSync() {
        debounce?.cancel()
        debounce = scope.launch {
            delay(400)
            engine.sync()
        }
    }
}
