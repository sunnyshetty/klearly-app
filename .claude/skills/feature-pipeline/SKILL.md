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

| Tier | For | Status |
|---|---|---|
| `tweak` | no behaviour change beyond the screen: strings, layout, small composables, pure renames in any layer | available |
| `chore` | small behaviour changes: bug fixes, ViewModel logic, a mapped model field, tests, maintenance | not built yet |
| `full` | something new for the user, or a red flag that needs a plan | not built yet |

- No tier, or an unknown one: show the table and the usage line
  `/feature-pipeline <tweak|chore|full> <what to change>`, then stop.
- `chore` or `full`: say that the tier isn't built yet, and stop. Don't do the
  work outside the pipeline.
- No task: ask for it, then continue.

## Tweak tier

### 1. Preflight
- Run `git status --short`. If there are uncommitted changes, list them and
  ask whether to continue. The review and the commit should only contain this
  tweak. Stop if the user says no.
- Note the current commit (`git rev-parse --short HEAD`).

### 2. Check the tier
Read just enough code to see what the change touches. Check it against
`change-tiers.md`. If it changes behaviour beyond the screen, or hits any
red flag, stop. Say which one, and suggest `chore` or `full`.

### 3. Implement
Call the `apply-tweak` agent. Give it the task exactly as the user wrote it,
plus the files you found in step 2.

- `STATUS: ESCALATE`: report what it needs and the suggested tier, and stop.
- `STATUS: FAILED`: report the failing check, and stop. Leave the changes in
  place for the user to inspect.
- `STATUS: DONE`: continue.

### 4. Check the work yourself
Don't rely on the agent's report.
- Run `scripts/verify.sh`. It must pass.
- Run `git status --short`. Every changed or new file outside
  `app/src/main/java/com/klearly/app/presentation/` and `app/src/main/res/`
  must be part of a pure rename. Check its diff: only the renamed name may
  change. If anything else changed, or a red-flag file changed (a Room
  entity, a DTO, `di/`, `domain/error/`, Gradle files, the version catalog),
  treat it as a blocker in step 5.
- Existing tests must still pass with their assertions unchanged (covered by
  `scripts/verify.sh`; check the test diff for changed assertions).

### 5. Review
Call the `code-reviewer` agent with:
- Tier: `tweak`
- Task: the user's words
- Diff scope: uncommitted changes since the commit noted in step 1

On `CHANGES_REQUESTED`, send the blocker and major findings back to
`apply-tweak` as a follow-up task. Then repeat steps 4 and 5. Do **at most
two** fix rounds. If it still isn't PASS, stop and show the user the
remaining findings. Nits never trigger a fix round; list them for the user.

### 6. Show the result
Give the user:
- What changed, file by file, and any string keys added or changed
- `scripts/verify.sh`: passed
- Review verdict, the number of fix rounds, and any remaining nits
- The proposed commit message

Then ask: commit, change something, or discard. Wait for the answer.

### 7. Finish
- **Commit:** stage only the files this tweak changed, by name, never with
  `git add -A`. Commit with a Conventional Commits message such as
  `feat(ui): …` or `fix(ui): …`, a one-line subject and an optional short
  body. Never push.
- **Change something:** take the user's change as a follow-up task for
  `apply-tweak`, and continue from step 4.
- **Discard:** list the files that would be reverted, and only revert them
  after the user confirms. Restore tracked files with `git restore <files>`
  and remove only the new files this tweak created.
