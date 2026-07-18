package com.paulscode.keyvaluecopy.ui.vault

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.paulscode.keyvaluecopy.data.ConflictAction
import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.sync.SyncState
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val REVEAL_TIMEOUT_MS = 20_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(vm: VaultViewModel, onOpenSettings: () -> Unit) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val duplicateIds by vm.duplicateIds.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EntryRow?>(null) }
    var deleting by remember { mutableStateOf<EntryRow?>(null) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    val searching = searchOpen && query.isNotBlank()

    // Working copy so a drag reorders live; resynced from the store when idle.
    val rows: SnapshotStateList<EntryRow> = remember { mutableStateListOf() }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(entries, dragging) {
        if (!dragging) { rows.clear(); rows.addAll(entries) }
    }
    val shownRows = if (searching) rows.filter { it.key.contains(query, ignoreCase = true) } else rows

    // Poll for others' edits while on-screen (15s, matches the web); pauses in bg.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { delay(15_000); vm.syncNow() }
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        rows.add(to.index, rows.removeAt(from.index))
    }

    fun copyRow(row: EntryRow) {
        val ok = vm.copy(context, row)
        Toast.makeText(
            context,
            if (ok) "Copied — clears in 30s" else "Couldn't decrypt",
            Toast.LENGTH_SHORT,
        ).show()
    }

    @Composable
    fun card(row: EntryRow, handle: (@Composable () -> Unit)?) {
        EntryCard(
            row = row,
            isDuplicate = row.id in duplicateIds,
            conflictOther = entries.firstOrNull { it.id == vm.conflictOf(row) },
            reveal = { vm.reveal(row) },
            onEdit = { editing = row },
            onCopy = { copyRow(row) },
            onDelete = { deleting = row },
            onResolve = { action -> vm.resolveConflict(row.id, action) },
            dragHandle = handle,
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search keys") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("Vault")
                    }
                },
                actions = {
                    if (searchOpen) {
                        IconButton(onClick = { searchOpen = false; query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close search")
                        }
                    } else {
                        Text(syncLabel(sync), style = MaterialTheme.typography.labelSmall)
                        IconButton(onClick = { searchOpen = true }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = vm::syncNow) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Sync now")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { adding = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add entry")
            }
        },
    ) { pad ->
        // While searching, drag-reorder is disabled (a filtered list can't be
        // meaningfully reordered), so we render a plain list without handles.
        if (searching) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                items(shownRows, key = { it.id }) { row -> card(row, handle = null) }
            }
        } else {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                items(rows, key = { it.id }) { row ->
                    ReorderableItem(reorderState, key = row.id) { _ ->
                        card(row, handle = {
                            IconButton(
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = { dragging = true },
                                    onDragStopped = { dragging = false; vm.reorder(rows.map { it.id }) },
                                ),
                                onClick = {},
                            ) { Icon(Icons.Filled.DragHandle, contentDescription = "Reorder") }
                        })
                    }
                }
            }
        }
    }

    if (adding) {
        EntryDialog("Add entry", "", "", { adding = false }, { k, v -> vm.add(k, v); adding = false })
    }
    editing?.let { row ->
        EntryDialog("Edit entry", row.key, vm.reveal(row), { editing = null }) { k, v ->
            vm.edit(row.id, k, v); editing = null
        }
    }
    deleting?.let { row ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete entry?") },
            text = { Text("“${row.key}” will be deleted on this device and every synced device. This can't be undone.") },
            confirmButton = {
                TextButton(
                    onClick = { vm.delete(row.id); deleting = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryCard(
    row: EntryRow,
    isDuplicate: Boolean,
    conflictOther: EntryRow?,
    reveal: () -> String,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onResolve: (ConflictAction) -> Unit,
    dragHandle: (@Composable () -> Unit)?,
) {
    var shown by remember(row.id) { mutableStateOf(false) }
    var plain by remember(row.id) { mutableStateOf("") }

    // Auto-hide a revealed value after a timeout (defense against shoulder-surf).
    LaunchedEffect(shown, row.id) {
        if (shown) { delay(REVEAL_TIMEOUT_MS); shown = false; plain = "" }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dragHandle?.invoke()
                Column(
                    modifier = Modifier.weight(1f).clickable(onClick = onEdit)
                        .padding(start = if (dragHandle == null) 12.dp else 0.dp, top = 12.dp, bottom = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.key, style = MaterialTheme.typography.titleMedium)
                        if (row.conflict != null) {
                            Badge("conflict", MaterialTheme.colorScheme.error)
                        } else if (isDuplicate) {
                            Badge("duplicate name", MaterialTheme.colorScheme.tertiary)
                        }
                    }
                    Text(
                        if (shown) plain else "••••••••",
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { if (!shown) plain = reveal(); shown = !shown }) {
                    Icon(
                        if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (shown) "Hide" else "Reveal",
                    )
                }
                IconButton(onClick = onCopy) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy value")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
            }
            if (row.conflict != null) {
                ConflictBar(otherKey = conflictOther?.key, onResolve = onResolve)
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(
        "  $text",
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConflictBar(otherKey: String?, onResolve: (ConflictAction) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (otherKey != null) {
            Text(
                "A different version of “$otherKey” was kept — which do you want?",
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onResolve(ConflictAction.KeepThis) }) { Text("Keep this") }
                OutlinedButton(onClick = { onResolve(ConflictAction.KeepOther) }) { Text("Keep other") }
                OutlinedButton(onClick = { onResolve(ConflictAction.KeepBoth) }) { Text("Keep both") }
            }
        } else {
            Text(
                "Flagged after a sync conflict. Review the value, then dismiss.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { onResolve(ConflictAction.Dismiss) }) { Text("Dismiss") }
        }
    }
}

@Composable
private fun EntryDialog(
    title: String,
    initialKey: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var key by remember { mutableStateOf(initialKey) }
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(key, { key = it }, label = { Text("Key") }, singleLine = true)
                OutlinedTextField(value, { value = it }, label = { Text("Value") })
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(key, value) }, enabled = key.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun syncLabel(s: SyncState): String = when (s) {
    is SyncState.Idle -> "Synced"
    is SyncState.Syncing -> "Syncing…"
    is SyncState.Unauthorized -> "Revoked"
    is SyncState.Error -> "Offline"
}
