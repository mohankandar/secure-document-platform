# Map: Build, CI, scripts and test tools

_Built from commit 336cdc2 by a line-by-line read. Update this file in the same commit as any change to this area._

Read depth (honest note): CI workflows, every `pom.xml`, root scripts, `scripts/**` install/build/start/CI scripts, `CLAUDE.md`, `docs/process`, `docs/install/ci.md` and `BUILD.md` were read line by line. The large one-off test tools (`test-tools/**` `.mjs`/`.ps1` over ~200 lines), the performance-run scripts and `tools/vision-benchmark` Java were read for their header contract, entry points, ports, containers, callers and the facts checked below (by grep). Where a claim depends on a part not read line by line it says "unsure".

## What this area does (plain English, 5-15 lines)

This area is the machinery around the product, not the product itself.
- **Build**: one Maven build of the Java backend (11 modules) plus the screens (Node/Vite). A switch (`-Pdev-build`) decides whether the jars trust the demo licence (development) or only production keys (customer build).
- **CI (GitHub Actions)**: on every pull request into the integration branch or `main`, six jobs run: backend tests (with a real throwaway PostgreSQL), screen tests in four parallel legs, the build script itself, the product-name guard, security scans (secrets, code, dependencies) and a web/API attack scan (ZAP). One summary job, `ci-passed`, is the only required check.
- **Install proof**: a second workflow builds the customer package and installs it, step by step from the install guide, on clean Linux and Windows machines, including an upgrade from the previous build.
- **Scripts**: start/stop LexaVault on the owner's Windows laptop, bring a local database up with the real install steps, thin wrappers for each install command (schema step, setup, first entity, identity migration, erase replay, destroy customer keys), the data dictionary generator, the package maker, and old performance-run scripts.
- **Test tools**: one-command end-to-end checks the owner or a session runs by hand (owner scorecard round, every intake path, install proof, restore rehearsal, two servers, no-redacted-value, load run, measurement scripts). Each starts its own throwaway database container and never touches the owner's containers.
- **Process**: `CLAUDE.md` (working rules for coding sessions) and `docs/process/ROUND-PROCESS.md` (one CI run per round via the `next` branch).
- Many root scripts and docs are left over from earlier phases (Ubuntu/WSL, Enterprise Identity 0.x, Kiro, qwen3.5:4b, the removed UI framework) and are out of date; see the clean-up list.

## Main flows

### Flow 1: Developer/owner full build (`Build-LexaVault-All.ps1`, also `build-all.cmd`)
1. `build-all.cmd:2` calls `Build-LexaVault-All.ps1` with the same arguments.
2. Checks `java`, `mvn`, `node`, `npm` (`Build-LexaVault-All.ps1:57-60`).
3. Adds `-Pdev-build` unless `-Production` (`:77-79`).
4. `mvn clean install` in `backend/` (with or without `-DskipTests`) (`:83-98`).
5. Requires the error-code PDF `securedoc-infrastructure/target/LexaVault-error-codes.pdf` unless tests skipped (`:100-104`, Task 0082; made by `ErrorCodeGuidePdfTest`).
6. App-jar classpath check: only an allow-list of platform-core jars may be in `BOOT-INF/lib` (`:106-125`, Task 0041/0054/0087).
7. Setup jar must exist (`:126-128`).
8. Licence-key check in both jars: production build must hold no development key; dev build must hold it (`:129-151`, Task 0054).
9. Screens: `npm ci` only if `node_modules` missing (`:155-164`), `npx tsc --noEmit`, `npm run test:ui-framework`, `npm run build` (`:166-176`).
- Bash twin `Build-LexaVault-All.sh` does the same (`:81-147`); it is what CI's `build-script` job runs (`.github/workflows/ci.yml:177-180`).

### Flow 2: Local start on the owner's laptop (`Start-LexaVault-Local.ps1`, `start-local.cmd`)
1. Reads options/env: scanner mode; **0139:** the AI link, text model and vision model from `-AiModel`, `SECUREDOC_AI_*` or `lexavault-ai.properties` at the repository root (not committed; README "AI settings"). No model is built in: with no text model named the start stops, unless `-AiOff` (`Start-LexaVault-Local.ps1:44-59`; vision model `:68-69`, Task 0111). AI requests at once (`scripts/LexaVault-OllamaParallel.ps1:4-11`, Task 0049), parallelism, page batch size 2 (`Start-LexaVault-Local.ps1:74`), max characters 14000, logging config, `-AiOff` → provider `heuristic`, else `openai-compatible` (`Start-LexaVault-Local.ps1:103`).
   **0152 (logging):** `-LogLevel` is INFO by default (`Start-LexaVault-Local.ps1:8-10`). The app writes a rolling log file by default into `<repo>\.run\logs` (`$LogDir` `:91`, `SECUREDOC_LOG_DIR` passed to the backend `:375`); `-NoFileLog` turns it off (`:11-12`, `:86-90`). The config is `logback-json-rolling.xml`, or for `-LoggingFormat Readable` the new `logback-local-rolling.xml` (`Start-LexaVault-Local.ps1:93-102`); limits daily and 50 MB, 7 days, 1 GB (`backend/securedoc-api/src/main/resources/logback-json-rolling.xml:126-128`). `-EnableRollingFileLog` is still accepted and changes nothing. The start summary prints the file (`Start-LexaVault-Local.ps1:215`, `Start-LexaVault-Local.ps1:449`). Installs: the same two settings in `docs/install/INSTALL.md` (not the `application.yml` default, so test runs write no files).
