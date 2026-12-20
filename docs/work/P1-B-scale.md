# P1-B: enterprise sweep of scale (read-only)

Phase 1, session B, from the design chat 20 Dec 02:31 (after install, and audit and records). This is a read-only
sweep: nothing was changed, built or run. Base: next `f36583b3`. Second look: C. Fixes come in rounds, only after
the design chat's yes.

**Checklist** (BUILD-PLAN "Enterprise sweep"): crash, retry, timeout, full disk, wrong setting, malicious input, two at
once, expired credential; fails closed; IT can see why.

**Method.** Two reviewers read the code side by side:
- one covered throughput, queues and several servers;
- one covered many entities, many users and data growth.

B checked every "must" against the code at the lines named below. A **must** blocks a first customer at real volume or
fails badly under load. A **should** is a gap to close in Phase 1. A **note** is a fact with no action yet.

No other product's name or behaviour in code: this report changes no code.

## Summary

| Area | State | Musts |
|---|---|---|
| Job queue and claims across servers | built | 0 |
| Recovery when a server dies | built (a hung job is not covered) | 1 |
| Workers, executors, bounds | partly | 0 |
| Back-pressure (disk, queue) | partly | 0 |
| AI calls (timeout, limit, retry, breaker) | partly | 1 |
| Reading service | built | 0 |
| Large or malicious files | partly | 0 |
| Database pool vs threads, statement timeout | partly | 1 |
| Scheduled jobs in a cluster | partly | 0 |
| Fair turns between entities | built | 0 |
| Sessions, two reviewers on one finding | built | 0 |
| Two admins on one setting, rate limiting | missing | 0 |
| Paging, indexes, screen polling | partly | 1 |
| Metrics | missing (screens and logs only) | 0 |

## Musts

1. **A hung step holds its job forever.** While `service.run` runs, the renewal timer keeps renewing the claim
   (`backend/securedoc-api/.../processing/StageJobWorkers.java:157-175`). `RENEW_SQL` sets
   `claim_until = now + lease` with no limit on total run time (`.../pipeline/JdbcPipelineJobRepository.java:205`).
   A thread that is alive but stuck, for example in PDFBox rendering, which has no timeout, is never given up. Its case
   never finishes and never reaches IT. *Timeout, malicious input; IT cannot see why.*
2. **An expired or refused AI key fails every case in flight, one after another.** A 401 or 403 becomes `AI_REJECTED`.
   That code is not in `AiServerOutage`'s outage codes (`.../AiServerOutage.java:37-40`: unavailable, timeout,
   rate-limited), so work does not pause: each case's Find step fails on its own. This fails closed, since nothing
   unredacted leaves, but a key that expires overnight turns the whole queue into failed cases.
   *Expired credential.*
3. **No database statement timeout anywhere.** `application.yml:31-34` sets only the pool (40 connections, 10 idle).
   There is no `statement_timeout`, query timeout or socket timeout in the backend. The only bound found is one
   `lock_timeout` in the erase code. A slow query holds a pool connection with no limit, and a few of them starve the
   workers and the screens. *Timeout.*
4. **Each open Cases page reloads every case every 4 s, with several queries per case.** `listPackages()` pulls up to
   50 pages of 100 (`frontend/securedoc-ui/src/api/client.ts:834-843`), and `usePackages` repeats it every 4,000 ms
   (`studio/data.ts:203`). On the server each page is N+1:
   - one documents query per case (`JpaPackageRepositoryAdapter.java:103-108,145-146`);
   - one case-field lookup per case;
   - an incident or rejection lookup for each failed or rejected case (`ListPackagesQueryService.java:44-62`).

   Inferred: at 5,000 cases that is about 10,000 queries per open browser every 4 s. *Timeout.*

## Shoulds

