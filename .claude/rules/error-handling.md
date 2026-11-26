---
paths:
  - "app/src/**/*.kt"
---

# Error handling and cancellation

Errors are typed domain values, caught in exactly one place in the data layer.
`CancellationException` is never swallowed.

## Types (domain/error)

```kotlin
sealed interface ProductError {
    data object RateLimited : ProductError   // daily request limit reached
    data object ReadOnly : ProductError      // built-in item can't be edited or deleted
    data object NotFound : ProductError
    data object Network : ProductError       // offline, timeout, connection failure
    data object Unknown : ProductError       // anything else; always logged
}

sealed interface DataResult<out T> {
    data class Success<T>(val value: T) : DataResult<T>
    data class Failure(val error: ProductError) : DataResult<Nothing>
}
```

Add a new `ProductError` case only when the UI needs to react to it
differently. Each case has exactly one `error_…` string (see
`localized-strings.md`).

## Where errors are caught

- **Only in `safeApiCall` in `data.remote`.** Every Retrofit call goes through
  it. No other `try/catch` around network or database calls, anywhere.
- Its catch order is fixed:
  1. `CancellationException`: rethrow.
  2. `HttpException`: map the status code to a `ProductError`
     (404 → `NotFound`, 405 → `ReadOnly`, 429 → `RateLimited`, others →
     `Unknown`). Confirm these codes against recorded API responses before
     relying on them.
  3. `IOException`: `Network`.
  4. `Exception` (for example `SerializationException`): `Unknown`, logged
     with the exception.
- Never catch `Throwable` or `Error`. Out-of-memory and similar errors must
  crash.

## What returns what

- **Reads are not wrapped.** Room `Flow`s are returned as plain
  `Flow<List<Product>>` / `Flow<Product?>`. The screen always shows what is
  stored.
- **One-shot actions return `DataResult`:** refresh, create, update, delete.
  A failed refresh leaves the stored catalog on screen and shows the error on
  top of it, for example in a snackbar or banner.
- Repository interfaces declare `DataResult` in their signatures. They never
  throw for expected failures.

## In ViewModels

- Handle results with an exhaustive `when` over `DataResult` and
  `ProductError`. No `else` branch, so a new error case fails to compile until
  it is handled.
- Map each `ProductError` to a `@StringRes` in `presentation/common`, in one
  place, never inline in every ViewModel.
- No `try/catch`, `runCatching`, `Flow.catch` or `CoroutineExceptionHandler`
  in ViewModels. If one seems necessary, the error belongs in `safeApiCall`.

## Cancellation

- Never use `runCatching` or `Result.runCatching` in suspend code. They catch
  `CancellationException`.
- Any `catch (e: Exception)` in suspend code must rethrow
  `CancellationException` first. `safeApiCall` is the only expected place for
  this.
- Don't use `withTimeout` for network calls. Its `TimeoutCancellationException`
  is a `CancellationException` and would be rethrown instead of reported. Use
  OkHttp's timeouts, which surface as `IOException` → `Network`.
- Launch work in `viewModelScope`, never `GlobalScope`, so leaving a screen
  cancels its requests.

## Before finishing a change

```bash
grep -rnE 'runCatching|catch \(e: Throwable|GlobalScope|withTimeout' app/src/main/java
grep -rlnE 'try \{|\.catch \{|CoroutineExceptionHandler' app/src/main/java/com/klearly/app/presentation
grep -rln 'catch (' app/src/main/java/com/klearly/app/data | grep -v 'SafeApiCall.kt'
```

Every hit is a violation unless it has a comment saying why it is needed.
