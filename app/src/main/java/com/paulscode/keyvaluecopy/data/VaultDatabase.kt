package com.paulscode.keyvaluecopy.data

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [EntryRow::class, MetaRow::class],
    version = 2,
    exportSchema = false,
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao

    companion object {
        /** Add device-local display order, seeded from the existing server order. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN local_order INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE entries SET local_order = sort_order")
            }
        }
    }
}
