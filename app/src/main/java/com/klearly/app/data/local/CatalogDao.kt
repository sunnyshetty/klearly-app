package com.klearly.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {

    /**
     * Favorites first, then the rest. Inside each group: built-in products in
     * API order (`position`), then user products, then by `id`. Room observes
     * both `products` and `favorites`, so a toggle emits again.
     */
    @Query(
        """
        SELECT products.*, (favorites.product_id IS NOT NULL) AS is_favorite
        FROM products
        LEFT JOIN favorites ON favorites.product_id = products.id
        ORDER BY is_favorite DESC,
                 CASE products.source WHEN 'BUILT_IN' THEN 0 ELSE 1 END,
                 products.position, products.id
        """,
    )
    fun observeProducts(): Flow<List<ProductWithFavorite>>

    @Query("SELECT last_refreshed_at FROM catalog_sync WHERE id = ${CatalogSyncEntity.ID}")
    fun observeLastRefreshedAt(): Flow<Long?>

    @Query("SELECT last_refreshed_at FROM catalog_sync WHERE id = ${CatalogSyncEntity.ID}")
    suspend fun getLastRefreshedAt(): Long?

    @Query("SELECT COUNT(*) FROM products WHERE source = :source")
    suspend fun countBySource(source: ProductSource): Int

    /**
     * Lowest `position` among rows of [source], or `null` when there are none.
     * Used to place a newly created row before every existing one of the same
     * source, without disturbing `BUILT_IN` order or favorites.
     */
    @Query("SELECT MIN(position) FROM products WHERE source = :source")
    suspend fun getMinPosition(source: ProductSource): Int?

    /**
     * A one-shot read by primary key, used only by the update path to carry
     * forward a row's existing `position` and `source` before an `@Upsert`
     * replaces the whole row.
     */
    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun getProductEntity(id: String): ProductEntity?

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

    /**
     * Flips the favorite mark of [productId], recording [favoritedAt] (epoch
     * millis) when it is set. Transactions run one at a time, so two quick
     * calls give two real toggles.
     */
    @Transaction
    suspend fun toggleFavorite(productId: String, favoritedAt: Long) {
        if (isFavorite(productId)) {
            deleteFavorite(productId)
        } else {
            insertFavorite(FavoriteEntity(productId = productId, favoritedAt = favoritedAt))
        }
    }

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE product_id = :productId)")
    suspend fun isFavorite(productId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE product_id = :productId")
    suspend fun deleteFavorite(productId: String)

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteProductById(id: String)

    /**
     * Deletes [productId]'s row and, if it was a favorite, its favorites row
     * too, in one transaction, so a deleted product never leaves an orphan
     * favorite behind.
     */
    @Transaction
    suspend fun deleteProductAndFavorite(productId: String) {
        deleteProductById(productId)
        deleteFavorite(productId)
    }
}