**Throughput and pools**
- IT's maximums per stage (1-64) are not checked against the database connections.
  - TEXT+REDACT+EXPORT can reach 192 workers on a 40-connection pool, which uses up the 10 connections kept for
    requests (`ProcessingCapacityController.java:83`, `ProcessingCapacity.java:243-245`, `WorkerLimits.java:14,41`).
    *Wrong setting.*
  - CLUSTER.md recommends 3 API servers. 3 × 40 = 120 connections, which is above PostgreSQL's default of 100. The
    sizing guide only says that two servers fit. *Wrong setting.*
- Two timer threads serve all of these (`StageJobWorkers.java:72`, `ExportJobWorkers.java:67`; map S7, open):
  - every running job's claim renewal;
  - the claim sweep;
  - the AI and storage probes;
  - the missed-gate sweep.

  A slow sweep can delay renewals past the 120 s claim, and good work is thrown away. *Two at once, timeout.*
- Inferred: about 18 `@Scheduled` jobs share Spring's scheduler. Its default is 1 thread, and no pool size is set. A long
  folder scan or purge can delay the dispatch-lease heartbeat (every 10 s, lease 30 s). *Timeout.*
- The dispatch, polling and migration executors use CallerRunsPolicy. When they are full, the work runs on the caller's
  thread, which can be an HTTP request thread (`ApplicationServiceConfig.java:1395-1401`).
- The limit on AI requests at once, and the AI-outage state, are held in each server's memory. Several servers together
  send more than the AI server's learned limit, and each finds an outage on its own (`AiServerOutage.java:30`; map S8).
  *Two at once.*
- Queue depth slows only the watched folder and polling. HTTP push and manual intake are refused only when the disk is
  short (`IntakeSpaceGate.java:69-76`).
- Inferred: memory per page has no pixel limit. A page side may be up to 50 inches (`CaseLimits.java:16`). Rendering at
  220 DPI gives about 11,000 px per side, close to 480 MB per image, while capacity counts 512 MB per worker and measures
  the operating system's free memory rather than the JVM heap (`HybridPdfTextExtractionAdapter.java:310-311`,
  `ProcessingCapacity.java:324-327`). *Malicious input.*
- There are no metrics: no Micrometer, no Prometheus. Queue depth, workers, ETA, the learned AI limit and the disk-full
  state are on the Admin screens, in periodic log lines and in health probes only. *IT can see why.*

**Entities, users, data growth**
- `audit_records.case_id` has no index (indexes are in changelogs 007 and 125).
  - `findingsDecidedByAPerson` (up to 20,000 rows, called at redaction) and `caseRecords` (called by the redaction
    record) filter on tenant and case (`JpaAuditQueryPortAdapter.java:49-75`).
  - The table only grows, so each call reads the whole entity's trail. Report 0346 measured 888 ms at 5M rows for a
    similar shape. *Timeout.*
- The Review queue across all cases loads every in-review case with its documents and findings, then caps the output
  at 100 (`FocusedReviewService.java:127,139`). The screen polls it every 5 s. *Timeout.*
- `GET /packages` has no upper bound on `offset` (`PackageController.java:287`), and the support list has no cap on
  `page`. Deep paging means deep scans. *Malicious input.*
- There is no rate limiting per user or per IP: no 429 anywhere in the inbound API. *Malicious input.*
- Saving a setting is last-writer-wins, with no version check on any PUT (for example
  `BusinessAdminController.java:115,169,182`, `IntegrationConnectionController.java:69`,
  `NotificationSettingsController.java:42`). Only the sign-in connection uses `expectedVersion`. *Two at once.*
- Inferred: the licence's monthly page allowance is counted (`PlatformUsageMeter.java:65-114`) but never enforced
  (`PlatformLicence.java:164-198`). *Wrong setting.*
- A bounding-box save that hits a stale version falls to the catch-all 500 `LV-SYS-003`, not to a clear 409.
  *Two at once; IT can see why.*

## Notes

- Database space is checked only when `SECUREDOC_INTAKE_SPACE_DATABASE_SIZE_GB` is set. The default is 0, which means
  not checked.
- A circuit breaker exists only in AI pool mode (off by default). The single AI link retries twice per page, with a
  linear backoff capped at 5 s.
