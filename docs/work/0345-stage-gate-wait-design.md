# 0345: no case waits silently at a stage gate (design note)

Task from the design chat (12 Dec 18:01). Cause: in A's 0336 proof, both clerk workers died. `bulkTurn` ran before
its `try`, and a NullPointerException killed the threads. A CLERK job then stayed READY and was never claimed, and
nothing told anyone. A has fixed that cause on the 0336 branch. This task is the general guard: whatever the cause,
IT is told when a stage has work that nobody takes.

This note is for the design chat to approve before building. Nothing is built yet.

## 1. What counts as "not taking work"

A stage S is **not taking work** when all of these hold:

1. At least one job of S is **READY** and claimable now. Two kinds of job are left out:
   - a Bulk job outside its window, using the same rule as the claim (`BULK_ALLOWED`);
   - for the export stages, a job whose destination is not open, using the same rule as the claim's
     destination check.
2. The oldest such job has been READY for at least **N(S) minutes**. "READY since" is the job's `updated_at`, which
   every change to READY sets.
3. **No job of S is RUNNING**, on any server.

Point 3 is what keeps a long queue from raising a false alarm. A busy stage always has jobs RUNNING, and a waiting
job there is "too much work" (LV-SYS-004 and the capacity screen), not "nobody is working".

The check is not made while the stage is paused on purpose, because those states already have their own code and
banner:
- the work gate is shut (erase replay, LV-SYS-013/014);
- this server waits on an AI outage (FIND, VISION, CLERK, REDACT) or a storage outage (every staged stage).

Jobs in WAITING_RETRY, PAUSED, WAITING_FOR_NETWORK, WAITING_FOR_YOU or NEEDS_IT are never counted: each already
says why it waits.

**Second, faster sign, on this server only.** A stage's pool may have fewer live worker threads than its set
number. That is the 0336 fault exactly. `ElasticWorkers` gets an `alive()` count: threads with an index below the
number that are still alive. When `alive < number`, the check says so at once, without waiting N minutes.

## 2. The code

**New: LV-SYS-018, "Work waiting, nobody taking it".**
- Description: "A processing stage has had work waiting for some minutes and no server is working on it. Cases
  wait at that stage. The log and Support › Status name the stage."
- Kind SYSTEM, who acts IT Admin, no HTTP status.
- What to do:
  1. Look in Support › Status, or for the `STAGE_NOT_TAKING_WORK` log line, for the stage and its live workers.
  2. If a server shows fewer live workers than set, restart that server: its waiting cases go on by themselves.
  3. If no server runs that stage, start one, or set its workers above 0.
  4. Report the log line to LexaVault support.
- Support tells: "Processing of this case is waiting on a step that isn't running. IT has been told."

Adding it follows the usual path: `docs/work/lv-error-codes.md`, `LvErrorCode`, the generated frontend list and
`lvCodes.test.ts` (179 → 180), and the guide text.

## 3. Where IT sees it

**(a) Log, on every server.**
- `STAGE_NOT_TAKING_WORK stage=CLERK waiting=1 oldestWaitMinutes=12 running=0 workersHere=0/2 lvCode=LV-SYS-018`,
  WARN, when the condition starts. It is written again every 10 minutes while the condition lasts, so a log
  watcher never misses it.
- `STAGE_TAKING_WORK_AGAIN stage=CLERK waitedMinutes=14`, INFO, when the condition ends.
- The line holds counts, a stage name and minutes only: no case id. IT finds the cases through Support, as for
  other waits.

**(b) Support › Status, one new check: `stage-work`, "Processing stages".**
- It is a `DependencyCheck`, like `EraseLogCheck`, so it shows on Support › Status with its code and what to do,
  and comes from the same per-minute check.
- DOWN, with LV-SYS-018: some stage is not taking work, or this server has a dead worker.
- WORKING: otherwise.
- Its details hold, per stage, the live and set workers on this server (`TEXT=2/2 FIND=4/4 ... CLERK=0/2`) and, when
  down, `stage`, `waiting` and `oldestWaitMinutes`.
