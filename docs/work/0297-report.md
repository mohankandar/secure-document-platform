# 0297: a busy reading service makes the document wait, not fail

Date: 2026-12-09. Queue C. Requirement R11. Asked by the design chat 2026-12-09 01:10 after B's ts1w round: 3 documents failed with LV-PRC-005 (reading service `CONNECT_TIMEOUT` at 00:38 and 00:45) while A's trial loaded every CPU core. Nothing leaked, but an overnight bulk migration must not lose documents to a short timeout under load.

Outcome: **(1) to (4) built and tested** on `feature/0297-reading-busy-retry`, not merged. Design approved by the design chat 9 Dec 02:30, with (4): "build the one-click retry: Support, IT Admin only, the count first, audited, each case retried once through the existing TECHNICAL_RETRY path, nothing else changes".

## Plan check (0270, map 03-pipeline)

- 0270 made a page the Python reading does not read fail as `READING_SERVICE_UNAVAILABLE` (LV-PRC-005), never read the standard way.
- The step then asks the service's own health check (`ReadingOutage.confirms()`):
  - **down:** the outage starts, the job waits as `WAITING_FOR_READING` without using a try, and every case waits until a probe finds the service back (map 03, "Reading service outage → wait and resume");
  - **up:** "one page was not read: the document's own failure". The step failure is recorded and the document fails.
- A service that is busy still answers its health check, so B's three timeouts took the "up" path and failed. That path is the gap.
- The reason (`CONNECT_TIMEOUT`, `TIMEOUT`, `CONNECT_FAILED`, `HTTP_503`, ...) is logged by the OCR adapter (`READING_NOT_READ reason=`) but does not reach the pipeline. The design below does not need it: any page not read while the service answers is treated the same way.
- The client already retries a connection once (`sendWithOneRetry`). Its comment "this page falls back" is out of date since 0270 and is corrected.

## Design

1. **Busy wait.** When a TEXT, FIND, VISION or REDACT step fails as `READING_SERVICE_UNAVAILABLE` and the health check says the service is **up**, the job does not fail. It waits (`WAITING_RETRY`) **without using a try**, for a growing delay: by default 30 s, 60 s, 120 s, 240 s, 480 s (5 waits, about 15.5 minutes in all). The work of the step is not kept, as for an outage.
   - The count is kept in the job's own last detail (`WAITING_FOR_BUSY_READING wait=2 of=5`), so **no schema change**. A new job (the next stage) starts at 0.
   - Logged `PIPELINE_JOB_WAITING_FOR_BUSY_READING job= stage= wait= of= delaySeconds=`. No page content, no value.
   - Other cases go on; only this job waits. If the service goes **down** in the meantime, the existing outage takes over (all cases wait).