- The audit timeline's paged query adds a `count(*)` over matching rows when a page comes back full (Spring Data,
  inferred).
- The review case list pages by cursor, but works out open-finding counts for every case in Review on each page.
  `totals()` does the same.
- The dashboard sorts by `created_at, id`, while its hidden-case index covers only `(tenant_id, dashboard_hidden_at)`.
- Tokens are stateless JWTs with no server-side revocation before expiry. A failed refresh mid-review fails closed: the
  decision is not saved (inferred).
- Cases and review rows are never deleted, and the sizing guide says database growth was not measured.
- Polling per open browser: packages every 4 s, one package every 3 s, lifecycle, export and queue every 5 s,
  deliveries every 8 s, held and waiting every 10 s, batches every 15 s (map 13a:221).

## Built and proven (kept as is)

- **One job table across servers.** A claim uses `FOR UPDATE SKIP LOCKED` and carries a fencing number and a 120 s
  expiry, and saves check the number.
  - A stopped server's claims go back to the queue without using an attempt, up to 6 times.
  - A claim that runs out on its own gets 3 attempts, then goes to IT (LV-PRC-008).
  - Tests: `JdbcPipelineJobRepositoryPostgresTest`, `JdbcClaimLockAndQueueOrderPostgresTest`, and
    `StagedPipelinePostgresTest` (lost claims, 50 concurrent finishes, a server stop between result and gate, AI outage
    wait and resume).
- **Workers per stage grow and shrink with the queue, and AI concurrency is learned per AI server.** Tests:
  `WorkersThatGrowTest`, `AiServerLearnedLimitTest`, `AiServerOutageTest`, `StorageOutageTest`.
- **Entities take turns within a priority.** Test: `JdbcCasePriorityPostgresTest.entitiesTakeTurnsWithinAPriority`,
  which includes a speed check on 10,000 jobs.
- **Intake limits.** These are checked at intake from a PDF loaded from file, not from memory:
  - 50 MB per upload;
  - 500 pages per file;
  - 50 files per case;
  - a page side of at most 50 inches.

  The disk guard stops intake below 10% free and resumes above 15%.
- **The reading service runs at most 4 reads at once.** After 30 s waiting for a slot it answers 503 BUSY, and it
  accepts images up to 40 MB. Test: `test_reading_service.py`.
- **Retention, expiry and the certificate jobs run on one server at a time** (`RunOnce`, a PostgreSQL lock). The
  watched folder uses a lease.
- **A second decision on a finding is refused** with 409 `REV_001`. Tests: `ReviewAlreadyDecidedTest`,
  `ReviewPageCheckTest`.
- **Every query read carries `tenant_id`.** Lists are capped: audit at 100, support at 100, review at 50, reports at 366
  days.
- **Load proofs:**
  - `test-tools/load-run` (task 0067): 4,000 one-page documents, a peak of 2,799 MB, the learned limit held, the ETA
    within 20%.
  - `test-tools/two-servers` (task 0049): 20 cases finished after one of two servers was killed.

  Not tested anywhere: 40,000 documents, large or malicious PDFs under load, the real AI under concurrency, and three
  servers.

## Proposed fix order (for the design chat's yes)

1. Musts 3 and 1 together, as one round:
   - a statement timeout and a connection-pool timeout;
   - a maximum run time per job (a claim is no longer renewed past it), with the job sent to IT with its own code;
   - a timeout around PDF rendering.
2. Must 2: treat a refused AI key as an outage. Work pauses with one clear alert, and nothing fails case by case.
3. Must 4: serve the Cases page from one server-side count and one paged list, without loading documents per case,
   then slow its polling.
4. Shoulds in Phase 1:
   - check IT's worker maximums against the pool, and put database connections in CLUSTER.md;
   - give the scheduler and the timers their own threads;
   - index `audit_records (tenant_id, case_id)`;
   - cap `offset` and `page`;
   - add version checks on settings saves;
   - add metrics (Micrometer);
   - a pixel limit per page;
   - rate limiting, and enforcing the licence's page allowance, as owner decisions.
