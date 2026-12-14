# 0303: the trial report (R7), part 1

Branch `feature/0303-trial-report-build` (from `next` `e44dea55` plus the design `159ef1f2`). Design: `docs/work/0303-design.md`, part 1, Q1-Q5 as recommended. The design chat's order on 10 Dec 08:38 was 0326, then 0309b part 2, then 0303. **No schema change.**

No other product's name or behaviour in code.

## What changed

1. **`TrialReportService`** (application, reads only) makes the trial report for one entity over a period of at most 31 days (the trial start from the kit's state file, to now):
   - where each case ended: the night kit's bucket rules (task 0299, `buckets.mjs` `caseState`) in Java. The buckets are delivered (COMPLETED with an export record), in Review, stopped (with the code), closed, still working and unaccounted;
   - per kind: what was found, covered automatically, covered by a person, and kept visible;
   - the checks, from the audit rows (final check, redaction verified);
   - the pages that need a person, every one with its reasons (see note 1);
   - **system review against true review, in the owner's terms** (design chat 10 Dec 09:50; Path Review principle 0). A case in Review is true review only when every page waiting in it is one no one can read. Any other case in Review is system review, including a case held only by its fields' check. Page 1 shows the system reviews out of all cases and per 1,000 cases (target 0), with the true reviews beside them;
   - refused drops by code, the doubles, timing, and an optional estimate for the customer's monthly volume.
   - Audited as `TRIAL_REPORT_CREATED`, a new audit action, with no table change. The detail holds the period, the counts (including `systemReview` and `trueReview`), a failure category and the file's SHA-256, and is on the appendix allow list (99 actions).
2. **`ReviewReasons`** (new public place) holds the reason codes that `CaseFinishedLine` wrote on `CASE_FINISHED`. Moving them changes no behaviour, and `CaseFinishedLine` now calls them. **`ReviewReasonWords`** gives each code its plain words; a test checks that every code has words.
3. **`JdbcTrialReportReadAdapter`** reads the period's cases, documents, findings, checks, refused drops and doubles. It reads one entity only and never a value or a file name.
4. **`PdfBoxTrialReportAdapter`**: page 1 is the summary, then the kinds, the checks and every page that needs a person, with its reasons in words. It runs the same no-value check as 0294's PDF. Cases and documents are named by number only.
5. **`POST /api/v1/compliance-reports/trial`** (`TrialReportController`) returns the PDF. It needs `COMPLIANCE_REPORT_SUMMARY` or `_FULL` (Business or IT Administrator); otherwise it answers 403 and records a DENIED audit row.
6. **Kit: `install/one-machine/Start-LexaVaultTrial.ps1`**:
   - `-Start` records the trial start, a one-line description of the hardware and the expected monthly volume in the trial's state file (Q4, no schema change);
   - `-Report` asks for the report with an administrator's token, read from a file and never printed, and saves the PDF.

## Limits and notes (please confirm or object)

1. **Q3 is narrower than the design's wording.** The design said a page is unreadable when all its waiting items are `UNREAD_PAGE` or `PAGE_CHECK:*`. The build counts a page as unreadable only when every reason means the page could not be read: `PAGE_CHECK:` with UNREAD, PAGE_CHECK, TEXT_NOT_READABLE or READ_IN_PART, or `FINAL_CHECK:UNREAD` or `SECOND_CHECK:UNREAD`. Any other `PAGE_CHECK:*` cause is a page "LexaVault could not decide alone". The rule is in one place (`ReviewReasons.unreadable`) for 0295 to refine.
2. **Refused drops are counted as drops, not documents.** A refused drop made no case, so the app does not know its documents. The kit knows them from its own drop list. The report shows "refused at intake" as a separate count of drops by code. The kit's document buckets for everything else are equal.
3. **No screen.** Reports is under `src/studio`, which is frozen. I asked the design chat on 10 Dec at 08:12 and recommended (b): the API and the kit step now, the Reports button later with the owner's OK. There has been no answer yet, so this is (b). The design's line "Reports is not one of the frozen Case File screens" is wrong: Reports is in the frozen area.
4. **The kit script is not run here.** This session cannot start PowerShell. B runs `Start-LexaVaultTrial.ps1` in a round's verify, as the design says.
5. **True review here is LexaVault's own judgment.** The report has no answer key, so "no one can read this page" means LexaVault's reason codes say so. Whether a person agrees that no machine could read it is B's scorecard measure (0331, answer key). Page 1 says this in one sentence.
6. **Two test changes made on purpose:**
   - `AppendixDetailAllowListTest`: the reviewed count goes from 98 to 99, adding `TRIAL_REPORT_CREATED`, which holds no name, file name or value.
   - `JdbcTrialReportReadPostgresTest` (new in this task): its own made-up job rows first broke two table rules: `page_from` without `page_to`, and two TEXT jobs for one document in the same cycle, which `ux_pipeline_jobs_identity` forbids. The rows now give both page numbers, and the second job is in cycle 2, the only way a stage job can be done twice. The adapter's doubles query is the load-run kit's, unchanged.

## Files

- Domain: `audit/AuditAction.java` (`TRIAL_REPORT_CREATED`).
- Application:
  - `review/ReviewReasons.java`, `review/ReviewReasonWords.java`;
  - `trial/TrialReportService.java`, `trial/TrialReportContent.java`;
  - `port/out/TrialReportReadPort.java`, `port/out/TrialReportPdfPort.java`;
  - `processing/service/CaseFinishedLine.java` (uses `ReviewReasons`);
  - `compliance/AppendixDetailAllowList.java`, `compliance/AuditSentences.java`.
- Infrastructure: `persistence/adapter/JdbcTrialReportReadAdapter.java`, `compliance/PdfBoxTrialReportAdapter.java`.
- API: `controller/TrialReportController.java`, `config/ApplicationServiceConfig.java` (bean), `security/OpenEndpoint.java` (the open list gains the trial report).
- Kit: `install/one-machine/Start-LexaVaultTrial.ps1`.
- Tests:
  - New: `ReviewReasonsTest` (4), `TrialReportServiceTest` (10), `PdfBoxTrialReportAdapterTest` (4), `JdbcTrialReportReadPostgresTest` (2), `TrialReportApiTest` (1), and the opt-in `TrialReportNightProofTest` (the proof below).
  - Changed: `AppendixDetailAllowListTest` (note 6). `TrialReportServiceTest` (11) includes `aCaseIsTrueReviewOnlyWhenEveryWaitingPageIsOneNoOneCanRead`; the exact audit line test now expects the two new fields.
- Maps: `03-pipeline.md`, `10-security.md`, `11-operations.md`.

## Proof

| Command | Result |
|---|---|
| Before the review split: `cd backend; mvn -o -B -fae -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api -Dtest='ReviewReasonsTest,TrialReport*,PdfBoxTrialReportAdapterTest,JdbcTrialReportReadPostgresTest,AuditAction*,AuditSentences*,AppendixDetail*,CaseFinishedLine*' -Dsurefire.failIfNoSpecifiedTests=false` (Postgres tests on a throwaway container) | 28 tests, 0 failures. Earlier runs failed `AppendixDetailAllowListTest` (98 vs 99) and `JdbcTrialReportReadPostgresTest` (the fixture's table rules); both are explained in note 6. |
| After the review split, the same command | 29 tests, 0 failures (`TrialReportServiceTest` 11). The exact audit line test first failed on the two new fields and was updated (note 6). |
| Laptop trial: `node test-tools/night-kit/night.mjs --set <test-pdfs>\migration-mig1 --night n0303 --limit 33 --wave 11 --every 60 --jar <0303's jar> --keep` (kit from `feature/0299-morning-details`, stand-in AI, throwaway database) | `RECONCILED`: 33 cases, 309 documents; delivered 0, in Review 278, stopped 31 (LV-RED-005, 3 cases), refused 0, closed 0, still working 0, **unaccounted 0, doubles 0**. The stand-in AI finds nothing, so nothing could be delivered without a person. Earlier tries stopped at the install step because my scratch kit root lacked the setup jar, then the demo files; both were added. The kit's morning-report step then stopped because the scratch root lacked a generated frontend file; the reconcile was already written. These are setup gaps, not product failures. |
| `-Dtest=TrialReportNightProofTest -Dtrial.proof.db=<the night's database> -Dtrial.proof.entity=<the kit's entity> -Dtrial.proof.from=2026-12-10T14:30:00Z` (password from the night's own file, never printed) | `TRIAL_PROOF cases=33 documentsIn=309 DELIVERED=0 IN_REVIEW=278 STOPPED=31 CLOSED=0 WORKING=0 UNACCOUNTED=0 systemReview=30 trueReview=0 pagesForAPerson=267 unreadablePages=177 refusedDrops=0 doubles=[]`: **every count equals the kit's reconcile**. The 9-page PDF's page 1 reads "System reviews: 30 of 33 cases, 909.1 per 1,000 (target 0)". The high numbers come from the stand-in AI, which finds nothing. |
| `cd backend; mvn -o -B -fae -T2 -Pdev-build verify -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-scan-bridge,securedoc-api` (Postgres tests on a throwaway container) | domain 215, scan bridge 149, application 1206, infrastructure 500 (4 skipped), API 1452 (10 skipped), with **2 failures**: (1) `EveryEndpointHasARuleTest`: the new endpoint was not yet on the reviewed list of open endpoints. `OpenEndpoint.LISTED` now names `TrialReportController.create`, which checks its two report capabilities itself, as `ComplianceReportController.create` does. (2) `WindowsServiceTest.anAppThatEndsByItself…`: its 10 s wait ran out while the machine was busy. Rerun `-Dtest='EveryEndpointHasARuleTest,WindowsServiceTest,TrialReportApiTest'`: 10/10. |
| `python docs/architecture/maps/check-refs.py .`; `bash scripts/ci/check-product-names.sh` | 0 broken (7407 references); product-name guard clean. |
