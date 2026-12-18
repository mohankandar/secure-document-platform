# M1 D-030: a label after the value joined by a slash to another thing's label is no proof alone

## Why

The design chat's by-eye marks on the rules gate (18 Dec 17:05) found one wrong cover. On two card-authorisation pages, the spaced-account pass covered the timeshare contract number printed before "(Account / Contract)".
- On those two pages the reader put the caption after the value on its row (AFTER_ON_ROW). `afterOnRow` read only its first label, "Account", so the evidence held the own label alone and the number was covered.
- On a third page the same caption stood on the line above. There both labels are read, and the number went to a person (TWO_LABELS_CLAIM).

## What changed

- `OwnLabelRule.afterOnRow` calls the new `slashJoined`: when a lone "/" follows the label after the value and a second label follows the slash, both labels go to the evidence. `decide` then gives TWO_LABELS_CLAIM, the same as for the caption on the line above.
- If a number follows the second label on the row, the words start the next field and nothing changes.
- Switch `securedoc.detection.slashed-label-after-value.enabled`, default off. Startup line `slashedLabelAfterValue=`, and a replay FIND line `SLASHED_LABEL_AFTER_VALUE`.
- Map `01-detection/01-rules.md`: new bullet.

## Proof

- `SlashedLabelAfterValueTest`, 5 tests on made-up pages:
  - a slash-joined label after the value goes to a person;
  - glued "Account/Contract" is never a cover;
  - the line-above caption already goes to a person;
  - "(Account)" alone still covers;
  - with the switch off, the cover is as before.
- `mvn -o -q -Pdev-build -pl securedoc-api -am install -DskipTests`, then `mvn -o -q -Pdev-build -pl securedoc-application test`: 1583 tests, 0 failures, 0 errors.
- `mvn -o -q -Pdev-build -pl securedoc-api test -Dtest=StartupSettingsLineTest,ReplaySwitchesTest,PageReplayToolSettingsTest`: 7 tests, 0 failures.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.

## Measure (the three card-auth pages)

- Tree `measure/M1-D030-slashed` (lv-a60): the rules-gate tree `6ec49d4f` with this commit cherry-picked. The settings test count is 56 there. The 3 switch test classes pass: 7 tests, 0 failures.
- The replay was PageReplayTool on the gate's list lines for the three pages, with standard reading and the recorded AI answers. Each run: 3 files, 0 stopped, 0 failed.
- `SPACED_ACCOUNT=on`: 731246402094-08 and 732142727084-04 cover the number (rule); 737421465829-02 goes to a person (TWO_LABELS_CLAIM).
- `SPACED_ACCOUNT=on,SLASHED_LABEL_AFTER_VALUE=on`: all three go to a person (TWO_LABELS_CLAIM). Nothing else on the pages is covered by this change.

## Tightening (C's look notes 1 and 2, accepted 18 Dec 17:37)

- The "a number follows" test looks only within the second label's cell (up to `cellGap`), not at the whole row. A date in another column of the row no longer undoes the join.
- A slash glued to either label ("Account/ Contract", "Account /Contract") joins the two labels the same way as a lone slash.
- `SlashedLabelAfterValueTest` now has 9 tests. The 4 new ones are: slash glued on each side, a date in another column, and a number right after the second label in its cell (no join, as before). The first 3 were red before the change.
