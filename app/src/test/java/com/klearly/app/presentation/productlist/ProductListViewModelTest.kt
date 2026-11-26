package com.klearly.app.presentation.productlist

import app.cash.turbine.test
import com.klearly.app.R
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import com.klearly.app.domain.model.Product
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ProductListViewModelTest {

    private val dispatcher: TestDispatcher = StandardTestDispatcher()

    private val storedAt = Instant.fromEpochMilliseconds(1_700_000_000_000L)
    private val stored = listOf(
        Product(id = "4", name = "Apple iPhone 11, 64GB", price = BigDecimal("389.99")),
        Product(id = "1", name = "Google Pixel 6 Pro", price = null),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // AC-1
    @Test
    fun `isLoading until the first emission, then the products`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            assertEquals(ProductListUiState(), awaitItem())
            assertTrue(viewModel.uiState.value.isLoading)

            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertFalse(state.isLoading)
            assertFalse(state.isRefreshing)
            assertEquals(stored, state.products)
            assertEquals(storedAt, state.lastUpdated)
            assertNull(state.errorMessage)
        }
    }

    // AC-3, AC-4
    @Test
    fun `init calls refreshIfStale exactly once`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        // Collecting again (as after a rotation, same ViewModel) starts no new refresh.
        viewModel.uiState.test {
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(1, repository.refreshIfStaleCalls)
        assertEquals(0, repository.refreshCalls)
    }

    // AC-4
    @Test
    fun `a background refresh updates the list and last updated time`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            val newer = Instant.fromEpochMilliseconds(storedAt.toEpochMilliseconds() + 1)
            repository.products.value = stored.take(1)
            repository.lastUpdated.value = newer
            advanceUntilIdle()

            val state = expectMostRecentItem()
            assertEquals(stored.take(1), state.products)
            assertEquals(newer, state.lastUpdated)
        }
    }

    // AC-1, AC-5: the startup check counts as a running refresh, even with nothing stored.
    @Test
    fun `while the startup refreshIfStale runs, state is refreshing and pulls make no call`() = runTest {
        val gate = CompletableDeferred<DataResult<Unit>>()
        val repository = FakeProductRepository().apply { refreshIfStaleGate = gate }
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            val running = expectMostRecentItem()
            assertTrue(running.isRefreshing)
            assertFalse(running.isLoading)
            assertTrue(running.products.isEmpty())

            viewModel.onRefresh()
            viewModel.onRetry()
            advanceUntilIdle()
            assertEquals(0, repository.refreshCalls)

            gate.complete(DataResult.Success(Unit))
            advanceUntilIdle()
            assertFalse(expectMostRecentItem().isRefreshing)
        }
        assertEquals(1, repository.refreshIfStaleCalls)
        assertEquals(0, repository.refreshCalls)
    }

    // AC-5
    @Test
    fun `onRefresh shows refreshing and ignores a second pull while running`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            val gate = CompletableDeferred<DataResult<Unit>>()
            repository.refreshGate = gate
            viewModel.onRefresh()
            advanceUntilIdle()
            assertTrue(expectMostRecentItem().isRefreshing)

            viewModel.onRefresh()
            advanceUntilIdle()
            assertEquals(1, repository.refreshCalls)

            gate.complete(DataResult.Success(Unit))
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertFalse(state.isRefreshing)
            assertNull(state.errorMessage)
            assertEquals(stored, state.products)
        }
        assertEquals(1, repository.refreshCalls)
    }

    // AC-6
    @Test
    fun `network failure shows error_network and keeps the products`() =
        assertRefreshFailureShows(ProductError.Network, R.string.error_network)

    // AC-8
    @Test
    fun `rate limit shows error_rate_limited and keeps the products`() =
        assertRefreshFailureShows(ProductError.RateLimited, R.string.error_rate_limited)

    // AC-9
    @Test
    fun `unknown failure shows error_unknown and keeps the products`() =
        assertRefreshFailureShows(ProductError.Unknown, R.string.error_unknown)

    private fun assertRefreshFailureShows(error: ProductError, message: Int) = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            repository.refreshResult = DataResult.Failure(error)
            viewModel.onRefresh()
            advanceUntilIdle()

            val failed = expectMostRecentItem()
            assertEquals(message, failed.errorMessage)
            assertFalse(failed.isRefreshing)
            assertEquals(stored, failed.products)
            assertEquals(storedAt, failed.lastUpdated)

            viewModel.onErrorShown()
            advanceUntilIdle()
            val cleared = expectMostRecentItem()
            assertNull(cleared.errorMessage)
            assertEquals(stored, cleared.products)
        }
        assertEquals(1, repository.refreshCalls)
    }

    // AC-4, AC-6: a failed background refresh also shows its message.
    @Test
    fun `failed refreshIfStale shows its message over the stored catalog`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt).apply {
            refreshIfStaleResult = DataResult.Failure(ProductError.Network)
        }
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertEquals(R.string.error_network, state.errorMessage)
            assertEquals(stored, state.products)
        }
    }

    // AC-7
    @Test
    fun `empty store with a failure shows the retry state, and onRetry loads the list`() = runTest {
        val repository = FakeProductRepository().apply {
            refreshIfStaleResult = DataResult.Failure(ProductError.Network)
            productsAfterRefresh = stored
        }
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            val failed = expectMostRecentItem()
            assertFalse(failed.isLoading)
            assertFalse(failed.isRefreshing)
            assertTrue(failed.products.isEmpty())
            assertEquals(R.string.error_network, failed.errorMessage)

            viewModel.onRetry()
            advanceUntilIdle()
            val loaded = expectMostRecentItem()
            assertEquals(stored, loaded.products)
            assertNull(loaded.errorMessage)
            assertFalse(loaded.isRefreshing)
        }
        assertEquals(1, repository.refreshIfStaleCalls)
        assertEquals(1, repository.refreshCalls)
    }

    // AC-7: Retry is ignored while a refresh is already running.
    @Test
    fun `onRetry while refreshing makes no second call`() = runTest {
        val repository = FakeProductRepository()
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            val gate = CompletableDeferred<DataResult<Unit>>()
            repository.refreshGate = gate
            viewModel.onRetry()
            viewModel.onRetry()
            viewModel.onRefresh()
            advanceUntilIdle()
            gate.complete(DataResult.Success(Unit))
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, repository.refreshCalls)
    }
}