2. **0139:** no approved-digest table any more (Task 0110's check is gone). The "local and pinned" check is the app's install option `SECUREDOC_AI_PIN_ENABLED`, off by default (`Start-LexaVault-Local.ps1:101-102`).
3. Tesseract found (`:168-192`, `:230-235`).
4. PostgreSQL: if 5432 is free, `docker compose -f docker/compose/postgres.yml up -d --no-recreate` (`Start-LexaVault-Local.ps1:238-254`, Task 0055); marker file `.run/postgres-started-by-script`.
5. A local Ollama on `localhost:11434` is started if needed with `OLLAMA_NUM_PARALLEL` (`:256-272`; `LexaVault-OllamaParallel.ps1:17-27`); **0139:** the models are checked with `GET {link}/v1/models` and pulled with `-PullModelIfMissing`; the warm-up is one chat request (`Start-LexaVault-Local.ps1:274-318`).
6. If 8080 free: newest `securedoc-api-*.jar` (`:194-206`); `scripts/Initialize-LexaVault-LocalDatabase.ps1` (`Start-LexaVault-Local.ps1:347`) → `scripts/lib/LexaVaultTools.ps1:111-188` `Initialize-LexaVaultDatabase`: refuses a non-development build (`:127-131`), schema step (`:133-136`), `DemoStep installed` (exit 4 = fresh) (`:138-141`), setup from the setup jar with `install/demo/*` files (`:143-181`; development roles file and `--no-customer-keys` unless `PLATFORM_SETUP_VAULT_ADDR`), demo step apply (`:184-187`).
7. Backend started in a new PowerShell window with `--spring.profiles.active=local` and env vars, among them `SECUREDOC_AI_SETTINGS` naming the settings file (`:354-382`).
8. Scanner Bridge started/restarted in the wanted mode (`:385-409` → `Start-LexaVault-ScannerBridge.ps1`).
9. Frontend `npm run dev` in a new window (`:402-426`).
- Stop: `Stop-LexaVault-Local.ps1` kills bridge, frontend, backend process trees from `.run/*.pid` (`:33-36`); `-IncludeInfrastructure` stops Postgres/Ollama only if this script started them (`:38-52`).
- Owner's real entry point is `C:\dev\lexavault\Update-And-Start.ps1`, **outside the repository** (stop, `git pull` of the integration branch, `Build-LexaVault-All.ps1 -SkipTests`, start, open browser; uses `scripts/lib/LexaVault-JavaLanguageServer.ps1`). Evidence: `docs/work/0106-task.md:20`, `docs/work/0120-report.md:9`, `test-tools/owner-run/README.md:104-110`.

### Flow 3: CI on a pull request (`.github/workflows/ci.yml`)
1. Triggers: PR to `feature/lexavault-r1b-tenant-identity` or `main`; push to `main`; manual (`:4-13`, Tasks 0123, 0126). `next` gets no run (`:12`).
2. Jobs (all on ubuntu-24.04, actions pinned by SHA):
   - `backend` (`:23-86`): PostgreSQL 16 service; Tesseract; writes `~/.m2/settings.xml` naming `${env.PLATFORM_CORE_READ_TOKEN}` (`:50-67`); `mvn -B verify` (production build, no `-Pdev-build`) (`:68-72`); then data dictionary check: fresh DB, `SchemaStep apply`, `DataDictionary check docs/data` (`:73-86`, Task 0118).
   - `frontend` matrix of 4 legs (`:91-140`, Task 0126): {build + auth, vocabulary, ui-framework, oidc-signin}, tablet (WebKit), a11y shard 1/2, a11y shard 2/2. Together = `npm run test:standalone` (`frontend/securedoc-ui/package.json:16`).
   - `build-script` (`:144-180`, Task 0097): `bash Build-LexaVault-All.sh --skip-tests`.
   - `product-names` (`:182-188`): `scripts/ci/check-product-names.sh`.
   - `security-scans` (`:192-280`, Task 0051): gitleaks over full history (SHA-256 checked download), Semgrep image by digest, `mvn -Pdev-build install -DskipTests`, Trivy on 3 jars + lock file, `npm audit`. Counts only.
   - `web-scan` (`:284-346`, Task 0051): builds jars, `ApiDescriptionForScanTest` writes OpenAPI, `node test-tools/web-scan/web-scan.mjs`.
   - `ci-passed` (`:348-356`): `if: always()`, passes only if all six succeeded.

### Flow 4: Install proof (`.github/workflows/install-proof.yml`, Task 0114)
1. Triggers: tag `v*`, monthly cron `23 5 4 * *`, manual (input `build` development|production), PRs touching the proof, package script, install docs or `com/securedoc/install/**` (`:8-26`).
2. `package` job: build (dev-build unless `production`), screens, `scripts/package/make-package.sh` → artifact (`install-proof.yml:35-90`).
3. `previous` job: worktree of the previous build (PR base, or previous `v*` tag, or parent commit), packaged with **this** build's package script (`:103-165`).
4. `proof` matrix ubuntu-24.04 + windows-2025: Keycloak zip and Vault zip by SHA-256, Tesseract, OS PostgreSQL, then `node test-tools/install-proof/install-proof.mjs <package> <previous>` (`:158-267`). Steps inside: no secret in package, schema step as admin, setup + first entity, sign-in + one document end-to-end, restart, backup/restore, upgrade (`test-tools/install-proof/install-proof.mjs:4-15, 599-681`). The upgrade step starts the previous build with the AI settings that build itself knows: its jar's `application.yml` default connector, `openai-compatible` (0139 and later) or `ollama` (before 0139); any other stops the step (`previousAiSettings`, `:292-314`).
5. `issue` job: on a failed non-PR run, opens or comments one issue labelled `install-proof` (`:269-304`).
- Not part of `ci-passed`; not required for a merge.

### Flow 5: Round process (`docs/process/ROUND-PROCESS.md`)
1. Each session works on its own branches, tests, merges `origin/next` into its branch, renumbers clashing migrations, regenerates the data dictionary (never hand-merge), `git merge --no-ff` into `next` (`:10-15`).
2. Queue B opens one PR `next` → integration branch; that PR's CI is the round's only CI (`:19-23`).
3. Red: owning session fixes on `next`; green: `gh pr merge --merge --match-head-commit` (`:21-22`).
- Queue files `QUEUE.md`, `QUEUE-B.md` and `TO-TEST.md` named here are **not in the repository** (search `git ls-files | grep -i "QUEUE\|TO-TEST"` found only `docs/work/QUEUE-2026-11-23*.md`); they live in the owner's `C:\dev\lexavault\queue\` folder (`docs/work/0106-task.md:20`).

### Flow 6: Data dictionary (Task 0118)
1. `scripts/Update-LexaVault-DataDictionary.ps1` (or `.sh`): throwaway `postgres:16-alpine` container with random password (`.ps1:29-37`), wait for a real query (`:41-47`), schema step (`:50-54`), `com.securedoc.install.DataDictionary write|check docs/data` (`:55-58`), container removed (`:60-63`).
2. CI checks the same twice: `DataDictionaryPostgresTest` inside `mvn verify`, plus the separate CI step (`ci.yml:73-86`).

### Flow 7: Customer package (`scripts/package/make-package.sh`, Task 0114)
1. Needs the 3 jars and `frontend/securedoc-ui/dist/index.html` (`:16-19`).
2. Writes `lexavault.jar`, `lexavault-setup.jar`, `lexavault-scan-bridge.jar`, `ui/`, the whole `install/` folder, `docs/install/*.md`, `VERSION` (`:21-30`).
- Only caller: `install-proof.yml:85,116,151`.

## Features and rules

- **Development vs production build** — `-Pdev-build` sets `licence.build=dev`; default `production` (`backend/pom.xml:34, 83-88`). The app and setup jars take `META-INF/platform/licence-keys.json` and `licence-build.properties` from `backend/licence-build/<licence.build>/` with filtering (`backend/securedoc-api/pom.xml:209-217`, `backend/securedoc-setup/pom.xml:51-60`). Production folder has no keys file yet, so a production build refuses every licence (`backend/licence-build/production/META-INF/platform/licence-build.properties:1-2`). Task 0054. IN USE (every build). Test: `LicenceBuildTest` (production build refuses dev-signed licence; dev build ships the demo key; production is default).
- **platform-core version** — `platform.version` 1.3.0 imports `platform-bom` from GitHub Packages `https://maven.pkg.github.com/mohankandar/platform-core` (`backend/pom.xml:30, 59-78`). Task 0041/0094. IN USE. Docs say 1.1.0/1.0.0: OUT OF DATE docs (see below).
- **Pinned versions** — Spring Boot 4.2.0, Jackson 3.1.8, Liquibase 4.29.2 (last open-source release that does not report usage) (`backend/pom.xml:38-43`). Task 0056. IN USE.
- **PDFBox 3.0.8, one property** — `pdfbox.version` (`backend/pom.xml:44-46`) used by `securedoc-infrastructure` and `securedoc-scan-bridge` (their `pdfbox` dependency; `pdfbox-io` and `fontbox` come with it at the same version). The test tools that read PDFs with PDFBox take the same version from `backend/pom.xml` (`owner-run.mjs`, `intake-paths.mjs`, `first-entity.mjs`, `load-run.mjs`, `vision-probe.mjs`, `v7-field-check/v7gen.mjs`, `Invoke-ComplianceReportCheck.ps1`, `Invoke-NoRedactedValueCheck.ps1`, `Invoke-PolicyEstimateCheck.ps1`, `Invoke-TwoServerCheck.ps1`; they need the jars in the local Maven cache, so build the backend once first). Task 0157 (was 3.0.2 in both poms; 3.0.8 joins a page's content streams past 16 KB, REGISTER LV-243). IN USE. Test: `PageContentAcrossStreamsTest.pdfboxItselfJoinsEveryStreamPast16Kb` (fails on a downgrade).
- **Surefire pinned 3.5.2** for all modules (`backend/pom.xml:91-97`). IN USE.
- **App-jar classpath allow-list** — only listed platform-* jars allowed in the app jar (`Build-LexaVault-All.ps1:120`, `.sh:105`). Task 0041/0054/0087. IN USE (CI `build-script`). Test: the CI job itself.
- **Licence-key check of built jars** — `Build-LexaVault-All.ps1:129-151`, `.sh:113-135`. Task 0054. IN USE.
- **Development-build gate for local starts** — `Test-LexaVaultDevelopmentBuild` (`scripts/lib/LexaVaultTools.ps1:46-57`) used by `Initialize-LexaVaultDatabase` (`:127-131`). IN USE (every local start and most test tools). The bash `Initialize-LexaVault-LocalDatabase.sh` has **no** such check (it relies on setup refusing; comment `:63-64`).
- **Approved text-model digest** — **0139:** removed. The start no longer has a digest table; it checks only that the AI server lists the text model (`GET /v1/models`, `Start-LexaVault-Local.ps1:274-288`). The local-and-pinned check is the app's install option (`AiPinStartCheck`, off by default). The OIDC and Linux starts check the text model the same way (`Start-LexaVault-OIDC.ps1:258-271`, `Start-LexaVault-Local.sh:96-105`).
- **Vision model must be installed** — when one is named (`Start-LexaVault-Local.ps1:290-300`). Task 0111. IN USE. Missing in the OIDC/Linux/cluster starts.
- **AI requests at once** — `SECUREDOC_AI_REQUESTS_AT_ONCE` 1-64, default 2; Ollama started by script gets the same `OLLAMA_NUM_PARALLEL`; a running Ollama is never restarted (`scripts/LexaVault-OllamaParallel.ps1:1-49`). Task 0049. IN USE.
- **`-AiOff`** — provider `heuristic`, Ollama not needed; refuses if a backend already runs (`Start-LexaVault-Local.ps1:15-17, 103, 324-327`). IN USE (owner/test option). No test.
- **Never recreate the owner's Postgres container** — `--no-recreate` (`Start-LexaVault-Local.ps1:249`, `Start-LexaVault-OIDC.ps1:236`). Task 0055. IN USE.
- **Protected container names** — the export E2E, no-redacted-values, policy-estimate and two-servers tools take `-Container` (default: their own throwaway name; two-servers also `-VaultContainer`) and check it with the shared guard `lexavault-acceptance/helpers/TestTargetGuard.ps1` before anything runs; `-TargetCheckOnly` stops after the check (task 0146; before, each kept its own list). The bash twin `scripts/test-lexavault-export-e2e.sh:27` keeps its own list. IN USE. Test: `test-tools/lexavault-acceptance/Test-ToolGuards.ps1` (stubbed docker; 92 checks).
- **DB password never on a command line** — passed in child env only (`scripts/lib/LexaVaultTools.ps1:7-8, 61-87`). IN USE.
- **Scanner Bridge loopback only** — refuses non-loopback bind (`Start-LexaVault-ScannerBridge.ps1:61-74, 139-142`); bearer token passed only in process env, never in the command line (`:240-253`). IN USE.
- **Product-name guard** — fails CI if another product's name (regex in `scripts/ci/product-names.txt`) is in tracked code; excludes `docs/`, `CLAUDE.md`, changelog 017/046 and their test; allowed words `sdv-postgres|sdv-vault|017-sdv-delivery.xml` (`scripts/ci/check-product-names.sh:20-28`); fails closed on an empty file list (`:31-34`). Task 0042/0045; PUBLIC REPOSITORY RULE. IN USE (CI `product-names`). Also read by frontend `exportRules.test.ts` (`docs/install/ci.md:33`).
- **Security scans, counts only** — public repository: no finding names printed, nothing uploaded (`ci.yml:190-280`). Task 0051. IN USE.
- **Web scan fails on High** — `test-tools/web-scan/web-scan.mjs:96, 107`. Task 0051. IN USE (CI `web-scan`).
- **Data dictionary must be complete** — every table/column comment, committed `docs/data` equals live schema (`ci.yml:73-86`). Task 0118. IN USE. Test: `DataDictionaryPostgresTest` (every table/column commented and committed file up to date; rerun changes nothing; an uncommented column fails and names `Update-LexaVault-DataDictionary`).
- **One required check `ci-passed`** — `ci.yml:348-356`. Task 0042. IN USE.
- **Frontend legs = test:standalone** — `ci.yml:88-140`. Task 0126. IN USE.
- **No push run on the integration branch / on `next`** — `ci.yml:5-13`. Tasks 0123, 0126. IN USE.
- **Install proof opens one issue on failure** — `install-proof.yml:269-304`. Task 0114. IN USE (scheduled/tag/manual).
- **Error-code PDF required by the build** — `Build-LexaVault-All.ps1:100-104`. Task 0082. IN USE.
- **Root/scripts copies of two test scripts must be identical** — `frontend/securedoc-ui/src/security/uiFrameworkContract.test.ts:39-45, 73-79`. DUPLICATE by design, enforced by test (see clean-up).
- **Build must run `npm run test:ui-framework`** — `uiFrameworkContract.test.ts:66-71`. IN USE.
- **Browser-test port shift** — `LV_E2E_PORT_BASE` (10000-40000) moves suite ports and the export-E2E container name (`frontend/securedoc-ui/e2ePorts.ts:9-13`, `scripts/Test-LexaVault-ExportE2E.ps1:68-75`). Task 0068. IN USE. Test: `e2ePorts.test.ts` (in `test:ui-framework`).
- **Java language server check** — finds VS Code's Java server that locks `target\` (`scripts/lib/LexaVault-JavaLanguageServer.ps1:1-39`). Task 0120. IN USE only by the out-of-repo `Update-And-Start.ps1`. Test: `scripts/testing/Test-LexaVault-JavaLanguageServer.ps1` (11 checks; not in CI).
- **Line endings** — LF, `*.ps1/*.cmd/*.bat` CRLF (`.gitattributes`). Task 0027. IN USE.
- **EICAR opt-in rule** — `CLAUDE.md:111-114` says CI sets `RUN_EICAR_TESTS=true`. DOES NOTHING / OUT OF DATE: `git grep -n RUN_EICAR_TESTS` finds only `CLAUDE.md:114`; no workflow sets it and no code reads it.

## Screens, API endpoints and jobs

This area has no product screens or endpoints. Its "jobs" are workflow jobs and scripts.

| Job / script | Where | What it does | Who runs it | Label |
|---|---|---|---|---|
| `ci` workflow, 6 jobs + `ci-passed` | `.github/workflows/ci.yml` | see Flow 3 | GitHub on PR/push/manual | IN USE |
| `Install proof` workflow | `.github/workflows/install-proof.yml` | see Flow 4 | tag, monthly, manual, path-filtered PR | IN USE |
| `Build-LexaVault-All.ps1` / `build-all.cmd` | root | full build | owner, sessions, `Update-And-Start.ps1`, `Invoke-LexaVault-FinalReleasePreflight.ps1:193` | IN USE |
| `Build-LexaVault-All.sh` | root | full build (bash) | CI `build-script` job | IN USE |
| `Start-LexaVault-Local.ps1` / `start-local.cmd` | root | local start (Flow 2) | owner (`CLAUDE.md:86`), `Update-And-Start.ps1` | IN USE |
| `Stop-LexaVault-Local.ps1` / `stop-local.cmd` | root | stop apps | owner (`CLAUDE.md:87`), `owner-run` README | IN USE |
| `restart-ui.cmd` | root | kill port 5173, `npm run dev` | owner (`CLAUDE.md:88`), `owner-run.mjs:1022` | IN USE |
| `Start-LexaVault-ScannerBridge.ps1` / `.cmd` | root | start bridge jar | `Start-LexaVault-Local.ps1:409`, `Start-LexaVault-OIDC.ps1:391` | IN USE |
| `Stop-LexaVault-ScannerBridge.ps1` / `.cmd` | root | stop bridge | `Start-LexaVault-Local.ps1:396`, OIDC start; `stop-scanner-bridge.cmd` named by nothing | IN USE (.cmd NOT CALLED) |
| `Start-LexaVault-OIDC.ps1` | root | local start in OIDC mode with a dev Keycloak + Vault | README, `docs/install/KEY_SERVICE.md`, `install/demo/README.md` | OUT OF DATE (see suspects) |
| `Start-LexaVault-Local.sh`, `Stop-LexaVault-Local.sh`, `scripts/lexavault-rolling-runner.py` | root/scripts | Ubuntu/WSL start/stop | nobody since Ubuntu was retired (memory, `/projects/.../areas/lexavault.md`) | OUT OF DATE |
| `scripts/Initialize-LexaVault-LocalDatabase.ps1` | scripts | install steps on a local DB | Local and OIDC starts | IN USE |
| `scripts/Initialize-LexaVault-LocalDatabase.sh` | scripts | same, bash | `Start-LexaVault-Local.sh:138` only | OUT OF DATE (with .sh start) |
| `scripts/lib/LexaVaultTools.ps1` | scripts | shared install-command helpers | 10 scripts + 11 test tools (search for `LexaVaultTools`) + `ExistingDatabaseStartPostgresTest` comment | IN USE |
| `scripts/Invoke-LexaVault-SchemaStep.ps1/.sh` | scripts | `SchemaStep apply|status|customer-installed [--runtime-user]` | IT per `docs/install/SCHEMA_STEP.md`; `restore-rehearsal.mjs:167` | IN USE |
| `scripts/Setup-LexaVault.ps1/.sh` | scripts | platform-core `SetupCommand` with product LEXAVAULT and `install/product-roles.json` | IT per `docs/install/SETUP.md` | IN USE (doc-driven); comment block "Not wired yet" (`.ps1:25-30`) OUT OF DATE (tasks 0038-0040 done long ago) |
| `scripts/Invoke-LexaVault-FirstEntity.ps1/.sh` | scripts | `--activate-first-entity` | `docs/install/SETUP.md`, `first-entity.mjs` | IN USE |
| `scripts/Invoke-LexaVault-IdentityMigration.ps1/.sh` | scripts | `IdentityMigration plan|apply` | `docs/install/IDENTITY_MIGRATION.md` | IN USE (doc only; one-off for pre-0037 installs) |
| `scripts/Invoke-LexaVault-EraseReplay.ps1/.sh` | scripts | `--erase-replay` / `--erase-log-seal` | `docs/install/ERASE_LOG.md`, `backup-and-restore.md`, `restore-rehearsal.mjs` | IN USE |
| `scripts/Invoke-LexaVault-DestroyCustomerKeys.ps1/.sh` | scripts | platform-core `CryptoCommand destroy-customer-keys` (cannot be undone) | `docs/install/OFFBOARDING.md`, `restore-rehearsal.mjs` | IN USE |
| `scripts/Update-LexaVault-DataDictionary.ps1/.sh` | scripts | Flow 6 | sessions (`CLAUDE.md:47`, ROUND-PROCESS) | IN USE |
| `scripts/ci/check-product-names.sh` + `product-names.txt` | scripts/ci | product-name guard | CI | IN USE |
| `scripts/package/make-package.sh` | scripts/package | Flow 7 | install-proof | IN USE |
| `scripts/Test-LexaVault-DestinationContract.sh` | scripts | `DestinationContractTest` against a destination's published profile + OpenAPI | `docs/install/DESTINATIONS.md` (by hand) | IN USE (manual) |
| `scripts/Test-LexaVault-ExportE2E.ps1` + `test-tools/export-e2e/application-export-e2e.yml` | scripts | export E2E Playwright suite against folder destination, throwaway DB | sessions by hand (`docs/install/ci.md:22-23`); not in CI | IN USE (manual) |
| `scripts/test-lexavault-export-e2e.sh` | scripts | bash twin | nothing (search: no caller) | OUT OF DATE (see suspects) |
| `scripts/LexaVault-OllamaParallel.ps1` | scripts | AI-requests-at-once helpers (for a local Ollama started by a script) | Local/OIDC/cluster starts | IN USE |
| `scripts/lib/LexaVault-AiSettings.ps1` (new in 0139, not yet committed) | scripts | AI link and model names from a parameter, `SECUREDOC_AI_*` or `lexavault-ai.properties`; no built-in model; `/v1/models` list | preflight, cluster, environment-capture scripts, `Run-VisionBenchmark.ps1`, vision-product, two-servers timing, acceptance `Common-Config.ps1` | IN USE |
| `test-tools/lib/ai-settings.mjs` (new in 0139, not yet committed) | test-tools | the same for node tools: link and model names, `chat`, `listModels`, `requireSetting`; **0166:** `retrying` (a server error, HTTP 5xx, is tried again, three tries in all; tested by `ai-settings.test.mjs`), used by owner-run's scoring vision read, whose retries the scorecard counts | owner-run, owner-files, document-type, second-check | IN USE |
| `scripts/lib/LexaVault-JavaLanguageServer.ps1` | scripts/lib | VS Code Java check | `Update-And-Start.ps1` (outside repo) | IN USE |
| `scripts/testing/Test-LexaVault-JavaLanguageServer.ps1` | scripts/testing | 11 checks of the above | by hand | IN USE (manual test) |
| `scripts/Invoke-LexaVault-FinalReleasePreflight.ps1` | scripts | old V1 final gate | nothing (scripts/README only) | OUT OF DATE: always FAILS today |
| Performance R1-R3 scripts (`Invoke/Start/Stop/Summarize-LexaVault-Performance*`, `New-LexaVault-ProductionSizingGuide.ps1`, `Capture-*`, `Summarize-LexaVault-AiBenchmark.ps1`) | scripts | baseline/cluster/soak load runs and summaries | nothing but `scripts/README.md` and `docs/testing/AI_PERFORMANCE_*` | NOT CALLED; cluster start OUT OF DATE |
| `scripts/testing/Create-DerivedRoutingFixture.py`, `DerivedRoutingMockDestination.py` | scripts/testing | fixture PDF + mock HTTP destination | `docs/testing/V1_FINAL_HARDENING_KIRO_VERIFICATION.md` only | NOT CALLED |
| `Test-LexaVault-OidcSessionContinuity.ps1` (root) = `scripts/testing/...` | both | OIDC refresh-token acceptance with Keycloak on 8181 | nothing runs it; test keeps copies equal | OUT OF DATE (broken, see suspects) |
| `Test-LexaVault-UiFramework.ps1` (root) = `scripts/testing/...` | both | runs `npm run test:ui-framework` | README.md:41 | DUPLICATE by design; works |
| `Test-LexaVault-R1D.ps1` | root | build + ui-framework + auth tests | nothing (search: no caller outside docs/work) | NOT CALLED |
| `Test-Security-Deps.ps1` | root | `npm ls react-router*`, audit, build, tests, `mvn dependency:tree -Dincludes=com.fasterxml.jackson` | nothing | NOT CALLED, OUT OF DATE (backend is Jackson 3 `tools.jackson`) |
| `Simulate-LexaVault-Scan.ps1` | root | copies a PDF into the bridge inbox atomically | nothing (search: no caller, no doc) | NOT CALLED |
| `Stage-GoldenPath-WatchedIntake.ps1` + `test-data/golden-path-watched-intake-template/` | root | stages golden-path folders into `backend/watched-intake` | `test-data/.../README.txt` only | NOT CALLED; OUT OF DATE (see clean-up) |
| `Start-Mock-AiServer.ps1` (was `Start-Mock-Ollama-Node.ps1`, renamed in 0139) | root | mock AI server in the connector's format (`/v1/models`, `/v1/chat/completions`; SUCCESS/HTTP503/DELAY/WRONG_MODEL) on 11435 | `docs/architecture/PRODUCTION_AI_INFERENCE_TIER.md`, `docs/testing/PRODUCTION_AI_INFERENCE_TIER_LOCAL_TEST.md` (both still name the old file: OUT OF DATE) | NOT CALLED by any script |
| `docker/compose/postgres.yml` | docker | `securedoc-postgres` dev container, password `securedoc_dev_password`, port on `${LEXAVAULT_DB_ADDRESS:-127.0.0.1}` | Local/OIDC/cluster starts | IN USE |
| `tools/vision-benchmark/**` + `Run-VisionBenchmark.ps1` | tools | stand-alone vision/routing benchmark (Tasks 0033/0040/0043/0080) | by hand; not in reactor, not in CI | IN USE (manual), likely OUT OF DATE (see suspects) |

Test tools (`test-tools/**`), all started by hand, each with its own throwaway container:

| Tool | Task | What it proves | Container / ports | Label |
|---|---|---|---|---|
| `owner-run/owner-run.mjs` (+ `Run-OwnerRound.cmd`, `expected.json`, `PdfPages.java`, `results/*.md`) | 0106, 0107, 0133 | owner's scorecard round: drops `C:devlexavault	est-pdfs` into watched folder, scores leaks / extra redaction / automatic rate before and after review; `--review/--after/--stop/--typo/--new-numbers`; **0139:** `--ai-link`, `--text-model`, `--vision-model` (else `SECUREDOC_AI_*` or `lexavault-ai.properties`; no built-in model, `owner-run.mjs:10`, `:87-94`). **0133:** `--set real-v3` drops the 24 contract folders of `test-pdfswatched-drops-real-v3` and scores them against `watched-drops-real-v3-expected.json` (sets `owner-run.mjs:55-77`, expected answers `realExpected` `:151`), switches bank routing, bank account and driver's license numbers on for the round's entity through the policy API (owner 2026-11-30, `switchKindsOn` `:889`), and adds Cases to Review (target at most 2 of 24), Controls flagged, In Review with nothing in the queue, and Consistency per document type (`controlsAndConsistency` `:656`); a round stops when the backend jar is older than the last backend commit (`jarIsCurrent` `:965`; the round runs the jar in `backend/securedoc-api/target` while the scorecard names the checkout's commit; added 2026-11-30 after a round-5 run scored an old jar); `--rewrite <run folder>` writes a round's scorecards again from its saved JSON (`:1075`). **0153:** `--set v6` (the design chat's 30-contract set; its expected file and `check_v6.py` copied to `test-tools/owner-run/sets/`): values to cover scored covered or missed per kind on their page, hard-for-OCR values apart, must-not values wrongly covered (read on the original page, not on the delivered one), cases exported / to Review / stopped, and the field-check traps v6-02, v6-15, v6-28 (`v6Expected` `owner-run.mjs:182`, `scoreV6Page` `owner-run.mjs:598`, `v6Totals` `owner-run.mjs:614`); every scorecard has **Time per stage** (jobs done, queued to done, working from the app's `durationMs` lines, waiting, seconds per vision page; `timing` `owner-run.mjs:572`); **0156:** `--set v7` (the field-check cases built by `v7-field-check/v7gen.mjs`, v6 format, `SETS.v7` `owner-run.mjs:69-74`): every case is a field-check case, scored pass or hold against its expected outcome ("As expected" column and total, `v6Totals` `:625-633`); `fieldCheckText` names the new holding outcomes (DIFFERENT, CLOSE_UNCONFIRMED, NOT_READ); **0164 / 0166:** `--set v6b` (C's set entry; 0166 moves its corrected expected file, 227 / 418, to `sets/` and adds its generator `test-tools/v6b/v6bgen.py`, labelled last fours covered with `LAST_FOUR=on`, setting and seed written into the file); `--set v7x` / `v7x-off` (the v7 additions, below); an expected file's `settings.mask_ssn_last_four` is set on the entity with the kinds before any drop and checked (`switchKindsOn`); **0166 measures:** every scorecard has a Measures section from `owner-run/measures.mjs` (pure, tested by `measures.test.mjs`): per kind leaks before review and as proposed, covered automatically, to a person by reason (`reasonSourceOf` counts the finding's own reason code and Review's reason, as each finding records in `reasonFrom`), covered while off, box on/off value (an expected value may carry its box as a 4th element; findings carry `bbox_*`); per set must-not wrongly covered, false page checks, expected to a person and expected page checks (v7x), traps, vision pages, time (`measuresOf` in owner-run) | `lexavault-0106-pg` 55406, app 18106 (or 8080 with `--review`); one round at a time per machine | IN USE (owner; A and C for round 5) |
| `intake-paths/intake-paths.mjs` (+ `.cmd`) | 0077 | every intake path (upload, watched folder with/without manifest, polling, bridge simulator, API with/without password), refusals and LV codes, no value/password stored | `lexavault-0077-pg` 55477, 18077 | IN USE (owner) |
| `install-proof/install-proof.mjs` | 0114 | Flow 4 | runner's own Postgres, 18114 etc. | IN USE (CI install-proof) |
| `web-scan/web-scan.mjs` | 0051 | ZAP baseline + API scan | CI service DB, 18051 | IN USE (CI) |
| `first-entity/first-entity.mjs` | 0075 | fresh install with sign-in, first entity, scan via bridge sign-in | `lexavault-0075-start-pg/-kc/-vault` | IN USE (manual) |
| `restore-rehearsal/restore-rehearsal.mjs` | 0093 | backup, loss, restore of DB+storage+keys, erase replay, refusals | `lexavault-0093-*` | IN USE (manual) |
| `two-servers/Invoke-TwoServerCheck.ps1`, `MakeCasePdf.java` | 0048 | two servers on one DB, kill mid-case, fenced late saves change 0 rows | `lexavault-0048-2s-pg` 55449 | IN USE (manual) |
| `two-servers/Measure-PipelineTiming.ps1` | 0048/0121 | timing of a 60-page case, staged only | `lexavault-0048-t-pg` 55450 | IN USE (manual) |
| `load-run/load-run.mjs` | 0067, 0073, 0078 | load on one server, worker scaling, learned AI limit, priority, ETA accuracy | `lexavault-0067-load-pg` | IN USE (manual; no doc names it outside docs/work) |
| `no-redacted-values/*` | 0015 | a fake value never reaches DB, logs, audit export | `lexavault-0015-pg` 55415, mock AI 11499 | IN USE (manual); `Start-FakeValueOllama.ps1` also used by policy-estimate and two-servers; **0139:** it answers in the connector's format (`/v1/chat/completions`, `/v1/models`) and keeps its old file name |
| `owner-files/owner-files.mjs`, `CheckDelivered.java` | 0099 | owner's files via watched folder, delivered files re-read for leaks | `lexavault-0099-pg` | IN USE (manual) |
| `compliance-report/Invoke-ComplianceReportCheck.ps1`, `ExtractPdfText.java` | 0017, 0018 | compliance report end to end, role access, fingerprint | `lexavault-0017-pg` 55417 | IN USE (manual) |
| `policy-estimate/*` | 0019, 0020 | policy estimate endpoint vs real outcomes, performance, UI confirm step | `lexavault-0019-pg` 55419 | IN USE (manual) |
| `v7-additions/v7add.mjs`, `values.mjs`, `MakeDetectionPdf.java` (+ `v7add.test.mjs`) | 0166 | builds the v7 additions (14 one-document detection cases: written-out dates of birth typed / scan / skew / photo, last four in three forms, MRZ valid and bad check digit, URLA column header, e-signed contract with an unlabelled SSN, unreadable marks after "SSN" and a blank field, prompt injection in text and in a picture, a split value, labels of something else) into `C:\dev\lexavault\test-pdfs\watched-drops-v7x` and two expected files in `owner-run/sets/` (last-four setting on and off), each value with its box (the renderer records where each marked value lands, after the picture's turn); made-up values from a recorded seed (issuable SSNs, ABA routing numbers, ICAO MRZ check digits in `values.mjs`) | owner-run `--set v7x`, `--set v7x-off` | IN USE |
| `v6b/v6bgen.py` | 0166 | committed copy of the design chat's v6b generator (`queue\test-sets\v6bgen.py`): labelled last fours are values to cover with `LAST_FOUR=on` (default), and the setting and seed go into `_index.json`; needs Pillow, reportlab and the Linux font paths (the design chat's machine) | owner-run `--set v6b` | IN USE |
| `v7-field-check/v7gen.mjs`, `MakeFieldCheckPdf.java` | 0156 | builds the v7 field-check set (14 cases, 20 one-page PDFs, typed or a picture of the text; made-up numbers) into `C:\dev\lexavault\test-pdfs\watched-drops-v7` and `owner-run/sets/watched-drops-v7-expected.json` (pass or hold per case); needs Java and PDFBox 3.0.2 in the local Maven repository | owner-run `--set v7` | IN USE |
| `vision-probe/vision-probe.mjs`, `ProbeImages.java` | 0153 | one page sent to the vision model in several ways (the pre-0139 server format, the product's request, one change at a time: image first, `response_format`, image size, sampling, answer limit; `--prompt` for the final check's prompt); boxes scored by OCR of each box and of the page with the boxes blacked out; answers and images stay in its out folder | none (the local AI server) | IN USE (measurement, manual) |
| `vision-product/Invoke-VisionProductBenchmark.ps1`, `score.mjs` | 0064, 0072 | benchmark samples through the product, scored | `lexavault-0064-vb-pg` 55465 | IN USE (manual) |
| `confidence-review/measure.mjs` | 0084 | per-kind confidence thresholds from vision-product results | none | IN USE (measurement, manual) |
| `document-type/measure.mjs`, `prompt-v1.txt` | 0085 | document-type recognition by local model | none (an AI server; **0139:** chat format, model named by the caller) | IN USE (measurement, manual) |
| `second-check/measure.mjs` | 0083 | second AI check on redacted samples (product prompts) | none | IN USE (measurement, manual) |
| `export-e2e/application-export-e2e.yml` | 0035/0036 | shortened export timings profile | used by `Test-LexaVault-ExportE2E.ps1` via `frontend/securedoc-ui/e2e-export/stack.ts:72-75` | IN USE |
| `lexavault-acceptance/helpers/Invoke-TestApi.ps1`, `Send-TestDocument.ps1` | — | API helpers | `compliance-report/Invoke-ComplianceReportCheck.ps1:87-88` | IN USE |
| `lexavault-acceptance/helpers/TestTargetGuard.ps1` | — | the protected-container list; "throwaway container required" and "base URL required" checks (task 0136) | every database helper there, `Set/Restore-TestReviewPolicy.ps1`, `compliance-report/Invoke-ComplianceReportCheck.ps1:50-51`; since 0146 also `scripts/Test-LexaVault-ExportE2E.ps1`, `no-redacted-values/Invoke-NoRedactedValueCheck.ps1`, `policy-estimate/Invoke-PolicyEstimateCheck.ps1`, `two-servers/Invoke-TwoServerCheck.ps1` (database and key-service containers). Tests: `Test-HelperGuards.ps1` (0136), `Test-ToolGuards.ps1` (0146) | IN USE |
| `lexavault-acceptance/Test-HelperGuards.ps1` | — | proves each helper refuses no container, each protected name and a missing `-BaseUrl`, and accepts a throwaway name (`docker` and HTTP stubbed) | run by hand (task 0136) | IN USE (manual) |
| `lexavault-acceptance/helpers/` others (`Common-Config`, `Expire-PackageLease`, `Get-PackageProcessingLease`, `Invoke-TestDbQuery`, `Remove-TestPackage`, `Set/Restore-TestReviewPolicy`, `Wait-ForPackageState`) and its `README.md` | — | old operational-continuity runner helpers | only each other and the README (runner removed by 0117, `README.md:3`) | NOT CALLED; guarded since 0136 (see below) |

