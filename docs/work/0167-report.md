# Report 0167: two more own-label positions (a label after the value, a label across a page break)

Date: 2026-12-01 / 02
Branch: `feature/0167-label-positions`, from `next` `45643e66` (0162 merged).
Outcome: **DONE.** Benchmark: no leak and no extra wrongly covered value from the two new positions. One label gap ("Driver Lic.") found and fixed. Merged into `next` under the merge slot.

## Plan check (QUEUE-B, 22:30)
- Places confirmed at 0162 `59c26407`.
- **Before:** the evaluator looked before the value on its row, in brackets right after it, at the caption or column header above, and at ID field codes, one page at a time. Nothing crossed a page. After the value, only a whole bracketed phrase counted.
- **Two narrowings, stated in the plan line and in QUEUE-B 23:18:**
  - (a) A label after the value counts only when it closes a bracket, or when no number follows it on its row. A label followed by a number starts the next field: in "D1234567 Date of Birth 01/02/1980", "Date of Birth" labels the date, not the licence. It never counts across a sentence end. It is used only when nothing labels the value before it ("before" wins), so no new `TWO_LABELS_CLAIM` comes from it.
  - (b) "The top of the next page" means the first number on the page; numbers on the page's first row (a running header) are not counted.

## What changed
1. **A label after the value** (`OwnLabelRule.afterOnRow`, places `AFTER_IN_BRACKETS` and the new `AFTER_ON_ROW`):
   - only filler may stand between the value and the label: "is", "is the", "was", "=", ":", brackets, "last four of";
   - the row is followed word by word, as before the value;
   - "Applicant 04/05/1961 is the birthday", "04/05/1961 (DOB)" and "1234 (last four of SSN)" now have their own label;
   - a label of another kind there is the other label. It drops a weak shape and sends a strong one to a person, as before the value.
   - **Found by an existing test** (`DeterministicContextPrecisionTest`): "range 300 to 850. Your credit score can change" took the next sentence's label. A label after the value no longer crosses a sentence end.
2. **Across a page break** (`OwnLabelRule.evidence(…, previousPage)`, place `PREVIOUS_PAGE`). When nothing on the value's own page labels it and it is the first number on its page, the page before is checked. Its last label owns the value when that label is the kind's label and no value of the kind follows it on that page. Nothing else crosses a page.
   - The five-argument `evidence` stays, so A's calls are unchanged.
   - `LocalRuleBasedDetectionAdapter.detect` hands each page its predecessor from the same input list, a page batch's shared pages included. A page whose predecessor is not in the list crosses nothing.
   - The reader's fast path (`mayBeLabelled`) looks at the page before too.
