# 0345: no case waits silently at a stage gate (report)

Approved by the design chat, 12 Dec 19:12 ("approved as written … Build now"). The design is `docs/work/0345-stage-gate-wait-design.md`. Branch `feature/0345-stage-gate-wait`, taken from `next`.

## What changed

**A new code, LV-SYS-018 "Work waiting, nobody taking it"** (System, IT Admin, no HTTP status). It is added to `LvErrorCode`, `lv-error-codes.md`, `lv-error-guide.properties` (who to ask, plus 4 steps), `lv-what-to-do.properties`, `docs/api/error-codes.md` and the frontend list (`lvErrorCodes.generated.ts`, now 180 codes).

**The count** (`JdbcPipelineJobRepository.stageWaits`, port `PipelineJobRepository.stageWaits`). For each stage, one SQL statement counts:
- the jobs the claim rules would let a worker take now, using the claim's own `DUE`, `BULK_ALLOWED` and `DESTINATION_OPEN` rules;
- the time since the oldest of those jobs became takeable;
- the jobs with a live claim.

**The check** (`api/processing/StageWorkCheck`, a `DependencyCheck` named `stage-work`) runs every minute. A stage is reported for one of two reasons:
- **NOBODY_TAKING:** work is waiting, nothing is running on any server, the stage is not paused by an outage on this server (AI servers, storage or the reading service, `StagedProcessingService.pausedByOutage`), and the oldest job has waited at least the stage's limit.
- **WORKER_DIED:** one of this server's pools has fewer live threads than its set number (`ElasticWorkers.alive`). This is reported at once, with no wait.

The check is skipped while the work gate is shut.

**Limits.** `securedoc.processing.stage-gate.not-taken-minutes` sets the limit: 10 minutes for processing stages and 15 for exports by default. Each stage can have its own limit (`.find`, `.split-export` and so on). A value of 0, a negative value or a value that is not a whole number stops the start. The start line shows the limits as `stageGateMinutes=`.

**Where IT sees it:**
- Support › Status shows "Processing stages" with the code, the cause and the fix.
- Admin › Health shows the item "Processing stages", with "Workers on this server, alive/set" in its details.
- The notification `system.stage-not-taking-work` is critical and continuous (an outage).
- The log has WARN `STAGE_NOT_TAKING_WORK stage= waiting= oldestWaitMinutes= running= workersHere= reason= lvCode=LV-SYS-018`, repeated every 10 minutes while the problem lasts, and INFO `STAGE_TAKING_WORK_AGAIN` when the stage takes work again. Both lines are added to `docs/operations/PROCESSING_LOGS.md`.

**One widening of the note.** The note counted READY jobs only. The count also includes **WAITING_RETRY jobs whose retry time has passed**, because the claim takes those exactly like READY jobs. For such a job, the wait starts at its `next_attempt_at`. Without this, a stage whose only work is due retries could stall silently. WAITING_RETRY jobs that are not yet due are still left out, as are PAUSED, WAITING_FOR_NETWORK, WAITING_FOR_YOU and NEEDS_IT jobs.

**Maps:**
- 03-pipeline: "No silent stage gate".
- 11-operations: the code, the check, the Health item and the notification.
- 13b-frontend-admin: the Status name.

No database schema change.

## Tests

- `Task0345StageWorkCheckTest`: the rule (both reasons, pauses, limits per stage, the export pool only under EXPORT), the settings and wrong values, the log lines and their repeat, the verdict, `stageHealth`, and a real `ElasticWorkers` thread that dies.
- `StageWaitsPostgresTest` (throwaway PostgreSQL): due and not-due jobs, a paused destination, Bulk outside its window, live and run-out claims.
- `OwnCheckNoticesTest`: a DOWN `stage-work` raises the notification.
- `OperationsLogLinesTest`: `stageGateMinutes=` with one stage's own limit, and "refused" for a wrong value.
- Frontend: `statusRules.test.ts` (the name) and `lvCodes.test.ts` (180 codes).
- **Tests changed (as the rules ask):** `LvErrorCodeRegistryTest` counts SYS 18 and 180 codes in all (was 17 and 179), as each new code does. `StageWaitsPostgresTest`'s first run failed on its own setup (a FIND job with no document breaks `ck_pipeline_jobs_stage_document`); its jobs of the per-document stages now get a document id. `ProtectionRulesTest` counts 18 scheduled tasks (was 17): `StageWorkCheck.look` is new and is **gated** by the work gate, as the design says the check is not made while the gate is shut. No other assertion changed.

## Proof

- **Targeted:** `mvn -o -B -Pdev-build install -pl securedoc-infrastructure,securedoc-api,securedoc-application -Dtest=StageWaitsPostgresTest,Task0345StageWorkCheckTest,OwnCheckNoticesTest,OperationsLogLinesTest,LvErrorCode*` (throwaway PostgreSQL `lexavault-0307-pg`): application 22, infrastructure 1, API 55, all passed.
- **Frontend LV list:** `mvn -pl securedoc-application test -Dtest=LvErrorCodeFrontendFileTest -Dlv.codes.write=true` wrote `lvErrorCodes.generated.ts`.
- **Full verify** (`mvn -o -B -fae -T2 -Pdev-build verify`, below-normal priority, 12 Dec):
  - 1st run: `LvErrorCodeRegistryTest` (SYS 17, now 18); fixed, see Tests.
  - 2nd run: `ProtectionRulesTest` (17 scheduled tasks, now 18); fixed, see Tests. Everything else passed.
  - **3rd run (20:14-20:34): domain 238, application 1,343, scan bridge 149, infrastructure 567 (6 skipped), API 1,655 (11 skipped), BUILD SUCCESS, 0 failures.**
- **Frontend** (`LV_E2E_PORT_BASE=15375 npm run test:standalone`, 20:35): auth 19, vocabulary 368 (holds `lvCodes.test.ts` and `statusRules.test.ts`), ui-framework 8, oidc-signin 279, all passed. The run was stopped at 20:44 for B's quiet night; after it (13 Dec 01:24-01:55, `npm run test:tablet && npm run test:a11y`): **tablet 110 passed, a11y 532 passed, 0 failed.**
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

## After the first push: the count reads only open jobs (13 Dec)

0346's volume database (200,000 cases, 2.6 million pipeline jobs, nearly all DONE) showed the count reading the whole table: a parallel sequential scan, **105 ms and about 400 MB read per run**, every minute on every server. One `IN` list of all three statuses matches neither partial index. Written as the indexes' own conditions (`status IN ('READY', 'WAITING_RETRY') OR status = 'RUNNING'`), the planner combines `idx_pipeline_jobs_pickup` and `idx_pipeline_jobs_running`: **4 ms, 324 buffers**, the same answer. No index added, no schema change.

- New test `StageWaitsPostgresTest.readsOnlyTheOpenJobsThroughTheirPartialIndexes`: with sequential scans off, the plan must use both indexes. Red on the old `WHERE` (put back for one run), green on the new one (`mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am -Dtest=StageWaitsPostgresTest`, 2 tests).
- **Full verify after the change** (13 Dec 02:52-03:12): domain 238, application 1,343, scan bridge 149, infrastructure 568 (6 skipped), API 1,655 (11 skipped), **BUILD SUCCESS, 0 failures**. Maps 0 broken. The frontend is unchanged since its run above.

## Rules

No other product's name or behaviour in code.
