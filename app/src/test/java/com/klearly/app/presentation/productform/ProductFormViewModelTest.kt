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
        viewModel = ProductFormViewModel(repository, SavedStateHandle())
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
        viewModel = ProductFormViewModel(repository, savedState)

        viewModel.uiState.test {
            val state = awaitItem()
            assertEquals("Restored", state.name)
            assertEquals("42", state.price)
            assertTrue(state.isSaveEnabled)
        }
    }
}
