package com.klearly.app.presentation.productlist

import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import com.klearly.app.domain.repository.ProductRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.math.BigDecimal
import kotlin.time.Instant

/**
 * In-memory [ProductRepository] for ViewModel tests. Counts calls and returns
 * the configured results. Set [refreshGate] or [refreshIfStaleGate] to keep
 * `refresh()` or `refreshIfStale()` running until the test completes it.
 * `toggleFavorite()` flips the product in [products] and lists favorites first,
 * each group in catalog order (the order of the constructor `products`, or of
 * the last applied [productsAfterRefresh]), like the real repository. So an
 * unmarked product goes back to its catalog place.
 */
class FakeProductRepository(
    products: List<Product> = emptyList(),
    lastUpdated: Instant? = null,
) : ProductRepository {

    val products = MutableStateFlow(products)
    val lastUpdated = MutableStateFlow(lastUpdated)

    /** Product ids in catalog order, used to sort inside each favorites group. */
    private var catalogOrder: List<String> = products.map { it.id }

    var refreshResult: DataResult<Unit> = DataResult.Success(Unit)
    var refreshIfStaleResult: DataResult<Unit> = DataResult.Success(Unit)
    var createProductResult: DataResult<Product> = DataResult.Failure(com.klearly.app.domain.error.ProductError.Unknown)
    
    var refreshGate: CompletableDeferred<DataResult<Unit>>? = null
    var refreshIfStaleGate: CompletableDeferred<DataResult<Unit>>? = null
    var createProductGate: CompletableDeferred<DataResult<Product>>? = null

    /** Stored data a successful `refresh()` writes, like the real repository. */
    var productsAfterRefresh: List<Product>? = null

    var refreshCalls = 0
        private set
    var refreshIfStaleCalls = 0
        private set
    var toggleFavoriteCalls = 0
        private set
    var createProductCalls = 0
        private set

    override fun observeProducts(): Flow<List<Product>> = products

    override fun observeLastUpdated(): Flow<Instant?> = lastUpdated

    override suspend fun refresh(): DataResult<Unit> {
        refreshCalls++
        val result = refreshGate?.await() ?: refreshResult
        if (result is DataResult.Success) {
            productsAfterRefresh?.let {
                products.value = it
                catalogOrder = it.map { product -> product.id }
            }
        }
        return result
    }

    override suspend fun refreshIfStale(): DataResult<Unit> {
        refreshIfStaleCalls++
        return refreshIfStaleGate?.await() ?: refreshIfStaleResult
    }

    override suspend fun toggleFavorite(productId: String) {
        toggleFavoriteCalls++
        products.value = products.value
            .map { if (it.id == productId) it.copy(isFavorite = !it.isFavorite) else it }
            .sortedWith(compareByDescending<Product> { it.isFavorite }.thenBy { catalogOrder.indexOf(it.id) })
    }

    override suspend fun createProduct(name: String, price: BigDecimal): DataResult<Product> {
        createProductCalls++
        val result = createProductGate?.await() ?: createProductResult
        if (result is DataResult.Success) {
            val newProduct = result.value
            products.value = products.value + newProduct
            catalogOrder = catalogOrder + newProduct.id
        }
        return result
    }
}
