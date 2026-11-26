package com.klearly.app.presentation.productlist

import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import com.klearly.app.domain.repository.ProductRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Instant

/**
 * In-memory [ProductRepository] for ViewModel tests. Counts calls and returns
 * the configured results. Set [refreshGate] or [refreshIfStaleGate] to keep
 * `refresh()` or `refreshIfStale()` running until the test completes it.
 */
class FakeProductRepository(
    products: List<Product> = emptyList(),
    lastUpdated: Instant? = null,
) : ProductRepository {

    val products = MutableStateFlow(products)
    val lastUpdated = MutableStateFlow(lastUpdated)

    var refreshResult: DataResult<Unit> = DataResult.Success(Unit)
    var refreshIfStaleResult: DataResult<Unit> = DataResult.Success(Unit)
    var refreshGate: CompletableDeferred<DataResult<Unit>>? = null
    var refreshIfStaleGate: CompletableDeferred<DataResult<Unit>>? = null

    /** Stored data a successful `refresh()` writes, like the real repository. */
    var productsAfterRefresh: List<Product>? = null

    var refreshCalls = 0
        private set
    var refreshIfStaleCalls = 0
        private set

    override fun observeProducts(): Flow<List<Product>> = products

    override fun observeLastUpdated(): Flow<Instant?> = lastUpdated

    override suspend fun refresh(): DataResult<Unit> {
        refreshCalls++
        val result = refreshGate?.await() ?: refreshResult
        if (result is DataResult.Success) {
            productsAfterRefresh?.let { products.value = it }
        }
        return result
    }

    override suspend fun refreshIfStale(): DataResult<Unit> {
        refreshIfStaleCalls++
        return refreshIfStaleGate?.await() ?: refreshIfStaleResult
    }
}
