# Change tiers

Every change has a tier: `tweak`, `chore` or `full`. The tier is decided by
the **kind of change and its risk**, not by which folders it touches.
`/feature-pipeline`, `apply-tweak` and `code-reviewer` all use this file.

## Tiers

**`tweak`: no behaviour change beyond what is seen on screen**
- Strings, layout, spacing, styling, icons, small stateless composables and
  their previews
- Pure renames in any layer (a class, function, property or file), where
  every use is updated and nothing else changes
- Existing tests must pass without changing what they assert. Renames inside
  tests are fine.

**`chore`: a small behaviour change, nothing new for the user**
- Bug fixes, ViewModel or state logic, refactors that change structure
- Adding a field to a model, together with its mapping and tests
- Tests, dependency bumps, build or tooling maintenance
- May span several layers

**`full`: something new for the user, or a change that needs a plan**
- A new screen, a new user flow, a new kind of data from the API
- Any red flag below whose impact needs to be planned before coding

## Red flags

A change that hits any of these is at least `chore`, never `tweak`. For
`full`, each one is listed in the spec with how it is handled.

- **Room entity or schema change:** needs a migration, or the stored catalog
  is lost or the app crashes on update
- **DTO field, `@SerialName` or API path change:** can silently break
  parsing of the API's inconsistent `data` map
- **New or changed network calls:** the API allows 50 requests a day
- **New dependency, version catalog or Gradle change**
- **DI wiring change** (`di/`)
- **`ProductError` or `DataResult` change:** every ViewModel `when` is
  affected
- **ViewModel or UI state logic,** even inside `presentation/`

## Renames

A rename is a `tweak` only when it is pure:
- Behaviour, signatures other than the name, and logic are unchanged
- It hits no red flag. For example, renaming a Room entity property or a DTO
  property is not pure, because it changes the schema or the JSON mapping.
  Renaming a domain model property is pure only if the entity and DTO keep
  their names and only the mappers change their references.
- User-visible text changed by the rename follows `localized-strings.md`

## When the tier is wrong

The tier the user gives is a claim to check, not an instruction to stretch.
If a change turns out to need more than its tier allows, stop before going
further, say which red flag or rule it hits, and suggest the right tier.
