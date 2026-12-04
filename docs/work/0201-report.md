# Report 0201: replay the final check at BEFORE_KEEPING

Date: 2026-12-04
Branch: `feature/0201-replay-before-keeping`, from `next` `78786b3b`. Built and tested in worktree `lv-c-base`.
Outcome: **done** for items 1 to 3 (test tool only, no product change); item 4: the tool is merged through the slot, the findings and proposed rules are posted as a QUESTION (design chat, QUEUE-C) before any product code.

## Plan check
QUEUE-C 4 Dec 08:55. Test tool only: no product code, no schema change, no dependency change, no frozen area.

## Why
In the rounds nearly every final check runs at **BEFORE_KEEPING** (`DocumentRedactionService.finalCheckAsksForAPerson`, on the finished file, after a person's decisions). `PageReplayTool` ran only **BEFORE_REVIEW** (the trial file). Replays of the round's holds at BEFORE_REVIEW cleared 12 of 12 (QUEUE-C 08:30), so they could not show why the rounds held.

## Change (test tool only)
- `PageReplayTool`, after the BEFORE_REVIEW check: a person accepts what was proposed (`acceptAsProposed`: each waiting finding with a box confirmed, the rest and page checks looked at and dismissed), then the product's own `DocumentRedactionService` keeps the file with the final check (`withFinalCheck`) and the test-licence mark as the app (`REPLAY_MARKED`, default on). Same targets (confirmed findings, kept last four), same reading, same check. What still waits afterwards is what the check held.
- Recorded in the trace: `keeping` (counts) and `finalCheck.keeping.result` {kept, held, kinds}; `kept.pdf` in the bundle; printed `REPLAY_KEEPING kept= held=`. `REPLAY_KEEPING=off` skips the step.
- Maps: `01-detection/DETECTION-MAP.md` (replay bullet "Before keeping (0201)"), `14-build-ci-tools.md` (the tool's line).

## Replays (live, `AI=live`, kinds K9 as the rounds; `next` `78786b3b` + the tool)

| pattern | page | BEFORE_KEEPING, run 1 / run 2 | why it holds |
|---|---|---|---|
| photo-ID date of birth (7x in rounds) | v6d-15 `584241880308-02` | held 2 / held 2 (a first tool trial run cleared) | the model's DOB and licence items have **no characters**; their boxes sit on the labels "3 DOB" and "4d DLN" (left about 0.35); one cover holds both values to the right (about 0.43 to 0.56). The labels' field numbers ("3", "4d") are digits, and the boxes do not hold the cover, so "on a covered value" fails: `CHARACTERS_UNSURE` |
| W-2 licence on the state-ID row (3x) | v6d-12 `588153371585-02` | held 1 / held 1 | the model's licence item, characters "TX" + 8 digits, label "15 State ID": the **employer's state ID number**, not a licence. `CHARACTERS_UNSURE`. Accepted as proposed it covers the employer's number: **over-redaction** |
| W-2 SSN row (2x) | v6b-12 `589752746184-02` | held 2 / held 2 | the SSN is fully covered. On the finished page OCR reads the black bar as a garbled word with digits (confidence 0.0) and a 1-pixel speck "9." (width 0.001, confidence 0.0). These false digits make "no readable digit" fail |
| page check (5x) | v6d-09 `733367657253-02` | held 1 / held 1 | the answer marched (looped): one page check, by design (0196) |
| SHAPE_NOT_VALID (2x) | v6b-06 `734688162053-03` photo ID | held 1 / cleared | as the photo-ID DOB row (label box, value covered); run to run |
| STRONG_SHAPE_NO_LABEL (1x) | v6b-26 `465109821653-05` bank statement | held 1 / held 1 | OCR rules: the row "ACH DEBIT UTILITY 380.93 7,480.66" read as an SSN shape (two money amounts joined) |
| paystub masked account | v6 `464718662643-02` | held 1 / held 1 (also at BEFORE_REVIEW) | the model's account item, characters five mask signs + 4 digits, label "Direct deposit: Checking"; the page shows only the 4 digits: `SHAPE_NOT_VALID`. Accepted as proposed it covers the last four: **over-redaction** |
| phone under a card box (B 09:01) | v6 `737719443871-01` p1 | held 3 / cleared | run 1: the answer **looped** (`READ_IN_PART`): card-number items with no characters marching down one column (0.256, 0.273, 0.296, ...). One page check, as designed, **plus** two card boxes held `CHARACTERS_UNSURE` (one on the phone row, one on blank space). Accepted as proposed, the box on the phone row covers the phone: **over-redaction**. Run 2: clean answer, nothing held |

At BEFORE_KEEPING the replays reproduce the rounds' holds (14 of 16 held; v6b-06 and v6-06 cleared once each, run to run); at BEFORE_REVIEW the same pages cleared.

## Proposed rules (QUESTION to the design chat; no product code yet)
Each keeps the final check the last net: a readable value of the kind is still held.
- **R1** (W-2 SSN row): in the "no readable digit in the box" test, ignore words lying mostly inside a not-kept cover of the checked file, and specks (width or height under about 0.002 of the page).
- **R2** (photo-ID label boxes): an item with **no characters** whose box holds only label words (its own kind's label and a field number like "3" or "4d"), with a not-kept cover starting right beside it on the same row, is the covered value's label: no hold. Any other digit in the box: held.
- **R3** (W-2 box 15): on a page naming itself Form W-2, "State ID" / "Employer's state ID number" is the employer's number, not a licence: a rule-out label (A's 0194 mechanism). Removes the over-redaction both in detection and in the final check.
- **R4** (masked account): the model's characters are a masked number (3 or more mask signs, then 4 or fewer digits) and the page's words in the box hold 4 or fewer digits: the visible last four, no hold and no cover.
- **R5** (OCR rules): money amounts (a 2-digit decimal part, or a thousands comma) are not joined into an SSN shape.
- **R6** (looping answer, v6-06): when the answer looped, the page check already sends the whole page to a person; the looped items **without characters** are not held as boxes (no proposed cover). An item with its own characters, or with a readable value of its kind in its box, is still held as today. Page checks themselves: no rule (by design).

## Proof
**Build and tests:** `cd backend; mvn -o -q -B -Pdev-build -pl securedoc-api -am test -Dtest='PageReplayTool*' -Dsurefire.failIfNoSpecifiedTests=false`: `PageReplayToolKeepingTest` 1 (new), `PageReplayToolSettingsTest` 2, `PageReplayTool` 1 skipped (runs only with a PDF named); 0 failed. No test removed or weakened.
**Replays:** `replay-page.sh lv-c-base <pdf> <page> k<run>-<name> <K9>` (PageReplayTool's Maven command, `AI=live`), twice per page.
**Maps:** `python docs/architecture/maps/check-refs.py .`: 0 broken.
**Pre-merge** (origin/next `23418943` merged in): `cd backend; mvn -o -B -Pdev-build clean verify` with my own throwaway PostgreSQL (`lv-c-0201m-pg`, removed): BUILD SUCCESS, domain 176, application 808, scan bridge 149, infrastructure 355 / 2 skipped, API 1246 / 8 skipped, 0 failed. No frontend or schema change.

No other product's name or behaviour in code.
