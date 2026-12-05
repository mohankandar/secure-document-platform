# Report 0193: final-benchmark follow-ups (MRZ lines, kinds off, Review causes, misread SSN)

Date: 2026-12-04
Branch: `feature/0193-benchmark-followups`, with `next` `9c1b8007` (0194) merged in.
Outcome: **DONE**, to merge into `next` after the pre-merge test.

## Plan check (§12.2)
The task came from the design chat (3 Dec 22:45) after the final benchmark (`benchmark-20261204-033228`): Review 37 of 138; as proposed, 7 leaks and 11 over-redactions. Four items:
1. the MRZ box over the passport number;
2. re-score v6 with EIN, ITIN and passport off;
3. the AI Review causes;
4. v6's SSN "not placed by OCR".

Each was traced with 0181 page replays before any fix. The design chat answered B's questions at 23:48:
- account: A;
- A1 and A2: approved;
- B1: approved, B builds it;
- (c): goes to C (0195);
- v6b kinds off: yes.

Target now: 0 leaks and 0 over-redaction, and at most 6 of 138 cases to Review (owner 23:26).

## Changes

**Item 1, vision MRZ line** (`c1b32dc7`)
- The over-redaction was not 0179's date box. The vision model called each MRZ line (or both) a licence, with a box over the whole line, and sent it to a person (`CHARACTERS_UNSURE`). Accepted, that covered the passport number and the line.
- Fix: `VisionFindings.mrzLine` (one word of at least 25 characters, at least 3 fillers, at most 2 other marks). A vision item of any kind except date of birth or passport number whose box holds such a line is dropped (`MRZ_LINE`). The MRZ reader keeps its own date of birth and number.

**Item 2, kinds off**
- v6's expected file (`c1b32dc7`) and now v6b's go through `kinds_off.py`: EIN, ITIN and passport off, 24 values moved to must-not in each, `settings.kinds_off` set.
- Re-scoring v6 as proposed: 6 leaks become 3 (CVV, credit score, SSN).

**Item 4, v6-26 SSN** (`c1b32dc7`)
- OCR read "XXX-XX-1917" as "XXX-XX-LOL7". It is still the labelled last four when the mask is whole and the four are digits or letters OCR reads for digits (`OwnLabelRule.maskedLastFourPlace`).
- A mask with an OCR mark before the digits ("Checking ***\"5205") is still a mask (`OwnLabelRuleReader` `MASK_BEFORE`).

**Account question, answer A**
- The 0194 replay (`b93c-v626`) still read "Checking 5205." without the stars.
- Change: an account needs 5 to 17 digits. Four digits alone are a last four (`OwnLabelRule.shapeOf`: MASKED, dropped).

**Item 3(a): A1, a labelled SSN read one digit off**
- `OwnLabelRule.oneDigitOff` / `ssnOneDigitOff`: under its own SSN label, on a page read with word places, a 3-2-4 SSN with one group one digit long or short is covered as read.
- Never for a 9xx value (an ITIN), a date written 2-2-4, two digits off, another kind's label or no label.
- 0187's held path (`heldForAPerson`) keeps that cover (log `AI_FINDING_COVERED … SSN_ONE_DIGIT_OFF`). All other covers there still go to a person.

**Item 3(a): A2, unsure characters under the value's own label**
- Values read from the page's words (`evaluate`, `evaluateProposal`: the AI's proposals and vision boxes) are judged with `READ_WORDS_UNSURE` = false.
- Under their own label with a valid or strong shape, a word under 0.50 confidence no longer sends them to a person.
- `decide(Evidence)` itself is unchanged. Readers that mark characters unsure for other causes still send them to a person: an MRZ line of the wrong length (0169, 0179 M1), a corrected letter (locked card, routing misread). Applied there, A2 would have overridden those earlier decisions, so it was kept to the case traced.

**Item 3(b): B1, vision agrees with an unlabelled proposal**
- Before merging, `VisionFindings.agreedWithVision` covers a text proposal held only for `LABEL_NOT_RECOGNISED` when a vision item meets all of these:
  - it is of the same kind;
  - its characters are exactly the page's characters at the proposal's place;
  - its own label words give the kind's own label and a valid shape;
  - its box lies across the proposal's, on its row or at most one box height away.
- The cover is at the proposal's place, with the model's label words (log `VISION_AGREES`).

