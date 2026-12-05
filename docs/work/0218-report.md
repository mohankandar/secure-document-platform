# Report 0218: the Python reading service, contract and skeleton

Date: 2026-12-04
Branch: `feature/0218-reading-service`, from `next` `9afdc301`. **Not for `next` until the round 8 PR is cut** (task).
Task: `queue/0218-task.md` (round 9, owner 4 Dec 20:03-20:11). Plan check: QUEUE-A 20:21, approved by the design chat at 20:34:
- (a) the schema column, yes;
- (b) one Business Admin choice, in the existing control style;
- (c) the burn check and the final check always read standard, "agreed and required";
- (d) a standard-library skeleton.

Outcome: **DONE** on the branch.
- Still to run before any merge: the full `clean verify`, the browser suites (`test:tablet`, `test:a11y`) and the data dictionary script. They are held back while B's benchmark runs (no heavy CPU). The script was also refused by this session's permission check; see Proof.

## What was built
1. **Contract** (`docs/architecture/READING-SERVICE-CONTRACT.md`, contract 1).
   - `GET /v1/health` and `POST /v1/read?mode=page|sparse&language=&psm=`, with the PNG as the body.
   - The answer gives words with Tesseract's numbering (block, paragraph, line, word), a pixel box and confidence 0-100.
   - Errors give a code only (400, 404, 411, 413, 500, 503 `BUSY` / `ENGINE_NOT_READY`, 504).
   - Timeouts: connect 2 s; an answer waits at most the OCR timeout.
   - **Fallback:** any answer that is not a whole contract-1 reading means that page is read the standard way. It is logged `READING_FALLBACK page= reason=` plus a debug-trace line, never skipped silently.
2. **Switch and Java adapter.**
   - **Setting:** `tenant_redaction_policies.reading_engine` STANDARD | PYTHON, default STANDARD (migration 105, with a CHECK and remarks). It travels through domain, persistence, admin service (audit key only when not STANDARD), API, compliance history ("Reading: Standard → Python") and one Business Admin **Reading** select.
   - **Per step:** the staged worker puts the entity's choice on the thread for the Text, Find and Vision steps (`ReadingScope`), and standard for the rest.
   - **Adapter:** under PYTHON, `TesseractOcrAdapter` gets each image's words from the service (`ReadingServiceClient`) as Tesseract TSV word rows. The page is then built by the same `parseTsv`. Straightening, the quarter turn, the sparse join and the page confidence are Java's on both paths.
   - **Safety net:** the burn's reading and the final check's re-read run under `ReadingScope.standard`.
   - **Settings:** `securedoc.reading.python.url` (blank = none) and `connect-timeout-ms`.
3. **Python skeleton** (`reading-service/reading_service.py`).
   - Standard library only (`http.server`); binds 127.0.0.1:8765.
   - The `tesseract-passthrough` engine sends the image to Tesseract on standard input, so nothing goes to disk. `--max-reads` limits pages read at once (default 4).
   - It logs method, path and status only. An unexpected failure logs its type only.
4. **Install notes** (`docs/install/READING-SERVICE.md`): Windows, Python 3.12, start at boot with Task Scheduler as for Ollama, tell LexaVault the URL, turn it on per entity, check it.

Maps:
- `01-detection/04-ocr-vision.md` (0218 bullet);
- `03-pipeline.md` (the reading on the thread);
- `08-casefields-admin.md` (setting row);
- `12-database.md` (column);
- `14-build-ci-tools.md` (the service).

Data dictionary: one row added (see Proof). No other product's name or behaviour in code. No new dependency (Java: JDK `HttpClient` and the Jackson already used; Python: standard library).

## Proof
- **Python:** `cd reading-service; python -m unittest -v` gives **12 passed**:
  - contract tests on a fake engine (health; read; sparse is psm 11; 400, 413, 404; engine failures answer a code and log no page text; `BUSY` when the slots are full);
  - TSV word rows;
  - the pass-through reading a real page from stdin equals Tesseract reading the same file.
- **Java, targeted:**
  - `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='Task0218*,TesseractOcrAdapterCleanupTest,TesseractOcrAdapterSpatialReadingOrderTest,SearchableRedactedPagesTest,FinalCheck0165Test'` gives BUILD SUCCESS, 48 tests, 0 failed.
  - `Task0218ReadingServiceTest` (11): contract-1 answers become TSV rows; every other answer is a reason (`HTTP_503_BUSY`, `HTTP_500`, `BAD_ANSWER`, `OTHER_CONTRACT`, `OTHER_IMAGE_SIZE`, `NOT_CONFIGURED`, `CONNECT_FAILED`, `TIMEOUT`); a tab or line break in a word can't break its row.
  - The adapter under PYTHON builds the same page as from the same rows; under STANDARD the service is never asked; fallback is logged; sparse readings come from the service too, and a failed sparse reading makes the page standard as a whole.
  - The burn and the final check's re-read read STANDARD inside a PYTHON step.
  - `Task0218ReadingSettingTest` (4), `Task0218ReadingScopeTest` (4).
- **Red without the safety net:** with the two `ReadingScope.standard` wraps removed (then restored), 2 of 11 fail: `theBurnReadsStandardInsideAPythonStep` (seen `[PYTHON]`) and `theFinalChecksReReadIsStandardInsideAPythonStep`.
- **PostgreSQL:** throwaway container `lv-a-0218-pg` (removed after; password from a scratch file, never printed). `SearchableRedactedPagesPolicyPostgresTest` gives 5 passed, including the new `theReadingIsSavedAndReadBack_standardByDefault_andNothingElseIsStored`. Migration 105 runs; the CHECK refuses `OTHER`.
- **Word for word (opt-in):**
  - Command: service on port 18765 with `--max-reads 1`, then `RUN_READING_SERVICE_TESTS=true LEXAVAULT_READING_URL=http://127.0.0.1:18765 mvn ... -Dtest=ReadingServiceComparisonTest`.
  - Result: `READING_COMPARISON pages=25 readings=50 different=0 standardMs=36629 serviceMs=35355`, with no `READING_FALLBACK`. Every repository `test-data` page, page and sparse readings, has identical text, word boxes, word confidences and page confidence.
  - Time: about the same both ways (HTTP adds nothing measurable).
- **Frontend:**
  - `npx tsc --noEmit` clean.
  - `test:auth` 10, `test:vocabulary` 291, `test:ui-framework` 8, `test:oidc-signin` 242: all pass.
  - `test:tablet` and `test:a11y`: **not run yet** (after B's benchmark).
- **Maps:** `python -I docs/architecture/maps/check-refs.py .` gives 0 broken.
- **Data dictionary:** `scripts\Update-LexaVault-DataDictionary.ps1` was **refused by this session's permission check** (twice), so it did not run.
  - The `reading_engine` row was added by hand in the generated format (column order, `character varying(16)`, default `'STANDARD'::character varying`, the changelog's remarks).
  - It still needs a run of the script with `-Check` (or CI's check) to confirm.

## Not done here (by design)
- No engine other than pass-through (task 0219 picks it).
- The service is not in an install bundle yet. The install note says it comes from the repository.
- The Python tests are not in CI yet.
