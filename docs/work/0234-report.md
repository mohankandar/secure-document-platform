# Report 0234: clean-up batch

Date: 2026-12-05
Branch: `feature/0234-cleanup` from `next` `27dd2e7d`. Worktree `lv-c-base`. Not merged (design chat 22:25 and 22:33: code and keep tonight).
Source: design chat 22:33. Docs and scripts only; no product code.

## Change
- **(b) Ubuntu dev scripts deleted** (owner yes, 30 Nov 12:14 in QUEUE-C): `Start-LexaVault-Local.sh`, `Stop-LexaVault-Local.sh`, `scripts/lexavault-rolling-runner.py`, `scripts/Initialize-LexaVault-LocalDatabase.sh`. Nothing called them except each other. Kept: `Build-LexaVault-All.sh` (CI) and the install `.sh` wrappers.
  - References fixed: `README.md` (AI settings), `install/demo/README.md`, `scripts/README.md`.
  - Maps: 14 (rows removed, suspects #2 and #11 marked, line counts), 09 (F2 now points at the PowerShell start and `LexaVaultTools.ps1` lines), 10, 11. CLEANUP CL-101 **removed in 0234**. REGISTER LV-175 **MOOT** (script deleted); counts low OPEN 111 → 110, MOOT 9 → 10.
- **(a) Old Ollama docs updated** to the one connector and `lexavault-ai.properties`:
  - `docs/operations/LOCAL_AI_SETUP.md`: rewritten. The old text said `provider: ollama` and named models; the code now refuses any provider other than the connector (`ApplicationServiceConfig`, "Unsupported securedoc.ai provider").
  - `docs/operations/AI_PROVIDER_CONFIGURATION.md`: the Ollama profile, Ollama pool, Ollama tuning and "select another Ollama model" sections replaced by "The one connector" and "AI server pool" (`/v1/models` check, not `/api/tags`). Tenant profile examples name no provider or model.
  - `docs/operations/LOCAL_RUN.md`, `PROCESSING_LOGS.md`: no model names; the log example says `provider=openai-compatible model=<text model>`.
  - `docs/testing/AI_PERFORMANCE_BENCHMARK.md`: procedure updated (models from the properties file, current defaults); the Requirement 5 decision is headed "historical, before task 0139". `PRODUCTION_AI_INFERENCE_TIER_LOCAL_TEST.md`: `Start-Mock-Ollama-Node.ps1` → `Start-Mock-AiServer.ps1`.
  - The verification records (`*KIRO*`, `FINAL_V1_RELEASE_READINESS.md`, `V1_ACCEPTANCE.md`, `PRODUCTION_AI_INFERENCE_TIER_LOCAL_TEST.md`) keep their text and carry a one-line "historical record" note under the title.
  - The local start still starts `ollama serve` as the local development AI server, and `OLLAMA_CONTEXT_LENGTH` / `OLLAMA_KEEP_ALIVE` are its own settings; the docs say so.
- **(c) CL-132 (`review_tasks` dictionary comment): not done, listed.** The line in `docs/data/DATA-DICTIONARY.md` comes from the table's remarks in changelog 005. Changing it needs a new remarks changeSet, i.e. a migration (`COMMENT ON TABLE`), which is "ask first". Proposed for a later task: changelog 107 with one `setTableRemarks` for `review_tasks`, then the dictionary script.

## Left for later
- `docs/product/INTEGRATIONS.md` still names an old model (not in `docs/operations` or `docs/testing`; map 14 lists it).

## Tests
- `python docs/architecture/maps/check-refs.py .`: **0 broken** (7032 references).
- `bash scripts/ci/check-product-names.sh`: clean (2251 files).
- `git grep` for the four script names outside `docs/work`: only the "deleted in 0234" records in maps 14, CLEANUP and REGISTER.
- No build or unit test: no code changed. No AI server, no slot (design chat 22:25).

No other product's name or behaviour in code.
