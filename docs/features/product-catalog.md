# Product catalog

- **Status:** in progress
- **Slug:** `product-catalog` (this file is `docs/features/product-catalog.md`)
- **Request:** "show the product catalog from the API, stored in Room so it still shows offline"

## Summary

The app opens on a list of the products from `GET /objects`, showing each
product's name and price. The list is stored in Room, so it shows
immediately on every launch and still works offline. The app only calls the
API when there is no stored catalog, when the stored one is older than 24
hours, or when the user pulls to refresh, because the API allows 50 requests
a day. Rate limits, connection failures and the API's inconsistent `data`
map get clear messages and never crash the app.

This is the first feature. It creates the domain, data, presentation and DI
layers that `architecture.md` describes. None of them exist yet: the app is
currently `MainActivity` plus a placeholder `presentation/App.kt`.

## Acceptance criteria

- **AC-1:** Given a first launch with a connection, when the app opens, then
  a loading indicator shows, followed by the 13 products from the API in the
  order the API returns them, each with its name and price.
- **AC-2:** Given products with inconsistent `data`, when the list shows,
  then a numeric `price` shows as a price (Apple iPhone 11 → 389.99), a
  string `Price` also shows as a price (Apple iPad Air, 64 GB → 419.99), and
  a product with no price key, a price that isn't a number, or `data: null`
  shows "No price" (Google Pixel 6 Pro, Apple iPhone 12 Mini). No product is
  dropped because of its `data`.
- **AC-3:** Given a catalog stored less than 24 hours ago, when the app is
  opened again (also after a restart or rotation), then the stored catalog
  shows right away and the app makes no network request.
- **AC-4:** Given a catalog stored 24 hours ago or more, when the list
  opens, then the stored catalog shows right away and the app refreshes it
  once in the background. After a successful refresh the list and the
  "Last updated" time change.
- **AC-5:** Given the list is showing, when the user pulls to refresh, then
  the app makes exactly one request, shows a refresh indicator while it
  runs, and updates the list and the "Last updated" time when it succeeds.
  Pulling again while a refresh is running starts no second request.
- **AC-6:** Given a stored catalog and no connection (or a timeout), when a
  refresh runs, then the stored catalog stays on screen, the "Last updated"
  time is visible, and the message `error_network` shows in a snackbar.
- **AC-7:** Given no stored catalog and no connection, when the app opens,
  then it shows `error_network` with a Retry button instead of an empty
  list. Tapping Retry makes one new request and shows the list when it
  succeeds.
- **AC-8:** Given the daily request limit is reached (HTTP 429), when a
  refresh runs, then the stored catalog stays on screen and the message
  `error_rate_limited` shows. The app does not retry on its own.
