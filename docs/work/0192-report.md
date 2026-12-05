# Report 0192: WorkersThatGrowTest made deterministic

Date: 2026-12-03
Branch: `feature/0192-workers-test-deterministic`, from `next` `8ef0b851`.
Outcome: **DONE.** It goes into `next` under the slot, after C's 0190 and not during B's final benchmark.

## Plan check
In QUEUE-A at 18:39. The race is in the test, not the product.

## Cause
`WorkersThatGrowTest.workersRiseToTheHighestAndDropBackWithoutStoppingAJob` lowers the number of workers from 5 to 2, waits for `busy() <= 2`, resets its highest count and then expects no more than 2 at once. `ElasticWorkers.busy()` counts a worker only once it has claimed a job. A worker above the new number that was already past its look (`mayLook`) when the number came down, but had not claimed a job yet, read as idle; it then claimed one more job after the reset, and the test saw 3 (`:137`, A's 0156 pre-merge on 1 Dec, B's 0191 pre-merge today).

The product keeps its promise: a worker above the number finishes the turn it began and waits before its next look. Nothing is interrupted.

## Change
- `ElasticWorkers.parked()` (package-private): the number of workers waiting before their next look because they are above the number. No behaviour change; the count is kept inside the existing lock.
- The test waits until the three workers above the number are parked, then resets its highest count. A parked worker has finished its job and cannot claim another until the number rises, so what the test proves is unchanged and no sleep timing decides it.

**Maps:** 03-pipeline (elastic worker counts, file length); REGISTER LV-274 (low, FIXED 0192; LV-273 is 0190's).

## Proof
- `WorkersThatGrowTest` (7 tests) 50 times in a row, each a separate run (`mvn -o -B -q -Pdev-build surefire:test -pl securedoc-api -Dtest=WorkersThatGrowTest`): **50 passed, 0 failed**.
- API module once (`mvn -o -B -Pdev-build test -pl securedoc-api`, no PostgreSQL, so its database tests skip): BUILD SUCCESS, 1226 run, 0 failed, 166 skipped.
- `check-refs.py`: 6924 references, 0 broken.

No other product's name or behaviour in code.

## Pre-merge
On `5e7b099e` (this branch with origin/next `203f14ce` merged in: 0190; one conflict, in REGISTER, where 0190 had also taken LV-273: 0190 keeps LV-273, this is LV-274): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0192m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 723, scan bridge 149, infrastructure 353 / 2 skipped, API 1236 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
