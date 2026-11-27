package com.klearly.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.klearly.app.data.local.CatalogDao
import com.klearly.app.data.local.KlearlyDatabase
import com.klearly.app.data.local.ProductEntity
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.remote.ProductApi
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import com.klearly.app.domain.model.Product
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * `objects_list.json` is a recorded API response. Every other response here
 * (429, 500, disconnect) is synthetic (built in the test, never recorded).
 */
@RunWith(RobolectricTestRunner::class)
class OfflineFirstProductRepositoryTest {

    private class FixedClock(var now: Instant) : Clock {
        override fun now(): Instant = now
        fun advanceBy(duration: Duration) {
            now += duration
        }
    }

    private val server = MockWebServer()
    private val clock = FixedClock(Instant.fromEpochMilliseconds(1_700_000_000_000L))

    private lateinit var client: OkHttpClient
    private lateinit var api: ProductApi
    private lateinit var db: KlearlyDatabase
    private lateinit var dao: CatalogDao
    private lateinit var repository: OfflineFirstProductRepository

    @Before
    fun setUp() {
        server.start()
        // Built like the production ProductApi: same Json config, converter and client options.
        val json = Json { ignoreUnknownKeys = true }
        client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ProductApi::class.java)

        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, KlearlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.catalogDao()
        repository = OfflineFirstProductRepository(api, dao, clock)
    }

    @After
    fun tearDown() {
        db.close()
        server.close()
    }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("fixtures/$name")) { "missing fixture $name" }
            .readText()

    private fun enqueueJson(code: Int, body: String) {
        server.enqueue(
            MockResponse.Builder()
                .code(code)
                .addHeader("Content-Type", "application/json")
                .body(body)
                .build(),
        )
    }

    private fun enqueueRecordedList() = enqueueJson(200, fixture("objects_list.json"))

    private suspend fun products(): List<Product> = repository.observeProducts().first()

    private suspend fun lastUpdated(): Instant? = repository.observeLastUpdated().first()

    /** Stores the recorded catalog at the current clock time, using one request. */
    private suspend fun seedCatalog() {
        enqueueRecordedList()
        assertEquals(DataResult.Success(Unit), repository.refresh())
    }

    // AC-1: an empty database is fetched once and stored in API order.
    @Test
    fun `refreshIfStale on an empty database makes one request and stores the catalog`() = runTest {
        enqueueRecordedList()

        val result = repository.refreshIfStale()

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(1, server.requestCount)
        val stored = products()
        assertEquals((1..13).map { it.toString() }, stored.map { it.id })
        assertEquals(clock.now, lastUpdated())
    }

    // AC-2 at the data level: prices come out of Room normalized.
    @Test
    fun `stored products expose normalized prices`() = runTest {
        seedCatalog()

        val byId = products().associateBy { it.id }
        assertEquals(BigDecimal("389.99"), byId.getValue("4").price)
        assertEquals(BigDecimal("419.99"), byId.getValue("12").price)
        assertNull(byId.getValue("1").price)
        assertNull(byId.getValue("2").price)
        assertEquals("Google Pixel 6 Pro", byId.getValue("1").name)
    }

    // AC-3: a catalog stored less than 24 hours ago makes no request.
    @Test
    fun `refreshIfStale with fresh data makes no request`() = runTest {
        seedCatalog()
        val storedAt = clock.now
        clock.advanceBy(24.hours - 1.minutes)

        val result = repository.refreshIfStale()

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(1, server.requestCount)
        assertEquals(storedAt, lastUpdated())
        assertEquals(13, products().size)
    }

    // AC-4: a catalog stored exactly 24 hours ago is refreshed once.
    @Test
    fun `refreshIfStale with data 24 hours old makes one request`() = runTest {
        seedCatalog()
        clock.advanceBy(24.hours)
        enqueueRecordedList()

        val result = repository.refreshIfStale()

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(2, server.requestCount)
        assertEquals(clock.now, lastUpdated())
    }

    @Test
    fun `refreshIfStale with a timestamp but no built-in rows makes one request`() = runTest {
        dao.replaceBuiltIn(emptyList(), refreshedAt = clock.now.toEpochMilliseconds())
        enqueueRecordedList()

        val result = repository.refreshIfStale()

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(1, server.requestCount)
        assertEquals(13, products().size)
    }

    // AC-5: refresh always calls the API, even when the data is fresh.
    @Test
    fun `refresh with fresh data still makes one request`() = runTest {
        seedCatalog()
        clock.advanceBy(1.minutes)
        enqueueRecordedList()

        val result = repository.refresh()

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(2, server.requestCount)
        assertEquals(clock.now, lastUpdated())
    }

    @Test
    fun `observeLastUpdated emits null and then each refresh time`() = runTest {
        repository.observeLastUpdated().test {
            assertNull(awaitItem())

            seedCatalog()
            assertEquals(clock.now, awaitItem())

            clock.advanceBy(1.hours)
            seedCatalog()
            assertEquals(clock.now, awaitItem())

            cancelAndIgnoreRemainingEvents()
        }
    }

    // AC-10: a refresh keeps user-created products.
    @Test
    fun `refresh keeps user-created products`() = runTest {
        val user = ProductEntity(
            id = "user-1",
            name = "Mine",
            price = "10.00",
            dataJson = null,
            source = ProductSource.USER,
            position = 0,
        )
        dao.upsertProducts(listOf(user))

        seedCatalog()

        val stored = products()
        assertEquals(14, stored.size)
        assertEquals(Product("user-1", "Mine", BigDecimal("10.00")), stored.last())
    }

    // AC-8: a synthetic 429 leaves Room untouched and returns RateLimited.
    @Test
    fun `failed refresh with synthetic 429 keeps rows and timestamp`() = runTest {
        assertFailedRefreshKeepsCatalog(ProductError.RateLimited) {
            enqueueJson(429, """{"error":"synthetic rate limit"}""")
        }
    }

    // AC-9: a synthetic 500 leaves Room untouched and returns Unknown.
    @Test
    fun `failed refresh with synthetic 500 keeps rows and timestamp`() = runTest {
        assertFailedRefreshKeepsCatalog(ProductError.Unknown) {
            enqueueJson(500, """{"error":"synthetic server error"}""")
        }
    }

    // AC-6: a synthetic disconnect leaves Room untouched and returns Network.
    @Test
    fun `failed refresh with synthetic disconnect keeps rows and timestamp`() = runTest {
        assertFailedRefreshKeepsCatalog(ProductError.Network) {
            // Fresh connection, so the synthetic disconnect hits a new socket rather than
            // the pooled one from the seed request.
            client.connectionPool.evictAll()
            server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        }
    }

    @Test
    fun `failed refreshIfStale on an empty database stores nothing`() = runTest {
        enqueueJson(500, """{"error":"synthetic server error"}""")

        val result = repository.refreshIfStale()

        assertEquals(DataResult.Failure(ProductError.Unknown), result)
        assertEquals(1, server.requestCount)
        assertEquals(emptyList<Product>(), products())
        assertNull(lastUpdated())
    }

    // Create Product (docs/features/create-product.md)

    @Test
    fun `createProduct success stores a user product and returns success`() = runTest {
        enqueueJson(
            200,
            """{"id":"new-id","name":"New","data":{"price":12.99},"createdAt":"2024-01-01T00:00:00.000Z"}"""
        )

        val result = repository.createProduct("New", BigDecimal("12.99"))

        assertEquals(
            DataResult.Success(Product("new-id", "New", BigDecimal("12.99"))),
            result
        )
        val stored = products()
        assertEquals(1, stored.size)
        assertEquals("new-id", stored[0].id)
        assertEquals("New", stored[0].name)
        assertEquals(BigDecimal("12.99"), stored[0].price)
        
        // Check source in DB directly
        val entity = dao.observeProducts().first()[0].product
        assertEquals(ProductSource.USER, entity.source)
    }

    @Test
    fun `createProduct rate limited returns failure and stores nothing`() = runTest {
        enqueueJson(429, """{"error":"rate limit"}""")

        val result = repository.createProduct("New", BigDecimal("12.99"))

        assertEquals(DataResult.Failure(ProductError.RateLimited), result)
        assertEquals(0, products().size)
    }

    // AC-7: a new creation lands at the top of the USER group, after favorites
    // and built-in rows, ahead of earlier USER rows, regardless of id order.
    @Test
    fun `createProduct lists the new product before earlier USER products`() = runTest {
        seedCatalog()
        val existingUser = ProductEntity(
            id = "a-earlier-id",
            name = "Earlier",
            price = "5.00",
            dataJson = null,
            source = ProductSource.USER,
            position = 0,
        )
        dao.upsertProducts(listOf(existingUser))

        enqueueJson(
            200,
            """{"id":"z-new-id","name":"New","data":{"price":12.99},"createdAt":"2024-01-01T00:00:00.000Z"}"""
        )
        val result = repository.createProduct("New", BigDecimal("12.99"))
        assertTrue(result is DataResult.Success)

        val stored = products()
        // Built-in products (BUILT_IN, position order) come first.
        assertEquals((1..13).map { it.toString() }, stored.take(13).map { it.id })
        // Then USER products, newest first: "z-new-id" ties on id with "a-earlier-id"
        // but sorts first because its position is lower.
        assertEquals(listOf("z-new-id", "a-earlier-id"), stored.drop(13).map { it.id })
    }

    // Edit Product (docs/features/edit-product.md)

    // AC-1, AC-7: getProduct is a plain Room read, derived from observeProducts.
    @Test
    fun `getProduct returns the matching product or null`() = runTest {
        seedCatalog()

        val found = repository.getProduct("4")
        assertEquals("4", found?.id)
        assertEquals(BigDecimal("389.99"), found?.price)

        assertNull(repository.getProduct("missing-id"))
        assertEquals(1, server.requestCount)
    }

    // AC-4: a successful update keeps the row's existing position and source,
    // and the favorite mark (seeded on a different row) survives untouched.
    @Test
    fun `updateProduct success keeps position and source for both USER and BUILT_IN rows`() = runTest {
        val userRow = ProductEntity(
            id = "user-1",
            name = "Old User Name",
            price = "5.00",
            dataJson = null,
            source = ProductSource.USER,
            position = 7,
        )
        val builtInRow = ProductEntity(
            id = "built-1",
            name = "Old Built Name",
            price = "20.00",
            dataJson = null,
            source = ProductSource.BUILT_IN,
            position = 3,
        )
        dao.upsertProducts(listOf(userRow, builtInRow))
        repository.toggleFavorite("built-1")

        enqueueJson(
            200,
            """{"id":"user-1","name":"New User Name","data":{"price":9.99},"createdAt":"2024-01-01T00:00:00.000Z"}""",
        )
        val userResult = repository.updateProduct("user-1", "New User Name", BigDecimal("9.99"))
        assertEquals(
            DataResult.Success(Product("user-1", "New User Name", BigDecimal("9.99"))),
            userResult,
        )

        enqueueJson(
            200,
            """{"id":"built-1","name":"New Built Name","data":{"price":29.99},"createdAt":"2024-01-01T00:00:00.000Z"}""",
        )
        val builtInResult = repository.updateProduct("built-1", "New Built Name", BigDecimal("29.99"))
        assertEquals(
            DataResult.Success(Product("built-1", "New Built Name", BigDecimal("29.99"))),
            builtInResult,
        )

        val userEntity = checkNotNull(dao.getProductEntity("user-1"))
        assertEquals(7, userEntity.position)
        assertEquals(ProductSource.USER, userEntity.source)
        assertEquals("New User Name", userEntity.name)
        assertEquals("9.99", userEntity.price)

        val builtInEntity = checkNotNull(dao.getProductEntity("built-1"))
        assertEquals(3, builtInEntity.position)
        assertEquals(ProductSource.BUILT_IN, builtInEntity.source)
        assertEquals("New Built Name", builtInEntity.name)
        assertEquals("29.99", builtInEntity.price)

        // Favorite mark, seeded separately on built-1, survives the update.
        assertEquals(listOf("built-1"), favoriteIds())
    }

    // AC-5, AC-6: each failure maps to its ProductError and leaves Room unchanged.
    @Test
    fun `updateProduct maps synthetic failures and leaves Room unchanged`() = runTest {
        val row = ProductEntity(
            id = "1",
            name = "Original",
            price = "10.00",
            dataJson = null,
            source = ProductSource.USER,
            position = 0,
        )
        dao.upsertProducts(listOf(row))

        assertUpdateFailureKeepsRow(ProductError.NotFound) { enqueueJson(404, """{"error":"not found"}""") }
        assertUpdateFailureKeepsRow(ProductError.ReadOnly) { enqueueJson(405, """{"error":"read only"}""") }
        assertUpdateFailureKeepsRow(ProductError.RateLimited) { enqueueJson(429, """{"error":"rate limit"}""") }
        assertUpdateFailureKeepsRow(ProductError.Network) {
            client.connectionPool.evictAll()
            server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        }
    }

    private suspend fun assertUpdateFailureKeepsRow(
        expected: ProductError,
        enqueueFailure: () -> Unit,
    ) {
        enqueueFailure()

        val result = repository.updateProduct("1", "Changed", BigDecimal("99.00"))

        assertEquals(DataResult.Failure(expected), result)
        val entity = checkNotNull(dao.getProductEntity("1"))
        assertEquals("Original", entity.name)
        assertEquals("10.00", entity.price)
    }

    // Favorites (docs/features/favorites.md)

    private fun builtIn(id: String, position: Int) = ProductEntity(
        id = id,
        name = "Product $id",
        price = null,
        dataJson = null,
        source = ProductSource.BUILT_IN,
        position = position,
    )

    private suspend fun favoriteIds(): List<String> = products().filter { it.isFavorite }.map { it.id }

    // AC-2, AC-7: a toggle is local only, so it works without network or request budget.
    @Test
    fun `toggleFavorite makes no request and lists the product first`() = runTest {
        dao.replaceBuiltIn(listOf(builtIn("1", 0), builtIn("2", 1), builtIn("3", 2)), refreshedAt = 1L)

        repository.observeProducts().test {
            assertEquals(listOf("1", "2", "3"), awaitItem().map { it.id })

            repository.toggleFavorite("3")
            val afterToggle = awaitItem()
            assertEquals(listOf("3", "1", "2"), afterToggle.map { it.id })
            assertEquals(listOf(true, false, false), afterToggle.map { it.isFavorite })

            repository.toggleFavorite("3")
            assertEquals(listOf("1", "2", "3"), awaitItem().map { it.id })

            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `toggleFavorite records the time from the clock`() = runTest {
        dao.replaceBuiltIn(listOf(builtIn("1", 0)), refreshedAt = 1L)

        repository.toggleFavorite("1")

        db.openHelper.readableDatabase.query("SELECT favorited_at FROM favorites WHERE product_id = '1'").use {
            assertTrue(it.moveToFirst())
            assertEquals(clock.now.toEpochMilliseconds(), it.getLong(0))
        }
        assertEquals(0, server.requestCount)
    }

    // AC-6: successful and failed refreshes keep favorites.
    @Test
    fun `favorite survives a successful refresh and failed ones`() = runTest {
        seedCatalog()
        repository.toggleFavorite("5")
        assertEquals(listOf("5"), favoriteIds())
        assertEquals("5", products().first().id)

        enqueueRecordedList()
        assertEquals(DataResult.Success(Unit), repository.refresh())
        assertEquals(listOf("5"), favoriteIds())
        assertEquals("5", products().first().id)
        assertEquals(13, products().size)

        enqueueJson(429, """{"error":"synthetic rate limit"}""")
        assertEquals(DataResult.Failure(ProductError.RateLimited), repository.refresh())
        assertEquals(listOf("5"), favoriteIds())

        client.connectionPool.evictAll()
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        assertEquals(DataResult.Failure(ProductError.Network), repository.refresh())
        assertEquals(listOf("5"), favoriteIds())
        assertEquals("5", products().first().id)

        assertEquals(4, server.requestCount)
    }

    // AC-5: favorites are kept when the app process ends and the database is opened again.
    @Test
    fun `favorite is kept after reopening the database file`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "favorites-persistence-test.db"
        context.deleteDatabase(name)
        fun open() = Room.databaseBuilder(context, KlearlyDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()

        val first = open()
        val firstRepository = OfflineFirstProductRepository(api, first.catalogDao(), clock)
        first.catalogDao().replaceBuiltIn(
            listOf(builtIn("1", 0), builtIn("2", 1)),
            refreshedAt = clock.now.toEpochMilliseconds(),
        )
        firstRepository.toggleFavorite("2")
        first.close()

        val second = open()
        try {
            val secondRepository = OfflineFirstProductRepository(api, second.catalogDao(), clock)
            val reopened = secondRepository.observeProducts().first()
            assertEquals(listOf("2", "1"), reopened.map { it.id })
            assertTrue(reopened[0].isFavorite)
            assertFalse(reopened[1].isFavorite)

            clock.advanceBy(1.hours)
            assertEquals(DataResult.Success(Unit), secondRepository.refreshIfStale())
            assertEquals(0, server.requestCount)
        } finally {
            second.close()
            context.deleteDatabase(name)
        }
    }

    // Delete Product (docs/features/delete-product.md)

    // AC-4, AC-8: a successful delete removes the product row and its favorite
    // row in one transaction; re-creating the same id afterwards is unstarred.
    @Test
    fun `deleteProduct success removes the product and its favorite row`() = runTest {
        seedCatalog()
        repository.toggleFavorite("5")
        assertEquals(listOf("5"), favoriteIds())

        enqueueJson(200, """{"message":"Object with id = 5 has been deleted."}""")
        val result = repository.deleteProduct("5")

        assertEquals(DataResult.Success(Unit), result)
        assertEquals(emptyList<String>(), products().map { it.id }.filter { it == "5" })
        assertEquals(emptyList<String>(), favoriteIds())

        // Re-creating a product with the same id comes back unstarred: the
        // favorites row for "5" is actually gone, not just hidden.
        dao.upsertProducts(
            listOf(
                ProductEntity(
                    id = "5",
                    name = "Recreated",
                    price = null,
                    dataJson = null,
                    source = ProductSource.BUILT_IN,
                    position = 0,
                ),
            ),
        )
        val recreated = products().find { it.id == "5" }
        assertFalse(checkNotNull(recreated).isFavorite)
    }

    // AC-9: each synthetic failure maps to its ProductError and leaves Room
    // (both the product row and any favorite row) untouched.
    @Test
    fun `deleteProduct maps synthetic failures and leaves Room unchanged`() = runTest {
        seedCatalog()
        repository.toggleFavorite("5")

        assertDeleteFailureKeepsRow("5", ProductError.NotFound) { enqueueJson(404, """{"error":"not found"}""") }
        assertDeleteFailureKeepsRow("5", ProductError.ReadOnly) { enqueueJson(405, """{"error":"read only"}""") }
        assertDeleteFailureKeepsRow("5", ProductError.RateLimited) { enqueueJson(429, """{"error":"rate limit"}""") }
        assertDeleteFailureKeepsRow("5", ProductError.Unknown) { enqueueJson(500, """{"error":"server error"}""") }
        assertDeleteFailureKeepsRow("5", ProductError.Network) {
            client.connectionPool.evictAll()
            server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        }
    }

    private suspend fun assertDeleteFailureKeepsRow(
        productId: String,
        expected: ProductError,
        enqueueFailure: () -> Unit,
    ) {
        enqueueFailure()

        val result = repository.deleteProduct(productId)

        assertEquals(DataResult.Failure(expected), result)
        assertTrue(products().any { it.id == productId })
        assertEquals(listOf(productId), favoriteIds())
    }

    private suspend fun assertFailedRefreshKeepsCatalog(
        expected: ProductError,
        enqueueFailure: () -> Unit,
    ) {
        seedCatalog()
        val storedProducts = products()
        val storedAt = lastUpdated()
        clock.advanceBy(25.hours)
        enqueueFailure()

        val result = repository.refresh()

        assertEquals(DataResult.Failure(expected), result)
        assertEquals(2, server.requestCount)
        assertEquals(storedProducts, products())
        assertEquals(storedAt, lastUpdated())
    }
}
