# Edit Product

- **Status:** done
- **Slug:** `edit-product` (this file is `docs/features/edit-product.md`)
- **Request:** "* feature to edit the form
  * a form pre-filled from product
  * api: PUT or PATCH https://api.restful-api.dev/objects/{id}"

## Summary

This feature turns the existing `ProductFormMode.Edit` inert placeholder into
a working edit flow: the form pre-fills Name and Price from the product
already stored in Room, and Save calls `PUT /objects/{id}` and writes the
result back into Room. It reuses the validation, saving UI and error
handling built for create.

## Acceptance criteria

- [x] **AC-1:** Given the user taps a product row, when the edit form opens,
  then the "Name" and "Price" fields are pre-filled with that product's
  stored name and price (price formatted to two decimals, for example
  `"12.99"`), both fields are enabled, and "Save" is enabled if the pre-filled
  values are already valid (non-blank name, positive price with ≤ 2
  decimals). No network request is made to open the form.
- [x] **AC-2:** Given the pre-filled edit form, the same validation as create
  applies: an empty/whitespace name shows "Name is required"; a non-positive
  price or one with more than two decimals shows "Enter a valid price (e.g.
  12.99)"; Save is disabled while either field is invalid.
- [x] **AC-3:** Given a valid edited form, when the user taps "Save", then the
  screen shows a progress indicator, both fields and Save become disabled,
  and the app calls `PUT /objects/{id}` with the current name and price.
- [x] **AC-4:** Given a successful save, when the API returns the updated
  product, then it is written into Room with the same `id`, keeping its
  existing favorite mark, source and catalog position, the app navigates
  back to the catalog, and the updated name/price are visible immediately
  there without a new `GET /objects` request.
- [x] **AC-5:** Given a network error, the daily rate limit (429), or any other
  API failure during save, then a snackbar shows the matching message
  (`error_network`, `error_rate_limited`, `error_unknown`), the progress
  indicator disappears, fields and Save are re-enabled, the user's edits are
  kept, and the catalog is unchanged.
- [x] **AC-6:** Given the user edits a built-in product and taps "Save", when
  the API responds 405, then a snackbar shows "This product can't be
  changed." (`error_item_read_only`), the form stays open with the user's
  edits, and the catalog is unchanged. The user can still back out normally.
- [x] **AC-7:** Given the edited product no longer exists in Room when the form
  opens (for example it was removed by a catalog refresh while the user was
  on the list), then the form shows "This product doesn't exist anymore."
  (`error_not_found`) instead of pre-filling, both fields stay empty and
  disabled, Save stays disabled, and no network request is made.
- [x] **AC-8:** Given a half-edited edit form, when the device is rotated (or the
  process is killed and restored), then the edited text, validation errors
  and the fact that the fields were already pre-filled (editing is not
  overwritten by a second pre-fill) are all preserved.
- [x] **AC-9:** Given the create form (`ProductFormMode.Create`), this feature
  changes none of its behaviour: AC-1 through AC-9 of `create-product.md`
  still pass unchanged.

## Out of scope

- Deleting products (a separate future feature, per the original request).
- Any special UI treatment for built-in/read-only products beyond the
  existing `error_item_read_only` snackbar on a failed save (AC-6): no
  banner, no disabled fields, no hiding of the edit entry point. See "Read-only
  products" under Design for the reasoning.
- Adding a user-created/`source` flag to the domain `Product` model.
  `product-form-entry.md` deferred this to "the edit feature"; this feature
  decides it isn't needed (see "Read-only products").
- Re-fetching the single product from the network (`GET /objects/{id}`): the
  pre-fill always comes from Room, which is already populated before the
  user can reach this screen.
- Changing `refresh`/`refreshIfStale`, favorites, or any other existing
  catalog behaviour.

## Design

### Read-only products (decision)

