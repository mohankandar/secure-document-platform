# Report 0205: C's R1, R2, R4, R6 (from 0201)

Date: 2026-12-04
Branch: `feature/0205-final-check-label-cover-loop`, from `next` `ac98115a`. Built and tested in worktree `lv-c-base`.
Outcome: **done**. R3 (W-2 box 15) and R5 (money amounts) are A's 0204. REGISTER LV-286.

## Plan check
QUEUE-C 4 Dec 09:40. No schema change, no dependency change, no frozen area. Rules and limits as the design chat gave them (09:36).

## Change (the final check's own vision reading, `SecondCheck.readItems`)
- **R1:** the "no readable digit in the box" test of `onACoveredValue` ignores words lying mostly (over half their area) on a full cover of the checked file, and specks under 0.002 of the page in width or height (`OcrLabelBinding.readableDigitIn`). Any other word with a digit still counts.
- **R2:** an item without characters whose box holds only its own kind's label (a field number counts only right before the label word, so "3 DOB", "3DOB", "4d DLN"), with a full cover starting beside it on its row (within 0.05, overlapping at least half the box's height), and no readable digit on that row up to the next label (the next field's name, or its number with its name), is that covered value's label: no hold (`OcrLabelBinding.onlyOwnLabelBesideACover`). Any other word in the box, no cover beside it, or a readable digit on the row: held as today. The box is read as the box check reads it, with its 0.004 margin (`VisionFindings.widened`, now public): on v6d-15 the label's words centre just below the model's box.
- **R4:** a bank-account or card item whose own characters are a sender's mask (3 or more of `* X x • #`, then at most 4 digits), where the page's words in the box (with the margin) hold 4 digits or fewer: no hold, no cover (`SecondCheck.maskedAccountLastFour`). Never for SSN or ITIN (their masked last four stay covered, 0176).
- **R6:** while a looped answer (`READ_IN_PART`) already sends the page to a person, an item without characters whose box holds no valid value of its kind (`CHARACTERS_UNSURE`, `SHAPE_NOT_VALID`, `BOX_WORDS_NOT_KIND`) is not also held as a box. Items with their own characters, a valid value of the kind in the box (covered, `LABEL_NOT_RECOGNISED`, other labels), or the page's words unknown: held as today.

## Replays (live, `AI=live`, K9 as the rounds, BEFORE_KEEPING through 0201's tool)

| page | 0201 (before) | 0205 run 1 / run 2 | left |
|---|---|---|---|
| v6d-15 `584241880308-02` photo ID | held 2 / held 2 | held 1 / held 1 (licence label cleared, R2); with the margin: cleared / cleared | DOB label: its words lie just below the model's box; fixed by reading with the margin, replayed twice after it: **cleared / cleared** |
| v6b-12 `589752746184-02` W-2 | held 2 / held 2 | held 1 / held 1 (SSN row cleared, R1) | box 15 "State ID" licence item: R3, A's 0204 |
| v6b-06 `734688162053-03` photo ID | held 1 / cleared | cleared / cleared | none |
| v6 `464718662643-02` paystub | held 1 / held 1 | cleared / cleared (R4) | none |
| v6 `737719443871-01` ts-purchase p1 | held 3 / cleared | cleared / cleared (no loop in these two answers) | none |

## Proof
**Unit tests:** `cd backend; mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,PageReplayTool*' -Dsurefire.failIfNoSpecifiedTests=false`: application 823, scan bridge 8 / 2 skipped, API 330 / 34 skipped, 0 failed. New: `Task0205FinalCheckTest` (15). Run against `next`'s `SecondCheck`, the 6 rule tests fail and the 8 "still held" controls pass (they are held today); the v6d-15 layout test fails when R2 reads the box without the margin (checked by removing it). Set-up corrections in my own new tests, none weakening: the controls first used page readings older rules already drop (a "Phone" label beside the phone; a clearly read "3DOB"), so they did not show today's hold; they now use the real readings (no label near the phone, "3DOB" read unsurely). Writing them also tightened R2: a field number counts only right before its label word (a "07" in the box is held). No test removed or weakened.
**Replays:** `replay-page.sh lv-c-base <pdf> 1 f<run>-<name> <K9>` (PageReplayTool's Maven command, `AI=live`).
**Maps:** `01-detection/05-redaction.md` (bullet "The final check's own vision items beside covers"), REGISTER LV-286 and counts. `python docs/architecture/maps/check-refs.py .`: 0 broken.
**Pre-merge** (origin/next `a3ba5119` merged in, with A's 0204; REGISTER conflict on the new rows, all three kept): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0205m-pg`, removed): BUILD SUCCESS, domain 176, application 831, scan bridge 149, infrastructure 358 / 2 skipped, API 1246 / 8 skipped, 0 failed. No frontend or schema change.

No other product's name or behaviour in code.
