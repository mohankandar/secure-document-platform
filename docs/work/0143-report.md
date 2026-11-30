# Report 0143: clean-up batch 1, proven-dead code and out-of-date docs (CLEANUP.md)

Date: 2026-11-30
Branch: `feature/0143-cleanup-batch-1`, from `next` at `3c4530f2` (round 6); latest `origin/next` (`26bf202b`, with 0138) merged in before the proof
Outcome: **DONE** (DEAD entries removed, OUT_OF_DATE entries corrected; a few left with reasons below)

## Plan check (also in QUEUE-C.md)
Every DEAD search was run again at `3c4530f2`. The compiler (backend `test-compile` of every module, the benchmark tool, frontend `tsc`) was the final search. Differences from the map:
- CL-009: `PipelineJobRepository.hasOpenStageJobs` has a test caller since the map was made (`VisionMigrationPostgresTest`), so it stays.
- CL-046: the port method was overridden by 22 test fakes; the overrides went with it.
- CL-074: all seven legacy review client methods had no caller, so all went (with `ReviewTaskResult`).
- CL-076: `--ui-sidebar-width` is read nowhere; its three overrides went, the `tokens.css` definition stays.

## What changed (5 commits plus the merge)
1. **Dead backend and benchmark code** (CL-001, 002, 003, 004, 009, 017, 020, 021, 023, 027, 029, 036, 037, 040, 046, 048, 053, 057, 064, 065, 067, 068, 069): the three empty Maven modules, `AiModule`, `domain/workflow`, the domain policy model and its ids, `PolicyDecision.FLAG/INDETERMINATE`, `TenantContext`, unused service, repository and value-object methods, the OCR guard's unused patterns, two unused exception constructors, benchmark leftovers. `ReviewPageRenderPort`'s 3-argument `render` is now abstract (no default that drops masks).
2. **Dead frontend code and the old copy** (CL-070, 073, 074, 076): unused Scan Bridge and API client methods and types, dead CSS, `integration-reference/case-file/` (45 files). `integration-reference/FUNCTIONAL_GAPS.md` stays as history and says so.
3. **Out-of-date backend comments and docs** (CL-014, 125-138, 140, 141, 143, 146, 149): staged-only wording, temp copies in `FileEncryption`, the polling executor, case-view migration 093, detection javadocs, `PageRouter` numbers, `DocumentRedactionService` step numbers, `REDACTION_CATALOG.md`, `IDENTITY_AND_TENANCY.md`, `SchemaStep`, the Gemma comments. Two items were more than comments:
   - LV-DLV-009 and LV-DLV-015 are no longer marked reserved (the export jobs give both): registry flag, both code docs, the generated frontend file.
   - The audit detail "any investigation extension is released" is dropped (0115 removed the hold).
   Changelogs 043, 049 and 050: only comments outside the changeSets (checksums unchanged).
4. **Frontend text and project docs** (CL-139, 144, 145, 148, 150, 151): comments about removed rows, tiles and pages; misplaced doc comments moved; screen text ("Retry is for IT Administrators", "Report targets", "entity", audit placeholder "Case ID", page title LexaVault); root and docs READMEs, install guides, `CLAUDE.md` facts, scripts and test-tool READMEs, the current model qwen3.5:9b, the build scripts' bom line, the benchmark docs, a `.gitleaksignore` comment.
5. **Maps** in each commit: line references re-pointed from the diff, removed items marked "Removed in 0143", fixed ones "Fixed in 0143", a status line on every CLEANUP entry handled. The merge with 0138 conflicted in seven detection maps and REGISTER: 0138's version was taken and only this task's shifts and marks re-applied.

## Tests changed (said here as the rules ask)
- `LvErrorCodeRegistryTest.reservedCodesAreTheTwoLeftOfTheThreeTheDesignNames` became `noCodeIsReserved` (the marks were wrong, CL-136).
- `SensitiveCandidatePlausibilityPolicyTest.rejectsBusinessIdentifierThatOnlyLooksLikePan` renamed `sendsBusinessIdentifierThatOnlyLooksLikePanToAPerson` (it asserts review since 0103).
- 22 test fakes lost their `countByTenantId` override (the port method is gone).
- `e2e-oidc/support.spec.ts`, `reports.spec.ts`, `adminAudit.spec.ts`: the expected texts follow the corrected screen texts.

## Not done, with reasons
- **CL-132, the `review_tasks` line of `docs/data/DATA-DICTIONARY.md`**: it comes from the table's remarks in changelog 005; changing it needs a new remarks changeSet (a migration: ask first). `docs/product/REPORTING.md` is fixed.
- **CL-142** (draft start and discard audited as "saved"): needs two new audit actions (stored values) in the sign-in administration, a frozen area.
- **CL-147**: behaviour, not text; tracked in REGISTER.
- **CL-145 leftovers**: `TIME_SAVED_SETTING_IS_NEW` (removing it hides the "New" pill, a screen change) and the 720 h fixture in `adminBusiness.spec.ts` (test data).
- **CL-129 leftover**: the test fixture name `INLINE_EXPORT`.
- **CL-140 leftover**: the `AiRuntimeProperties` default model `qwen2.5:7b` (a code default).
- **CL-148 leftover**: `Test-LexaVault-UiFramework.ps1` still prints "SecureDocs UI Framework contract".
- **The Ubuntu scripts** (named in the task): they are CL-101, labelled CONFIG_DEPENDENT, which the task puts out of scope, and deleting files is ask-first. Question for the owner in QUEUE-C.md (recommended: delete the four dev-only scripts in a later batch; keep `Build-LexaVault-All.sh` and the install wrappers).

## Proof
After `next` moved twice (0138, then 0137), both were merged in. The second merge conflicted in `PackageRepository` / `SpringDataDocumentPackageRepository` (0137's new methods kept, `countByTenantId` still removed) and in ten maps (0137's lines kept, this task's shifts, marks and the 55 CLEANUP status lines re-applied).
- Final proof on the branch merged with `next` at `f91f98a5`: `mvn -o -Pdev-build verify` (PostgreSQL tests on, throwaway `lv-c-0143-pg`, removed): **BUILD SUCCESS**. Domain 139, application 483, scan bridge 144, infrastructure 267 (2 skipped), API 1079 (8 skipped): 0 failures, 0 errors. Frontend on the same head: `npm run build` passes; `test:vocabulary` 279, `test:ui-framework` 8, `test:auth` 10 pass (0137 changed only `exportRules.ts` in the frontend).
- `check-refs.py`: 6381 references, 0 broken.

Earlier proof (before the 0137 merge):
- Backend, full reactor on the merged result (with 0138), PostgreSQL tests on (throwaway `lv-c-0143-pg`, removed): `mvn -o -Pdev-build verify` in `backend/` (reactor only, nothing installed): **BUILD SUCCESS**. Domain 139, application 483, scan bridge 144, infrastructure 267 (2 skipped), API 1073 (8 skipped): 0 failures, 0 errors.
- Vision benchmark tool: `mvn -o -q test-compile` in `tools/vision-benchmark`: passes.
- Frontend (before the merge; the merge changed no frontend file): `npm run build` passes; `npm run test:standalone` with `LV_E2E_PORT_BASE=15375`: auth 10, vocabulary 278, ui-framework 8, oidc-signin 237, tablet 110, a11y 450: all passed.
- `bash scripts/ci/check-product-names.sh`: clean (1983 files).
- `python docs/architecture/maps/check-refs.py .`: 6371 references, 0 broken.

No other product's name or behaviour in code. (One other company's name was removed from a CSS comment.)
