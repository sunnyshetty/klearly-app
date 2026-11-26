package com.klearly.app.presentation.common

import androidx.annotation.StringRes
import com.klearly.app.R
import com.klearly.app.domain.error.ProductError

/** The one place a [ProductError] is mapped to the message the user sees. */
@StringRes
fun ProductError.messageRes(): Int = when (this) {
    ProductError.RateLimited -> R.string.error_rate_limited
    ProductError.ReadOnly -> R.string.error_item_read_only
    ProductError.NotFound -> R.string.error_not_found
    ProductError.Network -> R.string.error_network
    ProductError.Unknown -> R.string.error_unknown
}
