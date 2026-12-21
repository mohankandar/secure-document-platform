# CI (GitHub Actions)

Task 0042. Workflow: `.github/workflows/ci.yml`. Runs on every pull request to
`feature/lexavault-r1b-tenant-identity` and `main`, and on a push to `main` (task 0126: no push run on the integration branch, which only takes pull requests whose run already checked the merge). The one required check is **`ci-passed`**: it passes only when
every other job passed.
Also on demand on any branch (`workflow_dispatch`, task 0123). A push to `next` starts no run: each round's CI is its one pull request `next` → integration branch (`docs/process/ROUND-PROCESS.md`).

## Fast run and full run

The first job, `scope`, says which run this is (shown in the run's summary):

| Run | When | What runs |
|---|---|---|
| **Fast** (about 15 minutes) | started by hand on any branch except `next`, `main` and `merge/*`: a fix branch | `backend` without the PostgreSQL tests and without the data dictionary check; `frontend` auth/vocabulary/ui-framework/oidc-signin and tablet; `security-scans` without the jar build and Trivy (scan-gate test, gitleaks, Semgrep, npm audit); `product-names` |
| **Full** | started by hand on `next`, `main` or a `merge/*` branch, and every pull request or push | every job: the PostgreSQL tests, the data dictionary check, the two a11y legs, `build-script`, the jar build and Trivy, and the web scan in three parts |

Nothing reaches `next` without a full run: a batch's `merge/*` branch has its full run before it goes into `next`. `ci-passed` lets `build-script` and `web-scan` be skipped only in a fast run. **Only a full run reports the required check `ci-passed`:** a fast run's last job is named `ci-passed-fast`. Required checks go by commit and name, and a batch reaches `next` by fast-forward, so `next`'s head is often a fix branch's commit with a green fast run; under the same name that green would stand in for the round pull request's full run. If `scope` gives no answer the job is `ci-passed-fast` too, and the required check stays missing. Every job stops at 30 minutes (`scope`, `product-names` and `ci-passed` at 5).

**Caches.** Maven (`.github/actions/maven-cache`), npm (setup-node) and Playwright's browsers (by the lock file's hash) are cached. GitHub lets a run restore only caches saved on its own branch or on the default branch (`main`). A branch's first run therefore starts from `main`'s newest Maven cache and downloads what the poms changed since then: on 20 Dec the batch's first run spent 11 minutes in the security-scans jar build that way, where a later run on a branch with its own cache took half a minute. The ZAP image is pulled in its own step, so its time shows in the log.

