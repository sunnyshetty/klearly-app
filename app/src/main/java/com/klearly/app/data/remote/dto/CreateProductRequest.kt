package com.klearly.app.data.remote.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Request for `POST /objects`.
 *
 * [data] is a free-form object where we put the price.
 */
@Serializable
data class CreateProductRequest(
    val name: String,
    val data: JsonObject,
)
