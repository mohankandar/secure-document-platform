# Round process: one CI run per round (owner decisions 2026-11-28 16:58 and 17:10)

Sessions do not wait for CI after each task. Each round's finished tasks go into the shared branch `next`. Then **one** pull request brings `next` into the integration branch (`feature/lexavault-r1b-tenant-identity`). That PR's CI is the only CI of the round. The integration branch keeps its protection (PR and green `ci-passed`), so it only ever receives green code.

## Rules for `next`
- No branch protection, but **nobody force-pushes `next`** or rewrites its history.
- A push to `next` starts no CI run, and no separate run is started on `next`: the round pull request's run is the round's CI.
- Only finished, locally tested work goes in. A task that is unfinished, or waits for the owner, stays pushed on its own branch.

## Each session, each task
1. Work on your own feature branches and run your own tests (the ones the task needs, QUEUE.md rule 9) before calling a task done.
2. **Before merging into `next`:** pull the latest `origin/next` and merge it into your feature branch. Resolve conflicts there:
   - a migration whose number is taken is renumbered after the newest on `next`, and the changelog master is updated;
   - `docs/data/DATA-DICTIONARY.md` is regenerated with `scripts\Update-LexaVault-DataDictionary.ps1`, never merged by hand.
   Run your tests again on the merged result, then merge into `next` (`git merge --no-ff`) and push. If `next` moved meanwhile, repeat. Queues B and C build with `-Dmaven.repo.local=...` (rule 11).
3. When all your tasks for the round are in `next`, write **"<A|B|C>: done for round N"** in your queue file.
4. A session that finishes early starts its next tasks on its own branches and merges nothing into `next` until "ROUND N DONE".

## Round end (queue B owns the round CI)
1. When A, B and C have all written "done for round N", B opens the one pull request `next` → `feature/lexavault-r1b-tenant-identity`.
2. **CI red:** B does not fix other sessions' code, not even small things. B writes the failure (test, log line, run link) in the owning session's queue file. That session fixes it on `next` (step 2 rules), re-runs its own tests and writes "done for round N" again. B then re-runs the pull request's CI. B fixes only its own code.
3. **Green:** B merges with `gh pr merge <n> --merge --match-head-commit <sha>`, adds one TO-TEST.md entry per task, writes **"ROUND N DONE:"** in QUEUE-B.md, and brings `next` up to the integration head (`git merge --ff-only origin/feature/lexavault-r1b-tenant-identity` on `next`, then push).

## Notes
- Round 1 was the first wave (PR #69).
- `ci.yml` keeps `workflow_dispatch` for a run on demand when someone needs one; it is not part of a round.
- Pull requests opened before this rule stay open. The round pull request carries their commits, and GitHub then shows them as merged. A pull request whose base is another task branch is closed with a note instead.
