# Delete Product

- **Status:** approved
- **Slug:** `delete-product` (this file is `docs/features/delete-product.md`)
- **Request:** "* feature to enable merchant to delete a product
  * api: DELETE https://api.restful-api.dev/objects/{id}
  * suggest UI to enable delete, hold press on list item in list view, delete
  button in form as an example"

## Summary

This feature lets the merchant delete a product from two entry points: a
long-press on its row in the catalog list, and a Delete button on its edit
form. Both go through the same confirmation dialog, call `DELETE
/objects/{id}`, and on success remove the product (and any favorite mark) from
Room.

## Acceptance criteria

- **AC-1:** Given the product list, when the user long-presses a row, then a
  confirmation dialog shows naming that product ("Delete “<name or
  'Unnamed product'>”?" or similar) with a "Delete" action and a "Cancel"
  action. No network request is made yet. A regular tap on the row still opens
  the edit form as before, and tapping the favorite star still toggles it
  without opening any dialog.
- **AC-2:** Given the confirmation dialog opened from the list, when the user
  taps "Cancel" (or dismisses it, e.g. back press or tapping outside), then
  the dialog closes, no request is made, and the catalog is unchanged.
- **AC-3:** Given the confirmation dialog opened from the list, when the user
  taps "Delete", then the app calls `DELETE /objects/{id}` for that product;
  while the request is in flight the dialog's "Delete" action shows a progress
  indicator and both actions are disabled.
- **AC-4:** Given a successful delete from the list, then the dialog closes,
  the product's row disappears from the list (via the existing
  `observeProducts()` Flow, with no new `GET /objects`), and if the product
  was a favorite, its favorite mark is also gone (verified by re-creating a
  product with the same id, which does not come back starred).
- **AC-5:** Given the edit form for an existing product (`ProductFormMode.Edit`,
  not `notFound`), when it opens, then a Delete action is visible (for example
  in the top bar) alongside Save. Given the create form
  (`ProductFormMode.Create`), no Delete action is shown. Given an edit form
  whose product no longer exists (`notFound`), no Delete action is shown
  either.
- **AC-6:** Given the edit form's Delete action, when tapped, then the same
  confirmation dialog shows, naming the product from the form's current
  `name` field. Cancel/dismiss behaves like AC-2 with no request made and the
  form's fields and their current edits unchanged.
- **AC-7:** Given the edit form's confirmation dialog, when the user taps
  "Delete", then the app calls `DELETE /objects/{id}`; while in flight, the
  dialog shows the same disabled/progress state as AC-3, and the form's Name,
  Price, Save and Delete all become disabled (same visual treatment as
  `isSaving` during a save).
- **AC-8:** Given a successful delete from the edit form, then the app
  navigates back to the catalog list, and the deleted product is not shown
  there (same Flow-driven update as AC-4), with no new `GET /objects`.
- **AC-9:** Given a network error, the daily rate limit (429), the product
  being built-in and read-only (405), the product already gone (404), or any
  other API failure, when a delete is attempted from either entry point, then
  the confirmation dialog closes, a snackbar shows the matching message
  (`error_network`, `error_rate_limited`, `error_item_read_only`,
  `error_not_found`, `error_unknown`), the product's row (list) or the form
  and its fields (edit form, which stays open with its edits) are unchanged,
  and the catalog is unchanged. No row or favorite is removed from Room on
  any failure.
- **AC-10:** Given a confirmed delete already in flight, when the user
  triggers another confirm tap on the same dialog (e.g. a fast double-tap)
  before it closes, then only one `DELETE` request is made.
- **AC-11:** Given TalkBack is on, when focus reaches a product row, "long
  press to delete" (or equivalent) is discoverable through the row's
  `onLongClick` accessibility action; the Delete button on the edit form is a
  regular button with a clear label/content description, giving a
  long-press-free path to the same action.

## Out of scope

- Bulk delete (multiple products at once) and an "undo" snackbar after
  deleting.
- Any special UI treatment (banner, disabled rows, hidden long-press) for
  built-in/read-only products before the user attempts delete, beyond the
  existing `error_item_read_only` snackbar on a failed delete — same decision
  and reasoning as `edit-product.md`'s "Read-only products", applied to
  delete.
