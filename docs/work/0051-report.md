# Report 0051: hardening (security self-test)

Date: 2026-11-28
Branch: `feature/0051-hardening-self-test` (PR #67), from `origin/feature/lexavault-r1b-tenant-identity` at `69ab4a8`
Outcome: **DONE.** Both owner questions answered (below); the remaining follow-ups are for the design chat. The repository is public: this report names the rules
that now hold, not how anything could be misused. Every finding, its rating and its details are in the local file
`queue\0051-security-findings-NOT-PUBLISHED.md` (outside the repository), numbered as below.

## 1. Scans in CI (`.github/workflows/ci.yml`, both part of `ci-passed`)
| Job | What | First result |
|---|---|---|
| `security-scans` | gitleaks 8.30.1 over the whole history; Semgrep (image by digest) with the Java, TypeScript, React and secrets rules; Trivy 0.76.2 on the three jars and the screens' lock file (High and Critical); `npm audit` (the screens' own dependencies gate at High, development tools counted). Downloads checked by SHA-256 | secrets 0, code 0, dependencies 0 High/Critical (screens 0; development tools 0 after the vite update) |
| `web-scan` | OWASP ZAP (image by digest): baseline scan and API scan against a throwaway LexaVault (LOCAL mode, throwaway database), with an API description made from the controllers (`ApiDescriptionForScanTest`); 20-minute limit | High 0, Medium 0; baseline 1 Low and 1 Info, API scan 2 Low and 2 Info (in CI). Triaged locally: an expected content type on the CSV exports and client errors for the scan's made-up ids; no finding |

