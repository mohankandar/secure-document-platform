# Report: the 7 deleted old-screen continuity checks, as backend/API tests (round 3, queue B)

Owner 2026-11-28 (QUEUE-B 19:45): the 7 operational-continuity specs and their runners were deleted in 0117 with the old screens; their behaviours are written again as backend/API tests, no screen. Branch `feature/continuity-api-tests` (from `next` `d852575`).

## What changed
One new test class, no product code changed: `backend/securedoc-api/src/test/java/com/securedoc/platform/api/support/OperationalContinuityPostgresTest.java`.

It runs on real PostgreSQL (its own database on the `LEXAVAULT_TEST_PG_URL` server, dropped afterwards; CI already sets that variable) with platform-core's field tables and the app changelog, as the install's schema step makes them. Real code: the staged job queue (0121: every case is staged now), `StagedProcessingService` claim release, `PackageProcessingRecoveryService`, `ProcessingIncidentService`, `PackageLifecycleService` (holds, retention run, dashboard hiding), `RetryTechnicalFailureService`, `SupportIncidentActionService`, the Support API controller (`SupportIncidentController`, with the real `ProductAuthorizationPolicy`), the Support search SQL and the dashboard/report reader (`JpaOperationsReadAdapter`). Stand-ins: the document steps (read, find, redact make the same state changes as the real ones), file erasure and the export hand-off (recorded and checked, not run). Each test has its own entity, so counts never mix.

The old checks tested lease recovery (`package_processing_leases.attempt_count`). Since 0121 a staged case is recovered by its jobs, so the same behaviour is now the job's count of lost runs (`pipeline_jobs.claim_expiries`, limit 3 = LV-PRC-008). The tests check that.

| Old check | Test | What it proves |
|---|---|---|
| 1 recovery-review-preserves-attempt | `aReviewAfterALostWorkerKeepsTheCountOfLostRunsAndTheCaseFinishes`, `aReviewGivesNoFreshBudgetSoTheThirdLostRunStopsTheCase` | A worker lost during the redaction checks: the job runs again, the case goes to a person; the reviewer's continue queues the same job again with its lost-run count kept (1); the case finishes with it unchanged. Two more lost runs after the review stop the case (1 + 2 = 3): a review never gives a fresh budget. |
| 2 recovery-exhaustion-technical-attention | `lostRunsUsedUpStopTheCaseInTechnicalAttentionWithAnOpenIncidentAndAHold` | 3 lost runs: case FAILED, job NEEDS_IT with LV-PRC-008, no 4th run; one OPEN incident `PROCESSING_RECOVERY_EXHAUSTED`, 3 attempts, not retryable; 7-day technical hold; audit row; the dashboard shows it under Technical attention; Support detail shows the reason, LV-PRC-008 and the event. |
| 3 reprocess-after-fix-fresh-budget | `reprocessAfterFixStartsAFreshBudgetAndKeepsTheHistory` | "Reprocess" through the Support API (202 ACCEPTED): case PROCESSING again, a new job with 0 lost runs; one lost run is now only a retry; the case finishes and is handed to export; incident RETRY_SCHEDULED with the old failure still in its history; audit rows. |
| 4 preserve-release-hold | `preserveForInvestigationExtendsTheHoldAndReleaseRestartsItFromNow` | Preserve 14 days moves the hold to now + 14 days (incident INVESTIGATING); Release restarts it at now + 7 days; the case stays FAILED; history holds the applied and released events; 10 days is refused; a Report Viewer may not move a hold. |
| 5 technical-attention-retention-history | `whenTheHoldRunsOutTheCaseLeavesTheDashboardItsIncidentClosesAndItsHistoryStays` | Hold run out + the real retention run: case files erased, case gone from the dashboard, case record kept, incident AUTO_CLOSED, still found in Support with its reason and events, no action offered any more. |
| 6 support-incident-disposition | `aDispositionResolvesTheIncidentForGoodAndTheCaseStaysStopped` (×3: resolve without reprocess, superseded, duplicate) | Incident RESOLVED with its outcome and event; reason kept; case stays FAILED with no job queued; hold restarted; no more actions. |
| 7 retention-reporting-history | `retentionLeavesTheReportsUnchangedWhileTheDashboardCountDrops` | Before and after the retention run, Reports count the stopped case (1 = 1); the dashboard count drops 1 → 0. |

## What was run
Throwaway container `qb-cont-pg` (postgres:16-alpine, port 55227), removed afterwards.

- `cd backend; mvn -Pdev-build -pl securedoc-api -am test -Dtest=OperationalContinuityPostgresTest -Dsurefire.failIfNoSpecifiedTests=false` with `LEXAVAULT_TEST_PG_URL/USER/PASSWORD` set: **10 tests, 0 failures, 0 errors**.
- Check that the tests catch a regression: `CHANGE_STATUS_SQL` changed by hand to reset `claim_expiries` when a job is queued again: both review tests **failed** ("the review keeps the count of lost runs ==> expected: <1> but was: <0>"; "expected: <NEEDS_IT> but was: <READY>"). Change reverted; the file is unchanged in the commit.
- Reactor build only (rule 11, nothing installed in the shared Maven repository). Targeted tests only (rule 9); the round PR's CI runs every suite.

## Notes
- **For C (0115, round 3):** 0115 removes the investigation hold (owner answers 2026-11-28). When it goes into `next`, test 4 (`preserveForInvestigation...`) and the hold assertions in tests 2 and 6 must follow the new rule; that is 0115's change to make.
- No schema change, no dependency added (Flyway and the platform-core fields library are already on the API module's classpath), no file deleted.
- No other product's name or behaviour in code.
