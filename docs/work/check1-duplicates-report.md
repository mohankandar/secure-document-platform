# Check 1, §8.3: duplicates become one, the pure part (report)

Orders: owner decisions 11:30-11:36 (the map with its §8 additions; §4a "one way per thing"); design chat 11:37 and 12:02. Map: queue `docs/check1-map.md` §8.3. Branch `feature/check1-duplicates`, from `feature/check1-score-places` f39588b9.

## What changed

No behaviour changes.

- **One card check.** `CardCheck.passes` (`detection/decide/shapes`, the map's home) replaces five identical copies:
  - `OwnLabelRule.luhn`
  - `ValueShapes.luhn`
  - `TurnedCardCovers.luhn`
  - `OptInPatternDetector.isLuhnValid`
  - `LocalRuleBasedDetectionAdapter.isLuhnValid`

  The readers, the final check (`SecondCheck.cardShape`), the picture-AI checks and the turned-card cover now all call it. Every caller passes digits only. `CardCheck` keeps the turned-card copy's guard: a non-digit fails, and so does an empty text. No caller passes either: each checks a length of 13-19 first.
- **The label-owner list that never decided is deleted** (`OptInPatternDetector`). `bind` returned SAME_LINE, HEADER_ROW or NONE, and its one caller, `ownLabelOnLine`, took only SAME_LINE. So the HEADER_ROW half ran without ever deciding anything: `nearestOwner`, the `LABELS` list and its `LabelKind` record. They are deleted, and SAME_LINE stays as `labelBeforeOnLine`. With them go:
  - `OPT.isItinShaped`: one of the map's 3 ITIN copies. The ITIN check now has one home, `OwnLabelRule.itinValue`; `VisionFindings.itinByValue` only wraps it;
  - `OTHER_ID_LABEL`: one of the 4 business-label lists, so 3 remain;
  - the label patterns only the list read (SSN, card, phone, date, score, zip), `ITIN_VALUE`, `LABEL_WINDOW` and `plausibleCompactDate`.

  OptInPatternDetector goes from 546 to 427 lines.

  The §8.1 map had already marked these entries deleted, but the code kept them. Both map entries now say what lives on and when the rest went.
- **Not done here (asked, design chat 13:36):**
  - The business-label merge: the code word list and the pack's phrases have different roles.
  - The digit look-alike tables: they map different letters.

  Both change outcomes. My recommendation: move the word list into the pack now, and merge the lists in box 3; one look-alike table per role, with a replay line for each.

## Tests

- New `CardCheckTest`: a card whose digits sum right passes; one wrong digit fails; anything but digits fails.
- `TurnedCardCoversTest.theLuhnCheck` is deleted. Its three cases are in `CardCheckTest`.

## Maps

`01-detection/01-rules.md`:
- the Luhn entry now names `CardCheck`;
- the label-binding and nearest-owner entries say what was deleted in §8.1 and §8.3.

check-refs: 7556 references, 0 broken.

## Proof

- `mvn -o -Pdev-build test -Dmaven.install.skip=true -fae` (backend, both commits): domain 238, application 1540 (+3 `CardCheckTest`, −1 moved), scan bridge 149, infrastructure 647 (132 skipped), API 1718 (229 skipped). **0 failures, exit 0.**
- Rules replay against f39588b9 (`replay_compare.sh`): find step 5008 readings, outside the find step 5049 readings, 0 errors in each. **0 changes in both** (H1 0, H2 0).

No other product's name or behaviour in code.
