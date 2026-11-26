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
| `full` | something new for the user, or a red flag that needs a plan | `feature-planner`, then `implement-feature` per step | available |

- No tier, or an unknown one: show the table and the usage line
  `/feature-pipeline <tweak|chore|full> <what to change>`, then stop.
- No task: ask for it, then continue.

## Steps

`tweak` and `chore` run these steps once, in order. Steps 2 and 3 differ per
tier; see the tier sections below. `full` adds a plan phase and runs steps 3
to 7 once per spec step; see "Full tier".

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
  far kept; for `full`, from the plan phase. Stop until the user answers.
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
- For `full`: the spec path and the step number; the diff scope is the
  changes since that step started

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

## Full tier

### Step 2: check the tier
If the change adds nothing new for the user and needs no plan, say that
`chore` fits and is cheaper, and offer to switch.

### Plan phase (before step 3)
1. Pick a short kebab-case slug for the feature. If `docs/features/<slug>.md`
   already exists, ask whether to continue that spec or start a new one.
2. Call `feature-planner` with the request in the user's words and the slug.
3. Show the user its summary, criteria, steps, red flags, API requests while
   building, and open questions. Point them to the spec file to read in full.
4. The user answers the open questions, asks for changes, or approves:
   - **Answers or changes:** send them to `feature-planner` as a revision,
     then show the result again.
   - **Approve:** only when there are no open questions. Set **Status** to
     `approved` in the spec, and commit the spec on its own:
     `docs: add spec for <feature>`.
5. Never start implementing before the spec is approved and committed.

### Steps 3 to 7, once per implementation step
Set the spec's Status to `in progress` in the first step's commit. Then, for
each step in "Implementation steps", in order:

- **Step 3:** call `implement-feature` with the spec path and the step
  number. On `ESCALATE`, send its problem and proposed spec change to
  `feature-planner` as a revision. Show the user the spec change and get
  their OK, commit the updated spec (`docs: update spec for <feature>`), then
  run this step again.
- **Step 4 scope check:**
  - The changed files are the ones this step lists, plus their tests and any
    small helper the agent named in its notes.
  - Red flags only as the spec lists them. No real API requests beyond the
    spec's count.
  - Nothing from later steps.
- **Step 5:** review against the spec and this step.
- **Steps 6 and 7:** show this step's result and ask: commit and continue,
  change something, or stop here. Commit with the type the spec gives for the
  step. "Stop here" leaves the remaining steps for a later
  `/feature-pipeline full` run, which continues the existing spec from its
  first unfinished step.

### Final check, after the last step
1. Call `code-reviewer` once more for the whole feature: tier `full`, the
   spec path, diff scope from the spec commit to `HEAD`. Ask it to check
   every acceptance criterion is covered by a test or the manual check.
2. Show the user the result and the spec's "Manual check" list to try in the
   running app.
3. When the user confirms, set the spec's Status to `done`, tick off each
   criterion, and commit: `docs: mark <feature> as done`.