Decided: don't hide or disable the edit entry point for built-in products,
and don't show a notice before Save. `Product` carries no user-created flag
today (`product-form-entry.md` noted that adding one would be needed to
distinguish built-in rows in the UI), and every row already opens the edit
form (decided in that spec). Adding a `source` field to the domain model just
to show a notice is unnecessary work: `ProductError.ReadOnly` and
`error_item_read_only` already exist for exactly this case and were never
used until now. The simplest, already-available path is to let the user
edit and tap Save; a built-in product's `PUT` returns 405, `safeApiCall` maps
it to `ReadOnly`, and the form shows the existing message (AC-6). This is a
decision, not an open question.

### PUT vs PATCH (decision)

Decided: `PUT`. The form always has both a validated name and price before
Save is enabled (same as create), so every save is a full replacement of the
object, never a partial one — there's nothing a `PATCH` would do differently
here, and `PUT` matches full-replacement semantics directly. The request body
reuses `CreateProductRequest` (`name`, `data`) unchanged: the same shape sent
to `POST /objects` is sent to `PUT /objects/{id}`, just with the id in the
path instead of letting the API assign one.

### Domain (`com.klearly.app.domain…`)

- `ProductRepository`: add
  - `suspend fun getProduct(productId: String): Product?` — a one-shot read
    for pre-fill. No `DataResult`: it never calls the network (see
    "What returns what" in `error-handling.md`; this follows the existing
    `observeProducts()` precedent of plain reads).
  - `suspend fun updateProduct(productId: String, name: String, price: BigDecimal): DataResult<Product>`.
- No new `ProductError` case: `ReadOnly` and `NotFound` already exist and are
  already mapped by `safeApiCall` (405 → `ReadOnly`, 404 → `NotFound`) and by
  `presentation/common/ProductErrorMessages.kt`. No `DataResult`/`ProductError`
  shape change.

### Data (`com.klearly.app.data…`)

- `ProductApi`: add
  ```kotlin
  @PUT("objects/{id}")
  suspend fun updateProduct(@Path("id") id: String, @Body request: CreateProductRequest): ProductDto
  ```
  Reuses `CreateProductRequest` — no new DTO, no field change to an existing
  one.
- `CatalogDao`: add
  ```kotlin
  @Query("SELECT * FROM products WHERE id = :id")
  suspend fun getProductEntity(id: String): ProductEntity?
  ```
  A one-shot read by primary key, needed only inside `updateProduct` to carry
  forward the row's existing `position` and `source` (an `@Upsert` replaces
  the whole row, so both must be supplied). This is a new query method, not
  a schema or entity change: no column changes, no migration.
- `OfflineFirstProductRepository`:
  - `getProduct(productId)`: derived from the existing `observeProducts()`
    Flow with `.first { }`-style lookup
    (`observeProducts().map { it.find { p -> p.id == productId } }.first()`),
    so no new DAO query is needed for the read path, per the existing
    `dao.observeProducts()` query. (Only the *write* path needs
    `getProductEntity`, to preserve `position`/`source`.)
  - `updateProduct(productId, name, price)`: builds the same kind of
    `data` object as `createProduct`, calls
    `safeApiCall { api.updateProduct(productId, request) }`. On success,
    reads the existing row with `dao.getProductEntity(productId)` for its
    `position` and `source` (falling back to `0`/`BUILT_IN` if the row is
    unexpectedly gone, which cannot happen in the normal flow since the
    ViewModel already confirmed the product exists before enabling Save),
    maps the returned `ProductDto` with `toEntity(position, source)`, and
    `dao.upsertProducts(listOf(entity))`. The favorite mark lives in a
    separate `favorites` table keyed by `id` and is untouched. On failure,
    returns the `DataResult.Failure` unchanged; Room is not touched (same
    pattern as `refresh`).

### Presentation (`com.klearly.app.presentation…`)

