# D-039: a sideways line with a long number no finder recognised goes to a person

## Why
A leak in M1 rerun 2, judged by eye: on a disclosure page a card number noted up the left margin, read bottom to top, was readable in the delivered page. The card in the body was covered.

**Cause (trace facts, shapes only; no page image opened):**
- Rerun 1 had the same miss, so it is not a regression. The 19 → 18 count change on that contract came from the final check's vision answer on another file (model variance).
- The turned read did happen. Its tall word boxes at the left edge held "card", three 4-digit groups, "auth" and 6 digits. The fourth group came back damaged (two digits, a letter, a dash), so the line never held 16 digits in a row and no finder saw a card.
- PoC on my own made-up pages through my own reading service: at 10 pt the turned card reads whole; at 8 pt or in grey the groups come back damaged or run together.

## Rule (switch `securedoc.detection.turned-digits-to-person.enabled`, default off)
The design chat chose (a), the net, at 11:44, with the item I proposed.

**Finding a sideways line (`TurnedDigitLines`):**
- Words whose boxes are taller than wide (in page points) are turned text.
- A line starts at a turned word of three or more letters, and grows with turned words that overlap it across.
- A turned word more than 0.04 of the page below the line's end starts a new line, so two short notes in one margin are never added up.

**What counts:**
- Tall words of any length, within 0.02 of the page past the line's ends.
- Upright words only just past the ends (a damaged group read flat). An upright table beside a sideways header is not counted.
- Digits are counted one by one. A found value takes a digit:
  - when its text holds the digit's offset; or
  - when its box holds the digit's slice of the word (for a turned word, both reading directions).
- So a found date that touches a damaged card group takes only its own digits.

**When a line is answered:**
- A line with 12 or more digits left goes to a person as one item:
  - kind `CUSTOM`;
  - a box over the whole line;
  - placement OCR / CHECK / READER_WORDS;
  - reason `TURNED_DIGITS_UNREAD`, which the Case File shows as "Sideways line with a long number not recognised; check it.";
  - detector `turned-digits-check`.
- It covers nothing by itself; the reason sends it to a person.
- Twelve digits are more than any short code beside a value (an approval code, a date), and fewer than a card number.

**Order (C's note 1):**
- The net runs in Find, after extraction. The sideways-text trial and the reader's whole-page turn both happen in extraction, so they come first.
- The OCR sets a page upright when Tesseract's orientation answer is sure. A page it could not set upright gives every word tall, and its long numbers are then answered. That fails safe.

**Where:** after the ink net, at the end of the text findings.
- It runs before the vision step. A card the vision step covers later still keeps its item: an extra hold, never a leak.
- The gate counts how often this happens.

## Tests
`TurnedDigitLinesTest`, 12, on made-up lines (the reader's words as it gives them):
- a turned card with one damaged group is answered (19 digits);
- with the card found, its 6-digit approval code is left and not answered;
- a turned form number is not answered;
- 22 digits across upright lines are not a turned line;
- a found box over the whole line takes it;
- two turned 8-digit codes far apart in one margin are not added up (C's should);
- an upright column of numbers beside a sideways header is not counted (C's should);
- a found date touching a damaged group takes only its own digits: 13 left, where taking the whole word would leave 10 (C's note 2);
- an upright piece just past the line's end counts;
- switch on: one `CUSTOM` item with the reason and a box over the whole line;
- switch off: nothing;
- a finding on another page does not take the line.

**Test changes, stated:**
- `StartupSettingsLineTest` counts 72 settings (was 71): the new switch.
- It checks `turnedDigitsToPerson=off` by default and `=on` when flipped.
- In my first run of the touching-date test I expected 14 and it gave 13. My arithmetic was wrong: the found date's text starts at the "1" after the dash, so that digit is the date's. I corrected the expected value. The code was not changed for it.
- `reviewRules.test.ts` lists the new code, and now 6 codes have no use for a label (was 5).

## Proof
- `cd backend; mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS.
  - domain 257/0;
  - application 1729/0;
  - infrastructure 744/0 (134 skipped);
  - API 1818/0 (237 skipped).
- `npm run test:vocabulary` (run as its node command): 370/0. The other frontend suites need the installed packages, which this worktree does not have; CI runs them.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Map refs were shifted once from the base. The abbreviated `SDDS:N` refs were shifted with the same line mapping (139).
- The gate with the switch on (standard reader) follows the commit: lines answered per page, and a picture of each answered page.

No other product's name or behaviour in code.
