# Report 0218: the Python reading service, contract and skeleton

Date: 2026-12-04
Branch: `feature/0218-reading-service`, from `next` `9afdc301`. **Not for `next` until the round 8 PR is cut** (task).
Task: `queue/0218-task.md` (round 9, owner 4 Dec 20:03-20:11).
- Plan check: QUEUE-A 20:21, approved by the design chat at 20:34.
- Changed by the owner at 20:40 (design chat 20:42 and 21:19): the reading switch is **internal, not a customer choice**. There is no Business Admin control and no column; it is one platform setting read and logged at start-up, which the owner-run and benchmark tools set per run.
  - The first build on this branch (`be29af5e`: a Business Admin "Reading" select, `tenant_redaction_policies.reading_engine`, migration 105, a dictionary row) was reworked to that.
  - The branch no longer changes the database, the frontend, the admin API or the compliance report.
- (c) and (d) stand: the burn check and the final check always read standard; a standard-library skeleton.

Outcome: **DONE** on the branch (full `clean verify` passed, below). Not merged: it waits for the round 8 PR.

## What was built
1. **Contract** (`docs/architecture/READING-SERVICE-CONTRACT.md`, contract 1).
   - `GET /v1/health` and `POST /v1/read?mode=page|sparse&language=&psm=`, with the PNG as the body.
   - The answer gives words with Tesseract's numbering (block, paragraph, line, word), a pixel box and confidence 0-100.
   - Errors give a code only (400, 404, 411, 413, 500, 503 `BUSY` / `ENGINE_NOT_READY`, 504).
   - Timeouts: connect 2 s; an answer waits at most the OCR timeout.
   - **Fallback:** any answer that is not a whole contract-1 reading means that page is read the standard way. It is logged `READING_FALLBACK page= reason=` plus a debug-trace line, never skipped silently.
2. **Switch and Java adapter.**
   - **Setting:** `securedoc.reading.engine` = STANDARD | PYTHON (env `SECUREDOC_READING_ENGINE`, default STANDARD), with `securedoc.reading.python.url` and `connect-timeout-ms`.
   - **Start-up:** the setting is read once and logged, `READING_ENGINE engine= service=` (`ApplicationServiceConfig.readingEngine`). PYTHON with no URL warns `service=NOT_CONFIGURED`. Any other name stops the start.
   - **Per step:** the staged worker puts the platform's reading on the thread for the Text, Find and Vision steps (`ReadingScope`), and standard for the rest.
   - **Adapter:** under PYTHON, `TesseractOcrAdapter` gets each image's words from the service (`ReadingServiceClient`) as Tesseract TSV word rows. The page is then built by the same `parseTsv`. Straightening, the quarter turn, the sparse join and the page confidence are Java's on both paths.
   - **Safety net:** the burn's reading and the final check's re-read run under `ReadingScope.standard`.
3. **Python skeleton** (`reading-service/reading_service.py`).
   - Standard library only (`http.server`); binds 127.0.0.1:8765.
   - The `tesseract-passthrough` engine sends the image to Tesseract on standard input, so nothing goes to disk. `--max-reads` limits pages read at once (default 4).
   - It logs method, path and status only. An unexpected failure logs its type only.
4. **Install notes** (`docs/install/READING-SERVICE.md`): Windows, Python 3.12, start at boot with Task Scheduler as for Ollama, set `SECUREDOC_READING_ENGINE` and the URL, check the start-up line.
5. **owner-run `--reading python`** (`--reading-url`, default `http://127.0.0.1:8765`):
   - the round's app runs with `SECUREDOC_READING_ENGINE=PYTHON`;
   - the round stops if the service does not answer `/v1/health`;
   - the scorecard header names the reading.

Maps:
- `01-detection/04-ocr-vision.md` (0218 bullet);
- `03-pipeline.md` (the reading on the thread);
- `14-build-ci-tools.md` (the service; owner-run `--reading`).

No other product's name or behaviour in code. No schema change, no new dependency (Java: JDK `HttpClient` and the Jackson already used; Python: standard library), no frontend change.

## Proof
- **Python:** `cd reading-service; python -m unittest -v` gives **12 passed**:
  - contract tests on a fake engine (health; read; sparse is psm 11; 400, 413, 404; engine failures answer a code and log no page text; `BUSY` when the slots are full);
  - TSV word rows;
  - the pass-through reading a real page from stdin equals Tesseract reading the same file.
