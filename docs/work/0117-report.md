# 0117 report: smaller code: the Case File screens only, Document intelligence retired

Status: **DONE (round 2)** (all parts built; owner answered part 2 on 2026-11-28 13:57: "yes and yes", and the remaining points with "go with your recommendations"). Branch `feature/0117-smaller-code`: stacked on 0108, then `origin/next` (with 0108, 0121, 0122) merged in. Wave 2: goes into `next` after wave 1's PR is merged. The Document intelligence tables stay, marked retired (migration 096), until the cleanup before the first tagged release.

## Part 1: the Case File screens are the only screens (done)
- `App.tsx`: no `VITE_CASE_FILE_UI_ENABLED`. Once `/me` has answered, the Case File workspace shows. Until then (local mode only) a "Loading workspace…" card shows. Before, the old screens appeared in that moment, and whenever the release build had no switch.
- Removed from `App.tsx` with it, because only the old screens used them: the old application shell (`AuthenticatedApplication`: sidebar, top bar, old routes), `PermissionDenied`, `BrandMark`, `NavigationGroup`, the older sidebar's entity switch (`switchTenant`) and the unused `roles` / `hasRole` / `hasCapability`. 568 → 289 lines. **The OIDC session code is unchanged** (callback, `/me` check, entity chooser, expiry, sign-out, `enterTenant`). The oidc-signin suite proves it.
- `main.tsx`: the error-code guide shows by itself only in a tab without a session, as it already did with the switch on.
- The four Playwright configs no longer set the switch. Docs: training README, What's new, the policy-estimate README.

## Reports: "With IT" (05:05 note; owner word 2026-11-27 22:00)
- Reports › Operations › Pipeline: "Stopped" is now **"With IT"**. Daily report › Needs attention: "Stopped now" is now **"With IT now"** (beside "Export failed now").
- Not renamed: the "Stopped" columns of the Daily report tables (by source system, and what happened to the cases received). They count outcomes over the period, not cases waiting for IT now. Say if they should change too.
- `e2e-oidc/reports.spec.ts` expects "With IT".

