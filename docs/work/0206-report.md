# Report 0206: the MRZ number field as a place on the row

Date: 2026-12-04
Branch: `feature/0206-mrz-field-positional`, from `next` `93de3ec7`.
Outcome: **DONE**, to merge into `next` after the pre-merge test.

## Plan check (§12.2)
Task 0206 comes from the design chat (4 Dec 12:50), which approved option (a) of B's 12:31 question.
- Make `VisionFindings.onlyAPassportNumberField` positional. The number field is an x-range: from the second row's left edge, 10 places on (one place = a TD3 row / 44).
- Find the row's start on one reading at a time, OCR words or text-layer characters, never mixed. Join a reading's words only where they do not overlap.
- Any digit of any reading whose centre is in the box and outside the field is still held.
- Tests both ways, including the BEFORE_KEEPING double reading. Replays of v6d-08, v6d-14 and v6-24 at both moments, twice each.

## Cause (traced offline, QUEUE-B 12:31)
Shared benchmark on `next` `93de3ec7`, v6d `20261204-155620`. As proposed, v6d-08's passport number (passport numbers off) was covered by a final-check vision item: `GOVERNMENT_ID`, read as a licence, `CHARACTERS_UNSURE`. It was held at BEFORE_KEEPING only.
- Before the finished file is kept, the final check's page words include its hidden text layer (`HiddenNativeText.with`): one word per character, added as lines of their own, on top of the OCR words.
- 0199's rule joined a row's words left to right across both readings. The second row no longer started as "9 places, a check digit, a country", and the layer's digits had no field place. So the box was held.
- 0199's replays ran only BEFORE_REVIEW (they predate 0201's BEFORE_KEEPING replay), so they could not show this.
- Reproduced in recorded mode (no AI): the earlier v6d-08 bundle with the benchmark's item swapped in, three versions of the item's text. BEFORE_REVIEW held 0, BEFORE_KEEPING held 1 (`lv-b\.run\debug\o12-v6d08-{a,b,c}`).

## Change
`VisionFindings.onlyAPassportNumberField`, with `readingRows` and `MrzRow` (`backend/securedoc-application/.../detection/service/VisionFindings.java`):
- **A reading** is one line of the page's text. The OCR's lines and the layer's lines are separate, so readings never mix.
- **Rows:** within a reading, words go into rows on the page, left to right. A word over more than half of one already taken is left out: the same characters read again.
- **First and second rows:** as in 0199. The first row starts with "P", a filler or type letter, and a country. The second row starts with nine places, a check digit, and a country or the row's end, at the same left edge, below the first.
  - "Below" now means within three of the larger of the row height and one place, because a layer's characters are lower than OCR's words.
- **One place** is the widest machine-readable row read / 44. A second-row word's characters stand at the word's left edge plus their places, not at its own width's share: an OCR word stretched over the covered date of birth (v6d-08 before review: "9USAMEEEEF", 0.49 wide) would otherwise move its check digit past the field.
- **A digit counts as the field** only as a word of such a second row, within its first ten places. Any other digit of any reading in the box is held. As before, a box with no field digit, the page's words unknown, or no such rows: held.

`SecondCheck.readItems` is unchanged (it calls the rule at `SecondCheck.java:427`).

## Tests
New `Task0206MrzFieldPositionalTest` (4). Word places come from the v6d-08 replay at BEFORE_KEEPING; the confidences are the replay's; the values are made up.
- The double reading (OCR + layer): no hold for the benchmark's box or the decided box; held with passport numbers on (control, `CHARACTERS_UNSURE` as in the benchmark).
- Each reading alone: OCR only, with the second row stretched over the cover; the layer alone.
- A readable date-of-birth digit past the field, in either reading: held.
- A number on a line of its own over the field, a second row without a check digit, no first row: held.

Red and green: on the 0199 rule, the double-reading test and the layer-alone test fail (checked by restoring the old file); both pass now. The two fail-closed tests pass on both. `Task0199PassportFieldTest` (6) is unchanged and passes.

## Replays
- **Recorded, no AI** (the benchmark's item in the v6d-08 bundle, three item texts): BEFORE_KEEPING held 1 → **0** each, file kept, both date-of-birth covers redacted (`lv-b\.run\debug\b06-v6d08-{a,b,c}`).
- **Live, twice each**, kinds as the benchmark (SSN, DOB, card, score, CVV, PIN, routing, account, licence; passport, EIN and ITIN off), `lv-b-0206\.run\debug\b06L{1,2}-*`:

| Page | BEFORE_REVIEW held | BEFORE_KEEPING held | The final check's item on the number field (left + width) |
|---|---|---|---|
| v6d-08 `737737097174-02` | 0, 0 | 0, 0 | 0.114+0.223 / 0.110+0.237 (run 1), 0.114+0.223 / 0.112+0.239 (run 2) |
| v6d-14 `587351848656-05` | 0, 0 | 0, 0 | 0.114+0.203 / 0.112+0.200 |
| v6-24 `460903354907-03` | 0, 0 | 0, 0 | 0.113+0.199 / 0.112+0.208 |

Each run read the number field at both moments, so the rule was exercised. In every run the file was kept and both date-of-birth covers redacted.

## Commands and results
- `mvn -B -o -Pdev-build install -pl securedoc-domain,securedoc-application`: BUILD SUCCESS, domain 176, application 835, 0 failed.
- `-Dtest='Task0206*,Task0199*,Task0197*,Task0205*,Task0193*'`: 49, 0 failed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Pre-merge on `70475393` (based on origin/next `93de3ec7`, which had not moved): backend clean verify with my own throwaway PostgreSQL, BUILD SUCCESS: domain 176, application 835, scan bridge 149, infrastructure 358 / 2 skipped, API 1246 / 8 skipped, 0 failed (`lv-b-0206m-pg` removed). No frontend or schema change.

Maps: `01-detection/05-redaction.md` (final check: 0206, `VisionFindings.java:789`, `:858`; `SecondCheck.java:427`). REGISTER: **LV-287** (new, FIXED by 0206); the counts table gets +1 medium FIXED.

No other product's name or behaviour in code.
