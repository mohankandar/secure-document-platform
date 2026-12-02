# Report 0168: the sloping-scan leak, and a wider label list

Date: 2026-12-02
Branch: `feature/0168-sloping-scan-labels`, from `origin/next` `eb47885a`.
Outcome: **DONE.** Parts 1, 2, 3 and 3a and E6 built; with parts 3/3a and E6 the v6/v6b round has **0 leaks before review** on both sets (below). Parts 1 and 2 were merged into `next` this morning; parts 3/3a and E6 go in together (merge below).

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
- **1.4, the v6/v6b round** on `next` `8b34090a` (0168 + 0164), `lexavault-0106-pg`, 2 Dec 11:20-12:15 (v6 `20261202-161708`, v6b `20261202-164821`):
  - **0168's shape: met.** The SSN last four and the date of birth are covered on all 4 v6 sloping credit authorisations and both v6b ones, before review and as proposed.
  - **Not met on the same pages:** v6 `588811154786-02`, the credit score leaks as proposed (before review the case was held). The OCR reads the score's table row without its "Score" label, with and without 0168 (survey on 0164's `34b9a63d` and on `next`: the same row text). The score was covered by the vision box in C's 0164 round.
  - **Other leaks:** v6 5 before review, 18 as proposed; v6b 4 before review, 10 as proposed. Before review they are all photo-ID dates of birth (v6 5 of 8, v6b 4).
  - **Cause of the photo-ID leaks (not 0168):** OCR reads none of the ID card's small field labels ("DOB"), the same text with and without 0168 (survey on `e96c5569` and on `next`). The vision model boxes the date. Since 0163 a vision box is decided by the own-label rule (`VisionFindings.decide`): no label it knows and words read clearly → dropped. Before 0164 (B's v6 round `20261202-052828`, `6b321279`) the same boxes went to a person and were covered as proposed. With 0164 they are dropped and the case exports with the date readable. C's 0164 round (`34b9a63d`) did not contain 0162/0163, so it could not show this. The credit-score leak above looks the same (a printed label OCR does not read). For the design chat: which change is wanted (an ID card's dates, a table cell's label that only the vision model reads).

