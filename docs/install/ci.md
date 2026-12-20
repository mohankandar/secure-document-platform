# CI (GitHub Actions)

Task 0042. Workflow: `.github/workflows/ci.yml`. Runs on every pull request to
`feature/lexavault-r1b-tenant-identity` and `main`, and on a push to `main` (task 0126: no push run on the integration branch, which only takes pull requests whose run already checked the merge). The one required check is **`ci-passed`**: it passes only when
every other job passed.
Also on demand on any branch (`workflow_dispatch`, task 0123). A push to `next` starts no run: each round's CI is its one pull request `next` → integration branch (`docs/process/ROUND-PROCESS.md`).

## Jobs

| Job | What runs | Same thing on your machine |
|---|---|---|
| `backend` | Java 21 (Temurin), `tesseract-ocr`, `mvn -B verify` in `backend/` with the PostgreSQL tests on, against a PostgreSQL 16 service container (`LEXAVAULT_TEST_PG_URL`, `_USER`, `_PASSWORD`). platform-core (the version in `backend/pom.xml`, `platform.version`, 1.3.0 today) from GitHub Packages through a `settings.xml` written in the job | Start a throwaway PostgreSQL (never `securedoc-postgres`), set the three `LEXAVAULT_TEST_PG_*` variables, then `cd backend; mvn -B verify` (the production build, without a development licence key; no test depends on the profile, task 0054) |
| `frontend` (4 parallel legs, task 0126) | Node 22, `npm ci`, then one of: `npm run build` + auth, vocabulary, ui-framework, oidc-signin (Chromium); tablet (WebKit); a11y shard 1/2; a11y shard 2/2 (Chromium). Together: exactly `test:standalone` | `cd frontend/securedoc-ui; npm ci; npm run build; npm run test:standalone` |
| `build-script` | Java 21, Node 22, `bash Build-LexaVault-All.sh --skip-tests`: the build script with its jar checks (task 0097) | `bash Build-LexaVault-All.sh --skip-tests` |
| `product-names` | `scripts/ci/check-product-names.sh`: fails if another product's name (the list in `scripts/ci/product-names.txt`) is in tracked code, SQL, JSON, XML, YAML, properties, scripts or styles. It skips everything under `docs/`, the install guides in `docs/install` included. Strict since task 0045: no baseline | `bash scripts/ci/check-product-names.sh` (Git Bash on Windows) |
| `security-scans` | Task 0051 (hardening). gitleaks 8.30.1 over the whole history (findings checked by hand and known to be no secret are in `.gitleaksignore` by fingerprint); Semgrep (image by digest) with the Java, TypeScript, React and secrets rules (a line checked by hand carries `nosemgrep` with its reason); Trivy 0.76.2 on the three jars and the screens' lock file (High and Critical; accepted ones in `.trivyignore`, each with its reason in `SECURITY-DEPS.md`); `npm audit` (the screens' own dependencies gate at High, development tools are counted). Downloads are checked by SHA-256. **A scan that fails is a failure** (P1-B): the job runs bash with pipefail, Semgrep's exit code and its own errors are checked, and an npm audit answer that is not an audit report fails the job; `scripts/ci/scan-gates.sh`, tested first by `scripts/ci/scan-gates.test.sh`. **Counts only:** the repository is public, so no finding's name or place is printed and no report is uploaded | Run the same tools locally (Docker images or the release binaries), with the reports kept outside the repository; `bash scripts/ci/scan-gates.test.sh` (needs jq) |
| `web-scan` | Task 0051 (hardening). A throwaway LexaVault (LOCAL mode, the demo files, a PostgreSQL service) and OWASP ZAP (image by digest): the baseline scan and the API scan, with an API description made from the controllers (`ApiDescriptionForScanTest`). Counts by risk only; fails on a High alert. `test-tools/web-scan/web-scan.mjs` | `node test-tools/web-scan/web-scan.mjs <jars> install/demo <openapi.json> <out>` with a throwaway database in `LEXAVAULT_SCAN_DB_*` and `ZAP_IMAGE`; on Windows with `ZAP_NETWORK=bridge` and `ZAP_TARGET=http://host.docker.internal:18051` (the app still listens on 127.0.0.1 only) |
| `ci-passed` | Needs the six jobs above, every frontend leg included | |

`test:standalone` is every frontend suite that runs without the app: `test:auth`, `test:vocabulary`,
`test:ui-framework`, `test:oidc-signin`, `test:tablet` (WebKit), `test:a11y`. The browser suites start their own Vite
server and mock the API and the identity provider. Not in CI: `scripts/Test-LexaVault-ExportE2E.ps1`
(it needs the backend jar, a database and the Ollama mock).

The product-name guard does not check:
- `docs/` (history) and `CLAUDE.md` (it states the rule);
- database history that can't change: changelog `017` (Liquibase keeps its file name, so the master changelog's line
  naming it is allowed), and migration `046` with its test `DocumentStoreNamesMigrationPostgresTest`, which rename the
  old stored values;
- the owner's Docker containers `sdv-postgres` and `sdv-vault`, which the safety lists in the scripts name so that no
  script ever touches them.

The frontend's "no screen names another product" test (`exportRules.test.ts`) reads the same names file.

## The secret

| Name | What | Scope |
|---|---|---|
| `PLATFORM_CORE_READ_TOKEN` | A GitHub token that can read the `mohankandar/platform-core` packages | `read:packages` only |

Repository secret of `mohankandar/secure-document-platform`. The job passes it in the environment; `settings.xml` only
names the variable (`${env.PLATFORM_CORE_READ_TOKEN}`), so the token is never written or printed. To set it from the
token you already use locally, without showing it:

```
$env:GITHUB_PACKAGES_TOKEN | gh secret set PLATFORM_CORE_READ_TOKEN -R mohankandar/secure-document-platform
```

Actions are pinned to full commit SHAs (the version is in a comment next to each).