3. **Reader:** a four-digit candidate with the last-four label right after it ("1234 (last four of SSN)", "1234 = last 4 of SSN"). It comes under the last-four detector, so the "Treat labeled last-four SSNs as sensitive" setting still decides.
4. **Map:** `01-rules.md` (positions (2) and (4), the reader's page before, line numbers). `check-refs` 0 broken.
5. **Found by the benchmark** (`b4f12543`): "Driver Lic. No." was not a licence label (only "drv lic" and "dr lic" were in `KindLabels`). On a v6 bank application, two licence numbers leaked when the AI did not propose them. "driver lic", "driver's lic" and "drivers lic" were added. The map lists no label words, so it is unchanged.
6. **Merge with `next`** (`9d7a9fd0`, origin/next `a3d0e8da`: A's 0163 and 0165). One conflict, in `PageBatchesEqualWholeDocumentTest`. 0163 expects no date-of-birth finding on page 21, and 0167 covers it through the label after it ("… is the birthday"). Resolved on 0167's side, in both the batched and the no-overlap assertion, with a comment naming both tasks.

## Tests
- **New `Task0167LabelPositionsTest` (9):**
  - A's two fixtures;
  - "(DOB)" and "(last four of SSN)";
  - a label followed by its own value starts the next field;
  - an other-kind label after the value;
  - no crossing of a sentence end;
  - a cross-page label with a value of another kind on the next page (no);
  - a label at the foot of a page with its own value on that page (does not cross);
  - only the first number at the top of the next page, and only from the page right before.
- **New in `OwnLabelRuleEvaluateTest` (2):** the label after the value, and the label on the page before (both as `FoundLabel` with their place).
- **On the 0162 code** (`45643e66`, the test file copied into a temporary worktree): the 3 position tests fail (sentence, brackets, page break). The 6 guard tests pass on both, as guards do.
- **Changed, said plainly:**
  - `PageBatchesEqualWholeDocumentTest`: A's date of birth on page 21 is now covered on its own page, because its row reads "… 1961 is the birthday", a label after the value. With or without shared pages it is CONFIRMED. Under 0162 it was no finding without shared pages and a person's with them.
  - The wording of two lines in my own new test, while writing it. "Verified by phone: 4321 (last four of SSN)" has "phone" before the value, and a label before wins. The "another number above" case needed a header row above it. No existing test was changed for this.

## Proof
- **Backend on the branch** (`f91937e1`, `mvn -o -Pdev-build clean package`, PostgreSQL tests skipped): BUILD SUCCESS, 0 failed.

  | Module | Tests | Skipped |
  |---|---|---|
  | Domain | 176 | 0 |
  | Application | 571 | 0 |
  | Scan bridge | 149 | 0 |
  | Infrastructure | 304 | 107 |
  | API | 1164 | 160 |
- **`b4f12543`:** `Task0167LabelPositionsTest` 10 (the new "Driver Lic." test included), `Task0162OwnLabelRulesTest` 10, `OwnLabelRuleEvaluateTest` 27, `OwnLabelRuleDecideTest` 11: 0 failed. Before the change, the same rows gave no licence finding (a probe test, not kept).
- **Benchmark** (owner-run from lv-b-0166 with `--backend` on this branch's jar at `f91937e1`; 0162's round `30dbc642` is the comparison). Scorecards `20261202-052828` (v6), `-055514` (real-v4) and `-062307` (v7), in lv-b-0166 `test-tools/owner-run/results/`.
  - **v6:**
    - Before review: 2 leaks (0162: 0), automatic 9 of 30 (9), to Review 18 (17), findings to a person 37 (35).
    - As proposed: 12 leaks (11), covered 193 (187), missed 12 (11), must-not wrongly covered 12 of 419 (12), false page checks 0 of 8, traps 2 of 3.
    - The 2 leaks before review are the "Driver Lic." licence numbers (point 5; the AI had proposed them in 0162's round and not in this one).
    - As proposed: 1 credit authorisation fewer leaks (465903253765-03). Three still leak their SSN and date of birth. The rules cover them on Tesseract's own words outside the app, so this is upstream of the rule; it is in the 0162 report, not settled here.
    - CVV, EIN and paystub SSN: read only by the vision model, as in 0162's round.
  - **real-v4:** 0 leaks; to Review 3 of 24 (0162: 4). The autopay routing number is covered. The rest are two ID-copy dates of birth (D5, decided) and one unread page.
  - **v7:** 0 leaks, 0 of 29 must-not values covered (unchanged).
  - **v7x (0166's new cases):** stopped at scoring, "the vision model: AI server answered HTTP 500". It runs again after C's round (0166's report).
  - No set has more wrongly covered values than in 0162's round (v6 12 and 12, v7 0 and 0). No leak traces to the two new positions.
- **Pre-merge test (merge slot):** on `9d7a9fd0` = origin/next `a3d0e8da` + 0167 (`next` did not move during the test).
  - **Backend:** `mvn -o -Pdev-build clean verify` against a throwaway PostgreSQL (`lv-b-0167-pg`, removed after): BUILD SUCCESS, 0 failed. Domain 176, application 581, scan bridge 149, infrastructure 305 (2 skipped), API 1186 (8 skipped).
  - **Frontend:** `npm run test:standalone` with `LV_E2E_PORT_BASE=15275`: auth 10, vocabulary 294, ui-framework 8, oidc-signin 237, tablet 110, a11y 456, 0 failed.

No other product's name or behaviour in code.
