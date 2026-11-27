# Product form entry points

- **Status:** in progress
- **Slug:** `product-form-entry` (this file is `docs/features/product-form-entry.md`)
- **Request:** "* create two new entry points to open a Product Form (empty
  place holder screen for now)
  * first, a button opens the Product Form to create a new product.
  * second, tapping a product opens the Product Form to edit it."

## Summary

The product list gets an "Add product" button that opens a Product Form in
create mode, and tapping a product row opens the same form in edit mode for
that product. The form is a placeholder for now: a title ("New product" or
"Edit product"), a back arrow and a short "coming soon" text, with no fields,
no saving and no network requests.

This adds the app's first navigation, using Navigation 3 (`NavKey` routes, a
saved back stack and `NavDisplay`). It builds on
`docs/features/product-catalog.md` (list screen, `ProductListRoute`) and
`docs/features/favorites.md` (the star `IconToggleButton` in each row, which
keeps working as before). The catalog spec deferred navigation to the first
second screen; this is that screen.

## Acceptance criteria

- **AC-1:** Given the product list in any state (loading, full-screen error,
  empty, or products shown), when it shows, then an "Add product" floating
  action button is visible at the bottom end of the screen. The last row's
  star and price are not hidden behind it once the list is scrolled to the
  end.
- **AC-2:** Given the product list, when the user taps "Add product", then
  the Product Form opens with the title "New product", a back arrow in the
  top bar and the text "The product form is coming soon.". It has no input
  fields and no save button. No network request is made.
- **AC-3:** Given the product list, when the user taps a product row anywhere
  except its star, then the Product Form opens with the title "Edit product"
  for that product: the form receives that product's `id`. This includes rows
  with no name ("Unnamed product") or no price ("No price"). No network
  request is made.
- **AC-4:** Given a product row, when the user taps its star, then only the
  favorite toggles (as in `favorites`, AC-2/AC-3 there). The form does not
  open.
- **AC-5:** Given the Product Form (create or edit), when the user taps the
  back arrow or uses system back (button or gesture), then the product list
  shows again with the same products, favorites, "Last updated" time and
  scroll position. No loading indicator shows, no refresh runs and no network
  request is made.
- **AC-6:** Given the product list, when the user taps "Add product" or a row
  twice quickly, then only one form opens, and one back returns to the list.
  Given the form, when the user taps the back arrow twice quickly, then the
  list shows; the app does not close and the screen does not go blank.
- **AC-7:** Given no connection, the daily request limit reached, or a
  built-in product that the API treats as read-only (405 on writes), when the
  user uses either entry point, then the form opens the same way, with no
  request and no error message. (Read-only handling belongs to the later
  edit feature.)
- **AC-8:** Given the Product Form is open, when the device is rotated or the
  app's process is killed in the background and the app is reopened, then the
  same form shows again in the same mode (and, for edit, for the same
  product), and back still returns to the list.
- **AC-9:** Given TalkBack is on, when focus reaches "Add product", then it
  reads "Add product, button". When focus reaches a product row, then it
  reads the name and price as one item followed by "double-tap to edit"; the
  star stays a separate item that reads as before ("Favorite <name>", toggle,
  on/off). On the form, the back arrow reads "Navigate up, button". All of
  these touch targets are at least 48 × 48 dp.
