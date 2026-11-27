package com.klearly.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A product the user marked as a favorite, stored on the device only.
 *
 * No foreign key to `products`: refreshes delete and re-insert built-in rows,
 * which would cascade-delete (or block on) the favorites. A favorite whose
 * product is not stored is simply not listed, and shows again if it returns.
 */
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey
    @ColumnInfo(name = "product_id")
    val productId: String,
    /** Epoch millis of when the product was marked. Not used for sorting yet. */
    @ColumnInfo(name = "favorited_at")
    val favoritedAt: Long,
)
