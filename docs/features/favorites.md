# Favorites

- **Status:** done
- **Slug:** `favorites` (this file is `docs/features/favorites.md`)
- **Request:** "For each item make a star button to mark it as a favorite.
  * Favorited products appear at the top of the list.
  * Store favorites on the device (not in the API)
  * They are kept after the app is closed and reopened."

## Summary

Each row in the product list gets a star button that marks the product as a
favorite or clears the mark. Favorites are listed first, and inside each group
(favorites, then the rest) the current catalog order stays the same.
Favorites are stored only on the device, in a new Room table. They survive app
restarts, catalog refreshes and the app update that adds them, and they never
cost an API request.

This builds on `docs/features/product-catalog.md` (list screen, Room database
version 1, `OfflineFirstProductRepository`). Nothing about fetching the
catalog changes.

## Acceptance criteria

- [x] **AC-1:** Given the product list, when it shows, then every row (including
  a product without a name or a price) has a star button next to the price.
  The star is outlined when the product is not a favorite and filled when it
  is.
- [x] **AC-2:** Given a product that is not a favorite, when the user taps its
  star, then the star becomes filled and the product moves into the
  favorites group at the top of the list. No network request is made, and no
  message shows.
- [x] **AC-3:** Given a favorite, when the user taps its filled star, then the
  star becomes outlined and the product goes back to its usual place in the
  catalog order. No network request is made.
- [x] **AC-4:** Given several favorites and non-favorites, when the list shows,
  then all favorites come first, then all other products. Inside each group
  the catalog order is kept: built-in products in API order (`position`),
  then user-created products, then by `id`. Decided: the favorites group
  uses the same catalog order, not "most recently favorited first".
- [x] **AC-5:** Given products marked as favorites, when the app is closed
  (including the process being killed) and opened again, then the same
  products are still favorites and still at the top. Reopening makes no extra
  request; the 24-hour staleness rule from `product-catalog` still applies.
- [x] **AC-6:** Given products marked as favorites, when the catalog is refreshed
  (pull to refresh, Retry, or the stale-catalog refresh on start), then the
  favorites still have a filled star and stay at the top once the refreshed
  list shows. A refresh that fails (no connection, 429, 5xx) also leaves the
  favorites unchanged.
- [x] **AC-7:** Given no connection, the daily request limit reached, or a
  built-in product the API treats as read-only (405 on writes), when the user
  taps a star, then the favorite still toggles at once, with no request and
  no error message. Favorites are local only.
- [x] **AC-8:** Given a device with the previous app version and a stored
  catalog (database version 1), when the app is updated and opened, then the
  stored products and their "Last updated" time are still there, no product
  is a favorite, the app doesn't crash, and no extra request is made because
  of the update.
- [x] **AC-9:** Given a favorite that the next `GET /objects` response no longer
  contains, when the refresh completes, then the product disappears from the
  list like any other removed product (no star, no row, no error). If a later
  response returns a product with the same `id`, it shows as a favorite again.
- [x] **AC-10:** Given a user-created product (`source = USER`, written by later
  features), when it is marked as a favorite, then it moves into the favorites
  group, and it stays a favorite across refreshes like a built-in one.
  (Data-level only: no screen creates `USER` products yet.)
- [x] **AC-11:** Given the user taps the same star twice quickly, when both taps
  are handled, then the product ends up in the state it started in (two
  toggles), and the star and the list order agree with what is stored.
- [x] **AC-12:** Given TalkBack is on, when focus reaches a star, then it reads
  the product's name (or "Unnamed product"), that it's a favorite toggle, and
  whether it's on or off; double-tapping toggles it. The star's touch target
  is at least 48 × 48 dp.
- [x] **AC-13:** Given the README, when a developer reads it, then it explains
  that favorites are stored on the device only, that they come first in the
  list, that refreshes keep them, and that the database is now version 2 with
  a tested migration.

## Out of scope

- Syncing favorites to the API or across devices. Favorites never touch the
  network.
- A separate favorites screen, tab, filter or "Favorites" section header in
  the list.
