# Report: the queue pace test no longer depends on machine speed

Date: 2026-11-28
Branch: `fix/queue-pace-test`, from `origin/next`. Asked by the owner before 0107 goes into `next`; goes into `next` with 0107 in round 2.
Outcome: **DONE, waits for round 3** (test only, no product change). "ROUND 1 DONE" appeared (QUEUE-B, written 17:55 local) two minutes before the 20th proof run finished (17:57), so by the owner's limit 0107 went into `next` alone and this fix waits on its pushed branch for round 3.

## The fault
`JdbcQueueWorkPostgresTest.theLastMinuteSaysThePaceOnlyWithEnoughJobs` failed once in the 0107 full run: busy time 297.03 s, expected 295 ± 2. Every job row was timed from the database clock **at its own insert** ("300 s ago" to "5 s ago"). The 19 rows go in one after another, so on a slow machine their spans spread out, and the overlapped busy time grew by the time the inserts took. The second check (55 s in the last minute) had the opposite fault: it shrinks by the time between the inserts and the query.

## The fix (test only)
- All rows are timed from **one moment** read from the database clock once. The first check is then exactly 295 s (± 0.01).
- The product's last minute ends at the query's own clock, so the second check reads the clock just before and just after the query and asserts the exact range that follows: 55 s less that time. It also asserts that the query ran within 50 s of the moment, so the range is meaningful.
- `JdbcQueueWork` is unchanged. The other two tests in the class are unchanged.

## Proof
| Run | Result |
|---|---|
| `mvn -o -Pdev-build -pl securedoc-infrastructure -am test -Dtest=JdbcQueueWorkPostgresTest`, 20 runs in a row, throwaway Postgres `qc-pace-pg` (removed) | **20 of 20 pass** (3 of 3 tests each; the class took 24 to 72 s, so the machine was slow in some runs and the checks held) |

No other product's name or behaviour in code.
