# LexaVault

LexaVault is the mortgage/real-estate secure-document processing application built on the `secure-document-platform` codebase. The repository contains the Java 21 backend, React/TypeScript frontend, scanner bridge, local/demo infrastructure, reusable test tooling, and the current canonical product/architecture documentation.

## Current baseline

- LexaVault V1 product behavior: **VERIFIED / FROZEN**.
- Enterprise Identity Administration R1: **VERIFIED / FROZEN**.
- Browser OIDC session continuity: **VERIFIED / FROZEN**.
- The old SecureDocs UI Framework (`components/ui`, `PageScaffold`) and the old screens were removed by task 0117 (2026-11-28). The Case File screens (`frontend/securedoc-ui/src/studio`) are the only screens; their look and structure are frozen. The remaining build guardrails are in `frontend/securedoc-ui/src/security/uiFrameworkContract.test.ts`.
- Market-Ready Visual Design R1 (R1A-R1D): **VERIFIED / FROZEN** after desktop/laptop/iPad acceptance and independent review.
- Dependency Security Hardening R1: **VERIFIED / FROZEN WITH 2 ACCEPTED MODERATE FRONTEND FINDINGS**. Jackson was aligned at `2.18.9` (task 0056: Jackson 3, with Spring Boot 4.2); frontend Vite is `6.4.3`; no critical findings are known from the completed checks. See `SECURITY-DEPS.md` for scope and limitations.
- Shared identity comes from platform-core (`com.documentplatform.platform:platform-identity-*`, the version is `platform.version` in `backend/pom.xml`, `1.3.0` today, through `platform-bom`), read from GitHub Packages: see `docs/install/BUILD.md` for the `~/.m2/settings.xml` entry. It replaced Enterprise Identity 0.3.0 in task 0037; task 0041 moved it to the release. Setup runs from its own jar (`backend/securedoc-setup`).
- The Liquibase master changelog (`backend/securedoc-infrastructure/src/main/resources/db/changelog`) runs migrations through `097-keep-at-most-7-days.xml` today. The database is described in `docs/data/DATA-DICTIONARY.md`.

## Start here

Read these before making changes:

1. `CLAUDE.md` for the working rules, the frozen areas and the current known state
2. `docs/design/LOGIN_CUSTOMER_ENTITY_DESIGN.md`, the current plan
3. `docs/architecture/maps/README.md` and the code map for your area
4. `docs/continuity/CURRENT_STATE.md` (the V1 state of 2026-10-06) and `docs/continuity/DEVELOPMENT_WORKING_AGREEMENT.md`
5. the relevant current file under `docs/product`, `docs/architecture`, `docs/security`, `docs/operations`, or `docs/api`

Historical visual candidate notes and superseded implementation handoffs are intentionally excluded from the clean source tree. Current source and canonical documentation are authoritative.

## Build

Prerequisites: Java 21, Maven, Node.js/npm, and read access to platform-core's packages on GitHub Packages (see `docs/install/BUILD.md`).

```powershell
.\Build-LexaVault-All.ps1
```

The normal build includes the frontend UI build guardrails (`npm run test:ui-framework`, which runs `src/security/uiFrameworkContract.test.ts`).

Run only those guardrails:

```powershell
.\Test-LexaVault-UiFramework.ps1
```

## Local runtime

LOCAL/demo mode:

```powershell
.\Start-LexaVault-Local.ps1 -ScannerMode SIMULATOR -AiModel qwen3.5:9b
```

OIDC/demo mode:

```powershell
.\Start-LexaVault-OIDC.ps1 `
  -IssuerUri "http://localhost:8181/realms/document-platform-local" `
  -Audience "lexavault-api"
```

See `docs/operations/LOCAL_RUN.md`, `docs/security/IDENTITY_AND_TENANCY.md`, and `scripts/README.md` for operational details.

## AI settings

