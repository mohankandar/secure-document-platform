# LexaVault: working instructions for Claude Code

These instructions apply to every session in this repository. The owner (Kr) makes the business decisions and approves every merge. Claude writes the code.

- Before changing code, read `docs/architecture/maps/README.md` and the map for your area. Update that map in the same commit as the change. A change that leaves its map wrong is not finished.
- Commits and PRs carry no AI attribution lines (no Co-Authored-By: Claude or similar, no 'Generated with' lines).

## What this repository is

LexaVault (`secure-document-platform`) takes in PDF documents, finds sensitive information, redacts it permanently, verifies the result and delivers it. It is a document processor, not a document store. Java 21, Spring Boot, a multi-module Maven backend under `backend/`, and a React, TypeScript and Vite frontend under `frontend/securedoc-ui/`.

Related repositories on this machine:

| Repository | Location | Branch, or how LexaVault uses it |
|---|---|---|
| LexaVault (this one) | `C:\dev\lexavault\secure-document-platform` | `next` (the working branch; work branches are taken from it) |
| platform-core (shared libraries, identity included) | `C:\dev\platform-core` | LexaVault uses released versions only, from GitHub Packages: `platform.version` in `backend/pom.xml` (1.3.0 on 2026-12-20) |
| Secure Document Vault (SDV) | `C:\dev\sdv\secure-document-vault` | a separate product; LexaVault does not depend on it |
| Enterprise Identity (shared library, 0.3.0) | `C:\dev\shared\enterprise-identity-parent` | no longer used by LexaVault (task 0143); sign-in uses platform-core's identity modules instead |

## Read these before changing anything

1. `docs/design/LOGIN_CUSTOMER_ENTITY_DESIGN.md`: the agreed design for login, customers and entities, and the order of work (section 12). This is the current plan.
2. `docs/continuity/CURRENT_STATE.md`: what is verified and frozen.
3. `docs/architecture/LEXAVAULT_R1B_TENANT_IDENTITY.md`: the R1B tenant-identity work (its record; sign-in now uses platform-core).

`docs/continuity/DEVELOPMENT_WORKING_AGREEMENT.md` names a different tool as the code owner. That part is out of date: Claude now writes the code. Its other rules still apply.

## Rules

**Proof before commit**
- Never commit code that has not been built and tested. With every change, report the exact commands run and what passed or failed.
- If something fails, show the failure and stop. Do not change tests to make them pass without saying so.
- Add or adjust tests with each change. Anything unclear must be refused, not guessed (fail closed).

**Branches**
- One branch per piece of work, taken from `next`; its pull request goes into `next`.
- Do not commit to `main`. Do not push, merge or rewrite history unless the owner says so in the session.
- `next` (task 0123) collects each round's finished tasks (`docs/process/ROUND-PROCESS.md`). It has no branch protection, but **no session ever force-pushes `next`** or rewrites its history.

**Frozen areas.** Change these only for a demonstrated regression, and ask first:
- V1 document processing behaviour.
- Enterprise Identity R1, and OIDC session continuity.
- The Case File screens' look and structure (`frontend/securedoc-ui/src/studio`). Task 0117 (owner 2026-11-28) removed the old screens and the old UI framework (`components/ui`, `PageScaffold`); the build guardrails that remain are in `src/security/uiFrameworkContract.test.ts`.

**R1B guardrails**
- Sign-in uses platform-core identity; shared-issuer is the normal path. The old R1B setting and migration 037 are removed.

**Database (task 0118)**
- Before writing SQL, a query for the owner, or a migration: read docs/data/DATA-DICTIONARY.md. Every new table or column needs a comment in its changelog.
- LexaVault tables: `remarks` in the changelog. platform-core tables: `backend/securedoc-api/src/main/resources/db/comments/platform-tables.sql`. Then run `scripts\Update-LexaVault-DataDictionary.ps1` and commit `docs/data`. CI fails on a missing comment or a stale dictionary.

**Secrets**
- No secrets in the repository, in logs or in the chat.
- Never open, print or copy anything under `C:\dev\sdv\secrets`.
- Never print database passwords or tokens. Refer to where they are stored.

**Local services.** These Docker containers hold real development data: `securedoc-postgres`, `sdv-postgres`, `sdv-vault`, `lexa-keycloak`, `lexa-keycloak-db`.
- Do not remove or recreate them, and do not delete their volumes.
- Do not run `docker compose down` against them.
- Never initialize, reset or reseal the Vault.
- For a test that needs a database, create a separate throwaway database or container and remove only that.

**Files**
- Do not delete untracked runtime folders such as `.run` or `backend/securedoc-storage`.
- `frontend/securedoc-ui/.env.local` is a local, ignored file. Leave it as it is.

**Ask before**
- Any database schema change.
- Adding or upgrading a dependency.
- Deleting files.
- Anything in a frozen area.

**How to report.** The owner prefers short, plain answers: what changed, what was run, what passed, what is next. No long background.

## Work routine

