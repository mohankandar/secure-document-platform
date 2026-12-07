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
   - A refused connect whose health check is refused too marks the service down once: `READING_SERVICE_DOWN reason=CONNECT_REFUSED recheckSeconds=30`. A connect timeout does not (fix of 19:27, below).
   - While it is down, pages fall back at once with `SERVICE_DOWN`, with no connection and no wait.
4. **IT is told.**
   - A status check `service-reading`, never required at start, shows in Support's status (UP/DOWN).
   - When it is DOWN, the condition "Python reader down" (`system.reading-service-down`) is raised: critical, told after 2 minutes, so the outage mail goes to IT once. "Recovered" follows when the service answers again.
5. **Auto-recovery.** While the service is down, its health is asked at most once every 30 s. When it answers, the next page is read by the service again (`READING_SERVICE_BACK durationSeconds=N`).
6. **Reporting, internal only (part 2; owner 18:43 yes to the schema change, 18:46: internal only).**
   - Each Text, Find and Vision step counts its page readings: by the service, the standard way by the setting, or fallen back. A standard re-read nested in a Python step (the safety net) is not counted. The step logs `DOCUMENT_READING ... reading=PYTHON|STANDARD|MIXED pythonPages= standardPages= fallbackPages=`.
   - Migration 107: `documents.reading` (PYTHON, STANDARD or MIXED across the document's steps; empty before 0263), `documents.reading_fallback_pages`, and the table `reading_fallback_days` (per entity and UTC day). Readings and counts only. The data dictionary is regenerated.
   - Recording runs in its own transaction and never fails the step; a failure logs `DOCUMENT_READING_NOT_RECORDED`.
   - **No customer screen shows it** (owner 18:46): not the case, not Technical details, not the summary. Support > Status shows only the outage in plain words: "The reading service is not answering. Documents kept being processed, checked and redacted; nothing is waiting." and "Restart the LexaVault reading service. Contact support if it keeps happening." The condition mail links there.
   - Our scorecards: owner-run's scorecard line adds "documents read: python N, mixed M, standard K" from the `DOCUMENT_READING` lines (`test-tools/owner-run/reading-fallbacks.mjs`; tool tests 75 pass).
   - Not done: the counts in the diagnostic bundle. Platform-core's bundle has no section for extra facts; adding one is a platform-core change (a generic section, no LexaVault name). Until then they are in the logs and the database.

Safety unchanged: a page that falls back is still read, checked and redacted the standard way. The burn's reading and the final check are as before.

## Fix from the proof run (19:27)
- B's 0263 fallback run (v6d, python, B's service 8775) showed under load two `CONNECT_TIMEOUT`s on a running service. Each marked it down for 30 s and sent **23 more pages** the standard way (`SERVICE_DOWN`) before the service was stopped on purpose. Owner item 3 asks only that a **refused** connection fail fast; marking down on a timeout was B's addition, and it was wrong.
- Now a connect timeout falls back only that page, and the next page asks again.
- A refused page connection marks the service down only when its health is refused too. A busy service's full connection queue can refuse one connection while it runs.
- Test `Task0263ReadingServiceDownTest.aConnectThatTimesOutDoesNotMarkTheServiceDown`: red on the code before the fix (`-Dtest=Task0263ReadingServiceDownTest`: 6 run, 1 failed), green after. The "refused, but health answers" case has no test: a refused page connection with an answering health cannot be made reliably on one machine.

## Tests
- `Task0263ReadingServiceDownTest` (infrastructure, 5), against a fake service on a plain socket with a clock the test moves:
  - the service is not running at start: down after one refused connect, then no more connections and no health asked before the recheck;
  - it comes back: not asked 1 s before the recheck, then health is asked once and the page is read by the service, with no health asked per page afterwards;
  - it stops mid-run: down at the first refused page, then `SERVICE_DOWN`;
  - a health answer with another contract keeps it down, asked once per recheck;
  - a refused connection is not retried.
