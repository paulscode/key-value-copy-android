package com.paulscode.keyvaluecopy.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local mirror of a server Entry (API.md §4.4). `value` is the JSON `{iv,ct}`
 * ciphertext blob, stored opaque. `rev` is the last SERVER-confirmed revision;
 * `dirty` marks an un-pushed local change (a dirty row IS the pending change).
 */
@Entity(tableName = "entries")
data class EntryRow(
    @PrimaryKey val id: String,
    val key: String,
    val value: String,
    @ColumnInfo(name = "sort_order") val order: Long,
    val created: Long,
    val rev: Int,
    val hlc: String,
    val deleted: Boolean,
    val conflict: String?,
    val dirty: Boolean = false,
    // Device-local display order, independent of the server's `order`. Sync never
    // writes this, so a user's arrangement survives pulls and isn't pushed.
    @ColumnInfo(name = "local_order") val localOrder: Long = 0,
)

/** Key/value scratch: since cursor, server_id, device node id, endpoints, … */
@Entity(tableName = "meta")
data class MetaRow(
    @PrimaryKey val k: String,
    val v: String,
)
