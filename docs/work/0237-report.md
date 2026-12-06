# Report 0237: voided cheques' MICR line read by the reading service

Date: 2026-12-06
Branch: `feature/0237-cheque-lines`, stacked on `feature/0236-review-causes` (`0449a8d4`, on `ad824512`; first built on 0235 `bb2dfac5`). Worktree `lv-c-base`. Not merged (owner 23:17: nothing into `next` tonight).
Source: A's Review list, cause 3 (QUEUE-C 2026-12-05 23:52; design chat 23:20 overnight mandate). Branch name and number are C's; the design chat may renumber.

## Cause (no values)
Round `20261206-022230` (`next` `27dd2e7d`, docTR reading): on three cases a voided cheque's routing and account numbers went to a person. The vision model was not the cause: the reading service's text of the MICR line was.
- **v6e-26:** docTR gave the left bar of the line as a tiny "I" word lying over the transit symbol's ":" marks. The row rebuild (`TesseractOcrAdapter.rowGap`, task 0168) took any overlap across the page as "two rows of one column" and split the line. The check-line rule found the routing number on its row, and the account number was on another row with nothing to name it. Find covered the routing number only; the final check held both (`CHARACTERS_UNSURE`, vision).
- **v6d-28, v6e-12:** docTR read the closing transit symbol's bar as a "1" joined to the routing number: ten digits, so no 9-digit routing number, and no account after it. The vision items for both numbers went to a person (`CHARACTERS_UNSURE`, `LABEL_NOT_RECOGNISED`).

## Change
- `TesseractOcrAdapter.rowGap`: a small mark (a word under half the height of the tallest word of the row and the piece together, and no wider than it) makes no overlap and is no end to measure from (`Piece.body`). A row or piece of marks only counts every word, as before. Applies to both readers (the rows are built the same way for Tesseract and the reading service).
- `OptInPatternDetector.detectCheckLine`: ten digits whose first nine pass the ABA check digit, with the tenth a "1" right before a MICR symbol, are the routing number and the bar, **covered together** (the whole token).
- Both cover more; neither holds or covers less.

## Tests
- New: `CheckLineRow0237Test` (4): the bar inside the account's piece, the bar a piece of its own (both **red on 0235's code**, green now); two rows of one column that overlap stay two rows, and a mark on another row pulls nothing up (green both ways).
- `Task0178MicrLineTest` +3 methods (5 cases): a transit bar read as a trailing "1" (2 cases, **red on 0235's code**); ten digits otherwise (last digit not "1", no symbol after it, first nine not valid: no routing number; green both ways); the joined v6e-26 line finds routing and account (green both ways; it guards the rule's side of the fix).
- Red runs: the fixed main file swapped for 0235's (`git show HEAD:<file>`), the test run, the fix copied back (no stash).
- `mvn -o -B -Pdev-build test -pl securedoc-infrastructure -am` (below-normal priority): domain 176, application 955, infrastructure 380 (107 skipped: database tests without a Postgres), 0 failed.
- `mvn -o -B -Pdev-build test -pl securedoc-api -am`: API 1263 (168 skipped: database tests without a Postgres), 0 failed.
- **Stacked on 0236** (`0449a8d4`, = `ad824512` + docs), the same full run: domain 176, application 958, infrastructure 384 (107 skipped), API 1263 (168 skipped), 0 failed.
- Replays (`PageReplayTool`, `REPLAY_AI=off`, `REPLAY_READING=python`, one page each; CPU, no GPU):

| Cheque | Before (0235) | After |
|---|---|---|
| v6e-26 | routing covered; account found by nobody | routing + account covered in Find; final check holds 0 |
| v6d-28 | nothing found in Find; final check holds both (LEFT_READABLE) | routing + account covered in Find; holds 0 |
| v6e-12 | nothing found in Find; final check holds both | routing + account covered in Find; holds 0 |

- Not run yet: the sets with the AI on (needs the slot; B's round). The vision items on these cheques should now meet the MICR findings, which win their place (task 0178), but that is **not shown** until a round runs with the vision model.

## Part 2: A's Review cause 7, label data (no values)
- **v6e-20 (photo ID):** the licence number's caption is "4d LIC NO". "LIC" was no licence label: task 0047 keeps "Lic. No." / "License #" alone out (a real-estate licence must not be covered). Now "4d LIC" (and glued "4dLIC") names the licence: "4d" is the card's own field code for the licence number. "Lic. No." alone and "4a LIC NO" stay no licence label.
- **v6e-09 (card authorisation):** the CVV's caption, in the row above it, is "Card Verification Value"; the CVV labels had "card verification code" but not "value". Added. "Verification Value" with no card word stays no label.
- `KindLabels` only (label data). Both cover more.
- Tests: `LicNoFieldCode0237Test` (6): 3 red without the change (two for "4d LIC", one for the CVV), 3 guards green both ways.
- Full module run with part 2: domain 176, application 964, infrastructure 384 (107 skipped), API 1263 (168 skipped), 0 failed.
- Not done: v6e-09's card number (`UNREADABLE_AFTER_LABEL` + `OTHER_LABEL_CLAIMS`, a sloped table scan) is a different cause and is not touched. Neither case is replayed yet: Find read them with docTR, and C sends no replays to the docTR service until B's round is done.

**Maps:** `01-detection/04-ocr-vision.md` (rows: 0237), `01-detection/01-rules.md` (check line and label phrases: 0237). No REGISTER row (A's 0236 is adding LV numbers tonight; one can be added at merge). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
