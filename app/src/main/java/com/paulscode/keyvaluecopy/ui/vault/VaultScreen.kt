package com.paulscode.keyvaluecopy.ui.vault

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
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
import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.sync.SyncState
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(vm: VaultViewModel) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<EntryRow?>(null) }
    var deleting by remember { mutableStateOf<EntryRow?>(null) }

    // Working copy so a drag reorders live; resynced from the store when not
    // dragging (so pulled edits still land without fighting the gesture).
    val rows: SnapshotStateList<EntryRow> = remember { mutableStateListOf() }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(entries, dragging) {
        if (!dragging) {
            rows.clear()
            rows.addAll(entries)
        }
    }

    // Poll for others' edits while on-screen (matches the web UI's 15s cadence);
    // pauses when the app is backgrounded.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(15_000)
                vm.syncNow()
            }
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyListState) { from, to ->
        rows.add(to.index, rows.removeAt(from.index))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vault") },
                actions = {
                    Text(syncLabel(sync), style = MaterialTheme.typography.labelSmall)
                    IconButton(onClick = vm::syncNow) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Sync now")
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
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            items(rows, key = { it.id }) { row ->
                ReorderableItem(reorderState, key = row.id) { _ ->
                    EntryCard(
                        row = row,
                        reveal = { vm.reveal(row) },
                        onEdit = { editing = row },
                        onCopy = {
                            val ok = vm.copy(context, row)
                            Toast.makeText(
                                context,
                                if (ok) "Copied — clears in 30s" else "Couldn't decrypt",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        onDelete = { deleting = row },
                        dragHandle = {
                            IconButton(
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = { dragging = true },
                                    onDragStopped = {
                                        dragging = false
                                        vm.reorder(rows.map { it.id })
                                    },
                                ),
                                onClick = {},
                            ) {
                                Icon(Icons.Filled.DragHandle, contentDescription = "Reorder")
                            }
                        },
                    )
                }
            }
        }
    }

    if (adding) {
        EntryDialog(
            title = "Add entry",
            initialKey = "",
            initialValue = "",
            onDismiss = { adding = false },
            onConfirm = { k, v -> vm.add(k, v); adding = false },
        )
    }
    editing?.let { row ->
        EntryDialog(
            title = "Edit entry",
            initialKey = row.key,
            initialValue = vm.reveal(row),
            onDismiss = { editing = null },
            onConfirm = { k, v -> vm.edit(row.id, k, v); editing = null },
        )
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

@Composable
private fun EntryCard(
    row: EntryRow,
    reveal: () -> String,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    dragHandle: @Composable () -> Unit,
) {
    var shown by remember(row.id) { mutableStateOf(false) }
    var plain by remember(row.id) { mutableStateOf("") }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            dragHandle()
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onEdit).padding(vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.key, style = MaterialTheme.typography.titleMedium)
                    if (row.conflict != null) {
                        Text(
                            "  ⚠ conflict",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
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
            IconButton(onClick = {
                if (!shown) plain = reveal()
                shown = !shown
            }) {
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
