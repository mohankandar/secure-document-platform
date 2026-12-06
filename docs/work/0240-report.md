# Report 0240: a passport number by its label; the MRZ row's start found (P1)

Date: 2026-12-06
Branch: `feature/0240-passport-typed-by-label`, on B's tip `2a4b433b` (0246 + 0247 with C's 0244 and 0245). Not merged (overnight mandate: nothing into `next` tonight).
Asked by: A's proposal P1 (QUEUE-A 01:44, 03:06, 04:05), approved by the design chat 6 Dec 04:42 (first in A's order).

## What changed
- **Cause 1** (v6e-30's over-redaction), from A's replay:
  - the final check's model reports the passport number as GOVERNMENT_ID with the label "Passport No.";
  - it does not tell a licence from a passport, so with passport numbers off the item was typed a licence (`VisionFindings.type`, the first kind switched on);
  - the page's reading had the number at confidence 0, so it was held `CHARACTERS_UNSURE`, and accepted, the passport number was covered.
- **Fix 1**, `VisionFindings.passportByLabel`, used in `SecondCheck.readItems` after the item's kind is set. The item is a passport number when all hold:
  1. the model's label words name only a passport ("passport" within one letter, with number words: `OcrLabelBinding.namesOnlyAPassport`);
  2. the page's label for the box names only a passport: the words left of it on its row, else the row directly above it, left-aligned (`OcrLabelBinding.passportLabelFor`, `labelAbove`);
  3. the value has a passport's shape: 6 to 9 characters, at most two letters, in front;
  4. no licence word stands on the box's row or the label's row.
  - Passport numbers off: no finding, no hold. On: a passport number. Anything else: a licence, as before (a person decides). Debug trace `vision.passportByLabel`.
- **Cause 2** (v6e-30's `ITEMS_NOT_PLACED`): the model reported MRZ row 2's start as "number + country", leaving out the check digit. OCR reads the row as one word, so those characters were "nowhere". In the replay the final check's first reading had no row 2 at all; only the other reading had it.
- **Fix 2**, `VisionFindings.mrzSecondLineStartOn` and `SecondCheck.nowhereOn`. With passport numbers off, characters that are a reading's MRZ row-2 start (number and country, with or without the check digit) count as found. This applies in the switch to the other reading and in both "nowhere" holds. 0199 (only the number field's digits in the box) then decides, as before.
- **Not settled by this: v6e-05's passport** (correction to A 03:06/03:10). In A's replay, its `ITEMS_NOT_PLACED` item is a later part of row 2, not its start: the model's characters are a prefix of the row's second word. A separate proposal follows.
- **It holds less**: it counts only after B's full round (v6d + v6 + v6e python, 0 leaks, 14 of 14 traps).
- **Test only (design chat 04:42):** `SearchableRedactedPagesTest.theTextLayerHoldsTheOtherWordsButNoRedactedValue` leaves the output's random document `/ID` out of its raw-bytes check. That id can hold one of the values' last four digits by chance (seen once on 6 Dec, report 0247). No product code changed for it.

## Tests (both ways)
- `Task0240PassportTypedByLabelTest` (5, through `SecondCheck.readItems`; v6e-30's places, synthetic values):
  - **Red on the old code (3), green now:**
    - the passport number under "Passport No." (also "Number"/"#", OCR's "Aassport Ao.", a letter in front): no hold;
    - passport numbers on: a passport number, not a licence;
    - the MRZ row-2 start, with and without the check digit, the row only in the other reading: no hold.
  - **Green both ways:**
    - held as a licence: the page's label names a licence; the model's label names a licence, or both kinds, or none; a licence word on the value's row or the label's row; letters after the digits; ten characters;
    - held: another number or country at the MRZ start; passport numbers on;
    - the row read as one word in the one reading: no hold, as before.
- `Task0240PassportLabelTest` (3, the label and row-start helpers on their own): the model label's words; the page label above or left of the box; a licence label, a licence on the page, no label, a label far above, another kind: no passport; the MRZ start with another check digit, the number alone, or not the row's start: not found.

## Commands run
From the scratchpad, at below-normal priority (`lowtest.cmd`, which runs `mvn -o -B -Pdev-build -pl <modules> -am test -Dtest=<filter> -Dsurefire.failIfNoSpecifiedTests=false`):
- New code, `MODS=securedoc-application TESTS=Task0240*`: 8 run, 0 failed.
- Old main code (the three changed files from `2a4b433b`, `Task0240PassportLabelTest` set aside because it calls the new methods), `TESTS=Task0240*`: 5 run, 3 failed (the three red cases); restored afterwards.
- `MODS=securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 176, application 1028, infrastructure 395 (109 DB skipped), API 1266 (171 DB skipped), 0 failed, BUILD SUCCESS (the API module includes the changed `SearchableRedactedPagesTest`).
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-0240`: 7053 references, 0 broken.

**Maps:** `01-detection/05-redaction.md` (the final check); REGISTER **LV-309** (LV-307 and LV-308 left for C).

No other product's name or behaviour in code.
