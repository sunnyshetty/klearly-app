package com.klearly.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded

/** A `products` row joined with whether it has a `favorites` row. A query result, not an entity. */
data class ProductWithFavorite(
    @Embedded
    val product: ProductEntity,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean,
)
