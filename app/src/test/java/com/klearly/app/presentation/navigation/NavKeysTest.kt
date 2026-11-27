package com.klearly.app.presentation.navigation

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/** Keys are saved across process death, so each must round-trip through its serializer (AC-8). */
class NavKeysTest {

    private fun <T> roundTrip(serializer: KSerializer<T>, value: T): T =
        Json.decodeFromString(serializer, Json.encodeToString(serializer, value))

    @Test
    fun `ProductListKey round-trips`() {
        assertEquals(ProductListKey, roundTrip(ProductListKey.serializer(), ProductListKey))
    }

    @Test
    fun `ProductFormKey without an id round-trips`() {
        val key = ProductFormKey(null)
        assertEquals(key, roundTrip(ProductFormKey.serializer(), key))
    }

    @Test
    fun `ProductFormKey with an id round-trips`() {
        val key = ProductFormKey("7")
        assertEquals(key, roundTrip(ProductFormKey.serializer(), key))
    }
}
