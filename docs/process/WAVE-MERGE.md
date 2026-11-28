# Wave merge: one CI run per wave (task 0123; owner decision 2026-11-28)

Sessions do not wait for CI after each task. Finished tasks go into the shared branch `next`. CI runs once, in full, on `next` when the wave is done. Then one pull request brings `next` into the integration branch (`feature/lexavault-r1b-tenant-identity`). That branch keeps its protection (PR and green `ci-passed`), so it only ever receives green code.

## Rules for `next`
- No branch protection, but **nobody force-pushes `next`** or rewrites its history.
- A push to `next` starts no CI run. Runs start on demand (`workflow_dispatch`, below) or through the wave pull request.
- Only finished, locally tested work goes in. A task that is unfinished, or waits for the owner, stays pushed on its own branch.
- Work of the next wave stays on its own branch until this wave's pull request is merged and `next` is moved on.

## Each task
1. Own feature branch, own commits, own report (`docs/work/NNNN-report.md`). Local tests per QUEUE.md rule 9 (what the change needs).
2. When done: merge the latest `origin/next` into the task branch and resolve conflicts:
   - `docs/data/DATA-DICTIONARY.md`: regenerate with `scripts\Update-LexaVault-DataDictionary.ps1`; never merge it by hand.
   - Migrations: one number per file. Renumber yours after the newest on `next` if the number is taken.
3. Compile the backend (`cd backend; mvn -Pdev-build -DskipTests package`; queues B and C add `-Dmaven.repo.local=...`, rule 11). If the frontend changed, run `npm run build` in `frontend/securedoc-ui`.
4. Merge the task branch into `next` with `git merge --no-ff`, then push `next`. No pull request, no waiting for CI. Go on to the next task.
5. Write one line in your queue file when the task is in `next`, and "X: wave N done" when all of your wave is in.

## Wave end (queue A, or the session doing its duties)
1. When every session has written "wave N done": run `scripts\ci\Run-WaveCi.ps1` (Windows) or `scripts/ci/Run-WaveCi.sh`. It starts one full CI run on `next`, waits, and prints `ci-passed`, the failed jobs and the failed tests.
2. Red: the session whose commits broke it fixes it on `next` (a normal commit, no force-push). Write who in Session notes. The others carry on.
3. Green: open one pull request `next` → `feature/lexavault-r1b-tenant-identity` and merge it on green with `gh pr merge <n> --merge --match-head-commit <sha>`.
4. Add one TO-TEST.md entry per task in the wave. Write "WAVE N DONE:" in QUEUE.md.
5. Move `next` to the new integration head (a fast-forward: `git merge --ff-only origin/feature/lexavault-r1b-tenant-identity` on `next`, then push).

## Notes
- `workflow_dispatch` runs the workflow file as it is on the branch that is run. `next` has the dispatch trigger once this task's change is in it (after the wave-1 pull request at the latest).
- Pull requests that were open before the wave rule (for example #61, #65, #66) stay open. The wave pull request carries their commits, and GitHub then shows them as merged.
