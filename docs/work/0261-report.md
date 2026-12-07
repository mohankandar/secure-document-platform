# Report 0261: the tail of a passport's MRZ row is no value with passport numbers off (P11)

Date: 2026-12-06
Branch: `feature/0261-mrz-row-tail`, from `test/r10-evening` `57056166`. Not merged (the owner merges).
Asked by: B's evening round (16:40: v6e-05 held by the final check); A's proposal P11 (17:20); **approved by the design chat 6 Dec 18:09** ("P11 yes", with the still-held cases).

## Cause
- **The page:** v6e-05's passport page. Passport numbers are off for this entity, so a licence stands in for any ID item.
- **The item:** the final check's model reports the part of the second machine-readable row after the date of birth as an ID: the date's check digit, the sex, the expiry date and its check digit.
- **Why it is held:**
  - 0255 finds those characters on the platform reading, where that part of the row is one long word.
  - That word's centre lies outside the model's box, so the box holds no words.
  - The licence standing in for the ID is then held `CHARACTERS_UNSURE`.
- **Replay** (A's slot, `57056166`): the hold reproduces before keeping.

## What changed
- With passport numbers off, a GOVERNMENT_ID item whose characters are **exactly** that tail is no value, and it is not held. The tail is: a digit, then M, F, X or <, then six digits, then an optional check digit. The characters must also start one word of the passport's second row (0255's test).
- Code: `VisionFindings.mrzSecondRowTail`, used in `SecondCheck.readItems` right after the item's kind is set. Debug trace: `vision.mrzRowTail`.
- **Unchanged (decided as before):**
  - the date of birth on that row (it is not in the tail; it is checked as a date of birth);
  - any other characters;
  - passport numbers on;
  - no passport first row.
- **Holds less**, so it counts only after a full round.

## Tests (both ways)
`Task0261MrzRowTailTest` (application, 2; places as in the replay, synthetic values):

| Test | On the old code | Now |
|---|---|---|
| the v6e-05 layout gives no hold (also sex F with no check digit) | **red**: held as a licence, `CHARACTERS_UNSURE` | green |
| no sex letter, too short, or no first row: still held | green | green |

## Commands run
- From the scratchpad, below-normal priority (`lowtest.cmd`):
  - `MODS=securedoc-application TESTS=Task0261*,Task0255*`: 4 run, 0 failed.
  - Old main code (`SecondCheck`, `VisionFindings` stashed), `TESTS=Task0261*`: 2 run, **1 failed** (the red case); restored afterwards.
- From the scratchpad (`lowtest.cmd`), `MODS=securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-api TESTS=*`: domain 193, application 1077, infrastructure 395 (109 DB skipped), API 1281 (171 DB skipped), 0 failed, BUILD SUCCESS.
- `python -I docs/architecture/maps/check-refs.py C:/dev/lexavault/lv-a-r10e`: 7100 references, 0 broken.
- **Still to do:** a replay of the passport document on the GPU (A's slot, after this commit); its result goes to QUEUE-A.

**Maps:** `01-detection/05-redaction.md`; REGISTER **LV-319**.

No other product's name or behaviour in code.
