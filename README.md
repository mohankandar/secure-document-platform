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

## Repository layout

- `backend/` — Maven multi-module backend, scanner bridge, AI/redaction/application/infrastructure/API/test-support modules.
- `frontend/securedoc-ui/` — React/TypeScript application (the Case File screens in `src/studio`) and its tests.
- `docker/` — local supporting infrastructure.
- `scripts/` — reusable build/performance/testing helpers.
- `test-data/` and `test-tools/` — reusable acceptance fixtures and test tooling.
- `docs/` — current product, architecture, security, operations, testing, training, continuity, and design documentation.

## Clean-source policy

Generated outputs and local state must not be committed or packaged: `.git`, `.idea`, `.vscode`, `.run`, `target`, `node_modules`, `dist`, `.runtime`, logs, coverage, Playwright output, local processing storage, watched-intake data, performance/release evidence directories, generated helper `.class` files, and non-example `.env*` files are excluded by `.gitignore`.
