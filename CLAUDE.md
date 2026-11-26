# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

Klearly is an Android app (Kotlin, Jetpack Compose, Material 3) that lists and
manages products from https://api.restful-api.dev/objects. It is a single `:app`
module, layered by package and offline-first with Room as the source of truth
(see `.claude/rules/architecture.md`). Stack: Retrofit + OkHttp +
kotlinx.serialization, Room, Koin, Navigation Compose. These are decided but
not added as dependencies yet.

- Build: `./gradlew :app:assembleDebug`
- Versions are in `gradle/libs.versions.toml`. They are pinned to what compiles
  against Android SDK 36 with AGP 9.0.1.

## Rules

Project rules live in `.claude/rules/`, one file per rule, and are loaded
automatically. They apply to every change.

- `architecture.md`: stack, folder structure, offline-first data flow, layer
  boundaries and banned imports
- `error-handling.md`: typed `DataResult`/`ProductError`, one catch point,
  never swallow `CancellationException`
- `localized-strings.md`: all user-visible text goes in `strings.xml`

To add a rule, create a new file there and list it above.
