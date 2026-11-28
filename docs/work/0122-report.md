# 0122 report: steady test BulkNightPostgresTest.aMigrationNight, and Bulk stops on time

Status: DONE (merge waits with 0121). Branch `feature/0122-bulk-night-steady`, from `feature/0121-staged-only` (`4a492b0`): 0121 is not merged yet, so this merges after it.

## Cause (found first, as the task asks)
I added timing records to the test (when each Bulk job got its turn, was claimed and ended, measured from the 6 AM clock step) and ran it in a loop. Run 11 failed with **3** extra Bulk jobs:

| Job | Turn | Claim | End | Window check (tick) done |
|---|---|---|---|---|
| 1 | +6 ms | +70 ms | +141 ms | +66 ms |
| 2 | +30 ms | +75 ms | +136 ms | +66 ms |
| 3 | +48 ms | +78 ms | +138 ms | +66 ms |

All three got their turn **after 6 AM** and were claimed after the window check had already seen the window closed. **This is a real product bug, not just the test.** `ProcessingCapacity` reads the open Bulk windows only on its tick (every 5 s in the app: `securedoc.processing.capacity.scale-every-ms`), and a worker's Bulk turn used that last read. So after a window ended, Bulk went on starting new jobs **for up to 5 seconds** (Text, Find, Vision, Redact and Export workers alike). The test also had a weaker spot: "nothing running" (`bulkRunning == 0`) could be true while a job was already claimed but not yet counted.

## Fix
- `BulkSourceService.openWindows()`: the open sources with their windows and the entity's time zone. `openSources()` gives the same answer as before (built on it).
- `ProcessingCapacity` keeps those windows from its tick, and **each worker's turn (`bulkTurn`) checks the window again against the clock**. A window that ended since the last tick gives no new turn. Still true: a failed check means nothing of Bulk starts, and with no source marked Bulk, leftover Bulk jobs may run.
- A job whose turn came before 6 AM may still be claimed a few milliseconds later and finishes. That is the rule "what runs finishes".

## Tests
- New `BulkNightPostgresTest.aWindowThatEndsBetweenTwoChecksGivesNoNewTurn`: open at 8 PM and checked, then 6 AM with no new check: no turn. Back to 5:59: a turn again. **It fails before the fix** ("closed at 6 AM, before the next check ==> expected: <[]> but was: <[…/archive]>") and passes after it.
- `aMigrationNight`: the 6 AM part now checks what the rule says. After 6 AM (no tick in between, on purpose), **no Bulk job gets a turn**. The failure message lists any such job with its times. Jobs whose turn came earlier may finish, then the count stays the same. The test no longer depends on `bulkRunning == 0` being seen at the right moment.

## Proof
Throwaway PostgreSQL 16 (`lv-0108-pg`), `LEXAVAULT_TEST_PG_*` set as in CI:
- Before the fix: the instrumented test failed in run 11 of a loop (table above). The new test without the fix: 1 failure ("closed at 6 AM, before the next check").
- After the fix: `BulkNightPostgresTest` 4/4; `aMigrationNight` **20 times in a row, 20 green** (`mvn -Pdev-build -o -pl securedoc-api surefire:test -Dtest=BulkNightPostgresTest#aMigrationNight`, looped).
- `mvn -Pdev-build clean verify -pl securedoc-api -am`: domain 91, application 410, infrastructure 218 (2 skipped), API 990 (5 skipped), all green.
- A first module run (`-pl securedoc-application,securedoc-api` without `-am`) showed NoClassDefFoundErrors. That was my command: it took the other modules' jars from the local Maven repository, which held another branch's build. The full-reactor run above is the valid one.

## Rules
- Small change (QUEUE.md rule 9). No schema change, no dependency.
- No other product's name or behaviour in code.
- TO-TEST entry: product behaviour changed (Bulk stops on time). Entry added when merged.
