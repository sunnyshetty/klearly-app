package com.klearly.app.data.repository

import com.klearly.app.data.local.CatalogDao
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.mapper.toDomain
import com.klearly.app.data.mapper.toEntity
import com.klearly.app.data.remote.ProductApi
import com.klearly.app.data.remote.dto.CreateProductRequest
import com.klearly.app.data.remote.safeApiCall
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import com.klearly.app.domain.repository.ProductRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * Room is the source of truth. The API is called only by [refresh], or by
 * [refreshIfStale] when nothing is stored or the last refresh is [maxAge] old.
 */
class OfflineFirstProductRepository(
    private val api: ProductApi,
    private val dao: CatalogDao,
    private val clock: Clock,
    private val maxAge: Duration = 24.hours,
) : ProductRepository {

    override fun observeProducts(): Flow<List<Product>> =
        dao.observeProducts().map { rows -> rows.map { it.toDomain() } }

    override fun observeLastUpdated(): Flow<Instant?> =
        dao.observeLastRefreshedAt().map { millis -> millis?.let(Instant::fromEpochMilliseconds) }

    override suspend fun refresh(): DataResult<Unit> =
        when (val result = safeApiCall { api.getProducts() }) {
            is DataResult.Success -> {
                val entities = result.value.mapIndexed { position, dto -> dto.toEntity(position) }
                dao.replaceBuiltIn(entities, refreshedAt = clock.now().toEpochMilliseconds())
                DataResult.Success(Unit)
            }
            // Room, including the timestamp, is left untouched.
            is DataResult.Failure -> result
        }

    /** Local only: no request, no `safeApiCall`. */
    override suspend fun toggleFavorite(productId: String) {
        dao.toggleFavorite(productId, favoritedAt = clock.now().toEpochMilliseconds())
    }

    override suspend fun refreshIfStale(): DataResult<Unit> =
        if (isStale()) refresh() else DataResult.Success(Unit)

    override suspend fun createProduct(name: String, price: BigDecimal): DataResult<Product> {
        val request = CreateProductRequest(
            name = name,
            data = buildJsonObject {
                put("price", JsonPrimitive(price.toPlainString()))
            },
        )
        return when (val result = safeApiCall { api.createProduct(request) }) {
            is DataResult.Success -> {
                val dto = result.value
                // Sorts to the front of the USER group (AC-7): one less than the
                // lowest USER position so far, leaving BUILT_IN order and favorites alone.
                val position = (dao.getMinPosition(ProductSource.USER) ?: 0) - 1
                val entity = dto.toEntity(position = position, source = ProductSource.USER)
                dao.upsertProducts(listOf(entity))
                DataResult.Success(entity.toDomain())
            }
            is DataResult.Failure -> result
        }
    }

    override suspend fun getProduct(productId: String): Product? =
        observeProducts().map { products -> products.find { it.id == productId } }.first()

    override suspend fun updateProduct(
        productId: String,
        name: String,
        price: BigDecimal,
    ): DataResult<Product> {
        val request = CreateProductRequest(
            name = name,
            data = buildJsonObject {
                put("price", JsonPrimitive(price.toPlainString()))
            },
        )
        return when (val result = safeApiCall { api.updateProduct(productId, request) }) {
            is DataResult.Success -> {
                val dto = result.value
                // Carries forward the row's existing position/source: an @Upsert
                // replaces the whole row. This cannot be null in the normal flow,
                // since the ViewModel already confirmed the product exists before
                // enabling Save; the fallback only guards against that invariant
                // breaking.
                val existing = dao.getProductEntity(productId)
                val entity = dto.toEntity(
                    position = existing?.position ?: 0,
                    source = existing?.source ?: ProductSource.BUILT_IN,
                )
                dao.upsertProducts(listOf(entity))
                DataResult.Success(entity.toDomain())
            }
            is DataResult.Failure -> result
        }
    }

    override suspend fun deleteProduct(productId: String): DataResult<Unit> =
        when (val result = safeApiCall { api.deleteProduct(productId) }) {
            is DataResult.Success -> {
                dao.deleteProductAndFavorite(productId)
                DataResult.Success(Unit)
            }
            // Room is left untouched, same pattern as refresh/updateProduct.
            is DataResult.Failure -> result
        }

    private suspend fun isStale(): Boolean {
        if (dao.countBySource(ProductSource.BUILT_IN) == 0) return true
        val lastRefreshedAt = dao.getLastRefreshedAt() ?: return true
        return clock.now() - Instant.fromEpochMilliseconds(lastRefreshedAt) >= maxAge
    }
}
