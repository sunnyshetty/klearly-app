package com.klearly.app.data.repository

import com.klearly.app.data.local.CatalogDao
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.mapper.toDomain
import com.klearly.app.data.mapper.toEntity
import com.klearly.app.data.remote.ProductApi
import com.klearly.app.data.remote.safeApiCall
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.model.Product
import com.klearly.app.domain.repository.ProductRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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

    private suspend fun isStale(): Boolean {
        if (dao.countBySource(ProductSource.BUILT_IN) == 0) return true
        val lastRefreshedAt = dao.getLastRefreshedAt() ?: return true
        return clock.now() - Instant.fromEpochMilliseconds(lastRefreshedAt) >= maxAge
    }
}
