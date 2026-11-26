---
name: feature-pipeline
description: Runs a change through the klearly-app pipeline for its tier (tweak, chore or full): implement with the matching agent, verify, review, then show the result for approval before committing. Only start it when the user types /feature-pipeline.
argument-hint: <tweak|chore|full> <what to change>
disable-model-invocation: true
---

# /feature-pipeline

Arguments: `$ARGUMENTS`

The first word is the **tier**. The rest is the **task**. You (the main
session) orchestrate. The agents do the work, and you check it. Subagents
can't start other subagents, so every agent call goes through you.

## Tiers

The tiers and red flags are defined in `.claude/rules/change-tiers.md`. Read
it before starting.

| Tier | For | Agent | Status |
|---|---|---|---|
| `tweak` | no behaviour change beyond the screen: strings, layout, small composables, pure renames in any layer | `apply-tweak` | available |
| `chore` | small behaviour changes: bug fixes, ViewModel logic, a mapped model field, tests, refactors, maintenance | `fix-chore` | available |
| `full` | something new for the user, or a red flag that needs a plan | | not built yet |

- No tier, or an unknown one: show the table and the usage line
  `/feature-pipeline <tweak|chore|full> <what to change>`, then stop.
- `full`: say that the tier isn't built yet, and stop. Don't do the work
  outside the pipeline.
- No task: ask for it, then continue.

## Steps

Every tier runs these steps in order. Steps 2 and 3 differ per tier; see the
tier sections below.

### 1. Preflight
- Run `git status --short`. If there are uncommitted changes, list them and
  ask whether to continue. The review and the commit should only contain this
  change. Stop if the user says no.
- Note the current commit (`git rev-parse --short HEAD`).

### 2. Check the tier
Read just enough code to see what the change touches, and check it against
`change-tiers.md`. Tier-specific checks are below. When the tier is wrong,
stop, say why, and offer the right tier. If the user agrees, start again from
step 2 with the new tier (step 1 doesn't need repeating).

### 3. Implement
Call the tier's agent, as described in its section. Then:
- `STATUS: ESCALATE`: report what it needs and the suggested tier. Offer to
  continue with that tier: for `chore`, from step 2 with the files changed so
  far kept; for `full`, say it isn't built yet. Stop until the user answers.
- `STATUS: FAILED`: report the failing check, and stop. Leave the changes in
  place for the user to inspect.
- `STATUS: DONE`: continue.

### 4. Check the work yourself
Don't rely on the agent's report.
- Run `scripts/verify.sh`. It must pass.
- Run `git status --short` and `git diff`, and apply the tier's scope check
  (below). A scope problem is a blocker in step 5.

### 5. Review
Call the `code-reviewer` agent with:
- Tier, and the task in the user's words
- Diff scope: uncommitted changes since the commit noted in step 1
- For `chore`: the kind and the approved red flags from step 2

On `CHANGES_REQUESTED`, send the blocker and major findings back to the
tier's agent as a follow-up task. Then repeat steps 4 and 5. Do **at most
two** fix rounds. If it still isn't PASS, stop and show the user the
remaining findings. Nits never trigger a fix round; list them for the user.

### 6. Show the result
Give the user:
- What changed, file by file, and any string keys added or changed
- For `chore`: tests added or changed, and how each red flag was handled
- `scripts/verify.sh`: passed
- Review verdict, the number of fix rounds, and any remaining nits
- The agent's notes, if any
- The proposed commit message

Then ask: commit, change something, or discard. Wait for the answer.

### 7. Finish
- **Commit:** stage only the files this change touched, by name, never with
  `git add -A`. Use a Conventional Commits message with a one-line subject
  and an optional short body (type per tier, below). Never push.
- **Change something:** take the user's change as a follow-up task for the
  tier's agent, and continue from step 4.
- **Discard:** list the files that would be reverted, and only revert them
  after the user confirms. Restore tracked files with `git restore <files>`
  and remove only the new files this change created.

## Tweak tier

- **Step 2:** if the change alters behaviour beyond the screen, or hits any
  red flag, offer `chore` (or `full` for something new for the user).
- **Step 3:** call `apply-tweak` with the task exactly as the user wrote it,
  plus the files found in step 2.
- **Step 4 scope check:** every changed or new file outside
  `app/src/main/java/com/klearly/app/presentation/` and `app/src/main/res/`
  must be part of a pure rename, meaning only the renamed name changed in its
  diff. Red-flag files (a Room entity, a DTO, `di/`, `domain/error/`, Gradle
  files, the version catalog) must not change. Test assertions must not
  change.
- **Commit type:** `feat(ui): …`, `fix(ui): …` or `refactor: …` for a rename.

## Chore tier

- **Step 2:**
  - Something new for the user: offer `full`.
  - Only screen-level changes or a pure rename: say that `tweak` fits and is
    cheaper, and offer to switch. Continue as `chore` if the user prefers.
  - Decide the **kind**: `bug fix`, `logic`, `model field`, `test`,
    `refactor` or `maintenance`.
  - List every **red flag** the change will hit, with how it will be handled
    (for example "Room schema change: add a migration from version 1 to 2").
    If there are any, show this short plan to the user and wait for their OK
    before step 3. With no red flags, continue without asking.
- **Step 3:** call `fix-chore` with the task as the user wrote it, the kind,
  the files found in step 2, and the approved red flags with their handling.
- **Step 4 scope check:**
  - No new screen, navigation route or user-facing flow.
  - Red-flag files change only for an approved red flag.
  - Changed test assertions only when the task is about that behaviour, and
    the agent explained why.
  - A bug fix comes with a test that reproduces it, when the project has a
    test setup.
- **Commit type** by kind: `fix:` for a bug fix, `test:` for tests,
  `refactor:` for a refactor, `build:` for dependencies and Gradle, `chore:`
  for other maintenance, `feat:` only for a logic change the user would
  notice.