- Removing orphaned favorite rows in bulk or on refresh; this feature only
  cleans up the one favorite row that matches a product actually deleted
  through this flow (see `favorites.md`'s existing orphan-row design for every
  other case, which is unchanged).
- A product detail screen or a swipe-to-delete gesture.
- Changing `refresh`/`refreshIfStale` or any other existing catalog fetch
  behaviour.

## Design

### Confirmation dialog (decision)

Decided: a shared confirmation step is required before either entry point's
delete actually fires, since deleting is irreversible from the user's point
of view. It's a plain Compose `AlertDialog` (Material 3, already available,
no new dependency), in a new shared composable
`presentation/common/DeleteConfirmationDialog.kt`:

```kotlin
@Composable
fun DeleteConfirmationDialog(
    productName: String,
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
)
```

`productName` is the same `displayName(...)`-resolved string both screens
already compute (list: the row's name; form: `uiState.name`). Confirm is a
`TextButton` showing a small `CircularProgressIndicator` instead of its label
while `isDeleting`, and both actions (`confirmButton`, `dismissButton`) are
`enabled = !isDeleting`; `onDismissRequest` also no-ops while `isDeleting` so
a back press or outside tap can't abandon an in-flight request's dialog.
Used by both `ProductListScreen` and `ProductFormScreen`; no screen-specific
copy beyond the product's name.

### Read-only products and already-gone products (decision)

Decided: same precedent as `edit-product.md`. No pre-emptive hiding, graying
or warning for built-in products on either entry point: the user can always
open the confirmation dialog and tap Delete, and a 405 from a built-in
product, or a 404 from a product already deleted server-side, surfaces
through the existing `ReadOnly`/`NotFound` `ProductError` cases and their
existing strings (first introduced by `edit-product.md`). On any failure,
including `NotFound`, Room is left untouched (same as a failed `refresh` or
`updateProduct`): the row simply stays until the next successful action
removes or replaces it, which is simpler than special-casing "the server
already agrees it's gone" and matches every other failure path in the app.

### Create mode has no Delete action (decision)

Decided: `ProductFormMode.Create` shows no Delete action at all, not a
disabled one. There is nothing to delete before a product exists (it has no
`id` yet), so a disabled button would need its own explanation; omitting it
entirely needs none (AC-5).

### Domain (`com.klearly.app.domain…`)

- `ProductRepository`: add
  `suspend fun deleteProduct(productId: String): DataResult<Unit>`.
- No new `ProductError` case: `NotFound`, `ReadOnly`, `RateLimited`, `Network`
  and `Unknown` already cover every failure `safeApiCall` can produce for a
  `DELETE`, and are already mapped by `ProductErrorMessages.kt`.

### Data (`com.klearly.app.data…`)

- `ProductApi`: add
  ```kotlin
  @DELETE("objects/{id}")
  suspend fun deleteProduct(@Path("id") id: String): JsonObject
  ```
  The real API returns a small `{"message": "..."}` body on success; the
  response is parsed as a `JsonObject` (which `kotlinx.serialization.json` can
  decode generically, no new DTO needed) and discarded — only success/failure
  matters here.
- `CatalogDao`: add
  ```kotlin
  @Query("DELETE FROM products WHERE id = :id")
  suspend fun deleteProductById(id: String)

  /**
   * Deletes [productId]'s row and, if it was a favorite, its favorites row
   * too, in one transaction, so a deleted product never leaves an orphan
   * favorite behind.
   */
  @Transaction
  suspend fun deleteProductAndFavorite(productId: String) {
      deleteProductById(productId)
      deleteFavorite(productId)
  }
  ```
  `deleteFavorite` already exists (from `favorites.md`). Both are new query
  methods only: no column, entity or schema change, no migration.
- `OfflineFirstProductRepository.deleteProduct(productId)`:
  ```kotlin
  override suspend fun deleteProduct(productId: String): DataResult<Unit> =
      when (val result = safeApiCall { api.deleteProduct(productId) }) {
          is DataResult.Success -> {
              dao.deleteProductAndFavorite(productId)
              DataResult.Success(Unit)
          }
          is DataResult.Failure -> result
      }
  ```
  On failure, Room is untouched, same pattern as `refresh`/`updateProduct`.

### Presentation (`com.klearly.app.presentation…`)

#### `ProductListScreen`/`ProductListViewModel`

- `ProductListUiState`: add `val pendingDeleteProduct: Product? = null` (drives
  the dialog) and `val isDeleting: Boolean = false`. `errorMessage` is reused
  for a failed delete (see below); no new error field.
- `ProductListViewModel`:
  - `fun onDeleteRequest(product: Product)`: sets a new
    `MutableStateFlow<Product?>` (`pendingDelete`) to `product`. Combined into
    `uiState` as `pendingDeleteProduct`.
  - `fun onDeleteDismiss()`: sets `pendingDelete.value = null`. A no-op while
    `isDeleting` is irrelevant here because the dialog itself disables
    dismiss while deleting (enforced in the composable, not the ViewModel).
  - `fun onDeleteConfirm()`: guarded by a new `isDeletingState:
    MutableStateFlow<Boolean>` the same way `launchRefresh` guards
    `isRefreshing` (if already `true`, return — AC-10). Sets it `true`,
    launches `repository.deleteProduct(pendingDelete.value's id)` in
    `viewModelScope`; on `DataResult.Success`, sets `isDeletingState = false`
    and `pendingDelete = null` (dialog closes, row removal comes from
    `observeProducts()`); on `DataResult.Failure`, sets `isDeletingState =
    false`, `pendingDelete = null`, and reuses the existing `refreshState`'s
    `errorMessage` field (`refreshState.update { it.copy(errorMessage =
    result.error.messageRes()) } }`) so the existing snackbar pipeline
    (`snackbarMessage()`/`onErrorShown()`) shows it without a new field or new
    UI wiring. This does not touch `isRefreshing`.
  - `uiState`'s `combine` gains the two new flows (`pendingDelete`,
    `isDeletingState`) alongside the existing three.
