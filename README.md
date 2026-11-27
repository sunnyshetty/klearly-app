# Klearly

Klearly is an Android app (Kotlin, Jetpack Compose, Material 3) that shows the
product catalog from [restful-api.dev](https://api.restful-api.dev/objects).
The catalog is stored in Room, so it shows right away on every launch and
still works offline.

Stack: Retrofit + OkHttp + kotlinx.serialization, Room (KSP), Koin,
Navigation 3, Material 3.
The app is a single `:app` module, layered by package
(`domain`, `data`, `presentation`, `di`). See `CLAUDE.md` and
`.claude/rules/` for the project rules.

## Build and test

```bash
./gradlew :app:assembleDebug   # build the debug APK
scripts/verify.sh              # rule checks, build and all unit tests
scripts/verify.sh --rules      # rule checks only (no Gradle)
```

`scripts/verify.sh` runs `:app:assembleDebug` and `:app:testDebugUnitTest`
after the rule checks. A change is not done until it passes.

The unit tests never call the real API. Network tests use MockWebServer with
responses recorded from `GET /objects` (in
`app/src/test/resources/fixtures/`). Error responses (429, 404, 405, 500,
invalid JSON, dropped connection) are synthetic and labelled as such. Room
tests run on the JVM with Robolectric and an in-memory database.

## How prices are read

The API's `data` map is not consistent: some items have `price`, some have
`Price` (as a string), some have no price at all, and one has `data: null`.
The mapper (`data/mapper/ProductMapper.kt`) normalizes this once, when the
response is stored. The rule is:

1. **Lowercase `price` wins.** If the `data` map has a key `price`, its value
   is used, even if other casings such as `Price` are also present.
2. **`price: null` means no price.** A `price` key whose value is JSON `null`
   counts as present: the product has no price, and the mapper does **not**
   fall back to `Price` or any other key.
3. **Other casings only when `price` is missing.** Only if there is no `price`
   key at all, the first key that equals `price` ignoring case (`Price`,
   `PRICE`, …) is used.
4. **Numbers and numeric strings are prices.** A JSON number is used as is. A
   string is trimmed and parsed as a decimal (`" 419.99 "` → 419.99).
5. **Anything else is no price:** a string that isn't a number, a boolean, an
   object, an array, no price key, or `data: null`.

A missing price is never an error, and no product is dropped because of its
`data`. The price is kept as an exact decimal (`BigDecimal`).

Examples from the recorded `GET /objects` response:

| Product (id) | `data` | Shown as |
|---|---|---|
| Apple iPhone 11, 64GB (4) | `"price": 389.99` | 389.99 |
| Apple AirPods (6) | `"price": 120` | 120.00 |
| Apple iPad Air (12) | `"Price": "419.99"` | 419.99 |
| Google Pixel 6 Pro (1) | no price key | No price |
| Apple iPhone 12 Mini, 256GB, Blue (2) | `data: null` | No price |

The list shows the price as a plain number in the device locale with two
decimals and no currency symbol, since the API gives none ("389.99" or
"389,99"). A product without a price shows "No price". A product whose name is
missing or blank shows "Unnamed product".

The rest of the `data` map (color, capacity, …) is not shown in the list. It
is stored as raw JSON for a later detail screen.

## When the catalog is fetched

The API allows **50 requests a day**, so the app calls `GET /objects` only
when it has to:

- **First launch** (nothing stored): the list loads once.
- **Stale catalog:** when the list opens and the last successful refresh was
  **24 hours** ago or more, the stored list shows right away and is refreshed
  once in the background.
- **Pull to refresh:** always makes one request. Pulling again while a refresh
  runs starts no second request.
- **Retry:** the Retry button on the full-screen error makes one request.

It does **not** fetch on rotation, when the app is reopened within 24 hours,
or when the screen is shown again. The first launch makes 1 request. After
that, at most 1 background refresh every 24 hours, plus 1 per pull-to-refresh
or Retry.

There are **no automatic retries**. The app never retries a failed request on
its own, and OkHttp is set up with `retryOnConnectionFailure(false)` so it
doesn't replay a dropped request either. Requests time out after 15 seconds.

The screen always shows what Room holds. A refresh only changes what is
stored, and a failed refresh leaves the stored catalog and its "Last updated"
time untouched. If the user closes the screen while a refresh runs, the
request is cancelled and no error shows for it.

## User-created products are kept

Each stored product has a `source` column: `BUILT_IN` for products from
`GET /objects`, `USER` for products the user creates (added by later
features). A refresh deletes and replaces only the `BUILT_IN` rows, in one
transaction together with the refresh time. `USER` rows are never touched by a
refresh. Inside the favorites group and inside the rest of the list (see
[Favorites](#favorites)), built-in products come first, in the order the API
returns them, then user-created ones. A user-created product can be a
favorite like any other.

The database is schema version 2, exported to `app/schemas/` (`1.json` and
`2.json`). Version 2 only adds the `favorites` table. An auto migration from
version 1 creates that table and leaves `products` and `catalog_sync` as they
are, so an app update keeps the stored catalog and its "Last updated" time,
with no product marked as a favorite. The migration is tested
(`KlearlyDatabaseMigrationTest`): the test builds a real version-1 database
from the committed `1.json`, opens it with the current database and checks
that the rows are kept. There is no destructive migration fallback, because it
would wipe user-created products and favorites.

## Favorites

Each row in the list has a star button. Tapping it marks the product as a
favorite (filled star) or clears the mark (outlined star).

- **Stored on the device only.** Favorites are stored in their own Room table,
  `favorites` (product id and the time it was marked). They are never sent to
  the API.
- **No network request.** A toggle writes only to Room, so it works offline
  and when the daily limit is reached, and it never shows an error. It doesn't
  count towards the 50 requests a day.
- **Listed first.** The list shows all favorites first, then all other
  products. Inside each group the usual catalog order is kept: built-in
  products in API order, then user-created ones. Unstarring a product puts it
  back in its usual place. The row moves with an animation, and the
  list doesn't scroll by itself.
- **Kept across refreshes and restarts.** A refresh deletes and replaces the
  built-in rows in `products`, but never touches `favorites`. The table has no
  foreign key to `products`: with a cascading delete, every refresh would wipe
  the favorites, and without it the refresh's delete would fail. Since Room is
  on disk, favorites also survive closing the app or the process being killed.
- **A favorite comes back with its product.** If a refresh no longer returns
  a favorite product, the product leaves the list like any other removed
  product, but its `favorites` row stays. If a later refresh returns a product
  with the same id, it shows as a favorite again.

For TalkBack, the star reads "Favorite <product name>" (or "Favorite Unnamed
product") with its on or off state.

## Screens

The app has two screens:

- **Product list:** the catalog, as described above. It is the start screen.
- **Product form:** creates a new product or edits an existing one.

There are two ways to open the form from the list:

- **"Add product":** the floating button at the bottom end of the list opens
  the form in create mode ("New product"), with no product id. The button is
  shown in every state of the list (loading, error, empty or products shown).
  The list has extra space at the bottom, so the last row can scroll clear of
  the button.
- **A row tap:** tapping a product row anywhere except its star opens the form
  in edit mode ("Edit product") with that product's id, pre-filled with its
  current name and price. The star still only toggles the favorite. Every row
  opens the edit form, including built-in products, which the API treats as
  read-only: opening and editing one is allowed, and the read-only error
  (below) shows only when Save is actually tapped.

The back arrow, the system back button and the back gesture (with predictive
back) return to the list. On the list, back leaves the app as before. A quick
second tap on "Add product", a row or the back arrow does nothing, so only one
form opens and the list is never removed.

### Create and edit

The form has two fields, **Name** and **Price** (a decimal keyboard), each
with its own validation error shown once the field has been touched:

- **Name** must not be blank → "Name is required".
- **Price** must be a positive number with at most two decimal places →
  "Enter a valid price (e.g. 12.99)". A plain integer like `10` is valid, and
  is shown formatted to two decimals the next time the product is opened for
  edit.

**Save** is disabled until both fields are valid, and disabled again (with
fields and the back arrow) while the request is in flight, with a progress
indicator in its place. On success the app returns to the list, where the
created or updated product is visible immediately — a create is stored with
`ProductSource.USER`, positioned ahead of other user-created products but
still after the built-in ones; an edit keeps the product's existing id,
position, source and favorite mark. Neither makes an extra `GET`. On failure
(see the error table below) a snackbar shows the message, the edits stay on
screen, and the fields re-enable.

The form's state — the two fields, and whether the edited product could not
be found — is kept in `SavedStateHandle`, so a half-filled form, or an
in-progress edit, survives rotation and the app's process being killed in the
background. An edited product that no longer exists in the stored catalog
shows "This product doesn't exist anymore." with the fields left empty and
disabled; this check is local (Room), so it costs no request either.

### Delete

A product can be deleted from either screen:

- **The list:** swiping a row reveals a delete icon in the background. The
  swipe always snaps back — swiping alone can never delete anything, only
  tapping the revealed icon does. For TalkBack, deleting is also reachable
  as a custom action on the row, with no gesture needed.
- **The form:** in edit mode only (never while creating, and never for a
  product that's already missing), a delete icon sits next to Save in the
  top bar.

Both entry points show the same confirmation dialog ("Delete product?"
/ "This removes “<name>”. This can't be undone.", with **Delete**/**Cancel**
buttons) before anything is sent. While the request is in flight the dialog
can't be dismissed or re-confirmed. On success the product and any favorite
mark on it are removed from Room in one transaction, calling `DELETE
/objects/{id}` first; from the list the row just disappears, and from the
form the app returns to the list. On failure the dialog closes and a
snackbar shows the matching message (including the read-only message for a
built-in product); nothing is removed.

**Navigation 3.** The app owns its back stack, a list of `NavKey`s
(`presentation/navigation/NavKeys.kt`): `ProductListKey` at the root and
`ProductFormKey(productId)` on top, where a `null` id means create.
`KlearlyNavDisplay` keeps it with `rememberNavBackStack`, so the back stack,
and with it the form's mode and product id, survives rotation and the process
being killed in the background. `NavDisplay` shows the entry on top. The
helpers that change the stack (`openProductForm`, `navigateBack`) are in
`presentation/navigation/BackStack.kt`.

**No requests.** Opening the form, rotating on it and going back make no
network requests, so they work offline and when the daily limit is reached.
Each back-stack entry has its own `ViewModelStore`, and the list entry stays
on the stack while the form is open. Back on the list, the same
`ProductListViewModel` is used: the list isn't refreshed, no loading indicator
shows, and the scroll position, favorites and "Last updated" time are as they
were. An error snackbar that was pending when the form opened shows when the
user is back on the list.

For TalkBack, the button reads "Add product", a row reads its name and price
as one item followed by "double-tap to edit" (the star stays a separate item),
and the form's back arrow reads "Navigate up".

## What the user sees on errors

With a stored catalog, the list stays on screen with its "Last updated" time,
and the error shows in a snackbar. With nothing stored (first launch), the
error shows full screen with a **Retry** button instead of an empty list.

| Situation | Error | Message |
|---|---|---|
| No connection, DNS failure, timeout | `Network` | "Can't reach the server. Check your connection and try again." |
| HTTP 429, daily limit reached | `RateLimited` | "The daily request limit has been reached. Try again later." |
| HTTP 5xx, any other status, invalid JSON | `Unknown` (logged) | "Something went wrong. Try again later." |
| HTTP 404 (not expected from the list) | `NotFound` | "This product doesn't exist anymore." |
| HTTP 405 (not expected from the list) | `ReadOnly` | "This product can't be changed." |

All failures are turned into these typed errors in one place
(`data/remote/SafeApiCall.kt`), so none of them crash the app. Unexpected
failures (`Unknown`) are logged with Timber in debug builds.

**429 and 405 are not confirmed.** These codes come from the project's error
rules, not from real responses: confirming the rate-limit response would take
more than 50 requests. If the real limit response uses a different code, the
app shows "Something went wrong" instead, without crashing. That response
should then be recorded and the mapping fixed.

## Limitations, trade-offs and what I'd do with more time

**Known limitations:**
- There is no product detail screen. The non-price fields the API returns
  (color, capacity, generation, …) are stored as raw JSON but never shown.
- The 429 and 405 mappings above are unconfirmed against the real API (see
  above) — the request budget didn't allow for triggering them deliberately.
- The reveal window on the list's swipe-to-delete is short: `SwipeToDismissBox`
  is built for dismiss-and-remove, not reveal-and-hold, so the icon is tappable
  only during its snap-back animation rather than staying open until the user
  acts elsewhere. It's a real `SwipeToDismissBox` limitation, not a bug, but a
  true "stay open" state would need a custom 3-anchor drag instead.
- There's no automated Compose UI test harness in this project (no
  `androidTest`/`compose-ui-test` dependency): screen-level interactions
  (taps, swipes, previews, accessibility semantics) are covered by manual
  checks and by JVM tests of the pure state/logic behind them, not by
  instrumented UI tests.
- Offline-created or offline-edited products have no retry queue: if Save
  fails, the edit stays on screen for the user to retry by hand, but nothing
  retries automatically or persists a pending change across the app being
  closed.

**Trade-offs made deliberately, explained where they're most relevant in this
README:**
- Room as the single source of truth, with the network only ever refreshing
  it, rather than the UI reading network and cache separately (see "When the
  catalog is fetched").
- No destructive migration fallback, favoring data safety over being able to
  change the schema freely (see "User-created products are kept").
- Error handling is five fixed types mapped once in `safeApiCall`, rather than
  surfacing raw HTTP/exception detail to the UI (see "What the user sees on
  errors").

**With more time, I would:**
- Add a product detail screen showing the full `data` map.
- Record the real rate-limit (and ideally read-only) responses once a test
  account/budget allows it, and adjust the error mapping if the codes differ.
- Add a Compose UI test setup (`androidTest` + `compose-ui-test`) for the
  screen-level behavior that's currently only covered by JVM tests and manual
  checks: the list's swipe gesture, the dialogs, and accessibility semantics.
- Replace the list's swipe-to-delete with a proper reveal-and-hold gesture
  (a 3-anchor `AnchoredDraggableState`) instead of reusing
  `SwipeToDismissBox`'s dismiss-and-snap-back behavior.
- Queue a failed create/edit/delete for retry instead of just leaving it for
  the user to redo by hand, so a dropped connection doesn't lose the attempt.
- Add a proper Material 3 theme (colors, typography, a launcher icon) instead
  of the current default styling. Per-product branding isn't on this list:
  the API has no brand/logo field, so it would mean guessing a brand from the
  product name rather than handling real data.
- Have the AI pipeline that built this app branch each change off `main`
  instead of committing straight to it, for easier review before merging.