- `Task0263ReadingServiceCheckTest` (API, 3): working on 200 with contract 1 (also with a trailing slash); not running gives `MON_HTTP_UNREACHABLE` and is never required at start; 503, contract 2 or not JSON gives `MON_HTTP_UNEXPECTED_ANSWER`.
- `OwnCheckNoticesTest.aReadingServiceDownIsToldAfterTwoMinutesAndEndsWithRecovered` (API).
- Part 2:
  - `Task0263ReadingTallyTest` (application, 4): a Python step counts service reads and fallbacks (MIXED, PYTHON, every page fell back = STANDARD); a standard re-read nested in a Python step is not counted; a standard step counts its reads; outside a step nothing is counted, and a failed step still gives its tally and puts the thread's reading back.
  - `DocumentReadingPostgresTest` (API, 3, on a throwaway PostgreSQL made by the schema step): a document's reading across its steps (PYTHON, MIXED, STANDARD, an empty tally changes nothing); the day count per entity and UTC day; the new columns and table hold readings and counts only.
  - `Task0263ReadingServiceCheckTest.supportShowsItInPlainBusinessWordsWithoutEngineOrCounts`: the cause and what to do as the owner worded them, with no engine name, page or fallback in them; nothing shown while working.
- Not run red on the old code: the client's new constructor (clock and recheck) does not exist there, so the down tests do not compile against it.
- The start and stop scripts: parsed by PowerShell's parser, 0 errors. The start path itself is not run here, because 8765 must stay up for the owner's 22:00 test.

## Commands run
- Targeted, `mvn -B -q -o -Pdev-build -pl <module> -am -Dtest=... -Dsurefire.failIfNoSpecifiedTests=false test`: `Task0263ReadingServiceDownTest` 5, `ReadingRetry0245Test` 3, the 0236 tests 4; `Task0263ReadingServiceCheckTest` 3, `OwnCheckNoticesTest` 2, `MailAndSecrets*` 10, `MonitoringChecks*` 7, `Task0218*` 11: 0 failed.
- Full: `cd backend; mvn -B -q -o -Pdev-build clean install` (`MAVEN_OPTS=-XX:ActiveProcessorCount=6`): BUILD SUCCESS. Domain 193, application 1075, scan bridge 149, infrastructure 398 (107 DB skipped), API 1282 (168 DB skipped), 0 failed (infrastructure +5 and API +4 against the evening proof's 393 and 1278).
- Scripts: PowerShell's parser on `Start-LexaVault-Local.ps1` and `Stop-LexaVault-Local.ps1`: 0 errors (the first try found `$Url:` in a string, fixed to `${Url}`).
- Part 2, targeted (`-pl securedoc-api -am`, `Task0263*,Task0218*,ReadingRetry0245*,OwnCheckNotices*,MonitoringChecks*`): Task0263ReadingTally 4, Task0263ReadingServiceDown 5, Task0263ReadingServiceCheck 4, Task0218 18, ReadingRetry0245 3, OwnCheckNotices 2, MonitoringChecks 7: 0 failed.
- Part 2, PostgreSQL: a throwaway container `lv-b-0263-pg` (postgres:16-alpine, port 18263, random password never printed; removed afterwards), `LEXAVAULT_TEST_PG_URL` set:
  - `DocumentReadingPostgres` 3, `LabelSpellingCountsPostgres` 3, `SchemaStepPostgres` 9, `FreshDatabaseStartPostgres` 6, `ExistingDatabaseStartPostgres` 5, `StagedPipelinePostgres` 28: 0 failed.
  - `DataDictionaryPostgres` failed first, as it should (the committed dictionary was 125 tables, the live schema 126); after `scripts/Update-LexaVault-DataDictionary.ps1` it passed, and `-Check` says up to date.
- Part 2, full: `cd backend; mvn -B -q -o -Pdev-build clean install` (`MAVEN_OPTS=-XX:ActiveProcessorCount=4`): BUILD SUCCESS. Domain 193, application 1079, scan bridge 149, infrastructure 398 (107 DB skipped), API 1286 (171 DB skipped; the 3 new PostgreSQL tests skip without `LEXAVAULT_TEST_PG_URL` and ran above), 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Frontend: not changed, not run.

## Maps
`01-detection/04-ocr-vision.md` (0263), `11-operations.md` (0263, dependency checks), `14-build-ci-tools.md` (Flow 2, 0263), `12-database.md` (reading_fallback_days), `REGISTER.md` LV-320, install doc `docs/install/READING-SERVICE.md` (sections 3, 4 and 6). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
