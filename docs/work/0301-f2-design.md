# 0301: fix design for F2 (a restart must not stop a case)

DRAFT, written before R2's results. The evidence section is filled in from the Lambda runs (B, 2026-12-10).

## The finding

A hard stop (power cut, crash, `kill -9`, a patch without a drain) during a running stage job leaves the job's claim
to run out after the lease (`stage-jobs.claim-lease-ms`, 2 min). `StagedProcessingService.releaseExpiredClaims`
then puts it back (`JdbcPipelineJobRepository.RELEASE_EXPIRED_SQL`), adding 1 to `attempts` and to `claim_expiries`.
At `stage-jobs.max-attempts` (3) the job goes to NEEDS_IT and `exhaustStagedCase` stops the case with LV-PRC-008.
Export jobs use the same SQL through `ExportJobService.releaseExpiredClaims` (`export-jobs.max-attempts`, 3).

The cap exists for a good reason: a job that crashes the server each time it runs (a "poison" job) must stop
instead of taking every server down in turn. F2 is that the cap can't tell a poison job from a job that happened
to be running when the server was stopped for something else.

## Evidence (from 0301's runs: to fill in)

- R0 (control): …
- R2 (`--stop-at REDACT --same-job 3`): did the case end LV-PRC-008? `restarted-jobs.txt`: claim expiries …;
  other cases …
- R1 (one stop per stage) and R3 (stop at pickup): …

## What the database already tells us

`claim_owner` is `<node>/<stage>-worker-<n>/<process>`, where `<process>` is a new UUID each time the workers start
(`StageJobWorkers.startWorkers`). So when a claim runs out, the release knows which server process held it, and so
whether that process also left other jobs' claims to run out at the same time.

## Options

1. **A higher, separate cap for claims that run out.** `stage-jobs.max-claim-expiries` (default 5) next to
   `max-attempts`. It is simple and still stops a poison job, but it only makes F2 rarer.
2. **Don't blame a job that went down with others (recommended, together with 3).** When a claim runs out, the
   release counts the other claims held by the same server process that ran out within one lease of it.
   - If the process held more than one running job, the stop was the server's, not the job's: the job goes back to
     READY and adds to `claim_expiries` only (no blame, `last_detail = CLAIM_EXPIRED_WITH_SERVER`).
   - If it was the process's only running job, it is blamed as today.

   A poison job is still caught: on a quiet server it is often the only running job, and when it runs beside
   others, a separate safety cap stops it (`claim_expiries` reaches `max-claim-expiries`, default 6, counting
   every expiry). Needs one column, `pipeline_jobs.blamed_expiries` (expand-only changelog; owner's OK for the
   schema change). `max-attempts` then applies to blamed expiries.
3. **A planned stop releases its own claims.** On a graceful stop (`server.shutdown=graceful`, task 0275), after the
   workers stop, `StageJobWorkers.stop` and `ExportJobWorkers.stop` put the process's own RUNNING jobs that never
   finished back to READY at once, without counting (`last_detail = RELEASED_AT_STOP`, fenced by `claim_token`).
   Patches and restarts with a drain then never use up a try, and other servers don't wait 2 minutes.

## Recommendation

Options 2 and 3. Option 1 alone moves the number but not the problem.

Tests (for whichever is chosen):
- Postgres: two jobs of one process released together are not blamed; one job alone is blamed; the safety cap
  stops a job that is never blamed; a release at stop puts back only the process's own jobs, with the current
  token.
- Unit: the case stops with LV-PRC-008 only through a blamed or capped job.
- Proof: 0301's R2 again on Lambda or the laptop. The pass bar from `0301-plan.md` must hold, with no LV-PRC-008.

Not changed: a job that fails with an LV code is routed by its code, as today.
