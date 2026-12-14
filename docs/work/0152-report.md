# Report 0152: meaningful logs, and a log file by default

Date: 2026-12-01
Branch: `feature/0152-logs-and-log-file`, taken from the 0151 branch (it adds lines beside 0150's failure line and edits `PROCESSING_LOGS.md`, which 0150 changed). It is merged into `next` after 0150 and 0151.
Outcome: **DONE**. The run of `Start-LexaVault-Local.ps1` itself was done after the merge into `next`, with the owner's yes (see Proof).

## Plan check (QUEUE-A.md)
The places were confirmed:
- `Start-LexaVault-Local.ps1`: Json, DEBUG and `-EnableRollingFileLog` off by default, and the config pick;
- `logback-json-rolling.xml`: folder and limits;
- `WatchedFolderScheduler`: the scan line;
- `.gitignore`: `.run/` is ignored.

The design chat approved the plan at 03:20 and decided four things:
- the file log goes into INSTALL.md's settings block;
- the `.sh` start is handled as below;
- there is no v6 log copy, so the noisy lines were found from the code;
- step 8 against `localhost:5432` waits for the owner.

## What changed
1. **A log file by default (local start).**
   - `Start-LexaVault-Local.ps1` (and `start-local.cmd`, which forwards to it) writes a rolling file into `<repo>\.run\logs` by default (`SECUREDOC_LOG_DIR`). `-NoFileLog` turns it off.
   - `-EnableRollingFileLog` is still accepted and changes nothing, so old commands work. With `-NoFileLog` it is refused as a contradiction.
   - The readable format gets a file too (new `logback-local-rolling.xml`, `securedoc-platform.log`). The JSON format writes `securedoc-platform.json`.
   - Both start summaries print the file's path.
2. **Limits.** Rotated daily and at 50 MB, 7 days kept, 1 GB in all (`logback-json-rolling.xml` and `logback-local-rolling.xml`). The `SECUREDOC_LOG_*` settings still change them.
3. **INFO by default.** The start script's `-LogLevel` and `application-local.yml`'s app level default to INFO. DEBUG stays available.
4. **Installs.** `docs/install/INSTALL.md`'s settings block now has the file log as a standard setting (`SECUREDOC_LOGGING_CONFIG=classpath:logback-json-rolling.xml`, `SECUREDOC_LOG_DIR`), with a paragraph on the defaults and how to read the log.

   **Said plainly, for the owner to overrule:** `application.yml`'s built-in default is unchanged (console only), so that test runs which start the app write no files into the module folders. **An install that sets nothing has no file log**: the two settings must be in its settings, as INSTALL.md shows.
5. **Less noise.**
   - `WATCHED_FOLDER_SCAN_COMPLETED` is INFO only when a scan accepted, rejected or skipped a file, or saw something new. A file waiting for its trigger is found again on every 10-second scan, and that repeat is now DEBUG; this was the line repeated 199 times. A scan a person asks for is always INFO.
   - `SCAN_BRIDGE_ACCEPTANCE_PENDING` is INFO when a wait begins, DEBUG for each later check of the same wait.
   - The other timer lines already log only when they did something: retention, finished jobs, unrecorded files, delivery leftovers, external intake, empty cases, polling.
   - **No copy of the 1 Dec v6 log exists**, so this was counted from the code (design chat 03:20). B's round log was not in the repo to count from.
6. **New lines**, codes, counts, ids and times only:
   - `STARTUP_SETTINGS`, once when the app is ready: AI host (never the path, user or key), text and vision model names, reasoning effort, parallelism, requests at once, page batch, work folder, the log file (read from the logging set-up itself) and the log level.
   - `PIPELINE_STATUS`, every 2 minutes, only while there is work:
     - per stage (TEXT, FIND, VISION, REDACT, EXPORT) the jobs waiting and running, for every entity (new `countOpenByStage` query);
     - AI requests in flight on this server;
     - the average AI answer time over the last 2 minutes, text and vision apart.
   - `AI_REQUEST` (DEBUG) per request: time, tokens in and out, finish reason or `TIMEOUT`/`HTTP_503`.
   - `AI_REQUEST_SLOW` (WARN): a request more than 3 times the running average of its kind (the last 50 answers, after 5).

     These two come from the new `AiRequestLog`, called by the text connector and the vision adapter.
   - `CASE_FINISHED`, when a job's run moves a case out of processing. It gives:
     - the case id and outcome (`EXPORTED`, `REVIEW`, `APPROVAL`, `STOPPED`, `CLOSED`);
     - documents and pages;
     - per stage, waiting and working time;
     - for Review, the reasons as codes (`FINAL_CHECK:<kind>`, `SECOND_CHECK:<kind>`, `PAGE_CHECK:<why>`, `<placement reason>:<kind>`, `VISION_SCORE:<kind>`, `LOW_CONFIDENCE:<kind>`, `FIELD_CHECK`);
     - for Stopped, the LV code and reference.

     The hook first sat in the case gate. The real-app run (below) showed that a step can move the case itself (REDACT completing it), so the status is now compared before and after the whole run.
7. **Limits of `CASE_FINISHED`, said plainly:**
   - The per-stage times are measured in memory on the server that ran the steps, because a job row keeps no start time and a new column would be a schema change. A case whose steps ran on several servers shows each server's part, or `time=not-on-this-server`.
   - A case stopped outside a job's run (lost claims) or moved by a reviewer writes no line.
   - `APPROVAL` and `CLOSED` are outcomes beyond the three the task named, for the final-approval and cancelled cases.
8. **`Start-LexaVault-Local.sh` is not changed:** map 14 lists it as OUT OF DATE (no users since Ubuntu was retired), so it was left as it is, as the design chat said. It already writes a rolling file (25 MB, 14 days, 1 GB).
9. **Docs:**
   - `docs/operations/PROCESSING_LOGS.md`: "Reading the log" (where the file is, the lines, how to answer "stuck or slow?");
   - `docs/structured-json-logging.md`;
   - both training guides' logging lines.
10. **Maps:**
    - `14-build-ci-tools` (Flow 2, logging; the start script's line references moved and were mapped again);
    - `11-operations` (F2b);
    - `03-pipeline` (`CASE_FINISHED`).

    REGISTER **LV-249** FIXED.

## Tests
- `OperationsLogLinesTest` (4): an idle server writes no status line; the status line's shape; the settings line names the host but never a user, path, query or key; hosts and words.
- `AiRequestLogTest` (5): the DEBUG line; the WARN line at more than 3 times the average, vision apart; failed requests don't count; the window forgets old answers; in flight never below 0.
- `CaseFinishedLineTest` (4): outcome only when leaving processing; Review reasons from every kind of waiting finding (a placement reason that is not a code becomes `PERSON`); the line's shape; odd codes and references are not printed; timings are taken once and bounded.
- `WatchedFolderQuietScanTest` (4): empty is quiet; the same waiting file is said once; accepted, rejected or skipped is always said; a manual scan is always said.
- `OperationalContinuityPostgresTest.aCaseLeavingProcessingWritesOneCaseFinishedLine`: a REVIEW case (`reasons=LOW_CONFIDENCE:SSN`) and a STOPPED case (`code=LV-SYS-017`), one line each, no file name.
- `AiOnlySsnSavedPostgresTest` now also captures every line the product writes at DEBUG during a real detection run with a stub AI. `AI_REQUEST` is there, and no line holds the SSN, the page text or the file name.

## Proof
- Whole backend with a throwaway PostgreSQL (`lv-a-0150-pg`), `cd backend; mvn -o -Pdev-build clean verify`.
  - **First run:** domain 144, application 518, scan bridge 145, infrastructure 282 (2 skipped): 0 failed. API 1151: **1 failure**, `ProtectionRulesTest.everyScheduledTaskIsGatedButTheSignsOfLife` ("a new scheduled task is gated by default; decide here", 13 expected, 14 found). The new `PIPELINE_STATUS` timer is gated like the work it reports on; the test's count was changed to 14, with the reason in a comment. **Changed test, said plainly.**
  - **After that:** `mvn -o -Pdev-build verify -pl securedoc-api`: API 1151 (8 skipped), **0 failed**, BUILD SUCCESS. The other modules were unchanged since their passing run.
- No frontend file changed in 0152.
- **Step 8, on the throwaway PostgreSQL, the app as the start script runs it** (the built jar, local profile, the start script's backend settings with `-AiOff`, the file log on in `.run\logs`, INFO). The database was set up with the real `scripts\Initialize-LexaVault-LocalDatabase.ps1 -DbUrl … -DbUser …` (schema, setup, demo step). Results:
  - `.run\logs\securedoc-platform.json` exists, and `STARTUP_SETTINGS` names it.
  - An idle 75 seconds (scans every 10 seconds) wrote **1 line**: a one-off storage check state change. **No scan line.**
  - One case through the watched folder (the v6 sample `typed-1-ts-purchase.pdf`, made-up data, a made-up contract number) wrote `CASE_FINISHED case=… outcome=REVIEW documents=1 pages=2 time=TEXT:wait=801ms/work=1003ms,FIND:wait=33ms/work=512ms,REDACT:wait=508ms/work=2058ms reasons=FIELD_CHECK`. The reason is right: the made-up contract number is not in the document.
  - The whole 119-line file holds neither case's contract or member number, nor the file name.
  - Not seen in this run: `PIPELINE_STATUS`. The case finished in about 5 seconds, within the first 2-minute interval, and an idle server writes none. Its shape is covered by `OperationsLogLinesTest`.

  The first run showed the hook missing an exported case (fixed in item 6). The app was stopped; port 18150 is free.
- **Step 8 with the start script itself** (owner's yes, 1 Dec, run after the merge, on `next` at `f837a77f`): `.\Start-LexaVault-Local.ps1 -ScannerMode SIMULATOR -AiOff` against `localhost:5432` (`securedoc-postgres`), one upload through the watched folder, then `.\Stop-LexaVault-Local.ps1`.
  - The start ran one migration on the owner's database: 101 (0150's `detector_version` widening). Nothing else changed in the schema.
  - The summary printed `Log file: <repo>\.run\logs\securedoc-platform.json`; `STARTUP_SETTINGS` names the same file and `logLevel=INFO`.
  - An idle 75 seconds wrote **0 lines** (no scan line).
  - The upload (the same made-up sample, a new made-up contract number) wrote one scan line, the gate line and `CASE_FINISHED case=… outcome=REVIEW documents=1 pages=2 time=TEXT:wait=721ms/work=1199ms,FIND:wait=785ms/work=587ms,REDACT:wait=576ms/work=2460ms reasons=FIELD_CHECK`.
  - The whole 57-line file holds neither the contract number, the member number nor the file name. Its 4 WARN lines are the standing local-development notices (dialect setting, unkeyed erase log, plain files, database user too powerful).
  - The stop script stopped the bridge, the frontend and the backend; ports 8080, 5173 and 10090 are free. The case stays in the owner's database (Review).
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.

## Not in this task
- A job start time in the database (it would make the per-stage times exact across servers; a schema change).
- The design chat's B-log count.

No other product's name or behaviour in code.
