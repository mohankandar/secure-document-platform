# Report 0156: the case-field check, new design (D19) and its screen (D20)

Date: 2026-12-01
Branch: `feature/0156-field-check-design`, from `origin/next` `4b74534c` (the integration head after round 7a/7b).
Outcome: **DONE.** B's first v6 + v7 run found v6-02 not held; fixed (below), and B's re-run passed. Merged into `next` under the merge slot.

## Plan check (QUEUE-A, 10:55)
The places were confirmed. The plan was written in QUEUE-A with two questions for the design chat, and the work went on with the plan's answers:
- **Q1:** names, dates and amounts give Matches or Not printed only.
- **Q2:** the safeguard is for the Primary field.

**Owner, 1 Dec: Q1 yes, Q2 yes.** Both as built; no code change.

## What changed
1. **The rule** (domain, new `CaseFieldDocumentCheck`): a result per document and per checked field.
   - **Matches:** the entered value is anywhere in the document. Separators are ignored, OCR look-alikes are allowed and pieces are joined. Other numbers on the page don't count; a traded contract's old number is ignored.
   - **Close:** OCR pages only. The value in the field's own place is one character off.
   - **Different:** the own place shows another value: on typed text any difference, on a scan two characters or more.
   - **Not printed:** never a mismatch.
   - **Not read:** the document's text could not be read.

   **The own place** is the value after the field's display name:
   - "Number", "No.", "No", "#", "Nbr", "Num" and "ID" count as one word, and a trailing one may be left out when the value holds a digit ("Account / Contract 734-…"; found by B's run, see below);
   - case and punctuation are ignored;
   - the value can be on the same line, joined to the label (`No.6100…`), or under it;
   - a sentence that names the label is not a place, and neither is another field's value.

   **The case holds** when:
   - a document is Different;
   - a Close is not confirmed (CLOSE_UNCONFIRMED);
   - or no document could be read (NOT_READ, fail closed).

   **The safeguard:** a Close of the Primary field, or of the only checked field, passes only when:
   - a typed document of the case matches it ("mixed: typed documents decide"; D19, v6-15),
   - or another field matches exactly on the same document.

   A Close of another field passes (D19's member-number example). Passing on Close shows nothing.
2. **Typed or OCR per page:** from `document_page_routes` (`ocrConfidence` set = OCR). A page with no route counts as OCR (fail closed).
3. **One loose matcher:** 0147's `CaseValuePlaces` matching moved to the domain as `LooseValues` (distance and look-alike counting added). Detection delegates to it, with no change in behaviour (`CaseValuePlacesTest` unchanged and passing).
4. **Storage, migration 102:** `case_field_check_documents` holds the check, document, field key, result, source and page. It holds no value. Every column has a remark, and the data dictionary is regenerated.
   - `case_field_checks.outcomes` is still written: MATCHES, DIFFERENT, CLOSE_UNCONFIRMED, NOT_PRINTED, NOT_READ or NOT_CHECKED.
   - Old rows with LOOKS_ALIKE or NOT_FOUND still read and still count as held.
5. **Logs:**
   - `CASE_FIELD_CHECK … documents=MATCHES:3,CLOSE:1` gives counts only;
   - `CASE_FINISHED` reasons are `FIELD_CHECK:DIFFERENT` or `FIELD_CHECK:CLOSE_UNCONFIRMED`; a check recorded before 0156 still gives `FIELD_CHECK`.
6. **The screen (D20):**
   - each field lists each document's result and where it was read (typed text or scan);
   - each value shows how many documents agree with it;
   - "Use this value" is offered only for a value cleaned to the field's format (a number or id drops spaces, dashes, dots and slashes) that passes the field's own rules and that a typed document shows. A scan-only value, or one that breaks the rules, says why it isn't offered.
   - **Reasons:** "Use this value" fills in "Corrected to the number printed in <file>, page N". "Keep as entered" first fills in "Kept as entered: matches <file> (typed); the scanned page was read differently" when a document supports the entered value; otherwise the person writes the reason.
   - **The contract number:** a change asks "Change contract X to Y?" first.
   - **The page viewer:** it uses Review's zoom controls (−/+, Fit) and mark style, moved into a shared `pageViewer.tsx` (Review uses them unchanged). The value is highlighted from the new `GET /api/v1/packages/{id}/case-field-check/marks`, which reads PDFBox text positions on the redacted copy, matched the same way. A hidden sensitive field gets no marks.
   - **The pager:** Previous/Next with "Match 1 of N" appear only with 2 or more matches.
7. **v7 (field-check part):**
   - `test-tools/v7-field-check/v7gen.mjs` with `MakeFieldCheckPdf.java` (Java and PDFBox; Python had neither reportlab nor Pillow on this machine) builds 14 cases, 20 one-page documents, typed or a picture of the text, with made-up numbers. A scan "one digit off" is printed with that digit changed, so the case does not depend on OCR.
   - The cases are written to `C:\dev\lexavault\test-pdfs\watched-drops-v7`, with `test-tools/owner-run/sets/watched-drops-v7-expected.json` (8 pass, 6 hold).
   - `owner-run --set v7` scores each case pass or hold ("As expected" column and total). Each document's contract and member numbers count as must-not values.
   - Not built as a v7 case: "one checked identifier". The demo entity requires the member number, so it is covered by the unit tests only.
8. **Maps:**
   - 08 (F7 rewritten, rules, endpoints, tests);
   - 12 (table, rules, master order);
   - 13a (FieldCheck, zoom shared, tests);
   - 05 (Review line numbers);
   - 03 (`CASE_FINISHED` reasons);
   - 14 (v7 tool; owner-run line numbers and v7);
   - 01-detection/03 (`LooseValues`).

   **REGISTER:** LV-250 (D19) and LV-251 (D20), both FIXED. The `CaseValuePlaces` evidence lines point to `LooseValues`.

## Tests
- Domain `CaseFieldDocumentCheckTest` (30):
  - each document mix: Matches, Close passing and held, Different (typed one off, OCR two off), Not printed;
  - a neighbouring contract one digit apart on a scan-only case; one checked identifier;
  - formats (`6100-5022-3890`, spaced, `No.6100…`, `#`, look-alike letters);
  - the label joined or above;
  - a traded contract; other numbers on the page; a sentence naming the label;
  - names as the confirming identifier;
  - unread documents;
  - no value in any `toString`;
  - D19's two real examples;
  - v6-02 as generated: the other contract under "Account / Contract" holds; "Contract term 120 months", a date or "Member since 2019" after a short label is no place.
- Application `CaseFieldCheckServiceTest` (20):
  - **Three tests changed for the owner's new rule, said plainly:**
    - the swapped digit is now `DIFFERENT` (was `LOOKS_ALIKE`);
    - "a value found in no document holds the case" became "a value no document prints is not a mismatch" (owner: "Never a mismatch");
    - the new-batch test's text gained the labels (a number without its label is now Not printed).
  - The screen test expects `DIFFERENT`.
  - **New tests:** D19 with each document's stored result, v6-02, the screen's results and offered values, a value that fails the field's rules is not offered, cleaning, not read.
- `CaseFieldCheckDocumentsPostgresTest` (4, PostgreSQL made by the schema step):
  - rows kept with their check, and the first record stands;
  - an old check without rows still reads;
  - an unknown result is refused, and rows go with their document and case;
  - no value column, and every column has a comment.
- `PdfBoxValueBoxesAdapterTest` (3): the value's place with dashes; split in two; not found.
- `fieldCheckRules.test.ts` (18; 10 before): the new outcomes, each document's result, agreement, offered values only, both reasons, the contract question, "Match 1 of N". The match-place test now expects each place's field key.
- **On the old code:** the owner's cases were run through task 0107's rule (`CaseFieldTextCheck.check`, still in the code unchanged) with the outcome the owner expects. The proof test was not committed. **4 of 5 fail as in the owner's v6 table:**
  - v6-02 passes (expected hold);
  - D19 / v6-15 holds (expected pass);
  - not printed (v6-25, v6-28) holds (expected pass);
  - D19's member-number example holds (expected pass).

  The fifth, a neighbouring contract on a scan-only case, holds under both rules. The same cases pass under the new rule (`CaseFieldDocumentCheckTest`, `CaseFieldCheckServiceTest`).

## Proof
- **Whole backend** against a throwaway PostgreSQL (`lv-a-0156-pg`), `cd backend; mvn -o -Pdev-build clean verify`: BUILD SUCCESS, 0 failed.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 174 | 0 |
  | Application | 533 | 0 |
  | Scan bridge | 149 | 0 |
  | Infrastructure | 285 | 2 |
  | API | 1167 | 8 |
- **Pre-merge proof (merge slot, branch `438a4a13` = `origin/next` `e738fe35` + 0156), `mvn -o -Pdev-build clean verify` with PostgreSQL tests:**
  - First run, alongside the frontend browser suites: BUILD FAILURE, 2 timing tests in the API module failed: `VisionModelAdapterTest.anAnswerLaterThanTheLimitIsNotRead:108` ("the next page is asked as usual") and `WorkersThatGrowTest.workersRiseToTheHighestAndDropBackWithoutStoppingAJob:137` ("no more than two after the number came down: 3"). Neither touches the field check, and neither test was changed.
  - Re-run on the idle machine: BUILD SUCCESS, domain 176, application 533, scan bridge 149, infrastructure 285 (2 skipped), API 1167 (8 skipped), 0 failed. Both tests passed.
  - Frontend `npm run test:standalone`: all passed (auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110, a11y 456).
- **Data dictionary:** regenerated with `scripts\Update-LexaVault-DataDictionary.ps1` (123 tables, every column described). `DataDictionaryPostgresTest` passes.
- **Frontend:** `npm run test:standalone`, all passed:

  | Suite | Passed |
  |---|---|
  | auth | 10 |
  | vocabulary | 294 |
  | ui-framework | 8 |
  | oidc-signin | 237 |
  | tablet | 110 |
  | a11y | 456 |

  `npx tsc --noEmit` is clean.
- **v7:** `node test-tools/v7-field-check/v7gen.mjs` built 14 cases and 20 documents.
- **B's v6 + v7 run on `fd7e3e8c` (QUEUE-A, 13:58):**
  - v7: 14 of 14 as expected (8 pass, 6 hold: DIFFERENT x5, CLOSE_UNCONFIRMED x1); 0 leaks.
  - v6-15, v6-25, v6-28 pass, as needed. No v6 case newly holds (27 with a result, all CLEAR; v6-08, v6-14, v6-24 stopped as in the baseline). Leaks and coverage as the baseline.
  - **v6-02 did not hold.** Its card authorization prints the other contract as "Account / Contract 734-264443-514", without "Number", so the label was not found and the document counted Not printed.
- **Fix after B's run:** a trailing number word may be left out of the label when the value read holds a digit (`OwnPlace.label`, `shortLabel`). Two tests added (30 in all). Before the change, every v6 and v7 document's text layer was scanned for "contract" or "member" followed by a number other than the case's: only v6-02's card authorization has one, so no other typed document changes. Scanned pages are checked by B's re-run.
- **B's v6 re-run on `f3255055` (QUEUE-A, 15:36, round `20261201-200729`, corrected expected file 235 / 419):**
  - v6-02 **holds**: `contract_number=DIFFERENT member_number=MATCHES documents=MATCHES:4,DIFFERENT:1,NOT_PRINTED:1`, review reason `FIELD_CHECK:DIFFERENT`.
  - v6-15, v6-25, v6-28 pass. No case newly holds (27 field-check lines: 26 CLEAR, 1 HELD). v6-08, v6-14, v6-24 stopped as in the baseline.
  - Before review: 0 leaks; to Review 23 of 30 (baseline 25).
  - As proposed: covered 191, missed 14 (SSN 8), not delivered 30 of 235; wrongly covered 15 of 419. One more labelled last-four SSN is left readable than in the baseline re-score (13 missed): that is detection, not the field check.
- **owner-run and the corrected v6 file:** the corrected `watched-drops-v6-expected.json` (235 to cover / 419 must-not, from `queue	est-sets`) is now in `test-tools/owner-run/sets/`, and `V6_KINDS` maps its labelled last-four SSN label to SSN (owner-run stopped on it before).

## Not in this task
- A Business-Admin list of extra label words (a later round, as the task says).
- An end-to-end browser test of the field-check screen (none existed; its words and rules are tested).
- The v6 + v7 run on the branch: asked of B in QUEUE-B, after B's baseline.

No other product's name or behaviour in code.
