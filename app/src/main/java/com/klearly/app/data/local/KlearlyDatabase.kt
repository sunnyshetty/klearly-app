package com.klearly.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Version 1. Any schema change needs a version bump and a tested migration;
 * never a destructive fallback, which would wipe user-created products.
 */
@Database(
    entities = [ProductEntity::class, CatalogSyncEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class KlearlyDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
}
