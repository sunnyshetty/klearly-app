package com.klearly.app.domain.error

sealed interface DataResult<out T> {
    data class Success<T>(val value: T) : DataResult<T>
    data class Failure(val error: ProductError) : DataResult<Nothing>
}