- Undo snackbar after toggling, and any confirmation dialog.
- A star on a product detail screen (there is no detail screen yet).
- Deleting favorites for products the API no longer returns (see AC-9; the
  orphan rows are harmless and cheap).
- Backup/restore of favorites beyond what Android does for the app's
  database by default.
- Any change to how or when the catalog is fetched.

## Design

### Storage choice

Favorites live in their own Room table `favorites`, not as a column on
`products`. `CatalogDao.replaceBuiltIn` deletes and re-inserts every
`BUILT_IN` row on each refresh, so a flag on the `products` row would be
wiped on every refresh. A separate table keyed by product `id` is untouched
by `replaceBuiltIn`, and it works for `USER` products too without changes.

There is **no foreign key** from `favorites` to `products`. A foreign key
with `ON DELETE CASCADE` would delete every favorite on each refresh (the
built-in rows are deleted and re-inserted), and a foreign key without the
cascade would make that delete fail. Orphan rows (a favorite whose product is
no longer stored) are not shown, because the list query starts from
`products`, and they come back if the product returns (AC-9).

DataStore or SharedPreferences are not used: Room is already the source of
truth, the list needs favorites joined and sorted in one query, and a new
DataStore would be a new dependency.

### Domain (`com.klearly.app.domain…`)

- `domain/model/Product.kt`: add `val isFavorite: Boolean = false`. The
  default keeps existing call sites (previews, tests, fakes) compiling.
- `domain/repository/ProductRepository.kt`: add
  `suspend fun toggleFavorite(productId: String)`. It flips the stored
  favorite state of one product. Decided: it returns `Unit`, not
  `DataResult`. It's a local write with no `ProductError` that applies,
  and `error-handling.md` allows no `try/catch` around database calls, so a
  Room failure surfaces the same way as for every other Room read and write.
- No use case: the toggle is one repository call.

### Data (`com.klearly.app.data…`)

- `data/local/FavoriteEntity.kt` (new): `@Entity(tableName = "favorites")`
  with `product_id` TEXT primary key and `favorited_at` INTEGER (epoch
  millis, not null). `favorited_at` is not used for sorting in this feature
  (decided: catalog order inside the favorites group), but it's stored now so a later "most recently
  favorited first" order doesn't need a third schema version.
- `data/local/KlearlyDatabase.kt`: `entities = [ProductEntity,
  CatalogSyncEntity, FavoriteEntity]`, `version = 2`,
  `autoMigrations = [AutoMigration(from = 1, to = 2)]`. The migration only
  creates the `favorites` table, which Room's auto migration handles without
  a spec class, using the committed `1.json` and the new exported `2.json`
  (`app/schemas/com.klearly.app.data.local.KlearlyDatabase/2.json`). Still no
  `fallbackToDestructiveMigration`. Because the auto migration is declared in
  the `@Database` annotation, `di/DatabaseModule.kt` doesn't change. The
  class comment is updated to say version 2.
- `data/local/ProductWithFavorite.kt` (new): a query result, not an entity:
  `data class ProductWithFavorite(@Embedded val product: ProductEntity,
  @ColumnInfo(name = "is_favorite") val isFavorite: Boolean)`. It stays in
  `data.local`, like the entities.
- `data/local/CatalogDao.kt`:
  - `observeProducts(): Flow<List<ProductWithFavorite>>` (return type
    changed):
    ```sql
    SELECT products.*, (favorites.product_id IS NOT NULL) AS is_favorite
    FROM products
    LEFT JOIN favorites ON favorites.product_id = products.id
    ORDER BY is_favorite DESC,
             CASE products.source WHEN 'BUILT_IN' THEN 0 ELSE 1 END,
             products.position, products.id
    ```
    Room tracks both tables, so the `Flow` emits again when either changes.
  - `@Transaction suspend fun toggleFavorite(productId: String, favoritedAt:
    Long)`: if `isFavorite(productId)` then `deleteFavorite(productId)`,
    else `insertFavorite(FavoriteEntity(productId, favoritedAt))`. Room runs
    transactions one at a time, so two quick taps give two real toggles
    (AC-11) instead of two "set to true" writes.
  - Helpers: `@Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE product_id
    = :productId)") suspend fun isFavorite(productId: String): Boolean`,
    `@Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun
    insertFavorite(favorite: FavoriteEntity)`, `@Query("DELETE FROM
    favorites WHERE product_id = :productId") suspend fun
    deleteFavorite(productId: String)`.
  - `replaceBuiltIn`, `deleteBySource` and the rest are unchanged. They never
    touch `favorites`.
  - A separate `FavoriteDao` is not added: keeping the methods in
    `CatalogDao` avoids a DI change, and the join query has to live with the
    products query anyway.
