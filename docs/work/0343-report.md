# Report 0343a: the test mark is stamped last, and no check reads it

Date: 2026-12-12
Branch: `feature/0343-mark-and-march`, from `docs/0343-plan` `447c4ac2` (plan approved by the design chat at 14:27)
Asked by: the design chat, 12 Dec 14:02 (owner 14:00): "The test mark must never be on any page a check reads."

0343b (reading a marching vision answer in two halves) is a separate step. Its PoC runs on the GPU after the 0336 proof, and it gets its own section here when built.

## What changed

- **The burn makes no mark under any licence.**
  - `DocumentRedactionService` asks the burn for `RedactionOptions(true, false)` when the copy is searchable, and uses the two-argument call otherwise.
  - The trial file before review is unmarked too.
  - So the burn check, the final check and the second check all read what production reads.
  - The burn adapter keeps its `nonProductionMark` option (still tested by `NonProductionMarkTest`), but the service never sets it.
- **The stamp is the last step,** only under a licence for tests.
  - It runs after the burn check, the final check and the second check pass, and before the checksum, size, store and redaction record. Those are now of the stamped (delivered) copy.
  - A document a check holds for a person returns before this, so it is stamped only when it finishes.
- **New port `TestMarkPort`** with the adapter `PdfBoxTestMark`:
  - `stamp`: `NonProductionMark.draw` on every page, kept off that page's boxes, plus the file flag.
  - `onlyTheMark`: a fail-closed comparison. It requires:
    - the same pages, page shapes and annotations;
    - the same file information, apart from the flag;
    - each page's own streams byte for byte, wrapped only in `q` / `Q`, plus exactly one stream holding only the mark's drawing operators (no text, image, inline image, form or fill);
    - the same resources, apart from one ExtGState;
    - each page's extracted text the same.
- **Fail closed:** no port wired, a stamp that throws, or a check that fails stops the document.
  - Code: `REDACTION_TEST_MARK_NOT_VERIFIED` → **LV-RED-006** ("The test mark couldn't be checked", IT Admin, not retryable).
  - Log: `TEST_MARK_NOT_VERIFIED document= package= page= why=` (codes only). Nothing is stored or delivered.
  - On success the log says `TEST_MARK_STAMPED`.
- **Production licence:** no stamp step at all. The port is wired but never called, so the bytes are as before.
- **Error code table:** `docs/work/lv-error-codes.md`, `docs/api/error-codes.md`, `LvErrorCodeRegistryTest` (RED 6, 180 in all) and the generated guide and frontend files.
- **Wiring:** `config/roles/ManagerConfig` adds `.withTestMark(new PdfBoxTestMark())` to the redaction build (on `next`; it was `ApplicationServiceConfig` before C3 step 2).
- **Map:** `docs/architecture/maps/01-detection/05-redaction.md` (flow 6 and 9a, the test mark check, the licence row, files).

## Tests changed because their premise changed

- `Task0316OneReviewStopTest.underATestLicenceTheMarkedFileStillMatchesItsMarkedTrial` is renamed `underATestLicenceTheFinishedFileStillMatchesItsTrial`. Neither file carries the mark now. It also asserts one stamp and the flag on the stored copy.
- `SearchableRedactionServiceTest.aTestLicenceMarksTheStoredCopyAndAnyOtherDoesNot` and `PageReplayTool` now wire the stamp. Without it, a test licence fails closed.

## New tests

- `PdfBoxTestMarkTest`:
  - A stamp passes the check, shows on every page and adds no text.
  - It never touches a box.
  - These fail closed, each with its own reason: an unstamped copy; text, a picture, an inline image or a fill in the mark's stream; a changed or added stream; an added page; changed file information; a rotation; an annotation; a font; a second graphics state; an unreadable copy.
  - Two stamps draw the same.
- `SearchableRedactionServiceTest`:
  - The burn is never asked for the mark, the stamp receives the unmarked copy, and only the stored copy is flagged.
  - A failed check, a missing port or a stamp that throws stops the document with LV-RED-006 and stores nothing.
  - A production licence never reaches the stamp.
