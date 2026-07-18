package com.paulscode.keyvaluecopy.data

import com.paulscode.keyvaluecopy.net.Entry

/**
 * Map a server [Entry] to a Room [EntryRow]. The encrypted value blob and the
 * conflict object are stored as their raw JSON text — opaque to the data layer;
 * only the crypto/UI layers interpret them.
 *
 * [localOrder] is supplied by the caller because it's device-local: preserve the
 * existing row's value on update, and append new arrivals at the bottom (never
 * derived from the server's `order`, which the user's local arrangement ignores).
 */
fun Entry.toRow(dirty: Boolean = false, localOrder: Long): EntryRow = EntryRow(
    id = id,
    key = key,
    value = value?.toString() ?: "",
    order = order,
    created = created,
    rev = rev,
    hlc = hlc,
    deleted = deleted,
    conflict = conflict?.toString(),
    dirty = dirty,
    localOrder = localOrder,
)
