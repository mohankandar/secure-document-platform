# 0301: restart proof, first Lambda run (finding F2 of 0299)

Plan: `docs/work/0301-plan.md`. B ran it on Lambda on 2026-12-10 with `next` `e44dea55`'s jar (dev-build), the kit at
`50bfee6a`, 10 mig1 cases (94 documents), the stand-in AI, `--keep` and a fresh database for each run. The files are
in `C:\dev\lexavault\lambda-results\run-0301\out\`.

## Result

| Run | Stops asked | Stops made | Delivered / Review / stopped | Unaccounted | Doubles | Claims that ran out |
|---|---|---|---|---|---|---|
| R0 control | none | none | 0 / 83 / 11 | 0 | 0 | 0 |
| R1 | TEXT, FIND, REDACT, EXPORT | TEXT, FIND only (REDACT had finished, and nothing reaches EXPORT with the stand-in AI) | 0 / 83 / 11 | 0 | 0 | 8 (TEXT 1, FIND 3, REDACT 4), all DONE after 1 |
| R2 | 3 on one REDACT job | 3 on `eef7bf1b`, **24 s apart** | 0 / 83 / 11 | 0 | 0 | 11 (FIND 7, REDACT 4), all DONE after 1 |
| R3 | PICKUP | 1 (a drop in `_processing`) | 0 / 83 / 11 | 0 | 0 | 0 |

The pass bar, checked against R0:
- Unaccounted 0 and doubles 0 in every run (including `jobDoubles`).
- Every case settled within 7 minutes.
- No LV-PRC-008.
- Buckets equal to R0's in every run.

The 11 stopped documents are the same case's LV-RED-005 in every run, R0 included. That is F7, not a restart effect.

**Restarts lost nothing and doubled nothing**: at a stage (TEXT, FIND), during a stage (REDACT), and at pickup.

## F2 not shown yet: a fault in the kit, now fixed

R2 was meant to make the same REDACT job's claim run out three times (LV-PRC-008 expected). The three stops came
24 s apart, and the job ended DONE with `claimExpiries=1`. The cause is in the kit, not the product.

After a hard stop the job still reads RUNNING, under the stopped process's claim, until that claim runs out (about
2 minutes). So "wait until it is RUNNING again" returned at once, and stops 2 and 3 hit the restarted app before
the job had been claimed again.

The fix is on `feature/0301-restart-proof`:
- before each further stop, `--same-job` now waits for a **new claim**: `claim_token` up and status RUNNING
  (`isClaimedAgain`, with a test);
- `restarted-jobs.txt` starts each line with the job id (B's request).

| Command | Result |
|---|---|
| `node --test test-tools/night-kit/*.test.mjs` | 30/30 |
| `git add -N . && python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

## R2 again with the fixed kit: F2 shown (B, 05:40)

- Three stops, each after a new claim of REDACT job `cf77ad3b` (10:31:32, 10:33:35, 10:35:36Z).
- At the three stops, 4, 7 and 6 stage jobs were running.
- `cf77ad3b` ended **NEEDS_IT, attempts 3, claim expiries 3, LV-PRC-008**, and its case (6 documents) stopped:
  delivered 0, Review 77, stopped 17 (R0's 11 + 6).
- Unaccounted 0, doubles 0, reconciled.
- Two bystander jobs ended DONE with 2 of their 3 tries used by restarts alone.
- Files: `C:\dev\lexavault\lambda-results\run-0301\out\r0301-r2b*`.

**F2 is confirmed: three restarts stop an innocent case.** The fix design, with this evidence, is in
`docs/work/0301-f2-design.md`. Recommended: a job is blamed only when its claim runs out alone. When the server
goes down, nothing is blamed; a separate cap stops a poison job. No schema change.

**Not tested yet:** a stop during EXPORT. The stand-in AI sends every case to Review, so nothing is exported. That
needs a set that delivers (as proposed, or a Review approval step).

No other product's name or behaviour in code.