## Settings and switches

| Name | Where stored | Where read | Effect | Label |
|---|---|---|---|---|
| Maven profile `dev-build` / property `licence.build` | `backend/pom.xml:34,83-88` | `securedoc-api/pom.xml:211`, `securedoc-setup/pom.xml:53` | which licence keys the jars trust | IN USE |
| `platform.version` | `backend/pom.xml:30` | BOM import `:67-73` | platform-core 1.3.0 | IN USE |
| `PLATFORM_CORE_READ_TOKEN` (repo secret) | GitHub | `ci.yml:52-72` etc., `install-proof.yml:57-80` | read platform-core packages | IN USE |
| `GITHUB_PACKAGES_TOKEN` (user env) | owner machine | `~/.m2/settings.xml` (`docs/install/BUILD.md:23-36`) | local builds | IN USE |
| `LEXAVAULT_TEST_PG_URL/_USER/_PASSWORD` | CI env `ci.yml:38-40` | backend PostgreSQL tests | turns PostgreSQL tests on | IN USE |
| `LEXAVAULT_API_DESCRIPTION_OUT/_SERVER` | `ci.yml:337-338` | `ApiDescriptionForScanTest:35,74` | writes OpenAPI for ZAP | IN USE |
| `ZAP_IMAGE`, `ZAP_NETWORK`, `ZAP_TARGET`, `LEXAVAULT_SCAN_DB_*` | `ci.yml:299-302` | `web-scan.mjs:20-23, 83-85` | web scan | IN USE |
| `inputs.build` (development/production) | `install-proof.yml:14-19` | `:77-80, 145-148, 177` | package build kind | IN USE |
| `LEXAVAULT_LOCAL_DB_URL/_USER/_PASSWORD` | env | `Initialize-LexaVault-LocalDatabase.ps1:27-49`, `.sh:73-83` | local DB; default password = compose file value | IN USE |
| `LEXAVAULT_SCHEMA_DB_*`, `LEXAVAULT_DEMO_DB_*`, `PLATFORM_SETUP_DB_*`, `LEXAVAULT_MIGRATE_DB_*` | env | install commands via wrappers | DB settings per command | IN USE |
| `PLATFORM_SETUP_VAULT_ADDR` (and `_*`) | env | `LexaVaultTools.ps1:169-172`, `.sh:108` | real customer keys instead of `--no-customer-keys` | IN USE |
| `SECUREDOC_AI_BASE_URL`, `SECUREDOC_AI_MODEL`, `SECUREDOC_AI_VISION_MODEL`, `SECUREDOC_AI_SETTINGS`, `SECUREDOC_AI_REQUESTS_AT_ONCE`, `SECUREDOC_AI_PARALLELISM`, `SECUREDOC_AI_PAGE_BATCH_SIZE`, `SECUREDOC_AI_PAGE_BATCH_MAX_CHARACTERS` (**0139:** the `..._OLLAMA_*` names and `SECUREDOC_AI_MODEL_DIGEST` are gone) | env / `lexavault-ai.properties` | `Start-LexaVault-Local.ps1:44-83, 103` → passed to app `:350-360` | AI runtime | IN USE |
| `SECUREDOC_SCAN_BRIDGE_*` | env | `Start-LexaVault-ScannerBridge.ps1:129-147` | bridge identity, paths, mode | IN USE |
| `LV_E2E_PORT_BASE` | env | `e2ePorts.ts:9`, `Test-LexaVault-ExportE2E.ps1:70` | parallel sessions' ports | IN USE |
| `LEXAVAULT_DESTINATION_PROFILE/_OPENAPI` | env | `DestinationContractTest:45-48` via `Test-LexaVault-DestinationContract.sh:14` | published-profile check | IN USE (manual) |
| `RUN_EICAR_TESTS` | `CLAUDE.md:114` only | nothing | none | DOES NOTHING |
| `LEXAVAULT_DB_ADDRESS` | env | `docker/compose/postgres.yml:10` | Postgres bind address (default loopback) | IN USE |

