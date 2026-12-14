# 0123 report: one CI run per wave (the shared `next` branch)

Status: DONE when this PR is merged on green. Branch `feature/0123-wave-ci`, from the integration head `69ab4a8`. Done by the queue B session (doing queue A's wave duties, owner go-ahead 2026-11-28 14:26).

## What changed
1. **`next`**: created by the owner from `69ab4a8` (2026-11-28 14:21), so step 1 was skipped. CLAUDE.md's branch rules now say nobody force-pushes `next` or rewrites its history.
2. **`.github/workflows/ci.yml`**: adds `workflow_dispatch` (on demand, any branch). The `push` and `pull_request` triggers for the integration branch and `main` are unchanged, and `next` is **not** a push branch. Nothing else in the file changed.
3. **`scripts/ci/Run-WaveCi.ps1`** (and `Run-WaveCi.sh`): starts the run on `next` (or `-Ref <branch>`), finds the run it started (same commit, created after the request), waits, and prints `ci-passed`, each failed job and the failed tests from its log. Exit code 0 on green, 1 otherwise. It changes nothing.
4. **`docs/process/WAVE-MERGE.md`**: the wave steps (the "Wave rule" note in QUEUE.md). `docs/install/ci.md` mentions the on-demand run.

## Proof
- **A push to `next` starts no run:** `next` was pushed three times today (0108 `b51b054`, 0121 `d5ff650`, 0122 `e0cd16d`); `gh run list --branch next` shows no run.
- **A run on demand works:** `gh workflow run ci.yml --ref feature/0123-wave-ci` started run 46181720771 (event `workflow_dispatch`). Its result is in the PR. `next` gets the trigger once this change is in it, and the wave-1 PR is the wave CI run for `next` until then.
- **A pull request into the integration branch still runs CI:** this PR's own run.
- Both scripts parse (`bash -n`, the PowerShell parser). `Run-WaveCi.ps1` runs for real at the wave end.

## Rules
Small change (QUEUE.md rule 9). No product change, so no TO-TEST entry. "For the owner": the wave rule is live. No other product's name or behaviour in code.

## Addendum: wave → round (owner 2026-11-28 16:58, 17:10; round 2, B)
- `docs/process/WAVE-MERGE.md` replaced by `docs/process/ROUND-PROCESS.md`. There is no separate CI run on `next`: the round pull request's run is the round's only CI. B owns it, and B fixes only its own code (a red test goes to the owning session's queue file).
- `scripts/ci/Run-WaveCi.ps1` and `.sh` deleted (no longer used), with every reference: `ci.yml` comment, `docs/install/ci.md`, CLAUDE.md (wave → round). `workflow_dispatch` stays in `ci.yml` for a run on demand (0126 keeps it).
- No code change beyond the two deleted scripts, so no test run is needed (rule 9); `git grep` finds no reference to them outside `docs/work`.
