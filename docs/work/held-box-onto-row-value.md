# Held box onto its row's value

Branch `r26/held-box-onto-value`, from next `5198659a`.

## Why
fs1n-08's trace (facts only, shapes masked): the page check held the item (ITEM_NOT_PLACED takes priority over BOX_ON_LETTERS), but the held box sat on the row's label, not its value. A person checking the held box sees the label; the value next to it stays readable. The design chat said yes to widening a held box onto its row's value. The fix comes from made-up pages only.

## Rule
Switch `securedoc.detection.held-box-onto-row-value.enabled` (`DetectionSettings.HELD_BOX_ONTO_ROW_VALUE`), default off. General cause: a held box that covers only letters misses the value it was held for.

In `VisionFindings.fromItem`, when an item is held for a person and its box lies on letters only:
- walk the row (`PageRows.sameRow`) away from the box, the right side first (a form's value follows its label), then the left;
- words close together still belong to the label; the first word with a digit is the value, taken when it has the kind's shape (`OwnLabelRule.shapeOf`) or the model's digit count;
- a word of letters after a gap wider than 3 word heights (`FIELD_GAP_HEIGHTS`) is the next field's label and stops the walk, so a two-column form's other value is never reached; nothing beyond 0.4 of the page's width (`ROW_VALUE_REACH`) is taken;
- widen the held box to cover both.

C's look on `3f22ee2f` (should): the first version took the nearest qualifying word anywhere on the row. C's note proposed a cap of a few box heights; that would also miss the fs1n-08 shape (the score stands about 0.3 of the page from its label), so the walk stops at the next field's label instead.

Nothing else changes: the item is still held, still asks a person; no box is dropped or shrunk. With no such word on the row, the box stays as it was.

## Tests
`HeldBoxOntoRowValueTest` (6), on a made-up loan row shaped like the fs1n-08 row: OCR read the score's label as two stray letters, the model reads "742" with the label "Credit score (current)" and its box stands on the two letters, and OCR reads the score further right as "748". The item is held for a person (its characters are not on the page for sure). A first version of the page gave OCR the whole label as words; there the box held a full label and no value, so the item was dropped to a page check and never held, which is not the shape this fixes. The page was changed before the first commit.
- switch off: the box stays on the label;
- switch on: the box takes in the score;
- "7A8" and "1742" are not taken (wrong shape, wrong digit count);
- "N/A" takes nothing, and the value on the next row is not taken;
- the other column's "Fee" at 0.40 and "125" at 0.47, with no score word on the row: not taken;
- a 3-digit word before the label and the score after it: the score is taken, the word before is not.

StartupSettingsLineTest counts 72 settings and checks the default. `ReplaySwitches` names the switch for replays.

## Proof
`mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test` on the row walk: domain 257, application 1723, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures, BUILD SUCCESS. `BoxOnLettersToPersonTest` (4) unchanged and passing. Map refs: `check-refs.py` 0 broken.

Gate with the switch on, first version (`3f22ee2f`, standard reader, `held-box-3f22ee2f-on.json`): 781 pages, 0 stopped, no change against next `5198659a`. The row walk's gate with the switch on runs next.

## Known limits
- The walk stops at the next field's label only when OCR read that label as a word of letters. If OCR dropped it, the other column's value within 0.4 of the page's width can be taken when it has the model's digit count. The item is still held for a person, so nothing is let through; the box only covers more.
- A true value that OCR misread with a different digit count ("74" for 748), standing within the field gap of the label, is stepped over like a number inside the label. The box then goes on past it, or stays on the label. The item is still held for a person, so this is no worse than before.

## A number inside the label (branch `r26/held-box-label-digits`)
C's could on the row walk, asked for by the design chat (19 Dec 18:31), outside batch 8. A number close to the label that is not the value ("Score (300-850)", "SSN (last 4)") stopped the walk, so the box stayed on the label. Now a word with a digit that is neither of the kind's shape nor of the model's digit count is stepped over as part of the label while it stands within the field gap; after a wider gap it is the next field and stops the walk, as a letter word does. Same switch, off.

Tests (`HeldBoxOntoRowValueTest`, 8): "(300-850)" beside the label is stepped over to the score; "12/2026" after a wide gap still stops the walk. The first failed before the fix (the box stayed on the label) and passes after it; the other 6 and `BoxOnLettersToPersonTest` (4) pass unchanged. Suites: domain 257, application 1725, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures, BUILD SUCCESS. Gate (switch on, 691 files, 781 pages, 22.1 min, `held-box-label-c397fd18-on.json` against `merge-m1-batch6-5198659a.json`): 0 stops, 0 failed, **no change**. Parked as LEAK-LANE (owner 19 Dec 19:51); not in batch 8.

## Map
`04-ocr-vision.md`, entry after held-cover-whole-value.

No other product's name or behaviour in code.