- **AC-9:** Given any other failure (HTTP 5xx, any other status, a body that
  isn't valid JSON), when a refresh runs, then the stored catalog stays on
  screen, `error_unknown` shows, the error is logged, and the app does not
  crash.
- **AC-10:** Given stored products marked as user-created (`source = USER`,
  written by later features), when a refresh replaces the catalog, then the
  built-in products are replaced and the user-created ones are kept. (No UI
  creates them yet; a test checks this.)
- **AC-11:** Given a product whose name is missing or blank, when the list
  shows, then the row shows "Unnamed product" instead of an empty row.
- **AC-12:** Given the user leaves the app while a refresh runs, then the
  request is cancelled and no error message shows for it.
- **AC-13:** The README explains how prices are read from the `data` map,
  when the catalog is fetched, and what the user sees when the request
  limit is reached or the device is offline.

## Out of scope

- Product detail, create, edit and delete screens, and `GET /objects?id=…`.
  The `source` column, the stored raw `data` JSON and the `ReadOnly` /
  `NotFound` error cases are there so those features don't need a schema or
  error-type change, but nothing here uses them.
- Showing the other `data` attributes (color, capacity, …) in the list. They
  are stored as raw JSON in Room for the detail feature.
- Navigation Compose: there is one screen, so `App` shows the list directly.
  Navigation is added with the detail feature.
- Search, filtering, sorting options, paging, images.
- A currency symbol, since the API gives none (decided: prices show as a
  plain number, see Presentation).
- Background sync (WorkManager) and network-state monitoring. Offline is
  detected when a request fails.
- A custom theme. `MainActivity` keeps the default `MaterialTheme`.
- `data.fake` repositories. Previews use sample `Product` values and the
  ViewModel tests use a fake in test sources (presentation may not import
  `data.*`).
- Instrumented (`androidTest`) tests and Room migrations. This is schema
  version 1. Later schema changes need a migration (see Red flags).

## Design

### Domain (`com.klearly.app.domain…`)

- `domain/model/Product.kt`: `data class Product(val id: String, val name:
  String, val price: BigDecimal?)`. `name` may be blank, and the UI shows the
  fallback. `price` is `null` when the API gives no usable price.
  `java.math.BigDecimal` keeps `389.99` exact. It is plain JVM, not Android.
- `domain/error/ProductError.kt` and `domain/error/DataResult.kt`: exactly as
  in `error-handling.md`, with all five cases (`RateLimited`, `ReadOnly`,
  `NotFound`, `Network`, `Unknown`). This feature can only produce
  `RateLimited`, `Network` and `Unknown` from the list call, but adding the
  other cases now means the later edit/delete features don't hit the
  "`ProductError` change" red flag.
- `domain/repository/ProductRepository.kt`:
  ```kotlin
  interface ProductRepository {
      fun observeProducts(): Flow<List<Product>>
      fun observeLastUpdated(): Flow<Instant?>        // kotlin.time.Instant
      suspend fun refresh(): DataResult<Unit>         // always calls the API
      suspend fun refreshIfStale(): DataResult<Unit>  // calls the API only if empty or stale
  }
  ```
- No use cases. Each ViewModel action is one repository call.

### Data (`com.klearly.app.data…`)

- `data/remote/ProductApi.kt`: Retrofit interface with
  `@GET("objects") suspend fun getProducts(): List<ProductDto>`.
- `data/remote/dto/ProductDto.kt`: `@Serializable data class
  ProductDto(val id: String, val name: String? = null, val data: JsonObject?
  = null)`. `data` stays raw, as the architecture rule says. Json config:
  `ignoreUnknownKeys = true`.
- `data/remote/SafeApiCall.kt`: `suspend fun <T> safeApiCall(block:
  suspend () -> T): DataResult<T>`, the only `catch` in
  `data`, in the fixed order from `error-handling.md`: rethrow
  `CancellationException`, then `HttpException` (404 → `NotFound`,
  405 → `ReadOnly`, 429 → `RateLimited`, else `Unknown`), then `IOException`
  → `Network`, then `Exception` → `Unknown`, logged. `Unknown` from HTTP is
  logged too, with its status code.
  - Decided: 429 and 405 stay as `error-handling.md` says, although they
    are not confirmed against real responses (confirming 429 would take
    more than 50 requests). Tests use synthetic MockWebServer responses
    that are labelled as synthetic. If a real rate-limit response uses
    another code, it shows `error_unknown` without crashing. That response
    is then recorded and the mapping fixed as a `chore`.
- Logging: `safeApiCall` logs through `Timber.e(...)` directly; there is no
  logger interface (`ErrorLogger.kt` is removed). Timber is a no-op when no
  tree is planted, so JVM unit tests don't hit the unmocked
  `android.util.Log`. Logging is not asserted in tests: they cover the
  behaviour (the `DataResult` for each error, nothing written on failure),
  and the "unexpected errors are logged" rule from `error-handling.md` is
  enforced by code review.
- `data/mapper/ProductMapper.kt`, where the inconsistent `data` map is
  normalized:
  - `ProductDto.toEntity(position: Int): ProductEntity`,
    `ProductEntity.toDomain(): Product`.
  - **Price rule:** take the value of the key `price`. If that key is
    missing, use the first key that equals `price` ignoring case (covers
    `Price`). A JSON number, or a string that parses as a decimal after
    trimming, becomes a `BigDecimal`. Anything else (missing key, `null`,
    non-numeric string, object, array, boolean) means no price. `data: null`
    means no price. A missing price is never an error.
  - Missing `name` → `""`.
  - The raw `data` object is stored as a JSON string (`null` when `data` is
    `null`) for the later detail screen.
- `data/local/ProductEntity.kt`: table `products`. Columns: `id` TEXT PK,
  `name` TEXT, `price` TEXT? (normalized decimal string, e.g. `"389.99"`),
  `data_json` TEXT?, `source` TEXT (`BUILT_IN` | `USER`, the
  `ProductSource` enum stored by name, which Room supports without a
  converter), `position` INTEGER (index in the last API response).
  Decided: the list shows products in the order the API returns them,
  using `position`.
- `data/local/ProductSource.kt`: `enum class ProductSource { BUILT_IN, USER }`
  (data layer only; the domain doesn't need it yet).
- `data/local/CatalogSyncEntity.kt`: table `catalog_sync`, single row
  (`id` = 0, `last_refreshed_at` INTEGER epoch millis).
- `data/local/CatalogDao.kt`:
  - `observeProducts(): Flow<List<ProductEntity>>`, ordered by `source`
    (`BUILT_IN` first), then `position`, then `id`
  - `observeLastRefreshedAt(): Flow<Long?>`
  - `getLastRefreshedAt(): Long?`, `countBySource(source): Int`
  - `@Transaction suspend fun replaceBuiltIn(products: List<ProductEntity>,
    refreshedAt: Long)`: deletes rows with `source = BUILT_IN`, upserts the
    new ones, writes the timestamp, all in one transaction. `USER` rows are
    not touched. (`GET /objects` returns only built-in items, so the
    response never contains user-created ones.)
- `data/local/KlearlyDatabase.kt`: `@Database(entities = [ProductEntity,
  CatalogSyncEntity], version = 1, exportSchema = true)`. The schema is
  exported to `app/schemas/` and committed. No
  `fallbackToDestructiveMigration`, because it would wipe user-created
  products.
- `data/repository/OfflineFirstProductRepository.kt`: implements
  `ProductRepository`. Constructor: `ProductApi`, `CatalogDao`, `Clock`
  (`kotlin.time.Clock`), `maxAge: Duration = 24.hours`.
  - `observeProducts` / `observeLastUpdated`: map the DAO flows.
  - `refresh()`: `safeApiCall { api.getProducts() }`. On success, map with
    positions and call `replaceBuiltIn(…, clock.now())`. On failure, return
    the failure and leave Room untouched (the timestamp too).
  - `refreshIfStale()`: calls `refresh()` only when there are no `BUILT_IN`
    rows, no timestamp, or `now - lastRefreshedAt >= maxAge`. Otherwise
    returns `Success(Unit)` without a request.
  - Decided: the catalog is stale 24 hours after the last successful
    refresh. The built-in items rarely change and the request limit resets
    every 24 h. Pull-to-refresh is always available.

### Presentation (`com.klearly.app.presentation…`)

- `presentation/common/ProductErrorMessages.kt`: `@StringRes fun
  ProductError.messageRes(): Int`, an exhaustive `when` with no `else`, the
  only place errors map to strings.
- `presentation/productlist/ProductListUiState.kt`:
  ```kotlin
  data class ProductListUiState(
      val products: List<Product> = emptyList(),
      val isLoading: Boolean = true,        // until Room's first emission
      val isRefreshing: Boolean = false,
      val lastUpdated: Instant? = null,
      @StringRes val errorMessage: Int? = null,  // shown once, then cleared
  )
  ```
- `presentation/productlist/ProductListViewModel.kt`: takes
  `ProductRepository`. Combines `observeProducts()` and
  `observeLastUpdated()` with the local refresh/error state into
  `StateFlow<ProductListUiState>` (`stateIn(viewModelScope,
  WhileSubscribed(5_000), …)`). In `init` it calls `refreshIfStale()` once,
  so rotation (same ViewModel) makes no new request. `onRefresh()` /
  `onRetry()` call `refresh()` and are ignored while `isRefreshing` is true.
  `isRefreshing` is true during any refresh, including the startup
  `refreshIfStale()` from `init`, even when that check makes no request.
  This keeps a second request from starting while one runs, and lets the
  screen show a loader on first launch.
  `onErrorShown()` clears the message. Results are handled with an
  exhaustive `when`. No `try/catch`.
- `presentation/productlist/ProductListScreen.kt`:
  - `ProductListRoute()` gets the ViewModel with `koinViewModel()` and
    collects state with `collectAsStateWithLifecycle()`.
  - `ProductListScreen(state, onRefresh, onRetry, onErrorShown)` is
    stateless. It has a `Scaffold` with a top app bar (`product_list_title`),
    `PullToRefreshBox` around a `LazyColumn` (key = `id`), and a "Last
    updated" line above the list. Decided: each row shows only the name
    (or `product_list_unnamed`) and the price. The other attributes wait
    for the detail screen. Decided: the price is the number in the device
    locale with 2 decimals and no currency symbol ("389.99" / "389,99"),
    or `product_list_price_missing` ("No price") when there is none.
    Errors show in a `SnackbarHost`.
  - Other states: a centered progress indicator when `products` is empty
    and `isLoading || isRefreshing`, and a full-screen message
    (`errorMessage`) with a Retry button when `products` is empty,
    `isLoading` and `isRefreshing` are false, and `errorMessage` is not
    null.
  - Empty state: when `products` is empty, `isLoading` and `isRefreshing`
    are false, and `errorMessage` is null, the screen shows
    `product_list_empty` ("No products yet") and a `common_refresh` button
    that calls `onRefresh` (the same refresh as pull-to-refresh and Retry,
    ignored while one runs). It sits inside the `PullToRefreshBox`, so
    pulling works too.
  - Order of precedence: Loading, then full-screen error, then empty, then
    the list.
  - `onErrorShown()` is called only after the snackbar has been shown (when
    products are stored), never for the full-screen error, or the Retry
    screen would be cleared.
  - `@Preview`s for content, loading, empty-with-error, refreshing and empty, using
    sample `Product` values.
- `presentation/App.kt`: shows `ProductListRoute()` instead of the
  placeholder text.

### DI (`com.klearly.app.di`) and app entry

- `di/NetworkModule.kt`: `Json`, `OkHttpClient` (connect/read/write timeouts
  of 15 s, so timeouts surface as `IOException` → `Network`;
  `retryOnConnectionFailure(false)`, so OkHttp never replays a dropped
  request against the 50-a-day budget), `Retrofit`
  with base URL `https://api.restful-api.dev/` and the kotlinx.serialization
  converter, `ProductApi`.
- `di/DatabaseModule.kt`: `KlearlyDatabase` (`klearly.db`), `CatalogDao`.
- `di/RepositoryModule.kt`: `Clock.System`, `ProductRepository` →
  `OfflineFirstProductRepository`.
- `di/ViewModelModule.kt`: `ProductListViewModel`.
- `KlearlyApplication.kt` (in `com.klearly.app`): `startKoin` with the four
  modules, and `Timber.plant(Timber.DebugTree())` only when
  `BuildConfig.DEBUG`. Release builds plant no tree for now.
- `AndroidManifest.xml`: `android:name=".KlearlyApplication"` and the
  `INTERNET` permission.

### Data flow

`GET /objects` → `ProductDto` (raw `data`) → mapper normalizes the price →
`ProductEntity` rows written to Room in one transaction with the refresh time
→ `CatalogDao` flows → repository maps them to `Product` / `Instant?` →
ViewModel combines them into `ProductListUiState` → screen. The screen never
waits on the network: it shows whatever Room holds, and a refresh only
changes what Room holds.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| No connection, DNS failure, timeout | `Network` | snackbar `error_network`. With nothing stored: full-screen `error_network` + `common_retry` |
| HTTP 429 (daily limit; code unconfirmed, see SafeApiCall in Design) | `RateLimited` | snackbar `error_rate_limited` (full screen + Retry when nothing stored) |
| HTTP 5xx, other status, invalid JSON, unexpected shape | `Unknown` (logged) | snackbar `error_unknown` (full screen + Retry when nothing stored) |
| HTTP 404 (not expected from the list call) | `NotFound` | `error_not_found` |
| HTTP 405 (not expected from the list call) | `ReadOnly` | `error_item_read_only` |
| Item without a price, `Price` as a string, `data: null` | none, normalized in the mapper | the price, or `product_list_price_missing` |
| Item with a missing or blank name | none | `product_list_unnamed` |
| Refresh cancelled (user leaves the app) | none, `CancellationException` rethrown | nothing |

## Red flags

| Red flag | Handling |
|---|---|
| New dependency, version catalog and Gradle changes | Three dependency-only steps (1–3). App: `org.jetbrains.kotlinx:kotlinx-serialization-json`, Kotlin serialization plugin (`org.jetbrains.kotlin.plugin.serialization`, `version.ref = "kotlin"`), `com.squareup.retrofit2:retrofit` + `converter-kotlinx-serialization` (Retrofit 3), `com.squareup.okhttp3:okhttp` (the existing `okhttp` key is lowered from 5.5.1 to 5.4.0, the newest OkHttp whose okhttp-android AAR builds with compileSdk 36 (5.5.x needs compileSdk 37); this also moves the mockwebserver3 test dependency to 5.4.0 so the two stay matched), `androidx.room:room-runtime` + `room-ktx` + `room-compiler` (KSP), the `com.google.devtools.ksp` and `androidx.room` plugins, `io.insert-koin:koin-android` + `koin-androidx-compose`, `androidx.lifecycle:lifecycle-runtime-compose` + `lifecycle-viewmodel-compose`, `com.jakewharton.timber:timber` (added by a separate `chore` commit that replaces `ErrorLogger`; version as chosen in that chore). Test-only: `org.robolectric:robolectric`, `androidx.test:core`, `io.insert-koin:koin-test`. Each step pins the newest version that resolves and builds with compileSdk 36, AGP 9.0.1 and Kotlin 2.4.10, and names the versions in its commit message. Gradle: `testOptions.unitTests.isIncludeAndroidResources = true` (Robolectric), `room { schemaDirectory("$projectDir/schemas") }`, and (in step 11) `buildFeatures { buildConfig = true }` in `app/build.gradle.kts`, needed for `BuildConfig.DEBUG` when planting the `DebugTree`, because AGP 9 doesn't generate `BuildConfig` by default. |
| KSP with Kotlin 2.4.10 / AGP 9 built-in Kotlin (unverified) | Step 2 adds only Room + KSP and must prove it with a throwaway check: `assembleDebug` with the KSP and Room plugins applied, plus a local, uncommitted `@Entity`/`@Dao`/`@Database` compile check that is deleted before the commit. Decided: use the newest KSP release that declares Kotlin 2.4 support. If none builds, the step stops with `ESCALATE`. The preferred fallback is Room with the `com.android.legacy-kapt` plugin, which leaves the toolchain alone, rather than pinning Kotlin to an older version. |
| Room schema change | New database `KlearlyDatabase` version 1 with tables `products` and `catalog_sync`. No migration needed for version 1. The schema JSON is exported to `app/schemas/1.json` and committed so later versions can add tested migrations. No destructive fallback. |
| DTO field / API path | New `ProductDto` (`id`, `name`, raw `data`) and path `objects`. Parsing is tested against the recorded `GET /objects` response. |
| New network calls | Only `GET /objects`. It runs on first launch (empty database), when the last successful refresh is 24 h old or more, on pull-to-refresh, and on Retry. It never runs on rotation or when the screen is shown again within 24 h. **Typical session:** 1 request on the first launch, then 0 per launch within 24 h, plus 1 per pull-to-refresh. No automatic retries: the app never retries on its own, and the production `OkHttpClient` sets `retryOnConnectionFailure(false)` so OkHttp doesn't replay a GET whose connection dropped. |
| `ProductError` / `DataResult` | Created for the first time, exactly as in `error-handling.md`, with all five cases. |
| DI wiring | New `di/` modules and `KlearlyApplication` in step 11. A Koin `verify()` test checks the graph. |
| ViewModel / UI state logic | New `ProductListViewModel`, covered by ViewModel tests. |
| Real API requests while building | **0.** Tests use MockWebServer with the two responses already recorded (`GET /objects`, `GET /objects?id=3&id=5`), copied into `app/src/test/resources/fixtures/` in step 5. Error responses (429, 404, 405, 500, invalid JSON, disconnect) are synthetic MockWebServer responses and are named as synthetic in the tests. The final manual check on a device makes about **2** real requests (first launch, one pull-to-refresh). The offline check uses airplane mode and makes none. |

## Strings

Added to `app/src/main/res/values/strings.xml`, grouped by screen:

```xml
<!-- Common -->
<string name="common_retry">Retry</string>
<string name="common_refresh">Refresh</string>

<!-- Errors -->
<string name="error_network">Can\'t reach the server. Check your connection and try again.</string>
<string name="error_rate_limited">The daily request limit has been reached. Try again later.</string>
<string name="error_unknown">Something went wrong. Try again later.</string>
<string name="error_not_found">This product doesn\'t exist anymore.</string>
<string name="error_item_read_only">This product can\'t be changed.</string>

<!-- Product list -->
<string name="product_list_title">Products</string>
<string name="product_list_last_updated">Last updated %1$s</string>
<string name="product_list_price_missing">No price</string>
<string name="product_list_unnamed">Unnamed product</string>
<string name="product_list_loading_cd">Loading products</string>
<string name="product_list_empty">No products yet</string>
```

`product_list_last_updated` gets a relative time ("5 minutes ago") from
`DateUtils.getRelativeTimeSpanString`, resolved in the composable.

## Tests

- **Domain:** no logic of its own. It is covered through the data and
  presentation tests.
- **Data:**
  - `data/mapper/ProductMapperTest`: parses the recorded
    `fixtures/objects_list.json` and checks all 13 prices. `price` number
    (ids 4–7), `Price` string (ids 12, 13), no price key (1, 3, 8–11) and
    `data: null` (2) → AC-2. Synthetic cases: numeric string under `price`,
    non-numeric `Price`, `price: null`, `price` as an object, both `price` and
    `Price` present (lowercase wins), missing/blank `name` → AC-2, AC-11.
    Positions follow the response order → AC-1.
  - `data/remote/SafeApiCallTest` (MockWebServer, `ProductApi` built like in
    `NetworkModule`): 200 with the recorded list → 13 DTOs (AC-1); recorded
    `objects_by_id.json` parses too; synthetic 429 → `RateLimited` (AC-8);
    500 and invalid JSON → `Unknown` (AC-9); 404 → `NotFound`;
    405 → `ReadOnly`; disconnect at start → `Network` (AC-6); a cancelled
    call rethrows `CancellationException` and returns no `Failure` (AC-12).
  - `data/local/CatalogDaoTest` (Robolectric, in-memory Room). Decided:
    DAO tests run as JVM unit tests with Robolectric (test-only), so
    `scripts/verify.sh` checks the "keep user-created products" SQL, not
    `androidTest`.
    `replaceBuiltIn` replaces `BUILT_IN` rows and keeps `USER` rows (AC-10).
    It also checks ordering by position (AC-1) and that the timestamp is
    written in the same transaction (AC-3, AC-4).
  - `data/repository/OfflineFirstProductRepositoryTest` (MockWebServer +
    in-memory Room + a fixed `Clock`): `refreshIfStale` on an empty database
    makes 1 request (AC-1). Fresh data makes 0 requests, checked with
    `server.requestCount` (AC-3). Data 24 h old makes 1 request (AC-4).
    `refresh` always makes 1 request (AC-5). A failed refresh (429, 500,
    disconnect) leaves rows and timestamp unchanged and returns the matching
    `Failure` (AC-6, AC-8, AC-9).
- **Presentation:**
  - `presentation/common/ProductErrorMessagesTest`: each `ProductError` maps
    to its own `error_…` string (AC-6, AC-8, AC-9).
  - `presentation/productlist/ProductListViewModelTest` uses
    `FakeProductRepository` (test sources, same package), Turbine and
    `StandardTestDispatcher` as Main. It checks:
    - `isLoading` until the first emission, then the products (AC-1)
    - `init` calls `refreshIfStale` exactly once (AC-3, AC-4)
    - `onRefresh` sets `isRefreshing` and calls `refresh` once; a second
      `onRefresh` while running makes no second call (AC-5)
    - each failure sets the matching `errorMessage` and keeps the products
      (AC-6, AC-8, AC-9), and `onErrorShown` clears it
    - an empty store with a failure shows the retry state, and `onRetry`
      calls `refresh` (AC-7)
  - `presentation/productlist/ProductListScreenTest`: the `content()`
    helper returns `Empty` when `products` is empty, `isLoading` and
    `isRefreshing` are false, and `errorMessage` is null. Loading and the
    full-screen error still take priority over `Empty`.
- **DI:** `di/KoinModulesTest`: Koin `verify()` on the four modules.

## Manual check

On an emulator or device. This makes about 2 real requests.

1. Fresh install, online: loading, then 13 products, "Last updated just now".
   The iPhone 11 shows 389.99, the iPad Air 64 GB shows 419.99 and the Pixel
   6 Pro shows "No price" (AC-1, AC-2).
2. Rotate, then kill and reopen the app: the list shows instantly. Check
   Logcat / App Inspection → Network to confirm there's no new request
   (AC-3).
3. Pull to refresh once: the indicator shows and the time updates (AC-5).
4. Airplane mode, pull to refresh: the list stays, the snackbar shows
   `error_network` and the "Last updated" time is unchanged (AC-6).
5. Airplane mode, clear the app data, open it: the error and Retry show.
   Turn airplane mode off and tap Retry: the list loads (AC-7). (This uses 1
   extra request. Skip it if the daily budget is tight; the ViewModel test
   covers it.)
6. Check the layout at large font size and in dark mode. Check that
   TalkBack reads the loading indicator.
7. Read the README section (AC-13).

AC-4, AC-8, AC-10, AC-11 and AC-12 are covered by tests only. AC-9's
outcome (catalog kept, `error_unknown`, no crash) is covered by tests, and
its "the error is logged" part is checked in code review (see Logging in
Design). They can't be triggered on a device without spending requests or
waiting 24 h.

## Implementation steps

Each step builds, passes `scripts/verify.sh` and is one commit.

1. **Add kotlinx.serialization, Retrofit and OkHttp** (`build`):
   `gradle/libs.versions.toml` (new entries, and the existing `okhttp`
   version lowered from 5.5.1 to 5.4.0, the newest OkHttp whose
   okhttp-android AAR builds with compileSdk 36 (5.5.x needs compileSdk 37);
   this also moves the mockwebserver3 test dependency to 5.4.0 so the two
   stay matched), root `build.gradle.kts` (serialization plugin
   `apply false`), `app/build.gradle.kts`. Dependencies only. Confirm they
   resolve and `assembleDebug` passes.
2. **Add Room with KSP and Robolectric** (`build`): catalog entries for
   Room, KSP, the Room Gradle plugin, Robolectric and `androidx.test:core`.
   Also `room { schemaDirectory(…) }` and
   `unitTests.isIncludeAndroidResources = true`. Prove KSP runs with Kotlin
   2.4.10 and AGP 9 built-in Kotlin (see Red flags). Stop with `ESCALATE` if
   it doesn't. Dependencies only.
3. **Add Koin and lifecycle Compose** (`build`): `koin-android`,
   `koin-androidx-compose`, `lifecycle-runtime-compose`,
   `lifecycle-viewmodel-compose`, and test-only `koin-test`. Dependencies
   only.
4. **Add product domain model, errors and repository interface** (`feat`):
   `domain/model/Product.kt`, `domain/error/ProductError.kt`,
   `domain/error/DataResult.kt`, `domain/repository/ProductRepository.kt`.
   No tests (no logic). It builds and passes the domain import checks.
5. **Add product DTO and price normalization** (`feat`): copy the recorded
   fixtures from the scratchpad
   (`/private/tmp/claude-501/-Users-sunilshetty--claude-spares-spare-wKyuhR/3f9e1dca-94be-4444-9910-20f0a59a6eb3/scratchpad/fixtures/list.json`
   → `app/src/test/resources/fixtures/objects_list.json`, `byid.json` →
   `objects_by_id.json`, unchanged). The scratchpad is temporary, so do this
   first in this step. Add `data/remote/dto/ProductDto.kt`,
   `data/local/ProductEntity.kt`, `data/local/ProductSource.kt` (no
   database yet) and `data/mapper/ProductMapper.kt`, plus
   `ProductMapperTest`. Covers AC-2 and AC-11.
6. **Add product API and safeApiCall** (`feat`): `data/remote/ProductApi.kt`,
   `data/remote/SafeApiCall.kt` (logs with `Timber.e(...)`),
   `SafeApiCallTest`. Covers AC-1 (parsing), AC-6,
   AC-8, AC-9 and AC-12.
7. **Add Room database for the catalog** (`feat`):
   `data/local/CatalogSyncEntity.kt`, `data/local/CatalogDao.kt`,
   `data/local/KlearlyDatabase.kt`, exported `app/schemas/…/1.json`,
   `CatalogDaoTest`. Covers AC-10 and the order part of AC-1.
8. **Add offline-first product repository** (`feat`):
   `data/repository/OfflineFirstProductRepository.kt`,
   `OfflineFirstProductRepositoryTest`. Covers AC-3 to AC-6, AC-8 and AC-9
   at the data level.
9. **Add product list ViewModel** (`feat`):
   `presentation/common/ProductErrorMessages.kt`,
   `presentation/productlist/ProductListUiState.kt`,
   `presentation/productlist/ProductListViewModel.kt`, the error and common
   strings, `ProductErrorMessagesTest`, `ProductListViewModelTest` with a
   test-source `FakeProductRepository`. Covers AC-1 and AC-3 to AC-9.
10. **Add product list screen** (`feat`):
    `presentation/productlist/ProductListScreen.kt` (stateless
    `ProductListScreen`, `ProductListRoute`, previews; loading, full-screen
    error and `onErrorShown()` rules as in Design) and the product list
    strings. `App.kt` is not changed yet. Covers the UI of AC-1, AC-2, AC-5,
    AC-6, AC-7 and AC-11.
11. **Wire up Koin and show the catalog** (`feat`): `di/NetworkModule.kt`,
    `di/DatabaseModule.kt`, `di/RepositoryModule.kt`,
    `di/ViewModelModule.kt`, `di/AppModules.kt` (a shared `appModules`
    list that `KlearlyApplication` and `KoinModulesTest` both use),
    `KlearlyApplication.kt` (plants
    `Timber.DebugTree()` in debug builds only), `AndroidManifest.xml`
    (application name and `INTERNET`), `app/build.gradle.kts`
    (`buildFeatures { buildConfig = true }`),
    `app/src/test/resources/robolectric.properties`
    (`application=android.app.Application`, so Robolectric tests use a plain
    `Application` and don't start Koin through `KlearlyApplication`),
    `presentation/App.kt` (shows
    `ProductListRoute()`), `KoinModulesTest`, and
    `app/src/test/java/com/klearly/app/data/remote/SafeApiCallTest.kt` (its
    client uses `retryOnConnectionFailure(false)`, the disconnect test
    enqueues a single disconnect and asserts `server.requestCount == 1`).
    After this step the feature
    works end to end and the manual check can run.
12. **Document the catalog behaviour in the README** (`docs`): create
    `README.md` covering the price rule (the `price` / `Price` / missing /
    `null` cases with examples from the fixture), when the catalog is
    fetched (empty, 24 h, pull to refresh) and why (50 requests a day), what
    offline and rate-limited look like, and how the `source` column keeps
    user-created products. Covers AC-13.

## Open questions

None.
