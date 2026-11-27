# CLAUDE.md

Guidance for Claude Code in this repository.

## Project

Klearly is an Android app (Kotlin, Jetpack Compose, Material 3) that lists and
manages products from https://api.restful-api.dev/objects. It is a single `:app`
module, layered by package and offline-first with Room as the source of truth
(see `.claude/rules/architecture.md`). Stack: Retrofit + OkHttp +
kotlinx.serialization, Room, Koin, Navigation 3. Navigation 3 is decided but
not added as a dependency yet; the others are in place.

- Build: `./gradlew :app:assembleDebug`
- Verify: `scripts/verify.sh` runs every rule check, the build and unit tests
  (`--rules` for the rule checks only). Run it before finishing any change; a
  change is not done until it passes.
- Versions are in `gradle/libs.versions.toml`. They are pinned to what compiles
  against Android SDK 36 with AGP 9.0.1.

## Rules

Project rules live in `.claude/rules/`, one file per rule, and are loaded
automatically. They apply to every change.

- `architecture.md`: stack, folder structure, offline-first data flow, layer
  boundaries and banned imports
- `change-tiers.md`: what makes a change a `tweak`, `chore` or `full`, and the
  red flags that always escalate (no script checks; the pipeline and
  `code-reviewer` apply it)
- `error-handling.md`: typed `DataResult`/`ProductError`, one catch point,
  never swallow `CancellationException`
- `localized-strings.md`: all user-visible text goes in `strings.xml`

To add a rule, create a new file there, list it above, and add its checks to
`scripts/verify.sh` where the rule can be checked by a pattern.

A line that is a deliberate exception to a check ends with
`// verify:allow <reason>`. The reason is required, and it shows up in review.

## Agents

Subagents live in `.claude/agents/`, one file per agent:

- `code-reviewer`: read-only review of a diff against the rules, the tier and
  the task; returns PASS or CHANGES_REQUESTED with findings
- `apply-tweak`: tweak-tier changes (screen-only changes, pure renames in any
  layer); stops and escalates on any red flag
- `fix-chore`: chore-tier changes (bug fixes with a reproducing test, logic,
  model fields, tests, refactors, maintenance) in any layer; red flags only
  when approved, escalates new features
- `feature-planner`: writes the spec for a full-tier feature in
  `docs/features/<slug>.md` (from `TEMPLATE.md`); writes no code
- `implement-feature`: implements one step of an approved spec with its
  tests; escalates when the spec is wrong

## Workflow

Changes go through `/feature-pipeline <tweak|chore|full> <task>`
(`.claude/skills/feature-pipeline/`). It picks the agent for the tier, runs
`scripts/verify.sh` and `code-reviewer`, and asks for approval before
committing. All three tiers are available. A `full` change starts with a
spec in `docs/features/` that the user approves, then builds and commits it
one step at a time.
