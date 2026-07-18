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
import java.util.UUID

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