- `ProductFormViewModel`:
  - Constructor becomes
    `ProductFormViewModel(mode: ProductFormMode, repository: ProductRepository, savedStateHandle: SavedStateHandle)`.
  - Adds a `KEY_PREFILLED` boolean in `savedStateHandle` (default `false`).
    In `init`, if `mode is ProductFormMode.Edit` and `KEY_PREFILLED` is not
    yet `true`, launches in `viewModelScope`:
    - `repository.getProduct(mode.productId)`:
      - `null` → sets `generalError.value = ProductError.NotFound.messageRes()`
        and a new `notFound` state flag (so the UI can keep Save disabled
        regardless of field contents — see `ProductFormUiState` below);
        marks `KEY_PREFILLED = true` (so rotating again doesn't repeat the
        lookup or clear a message the user has seen).
      - non-null → writes `savedStateHandle[KEY_NAME] = product.name` and
        `savedStateHandle[KEY_PRICE] = product.price?.setScale(2)?.toPlainString() ?: ""`,
        then marks `KEY_PREFILLED = true`.
    - This runs once per `ViewModelStore` (so once per time the form entry is
      on the back stack), exactly like `name`/`price` already survive
      rotation via `savedStateHandle.getStateFlow`. A later, user-driven edit
      is never overwritten because the flag blocks a second pre-fill
      (AC-8).
  - `onSave()`: unchanged validation/`isSaveEnabled` gate, then branches on
    `mode`:
    ```kotlin
    val result = when (mode) {
        ProductFormMode.Create -> repository.createProduct(currentState.name, price)
        is ProductFormMode.Edit -> repository.updateProduct(mode.productId, currentState.name, price)
    }
    ```
    Exhaustive `when`, no `else`, so a future third mode fails to compile
    here until handled.
  - `ProductFormUiState` gets one new field: `val notFound: Boolean = false`
    (AC-7). No other field changes.
- `ProductFormScreen`/`ProductFormRoute`: remove the create-only guard added
  by `create-product.md`. `ProductFormRoute` wires `onNameChange`,
  `onPriceChange` and `onSave` to the real `viewModel::…` functions
  unconditionally. `ProductFormScreen`'s two `OutlinedTextField`s and the
  Save `TextButton` drop the `isCreateMode &&` term from their `enabled`
  expressions, becoming `enabled = !uiState.isSaving && !uiState.notFound`
  (fields) and `enabled = uiState.isSaveEnabled && !uiState.notFound` (Save,
  `isSaveEnabled` already requires non-blank/valid fields and `!isSaving`).
  The stale comments referencing the create-product inert-placeholder are
  removed. Add an `ProductFormEditPreview` with a pre-filled
  `ProductFormUiState(mode = Edit, name = "Headset", price = "89.99",
  isSaveEnabled = true)`.
