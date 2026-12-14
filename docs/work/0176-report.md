# Report 0176: a masked SSN is never dropped; the final check holds a labelled last four left readable

Date: 2026-12-03
Branch: `feature/0176-masked-ssn-last-four`, from `next` `a0e128fb`.
Outcome: **DONE.**

## Plan check (QUEUE-B 10:06)
As written, with one finding: the rules path of the final check already held a rule-reader last four when the setting is on (`FinalPatternCheck.search`). Only the vision path skipped it by shape, so the map's E4 line was out of date on the rules half.

## Cause (v6d-26 paystub, C's replay of 09:53 and 10:13)
- A vision or AI proposal shaped `XXX-XX-####` was judged as a full SSN. Its shape is `MASKED`, so `OwnLabelRule` dropped it, whatever its label.
- The rule reader, which knows labelled last fours, missed this row. The row above's "Employee" was boxed two lines tall. It just met the row's centre rule (gap 0.01223, limit 0.01232) and came before the value's own "SSN" in the leftward walk. So "Employee" (another kind's label) claimed the value, it was dropped, and the last four leaked.

## Change
1. **A masked SSN proposal is the labelled last four** (`OwnLabelRule.evaluateProposal(…, LastFour)`). With the last-four setting on, a proposal of kind SSN whose place shows one mask and exactly four digits (`XXX-XX-5130`, `***-**-5130`; for a text place, four digits with the mask within 12 characters before) is decided as follows:
   - its own SSN label only: covered;
   - its own and another label: a person (`TWO_LABELS_CLAIM`);
   - another label only: a person (`OTHER_LABEL_CLAIMS`);
   - no label: a person (`LABEL_NOT_RECOGNISED`).

   With the setting off, nothing changes. Masked card numbers, `****1234` accounts and unlabelled last fours are not SSNs and stay as they were.
2. **Every reader passes the setting.**
   - Vision: `VisionFindings.of`/`decide`.
   - AI: `SensitiveDataDetectionService.byRule`. An AI proposal shaped `XXX-XX-####` is now a last-four candidate even when the model's context names no SSN word.
   - Final check, vision path (`SecondCheck.readItems` → `VisionFindings.decideModelBox`, mode `FINAL_CHECK`): only a last four under its own label is held as left readable. Anything else is no hit, so there is no false hold. A last four already covered has no digits left to read.
3. **Row walk (`OwnLabelRule.walkRow`, shared by `rowLeftOf` and `rowRightOf`).** Words stacked in the same columns, overlapping across but not on one row with each other, can't both be on the row. Of such a stack, the word whose centre is nearest the row joins and the others are left out. Words on one row that overlap (LV-268's stretched "Passport") are not a stack.

Maps: `01-detection/01-rules.md` (E4, the proposal paragraph, "Own label by position") and `01-detection/04-ocr-vision.md`.

## Tests
- `Task0176MaskedLastFourTest` (12):
  - vision masked SSN under "SSN": covered; under "Employee": a person; with no label: a person; setting off: dropped as before;
  - a masked card and a `****1234` account: unchanged;
  - the AI path;
  - v6d-26's row with C's full-precision Tesseract boxes: the SSN label is found and the row covered (fails on the old walk);
  - LV-268's same-row overlap: still labelled.
- `Task0176FinalCheckLastFourTest` (2): the final check holds a readable labelled last four, and ignores a covered one and an unlabelled one. It fails on `a0e128fb` (0 held).
- Application module after steps 1–2: 621 tests, 0 failed.
- Domain, application and infrastructure after step 3: BUILD SUCCESS, 0 failed.
- Page replay (0181's tool, `next` `5321c5be` merged in, rules only) of v6d-26 `463633326710-02-paystub.pdf` p1:
  - `rules.evidence`: own label "SSN" (`SAME_ROW_BEFORE`), shape VALID, no other label; before, "Employee" claimed it as `OTHER` and the value was dropped (C, 10:13).
  - Outcome: COVER, label words "SSN", detector `own-label-rule-last-four`. The finding is CONFIRMED and boxed over `XXX-XX-5130` (0.212, 0.188, 0.077 × 0.015).
  - Final check before review: 0 held. The page's EIN is covered as before.
  - Run through the tool's Maven command directly (`mvn -o -Pdev-build test -pl securedoc-api -am -Dtest=PageReplayTool` with its REPLAY_* settings), because `Replay-Page.ps1` couldn't be started from this session.
- Pre-merge (on `180c5cbe` = the branch + origin/next `3a4ba695`): backend `mvn -Pdev-build clean verify` with my own throwaway PostgreSQL BUILD SUCCESS: domain 176, application 639, scan bridge 149, infrastructure 344 (2 skipped), API 1215 (8 skipped), 0 failed. check-refs 0 broken. No frontend or screen-API change, so the frontend was not run (owner 09:31).

No other product's name or behaviour in code.
