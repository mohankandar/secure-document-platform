# Report 0134: code maps checked in, and the map rule

Date: 2026-11-29
Branch: `feature/0134-code-maps`, from `origin/next` at `336cdc2` (round 5)
Outcome: **DONE** (docs and rules only; no product change, no TO-TEST entry)

## What changed
1. `docs/architecture/maps/` added, copied as they are from `queue\docs\architecture\maps\`: README, OWNER-QUESTIONS, REGISTER, CLEANUP, `check-refs.py`, maps 02–16 (13a and 13b) and the `01-detection/` folder (DETECTION-MAP plus 01–05). Checked with `diff -rq` against the queue folder: identical, except SUSPECTS.md and DELETE-LIST.md, which are left out as the task says.
2. `docs/architecture/DETECTION-MAP.md`: not in the repo, so nothing removed. No link in the repo pointed at it (`git grep DETECTION-MAP` outside the maps finds only the task file).
3. `CLAUDE.md`: the two rules added near the top, word for word from the task (read and update the maps; no AI attribution lines in commits or PRs).
4. This report and `docs/work/0134-task.md`.

## Proof
- **Map references:** Python is not installed on this machine (only the Windows Store stub answers `python3`). I ran a line-for-line Node port of `check-refs.py` (same two patterns, same file matching, same line counting; kept outside the repo) from the repo root: `6394 references, 0 broken, 715 matched more than one file by name` at `336cdc2`. When Python is available, `python3 docs/architecture/maps/check-refs.py .` is the check to run.
- **Product-name guard:** `bash scripts/ci/check-product-names.sh`: clean (2024 files checked). The guard does not read `docs/` or `CLAUDE.md`, so the maps' other-product names are not flagged (nothing to report, nothing reworded).
- **`test:vocabulary`** (`frontend/securedoc-ui`, after `npm ci`): 269/269 pass.
- No build or backend tests: no code changed.

## Not in this task
No code change from the maps, no OWNER-QUESTIONS answers, nothing from the delete list (separate round-5 tasks after the owner's review).

No other product's name or behaviour in code.
