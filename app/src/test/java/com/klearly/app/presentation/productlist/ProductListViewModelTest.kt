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

    // Favorites (docs/features/favorites.md)

    private fun favorites(state: ProductListUiState) =
        state.products.map { it.id to it.isFavorite }

    // AC-2, AC-3
    @Test
    fun `onFavoriteClick toggles the product and the new order comes through uiState`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            assertEquals(listOf("4" to false, "1" to false), favorites(expectMostRecentItem()))

            viewModel.onFavoriteClick("1")
            advanceUntilIdle()
            assertEquals(1, repository.toggleFavoriteCalls)
            val starred = expectMostRecentItem()
            assertEquals(listOf("1" to true, "4" to false), favorites(starred))
            assertNull(starred.errorMessage)

            viewModel.onFavoriteClick("1")
            advanceUntilIdle()
            assertEquals(2, repository.toggleFavoriteCalls)
            assertEquals(listOf("4" to false, "1" to false), favorites(expectMostRecentItem()))
        }
    }

    // AC-11
    @Test
    fun `two quick clicks give two toggles and end in the starting state`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onFavoriteClick("4")
            viewModel.onFavoriteClick("4")
            advanceUntilIdle()

            assertEquals(2, repository.toggleFavoriteCalls)
            assertEquals(listOf("4" to false, "1" to false), favorites(viewModel.uiState.value))
            cancelAndIgnoreRemainingEvents()
        }
    }

    // AC-6, AC-7
    @Test
    fun `onFavoriteClick during a refresh still toggles and keeps the refresh state`() = runTest {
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

            viewModel.onFavoriteClick("1")
            advanceUntilIdle()
            val during = expectMostRecentItem()
            assertEquals(listOf("1" to true, "4" to false), favorites(during))
            assertTrue(during.isRefreshing)
            assertNull(during.errorMessage)

            gate.complete(DataResult.Failure(ProductError.RateLimited))
            advanceUntilIdle()
            val failed = expectMostRecentItem()
            assertFalse(failed.isRefreshing)
            assertEquals(R.string.error_rate_limited, failed.errorMessage)
            assertEquals(listOf("1" to true, "4" to false), favorites(failed))
        }
        assertEquals(1, repository.toggleFavoriteCalls)
    }

    // AC-7: a shown error stays until it is dismissed; a toggle neither clears nor adds one.
    @Test
    fun `onFavoriteClick keeps a shown error message`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt).apply {
            refreshIfStaleResult = DataResult.Failure(ProductError.Network)
        }
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            assertEquals(R.string.error_network, expectMostRecentItem().errorMessage)

            viewModel.onFavoriteClick("4")
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertEquals(R.string.error_network, state.errorMessage)
            assertFalse(state.isRefreshing)
            assertEquals(listOf("4" to true, "1" to false), favorites(state))
        }
    }

    // AC-7: favorites are local, so a toggle starts no refresh.
    @Test
    fun `onFavoriteClick makes no refresh or refreshIfStale call`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            viewModel.onFavoriteClick("4")
            viewModel.onFavoriteClick("1")
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(2, repository.toggleFavoriteCalls)
        assertEquals(0, repository.refreshCalls)
        // Only the startup check from init.
        assertEquals(1, repository.refreshIfStaleCalls)
    }

    // Delete Product (docs/features/delete-product.md)

    // AC-1
    @Test
    fun `onDeleteRequest sets pendingDeleteProduct`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteRequest(stored[0])
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertEquals(stored[0], state.pendingDeleteProduct)
            assertFalse(state.isDeleting)
            assertEquals(0, repository.deleteProductCalls)
        }
    }

    // AC-2
    @Test
    fun `onDeleteDismiss clears pendingDeleteProduct without calling the repository`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteRequest(stored[0])
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteDismiss()
            advanceUntilIdle()
            val state = expectMostRecentItem()
            assertNull(state.pendingDeleteProduct)
        }
        assertEquals(0, repository.deleteProductCalls)
    }

    // AC-3, AC-4: a successful delete clears the dialog; the row removal comes
    // from observeProducts(), already reflected in FakeProductRepository.
    @Test
    fun `onDeleteConfirm deletes the pending product and clears the dialog on success`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            val gate = CompletableDeferred<DataResult<Unit>>()
            repository.deleteProductGate = gate
            viewModel.onDeleteRequest(stored[0])
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteConfirm()
            advanceUntilIdle()
            val deleting = expectMostRecentItem()
            assertTrue(deleting.isDeleting)
            assertEquals(stored[0], deleting.pendingDeleteProduct)

            gate.complete(DataResult.Success(Unit))
            advanceUntilIdle()
            val done = expectMostRecentItem()
            assertFalse(done.isDeleting)
            assertNull(done.pendingDeleteProduct)
            assertEquals(stored.drop(1), done.products)
        }
        assertEquals(1, repository.deleteProductCalls)
        assertEquals(stored[0].id, repository.lastDeleteProductId)
    }

    // AC-10: a second confirm tap while the first is in flight makes no second call.
    @Test
    fun `onDeleteConfirm ignores a second call while deleting`() = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt)
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            val gate = CompletableDeferred<DataResult<Unit>>()
            repository.deleteProductGate = gate
            viewModel.onDeleteRequest(stored[0])
            advanceUntilIdle()

            viewModel.onDeleteConfirm()
            advanceUntilIdle()
            assertTrue(expectMostRecentItem().isDeleting)

            viewModel.onDeleteConfirm()
            advanceUntilIdle()
            assertEquals(1, repository.deleteProductCalls)

            gate.complete(DataResult.Success(Unit))
            advanceUntilIdle()
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(1, repository.deleteProductCalls)
    }

    // AC-9
    @Test
    fun `failed delete shows error_network and leaves isRefreshing untouched`() =
        assertDeleteFailureShows(ProductError.Network, R.string.error_network)

    @Test
    fun `failed delete shows error_rate_limited`() =
        assertDeleteFailureShows(ProductError.RateLimited, R.string.error_rate_limited)

    @Test
    fun `failed delete shows error_item_read_only`() =
        assertDeleteFailureShows(ProductError.ReadOnly, R.string.error_item_read_only)

    @Test
    fun `failed delete shows error_not_found`() =
        assertDeleteFailureShows(ProductError.NotFound, R.string.error_not_found)

    @Test
    fun `failed delete shows error_unknown`() =
        assertDeleteFailureShows(ProductError.Unknown, R.string.error_unknown)

    private fun assertDeleteFailureShows(error: ProductError, message: Int) = runTest {
        val repository = FakeProductRepository(products = stored, lastUpdated = storedAt).apply {
            deleteProductResult = DataResult.Failure(error)
        }
        val viewModel = ProductListViewModel(repository)

        viewModel.uiState.test {
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteRequest(stored[0])
            advanceUntilIdle()
            expectMostRecentItem()

            viewModel.onDeleteConfirm()
            advanceUntilIdle()

            val failed = expectMostRecentItem()
            assertFalse(failed.isDeleting)
            assertNull(failed.pendingDeleteProduct)
            assertEquals(message, failed.errorMessage)
            assertEquals(stored, failed.products)
            assertFalse(failed.isRefreshing)
        }
        assertEquals(1, repository.deleteProductCalls)
    }
}
