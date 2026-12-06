# Report 0263: the reading service down (start it, say so, fail fast, recover, tell IT)

Date: 2026-12-06
Branch: `feature/0263-reading-service-up`, from `test/r10-evening` `57056166`. Not merged (the owner merges).
Asked by: the owner 18:13 (items 1 to 3) and 18:14/18:15 (items 4 to 6), through the design chat.

## Cause
- The owner's 17:12 test ran while the reading service on 8765 was not running. It had been started as a background job of B's session, and that session restarted at about 17:12.
- The app logged 120 `READING_FALLBACK reason=CONNECT_FAILED cause=ConnectException` (17:39 to 17:40). Every page of the run was read the standard way.
- Each page waited for a refused connect, then retried it (0245's one retry), then fell back. Nothing at start-up said the service was down, and IT was not told.
- 8765 was restarted at 17:41 and, at about 18:10, started again as its own window-less process that does not end with any session.

## What changed
1. **The local start script starts the service** (`Start-LexaVault-Local.ps1`). With the reading `PYTHON`, the script asks `GET /v1/health` before the app starts:
   - If it answers, nothing more is done.
   - If it does not answer and its address is on this machine, the script starts it as its own window-less process. The log goes to `.run\logs\reading-service.log`, the process number to `.run\reading-service.pid`, and a marker is written. The script waits up to 2 minutes for health, then warns loudly and starts the app anyway.
   - Python and the options come from `reading-service.python` and `reading-service.args` in `lexavault-ai.properties`, or from `LEXAVAULT_READING_PYTHON` and `LEXAVAULT_READING_ARGS`.
   - `Stop-LexaVault-Local.ps1` stops the service only when the marker is there.
2. **Start-up says UP or DOWN.** `READING_SERVICE state=UP service=…`, or a starred WARN block `READING_SERVICE state=DOWN`. The app starts either way.
3. **A refused connect fails fast.** There is no retry on a refused connection; other IO failures keep 0245's one retry.
   - A refused connect or a connect timeout marks the service down once: `READING_SERVICE_DOWN reason=… recheckSeconds=30`.
   - While it is down, pages fall back at once with `SERVICE_DOWN`, with no connection and no wait.
4. **IT is told.**
   - A status check `service-reading`, never required at start, shows in Support's status (UP/DOWN).
   - When it is DOWN, the condition "Python reader down" (`system.reading-service-down`) is raised: critical, told after 2 minutes, so the outage mail goes to IT once. "Recovered" follows when the service answers again.
5. **Auto-recovery.** While the service is down, its health is asked at most once every 30 s. When it answers, the next page is read by the service again (`READING_SERVICE_BACK durationSeconds=N`).
6. **Reporting: not done.** Fallback pages per day in the daily summary and Support, and which reader read each case, need a schema change (a column or table). This waits for the owner's yes (asked in QUEUE-B, 18:1x).

Safety unchanged: a page that falls back is still read, checked and redacted the standard way. The burn's reading and the final check are as before.

## Tests
- `Task0263ReadingServiceDownTest` (infrastructure, 5), against a fake service on a plain socket with a clock the test moves:
  - the service is not running at start: down after one refused connect, then no more connections and no health asked before the recheck;
  - it comes back: not asked 1 s before the recheck, then health is asked once and the page is read by the service, with no health asked per page afterwards;
  - it stops mid-run: down at the first refused page, then `SERVICE_DOWN`;
  - a health answer with another contract keeps it down, asked once per recheck;
  - a refused connection is not retried.
- `Task0263ReadingServiceCheckTest` (API, 3): working on 200 with contract 1 (also with a trailing slash); not running gives `MON_HTTP_UNREACHABLE` and is never required at start; 503, contract 2 or not JSON gives `MON_HTTP_UNEXPECTED_ANSWER`.
- `OwnCheckNoticesTest.aReadingServiceDownIsToldAfterTwoMinutesAndEndsWithRecovered` (API).
- Not run red on the old code: the client's new constructor (clock and recheck) does not exist there, so the down tests do not compile against it.
- The start and stop scripts: parsed by PowerShell's parser, 0 errors. The start path itself is not run here, because 8765 must stay up for the owner's 22:00 test.

## Commands run
- Targeted, `mvn -B -q -o -Pdev-build -pl <module> -am -Dtest=... -Dsurefire.failIfNoSpecifiedTests=false test`: `Task0263ReadingServiceDownTest` 5, `ReadingRetry0245Test` 3, the 0236 tests 4; `Task0263ReadingServiceCheckTest` 3, `OwnCheckNoticesTest` 2, `MailAndSecrets*` 10, `MonitoringChecks*` 7, `Task0218*` 11: 0 failed.
- Full: `cd backend; mvn -B -q -o -Pdev-build clean install` (`MAVEN_OPTS=-XX:ActiveProcessorCount=6`): BUILD SUCCESS. Domain 193, application 1075, scan bridge 149, infrastructure 398 (107 DB skipped), API 1282 (168 DB skipped), 0 failed (infrastructure +5 and API +4 against the evening proof's 393 and 1278).
- Scripts: PowerShell's parser on `Start-LexaVault-Local.ps1` and `Stop-LexaVault-Local.ps1`: 0 errors (the first try found `$Url:` in a string, fixed to `${Url}`).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Frontend: not changed, not run.

## Maps
`01-detection/04-ocr-vision.md` (0263), `11-operations.md` (0263, dependency checks), `14-build-ci-tools.md` (Flow 2, 0263), `REGISTER.md` LV-319, install doc `docs/install/READING-SERVICE.md` (sections 3, 4 and 6). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
