# Report 0168: the sloping-scan leak, and a wider label list

Date: 2026-12-02
Branch: `feature/0168-sloping-scan-labels`, from `origin/next` `eb47885a`.
Outcome: **DONE, round to come.** Parts 1 and 2 built, tested and merged into `next` under the merge slot. The v6/v6b round (1.4) runs once 0164 is in `next`: v6b `589297433583-02` needs 0164's straightening as well (below).

## Plan check (QUEUE-A, 08:05)
The places were checked at `eb47885a`. The cause of part 1 was found before the plan was written, with a survey that needed no database (below), so the round with its database kept (1.1) was not needed for the diagnosis. A v6/v6b round on the fix proves 1.4. Two spellings were to be checked, not guessed: "TIN (SSN)" and "Lic. No." alone.

## Part 1: the sloping-scan leak
### Cause
A test-scope survey ran the app's own reader on v6's 4 sloping credit authorisations (`588811154786-02`, `586267437476-02`, `589262241288-04`, `465903253765-03`). It used `HybridPdfTextExtractionAdapter` with `TesseractOcrAdapter`, at 220 dpi (as the app) and at 300 dpi, then the rule readers. Codes only in the queue; digits masked in the survey output; the survey file is not committed.

The step that loses the label is **the OCR row rebuild** (`TesseractOcrAdapter.buildVisualLines`):
- Words were grouped one by one into a row whose band grew with each word (top = lowest top, bottom = highest bottom).
- On a slope of about 3 degrees the band soon spanned two text rows, and every word of the next row then "overlapped" it.
- The whole consent paragraph became **one text line, its rows interleaved word by word**, at both dpis. "born <date>" and "ending in <four>" were never next to each other, so no rule saw them.
- On `465903253765-03` the last four happened to stay next to its words, which is why one of the four was covered.

DPI, preprocessing and the rules are not the cause. B's outside check used Tesseract's own lines, which are right.

### Fix
- Rows are built from **Tesseract's own lines** (block, paragraph, line), which follow the slope.
- Lines of different blocks (a label in one block, its value in another, the reason for the rebuild) join one visual row only when:
  - they don't overlap across the page, and
  - their nearer ends, each carried on along its own line's slope, are within the one "same row" centre tolerance (`PageRows.CENTRE_TOLERANCE`, D4).
- Rows are read top to bottom, each left to right.

On the survey, all 4 documents now read "…, born <date>, Social Security number ending in <four>, …" as one line. The rules cover the last four and the date of birth on all 4 (`COVER`, labels "Social Security number" and "born").

### With C's 0164 deskew
0164 straightens the page before Tesseract reads it, which hid this on the pages it turns (C, QUEUE-C 10:40). Both are kept: the rebuild must also hold where the deskew leaves a slope, on photos, and on pages it does not turn. Checked together in a throwaway worktree: `next` + 0168, with the OCR part of 0164's option-(a) branch laid on top (`PageStraightener`, `PageTurn`, and `TesseractOcrAdapter` as git merges it, which it does without a conflict). Results:
- 0164's OCR tests (`OcrPageMean0164Test`, `PageStraightenerTest`) and 0168's tests pass.
- All 4 v6 credit authorisations and both v6b ones the owner named (`589297433583-02`, `462173231118-03`) are covered: SSN last four and date of birth.
- **On 0168 alone, v6b `589297433583-02` is still not covered.** Without straightening, Tesseract reads only 30 words on that page and does not read the consent paragraph at all, so no row rebuild can help. That page needs 0164's straightening. As the task says, the fix is the two together.

## Part 2: a wider label list (D4)
Spellings were collected from the task's list, the v6/v6b generators (`v6gen.py`, `v6bgen.py`), `gen.py`, `make_v5.py`, `v7add.mjs`, and the text of every PDF in real-v3, real-v4, real-v5, v6, v6b, v7 and v7x (label phrases before numbers, `pdftotext`). Each spelling group has a test of its own, `Task0168LabelSpellingsTest`. 33 spellings failed before the change. One of them came from v6 itself: "Account to Draft" was dropped.

