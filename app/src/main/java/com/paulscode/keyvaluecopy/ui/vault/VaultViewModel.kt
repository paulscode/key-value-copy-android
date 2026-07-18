package com.paulscode.keyvaluecopy.ui.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.data.VaultRepository
import com.paulscode.keyvaluecopy.sync.SyncState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VaultViewModel(private val repo: VaultRepository) : ViewModel() {

    val entries: StateFlow<List<EntryRow>> =
        repo.entries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    /** Decrypt on demand for reveal/copy (never held in the list state). */
    fun reveal(row: EntryRow): String = runCatching { repo.reveal(row) }.getOrDefault("<unreadable>")
}
