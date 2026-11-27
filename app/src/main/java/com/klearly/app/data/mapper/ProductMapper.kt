package com.klearly.app.data.mapper

import com.klearly.app.data.local.ProductEntity
import com.klearly.app.data.local.ProductSource
import com.klearly.app.data.local.ProductWithFavorite
import com.klearly.app.data.remote.dto.ProductDto
import com.klearly.app.domain.model.Product
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

private const val PRICE_KEY = "price"

/** Maps an API item to a row at [position]. Default source is [ProductSource.BUILT_IN]. */
fun ProductDto.toEntity(
    position: Int,
    source: ProductSource = ProductSource.BUILT_IN
): ProductEntity = ProductEntity(
    id = id,
    name = name ?: "",
    price = data?.price()?.toPlainString(),
    dataJson = data?.toString(),
    source = source,
    position = position,
)

fun ProductEntity.toDomain(isFavorite: Boolean = false): Product = Product(
    id = id,
    name = name,
    price = price?.toBigDecimalOrNull(),
    isFavorite = isFavorite,
)

fun ProductWithFavorite.toDomain(): Product = product.toDomain(isFavorite)

/**
 * The price rule: the value of `price`, or if that key is missing, of the first
 * key that equals `price` ignoring case (covers `Price`). A JSON number or a
 * string that parses as a decimal after trimming is a price; anything else is
 * no price. A missing price is never an error.
 */
internal fun JsonObject.price(): BigDecimal? {
    val value = this[PRICE_KEY]
        ?: entries.firstOrNull { it.key.equals(PRICE_KEY, ignoreCase = true) }?.value
    return value?.toDecimalOrNull()
}

private fun JsonElement.toDecimalOrNull(): BigDecimal? {
    // Objects, arrays and null are no price. Booleans fail to parse below.
    if (this !is JsonPrimitive || this is JsonNull) return null
    return content.trim().toBigDecimalOrNull()
}
