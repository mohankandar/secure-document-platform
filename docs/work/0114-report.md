# Report 0114: LexaVault install proof

Date: 2026-11-28
Branch: `feature/0114-install-proof` (PR #64)
Outcome: **DONE.** The proof installs LexaVault from its package alone, as `docs/install/INSTALL.md` says, and passes every
step on a clean Linux and a clean Windows runner (run 46167753863).

## Answers used (design chat, 2026-11-28; confirmed by the owner 09:45)
- **Q1:** the package is a **development build with the demo licence** until the first tagged release with production keys
  (0088). The build kind is a workflow input (`build: development | production`); the summary says which.
- **Q2:** a native Keycloak (its own zip) on both systems. A throwaway one on the runner only.

## What is built
- **The package** (`scripts/package/make-package.sh`): `lexavault.jar`, `lexavault-setup.jar`, `lexavault-scan-bridge.jar`,
  `ui/`, `install/`, `docs/` (the install guides) and `VERSION`. Built once on Linux, installed on both runners from the
  artifact alone.
- **The previous package** (job `previous package`): the previous build, packaged by this build's package script, for the
  upgrade step. A release upgrades from the previous `v*` tag; a monthly or manual run from the latest tag before it (the
  commit before while there is none); a pull request from its base.
- **The proof** (`test-tools/install-proof/install-proof.mjs`, one script for both systems) and **the workflow**
  (`.github/workflows/install-proof.yml`): on every `v*` tag, monthly (the 4th, 05:23 UTC), by hand, and on a pull request
  that changes the proof, the package, the install guides or the install commands. A release, monthly or manual run that
  fails opens one `install-proof` issue (or comments on the open one) naming the failed job and step. The monthly run starts
  once this reaches `main` (GitHub runs schedules from the default branch only).
- Throwaway services on the runner, each from its own zip, pinned by SHA-256: **Keycloak 26.8.2** (one realm, one person with
  the processor and supervisor groups, one administrator with Business Admin, IT Admin and Platform Operations) and
  **Vault 1.21.4** in development mode with Transit, one per installation. The stand-in AI server answers with two findings.

## Results (run 46167753863, both green)
| Step | Linux | Windows |
|---|---|---|
| 1. No secret in the package (544 files) | PASS | PASS |
| Throwaway login system and key service | PASS | PASS |
| 2. Database, two accounts, schema step with the owner account | PASS | PASS |
| 3. Setup (with the customer's keys), the first entity by the install command, LexaVault starts with the everyday account, health UP | PASS | PASS |
| 4. A person signs in; processing storage set by Platform Operations; one document: intake, redaction, **2 findings decided in review**, delivery; no redacted value in the delivered file | PASS | PASS |
| 5. Stop and start again: the case is still COMPLETED | PASS | PASS |
| 6. Backup (`pg_dump`), restored to a test copy; the schema step reads it | PASS | PASS |
| 7. **Upgrade** from the previous build (`289587b`): its own database and case, then stop, new schema step, start; the old case is still COMPLETED and a new case goes through | PASS | PASS |
| **Install time (steps 2 and 3)** | **33 s** | **55 s** |
| Whole proof | 198 s | 341 s |

The app now starts as the guide says (`java -jar lexavault.jar`, no profile, settings in the environment) and signs people in
with real tokens of the login system; the earlier runs used the local development profile and trusted headers.

## What the proof found
1. **An installed LexaVault could not start (fixed).** Without a profile, Spring ran Liquibase at start with a changelog path
   that does not exist, and the app stopped (LV-SYS-003). The earlier report's point 4 ("without a profile this is already
   the default") was wrong. **Fixed** in `application.yml`: Liquibase is off by default (the schema step makes the tables;
   the everyday account could not), with the right changelog path; the local development profile still turns it on. Test:
   `SchemaAtStartTest` (2). Every start script and test uses the local profile, so nothing else changes.
2. **The everyday account could not run LexaVault (fixed earlier in this task).** The schema step now gives it data rights on
   LexaVault's tables (audit add-and-read only). `SchemaStepPostgresTest.theRuntimeUserWorksOnLexaVaultsTablesAndNeverChangesTheAuditTrail`.
3. **After any restart, documents are refused for up to 30 seconds (not fixed: for a follow-up).** A server that stopped in the
   last 30 s still counts as an active node, and a local-folder processing storage takes no document while two nodes count
   (`LocalFileStorageAdapter.ensureProviderSafeForCurrentTopology`): an upload in that time gets HTTP 502 LV-SYS-002 "LexaVault
   can't read or write its document storage", not retryable. The proof saw it after the upgrade restart (it waits 6 to 12 s
   now, and says so). The first-entity command causes the same right after install (activation refused, LV-CFG-001). A
   possible fix: a server removes its node row when it stops cleanly, and the refusal is retryable with a plain message.
   **For the design chat: queue a small fix task.**
4. **Guide fixes** (`docs/install/INSTALL.md`):
   - "What you need": the key service (Vault with Transit) and the login system; Tesseract OCR (earlier).
   - Step 3: setup's key-service settings (`PLATFORM_SETUP_VAULT_ADDR`, `_TOKEN`); the first-entity command
     (`--activate-first-entity --entity-slot --entity-name`) with its answers and exit codes.
   - Step 4: the sign-in settings (`SECUREDOC_SECURITY_OIDC_ISSUER_URI`, `_AUDIENCE`, `_PROVIDER_ID`), the storage folder,
     the erase log's location (`PLATFORM_ERASELOG_LOCATION`, required), the key service's settings, the delivery setting.
     Readiness is `/actuator/health` answering 200: `/actuator/health/readiness` exists only on Kubernetes.
   - New step 5: Platform Operations sets the processing storage (add, test, make default; refused for about 30 s right after
     the first-entity command; "Ready" when every server checked it). Without it no document can be stored.
   - New step 8: upgrade (backup, stop every server, the new schema step, start, check).
5. **For 0088:** leave `application-local.yml` out of a production package (it holds the local development database
   default; the proof allows exactly that value, by its SHA-256).
6. The previous build (before this task) needs two allowances to start as an install, both stated in the proof's result:
   Liquibase switched off (point 1) and the owner account (point 2). Both go away once this is merged: the next upgrade proof
   starts from a build that has the fixes.

## Not proven here
- A production package (no production licence keys yet, Q1).
- The key service's own logins: the throwaway Vault's root token stands in for setup's `platform-crypto-setup` login and
  LexaVault's AppRole with `platform-crypto-app`.
- The screens (the proof uses the API, as the screens do) and the Scan Bridge.

## Tests run
- `SchemaAtStartTest` (2, new), `SchemaStepTest`, `LocalOidcSigninTest`, `DemoStepTest`: 15 tests, pass.
- Full backend build with tests (`cd backend; mvn -Pdev-build clean install`): **BUILD SUCCESS**, every module; the API
  module ran 1017 tests (130 skipped: the PostgreSQL tests, which need `LEXAVAULT_TEST_PG_*`; CI's backend job runs them).
  The first run had one error, `ProfileDestinationDeliveryTest.aLostAnswerIsRepeatedWithTheSameIdsAndStoredOnce` ("failed
  at step open"); that class then passed 3 times of 3 alone (32 tests each) and the second full build passed: an
  **intermittent** failure in a module this task does not change. For the design chat: noted, not chased here.
- The install proof in GitHub Actions: 22 runs in all; the fixes above came from runs 12 to 21; run 22 (46167753863) passed
  on both systems.

No other product's name or behaviour in code.