- `data/mapper/ProductMapper.kt`: `ProductEntity.toDomain(isFavorite:
  Boolean = false): Product` passes the flag through, and new
  `ProductWithFavorite.toDomain(): Product = product.toDomain(isFavorite)`.
  `ProductDto.toEntity` is unchanged.
- `data/repository/OfflineFirstProductRepository.kt`:
  - `observeProducts()` maps `ProductWithFavorite` with `toDomain()`.
  - `toggleFavorite(productId)` calls
    `dao.toggleFavorite(productId, clock.now().toEpochMilliseconds())`. No
    `safeApiCall`, no API call. The constructor is unchanged (it already
    has `Clock`).
- No DTO, API path or `safeApiCall` change.

### Presentation (`com.klearly.app.presentation…`)

- `presentation/productlist/ProductListUiState.kt`: unchanged. Each
  `Product` in `products` now carries `isFavorite`, and the order comes from
  the repository (the ViewModel doesn't sort).
- `presentation/productlist/ProductListViewModel.kt`: add
  `fun onFavoriteClick(productId: String)`, which launches
  `repository.toggleFavorite(productId)` in `viewModelScope`. It's not gated
  by `isRefreshing` (a toggle during a refresh is fine: the refresh never
  touches `favorites`), it doesn't change `refreshState`, and it sets no
  `errorMessage`. The new order and star state arrive through
  `observeProducts()` like every other change.
- `presentation/productlist/ProductListScreen.kt`:
  - `ProductListScreen(state, onRefresh, onRetry, onErrorShown,
    onFavoriteClick: (String) -> Unit, modifier)`. `ProductListRoute`
    passes `viewModel::onFavoriteClick`.
  - `ProductRow(product, onFavoriteClick)`: after the price, an
    `IconToggleButton(checked = product.isFavorite, onCheckedChange = {
    onFavoriteClick(product.id) })` (Material 3, minimum 48 dp touch target)
    with an `Icon` from `painterResource`: `R.drawable.ic_star` (filled,
    tinted `colorScheme.primary`) when favorite, `R.drawable.ic_star_border`
    (outlined, `onSurfaceVariant`) when not. `IconToggleButton` gives the
    toggle semantics, so TalkBack reads the on/off state. The icon's
    `contentDescription` is
    `stringResource(R.string.product_list_favorite_cd, name)`, where `name`
    is the same `displayName(…)` the row shows (AC-12). Decided: an
    `IconToggleButton` with "Favorite %1$s" (`product_list_favorite_cd`),
    with the on/off state from the toggle semantics, not a plain button
    with "Add/Remove %1$s to/from favorites" labels.
  - Icons: material3 1.4.0 no longer brings `material-icons-core`, so the
    two stars are added as vector drawables
    (`app/src/main/res/drawable/ic_star.xml`,
    `ic_star_border.xml`, 24 dp, from Material Symbols, Apache 2.0) instead
    of a new icons dependency.
  - Rows use `Modifier.animateItem()` inside `items(…, key = { it.id })`, so
    a starred product visibly moves to the top instead of jumping. Decided:
    animate with `Modifier.animateItem()`, and the list does not scroll
    automatically, so the user stays where they were.
  - Previews: the content preview's sample products get one favorite, so the
    filled and outlined stars both show. The refreshing preview shares the
    sample data, so it shows the favorite too. The other previews are
    unchanged.
  - `content()` and `snackbarMessage()` are unchanged: favorites don't affect
    which state the screen shows.

### DI (`com.klearly.app.di`)

No change. The auto migration is declared on `KlearlyDatabase`,
`CatalogDao` is already bound, and `OfflineFirstProductRepository` keeps its
constructor. `KoinModulesTest` keeps passing as is.

### Data flow

Tap star → `ProductListViewModel.onFavoriteClick(id)` →
`ProductRepository.toggleFavorite(id)` → `CatalogDao.toggleFavorite`
inserts or deletes a `favorites` row in one transaction → Room re-runs the
`observeProducts()` join → repository maps `ProductWithFavorite` to
`Product(isFavorite = …)` → ViewModel's existing `combine` emits a new
`ProductListUiState` → the row's star and position update. A refresh only
replaces `BUILT_IN` rows in `products`, so the join keeps marking the same
ids as favorites.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| Toggle while offline, rate-limited or on a read-only built-in item | none, the toggle makes no request | the star changes; no message |
| Refresh fails (Network, RateLimited, Unknown) while favorites exist | unchanged from `product-catalog` | unchanged (`error_network`, `error_rate_limited`, `error_unknown`); favorites and order kept |
| Favorite whose product is no longer returned by the API | none | the product isn't listed; the favorite comes back if the id returns |
| Two quick taps on the same star | none | two toggles, ending in the starting state |
| Room write fails (disk full, corrupt database) | none: not caught, per `error-handling.md` (no `try/catch` around database calls) | same behaviour as any other Room failure in the app (crash) |
| Database version 1 on update | none | auto migration 1 → 2 adds the empty `favorites` table; catalog kept |

No new `ProductError` case and no new `error_…` string.

## Red flags

| Red flag | Handling |
|---|---|
| Room entity or schema change | New entity `FavoriteEntity`, table `favorites` (`product_id` TEXT PK, `favorited_at` INTEGER). `KlearlyDatabase` version 1 → 2 with `AutoMigration(from = 1, to = 2)` (create table only, no change to `products` or `catalog_sync`). `2.json` exported and committed next to `1.json`. No destructive fallback. Tested by `KlearlyDatabaseMigrationTest` (step 2), which builds a real version-1 file from the committed `1.json`, fills it, opens it with the current `KlearlyDatabase` and checks the rows survive. |
| DAO change (`observeProducts` return type and query) | `observeProducts()` returns `ProductWithFavorite` with a `LEFT JOIN favorites`. The ordering is tested in `CatalogDaoTest`, including that `replaceBuiltIn` keeps favorites. The repository mapping changes in the same step so the build never breaks. |
| ViewModel or UI state logic | New `onFavoriteClick`. `ProductListUiState` itself is unchanged; `Product` gains `isFavorite`. Covered by `ProductListViewModelTest`. |
| New dependency | None planned. Icons are vector drawables (no `material-icons-core`). The migration test uses Robolectric plus the platform `SQLiteDatabase`, not `androidx.room:room-testing`. Decided: no room-testing dependency; the migration test builds a version-1 file from the committed `1.json` with Robolectric and `SQLiteDatabase`. |
| DTO field / API path | None. |
| `ProductError` / `DataResult` | None. Decided: `toggleFavorite` returns `Unit`. |
| DI wiring | None. |
| Network calls | None new. Toggling a star makes 0 requests. A typical session makes the same requests as before this feature: 0 on a reopen within 24 h, 1 on first launch or when stale, plus 1 per pull to refresh or Retry. The update to version 2 makes no request of its own. |
| Real API requests while building | 0. Tests use in-memory and file-backed Room under Robolectric, MockWebServer with the recorded `objects_list.json` where a refresh is needed, and `FakeProductRepository`. The manual check uses the normal app traffic (about 1 request, see Manual check). |

## Strings

Added to `app/src/main/res/values/strings.xml`, in the "Product list" group:

```xml
<string name="product_list_favorite_cd">Favorite %1$s</string>
```

`%1$s` is the row's display name (the product name, or `product_list_unnamed`).
The on/off state is read by TalkBack from the toggle semantics, so it isn't
part of the string. Decided: this wording, with `IconToggleButton`.

## Tests

- **Domain:** no logic. Covered through data and presentation tests.
- **Data:**
  - `data/local/KlearlyDatabaseMigrationTest` (new, Robolectric, file-backed
    database in the test's app context): reads the `createSql` and
    `setupQueries` from `app/schemas/com.klearly.app.data.local.KlearlyDatabase/1.json`
    (the test runs with the module as working directory) and runs them on a
    plain `SQLiteDatabase` with `PRAGMA user_version = 1`. It inserts a
    `BUILT_IN` row, a `USER` row and a `catalog_sync` row, closes it, then
    opens the same file with `Room.databaseBuilder(…, KlearlyDatabase::class.java, name)`
    (no destructive fallback). Checks in step 2: the version-1 file is
    upgraded and Room opens it without an exception (Room validates the
    migrated schema against version 2), the database is at version 2, the
    `BUILT_IN` and `USER` products and the last-refreshed time are kept
    unchanged, and the `favorites` table exists and is empty → AC-8 at the
    schema level. Checks added in step 3, once `ProductWithFavorite` and
    `CatalogDao.toggleFavorite` exist: every product has
    `is_favorite = false` through the joined `observeProducts()` query, and
    `toggleFavorite` works on the migrated database → completes AC-8.
  - `data/local/CatalogDaoTest` (in-memory Room), new cases:
    - `toggleFavorite` once marks the product, twice clears it → AC-2,
      AC-3, AC-11
    - favorites come first, each group keeps `BUILT_IN`, then `USER`, then
      `position`, then `id`; a `USER` favorite sorts into the favorites group
      → AC-4, AC-10
    - `replaceBuiltIn` keeps `favorites` rows; a favorite whose id is in the
      new list is still marked, one whose id is missing is not listed, and
      comes back marked when a later `replaceBuiltIn` contains the id → AC-6,
      AC-9
    - `observeProducts` emits again after a toggle → AC-2
    - existing cases updated for the `ProductWithFavorite` return type
      (assertions on `.product`, unchanged otherwise).
  - `data/mapper/ProductMapperTest`: `ProductWithFavorite.toDomain()` keeps
    `isFavorite` and all other fields; `ProductEntity.toDomain()` defaults to
    `false`. Existing cases unchanged.
  - `data/repository/OfflineFirstProductRepositoryTest` (MockWebServer +
    Room), new cases:
    - `toggleFavorite` makes 0 requests (`server.requestCount == 0`) and the
      product is emitted with `isFavorite = true` at the top → AC-2, AC-7
    - favorite survives a successful `refresh()` from the recorded fixture and
      a failed one (synthetic 429 and disconnect) → AC-6
    - persistence: with a file-backed database, toggle a favorite, close the
      database, build a new database and repository on the same file, and
      the product is still a favorite at the top, with `refreshIfStale()`
      making 0 requests on fresh data → AC-5
- **Presentation:**
  - `presentation/productlist/FakeProductRepository`: implements
    `toggleFavorite` by flipping `isFavorite` on the matching product in
    `products` and re-sorting favorites first (stable), and counts
    `toggleFavoriteCalls`.
  - `presentation/productlist/ProductListViewModelTest`, new cases:
    - `onFavoriteClick` calls `toggleFavorite` with the id once, and the new
      state comes through `uiState` → AC-2, AC-3
    - `onFavoriteClick` while a refresh runs still toggles, and doesn't change
      `isRefreshing` or `errorMessage` → AC-6, AC-7
    - `onFavoriteClick` makes no `refresh` or `refreshIfStale` call → AC-7
  - `presentation/productlist/ProductListScreenTest`: unchanged (`content()`
    is unchanged). The row composable has no new pure helper to test; the
    star's look and TalkBack output are in the manual check.
- **DI:** `di/KoinModulesTest` unchanged; it must still pass.

## Manual check

On an emulator or device. This makes about 1 real request (only if the
stored catalog is stale or empty; a pull to refresh in step 4 adds 1).

1. Install over the current version with a stored catalog: the list shows
   immediately with the same products and "Last updated" time, all stars
   outlined, no crash (AC-8, AC-1).
2. Star two products in the middle of the list: each star fills and the
   product moves to the top, with a visible move animation. Unstar one: it
   goes back to its place (AC-2, AC-3, AC-4).
3. Kill the app (swipe it away or `adb shell am force-stop`) and reopen: the
   favorites are still starred and at the top. App Inspection → Network
   shows no new request (AC-5).
4. Pull to refresh once: after the refresh, the favorites are still at the
   top (AC-6). Skip if the daily budget is tight; the repository test covers
   it.
5. Airplane mode: star and unstar a product. It works with no message
   (AC-7).
6. TalkBack: focus a star. It reads "Favorite <product name>", the toggle
   role and on/off, and double-tap toggles it. On the unnamed product it
   reads "Favorite Unnamed product" (AC-12).
7. Large font size and dark mode: the star stays visible and tappable and
   the name still wraps beside it.
8. Read the README section (AC-13).

## Implementation steps

Each step builds, passes `scripts/verify.sh` and is one commit.

1. **Add favorite flag to the product model** (`feat`):
   `domain/model/Product.kt` (`isFavorite: Boolean = false`),
   `data/mapper/ProductMapper.kt` (`ProductEntity.toDomain(isFavorite:
   Boolean = false)`), `ProductMapperTest` case for the flag. No behaviour
   change yet.
2. **Add favorites table and migration to database version 2** (`feat`):
   `data/local/FavoriteEntity.kt`, `data/local/KlearlyDatabase.kt`
   (version 2, `AutoMigration(1, 2)`, comment), exported
   `app/schemas/com.klearly.app.data.local.KlearlyDatabase/2.json`,
   `KlearlyDatabaseMigrationTest`. No DAO change yet. Covers AC-8 at the
   schema level.
3. **List favorites first in the catalog query** (`feat`):
   `data/local/ProductWithFavorite.kt`, `data/local/CatalogDao.kt`
   (`observeProducts` join and order, `toggleFavorite` transaction and its
   helpers), `data/mapper/ProductMapper.kt` (`ProductWithFavorite.toDomain()`),
   `data/repository/OfflineFirstProductRepository.kt` (`observeProducts`
   mapping only), `CatalogDaoTest` and `ProductMapperTest` cases, and
   `KlearlyDatabaseMigrationTest` (every product has `is_favorite = false`
   through the joined query; `toggleFavorite` works on the migrated
   database). Covers AC-4, AC-6, AC-9, AC-10, AC-11 at the DAO level, and
   completes AC-8.
4. **Add toggleFavorite to the product repository** (`feat`):
   `domain/repository/ProductRepository.kt` (`toggleFavorite`),
   `data/repository/OfflineFirstProductRepository.kt` (implementation),
   `app/src/test/java/com/klearly/app/presentation/productlist/FakeProductRepository.kt`
   (implementation and counter), `OfflineFirstProductRepositoryTest` cases.
   Covers AC-2, AC-5, AC-6, AC-7 at the data level.
5. **Toggle favorites from the product list ViewModel** (`feat`):
   `presentation/productlist/ProductListViewModel.kt` (`onFavoriteClick`),
   `ProductListViewModelTest` cases. Covers AC-2, AC-3, AC-6, AC-7.
6. **Add star button to product rows** (`feat`):
   `app/src/main/res/drawable/ic_star.xml`, `ic_star_border.xml`,
   `product_list_favorite_cd` in `strings.xml`,
   `presentation/productlist/ProductListScreen.kt` (`onFavoriteClick`
   parameter, `ProductListRoute` wiring, `IconToggleButton` in `ProductRow`,
   `animateItem()`, preview data with one favorite). Covers the UI of AC-1
   to AC-3 and AC-12. After this step the feature works end to end and the
   manual check can run.
7. **Document favorites in the README** (`docs`): a "Favorites" section
   (stored on the device only, never sent to the API, listed first with the
   catalog order kept inside each group, kept across refreshes and restarts,
   orphan favorites come back with their product). Update "User-created
   products are kept" for the new order and for schema version 2 with its
   tested migration. Covers AC-13.

## Open questions

None.
