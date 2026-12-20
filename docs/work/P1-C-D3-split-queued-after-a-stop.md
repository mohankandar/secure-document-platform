# P1-C D3: a split recorded just before a stop still goes out

Branch `p1/C-D3-split-queued-after-crash`, from next `f36583b3`. Finding: delivery must 3 in `docs/work/P1-C-delivery.md` (branch `p1/C-delivery-sweep`).

## What was wrong

Routing saves a split (`deliveries.save`) and then queues its SPLIT_EXPORT job. If the server stopped between the two, the split was recorded with no job. The routing rerun found the split recorded and skipped it, so it was never sent and nothing reported it.

## What changed

- On a rerun, `DerivedRoutingService` asks for the job of a split that it finds recorded and never tried (PENDING, 0 attempts, with a destination): `SplitExportScheduler.queueSplitExportIfItHasNoJob`.
- `ExportJobQueue.queueSplitExportIfItHasNoJob` queues the job only when the split has no SPLIT_EXPORT job in any state, and logs `SPLIT_EXPORT_JOB_MISSING` when it queues one again. It does not just call `queueSplitExport` again: for a job held for final approval (PAUSED), that would release the hold (`releaseHeld`).
- A split that was tried is left alone: it keeps its own retry, or IT's attention.
- The send itself still never sends a split twice (task 0310).
- Map 06: step 4 of the split flow, with line references shifted once from the base.

## Tests (written first)

- `DerivedRoutingStorePartTest.aSplitRecordedButNeverQueuedBeforeAStopIsQueuedOnTheRerun`: the rerun asks for the missing job and saves no second split.
- `DerivedRoutingStorePartTest.aSplitThatWasTriedIsNotQueuedAgainByTheRerun`
- `SplitJobQueuedAgainOnlyWhenMissingTest` (3): no job means one is queued; a job held for final approval stays held, with nothing queued and nothing released; another split's job does not count for this one.

## Proof

All from `backend/`, offline:

- Before the fix, using a probe: routing skips a split it finds recorded, as before, and the queue re-queues without looking, the naive fix. Command: `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test -Dtest=DerivedRoutingStorePartTest,SplitJobQueuedAgainOnlyWhenMissingTest -Dsurefire.failIfNoSpecifiedTests=false`. Two tests fail: the split recorded before a stop is not queued, and the job held for final approval is touched, which is the release. The probe was then removed (checked: no probe line left).
- After the fix: the same command passes.
- Suites: `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test` gave BUILD SUCCESS in 5 min 58 s: domain 257, application 1763, infrastructure 744 (134 skipped), api 1829 (237 skipped), 0 failures.
- After A's look on D1, the finding id was removed from the code comments here too. Those tests were run again in the look-fix run.
- After A's look: `SplitExportScheduler.queueSplitExportIfItHasNoJob` is abstract (no default that could queue twice), and its Javadoc says it is safe only under the routing job's claim. `mvn -o -q -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test -Dtest='DerivedRouting*Test,SplitJobQueuedAgainOnlyWhenMissingTest,ExportJobServiceTest,ExportFollowupsTest,FinalApprovalHoldTest,SplitNeverTwiceJobTest' -Dsurefire.failIfNoSpecifiedTests=false`: 91 run, 0 failed (every implementer compiles).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
