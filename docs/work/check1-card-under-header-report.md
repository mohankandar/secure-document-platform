# Check 1: a card glued to the next column's number (leak fix, report)

Orders: design chat 15 Dec 12:55 (a possible leak goes first; test first, cause before the fix; its own branch with its own replay line). Branch `fix/check1-card-under-header`, from 45c3c56b (the dead-code step).

## The measurement

`card_header_measure.py` (queue `docs/check1-map/`) reads every recorded trace: 4525 traces, 4509 page groups. A case is a header row that names a card beside other columns, with a 13-19 digit run in the next 3 rows. That gives 156 cases, scored with key truth against each page's final result.
- True card values: 122. Covered: 109 (96 by the rules reader, 13 by the picture AI). To a person: 11. No finding: 2.
- The 2 without a finding are both in round 20261214-041043, from before box 2:
  - 618385408701-04: the final check held it, so it was not delivered.
  - **617094674028-03: nothing covered the card.**

## The cause

- **The rules reader: grouping and length.** `OwnLabelRuleReader.cards` takes the greedy run of 13-19 digits (`CARD_RUN`). On a form row the next column's number stands one space after the card, so the run takes both:
  - card + code: 19 digits;
  - an Amex 4-6-5 + its 4-digit code: 19 digits;
  - card + the expiry's month: 18 digits.

  The whole run fails the card check and matches no issuer length, so no card is read. On 617094674028-03 the code reader then took card groups as codes, because "card Security code" across the two columns reads as one label. One group was covered, one went to a person, and the real code was covered.
- **The final check never saw the digits.** Its first pass reads the finished file's stored text, and the burn's searchable layer had lost the digits row. Its second pass rereads only picture pages no person saw, and a person had seen this one. The before-keeping reread of such pages (`final-check-every-page`) came after that round and is off by default.
  - The final check's own card test (`SecondCheck.cardShape`) already tries every 13-19 window in a run, so it is not the gap. Nothing in the safety net is loosened.

## What changed

- `OwnLabelRuleReader.cards`: when the whole run is no card (shape NONE), `cardBeforeNextColumn` cuts it at a space between groups, from the end. The longest leading part that is a **strong** card is read as the card: the card check passes **and** an issuer's prefix fits its length (C's must and the design chat's tightening 13:21–13:40; a chance run passes the check alone one time in ten). The rest is left to its own column's reader, which still reads and covers it.
  - It never cuts inside a group, so a card is never shortened.
  - A run that is a card today is never cut.
  - A card glued after an earlier number (a cut at the front) is not in the measured cases and is left out.
- `OwnLabelRuleReader.shortCodes`: a 3-6 digit code inside a card read on the page is part of that card, never its code (`insideCard`).
- `card-stops-at-date` is **not** redundant (C 13:40): it cuts the month even when the card fails its check (one misread digit). The new cut needs a strong card. The switch stays, to be merged into the one card reader as the map says.
- **For box 2/4 (C's note):** when no cut makes a card, the run is still dropped without a finding. Under the doubt vote (§2) a card-shaped run under a card header that fails becomes a doubt flag, never a silent drop.
- Map: `01-detection/01-rules.md`, a new entry beside the card switches. check-refs: 7556 references, 0 broken.

## Tests

- New `CardUnderColumnHeaderTest` (infrastructure), through the live reader, with column-aligned word places and made-up numbers:
  - a 16-digit card beside a security-code column;
  - a 15-digit Amex 4-6-5 card beside a 4-digit code;
  - the "Card number  Exp  CVV" row.

  - the code left after the cut is still covered under its own "CVV" header (design chat 13:21 (2));
  - a leading part that passes the check but fits no issuer is not cut into a card. Today's outcome for the rest is pinned: with no card read, the cross-column "card Security code" also takes the run's last group as a code. That is a known over-cover, never a leak.

  The first 3 failed on 45c3c56b (no card finding; in the first case a card group was taken as the code). All 3 pass with the fix.
- **Two existing test lines changed, stated (not bent to pass).** The first full run failed 2 tests in `CheckOneLabelCausesTest`. Both were switch-off comparison lines that pinned the bug this fix removes:
  - `underTask0382TheCardTookTheExpirysMonthAndNowStopsAtTheSlash`, switch off: expected the month inside the card value (`… 1111 12`). Now the card is read without the month.
  - `withoutTask0382TheCardWasMissedAndIsNowFound`, switch off: expected no card at all (the 18-digit run). Now the 16-digit card is read (@0.95).

  With the switch on, both lines are unchanged. With the switch off, the result now equals the switch-on result.

## Proof

- `mvn -o -Pdev-build test -Dmaven.install.skip=true -fae` (backend): domain 238, application 1534, scan bridge 149, infrastructure 652 (+5 `CardUnderColumnHeaderTest`; 132 skipped), API 1718 (229 skipped). **0 failures, exit 0** (after C's must; the run before it failed only on the new no-issuer test, whose expectation is now today's pinned outcome).
- Rules replay against 45c3c56b (`replay_compare.sh`), find step and outside: find step 4782 readings, outside 4867 readings, 0 errors in each. **The same 17 changes in both, before and after C's must (the cut needs a strong card). H2 (new covers that are not true): 0.**
  - **617094674028-03: the card goes from gone to cover (the leak).** Its two code findings on card groups (one cover, one person) are gone, because they are inside the card now covered.
  - **Six other card-authorization pages (610829763064-04, 612092504252-06, 613389632061-06, 613808866519-04, 618385408701-04, 619195820553-05):** each pair is "the glued run (card + code), covered as read" → gone, and "the card" → cover. The value is now the card alone. The code next to it keeps its own finding.
  - **732142727084-02 and 736629468384-03 page 4:** a code finding on a card group is gone. It lies inside a card finding of the page, which is covered or with a person.
  - H1 counts 3 "true values freed". All 3 are code findings on card groups (truth "true Credit card number"), each inside a card finding that is covered or with a person, so nothing becomes readable. A dropped card is never in the results, so it never hides a code.
- B adds the never-again case (design chat 12:55 (3)).

No other product's name or behaviour in code.
