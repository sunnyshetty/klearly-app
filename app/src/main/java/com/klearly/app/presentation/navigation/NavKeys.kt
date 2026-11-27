package com.klearly.app.presentation.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable // verify:allow NavKeys must be @Serializable for rememberNavBackStack (Navigation 3)

/** The product list, the root of the back stack. */
@Serializable
data object ProductListKey : NavKey

/** The product form: creates a product when [productId] is null, otherwise edits that product. */
@Serializable
data class ProductFormKey(val productId: String? = null) : NavKey
