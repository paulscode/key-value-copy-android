package com.paulscode.keyvaluecopy.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries WHERE deleted = 0 ORDER BY sort_order ASC")
    fun liveEntries(): Flow<List<EntryRow>>

    @Query("SELECT * FROM entries WHERE dirty = 1")
    suspend fun dirty(): List<EntryRow>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun byId(id: String): EntryRow?

    @Query("SELECT MAX(sort_order) FROM entries")
    suspend fun maxOrder(): Long?

    /** Live entries flagged with a duplicate key (two live rows share a key). */
    @Query(
        "SELECT * FROM entries WHERE deleted = 0 AND `key` IN " +
            "(SELECT `key` FROM entries WHERE deleted = 0 GROUP BY `key` HAVING COUNT(*) > 1)"
    )
    fun duplicateKeyed(): Flow<List<EntryRow>>

    @Upsert
    suspend fun upsertAll(entries: List<EntryRow>)

    @Upsert
    suspend fun upsert(entry: EntryRow)

    @Query("SELECT v FROM meta WHERE k = :k")
    suspend fun meta(k: String): String?

    @Upsert
    suspend fun putMeta(m: MetaRow)
}
