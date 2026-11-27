package com.klearly.app.presentation.productform

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.klearly.app.R
import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import com.klearly.app.domain.model.Product
import com.klearly.app.presentation.productlist.FakeProductRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

@OptIn(ExperimentalCoroutinesApi::class)
class ProductFormViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: FakeProductRepository
    private lateinit var viewModel: ProductFormViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeProductRepository()
        viewModel = ProductFormViewModel(ProductFormMode.Create, repository, SavedStateHandle())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is empty and disabled`() = runTest {
        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("", state.name)
            assertEquals("", state.price)
            assertFalse(state.isSaveEnabled)
            assertNull(state.nameError)
            assertNull(state.priceError)
        }
    }

    @Test
    fun `valid input enables save`() = runTest {
        viewModel.uiState.test {
            awaitItem() // initial

            viewModel.onNameChange("New Product")
            assertEquals("New Product", awaitItem().name)

            viewModel.onPriceChange("12.99")
            val state = awaitItem()
            assertEquals("12.99", state.price)
            assertTrue(state.isSaveEnabled)
            assertNull(state.nameError)
            assertNull(state.priceError)
        }
    }

    @Test
    fun `blank name shows error and disables save`() = runTest {
        viewModel.uiState.test {
            awaitItem()

            viewModel.onNameChange(" ")
            val state = awaitItem()
            assertEquals(R.string.product_form_error_name_required, state.nameError)
            assertFalse(state.isSaveEnabled)
        }
    }

    @Test
    fun `invalid price shows error and disables save`() = runTest {
        viewModel.uiState.test {
            awaitItem()

            viewModel.onPriceChange("-1")
            assertEquals(R.string.product_form_error_price_invalid, awaitItem().priceError)

            viewModel.onPriceChange("12.999")
            assertEquals(R.string.product_form_error_price_invalid, awaitItem().priceError)

            viewModel.onPriceChange("abc")
            assertEquals(R.string.product_form_error_price_invalid, awaitItem().priceError)
        }
    }

    @Test
    fun `onSave success updates state`() = runTest {
        val newProduct = Product("id", "New", BigDecimal("12.99"))
        repository.createProductResult = DataResult.Success(newProduct)

        viewModel.uiState.test {
            awaitItem() // initial

            viewModel.onNameChange("New")
            awaitItem()
            viewModel.onPriceChange("12.99")
            awaitItem()
            
            viewModel.onSave()
            
            assertTrue(awaitItem().isSaving)
            val successState = awaitItem()
            assertFalse(successState.isSaving)
            assertTrue(successState.success)
            assertEquals(1, repository.createProductCalls)
        }
    }

    @Test
    fun `onSave failure re-enables fields and shows the error message`() = runTest {
        repository.createProductResult = DataResult.Failure(ProductError.RateLimited)

        viewModel.uiState.test {
            awaitItem() // initial

            viewModel.onNameChange("New")
            awaitItem()
            viewModel.onPriceChange("12.99")
            awaitItem()

            viewModel.onSave()

            assertTrue(awaitItem().isSaving)
            val failureState = awaitItem()
            assertFalse(failureState.isSaving)
            assertEquals(R.string.error_rate_limited, failureState.generalError)
            assertTrue(failureState.isSaveEnabled)
            assertEquals(1, repository.createProductCalls)
        }
    }

    @Test
    fun `SavedStateHandle restores state`() = runTest {
        val savedState = SavedStateHandle(mapOf("name" to "Restored", "price" to "42"))
        viewModel = ProductFormViewModel(ProductFormMode.Create, repository, savedState)

        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("Restored", state.name)
            assertEquals("42", state.price)
            assertTrue(state.isSaveEnabled)
        }
    }

    @Test
    fun `edit mode pre-fills name and price from the stored product`() = runTest {
        val product = Product("1", "Headset", BigDecimal("89.9"))
        repository = FakeProductRepository(products = listOf(product))
        viewModel = ProductFormViewModel(ProductFormMode.Edit("1"), repository, SavedStateHandle())

        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("Headset", state.name)
            assertEquals("89.90", state.price)
            assertTrue(state.isSaveEnabled)
            assertEquals(1, repository.getProductCalls)
        }
    }

    @Test
    fun `edit mode pre-fill runs once and does not overwrite a later edit`() = runTest {
        val product = Product("1", "Headset", BigDecimal("89.90"))
        repository = FakeProductRepository(products = listOf(product))
        val savedState = SavedStateHandle()
        viewModel = ProductFormViewModel(ProductFormMode.Edit("1"), repository, savedState)

        viewModel.uiState.test {
            awaitItem() // pre-filled

            viewModel.onNameChange("Edited name")
            assertEquals("Edited name", awaitItem().name)
        }

        // Simulate rotation: a new ViewModel instance against the same SavedStateHandle.
        viewModel = ProductFormViewModel(ProductFormMode.Edit("1"), repository, savedState)

        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("Edited name", state.name)
            assertEquals(1, repository.getProductCalls)
        }
    }

    @Test
    fun `edit mode with no matching product shows not found and keeps save disabled`() = runTest {
        repository = FakeProductRepository(products = emptyList())
        viewModel = ProductFormViewModel(ProductFormMode.Edit("missing"), repository, SavedStateHandle())

        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state.notFound)
            assertEquals("", state.name)
            assertEquals("", state.price)
            assertEquals(R.string.error_not_found, state.generalError)
            assertFalse(state.isSaveEnabled)

            viewModel.onNameChange("New name")
            awaitItem()
            viewModel.onPriceChange("12.99")
            val edited = awaitItem()
            assertFalse(edited.isSaveEnabled)
        }
    }

    @Test
    fun `not found survives process death and restoration without re-fetching`() = runTest {
        repository = FakeProductRepository(products = emptyList())
        val savedState = SavedStateHandle()
        viewModel = ProductFormViewModel(ProductFormMode.Edit("missing"), repository, savedState)

        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state.notFound)
            assertFalse(state.isSaveEnabled)
        }

        // Simulate the process being killed and restored: a new ViewModel
        // instance against the same SavedStateHandle, with KEY_PREFILLED
        // already true so getProduct is not called again.
        viewModel = ProductFormViewModel(ProductFormMode.Edit("missing"), repository, savedState)

        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state.notFound)
            assertFalse(state.isSaveEnabled)
            assertEquals(1, repository.getProductCalls)
        }
    }

    @Test
    fun `onSave in edit mode calls updateProduct with the current id, name and price`() = runTest {
        val product = Product("1", "Headset", BigDecimal("89.90"))
        repository = FakeProductRepository(products = listOf(product))
        repository.updateProductResult = DataResult.Success(product.copy(name = "New name", price = BigDecimal("99.99")))
        viewModel = ProductFormViewModel(ProductFormMode.Edit("1"), repository, SavedStateHandle())

        viewModel.uiState.test {
            awaitItem() // pre-filled

            viewModel.onNameChange("New name")
            awaitItem()
            viewModel.onPriceChange("99.99")
            awaitItem()

            viewModel.onSave()

            assertTrue(awaitItem().isSaving)
            val successState = awaitItem()
            assertFalse(successState.isSaving)
            assertTrue(successState.success)
            assertEquals(1, repository.updateProductCalls)
            assertEquals(0, repository.createProductCalls)
            assertEquals(Triple("1", "New name", BigDecimal("99.99")), repository.lastUpdateProductCall)
        }
    }

    @Test
    fun `onSave in edit mode maps a read-only failure to the matching message`() = runTest {
        val product = Product("1", "Headset", BigDecimal("89.90"))
        repository = FakeProductRepository(products = listOf(product))
        repository.updateProductResult = DataResult.Failure(ProductError.ReadOnly)
        viewModel = ProductFormViewModel(ProductFormMode.Edit("1"), repository, SavedStateHandle())

        viewModel.uiState.test {
            awaitItem() // pre-filled

            viewModel.onNameChange("New name")
            awaitItem()

            viewModel.onSave()

            assertTrue(awaitItem().isSaving)
            val failureState = awaitItem()
            assertFalse(failureState.isSaving)
            assertEquals(R.string.error_item_read_only, failureState.generalError)
            assertTrue(failureState.isSaveEnabled)
            assertEquals("New name", failureState.name)
        }
    }
}
