# M1 narrowing: default-on switches may not break the rule tests

Branch `r26/M1-narrowing`, from `r26/R26-B9-switch-pins-next` `f7f45d32` (next `4fa00d65` + the switch pins).

## Why

B's switch sweep (QUEUE-B 19:45) pinned every M1 switch test to the app's defaults. Five older rule tests then failed:
the defaults changed outcomes those tests state the product must give. The design chat (19:47): narrow each rule so
the old test passes as written; item 5 by A's look, facts first. D-025's narrowing (19:15) joins the same branch.

## What changed

- **D-025, the bare licence word (`OwnLabelRule.licenceWordHere`):** "LIC", "LICENSE" or "LICENCE" labels a licence
  number only when one of the page's lines is a driving licence's **title** (`LanguagePack.titledDrivingLicence`: a
  line `isIdTitle` accepts, the same test the ID page check uses, that names a driving licence). Before, any mention
  anywhere on the page counted, so a form's field label "Driver's license no." made the contractor's and the marriage
  licence's numbers on it count as driving licence numbers (over-redaction). `IdPages` now takes its words-before
  limit from the same constant (`LanguagePack.TITLE_WORDS_BEFORE`, 3, unchanged).
- **Item 4, the slash split (`PageWords.slashSplit`, switch ID_DATE_FORMS):** a word of letters joined by slashes is
  read as its words only when one part of 4+ letters is a word of a date-of-birth, passport, driving licence or
  national ID label, or of an ID date role (`ID_CAPTION_WORDS`). Before, any label word of the pack counted, so
  "SSN/ITIN" (one SSN label) was taken apart and the SSN under it went to a person instead of being covered.
- **Item 5 (HELD_COVER_WHOLE_VALUE, `VisionFindings.fromItem`; left to A's eye):** a held box the page's words already
  moved onto its value grows over the value's words only (`OcrLabelBinding.withValueWords`), not over the model's whole
  text. On the test's made-up sentence the model's text is "ending in 5130": the box grew over "ending in" too, so a
  person's yes would have covered the label words (over-redaction; the digits were inside the box either way). A held
  box not moved onto its value still grows as before (`coverWholeValue`), which is what the switch is for: a box
  mostly on the row above. Chosen over "no growth when moved", which could leave a long value half covered when the
  model's characters sit on only part of it. `Task0195VisionPlacesTest` (the test that failed with the switch on)
  passes as written; `HeldCoverWholeValueTest` (3) still passes.
- **Items 2 and 3 (LABEL_INSIDE_CAPTION):** batch 2's code, not in next; narrowed on its own branch.

## Proof

- Test first, each failing on the old rule and passing on the new:
  - `LicenceWordOnLicenceTest.aDriversLicenceLabelElsewhereOnThePageIsNoLicenceTitle`;
  - `SlashedCaptionSplitTest` (the multi-language birth caption still splits; "SSN/ITIN" and "and/or" stay whole).
- The old tests pass as written: `OptInPatternKindsDetectionTest` (12/0), `Task0168LabelSpellingsTest` (9/0).
- `mvn -o -Pdev-build -pl securedoc-api -am install` (the switches at the defaults `DetectionSettings` pins): domain 257,
  application 1613, infrastructure 721, api 1814; 0 failures. `Task0195VisionPlacesTest` (item 5) passes as written.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. Map `01-detection/01-rules.md` updated (both defaults now
  read "on", as `DetectionSettings` sets them); `04-ocr-vision.md` for item 5 (its default also read "off"; it is on),
  and its `VisionFindings.java` line numbers past the change moved by 6.

No other product's name or behaviour in code.
