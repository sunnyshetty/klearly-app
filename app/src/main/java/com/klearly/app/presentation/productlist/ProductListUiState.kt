package com.klearly.app.presentation.productlist

import androidx.annotation.StringRes
import com.klearly.app.domain.model.Product
import kotlin.time.Instant

data class ProductListUiState(
    val products: List<Product> = emptyList(),
    val isLoading: Boolean = true,        // until Room's first emission
    // Also true during the startup staleness check, even when it makes no request.
    val isRefreshing: Boolean = false,
    val lastUpdated: Instant? = null,
    @StringRes val errorMessage: Int? = null,  // shown once, then cleared
    val pendingDeleteProduct: Product? = null, // drives the confirmation dialog
    val isDeleting: Boolean = false,
)
