package com.klearly.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    /** Normalized decimal string, for example `"389.99"`, or `null` when there is no price. */
    @ColumnInfo(name = "price")
    val price: String?,
    /** The raw `data` object as JSON, or `null` when the API sent `data: null`. */
    @ColumnInfo(name = "data_json")
    val dataJson: String?,
    @ColumnInfo(name = "source")
    val source: ProductSource,
    /** Index in the last API response, used to keep the API's order. */
    @ColumnInfo(name = "position")
    val position: Int,
)