**Item 3(c)** went to C (0195): v6d-18's looping answer and real-10's unknown types.

## Tests changed to the new rules (stated, as the rules require)
- `OwnLabelRuleEvaluateTest.unsureCharacters`: an SSN under "SSN" with word confidence 0.31 was a person (`CHARACTERS_UNSURE`); now covered (A2).
- `Task0187SsnDigitMissingTest`: "71-56-6392" under "SSN" was a person (`SHAPE_NOT_VALID`); now covered (A1). Added: two digits off still goes to a person.
- `OptInPatternDetectorTest$AccountNumber`: "Account no 8812" was an account; now no account (answer A).

## New tests
- `Task0193VisionMrzLineTest`: MRZ lines as OCR read them; a licence on its own labelled row is unchanged.
- `Task0193MaskedLastFourMisreadTest` (4).
- `Task0193MaskedAccountMarkTest` (2).
- `Task0193OneDigitOffTest` (4): A1 and its limits; A2 and its limits; four-digit and five-digit accounts.
- `Task0193VisionAgreesTest` (2): the v6-06 places; different characters, a label of something else, another kind, two rows away, or another reason are not settled.

## Commands and results
- `mvn -B -o -Pdev-build install -pl securedoc-application,securedoc-infrastructure`:
  - application: 749 tests, 0 failed;
  - infrastructure: 355 tests, 0 failed, 107 skipped (no database).
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `1c199129` (0193 + origin/next `70e1a36c`, with 0194 and 0195): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 758, scan bridge 149, infrastructure 355 / 2 skipped, API 1242 / 8 skipped, 0 failed (`lv-b-0193m-pg` removed). check-refs: 0 broken. No frontend or schema change.

## Replays (live AI, the set's kinds: SSN, DOB, card, score, CVV, PIN, routing, account, licence)

| Page | Before | After |
|---|---|---|
| v6d-08, v6d-14 passports | benchmark: vision licence on the MRZ to a person | `b93a-*`: dropped `MRZ_LINE`; only the two DOB covers |
| v6-26 paystub | `b93-v626`: masked SSN left readable; account covered | `a93-v626`: SSN covered; no account, nothing to a person |
| v6-26 W-2 | `b93-v626w2`: SSN `SHAPE_NOT_VALID` | `a93-v626w2`: covered |
| v6b-12 W-2 | `b93-v6b12`: SSN "777-867-0933" `SHAPE_NOT_VALID` | `a93b-v6b12`: covered, box on the printed SSN (checked in `boxes.png`) |
| real-24 | `b93-real24`: SSN "37-25-7226" `SHAPE_NOT_VALID` | `a93b-real24`: covered |
| v6d-06 | `b93-v6d06`: SSN `CHARACTERS_UNSURE` | `a93-v6d06`: 2 SSN + 2 DOB covered, nothing to a person |
| v6-06 | `b93-v606`: DOB `LABEL_NOT_RECOGNISED` | `a93-v606`: covered (`VISION_AGREES`) |

Bundles are in `C:\dev\lexavault\lv-b-0183\.run\debug\`. The model's answers vary from run to run. The benchmark (B, after 0193, 0194 and 0195 are in `next`) is the proof for the 6-of-138 target and 0/0.

Maps: `01-detection/01-rules.md` (A1, A2, account, MRZ mask, misread last four); `01-detection/04-ocr-vision.md` (MRZ line, B1). REGISTER: LV-277 (C's 0195 took LV-276).

No other product's name or behaviour in code.

## Follow-up: v6 and v6b rounds (`fix/0193-v6-kinds-on`, 4 Dec)
The shared benchmark stopped v6 and v6b at the start: `owner-run.mjs` still switched EIN, ITIN and passport on for them, which their expected files (item 2) need off. Item 2 had been checked only by re-scoring v6 offline. Fix: v6 and v6b `kindsOn` as v6c and v6d (`test-tools/owner-run/owner-run.mjs`, the `SETS` table). Test tooling only.
- `node --check test-tools/owner-run/owner-run.mjs`: ok. `node --test` matching 5, measures 9, review-cost 5: 0 failed.
- The benchmark's v6 (`20261204-075340`) and v6b (`20261204-081901`) rounds ran with it.

No other product's name or behaviour in code.
