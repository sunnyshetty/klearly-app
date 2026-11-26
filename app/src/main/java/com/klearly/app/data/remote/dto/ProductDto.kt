package com.klearly.app.data.remote.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * One item from `GET /objects`. [data] stays raw because its keys differ per
 * item (`price`, `Price`, missing, or `data: null`); the mapper normalizes it.
 */
@Serializable
data class ProductDto(
    val id: String,
    val name: String? = null,
    val data: JsonObject? = null,
)