## Database tables used

This area owns no tables. Scripts and tools touch the database only through the install commands or on throwaway databases, with these exceptions:
- `docker/compose/postgres.yml` defines the owner's dev database `securedoc` (container `securedoc-postgres`, volume `securedoc-pgdata`), which `CLAUDE.md:54-58` says holds real development data.
- `test-tools/lexavault-acceptance/helpers/Expire-PackageLease.ps1:43` updates `package_processing_leases`; `Remove-TestPackage.ps1:56-69+` deletes from `artifacts`, `findings`, `document_export_records`, `external_intake_documents`, `delivery_submission_documents`, `derived_deliveries`, `vault_entries`, `review_tasks`, `package_lifecycles`, `package_export_records`, `external_intakes`, `delivery_submissions` (and more) — only in a throwaway container named with `-Container` or `SECUREDOC_DB_CONTAINER`; no default, protected containers refused (`Invoke-TestDbQuery.ps1:51-52`, task 0136). NOT CALLED today.
- `test-tools/compliance-report` and `policy-estimate` move rows back in time / seed rows by SQL on their own throwaway DB (their READMEs).
- `DataDictionary check` reads every table and column comment (`ci.yml:83`).

## Borders

- **Install commands (another area)**: scripts here only wrap `com.securedoc.install.SchemaStep`, `DemoStep`, `DataDictionary`, `IdentityMigration`, `LocalOidcSignin` (`backend/securedoc-api/src/main/java/com/securedoc/install/**`), the app flags `--activate-first-entity`, `--erase-replay`, `--erase-log-seal`, and platform-core's `SetupCommand` / `CryptoCommand`. Their behaviour is mapped by the install/setup area.
- **Demo/install files**: `install/demo/*` (demo licence, sign-in, roles, role mapping, dev trusted keys) and `install/product-roles.json` are passed by scripts here and copied whole into the package (`make-package.sh:27`); their meaning belongs to the install/licensing area.
- **Backend modules**: `securedoc-worker` (`ProcessingWorker*`) and `securedoc-ai`, `-application`, `-infrastructure`, `-api`, `-scan-bridge` code belong to other areas; this map covers only their `pom.xml`.
- **Frontend**: Playwright configs and suites (`frontend/securedoc-ui/e2e-*`, `playwright.*.config.ts`, `uiFrameworkContract.test.ts`) belong to the frontend area; CI here runs them.
- **Detection**: vision-benchmark's `routing/PageRouter.java` was moved into the product as `backend/securedoc-infrastructure/.../extraction/PageRouter.java` (Task 0064, `:41`); see detection map.
- **Application settings** read by the started apps (`application.yml`, `application-local.yml`) belong to their areas; the start scripts only set env vars.

