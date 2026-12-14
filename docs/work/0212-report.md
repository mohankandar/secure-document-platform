# Report 0212: R7, the photo-ID date-of-birth box one row off its label

Date: 2026-12-04
Branch: `feature/0212-dob-box-one-row-off`, from `next` `4af47a88`. Built and tested in worktree `lv-c-base`.
Outcome: **done**. Added to LV-286 (R7 extends 0205's R2; no new number).

## Plan check
QUEUE-C 4 Dec 15:12 (design chat 14:57). No schema change, no dependency change, no frozen area. The W-2 skewed-bar option was refused; v6b-19, v6d-09 `-01` and v6d-19 stay held (no change).

## Change
`SecondCheck.readItems`, right after R2: an item **without characters** (not a check line, not a face or signature) is not held when `OcrLabelBinding.labelOneRowOff` holds, that is all of:
- no word touching the box (with its 0.004 margin) has a digit;
- the model's own label words name the kind (only the kind's label words and field numbers, at least one label word);
- a label of the kind on the page lies one row above or below the box (the gap at most the box's height) and is left-aligned: it starts inside the box's left half (the box with its margin). On all three pages the label "3 DOB" starts 0.006 right of the model's box, so the margin alone would not do; this is how I read "left-aligned within the margin";
- that label passes R2 (`whyNotBesideACover`: a cover beside it, no readable digit on its row);
- (the design chat's added condition) the box's own row has no readable digit outside a cover from the label's left edge to that cover's right edge.

Anything else is held as today. R2's cover test is now one helper (`coverBeside`) used by both.

## Replays (live, `AI=live`, K9, BEFORE_KEEPING through 0201's tool)

| page | 0210 (before) | 0212 run 1 / run 2 |
|---|---|---|
| v6b-04 `736519420825-02` photo ID | DOB `CHARACTERS_UNSURE` / same | **cleared / cleared** |
| v6b-27 `466906496876-03` photo ID | DOB `CHARACTERS_UNSURE` / same | **cleared / cleared** |
| v6b-30 `462404939072-05` photo ID | DOB `CHARACTERS_UNSURE` / same | **cleared / cleared** |

## Proof
**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,Task021*Test,PageReplayTool*' -Dsurefire.failIfNoSpecifiedTests=false`: application 853, infrastructure 13 / 2 skipped, API 330 / 34 skipped, 0 failed. New: `Task0212LabelOneRowOffTest` 7, built from v6b-04's reading (values left out). With R7 switched off for one run, the clear test fails; the five controls are held on both (no cover beside the label; a readable date in the box; no or another label named; a box not left-aligned or two rows off; a readable digit on the box's row; a label failing R2). One control first used a lone "1" in the box: a later rule already drops that item, so it could not show R7. It now uses a readable made-up date (held by the box check after R7), and the "1" is checked on `labelOneRowOff` directly. No test removed or weakened.
**Replays:** `replay-page.sh lv-c-base <pdf> 1 j<run>-<name> <K9>` (PageReplayTool's Maven command).
**Maps:** `01-detection/05-redaction.md` (R7 in the bullet "The final check's own vision items beside covers"), REGISTER LV-286 (0212 line). `python docs/architecture/maps/check-refs.py .`: 0 broken.
**First pre-merge (15:44), failed:** origin/next `94767acb` merged in; backend clean verify with my own throwaway PostgreSQL: BUILD FAILURE, API 1246 / 1 failed / 8 skipped (`AiPagesForAPersonDetectionTest.noAiSetUpWithNamesOnSendsEveryTextPageToAPerson:185 no value is kept ==> expected: <false> but was: <true>`); the other modules green. Not merged (design chat 16:30: no merge on a rerun pass). **Task 0214 traced it:** test isolation only, no product path stores a value. The test's dump wrote random ids and time stamps, and one held "7531" by chance (about 1 run in 100); the saved findings hold no SSN or last four in any field (report 0214). 0214's test fix goes into `next` with this merge.
**Pre-merge:** origin/next `1b78b42d` (had not moved), with 0214 and 0212 merged on it (`210623d9`, one tested tree for both). `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0212m-pg`, removed): BUILD SUCCESS, domain 176, application 862, scan bridge 149, infrastructure 365 / 2 skipped, API 1247 / 8 skipped, 0 failed (`AiPagesForAPersonDetectionTest` included). No frontend or schema change.

No other product's name or behaviour in code.