LexaVault talks to its AI server through one connector that uses the OpenAI-compatible chat format (`{link}/v1/chat/completions`, text and page images). The product names no model: the AI link and the two model names are set at install. If no link or text model is set, the app still starts, the AI shows as "not configured", and the pages that need the AI go to a person.

Settings live in `lexavault-ai.properties` beside the app (another place can be named with `SECUREDOC_AI_SETTINGS`), or in `SECUREDOC_AI_*` environment variables. IT changes the file and restarts the app.

```properties
# lexavault-ai.properties (never committed; the repository ignores it)
securedoc.ai.base-url=http://localhost:11434
securedoc.ai.model=<text model name, as the AI server names it>
securedoc.ai.vision.model=<vision model name>
# Optional:
# securedoc.ai.vision.base-url=<the vision model's own link, when it is not the AI link>
# securedoc.ai.api-key=<key, if the AI server needs one>
# securedoc.ai.reasoning-effort=none   (sent as the standard reasoning_effort on every AI request; see below)
# securedoc.ai.pin-enabled=true   (install option, off by default: every AI server must be local or private
#                                  and must offer the named model, or the start is refused)
```

For local development, put the file at the repository root. `Start-LexaVault-Local.ps1`, `Start-LexaVault-OIDC.ps1` and `Start-LexaVault-Local.sh` read the model names from it (or from `-AiModel` / `SECUREDOC_AI_MODEL`), and pass the file to the app.

**A model that thinks before it answers** (task 0149). Some models write a long "thinking" text before the answer. It uses the answer room, so the answer comes back empty or cut short, and the pages go to a person. The log then says `AI_ANSWER_CUT_SHORT` and names the two settings. `securedoc.ai.reasoning-effort` is sent as the standard `reasoning_effort` on every AI request when it is set (text, second check, summary, names, vision, warm-up); empty, nothing is sent. `none` turns thinking off on servers that support it (Ollama's OpenAI-compatible endpoint does, for models that can turn it off). Local runs (the `local` profile, the start scripts and the owner-run tool) use `none` unless the file or `SECUREDOC_AI_REASONING_EFFORT` says otherwise. A server that can't turn thinking off needs a larger `securedoc.ai.max-output-tokens` instead.

**The vision answer's limit** (task 0153). `securedoc.ai.vision.max-output-tokens` (`SECUREDOC_AI_VISION_MAX_OUTPUT_TOKENS`) is the most a vision answer may hold, 4096 by default. A page whose answer is still cut short is read again in two halves, top and bottom, that share 10 % of the page's height; the log says `VISION_PAGE_READ_IN_HALVES`. A half that is still cut short sends the page to a person. The page image is sent before the prompt text, as the vision model reads it best (measured in task 0153).

**Set the AI server's own context length and keep-alive.** The chat format does not carry them, so they are the AI server's settings. Too small a context length cuts long pages short, and the AI then misses values on them. For a local server the start scripts set `OLLAMA_CONTEXT_LENGTH=8192` and `OLLAMA_KEEP_ALIVE=30m` on the server they start. A production install must set the same, or its server's equivalent, on its AI server.

## Repository layout

- `backend/` — Maven multi-module backend, scanner bridge, AI/redaction/application/infrastructure/API/test-support modules.
- `frontend/securedoc-ui/` — React/TypeScript application (the Case File screens in `src/studio`) and its tests.
- `docker/` — local supporting infrastructure.
- `scripts/` — reusable build/performance/testing helpers.
- `test-data/` and `test-tools/` — reusable acceptance fixtures and test tooling.
- `docs/` — current product, architecture, security, operations, testing, training, continuity, and design documentation.

## Clean-source policy

Generated outputs and local state must not be committed or packaged: `.git`, `.idea`, `.vscode`, `.run`, `target`, `node_modules`, `dist`, `.runtime`, logs, coverage, Playwright output, local processing storage, watched-intake data, performance/release evidence directories, generated helper `.class` files, and non-example `.env*` files are excluded by `.gitignore`.
