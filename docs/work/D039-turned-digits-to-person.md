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

## Third part: a label reaches only the value next to it
The wider-net gate (`554fa165`, 781 pages, 0 stopped) sent 16 sideways lines to a person, 11 more than the first net. Judged by eye from the pictures in `queue/review/d039-gate-554fa165/`:
- **1 real new catch:** a margin note "ID chk - SSN [SSN] ok / JM" whose SSN no finder had covered (10-digit group, SSN label).
- **10 needless asks:** "Dep. card [card] auth [6 digits]". The card number was already covered. The label "card" was taken as naming the 6-digit auth code, the only untaken digits left. No value on these lines was readable.

### Rule (design chat 14:42, C agreed 14:10)
A label phrase counts only when the first digit run next to it, on either side along the line (read either way), past words of letters only, is untaken and has 4 or more digits. A digit a found value takes ends the label's reach: the label names that value. `TurnedDigitLines.labelsIn` now takes each word's character classes (untaken digit, taken digit, joining mark, other).

### Tests (`TurnedDigitLinesTest`, +4, 22 in all)
- a card label whose card is found does not name the auth code after it;
- an SSN beside its label is answered, the line read either way;
- words of letters between a label and its value ("SSN on file …") do not end the label;
- a label after its value names it.

The test "a label is read either way along the line" now gives each word's character classes as well; what it checks is unchanged.

### Proof
- `cd backend; mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS. Domain 257/0, application 1739/0, infrastructure 744/0 (134 skipped), API 1818/0 (237 skipped).
- Maps 0 broken.
- **Re-gate on `80ef7d42`** (switch on, standard reader; `turned-digits-80ef7d42-on.json`): 781 pages in 21.9 min, 0 stopped. **6 sideways lines to a person, on 6 pages:** the 5 card lines whose card is not covered (wv-home, az-home, hi-property, mt-home, sc-signed `739991`) and the margin SSN (or-home). The 10 "card [found card] auth" lines are no longer asked. Pictures: `queue/review/d039-gate-554fa165/`.

### A label stuck to its value (C's look, could; taken by the design chat 15:28)
A label stuck to its value in one word ("DL#1234567", "SSN:123-4S-6789") used to fold to one word that matched no phrase. Now a word is split at its first digit when the part before it has letters and no digits: the part before is matched as a label word, the rest is the value. Test `aLabelStuckToItsValueNamesIt` (SSN and driver's licence). Test data change: none to existing tests.

Proof: full backend suites, `mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1740, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures, BUILD SUCCESS. The split only adds label matches for lines already found with digits; the switch stays off by default.

No other product's name or behaviour in code.

## Second part: values under twelve digits
The design chat's held-back verdict on rerun 2 (13:17; those pages are scored only, never used to tune): sideways margin lines also carry an SSN or a licence number, which fall under the twelve digits a card needs. The net is widened in general, from made-up lines only.

### Rule
A sideways line now goes to a person when what no found value takes has a value's shape (`Line.answered`):
- 12 or more digits in all, as before (a card read in damaged groups);
- **or one group of 9 or more digits** (an SSN, a taxpayer or account number). A group is digits joined only by spaces, dashes, slashes or dots. A letter, or a digit a found value takes, ends it. A date (8) or a form number stays under it.
- **or a group of 4 or more digits beside a label of a kind the entity has on** (a licence or passport number under its label, a damaged SSN under "Social Security Number").
  - The labels are the kinds' own phrases from the language pack (`LanguagePack.kindLabels`).
  - They are compared folded to letters and digits ("D.O.B." is "dob").
  - They are read either way along the line, since a turned line may read up or down.
  - The kinds are the entity's enabled kinds, passed in by Find.

The item is the same: `CUSTOM`, a box over the whole line, reason `TURNED_DIGITS_UNREAD`. The trace step `turnedDigits.held` now also gives the longest group and the labelled kinds.

### Tests (`TurnedDigitLinesTest`, +6, 18 in all)
- a turned SSN, 9 digits in one group, is answered;
- a date is no group of 9 (8 in the group, 9 digits in all);
- a damaged SSN beside its label is answered when the SSN kind is on, and not by its 8 digits alone;
- a licence number beside its label is answered only when the licence kind is on;
- a label is read either way along the line;
- a label beside a value already found is not answered.

**Test change, stated:** my first date test held a date, a form number and a revision, 14 digits in all, so the 12-digit rule answered it. It was the test data, not the group rule. The test now holds a date alone, as its name says.

### Proof
- `cd backend; mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: BUILD SUCCESS.
  - domain 257/0;
  - application 1735/0;
  - infrastructure 744/0 (134 skipped);
  - API 1818/0 (237 skipped).
- Maps 0 broken.
- A gate with the switch on (standard reader) follows the commit, with pictures of every page answered.

No other product's name or behaviour in code.