Added:
- **SSN:** "S.S.#", "Social Sec. No.", "Social Security Account Number", "SSN/TIN", "TIN/SSN", "SSAN".
- **Date of birth:** "D/O/B", "D-O-B", "Birth Dt", "Dt. of Birth".
- **Licence:** "Operators License", "Operator License" (and "Licence"), "CDL".
- **Account:** "DDA", "Demand Deposit Account", "Account to Draft".
- **Routing:** "ABA/Routing", "Routing/ABA", "Transit/Routing", "Transit" (also "Routing & Transit", "Transit No.").
- **Card:** "Visa/MC", "Visa/Mastercard", "MC".
- **EIN:** "F.E.I.N.", "Fed ID", "Fed Tax ID".
- **Passport:** "PPT", "Passport Card", "Passport Card No./Number". The whole phrase is needed so that "Card No." is not read as a card label.
- **CVV:** "CVV/CVC", "CVC/CVV".

Already covered, now tested: "SS#", "Soc. Sec. No.", "Social Security #", "TIN (SSN)" (the bracketed "(SSN)" is read as the label), "D.O.B.", "Birthdate", "Date of Birth (MM/DD/YYYY)", "DL", "DL #", "4d DLN", "Driver Lic. No.", "Operator's License", "Acct", "Acct. #", "A/C", "ABA", "RTN", "Card No.", "Card #", "Credit Card Number", "PAN" and the rest in the test.

**Kept out on purpose (tested as no label):**
- "License #" or "Lic. No." alone: task 0047 decided "License number" alone is no licence label, and v6's "License #" is a real-estate licence that must not be covered.
- "CID" alone: alone it is often a customer id; the CVV rule (task 0062) accepts it only with card words.

**Labels of something else still win** (tested): Ref, Trans ID, Loan #, Member #, Loan No., Reference No., ISS, DD, Business License No., NMLS License #, Contractor License.

**Phrases per kind, before and after:**

| Kind | Before | After |
|---|---|---|
| SSN | 25 | 32 |
| ITIN | 12 | 12 |
| Date of birth | 19 | 23 |
| Driver's licence | 24 | 30 |
| Bank account | 14 | 17 |
| Routing | 13 | 17 |
| Card | 19 | 22 |
| EIN | 15 | 18 |
| Passport | 5 | 9 |
| CVV | 15 | 17 |
| PIN | 5 | 5 |
| Credit score | 14 | 14 |
| Labels of something else | 118 | 118 |

## Tests
- `TesseractOcrAdapterSpatialReadingOrderTest` (new tests, made-up words):
  - `aSlopingParagraphKeepsEachRowWholeSoItsLabelsStayWithTheirValues`: the failing shape. Three sloped rows stay three lines, and the rules cover the date of birth and the last four.
  - `aLabelAndItsValueInTwoBlocksStayOneRowOnASlope`.
  - `twoRowsOfOneColumnNeverJoin`.
  - **On the old code all three fail** (throwaway worktree on `eb47885a`): the paragraph became 1 line, and on a slope the SSN value was put after "Date of Birth:".
- `Task0168LabelSpellingsTest` (9): one test per spelling group, and the labels of something else.
- No existing test was changed.

## Proof
- **Before the commit** (`0b411720`, on `eb47885a`): `cd backend; mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL (`lv-a-0168-pg`, own port, removed afterwards).
  - Domain 176, application 590, scan bridge 149, infrastructure 305 (2 skipped), API 1189 (8 skipped).
  - 1 failure: `StagedPipelinePostgresTest.aStorageOutageMakesTheWorkWaitAndItGoesOnByItselfWhenTheStorageIsBack` ("export not queued"; the test waits on `Thread.sleep`). Run alone twice against the same database it passed, 28 of 28 both times. It is not 0168's area (pipeline storage outage).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- On the old code: the three new row tests fail (see Tests).
- **Pre-merge (§14)**, slot taken at 08:32. The branch is `origin/next` `e96c5569` + 0168 (merge `23d6b516`).
  - `cd backend; mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL: **BUILD SUCCESS**, 0 failed. Domain 176, application 590, scan bridge 149, infrastructure 305 (2 skipped), API 1189 (8 skipped).
  - The frontend was not run again: no frontend file changed in 0168 or on `next` since its last passing run (0163: auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110, a11y 456).
- **To come (1.4):** v6 and v6b with owner-run on `next` once 0164 is in (the two together). Target: these documents covered, 0 leaks before review and as proposed on these shapes.

## Not in this task
- E6 (a truly blank SSN field raises nothing): still mine, after 0164.

No other product's name or behaviour in code.
