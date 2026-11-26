package com.klearly.app.presentation.common

import com.klearly.app.R
import com.klearly.app.domain.error.ProductError
import org.junit.Assert.assertEquals
import org.junit.Test

class ProductErrorMessagesTest {

    // AC-6
    @Test
    fun `Network maps to error_network`() {
        assertEquals(R.string.error_network, ProductError.Network.messageRes())
    }

    // AC-8
    @Test
    fun `RateLimited maps to error_rate_limited`() {
        assertEquals(R.string.error_rate_limited, ProductError.RateLimited.messageRes())
    }

    // AC-9
    @Test
    fun `Unknown maps to error_unknown`() {
        assertEquals(R.string.error_unknown, ProductError.Unknown.messageRes())
    }

    @Test
    fun `NotFound maps to error_not_found`() {
        assertEquals(R.string.error_not_found, ProductError.NotFound.messageRes())
    }

    @Test
    fun `ReadOnly maps to error_item_read_only`() {
        assertEquals(R.string.error_item_read_only, ProductError.ReadOnly.messageRes())
    }

    @Test
    fun `each error has its own message`() {
        val all = listOf(
            ProductError.RateLimited,
            ProductError.ReadOnly,
            ProductError.NotFound,
            ProductError.Network,
            ProductError.Unknown,
        )
        assertEquals(all.size, all.map { it.messageRes() }.toSet().size)
    }
}
