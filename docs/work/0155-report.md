# Report 0155: the PDFBox "overwriting the existing file" warning and the "read() returns -1" errors in REDACT

Date: 2026-12-01
Branch: `feature/0155-pdfbox-redact-warnings`, from `next` at `6df889ab` (round 7, after B's integration-head line)
Outcome: **DONE** (the local v6 log check is left to B's round-7 benchmark run; see "Not done")

## Plan check (also in QUEUE-C.md, 01:00 and the 01:25 correction)
Reproduced both on the 104 v6 PDFs: 8 redactions in parallel, with the text layer and the test mark on, as in owner-run.
- **Warning: the design chat's reading is right.** It appears once per REDACT job, at `PdfBoxBurnFlatRedactionAdapter:150`. `save(File)` writes onto the empty file that `Files.createTempFile` made, and PDFBox warns because the file exists. Nothing reads that file while it is written. The same pattern is in `PdfBoxDecryptionAdapter:44` and `PdfBoxDerivedPdfBuilderAdapter:40`. The compliance report already saves to a stream, OCR saves no PDF, and the Scanner Bridge deletes its file first.
- **Read errors: a PDFBox 3.0.2 fault.** The cause is not the source files, and none of our streams is read past its end. `PDPage.getContents()` joins a page's content streams. On a page loaded from a file, or newly built, it stops at 16384 bytes, logs the line and leaves out the rest (for example 20000 bytes in, 16384 out). A page copied into another document reads in full. So do a single stream and PDFBox's own parser, rendering and text extraction. PDFBox 3.0.8 joins correctly (tested with the jar already in the local Maven cache). Our redacted pages have three streams (the picture, the text layer and the test mark), and the text layer takes them past 16 KB. That gives the "about 3 per document" seen in the log.

## What was done
1. **`PageContent`** (new, `redaction/PageContent.java`) reads each content stream on its own and joins them. All 5 callers of `getContents()` now use it, and main code no longer calls `getContents()`:
   - the final check, `PdfWholeFileCheck:64`
   - the test mark, `NonProductionMark:131`
   - the cleaner, `PdfOutputCleaner:135,235`
   - the parse check, `PdfBoxBurnFlatRedactionAdapter:175`
2. **`PdfBoxTempFileSupport.saveInto`** saves a document into its pre-created work file through a stream. The file keeps its unique name and owner-only rights, as decided. Redaction, decryption and split PDFs use it.
3. **What the short read did before the fix** (measured on the old code; written in REGISTER LV-243):
   - The final check reads every stream on its own as well. It missed only a value whose text is split over two streams after the first 16 KB: the old code said CLEAN, the fixed code says REDACTED_VALUE.
   - The mark and the cleaner read our redacted pages short, but on today's pages they reach the same answer: no marked content, and q/Q balanced before the cut.
   - `mustBeDrawn` reads source pages, but PDFBox's parser accepts anything, so its answer never changed. `keepUsed` reads copied pages, which are never cut.
   - No leak and no lost content was found. In short: one narrow gap in a safety check, plus the ERROR noise.
4. **Tests**:
   - `PageContentAcrossStreamsTest`: pages with more than 16 KB in several streams, one test for each place that reads them.
   - `ParallelRedactionV6Test`: 12 redactions of 6 v6 files at once (3 typed, 3 scanned), with the text layer from a fake OCR with 600 words a page, and the test mark. Every result is opened and checked: page count equals the source, every page renders, the middle of every box is black, and no "overwriting" warning or "read() returns -1" error is logged.
   - `PdfBoxTempFileSupportSaveTest`: same file, same rights, no warning; a second save replaces the whole file.
   - The decryption and derived-PDF tests each gained a no-warning test.
5. **Test files**: the 6 v6 PDFs are in `securedoc-api/src/test/resources/v6-sample/` (about 470 KB; the generator made up all the data in them), with a README naming each source file.

## Commands run and results
- Investigation: temporary probe tests (removed) over `test-pdfs/watched-drops-v6`. Image-only output gave 104 warnings and 0 read errors. Text layer plus mark gave 104 warnings and 47 read errors, every one in `NonProductionMark.closeOpenStates` or `PdfOutputCleaner.rewritePage`.
- PDFBox versions, small standalone program: 3.0.2 joined 16384 bytes, 3.0.8 joined 20102 (expected about 20101).
- New tests against the old code. I used a temporary worktree at `origin/next` holding only the helper and the tests, then removed it.
  - `PageContentAcrossStreamsTest`: 5 of 7 failed (the logged short read). The 2 that test the helper alone passed.
  - `ParallelRedactionV6Test`: failed, with "overwriting" warnings and short reads logged.
  - With the log check turned off: `finalCheckSeesAValueSplitOverTwoStreamsAfterTheFirst16Kb` failed (`expected: <REDACTED_VALUE> but was: <CLEAN>`), and the other 6 passed.
- New and related tests on this branch: `mvn -Pdev-build -pl securedoc-api -am test -Dtest=PageContentAcrossStreamsTest,ParallelRedactionV6Test,PdfBoxTempFileSupportSaveTest,PdfBoxDecryptionAdapterTest,PdfBoxDerivedPdfBuilderAdapterTest,PdfBoxSelectivePermanentRedactionTest,NonProductionMarkTest,HiddenContentInOutputTest,FormFieldValuesTest,CommentNoteIconTest`: 49 tests, 0 failed.
- Full backend: `mvn -o -Pdev-build verify` in `backend/` (reactor only; PostgreSQL tests on a throwaway `lv-c-0155-pg`, removed): **BUILD SUCCESS**. Its whole log has 0 `overwriting the existing file` lines and 0 `read() returns -1` lines.
- `python docs/architecture/maps/check-refs.py .`: 6598 references, 0 broken.
- `bash scripts/ci/check-product-names.sh`: clean.
- Maven: reactor builds only (`test` or `verify` from `backend`); nothing installed into the shared repository (rule 11).

## Tests: counts per module, and any failures with their output
Domain 139, application 496, scan bridge 145, infrastructure 278 (2 skipped), API 1126 (8 skipped): 0 failures, 0 errors.

## Files changed
- Main: `redaction/PageContent.java` (new), `redaction/PdfWholeFileCheck.java`, `redaction/NonProductionMark.java`, `redaction/PdfOutputCleaner.java`, `redaction/PdfBoxBurnFlatRedactionAdapter.java`, `pdf/PdfBoxTempFileSupport.java`, `intake/PdfBoxDecryptionAdapter.java`, `routing/PdfBoxDerivedPdfBuilderAdapter.java` (all under `securedoc-infrastructure/.../infrastructure/`).
- Tests: `PageContentAcrossStreamsTest`, `ParallelRedactionV6Test`, `PdfBoxTempFileSupportSaveTest` (new); `PdfBoxDecryptionAdapterTest`, `PdfBoxDerivedPdfBuilderAdapterTest` (one test each); `v6-sample/` (6 PDFs and a README).
- Maps:
  - `01-detection/05-redaction.md`: page drawing read stream by stream; output saved through a stream; final check note; file and test lists.
  - `16-cross-cutting.md` X-1 and `15-leftovers.md`: `saveInto`, and line numbers.
  - `REGISTER.md`: LV-243 FIXED, counts 243.
  - Line references after the changed lines were shifted in all four.
- `docs/work/0155-task.md`, `docs/work/0155-report.md`.

## Commits
One commit on `feature/0155-pdfbox-redact-warnings` (see `git log`), merged into `next` with `--no-ff`.

## Not done, and why
- **A local v6 run whose log shows 0 `overwriting` lines.** A local run uses `securedoc-postgres`, a protected container, and nobody is around tonight to approve that. `ParallelRedactionV6Test` covers it with real v6 files. I've asked B (QUEUE-B.md) to search for `overwriting` and `read() returns -1` in the round-7 benchmark log once 0155 is in `next`.

## Questions for the owner
- **Upgrade PDFBox 3.0.2 → 3.0.8?** It fixes the fault at the source and brings the 3.0.3 to 3.0.8 fixes. It's a dependency upgrade, so I'm asking. Recommended: yes, as its own task with the full benchmark, because it touches every PDF step. Until then this fix is enough, and 3.0.2 stays.

## Suggested next step
0154 (deletion and alert corrections to 0141).

No other product's name or behaviour in code. Not a frozen area: redaction output only; V1 output is unchanged.