- `ProductFormMode`: unchanged (`Edit(val productId: String)` already
  carries what's needed).

### DI (`com.klearly.app.di`)

- `viewModelModule`: `viewModelOf(::ProductFormViewModel)` can no longer be
  used as-is because the constructor now takes a plain `mode: ProductFormMode`
  that isn't itself injectable. Replace with:
  ```kotlin
  viewModel { (mode: ProductFormMode) -> ProductFormViewModel(mode, get(), get()) }
  ```
  (Koin still resolves `SavedStateHandle` for the trailing parameter the same
  way `viewModelOf` did.) `ProductFormRoute` calls
  `koinViewModel { parametersOf(mode) }` instead of the parameterless
  `koinViewModel()`.
- `KoinModulesTest` (existing) must still resolve `ProductFormViewModel`;
  it's updated to supply a sample `mode` via `parametersOf`.

### Data flow

Tap a row → `ProductFormKey(id)` → `ProductFormScreen(mode = Edit(id))` →
`ProductFormRoute` creates `ProductFormViewModel` with that `mode` via
`parametersOf` → the ViewModel reads `repository.getProduct(id)` once (Room
only, no request) and seeds `savedStateHandle` → the screen shows the
pre-filled, enabled fields. Save → `repository.updateProduct(id, name,
price)` → `PUT /objects/{id}` → on success, Room's `products` row for `id`
is replaced (same `position`/`source`, new `name`/`price`) → `onBack()` →
the kept `ProductListViewModel`'s `observeProducts()` Flow re-emits with the
new values, already showing on the list with no new `GET /objects`.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| Save while offline | `Network` | `error_network` (existing) |
| Save at the daily rate limit | `RateLimited` | `error_rate_limited` (existing) |
| Save on a built-in (read-only) product (405) | `ReadOnly` | `error_item_read_only` (existing, first used here) |
| Save on a product removed server-side since pre-fill (404) | `NotFound` | `error_not_found` (existing, first used here) |
| Save fails for any other reason | `Unknown` | `error_unknown` (existing) |
| Form opens for a product no longer in Room | n/a (detected locally, no request) | `error_not_found` (reused via `ProductError.NotFound.messageRes()`) |

No new `ProductError` case, no new string.

## Red flags

| Red flag | Handling |
|---|---|
| New or changed network calls | `PUT /objects/{id}`, triggered only by Save in edit mode, once per save attempt. A typical edit session makes exactly 1 request (0 if the user backs out without saving, or if Save fails validation before being enabled). No new `GET` calls. |
| Room entity or schema change | None. `products` table and `ProductEntity` are unchanged, no migration. `CatalogDao.getProductEntity` is a new query method only (read by existing primary key `id`). |
| DI wiring change | `viewModelModule`'s `ProductFormViewModel` binding changes from `viewModelOf(::ProductFormViewModel)` to a `viewModel { (mode) -> … }` factory taking `parametersOf(mode)`; `ProductFormRoute`'s `koinViewModel()` call changes to pass it. `KoinModulesTest` updated. |
| ViewModel or UI state logic | Yes: `ProductFormViewModel` gains the pre-fill-once logic and the `onSave` mode branch; `ProductFormUiState` gains `notFound`. Covered by new `ProductFormViewModelTest` cases. |
| `ProductError`/`DataResult` change | None. `ReadOnly` and `NotFound` already exist and are already mapped by `safeApiCall` and `messageRes()`; this feature is their first caller. |
| Validation reuse vs. duplication | Reused: `onSave`'s existing `isSaveEnabled`/`nameError`/`priceError` logic in the `combine` block is untouched and used for both modes; no new validation code. |
| New dependency / Gradle / version catalog change | None. |

## Strings

No new strings. `error_item_read_only` and `error_not_found` already exist
in `app/src/main/res/values/strings.xml` and are used for the first time by
this feature; no XML change needed.

## Tests

- **Domain:** no new domain logic beyond the interface signatures; covered
  indirectly by the data and presentation tests below.
- **Data:** `OfflineFirstProductRepositoryTest` (existing file, new cases),
  real Room via Robolectric + `MockWebServer` (all responses synthetic,
  built in the test, as with `429`/`500`/disconnect today):
  - `getProduct` returns the matching domain `Product` when the row exists,
    and `null` when it doesn't → AC-1, AC-7.
  - `updateProduct` success: the stored row keeps its original `position`
    and `source` (seed a `USER` row and a `BUILT_IN` row, update each, assert
    both are preserved) and gets the new `name`/`price`; the favorite mark
    (seeded separately) survives → AC-4.
  - `updateProduct` maps a synthetic `404` response to `DataResult.Failure(NotFound)`,
    `405` to `ReadOnly`, `429` to `RateLimited`, a socket disconnect to
    `Network`, and leaves Room unchanged in every failure case → AC-5, AC-6.
- **Presentation:** `ProductFormViewModelTest` (existing file, new cases),
  fake `ProductRepository` + Turbine on `uiState`:
  - `mode = Create`: every existing create-mode case from
    `create-product.md` still passes unchanged → AC-9.
  - `mode = Edit(id)` with a fake product present: `uiState.name`/`price`
    are pre-filled on first collection, formatted to two decimals → AC-1.
  - Pre-fill runs once: changing `uiState.name` after pre-fill and
    re-collecting does not reset it → AC-8 (rotation is simulated by
    reconstructing the ViewModel against the same `SavedStateHandle`, as
    the existing create-mode `SavedStateHandle` test already does).
  - `mode = Edit(id)` with no matching fake product: `uiState.notFound` is
    `true`, `generalError` is `error_not_found`, fields stay empty,
    `isSaveEnabled` stays `false` even if the user types into them → AC-7.
  - `onSave()` in edit mode calls the fake repository's `updateProduct` (not
    `createProduct`) with the current id/name/price; on
    `DataResult.Success`, `uiState.success` becomes `true`; on each
    `DataResult.Failure(ProductError.…)`, `generalError` matches
    `messageRes()` and `isSaving` returns to `false` with fields re-enabled
    → AC-2, AC-3, AC-5, AC-6.
