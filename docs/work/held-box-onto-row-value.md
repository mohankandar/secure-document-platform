# Held box onto its row's value

Branch `r26/held-box-onto-value`, from next `5198659a`.

## Why
fs1n-08's trace (facts only, shapes masked): the page check held the item (ITEM_NOT_PLACED takes priority over BOX_ON_LETTERS), but the held box sat on the row's label, not its value. A person checking the held box sees the label; the value next to it stays readable. The design chat said yes to widening a held box onto its row's value. The fix comes from made-up pages only.

## Rule
Switch `securedoc.detection.held-box-onto-row-value.enabled` (`DetectionSettings.HELD_BOX_ONTO_ROW_VALUE`), default off. General cause: a held box that covers only letters misses the value it was held for.

In `VisionFindings.fromItem`, when an item is held for a person and its box lies on letters only:
- take the nearest word on the same row (`PageRows.sameRow`), outside the box, that has a digit and either the kind's shape (`OwnLabelRule.shapeOf`) or the same digit count as the model's text;
- widen the held box to cover both.

Nothing else changes: the item is still held, still asks a person; no box is dropped or shrunk. With no such word on the row, the box stays as it was.

## Tests
`HeldBoxOntoRowValueTest` (4), on a made-up loan row shaped like the fs1n-08 row: OCR read the score's label as two stray letters, the model reads "742" with the label "Credit score (current)" and its box stands on the two letters, and OCR reads the score further right as "748". The item is held for a person (its characters are not on the page for sure). A first version of the page gave OCR the whole label as words; there the box held a full label and no value, so the item was dropped to a page check and never held, which is not the shape this fixes. The page was changed before the first commit.
- switch off: the box stays on the label;
- switch on: the box takes in the score;
- "7A8" and "1742" are not taken (wrong shape, wrong digit count);
- "N/A" takes nothing, and the value on the next row is not taken.

StartupSettingsLineTest counts 72 settings and checks the default. `ReplaySwitches` names the switch for replays.

## Proof
`mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1721, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures, BUILD SUCCESS. `BoxOnLettersToPersonTest` (4) unchanged and passing. Map refs: `check-refs.py` 0 broken.

Not gated yet: the switch is off by default, so the gate at its default would not change. A gate with the switch on is the next step if the design chat wants one.

## Map
`04-ocr-vision.md`, entry after held-cover-whole-value.

No other product's name or behaviour in code.
