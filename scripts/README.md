# Scripts

Install, development and test scripts for LexaVault. Most come as a PowerShell `.ps1` and a bash `.sh` twin.

## What is here now

- `Initialize-LexaVault-LocalDatabase` — brings a local development database up to date with the real install steps (task 0037).
- `Invoke-LexaVault-SchemaStep` — the schema step: the app's tables (Liquibase) and the platform-core Flyway runs; run it before setup.
- `Setup-LexaVault` — platform-core's setup for LexaVault: licence, customer and entities, login system, group-to-role mapping.
- `Invoke-LexaVault-FirstEntity` — activates and names the customer's first entity at a new installation (task 0075).
- `Invoke-LexaVault-IdentityMigration` — one-off copy of an existing install's login connection and group grants into platform-core identity.
- `Invoke-LexaVault-EraseReplay` — repeats the erasures made after a backup, after a restore (task 0060, `docs/install/ERASE_LOG.md`).
- `Invoke-LexaVault-DestroyCustomerKeys` — customer exit: destroys the customer's keys; cannot be undone (task 0060, `docs/install/OFFBOARDING.md`).
- `Update-LexaVault-DataDictionary` — regenerates `docs/data/DATA-DICTIONARY.md` and `RELATIONSHIPS.md` from a throwaway database (task 0118).
- `Test-LexaVault-ExportE2E.ps1` / `test-lexavault-export-e2e.sh` — the export end to end against the folder destination (task 0035).
- `Test-LexaVault-DestinationContract.sh` — checks a destination's profile and OpenAPI file with platform-core's contract kit (task 0087).
- `LexaVault-OllamaParallel.ps1` — the number of AI requests at once per AI server, shared by the start scripts (task 0049).
- `lexavault-rolling-runner.py` — runs a local development command with size-limited rolling logs.
- `ci/` — the product-name guard used by CI (`check-product-names.sh`, `product-names.txt`).
- `lib/` — shared PowerShell helpers (`LexaVaultTools.ps1`, Java language server helper).
- `package/` — `make-package.sh`: builds the install package from a finished build (task 0114).
- `testing/` — local verification fixtures and older checks (see `testing/README.md`).
- The performance, AI benchmark and release-preflight scripts below.

## Performance and release record (R1-R3, V1)

The sections below are the record of the V1 performance rounds R1-R3 and the V1 release gate. They name the tools and
the model of that time; the shipped default model is now `qwen3.5:9b` (`application.yml`).

## Production Performance R1 baseline

- `Capture-LexaVault-PerformanceEnvironment.ps1` captures machine/JVM/local AI server/GPU capability metadata only (the model from `-Model`, `SECUREDOC_AI_MODEL` or `lexavault-ai.properties`; task 0139).
- `Invoke-LexaVault-PerformanceBaseline.ps1` creates LOCAL/demo test packages through the public package API at controlled concurrency levels, waits for automatic terminal/pause states, and records client latency plus CPU/memory/GPU samples.
- `Summarize-LexaVault-PerformanceBaseline.ps1` produces per-concurrency latency/resource summaries and can optionally extract queue/executor/stage structured events from a rolling JSON application log. For R2C it also writes `ai-batch-efficiency-summary.csv` with configured batch size, batch/provider-call counts, effective pages per batch/call, and aggregate AI token/timing metrics.

These scripts are for non-production benchmark data only. Never use customer documents or protected production values in performance runs.


## Production Performance R2A rerun

After building R2A, reuse the same R1 baseline harness and the same native-text test document/concurrency matrix. Compare `DERIVED_ROUTING_DETECTION_COMPLETED` median/P95 against the R1 FIX1 reference. Do not combine R2A validation with worker-pool or AI-concurrency changes.

## Production Performance R3 — multi-node/load/soak

- `Start-LexaVault-PerformanceCluster.ps1` — starts the 3-node local backend performance cluster on 10080/10081/10082 with shared PostgreSQL/storage/AI server and per-node JSON logs. Task 0139: it names no model; the model comes from `-AiModel`, `SECUREDOC_AI_MODEL` or `securedoc.ai.model` in `lexavault-ai.properties` at the repository root (not committed), the link from `SECUREDOC_AI_BASE_URL` or that file (default `http://localhost:11434`; a local Ollama there is started if it is not running). The nodes get the one connector's `SECUREDOC_AI_*` settings; the page batch is `SECUREDOC_AI_PAGE_BATCH_SIZE` (default 2). `lib/LexaVault-AiSettings.ps1` reads these settings for the scripts and test tools.
- `Stop-LexaVault-PerformanceCluster.ps1` — stops all performance-cluster app processes.
- `Stop-LexaVault-PerformanceClusterNode.ps1` / `Start-LexaVault-PerformanceClusterNode.ps1` — controlled one-node removal/restart for R3 recovery evidence.
- `Invoke-LexaVault-PerformanceCluster.ps1` — cross-node scale/overload harness; intentionally rotates create/upload/submit/poll across nodes.
- `Summarize-LexaVault-PerformanceCluster.ps1` — produces cluster throughput, node distribution, resource, queue, stage and AI summaries.
- `Invoke-LexaVault-PerformanceSoak.ps1` — fixed-concurrency soak with node-health and resource sampling; health-aware for new work.
- `Summarize-LexaVault-PerformanceSoak.ps1` — summarizes soak outcomes, throughput, resource envelope, node availability and early-vs-late latency drift.
- `New-LexaVault-ProductionSizingGuide.ps1` — generates measured sizing guidance and an optional capacity ratio when a real peak package/minute target is supplied.

The R3 readme that this section once pointed to (`PRODUCTION_PERFORMANCE_R3_MULTI_NODE_LOAD_SOAK_README.md`) is no longer in the repository. Do not run the normal `start-local.cmd` backend at the same time as the R3 performance cluster if you want clean resource evidence.

## Final V1 release-readiness

`Invoke-LexaVault-FinalReleasePreflight.ps1` is the consolidated final-gate runner. It validates frozen source invariants, the Liquibase source count, full repository build, frontend authorization tests, and optionally a small representative LOCAL runtime smoke. It deliberately does not rerun accepted long-duration performance or historical security suites unless source changes invalidate that evidence.
