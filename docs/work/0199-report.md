# Report 0199: vision cover rows, MRZ place scoring, passport number field in the final check

Date: 2026-12-04
Branch: `feature/0199-cover-rows`, from `next` `e45a8f1b`, with C's `feature/0197-final-check-holds` (`8ad6b05b`) merged in.
Outcome: **DONE**, to merge into `next` after 0197 and the pre-merge test.

## Plan check (§12.2)
The task came from the design chat (4 Dec 04:24), after B's shared benchmark (`benchmark-20261204-084411`) and C's 0197 replays (LV-280). Three parts:
1. A vision cover's vertical widening never reaches into a word on another row that holds a digit and is not the model's own characters. The model's own rows are always kept.
2. The scorer judges must-not values on a passport's machine-readable line (MRZ) by their place (tooling).
3. In the final check, with passport numbers off, digits in the box that are the MRZ's passport-number field are a passport number (off), not a licence: no hold. Any other readable digits are still held.

Coordinated with A's 0198 (both change `VisionFindings`): 0198 grows a covered box to the digit words centred in it, while 0199 cuts only words centred outside the model's box that are not the model's characters. Whichever lands second merges the other in.

## Changes

**Part 1, the cover's rows** (`836e81ac`)
- `VisionFindings.widenedOffOtherRows`, used in `VisionFindings.of` before 0194's `placedOnOwnCharacters`.
- The 0.4% margin above and below the model's box stops at the nearest word with a digit on another row (its centre outside the model's box).
- It never stops inside the model's own box, and never at a word whose characters are part of the model's own characters.
- Cause on v6b-29 W-2 `466573005526-03`: OCR read the SSN only as "aa", and 0184's lift covered the model's SSN at the widened box. Its bottom (0.196) reached the EIN on the next row (top 0.1916; EIN off, a must-not).

**Part 2, the scorer** (`836e81ac`, tooling)
- `review-cost.mjs`:
  - `placeInWord`: a value's place is its own share of the one OCR word that holds it (the MRZ line is fixed-width type).
  - `coveredAt`: a redacted finding lies over at least half of the place.
- `owner-run.mjs` `scoreV6Page`: an MRZ-line must-not value is judged by place when it has one, and attributed by that place.
- Checked offline on the benchmark's v6b round (`20261204-081901`, as proposed). The 3 passports' MRZ number **is** covered by place. The cover is the final check's licence box `[0.11,0.47,0.202,0.017]` (accepted as proposed), not the DOB cover. So my 03:46 note ("a scoring artifact") was wrong: it is a real over-redaction as proposed, and part 3 removes its cause. The new scoring counts it correctly either way.

