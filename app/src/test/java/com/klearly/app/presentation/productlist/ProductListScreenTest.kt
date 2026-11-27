package com.klearly.app.presentation.productlist

import com.klearly.app.R
import com.klearly.app.domain.model.Product
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class ProductListScreenTest {

    private val products = listOf(Product(id = "4", name = "Apple iPhone 11", price = BigDecimal("389.99")))

    // AC-1: loader while nothing is stored and the first load runs
    @Test
    fun `empty and loading shows the loader`() {
        assertEquals(ProductListContent.Loading, ProductListUiState().content())
    }

    // AC-1: the startup check counts as refreshing
    @Test
    fun `empty and refreshing shows the loader`() {
        val state = ProductListUiState(isLoading = false, isRefreshing = true)
        assertEquals(ProductListContent.Loading, state.content())
    }

    // AC-7
    @Test
    fun `empty with an error after loading shows the full-screen error`() {
        val state = ProductListUiState(isLoading = false, errorMessage = R.string.error_network)
        assertEquals(ProductListContent.FullScreenError, state.content())
    }

    // AC-7: the full-screen error never goes to the snackbar, so it isn't cleared
    @Test
    fun `full-screen error is not shown as a snackbar`() {
        val state = ProductListUiState(isLoading = false, errorMessage = R.string.error_network)
        assertNull(state.snackbarMessage())
    }

    @Test
    fun `empty without an error shows the empty state`() {
        val state = ProductListUiState(isLoading = false)
        assertEquals(ProductListContent.Empty, state.content())
    }

    @Test
    fun `empty state is not shown as a snackbar`() {
        val state = ProductListUiState(isLoading = false)
        assertNull(state.snackbarMessage())
    }

    @Test
    fun `loading takes priority over the empty state`() {
        assertEquals(ProductListContent.Loading, ProductListUiState(isLoading = true).content())
        assertEquals(
            ProductListContent.Loading,
            ProductListUiState(isLoading = false, isRefreshing = true).content(),
        )
    }

    @Test
    fun `loading takes priority over the full-screen error`() {
        val state = ProductListUiState(isLoading = false, isRefreshing = true, errorMessage = R.string.error_network)
        assertEquals(ProductListContent.Loading, state.content())
    }

    @Test
    fun `full-screen error takes priority over the empty state`() {
        val state = ProductListUiState(isLoading = false, isRefreshing = false, errorMessage = R.string.error_network)
        assertEquals(ProductListContent.FullScreenError, state.content())
    }

    @Test
    fun `stored products never show the empty state`() {
        val state = ProductListUiState(products = products, isLoading = false)
        assertEquals(ProductListContent.List, state.content())
    }

    // AC-5: refreshing with stored products keeps the list (pull indicator)
    @Test
    fun `stored products while refreshing show the list`() {
        val state = ProductListUiState(products = products, isLoading = false, isRefreshing = true)
        assertEquals(ProductListContent.List, state.content())
    }

    // AC-6
    @Test
    fun `stored products with an error show the list and a snackbar`() {
        val state = ProductListUiState(
            products = products,
            isLoading = false,
            errorMessage = R.string.error_network,
        )
        assertEquals(ProductListContent.List, state.content())
        assertEquals(R.string.error_network, state.snackbarMessage())
    }

    // AC-2
    @Test
    fun `price has two decimals in the device locale`() {
        assertEquals("389.99", formatPrice(BigDecimal("389.99"), Locale.US))
        assertEquals("389,99", formatPrice(BigDecimal("389.99"), Locale.GERMANY))
        assertEquals("419.00", formatPrice(BigDecimal("419"), Locale.US))
        assertEquals("1,849.99", formatPrice(BigDecimal("1849.99"), Locale.US))
    }

    @Test
    fun `price with more than two decimals is rounded half up`() {
        assertEquals("1.13", formatPrice(BigDecimal("1.125"), Locale.US))
        assertEquals("1.12", formatPrice(BigDecimal("1.124"), Locale.US))
    }

    // AC-11
    @Test
    fun `empty name shows the unnamed fallback`() {
        assertEquals("Unnamed product", displayName("", "Unnamed product"))
    }

    // AC-11
    @Test
    fun `blank name shows the unnamed fallback`() {
        assertEquals("Unnamed product", displayName("   ", "Unnamed product"))
    }

    @Test
    fun `real name is shown as is`() {
        assertEquals("Apple iPhone 11", displayName("Apple iPhone 11", "Unnamed product"))
    }
}