- **DI:** `KoinModulesTest` (existing file): resolves `ProductFormViewModel`
  through `parametersOf(ProductFormMode.Edit("1"))` as well as `Create`.

## Manual check

On an emulator or device, App Inspection → Network Inspector open.

1. Tap a product with a price: the edit form opens with Name and Price
   already filled in, Save enabled, no request in the inspector (AC-1).
2. Clear the Name field: "Name is required", Save disabled (AC-2). Restore
   it, enter an invalid price like `12.999`: the price error shows (AC-2).
3. Change the name and price to valid values, tap Save: a progress indicator
   shows, fields and Save are disabled during the request, then the app
   returns to the list showing the new name/price with no extra `GET`
   request in the inspector (AC-3, AC-4).
4. Repeat step 3 with Wi-Fi off: a "can't reach the server" snackbar shows,
   fields re-enable with the edits still there (AC-5).
5. Edit one of the 13 built-in products and Save: a "This product can't be
   changed." snackbar shows, the edits stay on screen, the list is unchanged
   (AC-6).
6. Edit a product, then (with a second device or `adb shell` delete) remove
   it, or simulate by waiting for a refresh that drops it; reopening its form
   shows "This product doesn't exist anymore.", fields stay empty and
   disabled (AC-7). (If hard to trigger manually, treat the automated test
   as the primary check here.)
7. Open the edit form, change the price, rotate the device: the edited price
   is still there, not reset back to the original (AC-8).
8. Open the create form ("Add product"): behaves exactly as before this
   feature (AC-9).

## Implementation steps

1. **Add repository support for reading and updating a single product**
   (`feat`): `CatalogDao.getProductEntity`, `ProductApi.updateProduct` (`PUT`,
   reusing `CreateProductRequest`), `ProductRepository.getProduct` and
   `.updateProduct`, their implementation in `OfflineFirstProductRepository`.
   `OfflineFirstProductRepositoryTest` cases for `getProduct` and
   `updateProduct` (success preserving position/source, 404/405/429/network
   failures). Nothing in presentation is touched yet; the app behaves exactly
   as before. Covers the data-layer half of AC-1, AC-4, AC-5, AC-6, AC-7.
2. **Wire `ProductFormViewModel` to edit mode** (`feat`):
   `ProductFormViewModel` takes `mode: ProductFormMode`, adds the pre-fill-once
   logic and the `onSave` mode branch; `ProductFormUiState.notFound`;
   `viewModelModule`'s `ProductFormViewModel` binding becomes a
   `parametersOf`-based factory; `KoinModulesTest` updated.
   `ProductFormViewModelTest` cases for pre-fill, pre-fill-once, not-found,
   and `updateProduct` success/failure branches; existing create-mode cases
   must still pass unchanged. The form's UI still ignores `mode` (step 3), so
   nothing is reachable from the screen yet, but the project builds and all
   tests pass. Covers AC-1, AC-2 (edit branch), AC-5 through AC-9 at the
   ViewModel level.
3. **Enable edit mode on screen** (`feat`): `ProductFormRoute` wires real
   callbacks for every mode; `ProductFormScreen` drops the `isCreateMode`
   guard on both fields and Save, adds `!uiState.notFound` to their `enabled`
   expressions, removes the stale inert-placeholder comments, adds the edit
   preview. The feature is now reachable end to end; the manual check can
   run. Covers AC-1 (UI), AC-3, AC-4, AC-6 (UI), AC-7 (UI).

## Open questions

None.