- `ProductListScreen`:
  - `ProductRow` adds `onDeleteRequest: (Product) -> Unit` and switches its
    `Modifier.clickable(...)` to
    `Modifier.combinedClickable(onClickLabel = ..., onLongClickLabel =
    stringResource(R.string.product_list_delete_action), onLongClick = {
    onDeleteRequest(product) }, onClick = { onProductClick(product.id) })`
    (`androidx.compose.foundation.combinedClickable`,
    `ExperimentalFoundationApi`, already a transitive Compose Foundation API,
    no new dependency). The star's own `IconToggleButton` is unaffected: it
    consumes its own taps before they reach the row, same as today (AC-1).
  - `ProductListScreen`/`ProductList` thread `onDeleteRequest` down from
    `ProductListRoute` (`viewModel::onDeleteRequest`).
  - When `state.pendingDeleteProduct != null`,
    `DeleteConfirmationDialog(productName = displayName(product.name,
    stringResource(R.string.product_list_unnamed)), isDeleting =
    state.isDeleting, onConfirm = onDeleteConfirm, onDismiss =
    onDeleteDismiss)` renders above the list content (a top-level `if` in
    `ProductListScreen`, next to the existing snackbar `LaunchedEffect`).
  - Previews: add a `ProductListDeleteConfirmationPreview` with
    `pendingDeleteProduct` set to one of the sample products.

#### `ProductFormScreen`/`ProductFormViewModel`

- `ProductFormUiState`: add `val isDeleting: Boolean = false` and `val
  showDeleteConfirmation: Boolean = false`. No new field for "deleted
  successfully": it reuses the existing `success` field, which already
  triggers `ProductFormRoute`'s `onBack()` `LaunchedEffect` — Save and Delete
  both end the form the same way, so sharing it is simpler than adding a
  second navigation trigger.
