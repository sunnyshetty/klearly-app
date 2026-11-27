package com.klearly.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CatalogDaoTest {

    private lateinit var db: KlearlyDatabase
    private lateinit var dao: CatalogDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KlearlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.catalogDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun entity(
        id: String,
        position: Int,
        source: ProductSource = ProductSource.BUILT_IN,
        name: String = "Product $id",
    ) = ProductEntity(
        id = id,
        name = name,
        price = null,
        dataJson = null,
        source = source,
        position = position,
    )

    private suspend fun rows(): List<ProductWithFavorite> {
        var result: List<ProductWithFavorite> = emptyList()
        dao.observeProducts().test {
            result = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        return result
    }

    private suspend fun products(): List<ProductEntity> = rows().map { it.product }

    private suspend fun favoriteIds(): List<String> = rows().filter { it.isFavorite }.map { it.product.id }

    @Test
    fun `empty database has no products and no timestamp`() = runTest {
        assertEquals(emptyList<ProductEntity>(), products())
        assertNull(dao.getLastRefreshedAt())
        assertEquals(0, dao.countBySource(ProductSource.BUILT_IN))
        dao.observeLastRefreshedAt().test {
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // AC-1: the list keeps the API's order, by position rather than id or insert order.
    @Test
    fun `products are ordered by position`() = runTest {
        dao.replaceBuiltIn(
            listOf(entity("10", position = 2), entity("2", position = 0), entity("7", position = 1)),
            refreshedAt = 1_000L,
        )

        assertEquals(listOf("2", "7", "10"), products().map { it.id })
    }

    @Test
    fun `built-in products come before user products, ties broken by id`() = runTest {
        dao.upsertProducts(
            listOf(
                entity("u2", position = 0, source = ProductSource.USER),
                entity("u1", position = 0, source = ProductSource.USER),
            ),
        )
        dao.replaceBuiltIn(listOf(entity("b2", position = 1), entity("b1", position = 0)), refreshedAt = 1L)

        assertEquals(listOf("b1", "b2", "u1", "u2"), products().map { it.id })
    }

    // AC-10: a refresh replaces built-in rows and keeps user-created ones.
    @Test
    fun `replaceBuiltIn replaces built-in rows and keeps user rows`() = runTest {
        val user = entity("user-1", position = 0, source = ProductSource.USER, name = "Mine")
        dao.upsertProducts(listOf(user))
        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1), entity("3", 2)), refreshedAt = 1_000L)

        dao.replaceBuiltIn(
            listOf(entity("2", 0, name = "Renamed"), entity("4", 1)),
            refreshedAt = 2_000L,
        )

        val stored = products()
        assertEquals(listOf("2", "4", "user-1"), stored.map { it.id })
        assertEquals("Renamed", stored.first { it.id == "2" }.name)
        assertEquals(user, stored.first { it.id == "user-1" })
        assertEquals(2, dao.countBySource(ProductSource.BUILT_IN))
        assertEquals(1, dao.countBySource(ProductSource.USER))
    }

    @Test
    fun `replaceBuiltIn with an empty list removes built-in rows only`() = runTest {
        dao.upsertProducts(listOf(entity("user-1", 0, source = ProductSource.USER)))
        dao.replaceBuiltIn(listOf(entity("1", 0)), refreshedAt = 1L)

        dao.replaceBuiltIn(emptyList(), refreshedAt = 2L)

        assertEquals(listOf("user-1"), products().map { it.id })
        assertEquals(2L, dao.getLastRefreshedAt())
    }

    // AC-3, AC-4: the refresh time is written together with the rows.
    @Test
    fun `replaceBuiltIn writes the timestamp with the rows`() = runTest {
        dao.replaceBuiltIn(listOf(entity("1", 0)), refreshedAt = 1_000L)

        assertEquals(1_000L, dao.getLastRefreshedAt())
        assertEquals(listOf("1"), products().map { it.id })

        dao.replaceBuiltIn(listOf(entity("1", 0)), refreshedAt = 5_000L)

        assertEquals(5_000L, dao.getLastRefreshedAt())
    }

    @Test
    fun `observeLastRefreshedAt emits each new refresh time`() = runTest {
        dao.observeLastRefreshedAt().test {
            assertNull(awaitItem())

            dao.replaceBuiltIn(listOf(entity("1", 0)), refreshedAt = 1_000L)
            assertEquals(1_000L, awaitItem())

            dao.replaceBuiltIn(listOf(entity("1", 0)), refreshedAt = 2_000L)
            assertEquals(2_000L, awaitItem())

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `observeProducts emits the replaced catalog`() = runTest {
        dao.observeProducts().test {
            assertEquals(emptyList<ProductWithFavorite>(), awaitItem())

            dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1)), refreshedAt = 1L)
            assertEquals(listOf("1", "2"), awaitItem().map { it.product.id })

            cancelAndIgnoreRemainingEvents()
        }
    }

    // Favorites (docs/features/favorites.md)

    // AC-2, AC-3, AC-11: each call is a real toggle.
    @Test
    fun `toggleFavorite once marks the product and twice clears it`() = runTest {
        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1)), refreshedAt = 1L)
        assertEquals(emptyList<String>(), favoriteIds())

        dao.toggleFavorite("2", favoritedAt = 10L)
        assertTrue(dao.isFavorite("2"))
        assertEquals(listOf("2"), favoriteIds())

        dao.toggleFavorite("2", favoritedAt = 20L)
        assertFalse(dao.isFavorite("2"))
        assertEquals(emptyList<String>(), favoriteIds())
        assertEquals(listOf("1", "2"), products().map { it.id })
    }

    // AC-4, AC-10: favorites first; each group keeps BUILT_IN, USER, position, id.
    @Test
    fun `favorites come first and each group keeps the catalog order`() = runTest {
        dao.upsertProducts(
            listOf(
                entity("u2", position = 0, source = ProductSource.USER),
                entity("u1", position = 0, source = ProductSource.USER),
                entity("u3", position = 1, source = ProductSource.USER),
            ),
        )
        dao.replaceBuiltIn(
            listOf(entity("b1", 0), entity("b2", 1), entity("b3", 2), entity("b4", 3)),
            refreshedAt = 1L,
        )

        dao.toggleFavorite("u2", favoritedAt = 1L)
        dao.toggleFavorite("b3", favoritedAt = 2L)
        dao.toggleFavorite("b1", favoritedAt = 3L)

        val rows = rows()
        assertEquals(
            listOf("b1", "b3", "u2", "b2", "b4", "u1", "u3"),
            rows.map { it.product.id },
        )
        assertEquals(listOf(true, true, true, false, false, false, false), rows.map { it.isFavorite })
    }

    // AC-6, AC-9: refreshes never touch favorites; a missing favorite comes back with its product.
    @Test
    fun `replaceBuiltIn keeps favorites and a returning product is a favorite again`() = runTest {
        dao.upsertProducts(listOf(entity("u1", 0, source = ProductSource.USER)))
        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1), entity("3", 2)), refreshedAt = 1L)
        dao.toggleFavorite("2", favoritedAt = 1L)
        dao.toggleFavorite("3", favoritedAt = 1L)
        dao.toggleFavorite("u1", favoritedAt = 1L)

        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1)), refreshedAt = 2L)

        assertEquals(listOf("2", "u1", "1"), products().map { it.id })
        assertEquals(listOf("2", "u1"), favoriteIds())
        assertTrue(dao.isFavorite("3"))

        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1), entity("3", 2)), refreshedAt = 3L)

        assertEquals(listOf("2", "3", "u1", "1"), products().map { it.id })
        assertEquals(listOf("2", "3", "u1"), favoriteIds())
    }

    // AC-2: the list updates after a toggle without a refresh.
    @Test
    fun `observeProducts emits again after a toggle`() = runTest {
        dao.replaceBuiltIn(listOf(entity("1", 0), entity("2", 1)), refreshedAt = 1L)

        dao.observeProducts().test {
            assertEquals(listOf("1" to false, "2" to false), awaitItem().map { it.product.id to it.isFavorite })

            dao.toggleFavorite("2", favoritedAt = 1L)
            assertEquals(listOf("2" to true, "1" to false), awaitItem().map { it.product.id to it.isFavorite })

            dao.toggleFavorite("2", favoritedAt = 2L)
            assertEquals(listOf("1" to false, "2" to false), awaitItem().map { it.product.id to it.isFavorite })

            cancelAndIgnoreRemainingEvents()
        }
    }
}
