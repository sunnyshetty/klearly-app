# Architecture boundaries

The app follows Clean Architecture inside the single `:app` module, separated by
package. Every Kotlin file under `app/src/main/java/com/klearly/app/` belongs to
one of these layers, except the composition-root files listed below.

Dependencies point inward: `presentation → domain ← data`. Domain depends on
nothing. Data and presentation never depend on each other.

**Stack:** Retrofit 3 + OkHttp 5 + kotlinx.serialization for networking, Room
(KSP) for local storage, Koin for DI, Navigation 3 (`@Serializable` `NavKey`s,
an app-owned back stack, `NavDisplay`).

**Folder structure:**

```text
com.klearly.app
├── MainActivity.kt          hosts the UI
├── KlearlyApplication.kt    starts Koin
├── di/                      Koin modules: the only place bindings live
├── domain/
│   ├── model/               Product and other business models
│   ├── repository/          repository interfaces
│   ├── error/               ProductError and DataResult (see error-handling.md)
│   └── usecase/             only when an action spans several calls
├── data/
│   ├── remote/              Retrofit API, safeApiCall, dto/ (raw API shapes, data kept as JsonObject)
│   ├── local/               Room database, DAO, entities, type converters
│   ├── mapper/              DTO ↔ entity ↔ domain; price/Price/null normalized here
│   ├── repository/          repository implementations
│   └── fake/                fake repositories for building the UI without requests
└── presentation/
    ├── App.kt
    ├── navigation/          NavKeys, back-stack helpers and NavDisplay
    ├── theme/
    ├── common/              shared UI pieces, UiText, ProductError → @StringRes
    └── <feature>/           one package per screen: Screen, ViewModel, UiState
                             (productlist, productdetail, productform)
```

**Data flow (offline-first):**
- Room is the single source of truth. Screens observe DAO `Flow`s through the
  repository and never read the network directly.
- A refresh fetches from the API and writes into Room. Built-in rows are
  replaced; products the user created (marked by a `source` column) are kept.
- Create, edit and delete call the API, then write the result into Room. They
  never reload the whole list.
- The list is fetched from the network only on first launch (empty database),
  on a manual refresh, or when the cache is stale. Never on each screen visit:
  the API allows 50 requests a day.
- When the network fails, the screen keeps showing the stored catalog, with
  when it was last updated and a clear error message.

**Domain (`com.klearly.app.domain…`)**
- Holds business models, repository interfaces and the error types the UI
  reacts to (for example rate-limited, read-only item, not found).
- Use cases are added only when an action combines several repository calls
  or holds real business logic. A use case that only forwards one call is not
  allowed; ViewModels call the repository interface directly instead.
- Pure Kotlin only. It may use `kotlinx.coroutines` (`Flow`, `suspend`).
- Banned imports:
  - `android.*` and `androidx.*`, all Android framework and Jetpack code
  - `com.klearly.app.data.*` and `com.klearly.app.presentation.*`
  - HTTP clients: `okhttp3.*`, `retrofit2.*`, `io.ktor.*`
  - `kotlinx.serialization.*`: `@Serializable` DTOs belong in `data`
  - DI framework APIs (`org.koin.*`, `dagger.*`): bindings belong in `di`

**Data (`com.klearly.app.data…`)**
- Talks to the restful-api.dev API, the Room database and the fake data
  source. It implements the domain repository interfaces.
- Room annotations, entities and DAOs stay in `data.local`. Entities never
  leave the data layer.
- Classes use plain constructor parameters. They don't import Koin; `di`
  creates them.
- DTOs stay inside `data`. The data layer exposes only domain models, converted
  by explicit mapper functions. This is where the inconsistent `data` map
  (`price` / `Price` / missing / `null`) is normalized. HTTP and parse failures
  become `ProductError` values via `safeApiCall`, never raw exceptions (see
  `error-handling.md`).
- Banned imports:
  - `androidx.compose.*` and `com.klearly.app.presentation.*`
  - `org.koin.*`: bindings belong in `di`

**Presentation (`com.klearly.app.presentation…`)**
- Holds composables, ViewModels, UI state and the theme.
- ViewModels extend `androidx.lifecycle.ViewModel` and expose state as
  `StateFlow<…UiState>`. They call domain interfaces or use cases only.
- Messages for users follow `localized-strings.md`. ViewModels map domain errors to
  `@StringRes` IDs or `UiText` and never hold a `Context`.
- Banned imports:
  - `com.klearly.app.data.*`: depend on domain interfaces and models, never on
    DTOs or repository implementations
  - HTTP clients, `kotlinx.serialization.*` and `androidx.room.*`
  - No network or storage calls inside composables
- Koin in presentation is limited to `koinViewModel()` in screen-level
  composables. ViewModels themselves don't import Koin.

**Composition root (exempt from the layer rules)**
- `com.klearly.app.di…` is the only place where implementations are bound to
  interfaces. It may import from every layer.
- `MainActivity.kt` and `KlearlyApplication.kt` live directly in
  `com.klearly.app`. They only start Koin and host the UI.

Any other file directly in `com.klearly.app`, or in a package outside
`domain`, `data`, `presentation` and `di`, is a violation.

Tests mirror the same packages under `app/src/test` and `app/src/androidTest`.
Fakes of domain interfaces may live in test sources or in `data.fake`.

**When writing or reviewing code:**
1. Check that the package matches the folder and the layer.
2. Check the imports against the banned lists above.
3. If something breaks a rule, don't write it that way. When reviewing, name the
   rule it breaks and say how to refactor it, for example "move this DTO to
   `data.remote`, add a mapper, return the domain model".

Quick import check:

```bash
grep -rnE '^import (android|androidx|okhttp3|retrofit2|io\.ktor|kotlinx\.serialization|org\.koin|dagger|com\.klearly\.app\.(data|presentation))\.' app/src/main/java/com/klearly/app/domain
grep -rnE '^import (androidx\.compose|org\.koin|com\.klearly\.app\.presentation)\.' app/src/main/java/com/klearly/app/data
grep -rnE '^import (okhttp3|retrofit2|io\.ktor|kotlinx\.serialization|androidx\.room|com\.klearly\.app\.data)\.' app/src/main/java/com/klearly/app/presentation
grep -rlE '^import org\.koin\.' app/src/main/java/com/klearly/app/presentation | grep -E 'ViewModel\.kt$'
find app/src/main/java/com/klearly/app -maxdepth 1 -name '*.kt' ! -name 'MainActivity.kt' ! -name '*Application.kt'
```
