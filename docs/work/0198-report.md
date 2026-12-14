# Report 0198: a covered vision item covers its whole value

Date: 2026-12-04
Branch: `fix/vision-cover-value-words`, from `next` `e45a8f1b`.
Task: design chat 4 Dec 04:24 (ANSWER to A 03:51), no task file. Outcome: **DONE**, into `next` under the slot after C's 0197.

## Cause (traced offline, 03:51)
Benchmark of 4 Dec (B 03:44), the only leak: v6 round `20261204-075340`, v6-16-bank-cordova `588811154786-02` credit authorisation. The vision credit score was covered automatically with the model's own box, which stood half a row high: widened `[0.206,0.313,0.048,0.023]` (bottom 0.336), the score's word from 0.331 to 0.339. The cover took the top of the characters only; the delivered copy (as proposed) still read the score. Before review the case was held for other items, so only the as-proposed round showed it. 0194's `placedOnOwnCharacters` (an empty box, at least 4 characters) and 0195's `placedByOwnCharacters` (the same row) do not apply.

## Change
`VisionFindings.coverWholeValue` (`VisionFindings.java:589`), called in `VisionFindings.of` for a **covered** item only:
1. every page word with a digit whose centre lies in the (widened) box is taken whole (`OcrLabelBinding.withValueWords`);
2. the model's own characters (at least 3) where they stand **once**, as a word or a run on one row, within one box height of the box (`ownCharactersNear`, the search 0194's `placedOnOwnCharacters` now shares).

The box only grows; it never shrinks or moves. An item for a person keeps the model's box; part 2 does not apply on a check line. Leak guards unchanged; drops unchanged.

Maps: 04-ocr-vision (0198 entry). REGISTER LV-282. No other product's name or behaviour in code. No schema, dependency or frontend change.

## Proof
**Unit tests** `Task0198CoverWholeValueTest` (application, 7; made-up values from v6-16's word places): the score boxed half a row high is covered whole (red on `next` with the benchmark's exact cover `[0.206,0.313,0.048,0.023]`); a word without a digit is never added; a box that already holds the value is unchanged; an item for a person keeps the model's box; a number OCR read in two pieces is covered whole; the model's characters on the next row are covered; found twice or shorter than 3: nothing added.
`mvn -o -B -Pdev-build test -pl securedoc-application -am`: BUILD SUCCESS, domain 176, application 776, 0 failed. `check-refs.py`: 0 broken.

**Page replay**, v6-16 `-02`: before live on `next` `e45a8f1b` (clean worktree `lv-a-0194-base`), after on this branch with the before run's recorded answers. The model gave the benchmark's box again (`[0.21,0.317,0.04,0.015]`). Before: the score's cover `[0.206,0.313,0.048,0.023]`, bottom 0.336. After: `[0.206,0.313,0.048,0.0261]`, bottom 0.339, the score word's own bottom. Findings unchanged otherwise (DOB, SSN, credit score covered; nothing to a person). The app's OCR reads no score on either finished copy, so the replay shows the cover's reach, not the scorer's reading; the next benchmark is the check.

**Test changed at the pre-merge (after B's 0199 was merged in):** `Task0198CoverWholeValueTest.anItemForAPersonKeepsTheModelsBox` asserted the reason `LABEL_NOT_RECOGNISED`. With 0199's `widenedOffOtherRows` the box of an item without the model's characters stops short of the score's row, holds no word, and the reason is `CHARACTERS_UNSURE`. The test is about a person deciding and the box staying as it was, so it now asserts only that a person decides (any reason) and that the box is unchanged. First pre-merge run: BUILD FAILURE on that assertion alone (application 790, 1 failed).

## Pre-merge
On `8566501d` (this branch with origin/next `22a60768`, B's 0199, merged in): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-a-0198m-pg`): **BUILD SUCCESS**. Domain 176, application 790, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed. `check-refs.py`: 0 broken. No frontend or schema change.
