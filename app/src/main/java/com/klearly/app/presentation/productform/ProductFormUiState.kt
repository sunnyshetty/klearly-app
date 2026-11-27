package com.klearly.app.presentation.productform

import androidx.annotation.StringRes

data class ProductFormUiState(
    val name: String = "",
    val price: String = "",
    @StringRes val nameError: Int? = null,
    @StringRes val priceError: Int? = null,
    val isSaving: Boolean = false,
    val isSaveEnabled: Boolean = false,
    val success: Boolean = false,
    @StringRes val generalError: Int? = null,
    val notFound: Boolean = false,
    val isDeleting: Boolean = false,
    val showDeleteConfirmation: Boolean = false,
)
