package com.klearly.app.domain.error

sealed interface ProductError {
    data object RateLimited : ProductError   // daily request limit reached
    data object ReadOnly : ProductError      // built-in item can't be edited or deleted
    data object NotFound : ProductError
    data object Network : ProductError       // offline, timeout, connection failure
    data object Unknown : ProductError       // anything else; always logged
}