Counts only: no finding's name or place is printed and no report is uploaded. Details come from running the same tools
locally (done in this task; raw results kept outside the repository). Known non-findings are listed by fingerprint in
`.gitleaksignore` (5, all checked: test markers, names) and marked `nosemgrep` with their reason (11 lines: fixed SQL text
with bound values, and the scan tool's own loopback call). Accepted dependency advisories: `.trivyignore` (none) and
`SECURITY-DEPS.md`. `docs/install/ci.md` describes both jobs and how to run them locally.

## 2. Tests (in the suites)
| Area | Test | Result |
|---|---|---|
| Entity separation, every endpoint | `EntitySeparationAppPostgresTest`: the running app on PostgreSQL, a second entity with a processed case; a person of the first entity with every entity role calls every API endpoint (read from the app's own request mappings) with the second entity's ids | 264 calls, nothing of the other entity's cases in any answer, its rows unchanged; found finding 7 (fixed) |
| Sign-in tokens | `SignInTokenRulesTest`: the real decoder bean with a stand-in login system | only tokens signed with its key, for this audience and issuer, in time |
| Uploads | `PdfBoxIntakeValidationAdapterTest` (4 new) | files that only look like a PDF refused; a looped page tree refused at once; a hugely compressed page inspected quickly; finding 2 (fixed) |
| Paths | `LocalWatchedFolderSourceAdapterTest` (4 new), `LocalFolderDeliveryNamesTest` | findings 1 and 13 (fixed); delivery names stay in their folder |
| Output | `HiddenContentInOutputTest.hardeningNoRedactedValueCanBeCopiedOrFoundInAnEarlierRevision` | no redacted value in copied text, any stream, without separators, or in an earlier revision |
| Headers | `ResponseHeaderRulesTest` | browser protections on every answer in both modes; CORS listed origin only, no credentials; no cookie, no session |

## 3. Review by a fresh session
A subagent with no build context reviewed sign-in and entity separation, file handling, export, the audit and the
no-redacted-value rule. Its findings are 9 to 13 in the local file; it confirmed the rest sound (list there).

## What changed in the product (each small and contained)
- **Hardening: intake refuses a page larger than 50 inches on a side** (user unit included; A0 and ANSI E fit), LV-INT-008
  "A page is larger than 50 inches (127 cm) on a side". `CaseLimits.MAX_PAGE_SIDE_POINTS`, `PdfBoxIntakeValidationAdapter`.
- **Hardening: a watched-folder drop is a plain folder of plain files.** A drop that is, or holds, a link or a junction is
  refused as a whole (UNSUPPORTED_FILE); a copied drop leaves links out. `LocalWatchedFolderSourceAdapter`.
- **Hardening: a case is started and leased only within its own entity.** `POST /api/v1/packages/{id}/process` answers
  "not found" for a case of another entity; a processing lease is taken only for a case of the entity named.
  `PackageWorkflowController`, `JdbcPackageProcessingLeaseAdapter`.
- Frozen areas: none touched beyond these fixes. The intake limit and the watched-folder rule change what is refused at
  intake (only files no real case has); V1 processing is otherwise unchanged.

## Follow-ups
- **Q1 answered (owner, 2026-11-28): `vite` updated 6.4.3 → 6.4.6** (a patch release; it cleared the one High advisory, in the development server only). `npm audit`: 0 High/Critical; the 2 accepted Moderate React Router advisories remain.
- **Q2 answered (owner, 2026-11-28): an installation base folder for derived-delivery file shares** (finding 9): IT sets it at install; each entity writes only in its own sub-folder; a destination outside it is refused on save and at delivery; existing ones outside it stop until moved. **For the design chat: a task** (new setting, install guide, a check on save and at use, tests).
- For the design chat (tasks): finding 10 (outbound rules: honour the installation's hosted / internal-address settings and
  connect to the checked address, in polling, derived delivery and the connection test); finding 8 (10 endpoints answer
  500 on a body without its fields: a plain 400); finding 12 (a private temporary folder, swept at start). Finding 3 is
  task 0125.

## Tests run
- New and changed tests, each run alone: `SignInTokenRulesTest` 5, `ResponseHeaderRulesTest` 3, `LocalFolderDeliveryNamesTest` 1, `PdfBoxIntakeValidationAdapterTest` 7, `LocalWatchedFolderSourceAdapterTest` 18 (the link tests on Linux in a throwaway container: red without the fixes, green with them; on Windows they skip without the link privilege), `HiddenContentInOutputTest` 8, `EntitySeparationAppPostgresTest` 1 (264 calls; red without the case and lease fix, green with it), `ApiDescriptionForScanTest` 1.
- Full backend build with the PostgreSQL tests on (`cd backend; mvn -Pdev-build clean install`, throwaway PostgreSQL container): every module passed except one error in the API module, `NoRedactedValueSavedTest.aComplianceReportOfTheseRecordsHoldsNoValue` ("Local AI provider timed out") while the browser suites ran on the same machine; that class passed alone (4 of 4) and in CI.
- CI on PR #67 at `29a4b2e`: `ci-passed` green (backend, frontend, build-script, product-names, security-scans, web-scan; the install proof green on both systems). One backend run failed on a Maven Central download and passed when run again.
- No-redacted-value check (`test-tools/no-redacted-values/Invoke-NoRedactedValueCheck.ps1`): PASS, 0 matches in the database, logs, push answers and audit exports.
- Compliance report check (`test-tools/compliance-report/Invoke-ComplianceReportCheck.ps1 -DbPort 55451 -AppPort 18451`): 127 of 127 PASS, run with `SECUREDOC_AI_PROVIDER=heuristic`. **The script itself no longer starts the app as it is** (since 0110: the local profile names the text model `qwen3.5:4b`, which is not installed here, and the start check refuses it); a small script fix for the design chat.
- Export end to end (`scripts/Test-LexaVault-ExportE2E.ps1`): 8 of 8 scenarios passed.
- Product-name guard: clean (2,064 files).
- Frontend: `npm run build` passes on vite 6.4.6; `npm audit` 0 High/Critical. `npm run test:standalone` (all suites, vite 6.4.6): auth 10, vocabulary 256, ui-framework 19, oidc-signin 237, tablet 110 (WebKit), a11y 386, all passed. A first run, beside the full backend build, had one 60 s timeout in tablet; it passed on its own (110 of 110) and in the full run.

No other product's name or behaviour in code.
