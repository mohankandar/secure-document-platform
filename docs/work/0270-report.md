# Report 0270: Python reader only (cases wait when the reading service is down)

Date: 2026-12-07
Branch: `feature/0270-python-reader-only`, from `next` `1a03eca6`. Not merged (the owner merges).
Asked by: owner 6 Dec 23:43 (approving A's 23:21 list of where the standard reading is used): the reading fallback goes; when Python is down, cases wait and resume by themselves; the IT mail stays; the app restarts the service (bounded, logged, internal only); Standard stays in code behind `securedoc.reading.standard-fallback`, default off; the burn check, the final check, orientation, the check line and health are unchanged.

## What changed
- **No standard reading instead.** With the switch off (the default), a page the Python reading does not read is **not** read the standard way.
  - The OCR adapter throws `READING_SERVICE_UNAVAILABLE` (OCR, never retried page by page, LV-PRC-005) and logs `READING_NOT_READ page= reason= cause= reading=NONE`. Nothing of the page is logged.
  - The same holds when the Python reading is set up with no address.
- **The case waits** (`ReadingOutage`, the same pattern as the AI-server outage 0116 and the storage outage 0142).
  - The step asks the service's own check (the one IT monitoring uses).
  - **Down:** the outage starts (`READING_OUTAGE_STARTED`). The step's work is not kept. Its job waits as `WAITING_FOR_READING` without using a try. No TEXT, FIND, VISION or REDACT job is taken for any case (REDACT re-reads with Find's reading, 0228).
  - Every 15 s the workers' sweep asks again. When the service answers, the outage ends (`READING_OUTAGE_ENDED durationSeconds=`) and the cases go on by themselves.
  - **Up:** one page was not read (a timeout, an answer cut short). That is the document's own failure: its tries, then an incident, as an AI failure is.
- **Automatic restart (internal only).** While the service is down, the app starts it again: at most 3 tries per outage, at least 60 s apart, counted again after it was back.
  - Only when its address is on this machine and the program is set (`securedoc.reading.python.restart.*`).
  - No window: on Windows, `pythonw.exe` is used when it stands beside `python.exe`.
  - The process number goes to the same files the start script writes, so the stop script stops it.
  - Logged `READING_SERVICE_RESTART try= of= result=STARTED|FAILED`, then `READING_SERVICE_RESTART_GIVEN_UP`. No path or argument is logged.
- **Vision's page words** pass a reading outage on instead of carrying on without them.
- **Start:**
  - `READING_OUTAGE_SETTING standardFallback= probeSeconds= restart=` once.
  - STARTUP_SETTINGS ends with `readingStandardFallback=on|off`.
  - PYTHON with no address and the fallback off stops the start (fail closed).
  - The start-up DOWN banner and the client's `READING_SERVICE_DOWN` line no longer say pages are read the standard way.
- **Unchanged:** the burn's check and the final check read standard (the independent second reader). If the final check's "other reading" (Python) fails, it decides on the standard words, as before. Orientation, the check line and health are unchanged.
- **Switch `securedoc.reading.standard-fallback`** (internal, support only): default **false**. True restores the old behaviour exactly (`READING_FALLBACK`; nothing waits). Tested in both positions.
- **The start script** (`Start-LexaVault-Local.ps1`; owner's yes in session A, 7 Dec about 01:00, after the session's safety check had refused my first edit):
  - It hands the app the same reading-service program, folder, arguments, log and process-number files it uses itself (`Get-ReadingRestart`, passed as `SECUREDOC_READING_PYTHON_RESTART_*`), only for the Python reading at an address on this machine.
  - Its messages now say cases wait, not that pages are read the standard way.
  - PowerShell parse check: 0 errors.
  - The maps' line references to the script after the new function were moved by the same diff (maps 09 and 14). A few of map 14's short references were already off before this change (`:375` for `SECUREDOC_LOG_DIR` pointed at a closing brace). They moved with the rest; they are not fixed here.
- **No schema change; no new dependency.**

