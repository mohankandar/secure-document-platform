# 0301 F2 fix: a restart must not stop a case

Design: `docs/work/0301-f2-design.md` on `feature/0301-restart-proof`. The design chat chose option (2) at
2026-12-10 06:12. Branch `feature/0301-f2-blame-alone`, from `next` `e44dea55`, for round 14.

## What changed

- **Release rule** (`JdbcPipelineJobRepository.RELEASE_EXPIRED_BLAMING_ALONE_SQL`, port
  `PipelineJobRepository.ClaimRelease`):
  - **Claims that ran out together.** Several claims of one server process (the last part of `claim_owner`, a new id
    each time the workers start) ran out within a third of the lease (the renewal interval). That means the server
    stopped, so the jobs go back to READY using **no attempt and no claim expiry**, with
    `last_detail = CLAIM_EXPIRED_WITH_SERVER:<n in a row>`. They go to NEEDS_IT with LV-PRC-008 only at
    `max-claim-expiries` (default 6) in a row.
  - **A claim that ran out alone.** The job hung, or was its server's only job: the job is handled **as before**
    (`attempts`+1, `claim_expiries`+1, LV-PRC-008 at `max-attempts`, 3).
  - **Waiting for the rest of the process.** A claim waits while another claim of its process is about to run out,
    so a stopped server's claims are released together.
  - **Unchanged behaviour.** A live process renews its other claims, so they are never counted. Owners without a
    process part (older test rows) are each alone, so nothing changes for them.
- **Both sweeps use the rule:** stage jobs (`StagedProcessingService.releaseExpiredClaims`) and export jobs
  (`ExportJobService.releaseExpiredClaims`, whose audit now carries the detail). The stage log line adds `detail=`.
- **The retry frees a lost run's document lock** when the job was claimed before (`claimToken > 1`), not only when an
  attempt was used (`StagedProcessingService.startAndRead`).
- **New settings:** `securedoc.processing.stage-jobs.max-claim-expiries` and `…export-jobs.max-claim-expiries`
  (default 6). They are documented in `application.yml`, and the records `StagedProcessingSettings` and
  `ExportJobSettings` keep their earlier constructors.
- **Maps:** 03 (flow G, the lost-claims line, settings) and 06 (step 9, settings).

**One difference from the approved wording, disclosed:** the design said a server-wide expiry adds 1 to
`claim_expiries`. Export's LV-PRC-008 limit counts claims that ran out apart from delivery tries
(`JdbcExportFollowupsPostgresTest.aClaimExpiryCountsAsAnAttemptAndOnItsOwnTowardsLvPrc008`), so `claim_expiries`
stays the "ran out alone" count. The poison cap counts server-wide expiries in a row in `last_detail` instead. A job
that crashes its server never gets a result, so the count survives; any result starts it again. No schema change.

**Known limits:**
- A server running exactly one job that is stopped three times during that job still blames it (it can't be told
  from a hang).
- Two servers sweeping at the same instant may split a stopped server's claims, and a split claim is then blamed
  (today's behaviour).
- The `claim_expiries` column comment ("because a server stopped mid-job") is now a little wide. It can be reworded
  in a later changelog.

## Proof

| Command | Result |
|---|---|
| `mvn -o -B -Pdev-build test -pl <all five> -Dtest=JdbcPipelineJobRepositoryPostgresTest,JdbcExportFollowupsPostgresTest,StagedPipelinePostgresTest,StageJobsMigrationPostgresTest,OperationalContinuityPostgresTest,ExportJobServiceTest,ExportJobSettingsTest` (throwaway `lexavault-0307-pg`) | 32 + 74 run, 0 failed; the 7 new tests ran |
| `mvn -o -B -fae -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` (same throwaway database) | BUILD SUCCESS: domain 215, application 1191, scan bridge 149, infrastructure 499 (3 skipped), API 1453 (10 skipped), 0 failures |
| `git add -N . && python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |
| R2 on the laptop (`node test-tools/night-kit/night.mjs --set C:/dev/lexavault/test-pdfs/migration-mig1 --night f2-r2c --limit 10 --ai mock --keep --jar <this branch's jar> --stop-at REDACT --same-job 3`), kit `c62807c0`, jar from `3624b700` | pass, see below |

**R2 with the fix (laptop, stand-in AI, 10 mig1 cases, 94 documents).** Pass bar fixed in advance (design chat 06:12):
no LV-PRC-008, no attempts used by the stops, 0 unaccounted, 0 doubles.

| | Before the fix (B, Lambda, `next` jar) | With the fix (`f2-r2c`) |
|---|---|---|
| Stops | 3 on job `cf77ad3b` (4, 7, 6 jobs running) | 3: the first on `0693f7c3` (4 jobs running); that job finished in the stop, so stops 2 and 3 went on `de5d292a` (7 and 7 running) |
| Claims released | 13; 2 bystanders left with 2 of 3 tries used | 14, **all with their server** (`CLAIM_EXPIRED_WITH_SERVER`), attempts 0 |
| Followed job | `cf77ad3b` NEEDS_IT, LV-PRC-008, case stopped | `de5d292a` released twice with its server (`:1`, `:2`), then DONE, attempts 0, claim expiries 0 |
| Jobs with attempts, claim expiries or LV-PRC-008 | 13 | **0** |
| Delivered / Review / stopped | 0 / 77 / 17 | 0 / 83 / 11 (= R0; the 11 are R0's F7 case) |
| Unaccounted / doubles | 0 / 0 | 0 / 0, reconciled |

- **Honest note:** the third stop caught `de5d292a` as it finished, so no one job went through three releases in
  this run.
- The cap (six releases in a row with the server) is proven by
  `JdbcPipelineJobRepositoryPostgresTest.aJobThatGoesDownWithItsServerEveryTimeStopsAtTheCap`, and the "alone"
  path by `…IsBlamedAsBefore`.
- The first laptop try (`f2-r2b`) made one stop only: its job finished in the stop. The kit now starts with the
  newest claim and follows a reclaimed job (`c62807c0`). That try was also clean: 7 releases, all with the server,
  attempts 0, buckets as R0.
- Files: `C:\Users\mohan\AppData\Local\Temp\claude\s\639921944257\scratchpad\f2-proof\` (`r2c-*`, `r2b-*`).
  The throwaway databases `lv-night-f2-r2b-pg` and `lv-night-f2-r2c-pg` are stopped, kept until the round.

New tests:
- `JdbcPipelineJobRepositoryPostgresTest`:
  - claims of one process that ran out together use no attempt;
  - a claim that ran out while its process renews another is blamed as before;
  - two processes' claims are each alone;
  - a claim waits while another of its process is about to run out;
  - six in a row reach LV-PRC-008;
  - a result in between starts the count again.
- `StagedPipelinePostgresTest.claimsThatRanOutWithTheirServerUseNoAttemptAndTheRetryFreesTheDocumentLock`: three
  server stops do not stop the case, and the retry frees the document lock.
- `ExportJobSettingsTest`: defaults, and a cap of 0 is refused.

Frontend not run: no frontend change. No other product's name or behaviour in code.
