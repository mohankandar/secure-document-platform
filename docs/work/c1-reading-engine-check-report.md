# C1: the reading service runs the proven engine (R4, R6)

Date: 2026-12-11. Queue C. Design chat 11 Dec 19:48 ("C1: yes, after the round-15 reproves"), from C's 0332 reading (Q9). No task number given yet.

## Why

Every proof ran the reading service with `--engine doctr` (the owner's `reading-service.args=--engine doctr --max-reads 16`). The install kit never named an engine: `one-machine.example.json` gave `"--max-reads 2"`, and so did INSTALL.md step 6. The service's default is `tesseract-passthrough`. A customer installed from the kit would therefore have read with an engine no proof ran, and LexaVault could not tell.

## What changed

- **Setting `securedoc.reading.python.engine`** (ours, never a customer's; default `doctr`; `ReadingServiceProperties`). It is named on the start line as `readingServiceEngine`.
- **Every page answer is checked** (`ReadingServiceClient.expectEngine`, set by `TesseractOcrAdapter`). The engine the service names must be the setting, or the setting followed by `+` and its helpers (`doctr+tesseract-sparse` is `doctr`; `sameEngine`). Another engine means the page is not read (`READING_NOT_READ reason=OTHER_ENGINE`). With the Python reading only (0270), the case then waits; nothing is read another way. A blank setting is refused.
- **The reading service check** (IT monitoring and the outage wait) counts a service with another engine as down (`MON_HTTP_UNEXPECTED_ANSWER`, expected "engine doctr").
- **At start** (`ApplicationServiceConfig.readingServiceEngine`): a service that already answers with another engine stops the start, with the fix in the message (`--engine doctr`). A service not answering yet does not stop it, because the app starts the service itself and every page is checked anyway. Logged once: `READING_SERVICE_ENGINE expected= answered=`.
- **Kit:**
  - `Install-LexaVaultOneMachine.ps1` (`reader.arguments`) and `Install-LexaVaultService.ps1` (`-ReaderArguments`) refuse options without `--engine doctr`.
  - The example now gives `--engine doctr --max-reads 2`.
  - `Start-LexaVault-Local.ps1` adds `--engine doctr` when `reading-service.args` names no engine.
  - The installed machine's check (`Test-LexaVaultOneMachine.ps1`) reports `OTHER_ENGINE`.
- **Docs:** READING-SERVICE.md (a section after "Two engines"), INSTALL.md step 6, READING-SERVICE-CONTRACT.md, maps 01-detection/04-ocr-vision (C1) and 11-operations (C1).

The Python service is unchanged: it already names its engine in its health answer and in every reading.

## Tests

- New `TaskC1ReadingEngineCheckTest` (7): the default is doctr; the same-engine rule (exact, with helpers, a longer name, case, blank); a page from another engine is not read; a page from the expected engine is read; a blank setting is refused; the check counts another engine as down (and does not check without a setting); the start stops only when the service is up with another engine.
- `OperationsLogLinesTest.theSettingsLineNamesTheTechniqueSwitches`: `readingServiceEngine` in both positions.
- Existing reading tests now name their stub engine. This is a test change, stated as the rules require: their stub service answers `engine: "stub"` (`Task0218ReadingServiceTest`), which the new default `doctr` refuses. The two opt-in comparisons set the engine they need: `ReadingServiceComparisonTest` `tesseract-passthrough`, and `ReadingEngineValueComparisonTest` `LEXAVAULT_READING_ENGINE` (default doctr).
- `Test-LexaVault-OneMachine.ps1` and `Test-LexaVault-WindowsService.ps1`: one new refusal each (no `--engine doctr`); the service dry run now passes `--engine doctr`.

## Checks run

| Command | Result |
|---|---|
| `cd backend; mvn -o -B -fae -T2 -Pdev-build verify` (Postgres tests on the throwaway `lexavault-0307-pg`) | **BUILD SUCCESS**: domain 238, scan bridge 149, application 1297, infrastructure 554 (5 skipped), API 1615 (10 skipped), 0 failures |
| `python docs/architecture/maps/check-refs.py .` | 7480 references, 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |
| `scripts\testing\Test-LexaVault-OneMachine.ps1`, `Test-LexaVault-WindowsService.ps1` (dry runs, made-up files) | **not run**: C's permission check refused `powershell.exe -ExecutionPolicy Bypass` (11 Dec 20:23). Run them before merge (B's assembly or the owner's OK). |

## Before merge: who is affected

- **Any reading service started without `--engine doctr` stops being used** once this is in. A page waits, and the start stops if the service is already up. The owner's install has `--engine doctr`. Sessions' runs use his 8765 service. The Lambda box's service was started by B's setup script: please check it names doctr (its health answer: `engine` starting with `doctr`).
- No schema change, no new dependency.

No other product's name or behaviour in code.

## C2: the reading service's Java side in one package (design chat 11 Dec 19:48, move only)

- `ReadingServiceClient`, `ReadingServiceProperties` and `ReadingServiceRestart` moved from `infrastructure/ocr` to `infrastructure/ocr/readingservice` (0332 section 3.1), with their own tests: `ReadingRetry0245Test`, `Task0236SafeMessageTest`, `Task0263ReadingServiceDownTest`, `Task0270ReadingServiceRestartTest`.
- Behaviour unchanged. Made public because the OCR adapter and its tests sit in the package above: the client's full constructor, `ReadingServiceClient.TSV_HEADER` and `TesseractOcrAdapter.RECHECK_WHILE_DOWN`. Imports updated in 10 files; map 01-detection/04-ocr-vision (C2) and the map paths (04-ocr-vision, 03-pipeline) updated.
- Full verify `mvn -o -B -fae -T2 -Pdev-build verify` (throwaway `lexavault-0307-pg`): **BUILD SUCCESS**, the same counts as C1 (domain 238, scan bridge 149, application 1297, infrastructure 554 (5 skipped), API 1615 (10 skipped), 0 failures). The four moved tests run in the new package (3, 3, 7, 4). Maps 0 broken; product names clean.

## Reproved on `next` `30a6178a` (12 Dec, round 15 merged)

Merge `44973277`, clean. Full verify -T2 (`lexavault-0307-pg`): domain 238, scan bridge 149, application 1343, infrastructure 566 (6 skipped), API 1646 (11 skipped), **BUILD SUCCESS, 0 failures**. Maps 0 broken, names clean.
