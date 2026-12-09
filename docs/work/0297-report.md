# 0297: a busy reading service makes the document wait, not fail

Date: 2026-12-09. Queue C. Requirement R11. Asked by the design chat 2026-12-09 01:10 after B's ts1w round: 3 documents failed with LV-PRC-005 (reading service `CONNECT_TIMEOUT` at 00:38 and 00:45) while A's trial loaded every CPU core. Nothing leaked, but an overnight bulk migration must not lose documents to a short timeout under load.

Outcome: **design (this section); code follows.**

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
4. **Re-running the failures in the morning (question).** Today a stopped case is retried one at a time (`POST /technical-exceptions/{packageId}/retry`, capability TECHNICAL_RETRY). With the clear code from (2), the morning report can count "stopped: text reader too busy" apart. A one-click "retry every case stopped with LV-PRC-012 since …" would be new (a Support screen action and an endpoint). **Design chat: build it in 0297, or is the per-case retry plus the count enough for now?** Until the answer, 0297 builds (1) to (3) and the count.

## Tests (planned)

- Application: a step that fails as not read while the service answers waits 5 times with the delays, no try used, detail counts up; the 6th failure fails as LV-PRC-012; the service down in between hands over to the outage; switch off → fails at once as LV-PRC-005 (today).
- Postgres (`StagedPipelinePostgresTest`, throwaway database): a timed-out page (the reading client made to time out) → the job waits and the case goes on by itself when the reading answers again.
- The error-code guide, registry and the frontend's generated code list for LV-PRC-012.

## Product names

No other product's name or behaviour in code.
