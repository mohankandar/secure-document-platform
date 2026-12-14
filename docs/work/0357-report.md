# 0357 (leak playbook GAP 1c): the hold stops queued and retrying exports (report)

Asked by the design chat (QUEUE-C, 13 Dec 15:22, NOW.md task 1 for C). Branch `feature/0357-hold-stops-queued-exports`, from `next` `831e6c64`. Found by 0355 (`queue/docs/leak-playbook-tech.md`, GAP 1c).

## The problem

Today's lever to stop deliveries is the entity's **Final approval required**. It was asked only when a finished case was about to be queued for export. An export job already queued, running or waiting to retry when the setting came on was still delivered: `ExportJobService` never asked again.

## The bar (posted before the code, QUEUE-C 13 Dec)

1. Hold on (Final approval required, this cycle not approved): a **queued** EXPORT job sends nothing; the case goes to Pending final approval (one audit line); the job waits.
2. The same for a job **waiting to retry** when it comes due.
3. **After approval** the held job is released and the case goes out **exactly once** (R14), on PostgreSQL too.
4. **Mid-send:** a send already past the check finishes, and is listed if the hold was on when it ended.
5. **Hold off:** nothing changes; the existing export tests stay green. A case approved this cycle is not held again.

Point 3 of the posted bar (split exports to IT with a new code LV-DLV-018) was **dropped** while building; see "Split exports" below.

## What changed

1. **`ExportJobService.exportCase` asks the hold just before sending.**
   - If `lifecycle.requiresFinalApproval` is true, the case goes to PENDING_FINAL_APPROVAL, with audit `PACKAGE_FINAL_APPROVAL_REQUIRED` ("export job held: job=…").
   - The job finishes as **PAUSED**, with detail `HELD_FOR_FINAL_APPROVAL` and no attempt used. PAUSED was in the database check from the start but nothing set it ("reserved, CL-010"). It is never claimed.
   - A resend that meets the hold is held too; it is not turned into LV-DLV-015.
2. **A send already past the check** finishes, because it can't be called back. The hold is asked again after the send and before completing, since completing starts the next cycle, which has no approval. If the hold is on by then, the DONE job carries detail **`SENT_DURING_HOLD`** (log `EXPORT_JOB_SENT_DURING_HOLD`, and in the status audit line). The list of what went out during a hold is then `SELECT id, package_id, export_cycle, updated_at FROM pipeline_jobs WHERE last_detail = 'SENT_DURING_HOLD'`.
3. **Release after approval (`ExportJobQueue.releaseHeld`).** The approval re-queues the cycle's export. The job identity is unique per cycle (`ux_pipeline_jobs_identity`), so that enqueue adds nothing. The queue instead sets the held job of the same identity from PAUSED back to READY, due now, with audit `detail=RELEASED_AFTER_FINAL_APPROVAL`. The cycle goes out once.
4. **Rejection stops it (`RejectCaseService.stopHeldExports`).** A case rejected at approval has its PAUSED export job set to STOPPED (detail `CASE_REJECTED`). Otherwise the open job would keep the case's files past their keeping time (the purge waits while an export is open).

No schema change, no new setting, no new code.

## Split exports: not held (a change from the posted bar)

The approval is per case and per cycle: `recordSuccessfulExport` clears it when the case goes out. Split exports (routed documents, and splits to the document store) are queued only after the case went out. Their case then always reads "not approved" while the setting is on. Holding them on `requiresFinalApproval` would hold **every** split of every approved case. Stopping splits of a case already out is the platform-wide hold switch's job (leak playbook GAP 1b). A test pins this down: `aSplitOfACaseAlreadyOutIsNotHeldByTheCasesApproval`.

## Tests

- New `FinalApprovalHoldTest` (6):
  - queued: 0 sent, PAUSED, case pending approval, one audit line;
  - waiting to retry: 0 sent when due;
  - after approval: released, not added, delivered once, a second queue adds nothing;
  - mid-send: delivered, `SENT_DURING_HOLD`;
  - hold off: unchanged;
  - a split of a case already out: not held.
- `JdbcPipelineJobRepositoryPostgresTest` +1: on the real unique index, a PAUSED job is never claimed; the approval's queue releases it (one job, same id, READY, claimed next).
- `RejectCaseServiceTest` +1: a rejection in approval stops the PAUSED export, and no other job.

## Checks run

- `mvn -o -B -q -T2 -Pdev-build -pl securedoc-api -am test -Dtest=FinalApprovalHoldTest,ExportJobServiceTest,ExportFollowupsTest,SplitNeverTwiceJobTest,JdbcPipelineJobRepositoryPostgresTest,ExportScreensSupportTest -Dsurefire.failIfNoSpecifiedTests=false` (PostgreSQL env set to C's throwaway `lexavault-0307-pg`). All green: FinalApprovalHold 6, ExportJobService 24, ExportFollowups 21, ExportScreensSupport 8, SplitNeverTwiceJob 6, JdbcPipelineJobRepositoryPostgres 16.
- `mvn -o -B -q -T2 -Pdev-build -pl securedoc-api -am test -Dtest=FinalApprovalHoldTest,RejectCaseServiceTest`: RejectCaseService 7, FinalApprovalHold 6, green (a first run failed on my own test: a spy called inside a Mockito matcher; fixed in the test).
- Full verify: not run yet, it waits for the GPU (CPU-light rule while B's proof runs). Run before the merge.

## Not changed / next

- The frozen screens are not touched. A held job shows as the case's "Pending final approval", as before.
- GAP 1a/1b (stop by kind, platform-wide stop), 2b and 4 stay with the leak playbook (design chat).

No other product's name or behaviour in code.

## Full verify on round 18 (13 Dec, design chat 18:10)

- `merge/round18` `73dfb763` merged in, with no conflicts.
- `mvn -o -B -fae -T1 -Pdev-build verify` (throwaway PostgreSQL): **BUILD SUCCESS**.

  | Module | Tests |
  |---|---|
  | Domain | 238 |
  | Application | 1356 |
  | Scan bridge | 149 |
  | Infrastructure | 574 (6 skipped) |
  | API | 1692 (11 skipped) |

- No frontend change in 0357.