## (a) "Send now" / "Send again" for one delivery (design chat 13:05: build it now)
- Case panel › Deliveries: a supervisor (`PACKAGE_APPROVE_DELIVERY`, the server's own rule for `POST /packages/{id}/derived-deliveries/{deliveryId}/send`) sends one split delivery by hand. **Send now** when it waits (`PENDING`, `RETRY_PENDING`). **Send again** when it was delivered, after an in-place question ("Send it again? … The destination receives it a second time."). Nothing while it needs technical attention (the server refuses with LV-DLV-014; IT retries it in Support) or while it is on its way. The list refreshes after a send; a refusal shows its message under the line.
- Rule `deliverySendAction` in `caseRules.ts` with a unit test; browser test `0117 (a)` in `e2e-oidc/sensitivity.spec.ts`.
- This replaces the old case page's Send / Resend, so (a) no longer goes away with the old screens.

## Part 3a: the Document intelligence card is gone from Admin
- `studio/admin/PolicyArea.tsx`: the card (Off / Observe / On, AI version, fallback, roll back), its help text, and the admin screen's check that the answer holds `documentIntelligence` (so the screen keeps working once the server stops sending it). Also the AI-version naming in `adminRules.ts` (`bundleName`, `bundleNames`, `bundleLabel`) and its 3 unit tests: only the card used them.
- Tests: `adminBusiness.spec.ts`'s card test is replaced by "no card, no text"; the help-tip list no longer names it.
- The client calls, types and test mock data went with part 2 and the backend part (below).

## Part 2: the old screens and the old UI framework, deleted (owner 2026-11-28 13:57)
Listed first (13:05 and 13:40 notes), then deleted. The import graph from `main.tsx` and `App.tsx` reaches none of these files, so nothing the Case File screens use was touched.

**Deleted, 43 files, 7,762 lines:**
- Old screens, `src/pages/` (22 files): `AuditPage`, `AuthenticationAdminPage` (+ `.css`), `BrandingPanel`, `BusinessAdminPage`, `CreatePackagePage` (+ `.css`), `DashboardPage`, `IntegrationsPage`, `ManualFallbackPage`, `PackageDetailPage`, `PlatformAdminPage`, `ProcessingStoragePanel`, `ProductTelemetryPanel`, `ReportsPage` (+ `.css`), `ReviewPage`, `ScanIntakePage` (+ `.css`), `SupportIncidentDetailPage`, `SupportIncidentsPage`, `TechnicalIssueDetailPage`.
- Old UI framework (was frozen; the owner's answer): `components/AdministrationTabs.tsx`, `Breadcrumbs.tsx` (+ `.css`), `components/ui/*` (17: `Alert`, `AttentionLink`, `Button`, `Card`, `DataRegion`, `EmptyState`, `Field`, `FilterPanel`, `HorizontalTabs`, `Icon`, `InfoGrid`, `PageHeader`, `PageScaffold`, `Skeleton`, `StatusBadge`, `WorkflowStepper`, `useMediaQuery`), `security/uiFrameworkPolicy.ts`.
- `e2e/dashboard.smoke.spec.ts`: it tested only the old shell.

**Changed:**
- `uiFrameworkContract.test.ts`: 17 → 6 checks. Kept: raw hex colours only in `tokens.css`, tokens load first, the breakpoint set (it covers the Case File CSS too; its numbers now live in the test), the OIDC script copies, the build wiring, and the framework-script copies. Removed: the 11 that tested the page scaffold, the admin tabs, the old primitives and the retired class names. `test:ui-framework` is 8 with `e2ePorts`.
- `src/index.css`: 4,387 → 251 lines. A selector was kept when every class it names still appears in the code; that leaves the element styles (`*`, `body`, headings, tables, buttons, inputs, focus rings), `:root`, `auth-shell` and `auth-card`. One broken block (a declaration list without a selector, which made browsers drop the next `html { background }` rule) was removed together with that never-applied rule, so nothing on screen changes.
- `apiClient`: removed the five calls only the old screens made (`updateDocumentIntelligence`, `rollbackDocumentIntelligence`, `markDocumentIntelligenceLastKnownGood`, `exportOperationalReports`, `hidePackageFromDashboard`) and the Document intelligence types.
- CLAUDE.md: the frozen list names the Case File screens instead of the removed framework; test counts updated. `docs/design/SECUREDOCS_UI_FRAMEWORK.md` and `integration-reference/FUNCTIONAL_GAPS.md` are marked retired / closed (kept as history).

**Removed on purpose (owner 2026-11-28)**, as listed in the STOP-rule check: (b) removing a finished case from the Dashboard, (c) the Reports Outcome filter, (d) reordering columns, (e) the scanner bridge diagnostic details. (a) Send / Resend one delivery was built first (above).

**Owner 2026-11-28 ("go with your recommendations"), also deleted:**
- `frontend/securedoc-ui/e2e/operational-continuity/` (7 specs), `playwright.config.ts`, the `test:e2e` and `test:e2e:headed` scripts, and `test-tools/lexavault-acceptance/Run-OperationalContinuityTest1-7.ps1`. They drove the old screens against a running app. The `helpers/` stay (`test-tools/compliance-report` uses them). **Owner 2026-11-28: B's first round-3 task is to write these 7 behaviours as backend/API tests (no screen); no other round-3 work goes into `next` before they are in.** What they checked: (1) a review after a lost worker keeps the attempt count; (2) recovery exhausted becomes technical attention; (3) a reprocess after a fix gets a fresh budget; (4) a release hold is preserved; (5) technical-attention retention history; (6) support incident disposition; (7) retention in the reporting history.
- `frontend/securedoc-ui/case-file-next/` (31 files, the unmounted prototype copy).
- Left as they were: 11 `apiClient` methods that nothing has called since before 0117 (`extendTechnicalHold`, `triggerProcessing`, `finalizePackage`, the four review-task calls, `confirmFinding`, `dismissFinding`, `updateFindingBoundingBox`, `downloadRedactedArtifact`): outside this task's list.

## Part 3: Document intelligence retired (listed first, then removed)
**What it did.** A Business Admin setting (Admin › Redaction policy, "Document intelligence": Off / Observe / On, plus bundle versions, roll back, "mark as last known good"). The screen says "Lets AI read the case fields". In the code, **nothing acts on it**. On each processing run the server saved a snapshot per case (mode, bundle version, policy version, flags) and added the same to log fields and to the support fingerprint of incidents. No module read the snapshot to change a finding, a field or a decision; `decisionInfluenceAllowed` is only stored. So removing it changes no processing result.
**Ideas B7 (learned templates) may reuse:** a versioned bundle of what a learned model, prompt and rule set are (`document_intelligence_bundles`: model, prompt, detector, OCR rules, profile, validation, thresholds), a per-entity "observe before it decides" mode, and a per-case record of which version was used, so a result can be explained later.

Removed:
- Domain: `domain/intelligence/*` (5 classes) and `DocumentIntelligencePolicyTest`.
- Application: `DocumentIntelligenceConfigurationService`, `DocumentIntelligenceExecutionService` (+ their tests), the three ports, the snapshot step in `TriggerPackageProcessingService` / `StagedProcessingService` (no snapshot is written for new cases), and the 8 log fields in `StructuredLogContext` (its test now checks that they no longer enter the log context).
- Infrastructure: the three JPA adapters, three entities and three Spring Data repositories.
- API: `UpdateDocumentIntelligenceRequest`, the three `BusinessAdminController` actions (`PUT /business-admin/document-intelligence`, `/rollback`, `/last-known-good`), `documentIntelligence` in the configuration answer, the beans, the support-fingerprint keys, `DocumentIntelligenceAuthorizationContractTest`.
- Frontend: the card (above), the client calls and types, and the mock data in the browser tests.
- **Kept on purpose:** the audit action names and their sentences (`AuditAction`, `AuditSentences`, `AuditController`'s filter list, `auditRules`, `AppendixDetailAllowList`). Old audit records still name these actions, and the audit trail must keep reading them.
- 24 backend files deleted.

Tables: **kept, marked retired** (owner 2026-11-28: drop them in the cleanup pass before the first tagged release, after he has read this list). Migration **096** (`096-retired-document-intelligence.xml`, numbered 096 because 0107 took 095 in `next` first, one change set, comments only, with its own roll-back) marks each "Retired by task 0117 …; kept for now, dropped later". It runs after 090, whose remarks it replaces. The roll-back tests that count from the end count it (+1 in 6 test files; 093 is 0108's, 094 is 0104's, 095 is 0107's). Dictionary regenerated with the script (117 tables). A drop version (with a roll-back that recreates the tables) was built and tested on the way, then withdrawn on this answer. Checked against `docs/data/DATA-DICTIONARY.md`:
- `document_intelligence_bundles`: `version` (PK), `status`, `model_version`, `prompt_version`, `detector_version`, `ocr_rules_version`, `profile_version`, `validation_rules_version`, `thresholds_version`, `description`, `created_at`, `promoted_at`.
- `tenant_document_intelligence_policies`: `tenant_id` (PK, FK tenants), `mode`, `active_bundle_version`, `last_known_good_bundle_version`, `configuration_version`, `updated_at`.
- `package_processing_intelligence_snapshots`: `id` (PK), `tenant_id`, `package_id`, `processing_cycle`, `requested_mode`, `effective_mode`, `bundle_version`, `policy_configuration_version`, `intelligence_execution_allowed`, `decision_influence_allowed`, `baseline_discovery_required`, `fallback_to_baseline`, `captured_at`.
- All three come from changelog `023-document-intelligence-foundation.xml`.

## Proof (part 1)
Fresh `npm ci` in the worktree (same lock file, nothing added). `LV_E2E_PORT_BASE=15275`. Part 1: `npm run build` green; test:auth 10, test:ui-framework 19, test:vocabulary 256, test:oidc-signin 236, test:tablet 110, test:a11y 416, all green. After the rename: the oidc Reports specs (`reports`, `dailyReport`) 21 passed, the a11y tests matching Reports 50 passed.

## Proof (part 1, (a) and the card), current branch head
`npm run build` green. test:auth 10, test:vocabulary 254 (3 AI-version tests removed, 1 added), test:ui-framework 19, test:oidc-signin 237, test:tablet 110, test:a11y 416, all green (`LV_E2E_PORT_BASE=15275`).

## Proof (everything, after `origin/next` was merged in)
- Backend: `mvn -Pdev-build -Dmaven.repo.local=C:\dev\lexavault\m2-queue-B clean verify` with a throwaway PostgreSQL 16 (`lv-0117-pg`, removed afterwards): domain 87, application 423, scan bridge 144, infrastructure 222 (2 skipped), API 1007 (5 skipped), **all green**. That includes every migration roll-back test (counts +1 for 096, which proves its roll-back) and `DataDictionaryPostgresTest`. (The drop version was also run in full, green, before it was withdrawn; `backend/` and `docs/data` are back to exactly this tested state, commit `a8c6aa3`.)
- Frontend (`LV_E2E_PORT_BASE=15275`): `npm run build` green; `npm run test:standalone`: auth 10, vocabulary 254, ui-framework 8, oidc-signin 237, tablet 110, a11y 416, **all green**. After the e2e and prototype deletion (outside `src`): `npm run build`, auth 10, ui-framework 8 green.

## Merged with `next` for round 2
- Latest `origin/next` merged in twice (0104 core, round process, 0126, then C's 0107). Conflicts: `ci.yml` (0126's matrix kept), and `ApplicationServiceConfig` / `TriggerPackageProcessingService` (0107's new constructor takes `caseFieldCheck`; the Document intelligence argument is removed there too). **Migration renumbered 095 → 096** (0107 took 095 first). Dictionary regenerated: 122 tables.
- On the merged result: backend `mvn -o -Pdev-build -Dmaven.repo.local=C:devlexavaultm2-queue-B verify` with a throwaway PostgreSQL (`lv-0117-pg`, removed): domain 133, application 454, scan bridge 144, infrastructure 235 (2 skipped), API 1024 (5 skipped), all green. Frontend `npm run build` and `npm run test:standalone`: auth 10, vocabulary 265, ui-framework 8, oidc-signin 237, tablet 110, a11y 416, all green.

## TO-TEST entry (added when round 2 is merged)
## <date> · 0117 · One set of screens; Document intelligence retired
- What changed: the Case File screens are the only screens (the older ones with a left-hand menu are gone, and no build setting brings them back). Reports says "With IT" where it said "Stopped". The case panel's Deliveries have "Send now" and "Send again" for one delivery. Admin no longer shows Document intelligence.
- How to test:
  1. `Update-And-Start`, sign in.
  2. Open a delivered case with split deliveries (a barcode-split drop); case panel › Deliveries: "Send again" on one, then Confirm.
  3. Reports › Operations: the Pipeline shows "With IT".
  4. Admin › Redaction & retention: no Document intelligence card.
- What you should see: the top bar (Cases, New case, Review, Reports, Admin, Support) everywhere. "Send again" asks first, then the destination receives that one document again.
- Removed on purpose (owner 2026-11-28): removing a finished case from the old Dashboard, the old Reports Outcome filter, reordering columns, the scanner bridge diagnostic details.
- What would be a failure: any screen with the old left-hand menu, a blank page after sign-in, or "Send again" sending without asking.

## Rules
No other product's name or behaviour in code. No dependency change. Schema: migration 096 changes three table comments only (07:06 note; the owner keeps the tables until the cleanup before the first tagged release). Maven with `-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B` (rule 11).
