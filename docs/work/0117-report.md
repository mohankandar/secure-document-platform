# 0117 report: smaller code: the Case File screens only, Document intelligence retired

Status: **PARTIALLY DONE: waiting for owner (part 2)**: the frozen UI framework, and what would disappear (QUEUE-B 13:05 and 13:40; the design chat put both in OWNER-QUESTIONS-2026-11-28.md). Wave 2: not merged into `next`. Done: part 1, the Reports "With IT" rename, (a) Send again, and part 3's Admin card. Left: part 2 (after the owner), part 3's backend (after 0121 is in `next`). Branch `feature/0117-smaller-code`, stacked on `feature/0108-cases-at-volume` (`ee2d9e8`), because PR #61 is still open (05:05 note).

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

## Part 3, done now: the Document intelligence card is gone from Admin
- `studio/admin/PolicyArea.tsx`: the card (Off / Observe / On, AI version, fallback, roll back), its help text, and the admin screen's check that the answer holds `documentIntelligence` (so the screen keeps working once the server stops sending it). Also the AI-version naming in `adminRules.ts` (`bundleName`, `bundleNames`, `bundleLabel`) and its 3 unit tests: only the card used them.
- Tests: `adminBusiness.spec.ts`'s card test is replaced by "no card, no text"; the help-tip list no longer names it.
- Still there until the backend part and part 2: `apiClient`'s three Document intelligence calls and the `documentIntelligence` types (the old `BusinessAdminPage` still uses them), and the mock data in the browser tests (the server still sends the field).

## Part 2: to be deleted (listed first, owner rule; **not deleted yet**)
**Waits for the owner's answer** on the frozen UI framework (QUEUE-B 13:05). The import graph from the Case File entry points (`CaseFileApp`, `NoAccess`, `EntityChooser`, `SignIn`, `HelpAlone`, the API and branding modules) reaches none of these files.

Old screens, `src/pages/` (22 files): `AuditPage`, `AuthenticationAdminPage` (+ `.css`), `BrandingPanel`, `BusinessAdminPage`, `CreatePackagePage` (+ `.css`), `DashboardPage`, `IntegrationsPage`, `ManualFallbackPage`, `PackageDetailPage`, `PlatformAdminPage`, `ProcessingStoragePanel`, `ProductTelemetryPanel`, `ReportsPage` (+ `.css`), `ReviewPage`, `ScanIntakePage` (+ `.css`), `SupportIncidentDetailPage`, `SupportIncidentsPage`, `TechnicalIssueDetailPage`.

Old UI framework (frozen area, the question): `src/components/AdministrationTabs.tsx`, `Breadcrumbs.tsx` (+ `.css`), `src/components/ui/*` (17: `Alert`, `AttentionLink`, `Button`, `Card`, `DataRegion`, `EmptyState`, `Field`, `FilterPanel`, `HorizontalTabs`, `Icon`, `InfoGrid`, `PageHeader`, `PageScaffold`, `Skeleton`, `StatusBadge`, `WorkflowStepper`, `useMediaQuery`), `src/security/uiFrameworkPolicy.ts`, and the checks in `uiFrameworkContract.test.ts` that test them. These checks stay: raw hex colours only in `tokens.css`, tokens load first, the OIDC and framework script copies, `e2ePorts`.

Together **42 files, 7,733 lines** (pages and components), plus:
- `e2e/` (the default Playwright config, needs a running app): `dashboard.smoke.spec.ts` and 7 `operational-continuity` specs. They drive the old screens ("Dashboard" link, old routes).
- `case-file-next/` (31 files): the prototype copy from before the Case File screens were built, "not mounted or compiled".
- `integration-reference/` (the gap register for the old → Case File move, and a prototype copy). It is kept as history unless the owner says otherwise.
- `src/index.css` (4,387 lines): the old screens' styles. Which selectors the Case File screens still use (for example `auth-shell`, `auth-card`) is checked class by class before anything goes.
- `security/uiAuthorization.ts` stays: `test:auth` covers it. It is checked whether the Case File screens use it before anything changes.

STOP-rule check (does anything the owner sees today disappear?). I compared the old pages against the Case File screens function by function. The old screens call 72 API methods; the Case File screens call 141, and 3 of the 72 are not among them. **What would go** (owner question 2, QUEUE-B 13:40):
- (a) Send / Resend one split-document delivery by hand (`PackageDetailPage.tsx:159-164`, `sendDerivedDelivery`). The case panel lists deliveries read-only, and Admin › Integrations retries only failed ones (`retryDerivedDelivery`).
- (b) Remove a finished case from the Dashboard (`DashboardPage.tsx:302-318`, `hidePackageFromDashboard`).
- (c) Reports Outcome filter (`ReportsPage.tsx:82-90`).
- (d) Reorder Dashboard columns (`DashboardPage.tsx:293-299`; the View menu shows or hides only).
- (e) Scanner bridge diagnostic details (`ScanIntakePage.tsx:313-331`).