- `ProductFormViewModel`:
  - Adds `private val isDeleting = MutableStateFlow(false)` and `private val
    showDeleteConfirmation = MutableStateFlow(false)`, both plain in-memory
    state like `isSaving`/`success` (not `savedStateHandle`-backed): a
    process death while the dialog is open closes it, same as a process death
    mid-save already drops `isSaving`/`generalError` today. Both join the
    existing `combine` chain feeding `uiState`.
  - `fun onDeleteClick()`: `showDeleteConfirmation.value = true` (only
    reachable from the UI when the Delete action is shown, i.e. edit mode,
    not `notFound`).
  - `fun onDeleteDismiss()`: `showDeleteConfirmation.value = false`.
  - `fun onDeleteConfirm()`: guarded like `onSave`'s nothing-while-saving
    pattern — if `isDeleting.value` return. Requires `mode is
    ProductFormMode.Edit` (the only case the UI can reach this from); sets
    `isDeleting.value = true`, `generalError.value = null`, launches
    `repository.deleteProduct(mode.productId)`:
    - `DataResult.Success` -> `isDeleting.value = false`,
      `showDeleteConfirmation.value = false`, `success.value = true` (reuses
      the Save-success navigation path).
    - `DataResult.Failure` -> `isDeleting.value = false`,
      `showDeleteConfirmation.value = false`, `generalError.value =
      result.error.messageRes()` (same snackbar as a failed save).
- `ProductFormScreen`:
  - `ProductFormRoute` wires `onDeleteClick = viewModel::onDeleteClick`,
    `onDeleteConfirm = viewModel::onDeleteConfirm`, `onDeleteDismiss =
    viewModel::onDeleteDismiss`.
  - Top bar `actions`: when `uiState.isSaving || uiState.isDeleting`, keep
    showing the single `CircularProgressIndicator` (unchanged). Otherwise, if
    `mode is ProductFormMode.Edit && !uiState.notFound`, show an `IconButton`
    (trash icon, new `ic_delete.xml` vector drawable, `contentDescription =
    stringResource(R.string.product_form_delete_cd)`) before the existing
    Save `TextButton`; omitted for `Create` and for `notFound` (AC-5).
  - Both `OutlinedTextField`s' `enabled` expressions become `!uiState.isSaving
    && !uiState.isDeleting && !uiState.notFound` (AC-7).
  - `DeleteConfirmationDialog` renders when `uiState.showDeleteConfirmation`,
    with `productName = uiState.name`, `isDeleting = uiState.isDeleting`.
  - New preview `ProductFormDeleteConfirmationPreview` (edit mode,
    `showDeleteConfirmation = true`).

### DI (`com.klearly.app.di`)

No change. Neither `ProductListViewModel` nor `ProductFormViewModel`'s
constructor changes; both keep calling the same `ProductRepository`
interface, now with one more method. `viewModelModule` and
`KoinModulesTest` are untouched.

### Data flow

**List:** long-press a row → `ProductListViewModel.onDeleteRequest(product)`
→ dialog shows → confirm → `onDeleteConfirm()` → `repository.deleteProduct(id)`
→ `DELETE /objects/{id}` → on success, `dao.deleteProductAndFavorite(id)`
removes the `products` row and any `favorites` row in one transaction →
`observeProducts()` re-emits without that product → the row disappears, no
navigation.

**Form:** Delete action (edit mode) → confirm → same `repository.deleteProduct`
call → on success, `success.value = true` → `ProductFormRoute`'s existing
`LaunchedEffect(uiState.success)` calls `onBack()` → the list screen's already
-running `ProductListViewModel` shows the updated (shorter) list via the same
Flow, no new `GET /objects`.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| Delete while offline | `Network` | `error_network` (existing) |
| Delete at the daily rate limit | `RateLimited` | `error_rate_limited` (existing) |
| Delete a built-in (read-only) product (405) | `ReadOnly` | `error_item_read_only` (existing) |
| Delete a product already gone server-side (404) | `NotFound` | `error_not_found` (existing) |
| Delete fails for any other reason | `Unknown` | `error_unknown` (existing) |

No new `ProductError` case, no new error string.

## Red flags

| Red flag | Handling |
|---|---|
| New or changed network calls | `DELETE /objects/{id}`, triggered only by a confirmed delete, once per confirm tap (guarded against double-firing, AC-10). A typical session makes 0 or 1 such requests; no new `GET` calls. |
| Room entity or schema change | None. `products` and `favorites` keep their current columns; `CatalogDao.deleteProductById`/`deleteProductAndFavorite` are new query/transaction methods only, deleting by existing primary key. No migration. |
| ViewModel or UI state logic | Yes, in both `ProductListViewModel` (`pendingDeleteProduct`, `isDeleting`, `onDeleteRequest`/`onDeleteConfirm`/`onDeleteDismiss`) and `ProductFormViewModel` (`isDeleting`, `showDeleteConfirmation`, the three equivalent functions, reusing `success` for navigation). Covered by new test cases in both existing ViewModel test files. |
| `ProductError`/`DataResult` change | None. Every case `deleteProduct` can return already exists and is already mapped. |
| New dependency / Gradle / version catalog change | None. `AlertDialog` and `combinedClickable` are both already-available Compose/Compose Foundation APIs. |
| DI wiring change | None. Both ViewModels keep their existing constructors. |

## Strings

Added to `app/src/main/res/values/strings.xml`:

```xml
<!-- Common -->
<string name="common_cancel">Cancel</string>
<string name="common_delete">Delete</string>

