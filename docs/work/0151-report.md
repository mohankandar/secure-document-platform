# Report 0151: a person can continue any stopped case by hand when its file is fine

Date: 2026-12-01
Branch: `feature/0151-continue-by-hand`, taken from the 0150 branch (`94abb4e8`), because 0150 was not yet in `next` (its merge waits for the owner's word, QUEUE-A). It is merged into `next` after 0150.
Outcome: **DONE** (proof below).

## Plan check (QUEUE-A.md)
The places were confirmed:
- `ManualFallbackService.validateEligibility` (FAILED; `AI_ANALYSIS`; documents in work; known pages; original kept);
- `TechnicalExceptionQueryService.failedStage` (`AI_*` only);
- `CaseDrawer.tsx` eligibility, filter and reason notice;
- `LvErrorCode.REV_008`.

Two things found beyond the task text:
- A document that stopped in TEXT has **no known pages**, so `Document.prepareForManualFallback` refused it.
- REDACT read the page text again for every confirmed finding, which could fail the same way TEXT did.

## What changed
1. **Eligibility judges the file, not the step** (owner rule). A FAILED case can be continued by hand whatever step stopped it. It is refused only when:
   - a step on it is still running (the reason says so);
   - a failed document's original is gone, or can't be read back from storage;
   - the original is damaged, password-protected or has no pages;
   - findings still wait for normal Review (unchanged).

   The `AI_ANALYSIS` condition is removed. The kept original is actually opened: new port `OriginalPdfPagesPort`, with the PDFBox adapter `PdfBoxOriginalPdfPagesAdapter` (temp file as at intake; the cause is logged by type only). It is wired with the storage port through `ManualFallbackService.withOriginalPages`. Without the port, unknown pages are refused (fail closed).
2. **Pages from the original.** A failed document whose pages were never read gets them from the file on start (new `Document.knowPagesFromOriginal`, FAILED and no known pages only). Page sizes are measured as text extraction measures them. The page pictures already render from the original, so the workbench works for it.
3. **REDACT after a TEXT stop.** `DocumentRedactionService.readFoundValues` reads the text again only for pages with a finding that has a text span. A box a person drew has none, so a document continued by hand after its text could not be read is redacted from its boxes alone. The final check on the output is unchanged.
4. **"IT has been told (reference R-…)".** The eligibility answer, which Processors and Supervisors already load, now carries `itReference`, the latest Support incident's reference (`ProcessingIncidentService.latestReference`). The case panel shows the line under the stopped reason, inside the existing Next-step card. No button.
5. **LV-REV-008** now reads "This case can't be continued by hand: the document itself can't be opened (missing, damaged, password-protected or no pages)." It is updated in:
   - the registry;
   - `docs/work/lv-error-codes.md`;
   - the guide `docs/api/error-codes.md` (what to do);
   - the generated guide, what-to-do and frontend files;
   - the reasons, each naming its cause ("(it is damaged)" and so on).
6. The start audit now names the real failed stage, not a fixed `AI_ANALYSIS`.
7. **Maps:**
   - `05-review` (flow H, rule, tests);
   - `13a-frontend-cases` (filter rule, the "IT has been told" line);
   - `11-operations` (`latestReference`);
   - `01-detection/05-redaction` (the manual rule; `readFoundValues`).

   REGISTER **LV-248** FIXED.

## Tests
- `ManualFallbackServiceTest`, 17 in all:
  - eligible whatever step stopped (FIND, REDACT, VERIFICATION, AI, UNKNOWN), with the original opened;
  - D21's FIND stop is eligible, says its reference, starts, and the audit names the real stage;
  - a TEXT stop with no pages takes 3 pages from the original, and a box can be drawn on page 3;
  - refused for: a missing original, a file not read back, damaged, password-protected, no pages (each with its exact reason and LV-REV-008, nothing changed), a document still running, and unknown pages without the PDF port.

  **Changed, said plainly:** the two tests that asserted "a non-AI failure is refused" (`eligibilityRejectsFailuresOutsideAiAnalysisWithoutChangingState`, `rejectsFallbackForNonAiTechnicalFailure`) were replaced, because the owner's rule now says the opposite.
- `PdfBoxOriginalPdfPagesAdapterTest` (new, 4): pages and sizes of a real PDF (Letter, A4); damaged; password-protected; no pages. All PDFs are built in memory.
- `SearchableRedactionServiceTest.boxesAPersonDrewAreRedactedWithoutReadingTheTextAgain` (new): only boxes a person drew, and a text reader that fails if called. The document is PROCESSED and the reader is never called. **On the old code** it fails with "text reader down" (`DocumentRedactionService` set back by name, run, restored from a copy).
- `caseRules.test.ts` (+2): "IT has been told (reference …)" only for a stopped case with a reference; Continue manually shows for a FIND stop the server calls eligible, never before its answer.

## Proof
- Whole backend with a throwaway PostgreSQL (`lv-a-0150-pg`): `cd backend; mvn -o -Pdev-build clean verify` with `LEXAVAULT_TEST_PG_*` set: **BUILD SUCCESS**, 0 failed (domain 144, application 514, scan bridge 145, infrastructure 282 (2 skipped), API 1137 (8 skipped)).
- Frontend `test:standalone`, all passed: vocabulary 284, auth 10, ui-framework 8 (with `tsc --noEmit`), tablet 110, oidc-signin 237, a11y 456.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- No schema change (the data dictionary is unchanged).

## Not in this task
- Who may continue (Processor and Supervisor) and IT's Retry are unchanged, as decided.
- No new screen.
- A double start of manual fallback is still unguarded (05-review suspect 9, unchanged).

No other product's name or behaviour in code.
