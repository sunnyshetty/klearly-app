package com.klearly.app.presentation.navigation

import androidx.navigation3.runtime.NavKey
import com.klearly.app.presentation.productform.ProductFormMode

/**
 * Opens the product form for [productId] (null to create). Ignored while a
 * form is already on top, so a quick second tap opens only one form.
 */
internal fun MutableList<NavKey>.openProductForm(productId: String?) {
    if (lastOrNull() is ProductFormKey) return
    add(ProductFormKey(productId))
}

/** Removes the top entry, but never the root, so the screen never goes blank. */
internal fun MutableList<NavKey>.navigateBack() {
    if (size > 1) removeAt(lastIndex)
}

internal fun ProductFormKey.toMode(): ProductFormMode =
    productId?.let(ProductFormMode::Edit) ?: ProductFormMode.Create
