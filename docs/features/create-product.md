# Create Product

- **Status:** done
- **Slug:** `create-product` (this file is `docs/features/create-product.md`)
- **Request:** "* feature to create a new product
  * product form screen
  * api: POST https://api.restful-api.dev/objects
  * Fields: name (required) and price (required, positive number, two decimals).
  * Shows a validation error under each invalid field. Save is disabled until the form is valid.
  * Save calls the API, shows progress, and returns to the catalog with the change visible.
  * Screen state, including a half-filled form, must survive screen rotation.
  * note that there is upcoming feature to also edit and delete form, if that needs to be accounted for."

## Summary

This feature replaces the "New product" placeholder with a functional form. It allows users to create products locally and remotely. The form enforces strict validation on name and price. Successful creation stores the product in Room with a `USER` source, ensuring it persists across refreshes of the built-in catalog.

## Acceptance criteria

- [x] **AC-1:** Given the "New product" form, when it opens, the "Save" button is visible but disabled.
- [x] **AC-2:** Given the "Name" field, when it is empty or only whitespace, a validation error "Name is required" is shown after the user interacts with it or tries to save.
- [x] **AC-3:** Given the "Price" field, when it is not a positive number or has more than two decimal places, a validation error "Enter a valid price (e.g. 12.99)" is shown.
- [x] **AC-4:** Given the form, when both fields are valid, the "Save" button becomes enabled.
- [x] **AC-5:** Given a valid form, when the user taps "Save", the screen shows a progress indicator, and fields are disabled to prevent duplicate edits.
- [x] **AC-6:** Given a successful save, when the API returns the new product, it is saved to the local database with `ProductSource.USER` and the app navigates back to the catalog.
- [x] **AC-7:** Given the catalog screen after a save, the new product is visible at the top (or after favorites), and its "user-created" status is respected (it won't be deleted by a catalog refresh).
- [x] **AC-8:** Given a network error or rate limit (429) during save, a snackbar with the error message is shown, the progress indicator disappears, and fields are re-enabled for correction.
- [x] **AC-9:** Given a partially filled form, when the device is rotated, the entered text and validation errors are preserved.

## Out of scope

- Editing existing products (handled by a future "Edit Product" feature).
- Deleting products.
- Fields other than Name and Price (e.g., year, CPU model).
- Image uploads.

## Design

### Domain

- `ProductRepository`: Add `suspend fun createProduct(name: String, price: BigDecimal): DataResult<Product>`.
- `Product`: No changes needed as it already supports `USER` source via the `ProductSource` enum in the data layer (though `Product` model itself doesn't carry `source`, the `CatalogDao` uses it for ordering).

### Data

- `ProductApi`: Add `@POST("objects") suspend fun createProduct(@Body request: CreateProductRequest): ProductDto`.
- `CreateProductRequest` (new DTO): `data class CreateProductRequest(val name: String, val data: JsonObject)`.
- `OfflineFirstProductRepository`: Implement `createProduct`. On success, it maps the `ProductDto` to `ProductEntity` with `ProductSource.USER` and calls `dao.upsertProducts`.
- `CatalogDao`: `upsertProducts` already exists.

### Presentation

- `ProductFormViewModel` (new):
    - Holds `ProductFormUiState` with `name`, `price`, `nameError`, `priceError`, `isSaving`, and `isSaveEnabled`.
    - Uses `SavedStateHandle` to persist form fields across process death.
    - Logic for validation: `name.isNotBlank()` and `price` as a positive `BigDecimal` with `scale <= 2`.
    - Decided: the Price field uses `KeyboardType.Decimal`. A plain `10` is valid input (no decimals required); the display formats it to 2 decimals.
- `ProductFormScreen`:
    - Replace placeholder with `OutlinedTextField`s for Name and Price.
    - Add a "Save" button to the `TopAppBar` (actions).
    - Handle `isSaving` state with a `LinearProgressIndicator` or `CircularProgressIndicator`.
- `ProductFormMode`: Use `ProductFormMode.Create`. `ProductFormMode.Edit` is
  existing behavior from the product-form-entry feature (tapping a product
  row already navigates there); this feature does not implement editing, so
  `ProductFormRoute`/`ProductFormScreen` keep Edit as an inert placeholder —
  fields and Save stay disabled and Save is never wired to `onSave()` — until
  a future "Edit Product" feature implements it.

### DI

- Register `ProductFormViewModel` in `presentationModule`.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| Name empty | N/A (Validation) | `product_form_error_name_required` |
| Price invalid | N/A (Validation) | `product_form_error_price_invalid` |
| API Rate Limit | `RateLimited` | `error_rate_limit` (existing) |
| Offline | `Network` | `error_network` (existing) |
| Generic API failure | `Unknown` | `error_unknown` (existing) |

## Red flags

| Red flag | Handling |
|---|---|
| Network calls | `POST /objects`. Triggered only by user action (Save). |
| Real API requests while building | none. `ProductRepositoryTest` will use `MockWebServer`. |

## Strings

```xml
<string name="product_form_save">Save</string>
<string name="product_form_label_name">Name</string>
<string name="product_form_label_price">Price</string>
<string name="product_form_error_name_required">Name is required</string>
<string name="product_form_error_price_invalid">Enter a valid price (e.g. 12.99)</string>
```

## Tests

- **Data:** `OfflineFirstProductRepositoryTest` - test `createProduct` success (inserts `USER` source) and failure.
- **Presentation:** `ProductFormViewModelTest` - test validation logic, `isSaveEnabled` state, and `SavedStateHandle` integration.

## Manual check

1. Open "New product" form.
2. Enter invalid name/price, verify errors.
3. Enter valid data, rotate device, verify data remains.
4. Save while offline, verify snackbar.
5. Save while online, verify return to list and new item presence.

## Implementation steps

1. **Add API support for creation** (`feat`): `CreateProductRequest` DTO, update `ProductApi`, and update `ProductRepository` interface.
2. **Implement repository creation** (`feat`): Update `OfflineFirstProductRepository` with `createProduct` logic and tests.
3. **Add form ViewModel** (`feat`): `ProductFormViewModel` with validation, `SavedStateHandle`, and Koin binding.
4. **Update UI** (`feat`): Replace `ProductFormScreen` placeholder with fields, errors, and save button.

## Open questions

None.
