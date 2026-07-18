package com.paulscode.keyvaluecopy.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [EntryRow::class, MetaRow::class],
    version = 1,
    exportSchema = false,
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao
}
