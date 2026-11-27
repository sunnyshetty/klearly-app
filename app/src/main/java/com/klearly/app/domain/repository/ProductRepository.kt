package com.klearly.app.domain.repository

import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import kotlin.time.Instant

interface ProductRepository {
    /** The stored catalog. Emits again whenever Room changes. */
    fun observeProducts(): Flow<List<Product>>

    /** When the catalog was last refreshed successfully, or `null` if never. */
    fun observeLastUpdated(): Flow<Instant?>

    /** Always calls the API and replaces the stored built-in products on success. */
    suspend fun refresh(): DataResult<Unit>

    /** Calls the API only when the stored catalog is empty or stale. */
    suspend fun refreshIfStale(): DataResult<Unit>

    /**
     * Flips the on-device favorite mark of [productId]. Local only: never
     * calls the API, so it has no [DataResult]. The new state arrives through
     * [observeProducts], with favorites listed first.
     */
    suspend fun toggleFavorite(productId: String)

    /** Creates a new product and stores it locally as a user item. */
    suspend fun createProduct(name: String, price: BigDecimal): DataResult<Product>

    /**
     * A one-shot read for pre-fill, from the stored catalog only. Never calls
     * the network, so it has no [DataResult] (see the `observeProducts()`
     * precedent of plain reads).
     */
    suspend fun getProduct(productId: String): Product?

    /** Replaces [productId] with [name]/[price] and stores the result locally. */
    suspend fun updateProduct(productId: String, name: String, price: BigDecimal): DataResult<Product>

    /**
     * Deletes [productId] and, on success, removes its row and any favorite
     * mark from Room in one transaction. Room is left untouched on failure.
     */
    suspend fun deleteProduct(productId: String): DataResult<Unit>
}
