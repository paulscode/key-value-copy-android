package com.paulscode.keyvaluecopy.sync

import com.paulscode.keyvaluecopy.data.EntryDao
import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.data.SettingsStore
import com.paulscode.keyvaluecopy.data.toRow
import com.paulscode.keyvaluecopy.net.ApiException
import com.paulscode.keyvaluecopy.net.Change
import com.paulscode.keyvaluecopy.net.SyncRequest
import com.paulscode.keyvaluecopy.net.Transport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

sealed interface SyncState {
    data object Idle : SyncState
    data object Syncing : SyncState
    data class Error(val message: String) : SyncState
    /** The device key was revoked (401) — sync is halted until re-pair. */
    data object Unauthorized : SyncState
}

/**
 * Push local edits + pull everything newer (API.md §4.1), mirroring the web
 * client's semantics exactly so all clients converge:
 * - `base_rev` is taken at *send time* (the dirty row's last-confirmed rev), which
 *   stops a fast add-then-edit from racing itself into a spurious conflict.
 * - A pulled entry never overwrites a still-dirty local row (see [shouldSkip]);
 *   the local edit survives until its own push reconciles it — this is what
 *   prevents silent edit loss.
 * The server is the sole conflict resolver; we only apply what it returns.
 */
class SyncEngine(
    private val transport: Transport,
    private val dao: EntryDao,
    private val settings: SettingsStore,
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
) {
    private val mutex = Mutex()
    private val hlc: Hlc = settings.hlcState.let { (p, c) -> Hlc(settings.nodeId, p, c) }

    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state

    /** Current device HLC stamp, advancing the clock. Persisted after use. */
    fun stamp(): String = hlc.now().also { settings.hlcState = hlc.state() }

    /**
     * One push+pull round. Sends all currently-dirty rows (empty = pull-only) and
     * reconciles the response. Serialized so `since` never races between calls.
     */
    suspend fun sync(): SyncState = mutex.withLock {
        if (_state.value is SyncState.Unauthorized) return SyncState.Unauthorized
        _state.value = SyncState.Syncing
        try {
            val snapshot = dao.dirty()
            val pushedHlc = snapshot.associate { it.id to it.hlc }
            val changes = snapshot.map { it.toChange() }
            val resp = transport.sync(
                SyncRequest(since = settings.since, deviceHlc = stamp(), changes = changes),
            )

            hlc.observe(resp.serverHlc)
            // New arrivals append at the bottom of the device-local order; existing
            // rows keep their place (the user's arrangement is never reshuffled).
            var nextLocal = (dao.maxLocalOrder() ?: 0L) + 1024L
            for (e in resp.changes) {
                hlc.observe(e.hlc)
                val current = dao.byId(e.id)
                if (shouldSkip(current, pushedHlc[e.id])) continue
                val localOrder = current?.localOrder ?: nextLocal.also { nextLocal += 1024L }
                dao.upsert(e.toRow(dirty = false, localOrder = localOrder))
            }
            settings.since = resp.newSince
            settings.hlcState = hlc.state()
            _state.value = SyncState.Idle
            SyncState.Idle
        } catch (e: ApiException) {
            if (e.status == 401) {
                _state.value = SyncState.Unauthorized
                SyncState.Unauthorized
            } else {
                SyncState.Error("Sync failed (${e.status})").also { _state.value = it }
            }
        } catch (e: Exception) {
            // Offline / transient: dirty rows stay dirty and retry next round.
            SyncState.Error(e.message ?: "Sync failed").also { _state.value = it }
        }
    }

    private fun EntryRow.toChange(): Change = Change(
        id = id,
        key = key,
        value = if (deleted || value.isEmpty()) null else json.parseToJsonElement(value),
        order = order,
        baseRev = rev,
        hlc = hlc,
        deleted = deleted,
    )

    companion object {
        /**
         * A pulled entry must not clobber a still-dirty local row unless it's the
         * exact version we just pushed (same HLC). Empty [pushedHlc] (a pull) skips
         * every dirty row; a re-edited row (HLC changed mid-flight) also survives.
         */
        fun shouldSkip(current: EntryRow?, pushedHlc: String?): Boolean =
            current != null && current.dirty && current.hlc != pushedHlc
    }
}