Tasks and reports live in `docs/work/`. When the owner says "do the next task", follow `docs/work/README.md`: find the highest-numbered task with no report, do it, and write the matching report. Work that did not come from a task file still gets a report if it changed code.

## Environment (Windows)

- Java 21 (Temurin), Maven 3.9.16, Node 22, Git, Tesseract 5.4, and a local AI server. The AI is the customer's OpenAI-compatible link; the local development models are named only in the ignored `lexavault-ai.properties` (README, "AI settings").
- PostgreSQL runs in Docker on port 5432.
- platform-core (its version is `platform.version` in `backend/pom.xml`; sign-in uses its `platform-identity-*` modules) is read from GitHub Packages (`docs/install/BUILD.md`). The backend no longer depends on the Enterprise Identity library.

| Task | Command (from the repository root) |
|---|---|
| Full build with tests | `.\Build-LexaVault-All.ps1` |
| Backend only (local build, accepts the demo licence) | `cd backend; mvn -Pdev-build clean install` (a production build omits `-Pdev-build`; it carries no development key and refuses the demo) |
| Start locally | `.\Start-LexaVault-Local.ps1 -ScannerMode SIMULATOR` (models from `lexavault-ai.properties`) |
| Stop locally | `.\Stop-LexaVault-Local.ps1` (stops the apps and leaves the database running) |
| Restart the frontend only | `.\restart-ui.cmd` |

The app is at http://localhost:5173 and the backend at http://localhost:8080.

## Known state on 2026-11-24

- The full build passes on this machine, with 572 backend tests (domain 51, application 205, scan bridge 47, infrastructure 14, API 255; counted 2026-11-20, task 0018; the counts have grown since).
- Frontend: `cd frontend/securedoc-ui; npm run test:standalone` runs every frontend suite that needs no running app (`test:auth` 10, `test:vocabulary` 90, `test:ui-framework` 8 (after task 0117), `test:oidc-signin` 69, `test:tablet` 55 in WebKit with iPad settings; counted 2026-11-19, U021 follow-up; the counts have grown since). `test:tablet` needs Playwright's WebKit once per machine: `npx playwright install webkit`. The standard build does not run it; run it with every frontend change.
- Surefire 3.5.2 is pinned in backend/pom.xml for every module. Before that, the 5 infrastructure test classes ran only where Maven's own default Surefire supported JUnit 5 (Maven 3.9 on Windows did, Maven 3.8.7 on Ubuntu did not).
- Enterprise Identity is at **0.3.0** (tag `v0.3.0`, entity admission); SDV still uses 0.2.0. LexaVault now uses platform-core's identity modules instead (no `enterprise-identity` dependency in its poms; checked by task 0143).
- **Phase 1b is done** (reports 0011 and 0012): the login and entity rules (entity admission, entity choice, group-to-role rules, machine admission, actor ids) now live in the Enterprise Identity library, package `com.documentplatform.identity.admission`. **New login and entity rules are written in the library, not in LexaVault.** LexaVault keeps only its seam: `OidcTenantMembershipResolver`, `TrustedActorResolver`, `ProductEntityRoleCatalog`, `IdentityAdmissionMapping`, its own tables and SQL, roles and capabilities. The library owns no tables and no setting names (`SCHEMA_CONTRACT.md` in the library lists what a product must provide).
- **Sign-in (0058):** platform-core identity is the only OIDC path, for one or several entities. The Phase 1 environment (`test-tools/phase1-shared-issuer`) is retired: it needed migration 037 and the old identity tables, which are gone. Reports 0004 to 0009 stay as its record.
- The newest (Case File) design has the entity switch at the top right (task 0009). The single-entity sign-in race on the dev server is fixed (task 0008).
- Browser-test ports (task 0068): queue A sets nothing (base 15175), queue B sets `LV_E2E_PORT_BASE=15275`, queue C sets `LV_E2E_PORT_BASE=15375` before any Playwright suite, so the sessions don't wait for each other.
- GitHub runs CI (`.github/workflows/ci.yml`, since task 0042) and the install proof (`install-proof.yml`).

## Independence rule (owner, 2026-11-22)

- LexaVault uses platform-core's libraries. Platform-core never knows about LexaVault, and LexaVault never depends on Vero (SDV) or any other product.
- No code is written around another product's behaviour. A destination's or sender's specific answers (busy, duplicate, sign-in, status codes) are **profile data**, never code. Code says "destination" or "sender", never "Vero" or "SDV".
- Known exception, to be removed in switch-over part 3: `SdvDeliveryAdapter`. Don't add to it or copy its approach.
- Every task report states: "No other product's name or behaviour in code", or lists each exception and its planned fix.

## Test virus files are opt-in (owner, 2026-11-23)

- No file in this repo, no build output and no jar may hold a virus test signature (EICAR or similar): desktop antivirus (Norton on the owner's laptop) blocks it.
- Scanner tests use a **harmless placeholder** by default. The real EICAR file is built in memory at run time and used only when **`RUN_EICAR_TESTS=true`** (no test reads it and CI does not set it yet; checked by task 0143). Use platform-core's testkit `Eicar.testFile()`; never write your own copy.
