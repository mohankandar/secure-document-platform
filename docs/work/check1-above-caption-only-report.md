# Check 1: a title above a value does not outrank the value's own caption (design chat's review of run 203446, #87)

## What changed
- New switch `securedoc.detection.above-caption-only.enabled`, default **off**, awaiting the design chat.
- `OwnLabelRule.sameRowBefore`, task 0387's give-way: a label of another kind far left of the value yields to an own-kind label right above it. With the switch on, that only happens when the label above stands alone in its cell.
- `endsItsCell` gains a flag, `labelMayFollow`. `hitsIn` passes true, so its behaviour is unchanged. The give-way passes false.
- Cause (737705171435-06, a two-column card authorization): the centred title "Credit Card Payment Authorization" stood above the contract number, whose own caption "Account / Contract" is in the left column, beyond the near distance. `hitsIn` counted "Credit Card" as a caption because "payment" starts another label. So the title's card label beat the row's contract caption, and the contract number was covered as a card. With the switch on, the value goes to a person (0.7): the title still names a card, and its row's caption names a contract.
- Plumbing: `DetectionSettings.ABOVE_CAPTION_ONLY`, `SensitiveDataDetectionService.withAboveCaptionOnly`, `AssistantConfig`, and the STARTUP_SETTINGS entry `aboveCaptionOnly=`.
- Map: `01-detection/01-rules.md`, a new entry. check-refs: 0 broken.

## Tests
- `Task0387CvvFarLeftLabelTest`:
  - `aTitleRunningOnAboveTheValueDoesNotOutrankItsOwnCaption`, using the page's OCR word places (made-up values): with the switch off it is covered (the wrong cover); with it on it is not.
  - `aCaptionAboveTheValueStillOutranksTheFarLeftLabel`: fs1w-34's CVV is still covered under "Security code".
- `CheckOneLabelCausesTest.aTitleCentredOverAContractNumberIsNoCardLabel`: off, a cover at 0.95; on, a person at 0.7.
- Stated test change: `TaskC3DetectionSettingsTest` setting count 40 → 41, and its two log-line lists gain `aboveCaptionOnly`. Other open branches change the same count; the merge sets the sum.
- Command: `mvn -o -q -Pdev-build test -pl securedoc-infrastructure,securedoc-api -am -Dmaven.install.skip=true -Dtest='CheckOneLabelCausesTest,Task0387*,Task0191*,Task0368*,TaskC3DetectionSettingsTest,OperationsLogLinesTest,OwnLabelRule*Test' -Dsurefire.failIfNoSpecifiedTests=false`. Result: 9 classes, 124 tests, 0 failures. The full backend runs in CI.

## Pointers (not proof; the design chat's marks by eye are the result)
- Replay (rules reader, all recorded pages; old next 749a8f2a, new this branch with the switch on): 2 changes.
  - The contract number on 737705171435-06 goes from cover to none.
  - On an autopay form, a routing number loses its second, account-kind cover, which the bank-name line above had given it. The scorer counts this as H1 1, but a hand replay of that round shows it is still covered as a routing number under its own "Routing Number" label. Nothing is freed. H2 0.

No other product's name or behaviour in code.