**Part 3, the final check** (`b8098275`)
- `VisionFindings.onlyAPassportNumberField(page, box)`: true only when every readable digit in the box (each character placed by its share of its word, centre in the box) is among the first ten places (number and check digit) of a word that:
  - starts an MRZ second row (`^[A-Z0-9<«]{9}\d` and then a country, or the word's end);
  - stands under a first-row word: starts with "P", is an MRZ line, has the same left edge within two places, and is at most three row heights above.
- `SecondCheck.readItems`: an item of a kind other than date of birth or passport number, with passport numbers off for the entity, is skipped when that holds.
- Any other digit in the box, no first row above, or the page's words unknown: held as before.

## Tests
- New `Task0199CoverRowsTest` (4), from v6b-29's word places: the bottom stays at the model's box (was 0.196); `VisionFindings.of` still covers the SSN, inside the model's rows; the model's own characters on the next row are not cut; a page without digit words, or with no words, keeps the margin.
- New `Task0199PassportFieldTest` (5), from v6d-14's word places:
  - the benchmark's box: no hold with passport off;
  - the same box with passport on: held (the state before the rule);
  - the whole row boxed (expiry digits too): not excused;
  - a readable date of birth in the row: not excused;
  - no first row above, a licence-like number beside, or no words: not excused.
- `review-cost.test.mjs`: new test "an MRZ line value is placed on its own part of the line and judged covered by place".
- No existing test changed.

## Commands and results
- `mvn -B -o -Pdev-build install -pl securedoc-domain,securedoc-application`: BUILD SUCCESS, application 783 tests, 0 failed.
- `node --test test-tools/owner-run/{matching,measures,review-cost}.test.mjs` (each file): 5, 9, 6 passed, 0 failed. `node --check test-tools/owner-run/owner-run.mjs`: ok.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `8594b835` (0199 + origin/next `267aae58`, with 0197): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 783, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed (`lv-b-0199m-pg` removed). check-refs: 0 broken. No frontend or schema change.

## Replays (live AI; kinds as the rounds: SSN, DOB, card, score, CVV, PIN, routing, account, licence; passport, EIN and ITIN off)

| Page | Before | After (this branch) |
|---|---|---|
| v6b-29 W-2 `466573005526-03` | `n93-v6b29w2` (`next` `d4b8b509`): SSN covered at `[0.096,0.163,0.508,0.033]`, bottom 0.196 over the EIN's top | `a99-v6b29w2`: same model answer; covered at `[0.096,0.163,0.508,0.029]`, bottom 0.192 (the model's own box bottom; the EIN starts at 0.1916, a 0.0004 overlap that the model's own box holds) |
| v6d-14 passport `587351848656-05` | benchmark v6d `20261204-064105`: final check held a licence on row 2's start, `CHARACTERS_UNSURE` | `a99-v6d14`: the model's item "number + check digit + USA", box `[0.114,0.468,0.203,0.02]`: **held 0**; only the two DOB covers |
| v6d-24 passport `464715447455-03` | as v6d-14 | `a99-v6d24`: same, **held 0** |

Bundles are in `C:\dev\lexavault\lv-b-0183\.run\debug\`. The model's answers vary between runs. The proof is the shared benchmark, which B re-runs after 0197, 0198, 0199 and 0200 are in `next`.

Maps: `01-detection/04-ocr-vision.md` (box widened, 0199), `01-detection/05-redaction.md` (final check, 0199). `test-tools/owner-run/README.md` (MRZ place scoring). REGISTER: LV-281 (new); LV-280 (2) marked fixed by 0199.

No other product's name or behaviour in code.

## Follow-up after the shared benchmark (`fix/0199-mrz-place`, 4 Dec)
The shared benchmark on `next` `643c210a` (`benchmark-20261204-131301`) still showed a passport's MRZ number covered as proposed on v6d-08 and v6-24 (the final check's licence hold, accepted), while v6d-14, v6d-24 and all three v6b passports were no longer held. Two faults of mine:

1. **The final-check rule read each MRZ row as one OCR word.** On the finished page OCR splits the rows: v6-24 (replay `b11-v624pp`) read the first row only as "P<USAEASTMAN<<IMANI" (under 25 characters, so not an MRZ line) and the second as "508286797" "0USAMMEE" "F3408308<<…". The box held only number-field digits (the covered date of birth reads as letters), but the rule did not see the rows.
   - Fix (`VisionFindings.onlyAPassportNumberField`): a row is its words from the first row's left edge, joined left to right, and a character's place in the row counts across them. The first row needs "P", a filler or type letter, and a country at its start. The second row needs the same start as before. Any other digit in the box is still held.
   - Test `Task0199PassportFieldTest.rowsOcrReadAsSeveralWordsCountAcrossThem`: the v6-24 split rows give no hold. Still held: a date-of-birth digit read in the box after the split, and a first row that is no passport's ("I<").
2. **The scorer dropped the MRZ fillers when placing a value** (`placeInWord`), so each place was measured over 28 characters, not 44, and the number's place came out 0.214 wide instead of 0.141. That reached the date of birth's cover, which the report then named. The verdicts did not change (re-scored offline, all three v6 sets), only the attribution.
   - Fix: every place of the word counts, fillers too. The new test in `review-cost.test.mjs` fails on the old code (checked) and passes now.

Results:
- `mvn -B -o -Pdev-build install -pl securedoc-domain,securedoc-application`: application 800 tests, 0 failed.
- Tool tests: matching 5, measures 9, review-cost 6, 0 failed. `node --check` ok. check-refs 0 broken.
- Replays (live, passport off): v6-24 `a11-v624pp` held 0 (benchmark: held as a licence); v6d-08 `a11-v6d08` held 0 (box `[0.114,0.468,0.223,0.02]`); v6d-14 `a11-v6d14` held 0, as before.

Benchmark notes, recorded here:
- The phone over-redactions (v6d-06 before review, v6 as proposed) are a scoring artifact. The phone is uncovered on the delivered page, but the test stamp crosses it, so OCR reads "(663)" and vision skips it.
- The W-2 "state employer id" and the paystub masked account under final-check boxes are C's area (the v6d final-check replays).

No other product's name or behaviour in code.
- Pre-merge on `d7d8ad3b` (its base is origin/next `643c210a`, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 800, scan bridge 149, infrastructure 355 / 2 skipped, API 1245 / 8 skipped, 0 failed (`lv-b-0199f-pg` removed). No frontend or schema change.