2. **Then fail closed with a clear code.** After the last wait, the next failure fails the document as today, but with its own code: **new LV-PRC-012 "Text reader too busy"** ("The text reader did not answer in time, even after waiting. Nothing was skipped: the document stopped. Run it again when the machine is less busy."), technical failure code `READING_SERVICE_BUSY`, kind SYSTEM, for IT Admin, retryable. It is told apart from LV-PRC-005 (not set up or down) in the incident, the Stopped list and the daily report.
3. **Switch** (internal, support only; the owner's rule for a new technique): `securedoc.reading.busy-wait.enabled`, default **true**. False restores today's behaviour exactly (fails at once with LV-PRC-005). The delays come from `securedoc.reading.busy-wait.delays` (default `30s,60s,120s,240s,480s`); an empty or unreadable list stops the start (fail closed). Start-up line `READING_BUSY_WAIT_SETTING enabled= delays=`. Tested both ways.
4. **Re-running the failures in the morning (question).** Today a stopped case is retried one at a time (`POST /technical-exceptions/{packageId}/retry`, capability TECHNICAL_RETRY). With the clear code from (2), the morning report can count "stopped: text reader too busy" apart. A one-click "retry every case stopped with LV-PRC-012 since …" would be new (a Support screen action and an endpoint). Design chat 02:30: **build it** (below).

## What changed

- `ReadingBusyWait` (application, new): the switch, the delays, the count read from the job's last detail, and the failure after the last wait (`READING_SERVICE_BUSY`).
- `StagedProcessingService`: where 0270 asks whether the service is down, a page not read while it answers now goes to `busyOrGaveUp`: with a wait left the step's transaction rolls back and the job waits (`waitForBusyReading`, no try used, fenced by the claim number); after the last wait the step fails as `READING_SERVICE_BUSY`. Also on the "result not saved" path. Off: unchanged.
- `TechnicalFailureCode.READING_SERVICE_BUSY` → **LV-PRC-012 "Text reader too busy"** (`LvErrorCode`, `LvErrorCodes`, `TechnicalFailureTaxonomy`); the guide (`docs/api/error-codes.md`, `lv-error-guide.properties`, `lv-what-to-do.properties`), the design table (`docs/work/lv-error-codes.md`) and the frontend's generated list (`lvErrorCodes.generated.ts`, written by `LvErrorCodeFrontendFileTest -Dlv.codes.write=true`).
- `ApplicationServiceConfig.readingBusyWait`: reads `securedoc.reading.busy-wait.enabled` (default true) and `.delays` (default `30s,60s,120s,240s,480s`), refuses a wrong value (the start stops), logs `READING_BUSY_WAIT_SETTING`.
- `ReadingServiceClient`: the out-of-date comment "this page falls back" corrected (no code change).
- Maps 03-pipeline (new entry, and the 0270 entry's moved lines; three of its config references were already off before) and 11-operations (167 codes).
- **(4) Retry every case stopped as too busy since a time** (Support, IT Admin only: TECHNICAL_RETRY):
  - `ReadingBusyRetryService` (application, new): the cases whose incidents say `READING_SERVICE_BUSY` since the time, still stopped, and stopped **last** for that reason (a case retried since and stopped for another reason is not taken); at most 1,000 (more → refused: "choose a later time and retry in parts", never cut silently). Retry takes exactly the counted cases and is refused when the number changed since the person saw it; each case goes through the existing per-case retry (`RetryTechnicalFailureUseCase`, with its own audit line); a case that can no longer be retried is counted, never stops the rest. One audit line for the step: `READING_BUSY_RETRY_REQUESTED` "lvCode=LV-PRC-012 since=… cases= retried= notRetried=" (counts and the time only; in the compliance appendix's allowed details).
  - `ProcessingIncidentRepository.findByReasonCodeSince` (new; a store that cannot answer refuses rather than saying "none"), `SpringDataProcessingIncidentRepository` derived query, `JpaProcessingIncidentRepositoryAdapter`.
  - `ReadingBusyRetryController`: `GET /api/v1/technical-exceptions/reading-busy?since=` (count) and `POST …/reading-busy/retry {since, expectedCount}`, both TECHNICAL_RETRY.
  - Screen: Support › "Retry cases stopped because the text reader was too busy" (`support/BusyRetry.tsx`, words in `supportRules.ts`); a time (default 12 hours ago), Count, then "Retry N cases"; changing the time drops the count. Not shown to Platform Operations or for another organization. Audit wording in `auditRules.ts` and `AuditSentences`.
- **No schema change, no new dependency.**

## What was run

All below-normal, offline (`mvn -o -B -Pdev-build`).

- `test -Dtest=ReadingBusyWaitTest,ReadingOutageTest,LvErrorCode*,TechnicalFailure*,Task0270*,OperationsLogLinesTest,StagedPipelinePostgresTest`:
  - **first run: 7 failed** in `LvErrorCodeGuideTest` (5) and `LvErrorCodeRegistryTest` (2 + 1 error): LV-PRC-012 was not yet in the guide and the design table. Fixed by adding it there. The registry test's expected counts were raised on purpose: PRC 11 → 12, all codes 166 → 167.
  - **second run: 2 failed** in my own `ReadingBusyWaitTest`: its helper made a job with empty fields, which the job record refuses. Fixed the helper (a job made by the queue's own `ready`), not the assertions.
  - third run: 0 failed (guide 10, registry 7, frontend file 1, codes 21, ReadingBusyWaitTest 5, ReadingOutageTest 5, Task0270 tests 14, OperationsLogLines 12).
- **PostgreSQL 16 on a throwaway container** (`lv-t-0297-pg`, own port, random password never shown; removed afterwards): `StagedPipelinePostgresTest` **33, 0 failed**, with the 3 new ones (waits without a try, then LV-PRC-012; read again after a wait, the case goes on; switch off, LV-PRC-005 at once as before); `Task0297ReadingBusyWaitSettingTest` 4; `Task0270ReadingOutageSettingTest` 6.
- **Full backend build** `clean verify`: BUILD SUCCESS, domain 204, application 1131, scan bridge 149, infrastructure 420 (108 database tests skipped), API 1372 (184 skipped): **0 failed**.
- Frontend (`LV_E2E_PORT_BASE=15375`): `npm ci`; `tsc --noEmit` clean. First vocabulary run: **1 failed**, `lvCodes.test.ts` counts the codes (expected 166, now 167): raised on purpose with LV-PRC-012, then `lvCodes.test.ts` passed. Full run: test:auth 19, test:vocabulary 320, test:ui-framework 8, test:oidc-signin 265 (with the 2 new Support tests), test:tablet 110, test:a11y 532; 0 failed.
- **(4), after the design chat's 02:30 answer:**
  - `test -Dtest=ReadingBusyRetryServiceTest,AppendixDetailAllowListTest,…,EveryEndpointHasARuleTest,…`: first run **5 errors** in my new `ReadingBusyRetryServiceTest` (its incidents had no summary, which the incident refuses): fixture fixed. Then 0 failed: ReadingBusyRetryServiceTest 5, AppendixDetailAllowListTest 3 (its expected count raised on purpose 95 → 96 for READING_BUSY_RETRY_REQUESTED), EveryEndpointHasARuleTest 2, ProcessingIncidentServiceTest 12.
  - PostgreSQL 16, throwaway (`lv-t-0297-pg` again, removed): `OperationalContinuityPostgresTest` 14 (new: the real store finds only this entity's busy incidents since the time, and the count takes only the case stopped last as too busy), `StagedPipelinePostgresTest` 33: 0 failed.
  - Full backend build again `clean verify`: BUILD SUCCESS, domain 204, application 1136, scan bridge 149, infrastructure 420 (108 skipped), API 1373 (185 skipped): 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 7339 references, 0 broken (maps 03, 11, 13b). `scripts/ci/check-product-names.sh`: clean.

## Not done

- Not proven on a loaded machine with the real reading service (a round under load, as B's 00:38): for B's next round, if the design chat wants it.

## Product names

No other product's name or behaviour in code.