<!-- Product delete (shared dialog) -->
<string name="product_delete_dialog_title">Delete product?</string>
<string name="product_delete_dialog_message">This removes “%1$s”. This can\'t be undone.</string>

<!-- Product list -->
<string name="product_list_delete_action">Delete</string>

<!-- Product form -->
<string name="product_form_delete_cd">Delete product</string>
```

`product_delete_dialog_message`'s `%1$s` is the resolved display name (never
blank: `displayName(...)` on the list, `uiState.name` on the form, which only
reaches a confirmable state when non-blank). `product_list_delete_action` is
the long-press action's accessibility label (AC-11); `product_list_edit_action`
(existing) remains the tap label.

## Tests

- **Domain:** no new logic beyond the interface signature; covered by the
  data and presentation tests below.
- **Data:** `OfflineFirstProductRepositoryTest` (existing file, new cases),
  MockWebServer (all responses synthetic, built in the test) + Robolectric
  Room:
  - `deleteProduct` success: enqueue a synthetic `200` with a small
    `{"message": "..."}` body; the matching `products` row is gone from a
    subsequent `observeProducts()` emission, and so is its `favorites` row if
    one was seeded first (re-inserting a product with the same id afterwards
    comes back with `is_favorite = false`) → AC-4, AC-8.
  - `deleteProduct` maps a synthetic `404` to `NotFound`, `405` to `ReadOnly`,
    `429` to `RateLimited`, a socket disconnect to `Network`, any other code
    to `Unknown`, and leaves both the `products` row and any `favorites` row
    untouched in every case → AC-9.
- **Presentation:**
  - `presentation/productlist/FakeProductRepository`: implement
    `deleteProduct` (removes the matching product from the backing list on
    success when configured to, counts calls, and returns a configurable
    `DataResult` per id/call for the failure-path tests, matching the
    existing `createProduct`/`updateProduct` fake patterns in that file).
  - `ProductListViewModelTest` (existing file, new cases): `onDeleteRequest`
    sets `pendingDeleteProduct`; `onDeleteDismiss` clears it with 0 repository
    calls; `onDeleteConfirm` calls `deleteProduct` once with the pending
    product's id, sets `isDeleting` true then false, and clears
    `pendingDeleteProduct` on completion; a second `onDeleteConfirm` call
    while the first is still in flight makes no second repository call
    (AC-10); on `DataResult.Failure`, `errorMessage`/`snackbarMessage()`
    matches `messageRes()` for each `ProductError` case, `isRefreshing` is
    untouched → AC-1 through AC-4, AC-9, AC-10.
  - `ProductFormViewModelTest` (existing file, new cases): `onDeleteClick`
    sets `showDeleteConfirmation`; `onDeleteDismiss` clears it with 0
    repository calls and fields/edits unchanged; `onDeleteConfirm` in edit
    mode calls `deleteProduct` with the mode's id, sets `isDeleting`
    true/false, and on success sets `success = true` (reusing the existing
    success-triggers-navigation assertion pattern already used for `onSave`);
    on failure sets `generalError` per `ProductError` case and leaves `name`/
    `price` untouched; a second `onDeleteConfirm` while the first is in
    flight makes no second call → AC-5 through AC-10 at the ViewModel level.
- **DI:** `KoinModulesTest` (existing file): unchanged, still passes (no
  wiring change).

## Manual check

On an emulator or device, App Inspection → Network Inspector open.

1. Long-press a product row: the confirmation dialog shows its name, "Delete"
   and "Cancel", no request in the inspector (AC-1). A plain tap on a
   different row still opens its edit form, and the star still toggles
   without a dialog.
2. Tap "Cancel" (and separately, press the device back button): the dialog
   closes, the list is unchanged, no request (AC-2).
3. Long-press a user-created product and tap "Delete": a brief progress state
   shows on the dialog's Delete action, then the dialog closes and the row is
   gone from the list, with exactly one `DELETE` request in the inspector and
   no new `GET` (AC-3, AC-4).
4. Star a product, then delete it the same way: it's gone from the list; if a
   product with the same id is later re-added by a refresh, it comes back
   unstarred (AC-4). (Simulating the same id reappearing may not be practical
   manually; treat the automated test as the primary check here.)
5. Open the edit form for an existing product: a Delete action is visible
   next to Save. Open "Add product" (create): no Delete action shows (AC-5).
6. On the edit form, tap Delete, then Cancel: the dialog closes, the form's
   fields and any edits are unchanged (AC-6).
7. On the edit form, tap Delete then confirm: fields, Save and Delete all
   disable during the request, then the app returns to the list, which no
   longer shows that product, with no new `GET` (AC-7, AC-8).
8. Repeat step 3 or 7 with Wi-Fi off: a "can't reach the server" snackbar
   shows, the dialog closes, nothing is removed (AC-9).
9. Delete one of the 13 built-in products (from either entry point): a "This
   product can't be changed." snackbar shows, nothing is removed (AC-9).
10. TalkBack: focus a row and check the long-press action is announced/
    reachable; focus the form's Delete button and check it reads a clear
    label (AC-11).

## Implementation steps

1. **Add repository support for deleting a product** (`feat`):
   `ProductApi.deleteProduct` (`DELETE`, `JsonObject` response),
   `CatalogDao.deleteProductById`/`deleteProductAndFavorite`,
   `ProductRepository.deleteProduct`, its implementation in
   `OfflineFirstProductRepository`. `OfflineFirstProductRepositoryTest` cases
   for success (including favorite cleanup) and every failure code. Also
   `presentation/productlist/FakeProductRepository.deleteProduct`: adding a
   method to `ProductRepository` requires every implementer, including this
   test fake, to implement it for the project to compile, even though the
   fake isn't exercised by any ViewModel until step 3. Nothing in
   presentation behaviour is touched yet; the app behaves exactly as before.
   Covers the data-layer half of AC-4, AC-8, AC-9.
2. **Add the shared delete confirmation dialog** (`feat`):
   `presentation/common/DeleteConfirmationDialog.kt` and its strings
   (`common_cancel`, `common_delete`, `product_delete_dialog_title`,
   `product_delete_dialog_message`). Not wired into any screen yet, but it
   builds, has a preview, and `scripts/verify.sh` passes. No behaviour
   change.
3. **Wire delete into the product list** (`feat`):
   `ProductListUiState` (`pendingDeleteProduct`, `isDeleting`),
   `ProductListViewModel` (`onDeleteRequest`/`onDeleteConfirm`/
   `onDeleteDismiss`, reusing `refreshState.errorMessage`),
   `ProductListScreen` (`combinedClickable` on `ProductRow`, the dialog,
   `product_list_delete_action` string, new preview). `ProductListViewModelTest`
   cases. The feature is reachable end to end from the list; the manual check
   for AC-1 through AC-4, AC-9 (list side), AC-10, AC-11 (row side) can run.
4. **Wire delete into the product form** (`feat`): `ProductFormUiState`
   (`isDeleting`, `showDeleteConfirmation`), `ProductFormViewModel`
   (`onDeleteClick`/`onDeleteConfirm`/`onDeleteDismiss`, reusing `success`),
   `ProductFormScreen` (`ic_delete.xml`, the Delete `IconButton` in edit mode
   only, the dialog, `product_form_delete_cd` string, disabled fields during
   `isDeleting`, new preview). `ProductFormViewModelTest` cases. Covers AC-5
   through AC-10 at the form level, and completes AC-11.

## Open questions

None.
