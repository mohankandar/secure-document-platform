# D-042: a valid model read is not dropped for look-alike digits

Branch `r26/D042-look-alike-digits`, from next `5198659a`.

## Why
On a striped scan of a two-member form (made-up pages `review/d041-d042-made-up/d042-*`), the vision model read the second member's social security number correctly, under its label. OCR read its first digit as "$". The box's words decide, and "$87-65-4320" fails the SSN shape, so the model's valid read was dropped (`SHAPE_NOT_VALID`), not even held. Only the final check caught it. The general shape: a valid model read under its own label, dropped because OCR misread digits in the box. The design chat said yes (19 Dec 16:20): never dropped for look-alike or unknown characters in the digit places; it goes to a person, boxed on those words.

## Rule
Switch `securedoc.detection.look-alike-digits-to-person.enabled` (`DetectionSettings.LOOK_ALIKE_DIGITS_TO_PERSON`), default off. General cause: OCR misread the digits a shape needs, so one reader's worse reading drops the other's good one.

In `VisionFindings.decided`, where a proposal would be dropped as `SHAPE_NOT_VALID`, after the checksum and two-readers steps, `lookAlikeDigits` keeps it for a person (`CHARACTERS_UNSURE`) on the model's box when:
- the model's own label words and characters cover by the own-label rule (`ownWords`): its kind's label and a valid shape;
- the page's value in the box (its words with a digit, spaces aside) has the model's length and matches it character for character, except where a digit of the model's was read as a non-digit (a mark, a letter);
- at least one such difference.

With the switch on, such a look-alike reading also does not name the kind from the page: `boxValue` (which picks the kind from the page's value in the box) takes the model's characters instead. On the striped page the model read a 9xx number; OCR's "$87-65-4320" has eight digits and would have named it an SSN, which a 9xx value never covers as. Where look-alike characters decide the reading, the kind is as unsure as the digit (the model's first digit may be the misread one as easily as OCR's; design chat 17:11): the item goes to a person whatever the ITIN switch says, never no finding. With ITIN on it is held as an ITIN; with ITIN off it keeps the model's kind (SSN). `lookAlikeDigits` accepts the model's reading when it is valid under its label as the item's kind or as its value's own kind (`OwnLabelRule.kindOfValue`).

A digit read as another digit is another value; a separator out of place, or a box with no digit, is not a look-alike reading. These stay dropped as before. Spacing is not a look-alike either: "987 65 4320" against the model's "987-65-4320" has a separator that differs, so it stays dropped (a known limit of this rule). Any kind with a shape check, any reader. Trace step `vision.lookAlikeDigits` and the INFO line `LOOK_ALIKE_DIGITS kind= page=` (kind and page only, never the value), so a gate's log can count how often the switch acts.

## Tests
`LookAlikeDigitsToPersonTest` (8), made-up member rows, the label as OCR read it on my striped page (the stripes glued into its first word, "—_——sociat Security Number", so the page's label does not bind):
- switch off: "$87-65-4320" under "Social Security Number", model "587-65-4320": dropped, as before;
- on: held for a person, `CHARACTERS_UNSURE`, the box on the value;
- on: "587-6S-4320" (a letter for a digit): held;
- on: model "987-65-4320", OCR "$87-65-4320": held for a person, as an ITIN;
- on, ITIN off: the same is held for a person as an SSN (never no finding);
- on: "$23-45-6789" (other digits): dropped;
- on: "$87.65-4320" (a mark in a separator's place): dropped;
- on: "N/A" (no digit): not a look-alike reading.

StartupSettingsLineTest counts 72 settings and checks the default and the flipped value. `ReplaySwitches` names `LOOK_ALIKE_DIGITS_TO_PERSON` for replays.

## Proof
`mvn -o -Pdev-build -pl securedoc-application,securedoc-infrastructure,securedoc-api -am clean test`: domain 257, application 1725, infrastructure 744 (134 skipped), API 1818 (237 skipped), 0 failures, BUILD SUCCESS. `LookAlikeDigitsToPersonTest` 8/8, `BoxOnLettersToPersonTest` 4/4, `VisionFindingsTest` 15/15, `Task0188NoOverRedactionTest` 10/10. Map refs: `check-refs.py` 0 broken.

C's look (could): the INFO line `LOOK_ALIKE_DIGITS kind= page=` beside the trace; `LookAlikeDigitsToPersonTest` 8/8, `VisionFindingsTest` 15/15, `BoxOnLettersToPersonTest` 4/4 after it (the line is logged once per hold the tests expect).

Gate with the switch on: to follow.

Test data: a first version of the row had the label read cleanly; there the page's label bound and the value was already held, so the switch-off test failed. Changed before the first commit to the label as OCR read it on the striped page.

## Map
`01-detection/04-ocr-vision.md`, after the two-readers entry.

No other product's name or behaviour in code.
