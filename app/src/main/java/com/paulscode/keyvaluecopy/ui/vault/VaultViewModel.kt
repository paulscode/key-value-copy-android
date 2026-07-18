package com.paulscode.keyvaluecopy.ui.vault

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.paulscode.keyvaluecopy.data.ConflictAction
import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.data.VaultRepository
import com.paulscode.keyvaluecopy.sync.SyncState
import com.paulscode.keyvaluecopy.util.Clipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VaultViewModel(private val repo: VaultRepository) : ViewModel() {

    val entries: StateFlow<List<EntryRow>> =
        repo.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Ids of live entries that share a key with another (duplicate-name hint). */
    val duplicateIds: StateFlow<Set<String>> = repo.duplicateKeyed
        .map { rows -> rows.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val syncState: StateFlow<SyncState> = repo.syncState

    fun add(key: String, value: String) {
        if (key.isBlank()) return
        viewModelScope.launch { repo.add(key.trim(), value) }
    }

    fun edit(id: String, key: String, value: String) {
        viewModelScope.launch { repo.edit(id, key.trim(), value) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repo.delete(id) }
    }

    fun syncNow() = repo.syncNow()

    /** Persist a new local arrangement (local-only, never synced). */
    fun reorder(orderedIds: List<String>) {
        viewModelScope.launch { repo.reorder(orderedIds) }
    }

    fun conflictOf(row: EntryRow): String? = repo.conflictOf(row)

    fun resolveConflict(id: String, action: ConflictAction) {
        viewModelScope.launch { repo.resolveConflict(id, action) }
    }

    /** Decrypt on demand for reveal/copy (never held in the list state). */
    fun reveal(row: EntryRow): String = runCatching { repo.reveal(row) }.getOrDefault("<unreadable>")

    /** Copy the decrypted value, then clear the clipboard after 30s (web parity). */
    fun copy(context: Context, row: EntryRow): Boolean {
        val plain = runCatching { repo.reveal(row) }.getOrNull() ?: return false
        val app = context.applicationContext
        Clipboard.copySensitive(app, plain, label = row.key)
        viewModelScope.launch {
            delay(30_000)
            Clipboard.clearIfMatches(app, plain)
        }
        return true
    }
}
