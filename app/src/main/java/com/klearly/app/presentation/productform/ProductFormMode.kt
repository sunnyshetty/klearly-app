package com.klearly.app.presentation.productform

import androidx.annotation.StringRes
import com.klearly.app.R

/** Whether the product form creates a new product or edits the one with [Edit.productId]. */
sealed interface ProductFormMode {
    data object Create : ProductFormMode
    data class Edit(val productId: String) : ProductFormMode
}

/** The form's top bar title for this mode. */
@StringRes
internal fun ProductFormMode.titleRes(): Int = when (this) {
    ProductFormMode.Create -> R.string.product_form_title_create
    is ProductFormMode.Edit -> R.string.product_form_title_edit
}