## Delete / clean-up candidates

Each needs the owner's yes (CLAUDE.md "Ask before deleting files").
1. **Empty Maven modules** `securedoc-agent`, `securedoc-redaction`, `securedoc-test-support`: one placeholder class each (`backend/securedoc-agent/src/main/java/com/securedoc/platform/agent/AgentModule.java` "Placeholder ... will be added in subsequent units"). Search `git grep -n "<artifactId>securedoc-\(agent\|redaction\|test-support\)</artifactId>" -- '*pom.xml'`: only their own poms; no module depends on them. NOT CALLED. (`docs/architecture/00-target-architecture.md:22-25`, `01-module-boundaries.md:14` still list them.) **Removed in 0143.**
2. **Ubuntu/WSL scripts** `Start-LexaVault-Local.sh`, `Stop-LexaVault-Local.sh`, `scripts/lexavault-rolling-runner.py`, `scripts/Initialize-LexaVault-LocalDatabase.sh`: Ubuntu retired (memory). `Start-LexaVault-Local.sh` lacks the vision-model check of the PowerShell start (Task 0111; the digest check is gone in 0139). OUT OF DATE. Keep `Build-LexaVault-All.sh` (CI uses it) and the install-command `.sh` wrappers (Linux customers, docs/install).
3. **`scripts/test-lexavault-export-e2e.sh`**: never runs the install steps (schema step/setup/demo step) that the PowerShell twin runs (`scripts/Test-LexaVault-ExportE2E.ps1:107-111`) and that every start needs since Task 0037 (the app inserts nothing at startup); proof folder default `0036-proof` vs `.ps1:49` `0037-proof`. No caller. OUT OF DATE.
4. **`scripts/Invoke-LexaVault-FinalReleasePreflight.ps1`**: expects 76 changeSets (`:7`) but source has 140 (`grep -o "<changeSet" .../db/changelog/*.xml | wc -l` = 140); looks for root READMEs that do not exist (`:165-167`). **0139:** no model named (`:5-6`); it now checks that the start script reads `lexavault-ai.properties` and names no model (`:122-128`) and asks the AI server's `/v1/models` (`:289-292`). Still always FAILS on the changeSet count. NOT CALLED (scripts/README only). OUT OF DATE.
5. **Performance R1-R3 scripts** (9 files, see table): NOT CALLED; `Start-LexaVault-PerformanceCluster.ps1` does not run the schema step and starts nodes with `--spring.profiles.active=local` (`:235`). **0139:** it names no model (`:29-36`, through `scripts/lib/LexaVault-AiSettings.ps1`). `scripts/README.md:54` points to `PRODUCTION_PERFORMANCE_R3_MULTI_NODE_LOAD_SOAK_README.md`, which is not in the repository (`git ls-files | grep -i PRODUCTION_PERFORMANCE` = nothing). OUT OF DATE.
6. **`Test-LexaVault-R1D.ps1`**, **`Test-Security-Deps.ps1`**, **`Simulate-LexaVault-Scan.ps1`**, **`stop-scanner-bridge.cmd`**: no caller (search above). `Test-Security-Deps.ps1:22` checks `com.fasterxml.jackson` (backend is Jackson 3 `tools.jackson`, `backend/pom.xml:39-40`). NOT CALLED / OUT OF DATE.
7. **`Start-Mock-AiServer.ps1`** (renamed from `Start-Mock-Ollama-Node.ps1` in 0139): a placeholder model name `text-model` (`:3`), the connector's format; only docs name it, and they still use the old name. NOT CALLED.
8. **`Stage-GoldenPath-WatchedIntake.ps1` + `test-data/golden-path-watched-intake-template`**: script's case list omits the template's `03b-manual-review-ocr` (`Stage-GoldenPath-WatchedIntake.ps1:2, 12-21`); README expects "B DUPLICATE_INTAKE" for `06-duplicate-b` and "Keep Document Intelligence DISABLED" (`README.txt:24, 27`) — Document Intelligence is retired (0117), and duplicate handling changed with 0104 (unsure what the expected outcome now is). Manifests carry contract numbers not printed in the PDFs, so 0107 would hold every case (unsure, not run). NOT CALLED; OUT OF DATE.
9. **`test-tools/lexavault-acceptance/`** except `Invoke-TestApi.ps1` and `Send-TestDocument.ps1`: runner removed by 0117 (`README.md:3`), helpers delete rows, only in a named throwaway container since 0136 (see suspects). README body describes the removed runner. NOT CALLED.
10. **Duplicate root/testing copies** `Test-LexaVault-OidcSessionContinuity.ps1` and `Test-LexaVault-UiFramework.ps1`: kept identical by `uiFrameworkContract.test.ts:39-45, 73-79`. DUPLICATE by design; removing one copy needs that test changed. The OIDC one is broken (suspects).
11. **`scripts/testing/Create-DerivedRoutingFixture.py`, `DerivedRoutingMockDestination.py`**: named only in a Kiro verification doc. NOT CALLED.
12. **Five copies of the `settings.xml` step** in the workflows (`ci.yml:50-67, 159-176, 235-252, 315-332`; `install-proof.yml:55-72, 125-141`). DUPLICATE; a composite action would make one.
13. **`.gitleaksignore:6-7`** names `test-tools/phase1-shared-issuer/Phase1-Common.ps1` (folder removed, task 0058): still needed while the history scan covers that commit; not a delete candidate, just history. A comment saying so was added in 0143.
14. **Out-of-date docs** (code wins): **Fixed in 0143** (CLEANUP CL-148 lists what stayed).
    - `README.md` (root): Enterprise Identity 0.2.0 (`:30`), platform-core 1.1.0 (`:13`), 76 changeSets through 034 (`:14`), `.kiro/` and `aidlc-docs/` "retained" (`:70`; neither is tracked: `git ls-files | grep -c "^\.kiro\|aidlc"` = 0), UI framework frozen (`:10, 23, 36`; removed by 0117).
    - `docs/README.md`: reading order points to `SECUREDOCS_UI_FRAMEWORK.md` (`:10`), ChatGPT/Kiro rules (`:9`), `.kiro/steering` (`:33`).
    - `docs/continuity/CURRENT_STATE.md`: "Authoritative date 2026-10-06", "V1 COMPLETE / VERIFIED / FROZEN" (`:3, 11`), yet `CLAUDE.md:20` sends every session to it.
    - `docs/design/SECUREDOCS_UI_FRAMEWORK.md`: describes the framework 0117 removed.
    - `docs/install/ci.md:12`: "platform-core 1.0.0"; `docs/install/BUILD.md:3, 51, 100`: 1.1.0; pom is 1.3.0. `Build-LexaVault-All.ps1:75` and `.sh:69` print "platform-bom 1.1.0".
    - `docs/install/ci.md:15` and `check-product-names.sh:3` say install guides are checked, but `grep -vE '^docs/'` (`check-product-names.sh:23`) excludes `docs/install/` (they are shipped in the package). Today they are clean apart from the allowed container names.
    - `CLAUDE.md`: "There is no automatic build on GitHub" (`:102`, false since 0042); "Enterprise Identity 0.3.0 is installed in the local Maven repository ... mvn clean install in C:\dev\shared\enterprise-identity-parent" (`:80, 97`; build reads platform-core 1.3.0 from GitHub Packages); `RUN_EICAR_TESTS` (`:114`); test counts from 2026-11-20 (`:94-95`).
    - `scripts/README.md`: R1-R3 performance text only, missing R3 README (**0139:** it no longer names a model).
    - `scripts/Setup-LexaVault.ps1:25-26` "Not wired yet" list (tasks 0038-0040 are long done).
    - `test-tools/no-redacted-values/README.md:18-19` "Liquibase runs every migration" at app start; the tool now runs the install steps first (`Invoke-NoRedactedValueCheck.ps1:158`).
    - `docs/testing/*KIRO*`, `docs/testing/FINAL_V1_RELEASE_READINESS.md`, `V1_ACCEPTANCE.md`, `docs/operations/LOCAL_AI_SETUP.md`, `AI_PROVIDER_CONFIGURATION.md`, `PROCESSING_LOGS.md`, `docs/product/INTEGRATIONS.md` still name `qwen3.5:4b` as the model (`git grep -l qwen3.5:4b -- docs ':!docs/work'`).
    - `docs/operations/BUILD.md` partly repeats `docs/install/BUILD.md` (DUPLICATE) and opens with "Place these files in the project root" (legacy).
    - `test-tools/lexavault-acceptance/README.md` body (removed runner, `securedoc-postgres`; **0139:** no model named any more).

