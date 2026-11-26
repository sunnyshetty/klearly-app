package com.klearly.app.domain.repository

import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import kotlinx.coroutines.flow.Flow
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
}
