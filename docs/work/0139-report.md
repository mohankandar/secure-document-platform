# Report 0139: one AI connector; the product names no model

Date: 2026-11-30
Branch: `feature/0139-one-ai-connector`, from `next` at `26bf202b` (round 6, after 0138)
Outcome: **DONE on its branch**. It goes into `next` once `application-local-qwen.yml` is removed (owner step, see below).

## Plan check (in QUEUE-A.md)
The task was bigger than its file said. Ollama-only code was also in the node pool, the vision adapter, the start check, the model preloader, the health and outage checks, `ProcessingCapacity`, the start scripts, about 15 test-tools mocks and the vision benchmark tool. The plan was to drop no feature: everything moves onto the one connector. The design chat answered Q-A4 to Q-A6 at 12:15 (owner 12:14): drop the digest pin; delete the qwen profile and the old mock; the benchmark tool keeps its own server client for timing.

## What changed
1. **One connector** (`OpenAiCompatibleSensitiveContentAnalysisAdapter`), the OpenAI-compatible chat format: `POST {link}/v1/chat/completions`, for text and images.
   - It took over the earlier local adapter's logic: page batching, retries per batch, splitting a batch into pages when its answer is unusable, the compact prompt (1.4.0, the benchmarked one) and the answer schemas (now `response_format` json_schema).
   - `finish_reason: length` means the answer was cut short and cannot be used.
   - Findings record the connector as `ai` and the model name, with no digest (the format states none).
   - The old body of the OpenAI-compatible adapter (one page per request, the long prompt) is replaced.
2. **Renamed, not dropped:**
   - The node pool is now `AiServerPoolSensitiveContentAnalysisAdapter`; nodes are checked with `GET /v1/models`.
   - The vision adapter is now `VisionModelAdapter`; the image goes as an `image_url` data link.
   - The pin is now `AiServerPin`, and the start check `AiPinStartCheck`.
   - The preloader is now `AiModelWarmup` (one one-word chat request).
   - The pool configuration is now `AiServerPoolConfiguration`.
   - `OllamaModelDigests.java` is removed; it read the digest that the dropped pin used.
3. **Settings** (`securedoc.ai.*`):
   - One link (`base-url`), the text `model`, `vision.model`, and an optional `vision.base-url` (default: the AI link).
   - `api-key`, plus `structured-output`, `max-output-tokens`, `page-batch-size` and `page-batch-max-characters`.
   - **`pin-enabled`, off by default:** when on, every AI server must be local or private and must offer the named model, or the start is refused (LV-AI-006 / LV-AI-008).
   - Removed: the digests, keep-alive, think, context window and the Ollama preload settings.
   - Set at install in `lexavault-ai.properties` beside the app (`SECUREDOC_AI_SETTINGS` names another place), or with variables. IT edits the file and restarts.
4. **No AI set up:**
   - The app starts and health shows `NOT_CONFIGURED`. The model-server check and the outage wait are off (no AI is not an outage).
   - The text pages get an "AI did not read this page" item for a person (UNREAD_PAGE, `ai-page-check`, `AI_NOT_CONFIGURED`), and the rule findings stay.
   - Routed vision pages go to a person too.
5. **A bad answer:** an unusable AI answer (wrong shape, empty, cut short, after its retries and the split) now sends the pages to a person the same way (`AI_ANSWER_NOT_USABLE`). Before, it failed the document. An outage still waits.
6. **No model names:**
   - None in Java, yml, the start scripts, test-tools defaults or the benchmark tool.
   - New migration **098** clears the model name changelog 023 seeded into the retired `document_intelligence_bundles` (set to `none`; the column is NOT NULL). 023 is not edited.
   - The README has a new "AI settings" section on naming local models, including the production note on the AI server's context length and keep-alive.
7. **Start scripts:**
   - `Start-LexaVault-Local.ps1`, `.sh` and `Start-LexaVault-OIDC.ps1` read the model names from `lexavault-ai.properties` (or `-AiModel` / variables) and stop with a clear message when none is named.
   - The digest table is gone.
   - The local server they start gets `OLLAMA_CONTEXT_LENGTH=8192` and `OLLAMA_KEEP_ALIVE=30m`, so local runs behave as before.
   - The warm-up and the model check use `/v1/...`.
   - The model-specific batch rule (batch size 4 for one model) is gone; the batch size is 2 unless set.
8. **Test-tools and benchmark tool:**
   - Mocks serve `/v1/chat/completions` and `/v1/models`.
   - owner-run takes `--ai-link`, `--text-model` and `--vision-model` (else the variables, else the file); there is no built-in model.
   - vision-benchmark: `--box-scale` replaces a model-name rule.
   - New helpers: `test-tools/lib/ai-settings.mjs` and `scripts/lib/LexaVault-AiSettings.ps1`.
   - `Start-Mock-Ollama-Node.ps1` is renamed to `Start-Mock-AiServer.ps1`.
   - install-proof's step 7 still starts the previous build, so its mock also answers the old paths for that build only.
9. **Frontend:**
   - The provider display list now has only the connector and the rules-only reader.
   - The export end-to-end mock is in the new format.
   - The generated error-code file gains `AI_NOT_CONFIGURED`.

