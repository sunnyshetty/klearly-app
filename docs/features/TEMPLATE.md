# <Feature name>

- **Status:** draft | approved | in progress | done
- **Slug:** `<kebab-case-name>` (this file is `docs/features/<slug>.md`)
- **Request:** "<the user's words>"

## Summary

Two or three sentences: what the user gets and why.

## Acceptance criteria

Numbered, testable, written from the user's point of view. Every criterion is
covered by at least one test in "Tests" or a check in "Manual check".

- **AC-1:** Given …, when …, then …
- **AC-2:** …

## Out of scope

What this feature deliberately doesn't do, so it isn't added along the way.

## Design

- **Domain:** models, repository interface changes, use cases (only if an
  action spans several calls; see `architecture.md`)
- **Data:** API calls, DTOs, Room entities and DAOs, mappers, repository
  implementation, fake repository
- **Presentation:** screens, ViewModels, UI state, navigation
- **DI:** Koin bindings

Describe the data flow in a few lines: where data comes from, what is stored
in Room, and what the screen observes.

## Errors

| Situation | `ProductError` | What the user sees (string key) |
|---|---|---|
| … | … | `error_…` |

## Red flags

Each red flag from `change-tiers.md` that this feature hits, and how it is
handled.

| Red flag | Handling |
|---|---|
| New dependency | `<group:artifact:version>`, test-only or app |
| Room schema change | entity, version bump, migration |
| Network calls | which endpoints, when they run, requests per typical session |
| Real API requests while building | none, or the exact requests (count them; 50 a day) |

## Strings

New keys and their English text.

## Tests

Per layer, each linked to the criteria it covers.

- **Domain:** …
- **Data:** … (MockWebServer with recorded fixtures in `app/src/test/resources/`)
- **Presentation:** ViewModel tests with a fake repository, Turbine for flows

## Manual check

What to look at in the running app that tests don't cover.

## Implementation steps

Ordered. Each step builds and passes `scripts/verify.sh` on its own, and
becomes one commit. Usually: domain → data → presentation → wiring.

1. **<Step title>** (`<commit type>`): files to create or change, tests to add,
   criteria it covers
2. …

## Open questions

Questions the user must answer before the spec is approved. Empty when
approved.

- …