- `Task0316OneReviewStopTest.underATestLicenceAHeldDocumentIsNotStamped`.

## Runs

All runs are from `backend/` (13 Dec, after B's night), with the throwaway Postgres `lexavault-0336-pg` for the database tests.

- **Generated files:**
  - `mvn -o -q -Pdev-build -pl securedoc-domain test -Dtest=LvErrorCodeGuideTest -Dlv.codes.write=true` wrote `lv-error-guide.properties` and `lv-what-to-do.properties`.
  - `mvn -o -q -Pdev-build -pl securedoc-application -am test -Dtest=LvErrorCodeFrontendFileTest -Dlv.codes.write=true` wrote `lvErrorCodes.generated.ts`.
  - Order matters: the guide must be written first. The frontend file I wrote before it was stale, and the test said so.
- **Targeted:** `mvn -o -Pdev-build -pl securedoc-api -am test -Dtest='PdfBoxTestMarkTest,SearchableRedactionServiceTest,Task0316OneReviewStopTest,LvErrorCode*Test,TechnicalFailure*Test,DocumentRedactionService*Test'`: domain 17, application 22, API 60, BUILD SUCCESS.
  - **First run: 1 failure, in my test.** `underATestLicenceNoStampOrAFailedStampStopsTheDocument` ran the service twice on one document. After the first stop, the document was no longer REDACTING, so the second run was refused for that reason (ValidationException), not by the stamp check.
  - It is now two tests, each on a fresh document: `underATestLicenceNoStampStopsTheDocument` and `underATestLicenceAFailedStampStopsTheDocument`.
- **Full verify:** `mvn -o -Pdev-build clean verify`: domain 238, application 1,343, scan bridge 149, infrastructure 566 (6 skipped), API 1,660 (11 skipped). **BUILD SUCCESS**, 21 min.
- **Frontend** (the generated codes file changed): `npm ci`, then `npm run test:standalone`.
  - **First run: 1 failure, a count.** `lvCodes.test.ts` counts every code, and with LV-RED-006 there are 180, not 179. I raised the count, as earlier tasks did, and added a check that `REDACTION_TEST_MARK_NOT_VERIFIED` maps to LV-RED-006.
  - **Second run:** auth 19, vocabulary 368, ui-framework 8, oidc-signin 279, tablet 110, a11y 532. All passed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

## Never-again cases

C's NA-0031/32 (`ced7eab3`) are approved to join this branch. They sit on `feature/0331-review-measure` (the never-again runner is not on `next` yet), so they join when 0331's tools are on `next`, or with the design chat's word on how to bring them.

No other product's name or behaviour in code. No schema change, no new dependency.

## Port onto `next` (13 Dec, for round 18)

- `7f509f96` did not merge into `next` `831e6c64`: C3 step 2 had moved the redaction build into `config/roles/ManagerConfig`.
- Ported by cherry-pick onto a new branch, `feature/0343a-mark-next` (no history rewritten):
  - The one wiring line `.withTestMark(new PdfBoxTestMark())` is in `ManagerConfig`'s redaction build.
  - `ApplicationServiceConfig` is taken from `next` unchanged.
  - Map 05-redaction: step 5b (0338) and step 6 (0343a) both kept; the settings table points at `ManagerConfig`.
- Code counts stay 180 on `next`. With 0345 (LV-SYS-018) in round 18 they become 181 in `LvErrorCodeRegistryTest` and `lvCodes.test.ts`; that is the round's merge resolution.
- Command: `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='PdfBoxTestMarkTest,SearchableRedactionServiceTest,Task0316OneReviewStopTest,LvErrorCode*Test,TechnicalFailure*Test,DocumentRedactionService*Test' -Dsurefire.failIfNoSpecifiedTests=false` (throwaway `lexavault-0336-pg`). Result: domain 17, application 22, API 60; 0 failures. These are the same counts as before the port, and the generated-file checks are among them.
- Frontend: `node --experimental-strip-types --test src/studio/lvCodes.test.ts`, 6 of 6. The frontend files are the same as in `7f509f96`, whose full `npm run test:standalone` was green.