- **Pre-merge (§14), parts 3/3a + E6 together**, slot taken 14:02. The branch is `origin/next` `6c6433c5` (with C's 0169) + `feature/e6-blank-field` (merge `fc2fb15e`; one conflict in `REGISTER.md`, both rows kept; 0169's `OwnLabelRule` reference re-pointed past part 3's lines).
  - `cd backend; mvn -o -Pdev-build clean install` with a throwaway PostgreSQL (`lv-a-0168p3-pg`, removed): **BUILD SUCCESS**, 0 failed. Domain 176, application 601, scan bridge 149, infrastructure 332 (2 skipped), API 1205 (8 skipped).
  - Before it, on the branch alone: 2 failures in the first full run. `DetectionScoring0130Test.anUnlabelledAiValueIsDecidedByTheStrengthOfItsShape` asserted the old drop and was changed (above). `StagedPipelinePostgresTest.aStorageOutage…` (the timing test of this morning) passed alone twice.
  - `scripts\Update-LexaVault-DataDictionary.ps1 -Check`: every table and column has a comment; the files are up to date. `check-refs` 0 broken. No frontend file changed in these commits or in `next` since the last frontend run.

## Part 3 and 3a: a proposal is never dropped for want of a label (owner 2 Dec 07:51-08:10; design chat 12:28, 12:44)
Branch `feature/e6-blank-field`, commit `446aa007` (on E6 `2888798c`); start line QUEUE-A 12:30.
- **3.1, never dropped.** `OwnLabelRule.evaluateProposal`, used for the AI's values (`SensitiveDataDetectionService.byRule`) and the vision model's boxes (`VisionFindings.decide`). Where the rule would drop a value for having no label it knows, a proposal goes to a person, `LABEL_NOT_RECOGNISED`, boxed. 0163's "read unclearly → a person" step on the vision path is gone (it only hid the drop).
  - **Still dropped:** a masked value; a weak shape under the label of something else ("labels of something else still win"); a date in a box of another kind; 0147's future or issue/expiry dates. The rules alone keep D3's drop.
  - **Label words:** the words before the value on its row, at most 4, only when the nearest ends like a label (a colon, "#", "No."). A word with a digit, a comma or no letter stops them, so a name before a value (a value itself) is never kept. None → no label words (`words=none` in the log).
  - **Not done here (QUEUE-A 12:45):** the vision model gives no label words (kind and box only); asking it is a prompt change (v3) that would change what it finds. A follow-up.
  - **The final check** (task 0165, `VisionFindings.decideModelBox`) keeps its own reading: a box with no label it knows is no hit there, as before. A question for the design chat if that should change.
- **3.2, a poor page is one item** (backend only, design chat 12:44). 3 or more on one page carry `LABELS_NOT_RECOGNISED_ON_PAGE`, each with its own box and label words. No `src/studio` change: the Review screen does not group them yet.
- **3.3, the log.** `LABEL_NOT_RECOGNISED tenant= kind= words="…" count=` per entity, kind and spelling, at the end of detection. Label words only.
- **3a, the recurrence count.** A reviewer's Redact (`FocusedReviewService`) on such an item with label words counts its document once for the spelling, normalised (case, dots, colons, spaces).
  - Keep visible does not count.
  - Its own transaction; a failure is logged as `LABEL_SPELLING_NOT_COUNTED type=` and never fails the decision.
  - **Migration 104:** `label_spelling_counts` (entity, kind, spelling, documents, last seen) and `label_spelling_documents` (one row per counted document; erased with its document; the count stays). Comments in the changelog; data dictionary regenerated with `scripts\Update-LexaVault-DataDictionary.ps1` (every table and column has a comment). Nothing reads the count yet (round 8's link, from 3 documents).
- **Tests:**
  - new: `Task0168ProposalsTest` (7), `LabelSpellingCountOnRedactTest` (3), `LabelSpellingCountsPostgresTest` (3);
  - **changed, because they asserted the old drop:** `ScannedPages0131Test` (an unlabelled weak account, a name and a ZIP code under an account box: now a person, `LABEL_NOT_RECOGNISED`, never covered; the final check's reading unchanged) and `DetectionScoring0130Test.anUnlabelledAiValueIsDecidedByTheStrengthOfItsShape` (the weak AI value: now a person).
- **The round** (`next` `8b34090a` + E6 + parts 3/3a, `446aa007`; v6 `20261202-180322`, v6b `20261202-183304`; "was" = the 1.4 round on `next` without them):

| | v6 before review | v6 as proposed | v6b before review | v6b as proposed |
|---|---|---|---|---|
| Leaks | **0** (was 5) | 12 (was 18) | **0** (was 4) | 8 (was 10) |
| Must-not covered | 0 (was 0) | 10 (was 3) | 1 (was 2) | 13 (was 5) |
| Cases to Review | 20 of 30 (was 13) | - | 18 of 30 (was 14) | - |
| Findings to a person | 47 (was 23) | - | 46 (was 27) | - |

  - The 4 v6 and 2 v6b sloping credit authorisations: SSN last four, date of birth and (`588811154786-02`) the credit score covered, before review and as proposed.
  - **Open, as proposed:** the photo-ID dates of birth (v6 7, v6b 8). On `735984207712-02` the vision model proposed no date of birth at all; its two boxes are licence boxes. Nothing was dropped: the model did not propose it. Before review these cases wait for a person. Also open as proposed on v6: a CVV, 3 EINs, an SSN on a paystub.
  - More cases go to a person (the price of "never dropped"), and more must-not values are covered when every proposal is accepted unread.

## E6, after 0164 (a truly blank field raises nothing)
Branch `feature/e6-blank-field` from `next` `8b34090a`, commit `2888798c`; plan check QUEUE-A 11:18.
- **Evidence:** OCR pages carry the ink no OCR word explains (`FieldInk`: 0164's `PageRouter.inkRegions` at 100 dpi, form lines and table rules removed, every OCR word with a letter or digit explaining its ink) as `UNEXPLAINED_INK` regions, and one `INK_CHECKED` region that says the check ran. Geometry only.
- **Rule** (`OcrSensitiveFieldSafetyPolicy.blankField`), for a strong label whose value OCR read as nothing, in its field area (`FindingPlacements.fieldArea`):
  - ink no OCR word explains → a person, `UNREADABLE_AFTER_LABEL`, boxed over the field and the marks;
  - no OCR word and no such ink, on a page whose ink was checked → nothing (counted as `ocrGuardBlankFields` in `FINDING_EVIDENCE_SUMMARY`);
  - an OCR word in it (a value put on another text line), or no ink check → held as before, `LABEL_WITHOUT_VALUE` (fail closed).
- **Tests:** `BlankFieldGuardE6Test` (4, the rule on a page's words and regions) and `BlankFieldE6Test` (3, a scanned page through the app's text reading with a given OCR answer: blank field, marks in the field, a garbled value on another text line). On the old code every case was held.
- **Proof:** `cd backend; mvn -o -Pdev-build clean verify` with a throwaway PostgreSQL (`lv-a-e6-pg`, removed): BUILD SUCCESS, 0 failed (domain 176, application 594, scan bridge 149, infrastructure 322 / 2 skipped, API 1193 / 8 skipped). `check-refs` 0 broken. No frontend file changed.
- **On the round:** with parts 3/3a (above).

No other product's name or behaviour in code.
