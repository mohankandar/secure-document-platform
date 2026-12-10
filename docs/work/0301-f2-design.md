# 0301: fix design for F2 (a restart must not stop a case)

For the design chat. The evidence is from 0301's R2 rerun on Lambda (B, 2026-12-10 05:40), with the kit at `23059038`.

## The finding

A hard stop (power cut, crash, `kill -9`, a patch without a drain) during a running stage job leaves the job's claim
to run out after the lease (`stage-jobs.claim-lease-ms`, 2 min). `StagedProcessingService.releaseExpiredClaims`
then puts the job back (`JdbcPipelineJobRepository.RELEASE_EXPIRED_SQL`), adding 1 to both `attempts` and
`claim_expiries`. At `stage-jobs.max-attempts` (3) the job goes to NEEDS_IT, and `exhaustStagedCase` stops the case
with LV-PRC-008. Export jobs use the same SQL through `ExportJobService.releaseExpiredClaims`
(`export-jobs.max-attempts`, 3).

The cap is there for a good reason: a job that crashes the server each time it runs (a "poison" job) must stop
rather than take every server down in turn. The problem is that the cap can't tell a poison job from a job that was
running when the server was stopped for some other reason.

## Evidence (0301 R2 rerun, 10 mig1 cases, stand-in AI)

- Three hard stops of the app, each after REDACT job `cf77ad3b` had been claimed again (about 2 min apart). At the
  three stops, **4, 7 and 6 stage jobs were running in the same app**: each time the whole server went down, not
  that job.
- `cf77ad3b` ended **NEEDS_IT, attempts 3, claim expiries 3, LV-PRC-008**, so its case (6 documents) stopped.
  Stopped went from 11 (R0's F7 case) to 17. Unaccounted 0, doubles 0.
- Two bystander jobs (`26b27cc5` FIND and `122a03d8` REDACT) were running during two of the stops. They ended DONE,
  but **with 2 of their 3 tries used** by restarts alone. One more stop during them, or one real failure later, and
  they would also have stopped their cases.
- In the first run (kit fault, stops 24 s apart) and in R1 and R3: no loss and no doubles. The restart itself is
  safe; only the count is wrong.

## What the database already tells us

`claim_owner` is `<node>/<stage>-worker-<n>/<process>`, where `<process>` is a new UUID each time the workers start
(`StageJobWorkers.startWorkers`). A live process renews each of its claims every third of the lease
(`StageJobWorkers`, 40 s by default). So:
- when **one** job's claim runs out while the same process's other claims are still being renewed, that job hung
  or failed alone, and **it is blamed**;
- when a process stopped, **all** its claims run out within one renewal interval of each other, and **none of them
  is blamed**: the server went down.

## Options

1. **A higher cap only.** Raise `max-attempts` for claims that run out (to 5, say). It is simple, but it only makes
   F2 rarer, and bystanders still lose tries.
2. **Blame a job only when it went down alone (recommended).** In the release, a job whose claim ran out counts as
   *blamed* unless another claim of the same process ran out within one renewal interval of it (`claim_until`
   within `lease / 3`). To see all of a process's claims together, release only claims that ran out at least one
   renewal interval ago.
   - Blamed: as today (`attempts` + 1, `claim_expiries` + 1; NEEDS_IT and LV-PRC-008 at `max-attempts`).
   - Not blamed: back to READY with `claim_expiries` + 1 only, and `attempts` unchanged;
     `last_detail = CLAIM_EXPIRED_WITH_SERVER`.
   - Safety cap for a poison job that runs beside others: `claim_expiries` reaches `max-claim-expiries`
     (new setting, default 6). Then it goes to NEEDS_IT with LV-PRC-008, as today.
   - **No schema change**: `attempts` and `claim_expiries` already exist. The retry's document lock release
     (`startAndRead`: `job.attempts() > 0`) becomes `attempts > 0 || claimExpiries > 0`.
   - Export jobs get the same rule (their `attempts` also drive `rebuildBeforeRetry`, which then counts real tries
     only).
3. **A planned stop hands its claims back (optional, with 2).** On a graceful stop (`server.shutdown=graceful`,
   task 0275), after the workers have stopped, the process's own RUNNING jobs go back to READY at once, without
   counting, fenced by `claim_token` (`last_detail = RELEASED_AT_STOP`). Patches then cost no tries, and other
   servers don't wait 2 minutes.

## Recommendation

**Option 2 now, option 3 as a small follow-up.** Option 1 alone moves the number but not the problem.

Tests:
- Postgres:
  - two claims of one process that ran out together: neither is blamed, `attempts` unchanged;
  - one claim running out while the process renews another: blamed;
  - a job that is never blamed stops at `max-claim-expiries` with LV-PRC-008;
  - a claim that ran out less than one renewal interval ago is not released yet.
- Unit: the retry after an unblamed release force-releases the document lock.
- Proof: 0301's R2 again (kit `23059038`). Pass bar: `cf77ad3b`'s case settles like R0 (no LV-PRC-008), the
  bystanders keep `attempts` 1, unaccounted 0 and doubles 0. Plus one poison check: a test that keeps stopping
  the server on one job alone reaches LV-PRC-008.

Not changed: a job that fails with an LV code is routed by its code, as today.
