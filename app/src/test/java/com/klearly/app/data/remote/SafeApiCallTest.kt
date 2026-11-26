package com.klearly.app.data.remote

import com.klearly.app.data.remote.dto.ProductDto
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * `objects_list.json` and `objects_by_id.json` are recorded API responses.
 * Every other response here is synthetic (built in the test, never recorded).
 */
class SafeApiCallTest {

    private val server = MockWebServer()
    private val logged = mutableListOf<Pair<String, Throwable?>>()
    private val logger = ErrorLogger { message, throwable -> logged += message to throwable }
    private lateinit var api: ProductApi

    @Before
    fun setUp() {
        server.start()
        // Built like the production ProductApi: same Json config and converter.
        val json = Json { ignoreUnknownKeys = true }
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ProductApi::class.java)
    }

    @After
    fun tearDown() {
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

    private suspend fun getProducts(): DataResult<List<ProductDto>> =
        safeApiCall(logger) { api.getProducts() }

    private fun assertFailure(expected: ProductError, result: DataResult<*>) {
        assertEquals(DataResult.Failure(expected), result)
    }

    // Recorded responses

    @Test
    fun `recorded list parses into 13 products in response order`() = runTest {
        enqueueJson(200, fixture("objects_list.json"))

        val result = getProducts()

        assertTrue(result is DataResult.Success)
        val products = (result as DataResult.Success).value
        assertEquals((1..13).map { it.toString() }, products.map { it.id })
        assertEquals("Google Pixel 6 Pro", products[0].name)
        assertNull(products[1].data)
        assertEquals("/objects", server.takeRequest().url.encodedPath)
        assertTrue(logged.isEmpty())
    }

    @Test
    fun `recorded by-id response parses`() = runTest {
        enqueueJson(200, fixture("objects_by_id.json"))

        val result = getProducts()

        assertTrue(result is DataResult.Success)
        assertEquals(listOf("3", "5"), (result as DataResult.Success).value.map { it.id })
    }

    // Synthetic HTTP errors

    @Test
    fun `synthetic 429 maps to RateLimited`() = runTest {
        enqueueJson(429, """{"error":"synthetic rate limit"}""")

        assertFailure(ProductError.RateLimited, getProducts())
        assertTrue(logged.isEmpty())
    }

    @Test
    fun `synthetic 404 maps to NotFound`() = runTest {
        enqueueJson(404, """{"error":"synthetic not found"}""")

        assertFailure(ProductError.NotFound, getProducts())
    }

    @Test
    fun `synthetic 405 maps to ReadOnly`() = runTest {
        enqueueJson(405, """{"error":"synthetic read only"}""")

        assertFailure(ProductError.ReadOnly, getProducts())
    }

    @Test
    fun `synthetic 500 maps to Unknown and is logged with its status`() = runTest {
        enqueueJson(500, """{"error":"synthetic server error"}""")

        assertFailure(ProductError.Unknown, getProducts())
        assertEquals(1, logged.size)
        assertTrue(logged.single().first.contains("500"))
    }

    @Test
    fun `synthetic invalid JSON maps to Unknown and is logged`() = runTest {
        enqueueJson(200, "this is not json")

        assertFailure(ProductError.Unknown, getProducts())
        assertEquals(1, logged.size)
        assertTrue(logged.single().second != null)
    }

    // Synthetic connection failure

    @Test
    fun `synthetic disconnect at start maps to Network`() = runTest {
        // Enqueued more than once in case OkHttp retries the connection.
        repeat(3) {
            server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())
        }

        assertFailure(ProductError.Network, getProducts())
        assertTrue(logged.isEmpty())
    }

    // Cancellation

    @Test
    fun `cancellation thrown by the block is rethrown`() = runTest {
        try {
            safeApiCall(logger) { throw CancellationException("synthetic cancel") }
            fail("expected CancellationException")
        } catch (e: CancellationException) {
            assertEquals("synthetic cancel", e.message)
        }
        assertTrue(logged.isEmpty())
    }

    @Test
    fun `cancelling a running call returns no Failure`() = runTest {
        // Synthetic slow response, so the call is still running when it is cancelled.
        server.enqueue(
            MockResponse.Builder()
                .headersDelay(10, TimeUnit.SECONDS)
                .body("[]")
                .build(),
        )
        var result: DataResult<List<ProductDto>>? = null

        val job = launch(start = CoroutineStart.UNDISPATCHED) { result = getProducts() }
        server.takeRequest()
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
        assertNull(result)
        assertTrue(logged.isEmpty())
    }
}
