# Report 0210: the final check's Review causes (B's benchmark 4 Dec)

Date: 2026-12-04
Branch: `feature/0210-final-check-review-causes`, from `next` `9d0fdbb3` (A's 0208 in). Built and tested in worktree `lv-c-base`.
Outcome: **done** for the approved part (every page check names its cause) and two fixes to my own 0205 R2. The remaining box holds are proposed as rules (QUESTION in QUEUE-C), not built. REGISTER LV-289.

## Plan check
QUEUE-C 4 Dec 13:25 and 14:10. No schema change, no dependency change, no frozen area. Causes as the design chat approved them (14:10); holds exactly as before. Rules for the box holds only as a QUESTION, never holding less.

## Change
- **Every page check names its cause.** `SecondCheck.Seen.unread(cause)` (the cause is required) replaces `unread()`. Causes: `READ_IN_PART` (a looped or cut-short answer, read in part; already there, now kept), `ITEMS_NOT_PLACED`, `NOT_RENDERED`, `CHECK_LINES_NOT_SEARCHED`, `IMAGE_NOT_DECODED`, `MODEL_NOT_SET` (approved), and two the code also had: `ANSWER_NOT_USABLE` (the model's answer could not be read, AI_005) and `MODEL_NOT_ASKED` (the finished page's reading failed, `FinalPatternCheck.readFinishedPage`). `FinalPatternCheck` carries it into the hold (log `FINAL_CHECK_HELD ... reason=`) and into the page check's placement (`FindingPlacement.forPerson(PAGE_CHECK, CHECK, PAGE, cause)`), which Review shows. Which pages are held is unchanged: the "only unread" test reads the same as before.
- **Debug trace** (codes and boxes only, never a value): `vision.covers` (the covers the check read) and `vision.notBesideCover` {kind, why} when R2 says no (`OcrLabelBinding.whyNotBesideACover`: `NO_LABEL`, `OTHER_WORD`, `NO_COVER_BESIDE`, `DIGIT_ON_ROW`).
- **Two R2 (0205) reading faults, found by the trace** (both held more, never less):
  1. R2 ordered the box's words by their centres. On v6b-06 "DLN" sits 0.001 higher than "4d", so the field number came after its name and was "another word". R2 now reads the box in reading order (row by row, left to right).
  2. A glued label read with a digit for a letter ("3D0B") was not matched; "d0b" is already one of the table's DOB readings. R2 now cuts a field number (1 or 2 digits, an optional letter) off and matches the rest against the table.

## What the nine holds were (live BEFORE_KEEPING replays, twice each, on `next` `9d0fdbb3` + the causes)

| page | run 1 / run 2 | cause |
|---|---|---|
| v6d-09 `733367657253-02`, v6-06 `737719443871-01`, v6-09 `733747041226-02`, v6b-09 `735004223064-02`, v6b-18 `585382294439-02` | page check / page check, each `reason=READ_IN_PART` | looped or cut-short answers, read in part: by design (0190, 0196). The cause now shows. |
| v6b-04 `736519420825-02`, v6b-27 `466906496876-03`, v6b-30 `462404939072-05` | DOB `CHARACTERS_UNSURE` / same | the model's DOB item has no characters and its box sits **one row below** the label "3 DOB", on the unread field number of the next row; the box holds no word (`NO_LABEL`). Proposed rule R7. |
| v6d-19 `583332677453-03` | DOB `CHARACTERS_UNSURE` / same | a wide box over two rows (the DOB label and the next row's name): `OTHER_WORD`; OCR read "3D0B" (fix 2). Stays held. |
| v6b-06 `734688162053-03` | cleared / licence `SHAPE_NOT_VALID` | R2's ordering fault (fix 1). |
| v6b-19 `584947863492-02` W-2 (skewed 2.2°) | SSN `CHARACTERS_UNSURE` / same | the SSN is fully covered, but OCR read two tall words on the bar and the table line ("9", confidence 0.4; a garbled word, confidence 0); under half their area is on the cover, so R1 counts them. Proposed option. |
| v6d-09 `733367657253-01` | SSN `CHARACTERS_UNSURE` / same | the model gave the SSN's characters, but its box is about 0.09 above the covered place, on the end of another number's row. Left to a person. |

After the two R2 fixes, live, twice each: v6b-06 **cleared / cleared** (before: cleared / held); v6d-19 held / held (`OTHER_WORD`, the two-row box, as expected).

## Proof
**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,Task021*Test,PageReplayTool*' -Dsurefire.failIfNoSpecifiedTests=false`: application 846, infrastructure 13 / 2 skipped, AI adapter 33, API 330 / 34 skipped, 0 failed. New: `Task0210PageCheckCauseTest` 6 (`READ_IN_PART` not asked again; `ITEMS_NOT_PLACED` asked twice; `ANSWER_NOT_USABLE`; `MODEL_NOT_SET`; `MODEL_NOT_ASKED`; a clean answer holds nothing) and in `Task0205FinalCheckTest` 2 (`task0210*`). Both R2 tests fail with the old two lines put back (checked by putting them back for one run): `expected: <null> but was: <OTHER_WORD>` and `expected: <true> but was: <false>`; their controls ("DLN" then "4d" is another word; "3D0X" is held) pass on both. The licence test calls `OcrLabelBinding.whyNotBesideACover` directly: through the whole reading, an older rule already clears that small test page without a cover, so it could not show R2. No test removed or weakened.
**Replays:** `replay-page.sh lv-c-base <pdf> 1 <case> <K9>` (PageReplayTool's Maven command, `AI=live`, BEFORE_KEEPING through 0201's tool). A recorded rerun (`AI=recorded`) does not give the keeping step the live answer (on v6b-06 its licence box spans two rows), so the fixes were replayed live.
**Maps:** `01-detection/05-redaction.md` (bullet "Every page check names its cause"), REGISTER LV-289 and counts. `python docs/architecture/maps/check-refs.py .`: 0 broken. The map's `FPC:` line numbers were already behind the file before this task; this change moves lines after 131 by 1 to 14 more. Not renumbered here.
**Pre-merge:** origin/next `9d0fdbb3` (had not moved since the branch was taken). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0210m-pg`, removed): BUILD SUCCESS, domain 176, application 846, scan bridge 149, infrastructure 360 / 2 skipped, API 1246 / 8 skipped, 0 failed. No frontend or schema change.

No other product's name or behaviour in code.
