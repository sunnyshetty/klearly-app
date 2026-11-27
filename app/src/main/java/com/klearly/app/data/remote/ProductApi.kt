package com.klearly.app.data.remote

import com.klearly.app.data.remote.dto.CreateProductRequest
import com.klearly.app.data.remote.dto.ProductDto
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

interface ProductApi {
    /** The built-in catalog. Every call counts against the 50 requests a day. */
    @GET("objects")
    suspend fun getProducts(): List<ProductDto>

    /** Creates a new product. */
    @POST("objects")
    suspend fun createProduct(@Body request: CreateProductRequest): ProductDto

    /** Replaces [id] with [request]. Reuses the same request shape as [createProduct]. */
    @PUT("objects/{id}")
    suspend fun updateProduct(@Path("id") id: String, @Body request: CreateProductRequest): ProductDto

    /**
     * Deletes [id]. The response body (a small `{"message": "..."}`) is parsed
     * generically and discarded: only success/failure matters here.
     */
    @DELETE("objects/{id}")
    suspend fun deleteProduct(@Path("id") id: String): JsonObject
}