## Tests
| Test | What it shows |
|---|---|
| `Task0270PythonReaderOnlyTest` (API module, 5) | **Fallback off:** a page the service doesn't read fails as `READING_SERVICE_UNAVAILABLE`, not retried, page number kept, the command not run, `READING_NOT_READ` logged and no `READING_FALLBACK`. No service set up: the same. **Fallback on:** read the standard way, as before. The burn's and final check's standard reading is unchanged, and the service is never asked. Spring's constructor reads the switch with default false. **Red on the old behaviour:** 5 run, 2 failed. |
| `ReadingOutageTest` (application, 5) | Only this failure is the outage's kind. Service up: nothing waits. Down: starts, restart asked, probed at most once per interval, asked again while down, ends when back. A restart that throws never stops the wait. |
| `Task0270ReadingServiceRestartTest` (infrastructure, 4) | At most 3 tries, at least 60 s apart, again after it was back. pid and marker files written. Never for another machine or without a program. A failed start uses a try and throws nothing. pythonw beside python. |
| `Task0270ReadingOutageSettingTest` (API, 6) | Default off, cases wait, start-up line. On: nothing waits. Standard: nothing waits. PYTHON with no address stops the start (with the fallback it starts). The restart settings are named on the line. The start script's `SECUREDOC_READING_PYTHON_RESTART_*` names reach the dashed settings (`log-file`, `pid-file`, `marker-file`). |
| `OperationsLogLinesTest.task0270_…` (API, 1) | `readingStandardFallback=off` by default, `on` when set. |
| `StagedPipelinePostgresTest.task0270_…` (API, 2, Postgres) | **Down:** the job waits (`WAITING_FOR_READING`), no try used, nothing failed, the case never stopped, no incident, no TEXT/FIND/VISION/REDACT job taken, restart asked at the start and at each probe; back: it goes on by itself to PROCESSED. **Up:** a page not read is not a wait. |

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`):
  - `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=ReadingOutageTest,Task0270*,OperationsLogLinesTest,Task0218Reading*,Task0263*,AiServerOutageTest,StorageOutage*`: the first run stopped at a compile error in my new Postgres test (a missing import); fixed.
  - `TESTS=Task0270*,OperationsLogLinesTest,Task0218Reading*,Task0263*,StagedPipelinePostgresTest`: all green, 0 failed. The Postgres test was skipped (no database set).
  - `TESTS=StagedPipelinePostgresTest` against a **throwaway** container (`postgres:16-alpine`, its own name and port, a random password never shown; removed afterwards): **30 run, 0 failed**, the 2 new ones included.
  - Old behaviour (the adapter's new `throw` disabled), `TESTS=Task0270PythonReaderOnlyTest`: 5 run, **2 failed**; restored afterwards.
- After the script change, `TESTS=Task0270*,ReadingOutageTest`: 20 run, 0 failed.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0270`: 7177 references, 0 broken.
- **Full backend build** (`cd backend; mvn -o -B -Pdev-build clean verify`; `verify`, not install, because the sessions share `~/.m2`):
  - **First run:** 1 failed. `LvErrorCodeFrontendFileTest`: the frontend's generated code list lacked the new `READING_SERVICE_UNAVAILABLE` → LV-PRC-005.
  - **Fix:** written again with `mvn -o -B -q -Pdev-build -pl securedoc-application -am test -Dtest=LvErrorCodeFrontendFileTest -Dlv.codes.write=true` (one line added to `frontend/securedoc-ui/src/studio/lvErrorCodes.generated.ts`). `lvCodes.test.ts`: 6 passed.
  - **Second run:** BUILD SUCCESS. Domain 193, application 1093, scan bridge 149, infrastructure 403 (107 database tests skipped), API 1300 (173 skipped), **0 failed**.
- **Proof round with an outage:** see below.

**Found by the proof round, fixed (7 Dec 03:30):**
- **What happened:** in the "off" position the outage was found, a case waited, the app started the service again, and the outage ended after 15 s, all as planned. In the 2 s after it ended, 8 pages were refused as `SERVICE_DOWN`, and each was recorded as a failure (LV-PRC-005, an incident each) instead of waiting. Their jobs were tried again and went through: the round's 60 cases all finished (v6d + v6e: leaks 0/0, over-redaction 0/0, Review 2 of 60, 1924 s; `test-tools/owner-run/results/benchmark-20261207-084845.md`). Each used a try and left an incident that should not be there.
- **Cause:** the reading service's client (0263) asks the service's health at most once per 30 s while it holds it down. The outage's own check found the service back first. Those pages were then refused by the client while the check said the service worked, so the failure was taken as the document's own.
- **No leak:** nothing went out; the cases stopped.
- **Fix:** with the standard fallback off, the client asks the service's health at every page while it holds it down (`TesseractOcrAdapter.recheck`). Cases wait during an outage, so few pages ask. With the fallback on, it is 30 s as before (0263).
- **Tests:** `Task0263ReadingServiceDownTest.task0270_*` (2): with no fallback, a service that is back is used at the very next page; the recheck is 0263's only with the fallback.
- **Command:** `MODS=securedoc-infrastructure TESTS='Task0263*,Task0270*,ReadingRetry0245Test,TesseractOcrAdapter*'`: 15 run, **0 failed**.
- **Maps:** the adapter's references moved by 7 lines (remapped with a line diff from the file before the fix, 51 references); check-refs 7177, 0 broken.
- **Full build with the fix:** `cd backend; mvn -o -B -Pdev-build clean verify`: BUILD SUCCESS. Domain 193, application 1093, scan bridge 149, infrastructure 405 (107 skipped), API 1300 (173 skipped), **0 failed**.
- **The "off" position again with the fix:** see the table below.