**Maven asks no repository for what it cannot have** (`MAVEN_ARGS` at the top of `ci.yml`). The runners' Maven (3.10)
turns on a "prefix filter" by default: it fetches Maven Central's `.meta/prefixes.txt` and checks the first path it
denies (platform-core's BOM, which only GitHub Packages has) with a request to Central. When Central answers 429, each
of these requests goes through the retries (about 3.5 minutes each): on 20 Dec a backend job waited 7 minutes before its
first module. So the prefix filter is off (`aether.remoteRepositoryFilter.prefixes=false`, as on Maven 3.9), and a
groupId filter lets the platform-core repository serve only platform-core's groups
(`.github/maven-filters/groupId-github-platform-core.txt`: `com.documentplatform.platform`,
`com.documentplatform.identity`). Only a renamed platform-core group would need adding there: platform-core puts
every new module under `com.documentplatform.platform`. The filter cannot keep another repository (Central) from
serving those groups, so the backend and security-scans jobs run `scripts/ci/check-platform-core-origin.sh`. It reads
Maven's own record of where each file came from (`_remote.repositories` under `com/documentplatform`). Maven 3.9
names the repository `github-platform-core`; Maven 3.10 adds the SHA-1 of its address. The one hash accepted is
computed from the platform-core address in `backend/pom.xml`, so a repository with the same id and another address
fails. It also fails on a folder with files and no record, on no files at all, and on a pom naming no or two
platform-core addresses. Its tests: `bash scripts/ci/check-platform-core-origin.test.sh`. Run locally it reports
anything built and installed on this machine (recorded with no repository), which is right.

## Jobs

| Job | What runs | Same thing on your machine |
|---|---|---|
| `backend` | Java 21 (Temurin), `tesseract-ocr`, `mvn -B verify` in `backend/` with the PostgreSQL tests on (full run only: `LEXAVAULT_TEST_PG_URL` is empty in the fast run, which leaves them off), against a PostgreSQL 16 service container (`LEXAVAULT_TEST_PG_URL`, `_USER`, `_PASSWORD`). platform-core (the version in `backend/pom.xml`, `platform.version`, 1.3.0 today) from GitHub Packages through a `settings.xml` written in the job | Start a throwaway PostgreSQL (never `securedoc-postgres`), set the three `LEXAVAULT_TEST_PG_*` variables, then `cd backend; mvn -B verify` (the production build, without a development licence key; no test depends on the profile, task 0054) |
| `frontend` (parallel legs, task 0126) | Node 22, `npm ci`, then one of: `npm run build` + auth, vocabulary, ui-framework, oidc-signin (Chromium); tablet (WebKit); full run only: a11y shard 1/2; a11y shard 2/2 (Chromium). The full run's legs together: exactly `test:standalone` | `cd frontend/securedoc-ui; npm ci; npm run build; npm run test:standalone` |
| `build-script` | Full run only. Java 21, Node 22, `bash Build-LexaVault-All.sh --skip-tests`: the build script with its jar checks (task 0097) | `bash Build-LexaVault-All.sh --skip-tests` |
| `product-names` | `scripts/ci/check-product-names.sh`: fails if another product's name (the list in `scripts/ci/product-names.txt`) is in tracked code, SQL, JSON, XML, YAML, properties, scripts or styles. It skips everything under `docs/`, the install guides in `docs/install` included. Strict since task 0045: no baseline | `bash scripts/ci/check-product-names.sh` (Git Bash on Windows) |
| `security-scans` | Task 0051 (hardening). gitleaks 8.30.1 over the whole history (findings checked by hand and known to be no secret are in `.gitleaksignore` by fingerprint); Semgrep (image by digest) with the Java, TypeScript, React and secrets rules (a line checked by hand carries `nosemgrep` with its reason); full run only: Trivy 0.76.2 on the three jars and the screens' lock file (High and Critical; accepted ones in `.trivyignore`, each with its reason in `SECURITY-DEPS.md`); `npm audit` (the screens' own dependencies gate at High, development tools are counted). Downloads are checked by SHA-256. **A scan that fails is a failure** (P1-B): the job runs bash with pipefail, Semgrep's exit code and its own errors are checked, and an npm audit answer that is not an audit report fails the job; `scripts/ci/scan-gates.sh`, tested first by `scripts/ci/scan-gates.test.sh`. **Counts only:** the repository is public, so no finding's name or place is printed and no report is uploaded | Run the same tools locally (Docker images or the release binaries), with the reports kept outside the repository; `bash scripts/ci/scan-gates.test.sh` (needs jq) |
| `web-scan` (4 parts) | Task 0051 (hardening). Full run only, in four jobs side by side (`WEB_SCAN_PART`): `baseline`, and the API scan over three shares of the API's paths, `api-1of3`, `api-2of3` and `api-3of3` (every third path in name order, `test-tools/web-scan/scan-parts.mjs`; ZAP's limit 15 minutes a part, `WEB_SCAN_MAX_MINUTES`, and 3 a rule). An API part that did not run every rule to the end fails: ZAP calls a scan cut at its limit finished, so a hook saves the scan's progress and every rule's state before ZAP stops, and the part fails on progress below 100 or any rule not Complete ("NOT complete: … give the API scan more parts"). Each scan's minutes are printed. The scanned app writes its output straight into `app.log` (a file handle, never a pipe the script drains; D-047). Earlier results in the out folder (`baseline.json`, `api.json`, `ascan-state.json`) are removed before the scans, so a reused folder never passes on an earlier run. A throwaway LexaVault (LOCAL mode, the demo files, a PostgreSQL service) and OWASP ZAP (image by digest): the baseline scan and the API scan, with an API description made from the controllers (`ApiDescriptionForScanTest`). Counts by risk only; fails on a High alert. `test-tools/web-scan/web-scan.mjs` | `node test-tools/web-scan/web-scan.mjs <jars> install/demo <openapi.json> <out>` with a throwaway database in `LEXAVAULT_SCAN_DB_*` and `ZAP_IMAGE`; on Windows with `ZAP_NETWORK=bridge` and `ZAP_TARGET=http://host.docker.internal:18051` (the app still listens on 127.0.0.1 only). Without `WEB_SCAN_PART` both scans run over the whole description, as before. `node --test test-tools/web-scan/scan-parts.test.mjs` tests the split (CI runs it in each part before the scan) |
| `ci-passed` | Needs `scope` and the six jobs above, every frontend leg and web-scan part included; in the fast run `build-script` and `web-scan` may be skipped | |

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
