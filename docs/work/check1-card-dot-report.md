# Check 1: a card whose last group OCR glued on with a dot (leak fix, report)

Orders: design chat 15 Dec 14:10 (the second leak: cause from the trace, then a failing test, then the fix on its own branch from 0c69f2b8). Branch `fix/check1-card-dot`, from 0c69f2b8 (the card-under-header fix).

## The leak

617374118052-07 (card-update form), round 20261215-185354 (box 2) and B's baseline round 20261215-190821: the same in both, so older than box 2.
- **The new card was not covered.** OCR read a "." in place of the space before the card's last group ("#### #### ####.####"). The find step's card run and the final check's reread join groups only across a space or a dash, so each stopped at 12 digits: no card finding, and the final check held 0. In three of the find step's four readings the last group was also cut short.
- **A wrong cover on the row above.** The "Old card" label took the next row: "ending ####" (the masked old card) and the 16-digit rewards number, glued into one 20-digit run. Its first 16 digits were covered as a card, though they fail the card check. That is the labelled-card-fails-check switch, which the card rule (map §8.5) removes; this fix leaves it to that step.

## The measurement

`card_dot_measure.py` (queue `docs/check1-map/`) reads every recorded trace (5069 traces, 5053 page groups) for a strong card (the check passes and an issuer's prefix fits its length) with one "." between two groups, where neither side alone is a card. Scored with key truth. It prints counts only, never a value.
- 3 pages, all true cards, none held by a finding:
  - this page, in both rounds;
  - 611797183302-04 in round 20261214-041043: no finding and the final check held 0, so a leak there too;
  - 737422493798-08 in round 20261214-095529: the final check's picture AI covered it.

## What changed

- `OwnLabelRuleReader.strayDotCards` (`card-stray-dot`, on in today's profile) already joined a card run across a "." or "," glued after a group and followed by a space ("4111 1111. 1111 1111"). It now also joins across one "." between two groups of 4 or more digits ("6011 1111 1111.1117").
  - A dot between digits is also an amount's or a version's, so a run joined there must be a strong card: the check passes and an issuer's prefix fits its length.
  - The switch's other guards are unchanged: 13-19 digits, no digit after it on its row, no finding already on it, and under the card's own label with no other label (never covered on its shape alone).
  - The final check rereads with the same reader, so the same join works in the safety net. Nothing in the net is loosened.
- Map: `01-detection/01-rules.md`, the `card-stray-dot` entry (and its two stale line numbers). check-refs: 7556 references, 0 broken.

## Tests

- `CheckOneLabelCausesTest` (infrastructure), made-up numbers:
  - `aCardWhoseLastGroupOcrGluedOnWithADotIsFoundUnderItsCardLabel`: "New card number  Card type" over "6011 1111 1111.1117 Discover". Before the fix it failed (`expected: <CREDIT_CARD_NUMBER=6011 1111 1111.1117@0.95> but was: <>`); now covered at 0.95.
  - `aGluedDotJoinsOnlyAStrongCardBetweenTwoFourDigitGroups`: no join when the card check fails, when no issuer's prefix fits, for a dot after 3 digits, or for an amount's cents.
- No existing test changed.

## Proof

- `mvn -o -q -Pdev-build -pl securedoc-infrastructure -am test -Dtest=CheckOneLabelCausesTest,CardUnderColumnHeaderTest`: CheckOneLabelCausesTest 33, CardUnderColumnHeaderTest 5, 0 failures (red first: 33 run, 1 failure, the new test).
- Full backend (`mvn -o -q -Pdev-build clean test`): domain 238, application 1534, scan bridge 149, infrastructure 654, API 1718, 0 failures.
- Replay against 0c69f2b8 (`replay_compare.sh`, rules reader on every recorded reading): find step 5359 readings, outside 5397, 0 errors. **1 change in each: 611797183302-04's true card, no finding before, now covered.** H1 (true values freed) 0, H2 (new covers not true) 0.
  - 617374118052-07 does not change in the replay: its find-step readings cut the last group short, and the whole card with its dot is only in the final check's rereads, which the replay does not run.
- The replay and the measurement only show where the fix acts. The proof is the design chat's marks (by eye) on B's card-authorization run of this branch.

## Next

- The card rule (map §8.5) removes the wrong cover's cause, the failing run covered under "Old card".

No other product's name or behaviour in code.
