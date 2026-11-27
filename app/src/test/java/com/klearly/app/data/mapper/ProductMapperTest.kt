package com.klearly.app.data.mapper

import com.klearly.app.data.local.ProductEntity
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.local.ProductWithFavorite
import com.klearly.app.data.remote.dto.ProductDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ProductMapperTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResource("fixtures/$name")) { "missing fixture $name" }
            .readText()

    private fun recordedList(): List<ProductDto> =
        json.decodeFromString(fixture("objects_list.json"))

    private fun dto(dataJson: String?, name: String? = "Item"): ProductDto =
        ProductDto(
            id = "x",
            name = name,
            data = dataJson?.let { json.decodeFromString<JsonObject>(it) },
        )

    private fun priceOf(dataJson: String?): BigDecimal? = dto(dataJson).toEntity(0).toDomain().price

    // Recorded GET /objects

    @Test
    fun `recorded list keeps all 13 products in response order`() {
        val entities = recordedList().mapIndexed { index, dto -> dto.toEntity(index) }

        assertEquals((1..13).map { it.toString() }, entities.map { it.id })
        assertEquals((0..12).toList(), entities.map { it.position })
        entities.forEach { assertEquals(ProductSource.BUILT_IN, it.source) }
    }

    @Test
    fun `recorded list normalizes every price`() {
        val prices = recordedList()
            .mapIndexed { index, dto -> dto.toEntity(index).toDomain() }
            .associate { it.id to it.price }

        val expected = mapOf(
            // no price key
            "1" to null,
            // data: null
            "2" to null,
            // no price key ("capacity GB" only)
            "3" to null,
            // numeric `price`
            "4" to BigDecimal("389.99"),
            "5" to BigDecimal("689.99"),
            "6" to BigDecimal("120"),
            "7" to BigDecimal("1849.99"),
            // no price key
            "8" to null,
            "9" to null,
            "10" to null,
            "11" to null,
            // string `Price`
            "12" to BigDecimal("419.99"),
            "13" to BigDecimal("519.99"),
        )
        assertEquals(expected, prices)
    }

    @Test
    fun `recorded names map through unchanged`() {
        val products = recordedList().mapIndexed { index, dto -> dto.toEntity(index).toDomain() }

        assertEquals("Apple iPhone 11, 64GB", products[3].name)
        assertEquals("Apple iPad Air", products[11].name)
    }

    @Test
    fun `recorded data is stored as raw json and data null as null`() {
        val entities = recordedList().mapIndexed { index, dto -> dto.toEntity(index) }

        assertNull(entities[1].dataJson)
        assertEquals(
            json.parseToJsonElement("""{"price":389.99,"color":"Purple"}"""),
            json.parseToJsonElement(checkNotNull(entities[3].dataJson)),
        )
    }

    @Test
    fun `recorded by id response parses`() {
        val dtos: List<ProductDto> = json.decodeFromString(fixture("objects_by_id.json"))

        assertEquals(listOf("3", "5"), dtos.map { it.id })
        assertEquals(listOf(null, BigDecimal("689.99")), dtos.map { it.toEntity(0).toDomain().price })
    }

    // Synthetic cases

    @Test
    fun `numeric string under price is a price`() {
        assertEquals(BigDecimal("12.50"), priceOf("""{"price":" 12.50 "}"""))
    }

    @Test
    fun `non numeric Price is no price`() {
        assertNull(priceOf("""{"Price":"about 400"}"""))
    }

    @Test
    fun `price null is no price`() {
        assertNull(priceOf("""{"price":null}"""))
    }

    @Test
    fun `price as object, array or boolean is no price`() {
        assertNull(priceOf("""{"price":{"amount":10}}"""))
        assertNull(priceOf("""{"price":[10]}"""))
        assertNull(priceOf("""{"price":true}"""))
    }

    @Test
    fun `lowercase price wins over Price`() {
        assertEquals(BigDecimal("1.00"), priceOf("""{"Price":"2.00","price":1.00}"""))
    }

    @Test
    fun `lowercase price null does not fall back to Price`() {
        assertNull(priceOf("""{"Price":"2.00","price":null}"""))
    }

    @Test
    fun `other casing like PRICE is used when price is missing`() {
        assertEquals(BigDecimal("3"), priceOf("""{"PRICE":3}"""))
    }

    @Test
    fun `empty data is no price`() {
        assertNull(priceOf("{}"))
    }

    @Test
    fun `missing name becomes empty`() {
        assertEquals("", dto(dataJson = null, name = null).toEntity(0).toDomain().name)
    }

    @Test
    fun `blank name is kept blank for the UI fallback`() {
        assertEquals("  ", dto(dataJson = null, name = "  ").toEntity(0).toDomain().name)
    }

    @Test
    fun `missing name and data in json parse with defaults`() {
        val parsed: ProductDto = json.decodeFromString("""{"id":"99","extra":1}""")

        assertNull(parsed.name)
        assertNull(parsed.data)
    }

    @Test
    fun `stored price string maps back to the same decimal`() {
        val entity = ProductEntity(
            id = "1",
            name = "Item",
            price = "389.99",
            dataJson = null,
            source = ProductSource.USER,
            position = 0,
        )

        assertEquals(BigDecimal("389.99"), entity.toDomain().price)
    }

    @Test
    fun `entity maps to a non favorite by default`() {
        assertFalse(dto(dataJson = null).toEntity(0).toDomain().isFavorite)
    }

    @Test
    fun `favorite flag passes through and keeps the other fields`() {
        val entity = ProductEntity(
            id = "7",
            name = "Item",
            price = "1849.99",
            dataJson = null,
            source = ProductSource.BUILT_IN,
            position = 6,
        )

        val product = entity.toDomain(isFavorite = true)

        assertTrue(product.isFavorite)
        assertEquals(entity.toDomain().copy(isFavorite = true), product)
        assertEquals("7", product.id)
        assertEquals("Item", product.name)
        assertEquals(BigDecimal("1849.99"), product.price)
    }

    @Test
    fun `product with favorite keeps the flag and all other fields`() {
        val entity = ProductEntity(
            id = "12",
            name = "Apple iPad Air",
            price = "419.99",
            dataJson = null,
            source = ProductSource.BUILT_IN,
            position = 11,
        )

        assertEquals(
            entity.toDomain(isFavorite = true),
            ProductWithFavorite(product = entity, isFavorite = true).toDomain(),
        )
        assertEquals(entity.toDomain(), ProductWithFavorite(product = entity, isFavorite = false).toDomain())
        assertTrue(ProductWithFavorite(product = entity, isFavorite = true).toDomain().isFavorite)
    }
}
