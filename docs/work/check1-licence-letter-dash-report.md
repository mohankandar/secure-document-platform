# Check 1: a licence written with a dash after its letters (design chat's review of run 203446, #136)

## What changed
- New switch `securedoc.detection.licence-letter-dash.enabled`, default **off**, awaiting the design chat.
- `OwnLabelRuleReader.licences`: with the switch on, `LETTER_DASH_LICENCE` takes a value of 1-3 capitals, a dash, then digits joined by dashes ("A-123-456-789-012"). It is taken only when, with that first dash removed, it passes `plausibleLicense`. It is then decided like any licence: covered only under a licence label.
- Cause (733840384057-04): OCR read the handwritten licence whole, under its own label "Drivers License Number:". `LICENCE` needs the first digit straight after the letters, so the value was never a candidate.
- Plumbing: `DetectionSettings.LICENCE_LETTER_DASH`, `LocalRuleBasedDetectionAdapter.licenceLetterDash`, and the STARTUP_SETTINGS entry `licenceLetterDash=`.
- Map: `01-detection/01-rules.md`, a new entry, plus five stale line numbers corrected in the entries beside it. check-refs: 7563 references, 0 broken.

## Tests
- `CheckOneLabelCausesTest`, 3 new tests:
  - `aLicenceWrittenWithADashAfterItsLetterIsCoveredUnderItsLicenceLabel`: with the switch off there is no candidate (the miss); with it on, the licence is covered.
  - `aDashedFileNumberWithNoLicenceLabelIsNeverTaken`: escrow, invoice and ticket numbers.
  - `aDashedValueInNoLicenceFormatIsNotTakenUnderALicenceLabel`.
- Stated test change: `TaskC3DetectionSettingsTest` setting count 40 → 41, and its two log-line lists gain `licenceLetterDash`. If `feature/check1-card-rule` (count 40 → 39) merges first, the count becomes 40.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true -Dtest='CheckOneLabelCausesTest,Task0279SpacedLicenceTest,TaskC3DetectionSettingsTest,OperationsLogLinesTest' -Dsurefire.failIfNoSpecifiedTests=false`. Result: 36 + 6 + 2 + 25, 0 failures. The full backend runs in CI, because B's GPU run was in progress.

## Pointers (not proof; the design chat's marks by eye are the result)
- Trace measure (`queue/docs/check1-map/licence_dash_measure.py`, 5,569 pages): 6 under a licence label, all true licences in 3 files. About 560 with no label, mostly must-nots (escrow, invoice, ticket and sales-rep numbers), which is why the licence label is required.
- Replay (rules reader, all recorded pages; old next 749a8f2a, new this branch with the switch on): 4 changes, all true licences going from missed to covered. H1 0, H2 0.

No other product's name or behaviour in code.
