package com.klearly.app.domain.model

import java.math.BigDecimal

/**
 * A product from the catalog.
 *
 * [name] may be blank; the UI shows a fallback. [price] is `null` when the API
 * gives no usable price. [isFavorite] is the on-device favorite mark; it never
 * comes from the API.
 */
data class Product(
    val id: String,
    val name: String,
    val price: BigDecimal?,
    val isFavorite: Boolean = false,
)