## Proof
- **Backend, whole build with tests:** throwaway PostgreSQL `lv-a-0139-pg` (postgres:16-alpine, port 15632, removed afterwards). Command: `cd backend; mvn -Pdev-build -o clean install` (shared `~/.m2`, queue A). Results: domain 139, application 483, scan bridge 144, infrastructure 267 (2 skipped), API 1087 (8 skipped), **0 failed**. The Postgres classes ran, so migration 098 was applied.
- **After that run:** the second-check fix for LV-235 (below). `SecondCheckRedactionTest` and `AiPinStartCheckTest`: 21 tests, 0 failed.
- **Frontend:** `npm ci` (the folder's `node_modules` lacked TypeScript; installed from the lockfile, no new dependency), `npm run build` passed, then `npm run test:standalone`:
  - auth 10, vocabulary 278, ui-framework 8: 0 failed;
  - oidc-signin 237 passed;
  - tablet 109 passed, **1 failed**: "Safari: on New case, choose files…" (iPad 768×1024) stopped on "waiting for navigation to finish" after a tap on a sidebar link. That is the known flaky pattern LV-231, on a screen this task does not change. Alone it passed 25 of 25 (`npx playwright test --config playwright.tablet.config.ts -g "choose files" --repeat-each=5`). Added to LV-231.
- **New tests:**
  - text and image connector against a stub server (`OpenAiCompatibleAnalysisAdapterTest`, `VisionModelAdapterTest`);
  - a bad answer, a cut-short answer and no AI set up, through the detection service: pages go to a person, the rule SSN stays, an outage still waits (`AiPagesForAPersonDetectionTest`);
  - not-configured wiring (`AiNotConfiguredWiringTest`);
  - pin option on and off (`AiPinStartCheckTest`);
  - warm-up (`AiModelWarmupTest`);
  - no AI in the second check (`SecondCheckRedactionTest.noAiSetUpSendsThePageToAPerson`).
- **Tests changed** (said here as the rules require). Each test of a renamed class moved with it (`git mv`). Changed in meaning:
  - the digest tests became pin on/off tests;
  - the request-tuning checks became the new request's shape;
  - "one page per request for the OpenAI format" is gone: the one connector batches;
  - `NoRedactedValueSavedTest.aMalformedAiAnswerHoldingTheValuesIsNotEchoedAnywhere` no longer expects a failed document: the pages now go to a person. It still checks that no value is kept anywhere.
- **Test-tools and benchmark tool:**
  - every changed `.ps1` parses and every changed `.mjs` passes `node --check`;
  - vision-benchmark `mvn -o test`: 32 tests, 0 failed;
  - `test-tools/lexavault-acceptance/Test-HelperGuards.ps1`: 216 passed;
  - the mocks were checked against their new endpoints.
  - No full end-to-end tool was run (they need Docker, Keycloak or the GPU). The real-v3 run is queue B's.
- **Root start scripts:** they parse. They were not started against a real AI server in this session.
- `bash scripts/ci/check-product-names.sh`: clean (2047 files).
- `python docs/architecture/maps/check-refs.py .` (Python 3.12, full path): 6519 references, **0 broken**.
- `git grep -i qwen`: left only in `CLAUDE.md` (owner's file), `application-local-qwen.yml` (owner step), changelog 023 (not edited), docs, and the 14 historical owner-run scorecards.

## Maps
- Every map that pointed at the changed code was updated (23 files). The main changes:
  - `01-detection` 02 to 05 and DETECTION-MAP: the connector, the vision format, and pages to a person on a bad answer or with no AI;
  - 09 (start check, warm-up, settings file, health), 11, 12 (migration 098), 13b, 14 (scripts, mock, test-tools helpers, owner-run options), 15 (vision-benchmark), 16;
  - CLEANUP and OWNER-QUESTIONS.
- Line references to the changed files were moved by the diff and checked by hand. Some ApplicationServiceConfig and SensitiveDataDetectionService references were already off before this task; those were corrected too.
- REGISTER:
  - **LV-083 and LV-084 FIXED (0139).** LV-084 notes that the qwen profile file waits for the owner step.
  - New **LV-233** (medium, TO BUILD): the installation's accuracy check before going live.
  - New **LV-234** (low, IDEA): an in-app screen for the AI settings.
  - New **LV-235** (medium, FIXED in 0139): found while updating the maps. With vision on and no vision model set up, the second check stopped the document instead of sending the page to a person. Fixed in `SecondCheck`, with a test.
  - LV-231 has a new sighting. Counts updated for these entries only. The counts table still lags rows other tasks changed earlier.
- Not updated: older docs outside the maps (`docs/operations/LOCAL_AI_SETUP.md`, `AI_PROVIDER_CONFIGURATION.md`, `LOCAL_RUN.md`, `PROCESSING_LOGS.md`, `docs/architecture/PRODUCTION_AI_INFERENCE_TIER.md`, `docs/testing/PRODUCTION_AI_INFERENCE_TIER_LOCAL_TEST.md`). They still describe the Ollama setup. Maps 14 and CLEANUP flag them. Suggested as a small docs task.

## Open
- **Owner step:** `git rm backend/securedoc-api/src/main/resources/application-local-qwen.yml`. The owner said yes at 12:14, but this session's permission check refuses deletes.
- `CLAUDE.md` still names a model in its environment list and start example (lines 81, 89). It is the owner's instruction file, so I did not change it. The start example needs `-AiModel <name>` or the settings file now.
- Follow-ups in REGISTER: the installation's accuracy check (owner: not in this task), and an in-app screen for the AI settings.
- Benchmark: queue B runs real-v3 with the local models named in `lexavault-ai.properties` (or owner-run's `--text-model` / `--vision-model`).

No other product's name or behaviour in code. The AI server's own tuning (`OLLAMA_*` variables) is set only by the local start scripts, for the local development server they start.
