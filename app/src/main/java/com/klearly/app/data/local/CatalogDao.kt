package com.klearly.app.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {

    /** Built-in products first, each group in API order (`position`), then by `id`. */
    @Query(
        """
        SELECT * FROM products
        ORDER BY CASE source WHEN 'BUILT_IN' THEN 0 ELSE 1 END, position, id
        """,
    )
    fun observeProducts(): Flow<List<ProductEntity>>

    @Query("SELECT last_refreshed_at FROM catalog_sync WHERE id = ${CatalogSyncEntity.ID}")
    fun observeLastRefreshedAt(): Flow<Long?>

    @Query("SELECT last_refreshed_at FROM catalog_sync WHERE id = ${CatalogSyncEntity.ID}")
    suspend fun getLastRefreshedAt(): Long?

    @Query("SELECT COUNT(*) FROM products WHERE source = :source")
    suspend fun countBySource(source: ProductSource): Int

    /**
     * Replaces every `BUILT_IN` row with [products] and records [refreshedAt]
     * (epoch millis), in one transaction. `USER` rows are not touched.
     */
    @Transaction
    suspend fun replaceBuiltIn(products: List<ProductEntity>, refreshedAt: Long) {
        deleteBySource(ProductSource.BUILT_IN)
        upsertProducts(products)
        upsertSync(CatalogSyncEntity(lastRefreshedAt = refreshedAt))
    }

    @Query("DELETE FROM products WHERE source = :source")
    suspend fun deleteBySource(source: ProductSource)

    @Upsert
    suspend fun upsertProducts(products: List<ProductEntity>)

    @Upsert
    suspend fun upsertSync(sync: CatalogSyncEntity)
}
