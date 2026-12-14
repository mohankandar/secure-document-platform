# Report 0211: a credit score one digit apart under its own label

Date: 2026-12-04
Branch: `feature/0211-score-one-digit-apart`, from `next` `9d0fdbb3`.
Task: `queue/0211-task.md` (design chat 4 Dec 14:10; A's 14:08 trace of v6-13). Outcome: **DONE**.

## Plan check
A's live replay of v6-13 `580038649820-02` on `next` `9d0fdbb3` (14:06, kinds K9) found the following:
- The file is kept, and the final check held 0 at both moments.
- The only Review cause is a covered vision CREDIT_SCORE finding with `SHAPE_NOT_VALID`. The model read three digits in 300-850 under "Credit Score" on the same row. OCR read the same three places with one digit different, a value under 300.
- 0190's misread lift (`lifted`) takes only a letter or mark read for a digit, never a digit that disagrees, and only from four characters up.

v6b-01's handwritten SSN stays with a person (design chat 14:10).

## Change
- `VisionFindings.scoreOneDigitApart` (`VisionFindings.java:642`), called in `lifted`'s misread path (`:613`). It lifts a credit score (covered with no person) only when all of these hold:
  - the page's own label was found and the page's words say `SHAPE_NOT_VALID` (the existing misread path);
  - the model's own words give its label and a valid shape (`ownWords`, as before);
  - the model's characters are three digits in 300-850;
  - the page's value words in the box are three digits with at most one different;
  - the kind's own label stands left of the box on its row (`OcrLabelBinding.labelLeftOf`).
- Anything else goes its usual way, including any other kind. The cover box is never changed, and no item is dropped or narrowed.
- Maps: 04-ocr-vision (0211 under 0184/0195). REGISTER LV-290 (C's 0210 took LV-289).
- No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** (made-up values): `Task0211ScoreOneDigitApartTest` (application, 5).
- One digit apart under its own label on the row: covered with no person.
- Still not lifted:
  - two digits apart: still `SHAPE_NOT_VALID`, covered;
  - a model value out of range;
  - the label on the row above;
  - the CVV and PIN kinds.
- **Red without the change** (the new condition replaced by `false`, then restored): 1 of 5 fails, the one-digit case. The other four pass both ways.
- `mvn -o -B -Pdev-build -pl securedoc-application -am test`: BUILD SUCCESS. Domain 176, application 843, 0 failed.

**Replays of v6-13 `580038649820-02`** (kinds K9):

| run | CREDIT_SCORE | DOB, SSN | final check |
|---|---|---|---|
| live, `next` `9d0fdbb3` (14:06) | covered, `SHAPE_NOT_VALID` (a person) | covered | kept, held 0 |
| recorded (the 14:06 answers), this branch | covered, no person | covered | kept, held 0 |
| live run 1, this branch | covered, no person (trace `vision.ownWords`: page `SHAPE_NOT_VALID`, lifted) | covered | kept, held 0 |
| live run 2, this branch | covered, no person (lifted, as run 1) | covered | kept, held 0 |

Run 2 also had a page check, `UNREAD_PAGE` with `READ_IN_PART`: the model's answer for the page was read in part, and the replay tool's person cleared it. That is detection's page check (0190, C's 0210 causes), not this rule, and the 14:06 run and run 1 had none. It is the model's variation from run to run, so the Review count for v6-13 can still be 1 on such a run.

## Pre-merge
On `194807ff` (this branch with origin/next `4af47a88`, C's 0210, merged in; REGISTER conflict: C took LV-289, this is LV-290): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0211m-pg`, removed after): **BUILD SUCCESS**. Domain 176, application 851, scan bridge 149, infrastructure 360 / 2 skipped, API 1246 / 8 skipped, 0 failed. `python -I docs/architecture/maps/check-refs.py .`: 0 broken.
