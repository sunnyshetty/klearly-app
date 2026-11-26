package com.klearly.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Single row (`id` = [ID]) holding when the built-in catalog was last refreshed. */
@Entity(tableName = "catalog_sync")
data class CatalogSyncEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: Int = ID,
    /** Epoch millis of the last successful refresh. */
    @ColumnInfo(name = "last_refreshed_at")
    val lastRefreshedAt: Long,
) {
    companion object {
        const val ID = 0
    }
}
