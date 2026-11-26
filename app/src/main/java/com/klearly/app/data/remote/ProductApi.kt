package com.klearly.app.data.remote

import com.klearly.app.data.remote.dto.ProductDto
import retrofit2.http.GET

interface ProductApi {
    /** The built-in catalog. Every call counts against the 50 requests a day. */
    @GET("objects")
    suspend fun getProducts(): List<ProductDto>
}