**Present in the Case File screens:** report CSV export, scan session polling, the support incidents list and detail, technical issue detail and recovery, manual fallback, branding, and support-only role access (LV-FG-001 to 005). `integration-reference/FUNCTIONAL_GAPS.md` still marks them OPEN; it is updated with the deletion.
Before deleting, `uiFrameworkContract.test.ts` must stop reading `src/pages` and `src/components/ui` (part of the frozen-UI question). `components/CaseFieldInput.tsx` is used by `studio/Intake.tsx` and stays (or moves into `studio/`).

## Part 3: Document intelligence (to be removed; listed first)
**What it did.** A Business Admin setting (Admin › Redaction policy, "Document intelligence": Off / Observe / On, plus bundle versions, roll back, "mark as last known good"). The screen says "Lets AI read the case fields". In the code, **nothing acts on it**. On each processing run the server saved a snapshot per case (mode, bundle version, policy version, flags) and added the same to log fields and to the support fingerprint of incidents. No module read the snapshot to change a finding, a field or a decision; `decisionInfluenceAllowed` is only stored. So removing it changes no processing result.
**Ideas B7 (learned templates) may reuse:** a versioned bundle of what a learned model, prompt and rule set are (`document_intelligence_bundles`: model, prompt, detector, OCR rules, profile, validation, thresholds), a per-entity "observe before it decides" mode, and a per-case record of which version was used, so a result can be explained later.

Code to remove:
- Domain: `domain/intelligence/*` (`DocumentIntelligenceBundle`, `DocumentIntelligenceMode`, `IntelligenceBundleStatus`, `PackageProcessingIntelligenceSnapshot`, `TenantDocumentIntelligencePolicy`) and its test `DocumentIntelligencePolicyTest`.
- Application: `intelligence/service/DocumentIntelligenceConfigurationService`, `DocumentIntelligenceExecutionService` (+ their tests), the ports `DocumentIntelligenceBundleRepository`, `TenantDocumentIntelligencePolicyRepository`, `PackageProcessingIntelligenceSnapshotRepository`, the snapshot call in `TriggerPackageProcessingService` / `StagedProcessingService`, and the log fields in `StructuredLogContext`.
- Infrastructure: the three JPA adapters, two entities and two Spring Data repositories (plus the snapshot's).
- API: `UpdateDocumentIntelligenceRequest`, the three `BusinessAdminController` actions (update, roll back, mark last known good), `documentIntelligence` in `BusinessAdminConfigurationResponse`, the beans in `ApplicationServiceConfig`, the fingerprint keys, `DocumentIntelligenceAuthorizationContractTest`.
- Frontend: the Document intelligence card in `studio/admin/PolicyArea.tsx`, its help text, the client calls and types, and the test steps that use it (`adminBusiness`, `adminSafePolicy`, `caseFields`, `helpTip`, the a11y harness, the tablet spec).
- **Kept on purpose:** the audit action names and their sentences (`AuditAction`, `AuditSentences`, `auditRules`, `AppendixDetailAllowList`). Old audit records still name these actions, and the audit trail must keep reading them.

Tables: **not dropped in 0117** (07:06 note). They are marked "retired by 0117, dropped later" in their schema comments, and dropping them is a separate small migration once the owner confirms this list. Checked against `docs/data/DATA-DICTIONARY.md`:
- `document_intelligence_bundles`: `version` (PK), `status`, `model_version`, `prompt_version`, `detector_version`, `ocr_rules_version`, `profile_version`, `validation_rules_version`, `thresholds_version`, `description`, `created_at`, `promoted_at`.
- `tenant_document_intelligence_policies`: `tenant_id` (PK, FK tenants), `mode`, `active_bundle_version`, `last_known_good_bundle_version`, `configuration_version`, `updated_at`.
- `package_processing_intelligence_snapshots`: `id` (PK), `tenant_id`, `package_id`, `processing_cycle`, `requested_mode`, `effective_mode`, `bundle_version`, `policy_configuration_version`, `intelligence_execution_allowed`, `decision_influence_allowed`, `baseline_discovery_required`, `fallback_to_baseline`, `captured_at`.
- All three come from changelog `023-document-intelligence-foundation.xml`.

**Order:** the backend part touches `TriggerPackageProcessingService` and `StagedProcessingService`, which 0121 (PR #65) rewrites, and two of the tests above are deleted by 0121. Done on the 0108 base, it would conflict line by line with 0121. So I do the backend part once #61 and #65 are merged (owner merges), from the integration branch. The frontend card can go now.

## Proof (part 1)
Fresh `npm ci` in the worktree (same lock file, nothing added). `LV_E2E_PORT_BASE=15275`. Part 1: `npm run build` green; test:auth 10, test:ui-framework 19, test:vocabulary 256, test:oidc-signin 236, test:tablet 110, test:a11y 416, all green. After the rename: the oidc Reports specs (`reports`, `dailyReport`) 21 passed, the a11y tests matching Reports 50 passed.

## Proof (part 1, (a) and the card), current branch head
`npm run build` green. test:auth 10, test:vocabulary 254 (3 AI-version tests removed, 1 added), test:ui-framework 19, test:oidc-signin 237, test:tablet 110, test:a11y 416, all green (`LV_E2E_PORT_BASE=15275`).

## Rules
No other product's name or behaviour in code. No dependency change. No schema change in this part. Maven: not run yet (`-Dmaven.repo.local=C:\dev\lexavault\m2-queue-B` when it is).
