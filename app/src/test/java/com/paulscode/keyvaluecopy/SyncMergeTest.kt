package com.paulscode.keyvaluecopy

import com.paulscode.keyvaluecopy.data.EntryRow
import com.paulscode.keyvaluecopy.sync.SyncEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dirty-row protection that prevents silent edit loss (mirrors the web
 * client's `if (dirty.has(id)) continue`). A pulled entry may only overwrite a
 * dirty local row when it's the exact version we just pushed.
 */
class SyncMergeTest {
    private fun row(dirty: Boolean, hlc: String) = EntryRow(
        id = "a", key = "k", value = "", order = 0, created = 0, rev = 1,
        hlc = hlc, deleted = false, conflict = null, dirty = dirty,
    )

    @Test
    fun clean_row_is_always_applied() {
        assertFalse(SyncEngine.shouldSkip(row(dirty = false, hlc = "1:0:n"), pushedHlc = null))
    }

    @Test
    fun missing_row_is_applied() {
        assertFalse(SyncEngine.shouldSkip(null, pushedHlc = null))
    }

    @Test
    fun dirty_unpushed_row_is_protected_on_pull() {
        // Pull (nothing pushed): a dirty local edit must survive.
        assertTrue(SyncEngine.shouldSkip(row(dirty = true, hlc = "5:0:n"), pushedHlc = null))
    }

    @Test
    fun dirty_row_we_just_pushed_is_adopted() {
        // Echo of exactly what we pushed (same HLC): adopt the server's canonical
        // entry, clearing dirty.
        assertFalse(SyncEngine.shouldSkip(row(dirty = true, hlc = "5:0:n"), pushedHlc = "5:0:n"))
    }

    @Test
    fun row_reedited_mid_flight_is_protected() {
        // We pushed 5:0:n but the user edited again (now 6:0:n) before the echo
        // arrived — keep the newer local edit for the next push.
        assertTrue(SyncEngine.shouldSkip(row(dirty = true, hlc = "6:0:n"), pushedHlc = "5:0:n"))
    }
}
