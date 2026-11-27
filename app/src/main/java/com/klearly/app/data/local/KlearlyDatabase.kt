package com.klearly.app.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Version 2: version 1 plus the `favorites` table, added by an auto migration
 * from 1 to 2 that only creates that table. Any schema change needs a version
 * bump and a tested migration; never a destructive fallback, which would wipe
 * user-created products and favorites.
 */
@Database(
    entities = [ProductEntity::class, CatalogSyncEntity::class, FavoriteEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class KlearlyDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
}