## Suspect bugs, gaps and risks

1. **Test helpers aimed at the owner's real dev database.** FIXED in 0136 (REGISTER LV-015). Before: `Common-Config.ps1` and `Invoke-TestDbQuery.ps1` defaulted to container `securedoc-postgres`, `Remove-TestPackage.ps1` deletes rows from many tables and `Expire-PackageLease.ps1` updates leases. Now: no default container; a missing or protected name (`securedoc-postgres`, `sdv-postgres`, `sdv-vault`, `lexa-keycloak`, `lexa-keycloak-db`, any letter case) stops the helper before any SQL (`test-tools/lexavault-acceptance/helpers/TestTargetGuard.ps1:20-45`, `test-tools/lexavault-acceptance/helpers/Remove-TestPackage.ps1:49-50`); `Set/Restore-TestReviewPolicy.ps1` need `-BaseUrl` (`TestTargetGuard.ps1:47-57`). The compliance check uses the same list (`test-tools/compliance-report/Invoke-ComplianceReportCheck.ps1:50-51`). Proof: `test-tools/lexavault-acceptance/Test-HelperGuards.ps1`.
2. **`Start-LexaVault-OIDC.ps1` would not start a working app.** Before 0139: a built-in text model with no digest passed, while the app pinned another digest. **0139:** it reads the models from `lexavault-ai.properties`, the environment or `-AiModel` and stops when no text model is named (`:46-60`); no digest any more. Still: no vision-model check; IPv4-only port test (`:101-113`) that `Start-LexaVault-Local.ps1:113-114` says gave false "not ready" stops (U004/U018). Not run. SUSPECT (port test only).
3. **`Test-LexaVault-OidcSessionContinuity.ps1` is broken.** It writes its spec into `frontend/securedoc-ui/e2e/` and throws if that folder is missing (`scripts/testing/...:52-60`); there is no `e2e/` folder any more (`git ls-files frontend/securedoc-ui | grep "/e2e/"` = nothing; only `e2e-a11y`, `e2e-export`, `e2e-oidc`, `e2e-tablet`). OIDC session continuity is a frozen area (`CLAUDE.md:39`) whose acceptance script cannot run. SUSPECT.
4. **Packaged customer bundle carries development material.** `make-package.sh:27` copies all of `install/` (demo licence, `development-trusted-keys.json`, demo sign-in) and `make-package.sh:28` all `docs/install/*.md` including `ci.md` and `BUILD.md` (internal CI/build notes naming the owner's GitHub account and containers). A production jar refuses the demo licence (Task 0054), so the risk is confusion, not access. Unsure whether the install proof's secret scan flags these (`install-proof.mjs:166`, not read line by line). SUSPECT (low). [TO BUILD: owner Q4 — demo names such as `demo-okta` leave the repo; only local testing brings them in]
5. **CI does four full backend builds per run** (`backend` verify, `build-script`, `security-scans`, `web-scan`), each with its own dependency download; the frontend `npm ci` runs five times. Not a defect; cost/time.
6. **Data dictionary checked twice in CI** (`DataDictionaryPostgresTest` in `mvn verify` and `ci.yml:73-86`). Documented as deliberate (`ci.yml:74`). DUPLICATE.
7. **Export E2E, install-proof-style checks and every test tool except web-scan/install-proof are not in CI** (`docs/install/ci.md:22-23`). A regression in watched-folder intake, retention purge or export retries is caught only when someone runs them by hand. Gap.
8. **Most node test tools need Windows PowerShell** (`intake-paths.mjs:710`, `owner-run.mjs:281`, `owner-files.mjs:175`, `load-run.mjs:120`, `restore-rehearsal.mjs:160` call `LexaVaultTools.ps1`), so they cannot run in the Linux CI as is. Gap.
9. **`tools/vision-benchmark` probably no longer builds.** Its pom imports Spring Boot 3.3.2 and Jackson 2.18.9 BOMs (`tools/vision-benchmark/pom.xml:28-43`) and has no platform-core repository/BOM, while the product modules it depends on are Spring Boot 4.2 / Jackson 3 / platform-core 1.3.0. **0139:** no default models any more (`Run-VisionBenchmark.ps1:24-25` are empty; `--box-scale` added, `:31-32`). Not built in CI. Unsure (not compiled; read-only rule).
10. **`Update-LexaVault-DataDictionary.sh:25-29`** waits 60 s for the container and then carries on even if it never became ready (the PowerShell twin throws, `.ps1:47`); the following schema step then fails with a less clear message. Minor.
11. **`Initialize-LexaVault-LocalDatabase.sh`** has no development-build check (unlike `LexaVaultTools.ps1:127-131`); it relies on setup refusing a production jar. Minor.
12. **`ci.yml:62` and others hard-code the username** `mohankandar` in `settings.xml`. It is the owner's public account name, not a secret. Note only.
13. **ROUND-PROCESS names queue files that are not in the repository** (`QUEUE.md`, `QUEUE-B.md`, `TO-TEST.md`, `docs/process/ROUND-PROCESS.md:11, 22`), so a new session reading only the repo cannot follow it. Gap.

## Tests

- `backend/securedoc-api/src/test/java/com/securedoc/install/LicenceBuildTest.java` — production build refuses the dev-signed licence (`:55`), dev build ships the demo key and says so (`:104`), production is the default with no dev key (`:114`), demo step refuses a build without keys (`:83`).
- `DataDictionaryPostgresTest` — every table/column commented and the committed dictionary up to date (`:66`); rerun changes nothing (`:73`); a new uncommented column fails and names the update script (`:89-100`).
- `ExistingDatabaseStartPostgresTest` — the local start path on a pre-0037 database: demo step finishes and leaves the old tenant as it was (`:37-40`); mirrors `LexaVaultTools.ps1` exit-3 handling (`:122`).
- `DemoStepTest` — reads `install/demo/role-mapping-lexavault-demo.csv` for the group `Start-LexaVault-OIDC.ps1` uses (`:123-124`).
- `ApiDescriptionForScanTest` — every API endpoint is in the OpenAPI description used by ZAP (`:30`).
- `DestinationContractTest` — made-up profile matches its spec; a mismatching one is found; the published profile (env) is valid and usable (`:33-48`).
- `ErrorCodeGuidePdfTest` — makes and checks the error-code PDF the build requires.
- `frontend/.../src/security/uiFrameworkContract.test.ts` — script copies identical (`:39-45, 73-79`), build runs `test:ui-framework` (`:66-71`). `e2ePorts.test.ts` — port shift rules.
- `scripts/testing/Test-LexaVault-JavaLanguageServer.ps1` — 11 checks of the VS Code Java detection (manual, not in CI).
- `tools/vision-benchmark/src/test/**` — `OptionsTest`, `SamplesAndTruthTest`, `RoutingTest`, `FakeDataTest`, `ScorerTest`, `TextKindsTest`, `VisionClientTest` (run only by `Run-VisionBenchmark.ps1:47` `mvn package`).
- The CI jobs and `install-proof.mjs` are themselves the tests of the build script, package and install guide.
- **No test**: start/stop scripts (`Start-LexaVault-Local.ps1` model/vision checks, `-AiOff`), `Initialize-LexaVault-LocalDatabase.*` beyond the Postgres test above, scanner-bridge start script, `make-package.sh` contents outside the install proof, `check-product-names.sh` itself (no self-test of the regex or exclusions), every `.sh` install wrapper.

## Files read (main files of this area, with line counts)

Line by line:
- `.github/workflows/ci.yml` 356; `.github/workflows/install-proof.yml` 304
- `backend/pom.xml` 116; `backend/securedoc-agent/pom.xml` 16; `securedoc-ai/pom.xml` 37; `securedoc-api/pom.xml` 239; `securedoc-application/pom.xml` 67; `securedoc-domain/pom.xml` 35; `securedoc-infrastructure/pom.xml` 153; `securedoc-redaction/pom.xml` 16; `securedoc-scan-bridge/pom.xml` 80; `securedoc-setup/pom.xml` 81; `securedoc-test-support/pom.xml` 16; `securedoc-worker/pom.xml` 29
- `backend/licence-build/dev/META-INF/platform/licence-build.properties` 3, `licence-keys.json` 11; `backend/licence-build/production/META-INF/platform/licence-build.properties` 3
- `backend/securedoc-agent/.../AgentModule.java` 14 (and the same placeholder shape checked in `RedactionModule`, `TestSupportModule`)
- `CLAUDE.md` 114; `README.md` 74; `SECURITY-DEPS.md` 67; `.gitignore` 81; `.gitattributes` 23; `.gitleaksignore` 10; `.trivyignore` 2
- `Build-LexaVault-All.ps1` 191; `Build-LexaVault-All.sh` 151; `build-all.cmd` 2; `restart-ui.cmd` 23; `start-local.cmd` 2; `stop-local.cmd` 2; `start-scanner-bridge.cmd` 2; `stop-scanner-bridge.cmd` 2
- `Start-LexaVault-Local.ps1` 436; `Start-LexaVault-Local.sh` 138; `Stop-LexaVault-Local.ps1` 54; `Stop-LexaVault-Local.sh` 44; `Start-LexaVault-OIDC.ps1` 437; `Start-LexaVault-ScannerBridge.ps1` 279; `Stop-LexaVault-ScannerBridge.ps1` 31; `Start-Mock-Ollama-Node.ps1` 203 (0139: now `Start-Mock-AiServer.ps1`, 204); `Simulate-LexaVault-Scan.ps1` 47; `Stage-GoldenPath-WatchedIntake.ps1` 54; `Test-LexaVault-R1D.ps1` 30; `Test-LexaVault-UiFramework.ps1` 22; `Test-Security-Deps.ps1` 26; `Test-LexaVault-OidcSessionContinuity.ps1` 287 (header and paths; identical to the scripts/testing copy by diff)
- `docker/compose/postgres.yml` 20
- `scripts/README.md` 33; `scripts/testing/README.md` 6; `scripts/lib/LexaVaultTools.ps1` 188; `scripts/lib/LexaVault-JavaLanguageServer.ps1` 39; `scripts/LexaVault-OllamaParallel.ps1` 49; `scripts/Initialize-LexaVault-LocalDatabase.ps1` 52; `.sh` 70; `scripts/Invoke-LexaVault-DestroyCustomerKeys.ps1` 28, `.sh` 15; `scripts/Invoke-LexaVault-EraseReplay.ps1` 30, `.sh` 18; `scripts/Invoke-LexaVault-FirstEntity.ps1` 26, `.sh` 17; `scripts/Invoke-LexaVault-IdentityMigration.ps1` 28, `.sh` 15; `scripts/Invoke-LexaVault-SchemaStep.ps1` 39, `.sh` 20; `scripts/Setup-LexaVault.ps1` 62, `.sh` 27; `scripts/Update-LexaVault-DataDictionary.ps1` 63, `.sh` 39; `scripts/Test-LexaVault-DestinationContract.sh` 16; `scripts/Test-LexaVault-ExportE2E.ps1` 162; `scripts/test-lexavault-export-e2e.sh` 58; `scripts/package/make-package.sh` 30; `scripts/ci/check-product-names.sh` 50; `scripts/ci/product-names.txt` 1; `scripts/lexavault-rolling-runner.py` 39; `scripts/Invoke-LexaVault-FinalReleasePreflight.ps1` 326; `scripts/Invoke-LexaVault-PerformanceBaseline.ps1` 332; `scripts/Capture-LexaVault-AiEnvironment.ps1` 44; `scripts/Capture-LexaVault-PerformanceEnvironment.ps1` 54; `scripts/Summarize-LexaVault-AiBenchmark.ps1` 78; `scripts/New-LexaVault-ProductionSizingGuide.ps1` 115
- `test-tools/export-e2e/application-export-e2e.yml` 26; `test-tools/web-scan/web-scan.mjs` 107; `test-tools/owner-run/Run-OwnerRound.cmd` 5; `test-tools/intake-paths/Run-IntakePaths.cmd` 5; `test-tools/owner-run/README.md` 81; `test-tools/intake-paths/README.md` 54
- `docs/process/ROUND-PROCESS.md` 27; `docs/install/ci.md` 49; `docs/install/BUILD.md` 109; `docs/operations/BUILD.md` 59; `docs/README.md` 36; `docs/work/README.md` 49

Header, entry points and targeted greps (not every line):
- `scripts/Invoke-LexaVault-PerformanceCluster.ps1` 322; `Invoke-LexaVault-PerformanceSoak.ps1` 193; `Start-LexaVault-PerformanceCluster.ps1` 262; `Start-LexaVault-PerformanceClusterNode.ps1` 113; `Stop-LexaVault-PerformanceCluster.ps1` 46; `Stop-LexaVault-PerformanceClusterNode.ps1` 34; `Summarize-LexaVault-PerformanceBaseline.ps1` 231; `Summarize-LexaVault-PerformanceCluster.ps1` 280; `Summarize-LexaVault-PerformanceSoak.ps1` 143
- `scripts/testing/Create-DerivedRoutingFixture.py` 69; `DerivedRoutingMockDestination.py` 79; `Test-LexaVault-OidcSessionContinuity.ps1` 287; `Test-LexaVault-JavaLanguageServer.ps1` 59; `Test-LexaVault-UiFramework.ps1` 22
- `test-tools/install-proof/install-proof.mjs` 654; `intake-paths/intake-paths.mjs` 744; `owner-run/owner-run.mjs` 712, `PdfPages.java` 82, `expected.json` 85, `results/*.md` (6 files, 64-194); `first-entity/first-entity.mjs` 224; `load-run/load-run.mjs` 278; `restore-rehearsal/restore-rehearsal.mjs` 329; `two-servers/Invoke-TwoServerCheck.ps1` 562, `Measure-PipelineTiming.ps1` 168, `MakeCasePdf.java` 96; `no-redacted-values/Invoke-NoRedactedValueCheck.ps1` 399, `Start-FakeValueOllama.ps1` 164, `MakeFakeValuePdf.java` 51, `README.md` 30; `owner-files/owner-files.mjs` 216, `CheckDelivered.java` 152, `README.md` 23; `compliance-report/Invoke-ComplianceReportCheck.ps1` 619, `ExtractPdfText.java` 22, `README.md` 49; `policy-estimate/Invoke-PolicyEstimateCheck.ps1` 436, `Invoke-ConfirmStepRealData.mjs` 94, `MakeEstimatePdf.java` 42, `Stop-PolicyEstimateEnvironment.ps1` 23, `vite.realdata.config.mjs` 29, `README.md` 46; `vision-product/Invoke-VisionProductBenchmark.ps1` 175, `score.mjs` 138; `confidence-review/measure.mjs` 54; `document-type/measure.mjs` 151, `prompt-v1.txt` 15; `second-check/measure.mjs` 133; `lexavault-acceptance/README.md` 133, `Test-HelperGuards.ps1` 177 and `helpers/*.ps1` (10 files, 57-269; grepped for container and SQL)
- `tools/vision-benchmark/README.md` 79, `Run-VisionBenchmark.ps1` 50 (line by line), `pom.xml` 115 (lines 1-75 line by line); Java main sources (15 files, 8-542 lines, about 3,700 lines) and 7 test classes: headers, imports and existence of imported product classes only
- `test-data/golden-path-watched-intake-template/README.txt` and the `06-duplicate-*` manifests
- `docs/**` outside `docs/work` and `docs/data`: first lines and targeted greps for out-of-date markers (qwen3.5:4b, Kiro, removed UI framework, Enterprise Identity versions)

Main files: 93 read line by line or by header+grep as listed above (about 70 script/config files line by line).