- **AC-10:** Given the README, when a developer reads it, then it lists the
  two screens, how the form is opened (create without an id, edit with the
  product's id), and that the form is a placeholder with no requests yet.

## Out of scope

- Any form content: fields, validation, saving, `POST /objects`,
  `PUT`/`PATCH /objects/{id}`, delete. These come with the create and edit
  features.
- Loading or showing the product on the edit form (name, price, `data`), and
  `GET /objects/{id}`. The form receives only the id.
- Deciding how read-only built-in products behave in edit (hide, disable,
  notice, 405 message). Decided below: every row opens the form now; the
  edit feature handles read-only products.
- A `ProductFormViewModel` and its Koin binding. Added with the first feature
  that gives the form state.
- A product detail screen, deep links, shared-element or custom transitions
  (`NavDisplay`'s default transitions and predictive back are used),
  bottom navigation, tablets/two-pane layouts and custom `SceneStrategy`s.
- An "Add product" button inside the empty state or the full-screen error
  (the FAB already shows there).
- Any change to fetching, refreshing, favorites, Room, DTOs or `ProductError`.

## Prerequisite (handled by the pipeline)

`architecture.md` ("Navigation Compose with type-safe routes") and the stack
line in `CLAUDE.md` name Navigation Compose. Decided by the user: this app
uses Navigation 3 instead. After the user approves this spec and before
step 1, the pipeline updates both files to Navigation 3 in its own `docs`
commit. `implement-feature` doesn't touch `.claude/` or `CLAUDE.md`. If that
commit isn't there when step 1 starts, the implementer stops and escalates.

## Design

### Navigation choice

Decided (user): Navigation 3 (`androidx.navigation3`), not Navigation
Compose 2.x and not a hand-written state switch. The app owns the back stack
as a list of `NavKey`s, and `NavDisplay` shows the entry on top. Three
dependencies (see Red flags):

- `androidx.navigation3:navigation3-runtime` (`NavKey`, `NavBackStack`,
  `rememberNavBackStack`, `entryProvider`,
  `rememberSaveableStateHolderNavEntryDecorator`)
- `androidx.navigation3:navigation3-ui` (`NavDisplay`)
- `androidx.lifecycle:lifecycle-viewmodel-navigation3`
  (`rememberViewModelStoreNavEntryDecorator`, which gives each entry its own
  `ViewModelStore`)

### Domain (`com.klearly.app.domain…`)

No change. Keys carry the product's `id: String` from the existing `Product`
model.

### Data (`com.klearly.app.data…`)

No change. No API, DTO, Room or repository change.

### Presentation (`com.klearly.app.presentation…`)

- `presentation/navigation/NavKeys.kt` (new): the route types.
  ```kotlin
  import androidx.navigation3.runtime.NavKey
  import kotlinx.serialization.Serializable // verify:allow NavKeys must be @Serializable for rememberNavBackStack (Navigation 3)

  @Serializable data object ProductListKey : NavKey
  @Serializable data class ProductFormKey(val productId: String? = null) : NavKey
  ```
  `productId == null` is create, otherwise edit. Named `…Key` because
  `ProductListRoute` is already the list's screen-level composable. Keys
  carry only the id, never the product. `@Serializable` is required because
  `rememberNavBackStack` saves the keys across process death.
  Decided: this file is the only presentation file allowed to import
  `kotlinx.serialization`, through the `verify:allow` comment above; a
  later, separate chore makes `architecture.md` and `scripts/verify.sh`
  exempt `presentation/navigation` explicitly.
- `presentation/navigation/BackStack.kt` (new): pure helpers on
  `MutableList<NavKey>` (`NavBackStack` is a `MutableList`), so they are
  tested on the JVM with a plain list.
  - `internal fun MutableList<NavKey>.openProductForm(productId: String?)`:
    adds `ProductFormKey(productId)` unless the top entry is already a
    `ProductFormKey`. A quick second tap on the FAB or any row is ignored,
    so only one form opens (AC-6).
  - `internal fun MutableList<NavKey>.navigateBack()`: removes the top entry
    only when there is more than one, so the list (the root) is never
    removed. Used by both the back arrow and `NavDisplay`'s `onBack`; a
    second tap on the back arrow during the exit transition does nothing,
    and the screen never goes blank (AC-6).
  - `internal fun ProductFormKey.toMode(): ProductFormMode`:
    `productId?.let(ProductFormMode::Edit) ?: ProductFormMode.Create`.
- `presentation/navigation/KlearlyNavDisplay.kt` (new): `@Composable fun
  KlearlyNavDisplay(modifier: Modifier = Modifier)`:
  ```kotlin
  val backStack = rememberNavBackStack(ProductListKey)
  NavDisplay(
      backStack = backStack,
      onBack = { backStack.navigateBack() },
      entryDecorators = listOf(
          rememberSaveableStateHolderNavEntryDecorator(),
          rememberViewModelStoreNavEntryDecorator(),
      ),
      entryProvider = entryProvider {
          entry<ProductListKey> {
              ProductListRoute(
                  onAddProductClick = { backStack.openProductForm(null) },
                  onProductClick = { id -> backStack.openProductForm(id) },
              )
          }
          entry<ProductFormKey> { key ->
              ProductFormScreen(mode = key.toMode(), onBack = { backStack.navigateBack() })
          }
      },
      modifier = modifier,
  )
  ```
  - The saveable-state decorator comes first, then the ViewModel decorator,
    as Navigation 3 requires. The saveable-state decorator keeps the list's
    `rememberSaveable` and `LazyListState` while the form is on top, so the
    scroll position is kept (AC-5).
  - Back handling: `NavDisplay` intercepts system back (button, gesture and
    predictive back) only while there is an entry below the top one, and
    calls `onBack`. On the list (one entry) system back is not intercepted,
    so it leaves the app as it does today.
  - `rememberNavBackStack` saves the keys with `rememberSaveable`, so the
    back stack and the form's mode and id survive rotation and process death
    (AC-8). Exact signatures (`onBack` type, decorator function names) are
    checked against the version chosen in step 1; if they differ from the
    above, the implementer uses that version's equivalent and says so.
- `presentation/App.kt`: `App()` shows `KlearlyNavDisplay()` instead of
  `ProductListRoute()`.
- `presentation/productform/ProductFormMode.kt` (new):
  ```kotlin
  sealed interface ProductFormMode {
      data object Create : ProductFormMode
      data class Edit(val productId: String) : ProductFormMode
  }
  @StringRes internal fun ProductFormMode.titleRes(): Int  // exhaustive when, no else
  ```
  The screen gets a mode, not a nullable id, so later features can `when`
  over it.
- `presentation/productform/ProductFormScreen.kt` (new): `@Composable fun
  ProductFormScreen(mode: ProductFormMode, onBack: () -> Unit, modifier:
  Modifier = Modifier)`. A `Scaffold` with a `TopAppBar` whose title is
  `stringResource(mode.titleRes())` and whose `navigationIcon` is an
  `IconButton(onClick = onBack)` with `painterResource(R.drawable.ic_arrow_back)`
  and `contentDescription = stringResource(R.string.common_navigate_up_cd)`.
  The body is the centered `product_form_placeholder` text. Decided: the edit
  form shows neither the product id nor its name (showing the name needs a
  product lookup, which belongs to the edit feature). Previews for create
  and edit.
  - Decided: no ViewModel and no `ProductFormUiState`. The placeholder has
    no state, no repository call and no action beyond back, and
    `architecture.md` doesn't want classes that only forward. The create/edit
    feature adds `ProductFormViewModel` and its Koin binding, and passes the
    id from the key (for example `koinViewModel { parametersOf(key.productId) }`);
    the entry's `ViewModelStore` from the decorator scopes it to that form.
- `presentation/productlist/ProductListScreen.kt`:
  - `ProductListRoute(onAddProductClick: () -> Unit, onProductClick: (String)
    -> Unit, viewModel: ProductListViewModel = koinViewModel())` passes both
    through.
  - `ProductListScreen(…, onAddProductClick: () -> Unit, onProductClick:
    (String) -> Unit, modifier)`.
  - Decided: a standard Material 3 FAB, not a top-bar action or an extended
    FAB. `Scaffold(floatingActionButton = { FloatingActionButton(onClick =
    onAddProductClick) { Icon(painterResource(R.drawable.ic_add),
    contentDescription = stringResource(R.string.product_list_add_cd)) } })`,
    at the bottom end and shown in every `ProductListContent` state (AC-1).
  - The list's `LazyColumn` gets 88 dp of bottom `contentPadding` (FAB
    height 56 dp + 16 dp margin + 16 dp) so the last row can scroll clear of
    the FAB (AC-1).
  - `ProductRow(product, onFavoriteClick, onProductClick)`: the `Row` gets
    `Modifier.clickable(onClickLabel =
    stringResource(R.string.product_list_edit_action)) {
    onProductClick(product.id) }` before its padding, so the whole row
    ripples. The `IconToggleButton` inside handles its own taps, so a tap on
    the star never reaches the row (AC-4). `clickable` merges the name and
    price into one TalkBack item; the star keeps its own node because it is
    itself clickable (AC-9).
  - Decided: every row opens the edit form, including built-in (read-only)
    products. All 13 API products are built-in and the domain `Product` has
    no user-created flag, so hiding or disabling the tap for them would leave
    no row tappable. The edit feature decides how read-only products behave
    (for example a notice on the form, or `error_item_read_only` on save) and
    adds the user-created flag to `Product` (a model-field chore with its
    mapping).
  - Previews pass `{}` for the new callbacks.
- `ProductListViewModel` and `ProductListUiState`: unchanged. Navigation is a
  UI event handled by callbacks, not ViewModel state.
- Icons: `app/src/main/res/drawable/ic_add.xml` and `ic_arrow_back.xml`
  (24 dp vector drawables from Material Symbols, Apache 2.0), like the star
  icons, so no `material-icons` dependency. `ic_arrow_back` sets
  `android:autoMirrored="true"` for right-to-left languages.

### ViewModel scope

Today `koinViewModel()` in `ProductListRoute` is scoped to the activity.
With `rememberViewModelStoreNavEntryDecorator()`, `LocalViewModelStoreOwner`
inside each entry is that entry's own store, so `koinViewModel()` scopes
`ProductListViewModel` to the `ProductListKey` entry. The list entry stays
on the back stack while the form is on top, so the same ViewModel is used
when the user comes back: its `init` (`refreshIfStale()`) does not run again
and no request is made (AC-5). The store survives rotation, as before. An
entry's store is cleared when the entry is removed from the back stack; the
list entry is never removed (`navigateBack()` keeps the root), and a removed
form entry has no ViewModel yet.

### DI (`com.klearly.app.di`)

No change. No new ViewModel or binding, and no `koin-compose-navigation3`
module: plain `koinViewModel()` already uses the entry's
`LocalViewModelStoreOwner`. `KoinModulesTest` must still pass.

### Data flow

Tap FAB → `onAddProductClick` → `backStack.openProductForm(null)` → back
stack `[ProductListKey, ProductFormKey(null)]` → `NavDisplay` shows
`ProductFormScreen(mode = Create)`. Tap row → `onProductClick(id)` →
`ProductFormKey(id)` → `ProductFormScreen(mode = Edit(id))`. Back arrow or
system back → `navigateBack()` removes the form key → `NavDisplay` shows the
kept list entry with the same `ProductListViewModel`, still observing Room.
Nothing reads or writes Room or the network along the way.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| Entry point used offline or after the daily limit | none: no request | the form opens; no message |
| Row of a built-in (read-only) product tapped | none: no write is made | the edit form opens; read-only handling comes with the edit feature (`error_item_read_only` then) |
| Row with no name, no price or `data: null` | none | the edit form opens with that row's `id` |
| Refresh error snackbar pending when the form opens | none: unchanged | the list's `errorMessage` stays in the list's ViewModel and the snackbar shows when the user is back on the list (it isn't lost, since the ViewModel is kept) |
| Product removed by a refresh while its edit form is open | none: the placeholder loads nothing | the form stays as is; `NotFound` handling comes with the edit feature |

No new `ProductError` case and no new `error_…` string.

## Red flags

| Red flag | Handling |
|---|---|
| Rule change (prerequisite) | `architecture.md` and the stack line in `CLAUDE.md` say "Navigation Compose with type-safe routes". The pipeline changes both to Navigation 3 in its own `docs` commit after approval and before step 1 (see "Prerequisite"). No step of this spec touches `.claude/` or `CLAUDE.md`. |
| New dependency | App `implementation`: `androidx.navigation3:navigation3-runtime` and `androidx.navigation3:navigation3-ui` at `1.2.2` (one `androidx-navigation3` version), and `androidx.lifecycle:lifecycle-viewmodel-navigation3` on the existing `androidx-lifecycle` version ref (2.10.0). Checked on Google Maven (by the coordinator): navigation3 1.0.0–1.1.7, 1.2.1 and 1.2.2 need `minCompileSdk` 36, and only 1.2.0 needs 37; `lifecycle-viewmodel-navigation3` 2.10.0 needs 36, 2.11.x needs 37. Step 1 must confirm, with `./gradlew :app:dependencies --configuration debugRuntimeClasspath`, that `androidx.lifecycle:*` stays at 2.10.0, `androidx.activity:*` at 1.13.0 and Compose UI at the BOM's 1.11.4 (also note the resolved `androidx.savedstate` and `androidx.navigationevent` versions, and check that their AARs need at most compileSdk 36). If something is pulled up, fall back within 1.2.x (1.2.1, never 1.2.0) and then 1.1.x, newest first. No alpha, beta or RC. kotlinx.serialization is already applied (plugin and `kotlinx-serialization-json`). |
| Gradle / version catalog change | Same step: one `[versions]` entry (`androidx-navigation3`), three `[libraries]` entries, three `implementation(...)` lines. Nothing else. |
| Presentation import rule (`kotlinx.serialization.*` banned in presentation, checked by `scripts/verify.sh`) | `NavKey`s must be `@Serializable` for `rememberNavBackStack`. Only `presentation/navigation/NavKeys.kt` imports it, with `// verify:allow NavKeys must be @Serializable for rememberNavBackStack (Navigation 3)`. No JSON or DTO code in presentation. A later chore exempts `presentation/navigation` in the rule and the script. |
| ViewModel or UI state logic | None in ViewModels: `ProductListViewModel` and `ProductListUiState` are unchanged. The list ViewModel's scope moves from the activity to the list's back-stack entry, using the ViewModel entry decorator (see "ViewModel scope"); covered by the existing init-once test and the manual check. Back-stack helpers are tested on the JVM. |
| DI wiring change | None. |
| Room entity or schema change | None. |
| DTO field, `@SerialName` or API path change | None. The `@Serializable` keys are saved-state only, never sent to or parsed from the API. |
| `ProductError` / `DataResult` change | None. |
| Network calls | None new. Opening the form, rotating on it and going back make 0 requests. A typical session makes the same requests as before: 0 on a reopen within 24 h, 1 on first launch or when stale, plus 1 per pull to refresh or Retry. |
| Real API requests while building | 0. All tests are JVM tests with no network. The manual check makes 0 requests on a fresh catalog (at most 1 if the stored catalog is older than 24 h). |

## Strings

Added to `app/src/main/res/values/strings.xml`:

```xml
<!-- Common -->
<string name="common_navigate_up_cd">Navigate up</string>

<!-- Product list -->
<string name="product_list_add_cd">Add product</string>
<string name="product_list_edit_action">edit</string>

<!-- Product form -->
<string name="product_form_title_create">New product</string>
<string name="product_form_title_edit">Edit product</string>
<string name="product_form_placeholder">The product form is coming soon.</string>
```

Decided: this wording. `product_list_edit_action` is the row's
`onClickLabel`; TalkBack reads it as "double-tap to edit", hence lower case.

## Tests

- **Domain / data:** no change, no new tests. Existing tests must pass.
- **Presentation:**
  - `presentation/productform/ProductFormModeTest` (new, plain JVM):
    `Create.titleRes()` is `product_form_title_create`, `Edit("7").titleRes()`
    is `product_form_title_edit` → AC-2, AC-3.
  - `presentation/navigation/BackStackTest` (new, plain JVM, no Robolectric,
    no composition), on `mutableListOf<NavKey>(ProductListKey)`:
    - `openProductForm(null)` → `[ProductListKey, ProductFormKey(null)]`, and
      the top key's `toMode()` is `Create` → AC-2
    - `openProductForm("7")` → top is `ProductFormKey("7")`, `toMode()` is
      `Edit("7")` → AC-3
    - `openProductForm` twice (same or different id) → one form key, the
      first one → AC-6
    - `navigateBack()` from the form → `[ProductListKey]` → AC-5
    - `navigateBack()` twice, or on the list alone → `[ProductListKey]`
      stays → AC-6
    - `ProductFormKey.toMode()` mapping on its own (`null` → `Create`, `"7"`
      → `Edit("7")`) → AC-2, AC-3
  - `presentation/navigation/NavKeysTest` (new, plain JVM): each key
    round-trips through its kotlinx.serialization serializer
    (`ProductListKey`, `ProductFormKey(null)`, `ProductFormKey("7")`), so a
    key that stops being serializable fails a test instead of crashing on
    process death → AC-8 at the key level. (Test sources are not covered by
    the presentation import check.)
  - `presentation/productlist/ProductListViewModelTest`: unchanged; its
    existing "refreshIfStale runs once per ViewModel" case still covers the
    no-request part of AC-5 together with the manual check.
  - `presentation/productlist/ProductListScreenTest`: unchanged (`content()`
    and `snackbarMessage()` are unchanged). The FAB, row click, star
    separation, `NavDisplay` back handling and the entry decorators are
    composable behaviour with no Compose UI-test dependency, so they are in
    the manual check.
- **DI:** `di/KoinModulesTest` unchanged; must still pass.

## Manual check

On an emulator or device with a stored catalog less than 24 hours old, and
App Inspection → Network Inspector open. Expected real requests: 0.

1. Launch: the list shows with the "Add product" FAB at the bottom end.
   Scroll to the end: the last row's star is tappable above the FAB (AC-1).
2. Tap the FAB: "New product" form with back arrow and placeholder text, no
   fields (AC-2). No request in the Network Inspector.
3. Back arrow: the list, same scroll position, no loading indicator, no
   request (AC-5). Repeat with the system back gesture (with the predictive
   back preview on Android 15+) and the back button.
4. Scroll down, tap a row's name: "Edit product" form (AC-3). Do the same on
   the unnamed product and on a "No price" product. Back (AC-5).
5. Tap a star: it toggles, no form opens (AC-4).
6. Double-tap the FAB quickly, then press back once: the list shows. On the
   form, double-tap the back arrow: the list shows, the app stays open
   (AC-6). On the list, system back leaves the app as before.
7. Airplane mode: both entry points open the form with no message (AC-7).
8. On the edit form: rotate; then enable Developer options → "Don't keep
   activities", go home and return. The edit form is still shown, and back
   returns to the list (AC-8).
9. TalkBack: FAB reads "Add product, button"; a row reads its name and price
   and "double-tap to edit"; the star is a separate item; the form's back
   arrow reads "Navigate up, button" (AC-9).
10. Dark mode, large font, and a right-to-left language (pseudo-locale
    `ar-XB`): the back arrow points the right way and the FAB doesn't cover
    unreachable content.
11. On the list with no connection, pull to refresh, then open the form
    before the snackbar shows: back on the list, the error snackbar still
    shows once.
12. Read the README section (AC-10).

## Implementation steps

Each step builds, passes `scripts/verify.sh` and is one commit. Before
step 1, the pipeline commits the Navigation 3 update to `architecture.md`
and `CLAUDE.md` (see "Prerequisite").

1. **Add Navigation 3** (`build`): `gradle/libs.versions.toml`
   (`androidx-navigation3 = "1.2.2"`, libraries
   `androidx-navigation3-runtime`, `androidx-navigation3-ui`,
   `androidx-lifecycle-viewmodel-navigation3` on `androidx-lifecycle`),
   `app/build.gradle.kts` (three `implementation(...)` lines). Nothing else.
   Run the dependency checks under Red flags and report the chosen versions
   and the resolved lifecycle, activity, Compose UI, savedstate and
   navigationevent versions.
2. **Add placeholder product form screen** (`feat`):
   `presentation/productform/ProductFormMode.kt`,
   `presentation/productform/ProductFormScreen.kt` (with previews),
   `res/drawable/ic_arrow_back.xml`, strings `common_navigate_up_cd`,
   `product_form_title_create`, `product_form_title_edit`,
   `product_form_placeholder`, `ProductFormModeTest`. Not reachable yet.
   Covers the screen part of AC-2, AC-3, AC-9.
3. **Show screens through NavDisplay** (`feat`):
   `presentation/navigation/NavKeys.kt` (with the `verify:allow` import),
   `presentation/navigation/BackStack.kt`,
   `presentation/navigation/KlearlyNavDisplay.kt` (back stack, decorators,
   entry provider, `onBack`), `presentation/App.kt`. `ProductListRoute` gets
   its two callback parameters, passed through to `ProductListScreen` but not
   used by any button yet (the entry provider already passes
   `openProductForm`). `BackStackTest`, `NavKeysTest`. The app looks and
   behaves as before. Covers AC-5, AC-6, AC-8 at the back-stack level.
4. **Open the product form from the list** (`feat`):
   `presentation/productlist/ProductListScreen.kt` (FAB, bottom content
   padding, clickable row with `onClickLabel`, preview callbacks),
   `res/drawable/ic_add.xml`, strings `product_list_add_cd`,
   `product_list_edit_action`. After this step the feature works end to end
   and the manual check can run. Covers AC-1 to AC-4, AC-7, AC-9.
5. **Document screens and navigation in the README** (`docs`): a "Screens"
   section (list and placeholder form, Navigation 3 back stack, create
   without an id, edit with the product's id, back returns to the kept list
   with no request, the form makes no requests yet). Covers AC-10.

## Open questions

None.
