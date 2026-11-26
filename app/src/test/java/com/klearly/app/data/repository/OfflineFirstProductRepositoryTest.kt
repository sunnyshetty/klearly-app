package com.klearly.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.klearly.app.data.local.CatalogDao
import com.klearly.app.data.local.KlearlyDatabase
import com.klearly.app.data.local.ProductEntity
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.remote.ErrorLogger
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
    private val logged = mutableListOf<Pair<String, Throwable?>>()
    private val logger = ErrorLogger { message, throwable -> logged += message to throwable }
    private val clock = FixedClock(Instant.fromEpochMilliseconds(1_700_000_000_000L))

    private lateinit var client: OkHttpClient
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
        val api = Retrofit.Builder()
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
        repository = OfflineFirstProductRepository(api, dao, clock, logger)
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
        assertTrue(logged.isEmpty())
    }

    // AC-9: a synthetic 500 leaves Room untouched, returns Unknown and is logged.
    @Test
    fun `failed refresh with synthetic 500 keeps rows and timestamp`() = runTest {
        assertFailedRefreshKeepsCatalog(ProductError.Unknown) {
            enqueueJson(500, """{"error":"synthetic server error"}""")
        }
        assertEquals(1, logged.size)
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
        assertTrue(logged.isEmpty())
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
