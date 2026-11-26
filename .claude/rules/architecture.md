# Architecture boundaries

The app follows Clean Architecture inside the single `:app` module, separated by
package. Every Kotlin file under `app/src/main/java/com/klearly/app/` belongs to
one of these layers, except the composition-root files listed below.

Dependencies point inward: `presentation → domain ← data`. Domain depends on
nothing. Data and presentation never depend on each other.

**Domain (`com.klearly.app.domain…`)**
- Holds business models, repository interfaces, use cases and the error types
  the UI reacts to (for example rate-limited, read-only item, not found).
- Pure Kotlin only. It may use `kotlinx.coroutines` (`Flow`, `suspend`).
- Banned imports:
  - `android.*` and `androidx.*`, all Android framework and Jetpack code
  - `com.klearly.app.data.*` and `com.klearly.app.presentation.*`
  - HTTP clients: `okhttp3.*`, `retrofit2.*`, `io.ktor.*`
  - `kotlinx.serialization.*`: `@Serializable` DTOs belong in `data`
  - DI framework APIs (`org.koin.*`, `dagger.*`): bindings belong in `di`

**Data (`com.klearly.app.data…`)**
- Talks to the restful-api.dev API, local storage (such as the IDs of products
  the user created) and the fake data source. It implements the domain
  repository interfaces.
- DTOs stay inside `data`. The data layer exposes only domain models, converted
  by explicit mapper functions. This is where the inconsistent `data` map
  (`price` / `Price` / missing / `null`) is normalized. HTTP and parse failures
  become domain error types, never raw exceptions.
- Banned imports:
  - `androidx.compose.*` and `com.klearly.app.presentation.*`
  - DI module definitions: bindings belong in `di`

**Presentation (`com.klearly.app.presentation…`)**
- Holds composables, ViewModels, UI state and the theme.
- ViewModels extend `androidx.lifecycle.ViewModel` and expose state as
  `StateFlow<…UiState>`. They call domain interfaces or use cases only.
- Messages for users follow `localized-strings.md`. ViewModels map domain errors to
  `@StringRes` IDs or `UiText` and never hold a `Context`.
- Banned imports:
  - `com.klearly.app.data.*`: depend on domain interfaces and models, never on
    DTOs or repository implementations
  - HTTP clients and `kotlinx.serialization.*`
  - No network or storage calls inside composables

**Composition root (exempt from the layer rules)**
- `com.klearly.app.di…` is the only place where implementations are bound to
  interfaces. It may import from every layer.
- `MainActivity.kt` and the `Application` class, if one is added, live directly
  in `com.klearly.app`. They only wire things together and host the UI.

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
grep -rnE '^import (androidx\.compose|com\.klearly\.app\.presentation)\.' app/src/main/java/com/klearly/app/data
grep -rnE '^import (okhttp3|retrofit2|io\.ktor|kotlinx\.serialization|com\.klearly\.app\.data)\.' app/src/main/java/com/klearly/app/presentation
find app/src/main/java/com/klearly/app -maxdepth 1 -name '*.kt' ! -name 'MainActivity.kt' ! -name '*Application.kt'
```