**Proof round with an outage** (`queue/docs/check-0270-outage.sh`, folder `queue/docs/check-0270-outage-20261207-0313`; v6d + v6e, Python reading, `--fresh-db`, the reading service on 8785 stopped 7 min into each run; jar from the working tree before the fix above):
| Position | Leaks (before / as proposed) | Over-redaction | To Review | Time | What the log shows |
|---|---|---|---|---|---|
| **off** (product default: cases wait) | 0 / 0 | 0 / 0 | 2 of 60 | 1924 s | `READING_OUTAGE_STARTED`, 1 job `WAITING_FOR_READING`, `READING_SERVICE_RESTART try=1 result=STARTED` (the app started the service), `READING_OUTAGE_ENDED` after 15 s; then the 8 false failures above (retried, all 60 cases finished). Report `test-tools/owner-run/results/benchmark-20261207-084845.md`. |
| **on** (`securedoc.reading.standard-fallback=true`, support only) | **1 / 1** | 0 / 0 | 8 of 60 | 1684 s | No wait: `READING_SERVICE_DOWN`, **177 pages `READING_FALLBACK`** (read the standard way) while the service was down (stopped 03:55, started again by the script 03:59), `READING_SERVICE_BACK`. Report `benchmark-20261207-092533.md`. |
| **off again, with the fix** (`queue/docs/check-0270-offrerun-20261207-0440`) | 0 / 0 | 0 / 0 | 3 of 60 | 1892 s | One page refused (`CONNECT_FAILED`), `READING_OUTAGE_STARTED`, 1 job waited, the app started the service (`try=1 of=3 result=STARTED`), `READING_OUTAGE_ENDED` after 15 s. **0 pages refused as `SERVICE_DOWN`, 0 LV-PRC-005 incidents** (8 and 8 before the fix); all 60 cases finished. Report `benchmark-20261207-102004.md`. |
- **The leak in "on":** v6e, a passport file, page 1, DATE_OF_BIRTH, no finding at its place. The same file had none in "off". The 177 pages read the standard way during the outage are the likely cause. The log does not tie a fallback page to its file, so this is likely, not shown. It is the reason the product default is off (owner 6 Dec 23:43, "Python reader only"): with the fallback, an outage costs Review (8 of 60) and can leak. The switch stays support-only.
- **Restart, "off" position:** `READING_SERVICE_RESTART` started the service in about 15 s. In "on" the app does not restart it (`restart=off`), as designed; the script restarted it.

**Maps:**
- `03-pipeline.md` ("Reading service outage → wait and resume");
- `01-detection/04-ocr-vision.md` (the 0270 bullet);
- `14-build-ci-tools.md` (the start script's 0270 part; its line references moved);
- `09-platform-setup.md` (line reference moved).

**Install guide:** `docs/install/READING-SERVICE.md` section 7.

**No REGISTER entry:** this is a new rule, not a defect.

No other product's name or behaviour in code.

## The standard fallback removed (owner 7 Dec 07:13, design chat 07:15)
The "on" position of the proof round leaked once, so the support switch is gone: an outage always waits.

**What changed:**
- **Removed:** `securedoc.reading.standard-fallback` and its code path. In the Python reading, a page the service does not read fails as `READING_SERVICE_UNAVAILABLE` (`READING_NOT_READ … reading=NONE`) and is never read the standard way. Spring's adapter constructor is the two-argument one again, with no switch.
- **Fail closed:** `securedoc.reading.standard-fallback=true` stops the start, with a message to remove it, whatever the reading. A setting that no longer does anything is never taken silently.
- **The client** always asks the service's health at every page while it is down (`RECHECK_WHILE_DOWN`, the earlier fix, now with no other position).
- **Logs:** `READING_OUTAGE_SETTING` and STARTUP_SETTINGS no longer name the switch. The startup line is `next`'s again.
- **Unchanged:** the standard reading stays only as the burn's and the final check's second reader, the orientation check and the health check. `ReadingScope.fellBack` stays for the 0263 tally, now never counted by the adapter.

**Tests changed on purpose:**
- `Task0218ReadingServiceTest`: three tests expected a page the service did not read to be read the standard way. They now expect `READING_SERVICE_UNAVAILABLE` and `READING_NOT_READ`.
- `Task0270PythonReaderOnlyTest`: the "fallback on" test is gone; the others use the only adapter. New: no constructor takes a fallback switch, and health is asked at every page while down.
- `Task0270ReadingOutageSettingTest`: new, the removed setting stops the start for both readings. The no-address test has no fallback exception left.
- `Task0263ReadingServiceDownTest`: the recheck-by-switch test is gone.
- `OperationsLogLinesTest`: the line no longer names the switch.

**Commands:**
- `MODS=securedoc-api TESTS='Task0270*,Task0263*,Task0218*,Task0245*,ReadingRetry*,*Reading*,*Ocr*,Tesseract*,OperationsLogLinesTest,ReadingOutageTest,StagedProcessing*'`: first run 2 failed (the two 0218 fallback tests, above); after the change 60 run, **0 failed** (5 skipped).
- Full build: `cd backend; mvn -o -B -Pdev-build clean verify`: BUILD SUCCESS. Domain 193, application 1093, scan bridge 149, infrastructure 404 (107 skipped), API 1299 (173 skipped), **0 failed**. One test fewer in infrastructure and in the API than with the client fix: the tests of the removed recheck and fallback switches are gone (named above).

**Docs:**
- Maps `01-detection/04-ocr-vision.md` and `03-pipeline.md`; 51 references remapped; check-refs 7176, 0 broken.
- Install guide `docs/install/READING-SERVICE.md`: the start-up rule, the `READING_NOT_READ` warnings, the service-down part and section 7.