- **Java, targeted, after the rework:**
  - `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='Task0218*,TesseractOcrAdapterCleanupTest,TesseractOcrAdapterSpatialReadingOrderTest,SearchableRedactedPagesTest,FinalCheck0165Test,SearchableRedactedPagesPolicyPostgresTest,SensitiveDataPolicyAuditDetailTest,PolicySaveWithoutChangeTest'` gives BUILD SUCCESS, 47 run, 0 failed.
  - 4 skipped: the PostgreSQL class without a database. That class is back to `next`'s version.
  - `Task0218ReadingServiceTest` (11): contract-1 answers become TSV rows; every other answer is a reason (`HTTP_503_BUSY`, `HTTP_500`, `BAD_ANSWER`, `OTHER_CONTRACT`, `OTHER_IMAGE_SIZE`, `NOT_CONFIGURED`, `CONNECT_FAILED`, `TIMEOUT`); a tab or line break in a word can't break its row.
  - The adapter under PYTHON builds the same page as from the same rows; under STANDARD the service is never asked; fallback is logged; sparse readings come from the service too, and a failed sparse reading makes the page standard as a whole.
  - The burn and the final check's re-read read STANDARD inside a PYTHON step.
  - `Task0218ReadingScopeTest` (4): per-step reading, the setting's two names, the scope.
  - `Task0218ReadingSettingTest` (3): the start-up log line; PYTHON without a URL warns; a third name throws.
- **Red without the safety net** (first build, same code): with the two `ReadingScope.standard` wraps removed (then restored), 2 of 11 fail: `theBurnReadsStandardInsideAPythonStep` (seen `[PYTHON]`) and `theFinalChecksReReadIsStandardInsideAPythonStep`.
- **Word for word (opt-in, first build; the adapter and client are unchanged by the rework):**
  - Command: service on port 18765 with `--max-reads 1`, then `RUN_READING_SERVICE_TESTS=true LEXAVAULT_READING_URL=http://127.0.0.1:18765 mvn ... -Dtest=ReadingServiceComparisonTest`.
  - Result: `READING_COMPARISON pages=25 readings=50 different=0 standardMs=36629 serviceMs=35355`, with no `READING_FALLBACK`. Every repository `test-data` page, page and sparse readings, has identical text, word boxes, word confidences and page confidence.
  - Time: about the same both ways.
- **owner-run:** `node --check test-tools/owner-run/owner-run.mjs`: OK.
- **Maps:** `python -I docs/architecture/maps/check-refs.py .` gives 0 broken.
- **Full build** (on `eb261f23`, contains `next` `9afdc301`): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0218v-pg`, removed after) gives **BUILD SUCCESS**.
  - Counts: domain 176, application 871, scan bridge 149, infrastructure 365 / 2 skipped, API 1262 / 9 skipped, 0 failed.
  - The ninth API skip is the opt-in `ReadingServiceComparisonTest`.
- **Pre-merge** (5 Dec 05:09, on `b960f1cc`, contains `next` `513fe66e`, PR #79's head): the same command with my own throwaway PostgreSQL (`lv-a-0218-pg`, removed after) gives **BUILD SUCCESS**.
  - Counts: domain 176, application 885, scan bridge 149, infrastructure 365 / 2 skipped, API 1262 / 9 skipped, 0 failed.
  - `python -I docs/architecture/maps/check-refs.py .`: 0 broken.

## Follow-up (5 Dec, design chat 07:46): a page over the limit waits
- **What went wrong:** in B's first `--quick --reading python` (`preview/round9`), 45 of the first 210 pages fell back to the standard reading (`READING_FALLBACK ... HTTP_503_BUSY`). The service answered BUSY at once above `--max-reads` (default 4), while the app reads many pages at once (one Text worker per core minus one, plus Find and Vision). Safe, since no page went unread, but the run mixed the two readings.
- **Change:** a page over the limit now waits for a free slot for up to `--wait-seconds` (`READING_WAIT_SECONDS`, default 30, under the app's 60 s OCR timeout). It is answered BUSY only when that wait runs out. `--max-reads` now bounds the CPU, never what is read.
- **Docs:** install doc, contract (the 503 row), map 14. Service only; no Java change.
- **Tests:** `python -m unittest` in `reading-service`: 13 pass. The old busy test is split in two: a page over the limit waits and is read; a page whose wait runs out is 503 BUSY and never read. Red check: with the immediate refusal back, the waiting test fails.

## Not done here (by design)
- No engine other than pass-through (task 0219 picks it).
- The service is not in an install bundle yet. The install note says it comes from the repository.
- The Python tests are not in CI yet.
