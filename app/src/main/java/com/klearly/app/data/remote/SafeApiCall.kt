package com.klearly.app.data.remote

import com.klearly.app.domain.error.DataResult
import com.klearly.app.domain.error.ProductError
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import timber.log.Timber
import java.io.IOException

/**
 * The only catch point in `data`. Runs [block] and turns its failures into a
 * [ProductError], in the order fixed by `error-handling.md`. Cancellation is
 * always rethrown.
 */
suspend fun <T> safeApiCall(block: suspend () -> T): DataResult<T> =
    try {
        DataResult.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HttpException) {
        DataResult.Failure(e.toProductError())
    } catch (e: IOException) {
        DataResult.Failure(ProductError.Network)
    } catch (e: Exception) {
        Timber.e(e, "Unexpected API failure")
        DataResult.Failure(ProductError.Unknown)
    }

// 429 and 405 are not confirmed against real responses (see the product-catalog spec).
private fun HttpException.toProductError(): ProductError = when (code()) {
    404 -> ProductError.NotFound
    405 -> ProductError.ReadOnly
    429 -> ProductError.RateLimited
    else -> {
        Timber.e(this, "Unexpected HTTP status ${code()}")
        ProductError.Unknown
    }
}