- This is where "the stage's worker count shows in the health check" lands.
- Frontend: one name in `statusRules.checkName` ("Processing stages"). The details line is shown under the name
  when the check is not WORKING.

**(c) Notification.** A new event `STAGE_NOT_TAKING_WORK`, raised from `StoredNotices.ownChecks` when `stage-work`
is DOWN, like `ERASE_LOG_STOP`. IT gets one alert, repeats and a Recovered message through the platform's
conditions, and only for entities whose e-mail is on. This adds an event type to `LexaVaultEvents` and its message
text.

**Not proposed: one Support incident per waiting case.** The cause is a server, not the case. N waiting cases would
make N incidents for one fault, and each would have to close itself again when the job is claimed. The case is not
FAILED, and incidents are made for stopped cases. If you want the case panel to say "IT has been told", (b) and (c)
give IT the stage, and the case shows its stage as today. A per-case incident can follow later if the owner wants
one.

## 4. Default N, and the settings

| Stage | Default N | Why |
|---|---|---|
| TEXT, FIND, VISION, CLERK, REDACT | 10 min | A worker polls every few seconds. With nothing RUNNING, a due job waiting 10 minutes is not normal. The time covers a server restart: a claim lease of 120 s, plus the 30 s storage settle, plus the start. |
| EXPORT, SPLIT_EXPORT, SPLIT_STORE_EXPORT | 15 min | Exports wait in order per destination, and a destination's own short waits pass through READY. |

- Settings: `securedoc.processing.stage-gate.not-taken-minutes` (all stages, default as above), and
  `securedoc.processing.stage-gate.not-taken-minutes.<stage>` to set one stage. IT setting only, not a Business
  Admin setting.
- A value of 0 or less is refused at start with LV-SYS-005: fail closed, never "off".
- The check runs every minute, on its own timer. It does not run on the workers' timer, so dead workers cannot stop
  it.
- Both values go in `STARTUP_SETTINGS` (`stageGateMinutes=10/15`).

## 5. Stages covered

The rule is written per `PipelineStage`, over every value, so CLERK is covered the day A's 0336 adds it, with no
change here. Until 0336 merges, `next` has TEXT, FIND, VISION, REDACT and the three export stages; the tests cover
those. A then adds one CLERK case to the test in 0336, or C adds it after the merge, whichever lands second.

## 6. Build plan and tests

**Code:**
- Repository: `JdbcPipelineJobRepository.waitingUnclaimed(now)`. Per stage it returns the claimable READY count,
  the oldest READY-since and the RUNNING count, in one query that reuses the claim's own Bulk and destination
  fragments.
- `ElasticWorkers.alive()`. `StageJobWorkers` and `ExportJobWorkers` expose `workersByStage()` (set and live).
- `api/processing/StageWorkCheck` (the DependencyCheck), its timer and the two log lines.
- LV-SYS-018 everywhere a code lives; the event and its text; one frontend name.
- Maps: 03-pipeline (a new IN USE item "No silent stage gate"), 11-operations (the code and the check), 13b
  (Support › Status name).

**Tests:**
- Postgres (throwaway database): a READY job past N with nothing RUNNING makes the check DOWN with LV-SYS-018 and
  the WARN line. The same with one job RUNNING stays WORKING. A Bulk job outside its window and a WAITING_RETRY job
  are not counted. A job claimed afterwards brings the INFO line and WORKING.
- Unit:
  - `alive < number` makes the check DOWN at once. The test kills a worker with a turn that throws an `Error`.
  - The setting is refused at 0.
  - The line holds counts and names only.
  - Defaults per stage.
- Frontend: the check name. `test:standalone`, including `test:tablet`, because the frontend is touched.

**Maven timing:** full verify with `-T2` (about 25 min). It runs between A's proof rounds, at times agreed with A in
MERGE-SLOT.

## 7. Decisions asked of you

1. The rule in section 1: "no job RUNNING" as the guard against a busy queue, plus the dead-worker sign. Do you
   agree?
2. LV-SYS-018 as written, or another area or title?
3. Where it shows: the log, Support › Status and a notification (a, b, c), with no per-case incident.
4. N: 10 minutes for the processing stages and 15 for the exports, with IT settings and no "off".
