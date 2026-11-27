# Klearly

Klearly is an Android app (Kotlin, Jetpack Compose, Material 3) that shows the
product catalog from [restful-api.dev](https://api.restful-api.dev/objects).
The catalog is stored in Room, so it shows right away on every launch and
still works offline.

Stack: Retrofit + OkHttp + kotlinx.serialization, Room (KSP), Koin, Material 3.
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
